package vn.droidtune.adb.adb

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import vn.droidtune.adb.ui.AppLanguage
import java.util.concurrent.atomic.AtomicLong

sealed interface PairingParseResult {
    data class Valid(val port: Int, val code: String) : PairingParseResult
    data class Invalid(val messageVi: String, val messageEn: String) : PairingParseResult
}

/**
 * Parses and validates Wireless Debugging pairing inputs, including pasted "IP:Port" strings.
 */
object PairingInputParser {

    fun parsePort(raw: String): Int? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val portCandidate = if (trimmed.contains(":")) {
            trimmed.substringAfterLast(":").trim()
        } else {
            trimmed
        }
        val port = portCandidate.toIntOrNull() ?: return null
        return port.takeIf { it in 1..65535 }
    }

    fun parseCode(raw: String): String? {
        val normalized = raw.trim().replace(" ", "").replace("-", "")
        return if (normalized.length == 6 && normalized.all { it in '0'..'9' }) {
            normalized
        } else {
            null
        }
    }

    fun parseAndValidate(portRaw: String, codeRaw: String): PairingParseResult {
        val port = parsePort(portRaw)
            ?: return PairingParseResult.Invalid(
                messageVi = "Vui lòng nhập đúng Cổng (1-65535) hoặc dán dạng IP:Cổng.",
                messageEn = "Please enter a valid Port (1-65535) or paste IP:Port."
            )
        val code = parseCode(codeRaw)
            ?: return PairingParseResult.Invalid(
                messageVi = "Mã ghép đôi phải gồm đúng 6 chữ số.",
                messageEn = "Pairing code must be exactly 6 digits."
            )
        return PairingParseResult.Valid(port = port, code = code)
    }
}

data class FloatingBubbleStatus(
    val isRunning: Boolean = false,
    val isExpanded: Boolean = false,
    val isBusy: Boolean = false,
    val isConnected: Boolean = false,
    val statusMessage: String = "",
    val isError: Boolean = false,
    val eventId: Long = 0L
)

/**
 * Process-wide state bus synchronizing the floating pairing bubble service with MainViewModel.
 */
object FloatingPairingBridge {
    private val seq = AtomicLong(0L)
    private val _status = MutableStateFlow(FloatingBubbleStatus())
    val status: StateFlow<FloatingBubbleStatus> = _status.asStateFlow()

    fun setRunning(running: Boolean, expanded: Boolean = false) {
        _status.update {
            it.copy(
                isRunning = running,
                isExpanded = if (running) expanded else false,
                isBusy = if (running) it.isBusy else false
            )
        }
    }

    fun setExpanded(expanded: Boolean) {
        _status.update { it.copy(isExpanded = expanded) }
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
        _status.value = FloatingBubbleStatus()
    }
}

/**
 * Pure controller executing Wireless ADB pair + auto-connect for the floating pairing bubble.
 */
class FloatingPairingController(
    private val adb: AdbShellGateway,
    private val bridge: FloatingPairingBridge = FloatingPairingBridge
) {
    suspend fun submitPairAndConnect(
        portRaw: String,
        codeRaw: String,
        language: AppLanguage = AppLanguage.VI
    ): Boolean {
        val parsed = PairingInputParser.parseAndValidate(portRaw, codeRaw)
        if (parsed is PairingParseResult.Invalid) {
            val msg = if (language == AppLanguage.VI) parsed.messageVi else parsed.messageEn
            bridge.emitResult(connected = false, isError = true, message = msg)
            return false
        }
        parsed as PairingParseResult.Valid

        bridge.emitProgress(
            if (language == AppLanguage.VI) {
                "Đang ghép đôi cổng ${parsed.port}..."
            } else {
                "Pairing on port ${parsed.port}..."
            }
        )

        val pairRes = adb.pairLocal(parsed.port, parsed.code)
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

        val connectRes = adb.connectLocal(null)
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
                    "Đã ghép đôi nhưng chưa tự kết nối được. Hãy quay lại app và bấm Kết nối lại nhanh."
                } else {
                    "Paired, but auto-connect failed. Return to app and tap Auto Reconnect."
                }
            bridge.emitResult(connected = false, isError = true, message = errDetail)
            false
        }
    }
}
