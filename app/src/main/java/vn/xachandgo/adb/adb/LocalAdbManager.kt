package vn.xachandgo.adb.adb

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbAuthenticationFailedException
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.AdbStream
import io.github.muntashirakon.adb.SafeAdbStreamOpener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLProtocolException

data class ShellResult(
    val exitCode: Int,
    val output: String,
    val error: String = ""
) {
    val isSuccess: Boolean get() = exitCode == 0
}

enum class AdbErrorKind {
    PAIRING_REQUIRED,
    AUTH_FAILED,
    TIMEOUT,
    CONNECTION_REFUSED,
    STREAM_CLOSED,
    UNKNOWN
}

class AdbFailureException(
    val kind: AdbErrorKind,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

/**
 * Abstraction over local Wireless ADB shell execution so OptimizationEngine and ViewModel
 * can be verified in deterministic JVM and UI tests without a physical ADB daemon.
 */
interface AdbShellGateway {
    val isSessionConnected: Boolean
    val hasPairedPreviously: Boolean get() = false
    suspend fun pairLocal(port: Int, pairingCode: String): Result<Boolean>
    suspend fun pairLocal(port: Int, pairingCode: String, host: String?): Result<Boolean> =
        pairLocal(port, pairingCode)
    suspend fun connectLocal(port: Int? = null): Result<Boolean>
    suspend fun connectLocal(port: Int?, host: String?): Result<Boolean> =
        connectLocal(port)
    suspend fun exec(command: String): ShellResult
    suspend fun execBatch(commands: List<String>): ShellResult
    fun disconnectSession()
}

private class LibAdbStreamAdapter(private val stream: AdbStream) : AdbShellStream {
    override val inputStream: InputStream = stream.openInputStream()
    override val outputStream: OutputStream = stream.openOutputStream()
    override val isClosed: Boolean get() = stream.isClosed
    override fun close() {
        runCatching { stream.close() }
    }
}

/**
 * Standalone Wireless ADB manager built on libadb-android (no Shizuku required).
 * Persists an RSA-2048 keypair + self-signed X.509 certificate in app-private storage,
 * reuses one persistent `shell:` stream to avoid `Stream closed.` races and `adbd` half-open
 * socket exhaustion, and integrates mDNS endpoint discovery for 1-tap pairing/connecting.
 */
class LocalAdbManager internal constructor(
    context: Context,
    private val customDiscovery: WirelessDiscoveryGateway? = null,
    prefsName: String = ADB_PREFS_NAME
) : AbsAdbConnectionManager(), AdbShellGateway {

    private val appContext: Context = context.applicationContext
    private val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val filesDir: File = appContext.filesDir
    private val keyFile = File(filesDir, "adb_private.pk8")
    private val certFile = File(filesDir, "adb_cert.der")

    private val credentialLock = Any()

    @Volatile
    private var cachedPrivateKey: PrivateKey? = null

    @Volatile
    private var cachedCertificate: Certificate? = null

    @Volatile
    private var intentionallyDisconnected = false

    private val connectionGeneration = AtomicLong(0L)
    private val connectionMutex = Mutex()
    private val resetLock = Any()

    @Volatile
    private var lastConnectHost: String? = prefs.getString(KEY_LAST_HOST, null)

    @Volatile
    private var lastConnectPort: Int? = prefs.getInt(KEY_LAST_PORT, -1).takeIf { it in 1..65535 }

    @Volatile
    private var discoveryInitialized = false

    val discoveryGateway: WirelessDiscoveryGateway by lazy {
        discoveryInitialized = true
        customDiscovery ?: WirelessAdbDiscovery(appContext)
    }

    private fun existingDiscoveryOrNull(): WirelessDiscoveryGateway? =
        customDiscovery ?: if (discoveryInitialized) discoveryGateway else null

    internal val persistentShell = PersistentAdbShellSession {
        val conn = adbConnection
            ?: throw IOException("ADB connection is not active")
        if (!conn.isConnected) {
            throw IOException("ADB connection is closed")
        }
        LibAdbStreamAdapter(SafeAdbStreamOpener.open(conn, "shell:", STREAM_OPEN_TIMEOUT_MS))
    }

    init {
        setApi(Build.VERSION.SDK_INT)
        setTimeout(8, TimeUnit.SECONDS)
        setThrowOnUnauthorised(true)
    }

    override val isSessionConnected: Boolean
        get() = super.isConnected()

    override val hasPairedPreviously: Boolean
        get() = prefs.getBoolean(KEY_HAS_PAIRED, false)

    override fun getPrivateKey(): PrivateKey = ensureCredentialsLoaded().first

    override fun getCertificate(): Certificate = ensureCredentialsLoaded().second

    override fun getDeviceName(): String = "XachAndGo-${Build.MODEL}"

    internal fun ensureCredentialsLoaded(): Pair<PrivateKey, Certificate> {
        val priv = cachedPrivateKey
        val cert = cachedCertificate
        if (priv != null && cert != null) return priv to cert
        synchronized(credentialLock) {
            val priv2 = cachedPrivateKey
            val cert2 = cachedCertificate
            if (priv2 != null && cert2 != null) return priv2 to cert2
            val loaded = loadOrCreateCredentials()
            cachedPrivateKey = loaded.first
            cachedCertificate = loaded.second
            return loaded
        }
    }

    override suspend fun pairLocal(port: Int, pairingCode: String): Result<Boolean> =
        pairLocal(port, pairingCode, host = null)

    override suspend fun pairLocal(
        port: Int,
        pairingCode: String,
        host: String?
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        connectionMutex.withLock {
            ensureCredentialsLoaded()
            val cleanCode = pairingCode.trim()
            val discoveredHost = existingDiscoveryOrNull()?.state?.value?.pairingEndpoint?.host
            val candidates = listOfNotNull(
                host?.let { LocalEndpointSelector.stripIpv6Zone(it) }?.takeIf { it.isNotBlank() },
                discoveredHost?.takeIf { it.isNotBlank() },
                "127.0.0.1"
            ).distinct()

            var lastError: Throwable? = null
            for (candidate in candidates) {
                val attempt = runCatching { pair(candidate, port, cleanCode) }
                if (attempt.isSuccess && attempt.getOrDefault(false)) {
                    lastConnectHost = candidate
                    prefs.edit()
                        .putBoolean(KEY_HAS_PAIRED, true)
                        .putString(KEY_LAST_HOST, candidate)
                        .apply()
                    return@withLock Result.success(true)
                }
                lastError = attempt.exceptionOrNull()
                if (lastError is InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
                // Only try next candidate host if the socket refused/failed to connect to this IP.
                if (lastError != null && !isNetworkConnectFailure(lastError)) {
                    break
                }
            }
            val mapped = lastError?.let { mapException(it) }
                ?: AdbFailureException(AdbErrorKind.UNKNOWN, "Ghép đôi thất bại.")
            Result.failure(mapped)
        }
    }

    override suspend fun connectLocal(port: Int?): Result<Boolean> =
        connectLocal(port, host = null)

    override suspend fun connectLocal(port: Int?, host: String?): Result<Boolean> =
        connectLocal(appContext, port, host)

    suspend fun connectLocal(
        context: Context,
        port: Int? = null,
        host: String? = null
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        connectionMutex.withLock {
            val gen = connectionGeneration.incrementAndGet()
            intentionallyDisconnected = false
            ensureCredentialsLoaded()

            // Verify if an existing connection is genuinely responsive; otherwise reset stale socket
            // so AbsAdbConnectionManager.connect() never returns false on a dead handle.
            if (super.isConnected()) {
                val alive = runCatching {
                    persistentShell.exec(
                        command = "echo __XG_PING__",
                        timeoutMs = PING_TIMEOUT_MS,
                        onTimeout = { runCatching { disconnect() } }
                    )
                }.getOrNull()?.let { it.isSuccess && it.output.contains("__XG_PING__") } == true

                if (connectionGeneration.get() != gen || intentionallyDisconnected) {
                    resetConnectionAndShell()
                    return@withLock Result.failure(
                        AdbFailureException(AdbErrorKind.STREAM_CLOSED, "Phiên ADB đã bị ngắt trong lúc kết nối.")
                    )
                }
                if (alive) {
                    return@withLock Result.success(true)
                }
                resetConnectionAndShell()
            }

            val outcome = runCatching {
                if (port != null && port > 0) {
                    connectWithCandidates(host ?: lastConnectHost, port)
                } else {
                    connectAutoDiscovered(context.applicationContext)
                }
            }

            if (connectionGeneration.get() != gen || intentionallyDisconnected) {
                resetConnectionAndShell()
                return@withLock Result.failure(
                    AdbFailureException(AdbErrorKind.STREAM_CLOSED, "Phiên ADB đã bị ngắt trong lúc kết nối.")
                )
            }

            if (outcome.isSuccess && outcome.getOrDefault(false) && super.isConnected()) {
                prefs.edit().putBoolean(KEY_HAS_PAIRED, true).apply()
                return@withLock Result.success(true)
            }

            val err = outcome.exceptionOrNull()
            if (err is InterruptedException) {
                Thread.currentThread().interrupt()
            }
            val mapped = err?.let { mapException(it) }
                ?: AdbFailureException(
                    AdbErrorKind.TIMEOUT,
                    "Không tìm thấy dịch vụ Gỡ lỗi không dây đang bật trên máy."
                )
            Result.failure(mapped)
        }
    }

    override suspend fun exec(command: String): ShellResult = withContext(Dispatchers.IO) {
        if (intentionallyDisconnected) {
            return@withContext ShellResult(-1, "", "Phiên ADB đã được ngắt an toàn.")
        }
        if (!super.isConnected()) {
            val reconnected = attemptSilentReconnect()
            if (!reconnected) {
                return@withContext ShellResult(-1, "", "Chưa kết nối Gỡ lỗi không dây (ADB).")
            }
        }

        try {
            persistentShell.exec(command)
        } catch (e: AdbStreamClosedException) {
            // Special case: disabling adb_enabled / adb_wifi_enabled stops adbd mid-command;
            // treat clean socket drop only for standalone write commands as success.
            if (e.commandAlreadySent && isStandaloneAdbDisableCommand(command)) {
                resetConnectionAndShell()
                return@withContext ShellResult(0, "")
            }

            val canRetry = !e.commandAlreadySent || isIdempotentReadCommand(command)
            if (canRetry && !intentionallyDisconnected) {
                if (!super.isConnected()) {
                    attemptSilentReconnect()
                }
                if (super.isConnected() && !intentionallyDisconnected) {
                    val retry = runCatching { persistentShell.exec(command) }
                    if (retry.isSuccess) {
                        return@withContext retry.getOrThrow()
                    }
                }
            }

            ShellResult(
                -1,
                "",
                "Luồng ADB bị đóng (Stream closed): ${e.message ?: "Kết nối tới adbd bị ngắt"}"
            )
        } catch (e: Throwable) {
            if (e is InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (isStreamOrSocketFailure(e)) {
                runCatching { persistentShell.reset() }
                if (!super.isConnected() && !intentionallyDisconnected) {
                    val reconnected = attemptSilentReconnect()
                    if (reconnected && isIdempotentReadCommand(command)) {
                        val retry = runCatching { persistentShell.exec(command) }
                        if (retry.isSuccess) return@withContext retry.getOrThrow()
                    }
                }
            }
            ShellResult(-1, "", e.message ?: "Lỗi thực thi lệnh ADB")
        }
    }

    override suspend fun execBatch(commands: List<String>): ShellResult {
        if (commands.isEmpty()) return ShellResult(0, "")
        return exec(commands.joinToString(" && "))
    }

    override fun disconnectSession() {
        intentionallyDisconnected = true
        connectionGeneration.incrementAndGet()
        resetConnectionAndShell()
    }

    private fun connectWithCandidates(hostHint: String?, port: Int): Boolean {
        val candidates = LocalEndpointSelector.buildConnectCandidates(hostHint, preferLoopback = true)
        var lastError: Throwable? = null
        for (candidate in candidates) {
            resetConnectionAndShell()
            val result = runCatching { connect(candidate, port) }
            if (result.isSuccess && result.getOrDefault(false) && super.isConnected()) {
                rememberConnectedEndpoint(candidate, port)
                return true
            }
            lastError = result.exceptionOrNull()
            if (lastError is InterruptedException) {
                Thread.currentThread().interrupt()
                throw lastError
            }
            if (lastError != null && !isNetworkConnectFailure(lastError)) {
                throw lastError
            }
        }
        if (lastError != null) throw lastError
        return false
    }

    private suspend fun connectAutoDiscovered(context: Context): Boolean {
        val discovery = discoveryGateway
        // 1. Check already-discovered mDNS connect endpoint
        val immediate = discovery.state.value.connectEndpoint
        if (immediate != null) {
            val res = runCatching { connectWithCandidates(immediate.host, immediate.port) }
            if (res.getOrDefault(false)) return true
            val err = res.exceptionOrNull()
            if (err != null && !isNetworkConnectFailure(err)) throw err
            // Stale port (e.g. user toggled Wireless Debugging): force fresh NSD connect scan
            discovery.refreshConnectDiscovery()
        } else {
            discovery.startDiscovery(includePairing = false, includeConnect = true)
        }

        // 2. Await resilient NsdManager discovery (without libadb's 127.0.0.1 bind bug)
        val waitedEndpoint = withTimeoutOrNull(3200L) {
            discovery.state.first { it.connectEndpoint != null }.connectEndpoint
        }
        if (waitedEndpoint != null) {
            val res = runCatching { connectWithCandidates(waitedEndpoint.host, waitedEndpoint.port) }
            if (res.getOrDefault(false)) return true
            res.exceptionOrNull()?.let { if (!isNetworkConnectFailure(it)) throw it }
        }

        // 3. Fallback to saved endpoint if still listening (instant when mDNS is blocked by VPN/ROM)
        val savedPort = lastConnectPort
        if (savedPort != null && savedPort in 1..65535) {
            val candidates = LocalEndpointSelector.buildConnectCandidates(lastConnectHost, preferLoopback = true)
            val reachable = LocalEndpointSelector.probeReachableHost(candidates, savedPort, timeoutMs = 450)
            if (reachable != null) {
                val res = runCatching { connectWithCandidates(reachable, savedPort) }
                if (res.getOrDefault(false)) return true
                res.exceptionOrNull()?.let { if (!isNetworkConnectFailure(it)) throw it }
            }
        }

        // 4. Final fallback to libadb's built-in connectTls / autoConnect
        resetConnectionAndShell()
        val tlsAttempt = runCatching { connectTls(context, 3000) }
        if (tlsAttempt.getOrDefault(false) && super.isConnected()) {
            rememberActiveConnectionEndpoint()
            return true
        }
        tlsAttempt.exceptionOrNull()?.let {
            if (it is InterruptedException) {
                Thread.currentThread().interrupt()
            } else if (!isNetworkConnectFailure(it)) {
                throw it
            }
        }

        resetConnectionAndShell()
        val autoAttempt = runCatching { autoConnect(context, 2500) }
        if (autoAttempt.getOrDefault(false) && super.isConnected()) {
            rememberActiveConnectionEndpoint()
            return true
        }
        autoAttempt.exceptionOrNull()?.let {
            if (it is InterruptedException) {
                Thread.currentThread().interrupt()
            }
            throw it
        }
        return false
    }

    private suspend fun attemptSilentReconnect(): Boolean = connectionMutex.withLock {
        val gen = connectionGeneration.get()
        if (intentionallyDisconnected) return@withLock false
        if (super.isConnected()) return@withLock true
        ensureCredentialsLoaded()

        val endpoint = existingDiscoveryOrNull()?.state?.value?.connectEndpoint
        if (endpoint != null) {
            val ok = runCatching { connectWithCandidates(endpoint.host, endpoint.port) }.getOrDefault(false)
            if (connectionGeneration.get() != gen || intentionallyDisconnected) {
                resetConnectionAndShell()
                return@withLock false
            }
            if (ok && super.isConnected()) return@withLock true
        }
        val port = lastConnectPort ?: return@withLock false
        val ok = runCatching { connectWithCandidates(lastConnectHost, port) }.getOrDefault(false)
        if (connectionGeneration.get() != gen || intentionallyDisconnected) {
            resetConnectionAndShell()
            return@withLock false
        }
        ok && super.isConnected()
    }

    private fun rememberActiveConnectionEndpoint() {
        val conn = adbConnection
        val host = conn?.let {
            runCatching {
                val field = it.javaClass.getDeclaredField("mHost").apply { isAccessible = true }
                field.get(it) as? String
            }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: hostAddress?.takeIf { it.isNotBlank() }

        val port = conn?.let {
            runCatching {
                val field = it.javaClass.getDeclaredField("mPort").apply { isAccessible = true }
                field.getInt(it)
            }.getOrNull()
        }?.takeIf { it in 1..65535 }
            ?: existingDiscoveryOrNull()?.state?.value?.connectEndpoint?.port

        if (host != null && port != null && port in 1..65535) {
            rememberConnectedEndpoint(host, port)
        }
    }

    private fun rememberConnectedEndpoint(host: String, port: Int) {
        lastConnectHost = host
        lastConnectPort = port
        prefs.edit()
            .putString(KEY_LAST_HOST, host)
            .putInt(KEY_LAST_PORT, port)
            .apply()
    }

    private fun resetConnectionAndShell() {
        synchronized(resetLock) {
            persistentShell.close()
            runCatching { disconnect() }
        }
    }

    private fun isNetworkConnectFailure(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is ConnectException || cur is SocketTimeoutException) return true
            cur = cur.cause
        }
        return false
    }

    private fun isStreamOrSocketFailure(t: Throwable): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            val msg = cur.message.orEmpty()
            if (cur is IOException || msg.contains("Stream closed", ignoreCase = true)) return true
            cur = cur.cause
        }
        return false
    }

    private fun mapException(t: Throwable): AdbFailureException {
        var cur: Throwable? = t
        while (cur != null) {
            when (cur) {
                is AdbFailureException -> return cur
                is AdbPairingRequiredException -> return AdbFailureException(
                    AdbErrorKind.PAIRING_REQUIRED,
                    "Thiết bị chưa ghép đôi khóa ADB. Hãy ghép đôi bằng mã 6 số trước.",
                    t
                )
                is AdbAuthenticationFailedException -> return AdbFailureException(
                    AdbErrorKind.AUTH_FAILED,
                    "Xác thực khóa RSA thất bại. Hãy hủy ghép đôi cũ trong Gỡ lỗi không dây và ghép lại.",
                    t
                )
                is SSLHandshakeException -> return AdbFailureException(
                    AdbErrorKind.PAIRING_REQUIRED,
                    "Thiết bị yêu cầu ghép đôi mới (TLS handshake bị từ chối).",
                    t
                )
                is SSLProtocolException -> {
                    val m = cur.message.orEmpty()
                    if (m.contains("protocol error", ignoreCase = true) ||
                        m.contains("alert", ignoreCase = true)
                    ) {
                        return AdbFailureException(
                            AdbErrorKind.PAIRING_REQUIRED,
                            "Thiết bị yêu cầu ghép đôi mới (TLS handshake bị từ chối).",
                            t
                        )
                    }
                }
                is SSLException -> {
                    val m = cur.message.orEmpty()
                    if (m.contains("revoked", ignoreCase = true) ||
                        m.contains("certificate", ignoreCase = true) ||
                        m.contains("bad_certificate", ignoreCase = true) ||
                        m.contains("unknown_ca", ignoreCase = true) ||
                        m.contains("handshake", ignoreCase = true) ||
                        m.contains("alert", ignoreCase = true)
                    ) {
                        return AdbFailureException(
                            AdbErrorKind.PAIRING_REQUIRED,
                            "Thiết bị yêu cầu ghép đôi mới (khóa TLS đã bị thu hồi hoặc chưa được tin cậy).",
                            t
                        )
                    }
                }
                is InterruptedException -> {
                    Thread.currentThread().interrupt()
                    return AdbFailureException(
                        AdbErrorKind.TIMEOUT,
                        "Hết thời gian chờ Gỡ lỗi không dây. Hãy kiểm tra Wi-Fi đang bật và Gỡ lỗi không dây đang mở.",
                        t
                    )
                }
                is SocketTimeoutException -> return AdbFailureException(
                    AdbErrorKind.TIMEOUT,
                    "Hết thời gian chờ Gỡ lỗi không dây. Hãy kiểm tra Wi-Fi đang bật và Gỡ lỗi không dây đang mở.",
                    t
                )
                is ConnectException -> return AdbFailureException(
                    AdbErrorKind.CONNECTION_REFUSED,
                    "Không kết nối được tới cổng ADB (${cur.message ?: "Connection refused"}).",
                    t
                )
            }
            if (cur.message?.contains("Stream closed", ignoreCase = true) == true) {
                return AdbFailureException(
                    AdbErrorKind.STREAM_CLOSED,
                    "Luồng ADB bị đóng đột ngột (Stream closed). Đã đặt lại phiên; vui lòng kết nối lại.",
                    t
                )
            }
            cur = cur.cause
        }
        return AdbFailureException(
            AdbErrorKind.UNKNOWN,
            t.message ?: "Lỗi kết nối ADB không xác định.",
            t
        )
    }

    private fun loadOrCreateCredentials(): Pair<PrivateKey, Certificate> {
        if (keyFile.exists() && certFile.exists()) {
            runCatching {
                val kf = KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val cf = CertificateFactory.getInstance("X.509")
                val cert = cf.generateCertificate(ByteArrayInputStream(certFile.readBytes()))
                return priv to cert
            }
        }
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val kp = kpg.generateKeyPair()
        val certDer = MinimalX509.generateSelfSigned(kp.public.encoded, kp.private)
        writeFileAtomically(keyFile, kp.private.encoded)
        writeFileAtomically(certFile, certDer)
        prefs.edit().remove(KEY_HAS_PAIRED).apply()
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certDer))
        return kp.private to cert
    }

    private fun writeFileAtomically(target: File, bytes: ByteArray) {
        val parent = target.parentFile
        parent?.mkdirs()
        val tmp = File(parent, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    companion object {
        private const val ADB_PREFS_NAME = "xach_and_go_adb_prefs"
        private const val KEY_LAST_HOST = "last_adb_host"
        private const val KEY_LAST_PORT = "last_adb_port"
        private const val KEY_HAS_PAIRED = "has_paired_once"
        private const val STREAM_OPEN_TIMEOUT_MS = 8_000L
        private const val PING_TIMEOUT_MS = 1_500L

        private val UNSAFE_SHELL_CHARS = Regex("[;&|\\n\\r`><]|\\$\\(")
        private val ADB_DISABLE_CMD_REGEX =
            Regex("^settings\\s+put\\s+global\\s+(adb_enabled|adb_wifi_enabled)\\s+0$")

        @Volatile
        private var instance: LocalAdbManager? = null

        fun getInstance(context: Context): LocalAdbManager =
            instance ?: synchronized(this) {
                instance ?: LocalAdbManager(context).also { instance = it }
            }

        internal fun isIdempotentReadCommand(command: String): Boolean {
            val c = command.trim()
            if (c.isEmpty()) return false
            if (UNSAFE_SHELL_CHARS.containsMatchIn(c)) return false
            return c.startsWith("pm list ") ||
                c.startsWith("settings get ") ||
                (c.startsWith("dumpsys deviceidle whitelist") && !c.contains("+") && !c.contains("-")) ||
                c.startsWith("echo ") ||
                c.startsWith("getprop ")
        }

        internal fun isStandaloneAdbDisableCommand(command: String): Boolean =
            ADB_DISABLE_CMD_REGEX.matches(command.trim())

        internal fun parseWrappedOutput(raw: String): ShellResult {
            val marker = "__EXIT__:"
            val idx = raw.lastIndexOf(marker)
            return if (idx >= 0) {
                val body = raw.substring(0, idx).trimEnd()
                val code = raw.substring(idx + marker.length).trim().toIntOrNull() ?: 0
                ShellResult(code, body)
            } else {
                ShellResult(0, raw.trimEnd())
            }
        }
    }
}

/**
 * Zero-dependency minimal X.509 v3 DER certificate generator for ADB RSA authentication.
 */
internal object MinimalX509 {
    private val OID_SHA256_WITH_RSA = byteArrayOf(
        0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x0B,
        0x05, 0x00
    )
    private val OID_CN = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03)

    fun generateSelfSigned(publicKeySpki: ByteArray, privateKey: PrivateKey): ByteArray {
        val now = System.currentTimeMillis()
        val notBefore = utcTime(Date(now - 86_400_000L))
        val notAfter = utcTime(Date(now + 10L * 365 * 86_400_000L))

        val cn = "XachAndGo".toByteArray(StandardCharsets.UTF_8)
        val attr = tlv(0x30, OID_CN + tlv(0x0C, cn))
        val rdn = tlv(0x31, attr)
        val name = tlv(0x30, rdn)

        val version = tlv(0xA0, tlv(0x02, byteArrayOf(0x02)))
        val serial = tlv(0x02, BigInteger.valueOf(now).toByteArray())
        val sigAlg = tlv(0x30, OID_SHA256_WITH_RSA)
        val validity = tlv(0x30, notBefore + notAfter)

        val tbs = tlv(0x30, version + serial + sigAlg + name + validity + name + publicKeySpki)
        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(tbs)
        }.sign()

        val sigBits = tlv(0x03, byteArrayOf(0x00) + sig)
        return tlv(0x30, tbs + sigAlg + sigBits)
    }

    private fun utcTime(date: Date): ByteArray {
        val fmt = java.text.SimpleDateFormat("yyMMddHHmmss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        return tlv(0x17, fmt.format(date).toByteArray(StandardCharsets.US_ASCII))
    }

    private fun tlv(tag: Int, value: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = value.size
        when {
            len < 128 -> out.write(len)
            len < 256 -> {
                out.write(0x81)
                out.write(len)
            }
            else -> {
                out.write(0x82)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(value)
        return out.toByteArray()
    }
}
