package vn.xachandgo.adb.ui

import vn.xachandgo.adb.core.GitHubDriverLoader
import vn.xachandgo.adb.core.OemDriver

internal object UiErrorFormatter {

    private val RAW_TECH_MARKERS = listOf(
        "SecurityException",
        "WRITE_SECURE_SETTINGS",
        "Permission denial",
        "Missing tweak",
        "java.lang.",
        "android.os.",
        "Exception occurred while executing"
    )

    fun isPermissionError(raw: String): Boolean =
        raw.contains("SecurityException", ignoreCase = true) ||
            raw.contains("WRITE_SECURE_SETTINGS", ignoreCase = true) ||
            raw.contains("Permission denial", ignoreCase = true) ||
            raw.contains("no root permission", ignoreCase = true)

    fun isAllowedDriverUrl(urlString: String): Boolean {
        val trimmed = urlString.trim()
        if (trimmed.isBlank()) return false
        return GitHubDriverLoader.isAllowedDriverUrl(trimmed)
    }

    fun truncateLogLine(msg: String, maxLineChars: Int = 220, maxTotalChars: Int = 500): String {
        val single = msg.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" | ") { if (it.length > maxLineChars) it.take(maxLineChars) + "…" else it }
        return if (single.length > maxTotalChars) single.take(maxTotalChars) + "…" else single
    }

    fun enrichSecurityExceptionHint(raw: String, driver: OemDriver?, lang: AppLanguage): String {
        if (!isPermissionError(raw)) return raw
        val id = driver?.id.orEmpty()
        val hint = when {
            id.startsWith("xiaomi") -> if (lang == AppLanguage.VI) {
                "Gợi ý Xiaomi/HyperOS: Bật thêm 'Gỡ lỗi USB (Cài đặt bảo mật)' trong Tùy chọn nhà phát triển."
            } else {
                "Xiaomi tip: Enable 'USB debugging (Security settings)' in Developer Options."
            }
            id.startsWith("oppo") -> if (lang == AppLanguage.VI) {
                "Gợi ý OPPO/realme: Bật 'Tắt giám sát quyền' trong Tùy chọn nhà phát triển."
            } else {
                "OPPO/realme tip: Enable 'Disable permission monitoring' in Developer Options."
            }
            id.startsWith("vivo") -> if (lang == AppLanguage.VI) {
                "Gợi ý vivo/OriginOS: Một số ứng dụng hệ thống được hãng khóa bảo vệ không thể tắt hoàn toàn không root; hãy dùng Đóng băng hoặc Hạn chế chạy nền."
            } else {
                "vivo/OriginOS tip: Some OEM system packages block disable without root; use Freeze or Restrict Background instead."
            }
            id.startsWith("honor") || id.startsWith("huawei") -> if (lang == AppLanguage.VI) {
                "Gợi ý HONOR/Huawei: Bật 'Cho phép cài đặt ADB ở chế độ chỉ sạc' và dùng Đóng băng nếu gói bị khóa."
            } else {
                "HONOR/Huawei tip: Enable ADB permissions in Developer Options or use Freeze for locked packages."
            }
            else -> ""
        }
        return if (hint.isNotBlank() && !raw.contains(hint)) "$raw\n$hint" else raw
    }

    fun buildFriendlyError(
        title: String,
        rawDetail: String,
        driver: OemDriver?,
        lang: AppLanguage,
        source: String,
        defaultAction: ErrorSuggestedAction = ErrorSuggestedAction.NONE
    ): AppErrorInfo {
        val normalizedRaw = rawDetail.replace(Regex(":\\s*\\n+"), ": ")
        val enriched = enrichSecurityExceptionHint(normalizedRaw, driver, lang)
        val isPermError = isPermissionError(normalizedRaw)
        val lines = enriched.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        val genericPermMsg = if (lang == AppLanguage.VI) {
            "Thiết bị từ chối quyền thao tác. Hãy kiểm tra Tùy chọn nhà phát triển."
        } else {
            "Permission denied by device. Please check Developer Options."
        }
        val genericTechMsg = if (lang == AppLanguage.VI) {
            "Thao tác chưa hoàn tất. Nhấn 'Chi tiết' để xem nguyên nhân kỹ thuật."
        } else {
            "Action did not complete. Tap 'Details' for technical info."
        }

        val conciseSummary = when {
            isPermError -> {
                val tip = lines.lastOrNull { it.contains("Gợi ý", ignoreCase = true) || it.contains("tip:", ignoreCase = true) }
                (tip?.take(140)) ?: genericPermMsg
            }
            else -> {
                val cleanFirst = lines.firstOrNull { line ->
                    RAW_TECH_MARKERS.none { marker -> line.contains(marker, ignoreCase = true) } &&
                        !line.startsWith("at ")
                }
                when {
                    cleanFirst == null -> genericTechMsg
                    lines.size > 1 -> "${cleanFirst.take(95)} (+${lines.size - 1})"
                    else -> cleanFirst.take(130)
                }
            }
        }
        return AppErrorInfo(
            title = title,
            message = conciseSummary,
            technicalDetails = enriched,
            suggestedAction = if (isPermError) ErrorSuggestedAction.OPEN_DEV_OPTIONS else defaultAction,
            source = source
        )
    }
}
