package vn.xachandgo.adb.adb

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import vn.xachandgo.adb.ui.AppLanguage
import java.util.concurrent.atomic.AtomicLong

sealed interface PairingParseResult {
    data class Valid(val port: Int, val code: String, val host: String? = null) : PairingParseResult
    data class Invalid(val messageVi: String, val messageEn: String) : PairingParseResult
}

/**
 * Parses and validates Wireless Debugging pairing inputs, including pasted "IP:Port" strings
 * and notification RemoteInput replies (either 6-digit code with mDNS port, or "port code").
 */
object PairingInputParser {

    fun parseHostAndPort(raw: String): Pair<String?, Int>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return when {
            trimmed.startsWith("[") -> {
                val closeIdx = trimmed.indexOf(']')
                if (closeIdx <= 1) return null
                val host = trimmed.substring(1, closeIdx).trim().takeIf { it.isNotBlank() } ?: return null
                val rest = trimmed.substring(closeIdx + 1).trim()
                if (!rest.startsWith(":")) return null
                val port = rest.substring(1).trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                host to port
            }
            trimmed.count { it == ':' } == 1 -> {
                val hostPart = trimmed.substringBefore(':').trim()
                val portPart = trimmed.substringAfter(':').trim()
                val port = portPart.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                val host = hostPart.takeIf { it.isNotBlank() }
                host to port
            }
            trimmed.contains(':') -> {
                // Unbracketed multi-colon strings (e.g. bare IPv6) are ambiguous without [host]:port.
                null
            }
            else -> {
                val port = trimmed.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
                null to port
            }
        }
    }

    fun parsePort(raw: String): Int? = parseHostAndPort(raw)?.second

    fun parseCode(raw: String): String? {
        val normalized = raw.trim().replace(" ", "").replace("-", "")
        return if (normalized.length == 6 && normalized.all { it in '0'..'9' }) {
            normalized
        } else {
            null
        }
    }

    fun parseAndValidate(portRaw: String, codeRaw: String): PairingParseResult {
        val (host, port) = parseHostAndPort(portRaw)
            ?: return PairingParseResult.Invalid(
                messageVi = "Vui lòng nhập đúng Cổng (1-65535) hoặc dán dạng IP:Cổng.",
                messageEn = "Please enter a valid Port (1-65535) or paste IP:Port."
            )
        val code = parseCode(codeRaw)
            ?: return PairingParseResult.Invalid(
                messageVi = "Mã ghép đôi phải gồm đúng 6 chữ số.",
                messageEn = "Pairing code must be exactly 6 digits."
            )
        return PairingParseResult.Valid(port = port, code = code, host = host)
    }

    /**
     * Parses a quick notification RemoteInput reply.
     * Supports:
     * - "123456" / "123 456" when mDNS already discovered `discoveredPort`
     * - "37123 123456" / "37123 123 456" / "37123:123456" / "192.168.1.5:37123 123456" / "[fe80::1]:37123 123 456"
     */
    fun parseNotificationReply(
        replyText: String,
        discoveredPort: Int?,
        discoveredHost: String? = null
    ): PairingParseResult {
        val trimmed = replyText.trim()
        if (trimmed.isEmpty()) {
            return PairingParseResult.Invalid(
                messageVi = "Vui lòng nhập mã ghép đôi 6 số.",
                messageEn = "Please enter the 6-digit pairing code."
            )
        }

        val directCode = parseCode(trimmed)
        if (directCode != null) {
            return if (discoveredPort != null && discoveredPort in 1..65535) {
                PairingParseResult.Valid(port = discoveredPort, code = directCode, host = discoveredHost)
            } else {
                PairingParseResult.Invalid(
                    messageVi = "Chưa tự nhận thấy cổng ghép đôi. Hãy giữ hộp thoại mã ghép đôi mở hoặc nhập dạng: Cổng Mã6Số (vd: 37123 123456).",
                    messageEn = "Pairing port not yet detected. Keep the pairing dialog open or enter: Port 6DigitCode (e.g. 37123 123456)."
                )
            }
        }

        val whitespaceParts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (whitespaceParts.size >= 2) {
            val endpointCandidate = whitespaceParts[0]
            val codeCandidate = whitespaceParts.drop(1).joinToString("")
            if (parseHostAndPort(endpointCandidate) != null && parseCode(codeCandidate) != null) {
                return parseAndValidate(endpointCandidate, codeCandidate)
            }
        }

        val lastColon = trimmed.lastIndexOf(':')
        if (lastColon > 0) {
            val left = trimmed.substring(0, lastColon).trim()
            val right = trimmed.substring(lastColon + 1).trim()
            if (parseHostAndPort(left) != null && parseCode(right) != null) {
                return parseAndValidate(left, right)
            }
        }

        return PairingParseResult.Invalid(
            messageVi = "Định dạng chưa đúng. Chỉ cần nhập 6 số (nếu đã thấy cổng) hoặc 'Cổng Mã6Số'.",
            messageEn = "Invalid format. Enter the 6-digit code (if port detected) or 'Port Code'."
        )
    }
}

data class WirelessPairingStatus(
    val isNotificationRunning: Boolean = false,
    val discoveredPairingPort: Int? = null,
    val discoveredConnectPort: Int? = null,
    val isBusy: Boolean = false,
    val isConnected: Boolean = false,
    val statusMessage: String = "",
    val isError: Boolean = false,
    val eventId: Long = 0L
)

/**
 * Process-wide state bus synchronizing Notification Quick Pairing with MainViewModel.
 */
object WirelessPairingBridge {
    private val seq = AtomicLong(0L)
    private val _status = MutableStateFlow(WirelessPairingStatus())
    val status: StateFlow<WirelessPairingStatus> = _status.asStateFlow()

