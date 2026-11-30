package vn.droidtune.adb.adb

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

data class ShellResult(
    val exitCode: Int,
    val output: String,
    val error: String = ""
) {
    val isSuccess: Boolean get() = exitCode == 0
}

/**
 * Abstraction over local Wireless ADB shell execution so OptimizationEngine and ViewModel
 * can be verified in deterministic JVM and UI tests without a physical ADB daemon.
 */
interface AdbShellGateway {
    val isSessionConnected: Boolean
    suspend fun pairLocal(port: Int, pairingCode: String): Result<Boolean>
    suspend fun connectLocal(port: Int? = null): Result<Boolean>
    suspend fun exec(command: String): ShellResult
    suspend fun execBatch(commands: List<String>): ShellResult
    fun disconnectSession()
}

/**
 * Standalone Wireless ADB manager built on libadb-android (no Shizuku required).
 * Persists an RSA-2048 keypair and self-signed X.509 certificate in app-private storage.
 */
class LocalAdbManager private constructor(context: Context) : AbsAdbConnectionManager(), AdbShellGateway {

    private val appContext: Context = context.applicationContext
    private val filesDir: File = appContext.filesDir
    private val keyFile = File(filesDir, "adb_private.pk8")
    private val certFile = File(filesDir, "adb_cert.der")

    private val privateKey: PrivateKey
    private val certificate: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        val (key, cert) = loadOrCreateCredentials()
        privateKey = key
        certificate = cert
    }

    override val isSessionConnected: Boolean
        get() = super.isConnected()

    override fun getPrivateKey(): PrivateKey = privateKey

    override fun getCertificate(): Certificate = certificate

    override fun getDeviceName(): String = "DroidTuneVN-${Build.MODEL}"

    override suspend fun pairLocal(port: Int, pairingCode: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching { pair("127.0.0.1", port, pairingCode.trim()) }
    }

    override suspend fun connectLocal(port: Int?): Result<Boolean> = connectLocal(appContext, port)

    suspend fun connectLocal(context: Context, port: Int? = null): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            if (port != null && port > 0) {
                connect("127.0.0.1", port)
            } else {
                autoConnect(context.applicationContext, 6000)
            }
        }
    }

    override suspend fun exec(command: String): ShellResult = withContext(Dispatchers.IO) {
        if (!super.isConnected()) {
            return@withContext ShellResult(-1, "", "Chưa kết nối Gỡ lỗi không dây (ADB).")
        }
        runCatching {
            val wrapped = "sh -c ${shellQuote(command)} 2>&1; echo \"__EXIT__:$?\""
            openStream("shell:$wrapped").use { stream ->
                val raw = stream.openInputStream().bufferedReader(StandardCharsets.UTF_8).readText()
                parseWrappedOutput(raw)
            }
        }.getOrElse { e ->
            ShellResult(-1, "", e.message ?: "Lỗi thực thi lệnh ADB")
        }
    }

    override suspend fun execBatch(commands: List<String>): ShellResult {
        if (commands.isEmpty()) return ShellResult(0, "")
        return exec(commands.joinToString(" && "))
    }

    override fun disconnectSession() {
        runCatching { disconnect() }
    }

    private fun shellQuote(arg: String): String = "'${arg.replace("'", "'\"'\"'")}'"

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
        keyFile.writeBytes(kp.private.encoded)
        certFile.writeBytes(certDer)
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certDer))
        return kp.private to cert
    }

    companion object {
        @Volatile
        private var instance: LocalAdbManager? = null

        fun getInstance(context: Context): LocalAdbManager =
            instance ?: synchronized(this) {
                instance ?: LocalAdbManager(context).also { instance = it }
            }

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

        val cn = "DroidTuneVN".toByteArray(StandardCharsets.UTF_8)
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