    fun setNotificationRunning(running: Boolean) {
        _status.update {
            it.copy(
                isNotificationRunning = running,
                isBusy = if (running) it.isBusy else false
            )
        }
    }

    fun updateDiscoveredEndpoints(pairingPort: Int?, connectPort: Int?) {
        _status.update {
            it.copy(
                discoveredPairingPort = pairingPort,
                discoveredConnectPort = connectPort
            )
        }
    }

    fun emitProgress(message: String) {
        _status.update {
            it.copy(
                isBusy = true,
                isError = false,
                statusMessage = message,
                eventId = seq.incrementAndGet()
            )
        }
    }

    fun emitResult(connected: Boolean, isError: Boolean, message: String) {
        _status.update {
            it.copy(
                isBusy = false,
                isConnected = connected,
                isError = isError,
                statusMessage = message,
                eventId = seq.incrementAndGet()
            )
        }
    }

    fun reset() {
        _status.value = WirelessPairingStatus()
    }
}

/**
 * Controller executing Wireless ADB pair + auto-connect for Notification Quick Pairing.
 */
class WirelessPairingController(
    private val adb: AdbShellGateway,
    private val bridge: WirelessPairingBridge = WirelessPairingBridge,
    private val postPairConnectDelayMs: Long = 350L
) {
    private val submitMutex = Mutex()

    suspend fun submitPairAndConnect(
        portRaw: String,
        codeRaw: String,
        language: AppLanguage = AppLanguage.VI,
        hostOverride: String? = null
    ): Boolean {
        if (!submitMutex.tryLock()) {
            bridge.emitProgress(
                if (language == AppLanguage.VI) {
                    "Đang xử lý yêu cầu ghép đôi trước đó..."
                } else {
                    "Another pairing attempt is already in progress..."
                }
            )
            return false
        }
        return try {
            val parsed = PairingInputParser.parseAndValidate(portRaw, codeRaw)
            if (parsed is PairingParseResult.Invalid) {
                val msg = if (language == AppLanguage.VI) parsed.messageVi else parsed.messageEn
                bridge.emitResult(connected = false, isError = true, message = msg)
                return false
            }
            executeParsedPairAndConnect(parsed as PairingParseResult.Valid, language, hostOverride)
        } finally {
            submitMutex.unlock()
        }
    }

    suspend fun submitNotificationReply(
        replyText: String,
        discoveredPort: Int?,
        discoveredHost: String?,
        language: AppLanguage = AppLanguage.VI
    ): Boolean {
        if (!submitMutex.tryLock()) {
            bridge.emitProgress(
                if (language == AppLanguage.VI) {
                    "Đang xử lý yêu cầu ghép đôi trước đó..."
                } else {
                    "Another pairing attempt is already in progress..."
                }
            )
            return false
        }
        return try {
            val parsed = PairingInputParser.parseNotificationReply(replyText, discoveredPort, discoveredHost)
            if (parsed is PairingParseResult.Invalid) {
                val msg = if (language == AppLanguage.VI) parsed.messageVi else parsed.messageEn
                bridge.emitResult(connected = false, isError = true, message = msg)
                return false
            }
            executeParsedPairAndConnect(parsed as PairingParseResult.Valid, language, discoveredHost)
        } finally {
            submitMutex.unlock()
        }
    }

    private suspend fun executeParsedPairAndConnect(
        valid: PairingParseResult.Valid,
        language: AppLanguage,
        hostOverride: String?
    ): Boolean {
        bridge.emitProgress(
            if (language == AppLanguage.VI) {
                "Đang ghép đôi cổng ${valid.port}..."
            } else {
                "Pairing on port ${valid.port}..."
            }
        )

        val pairRes = adb.pairLocal(valid.port, valid.code, valid.host ?: hostOverride)
        if (!pairRes.isSuccess || !pairRes.getOrDefault(false)) {
            val detail = pairRes.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                ?: if (language == AppLanguage.VI) {
                    "Ghép đôi thất bại. Hãy giữ hộp thoại mã ghép đôi mở và kiểm tra lại số cổng / mã."
                } else {
                    "Pairing failed. Keep the Android pairing dialog open and verify the port/code."
                }
            bridge.emitResult(connected = false, isError = true, message = detail)
            return false
        }

        bridge.emitProgress(
            if (language == AppLanguage.VI) {
                "Ghép đôi xong! Đang tự kết nối ADB..."
            } else {
                "Paired! Auto-connecting ADB..."
            }
        )

        if (postPairConnectDelayMs > 0L) {
            delay(postPairConnectDelayMs)
        }

        var connectRes = adb.connectLocal(null)
        if (!connectRes.getOrDefault(false) || !adb.isSessionConnected) {
            if (postPairConnectDelayMs > 0L) {
                delay(postPairConnectDelayMs)
            }
            connectRes = adb.connectLocal(null)
        }

        val connected = connectRes.getOrDefault(false) && adb.isSessionConnected
        return if (connected) {
            bridge.emitResult(
                connected = true,
                isError = false,
                message = if (language == AppLanguage.VI) {
                    "Đã ghép đôi và kết nối ADB thành công!"
                } else {
                    "Paired and connected to Wireless ADB!"
                }
            )
            true
        } else {
            val errDetail = connectRes.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                ?: if (language == AppLanguage.VI) {
                    "Đã ghép đôi nhưng chưa tự kết nối được. Hãy quay lại app và bấm Kết nối ngay."
                } else {
                    "Paired, but auto-connect failed. Return to app and tap Connect Now."
                }
            bridge.emitResult(connected = false, isError = true, message = errDetail)
            false
        }
    }
}
