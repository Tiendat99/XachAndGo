package vn.droidtune.adb.core

object ProtectedPackages {
    val CORE_SYSTEM = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.providers.settings",
        "com.android.providers.contacts",
        "com.android.providers.telephony",
        "com.android.shell",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending"
    )
}

enum class SafeActionType {
    DEBLOAT_PACKAGE,
    FREEZE_SUSPEND,
    FIX_GMS_NOTIFICATION,
    FORCE_LOCALE_VI,
    PRIVATE_DNS,
    ANIMATION_SCALE,
    ART_DEXOPT,
    BANKING_HIDE_ADB
}

sealed interface SafetyDecision {
    data object Allowed : SafetyDecision
    data class Blocked(val reason: String) : SafetyDecision
}

/**
 * Fail-Closed Safety Gate: if an operation cannot be verified safe, it is blocked.
 */
object SafetyGate {

    private val PACKAGE_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
    private val DNS_HOST_REGEX = Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(\\.[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)+$")
    private val SCALE_REGEX = Regex("^\\d+(\\.\\d+)?$")

    fun isValidPackageName(pkg: String): Boolean = PACKAGE_REGEX.matches(pkg.trim())

    fun isValidDnsHostname(host: String): Boolean {
        val h = host.trim()
        return h.isEmpty() || (h.length <= 253 && DNS_HOST_REGEX.matches(h))
    }

    fun isValidAnimationScale(scale: String): Boolean {
        val s = scale.trim()
        if (!SCALE_REGEX.matches(s)) return false
        val num = s.toDoubleOrNull() ?: return false
        return num in 0.0..10.0
    }

    fun evaluate(
        action: SafeActionType,
        device: DeviceInfo,
        driver: OemDriver?,
        isAdbConnected: Boolean,
        targetPackage: String? = null,
        removalTier: String = "Recommended",
        targetValue: String? = null
    ): SafetyDecision {
        if (!isAdbConnected) {
            return SafetyDecision.Blocked("Chưa kết nối Gỡ lỗi không dây (ADB).")
        }
        if (!device.isYear2020OrNewer) {
            return SafetyDecision.Blocked("Thiết bị ra mắt trước 2020 (API gốc ${device.firstApiLevel} < 29). Chỉ cho phép chế độ xem để đảm bảo an toàn.")
        }

        return when (action) {
            SafeActionType.DEBLOAT_PACKAGE -> {
                if (driver == null) {
                    return SafetyDecision.Blocked("Chưa tải được hồ sơ máy từ GitHub nên đã khóa tính năng dọn ứng dụng.")
                }
                val pkg = targetPackage.orEmpty().trim()
                if (!isValidPackageName(pkg)) {
                    return SafetyDecision.Blocked("Mã gói ứng dụng không hợp lệ ($pkg).")
                }
                if (pkg in ProtectedPackages.CORE_SYSTEM || pkg in driver.protectedPackages) {
                    return SafetyDecision.Blocked("Gói hệ thống lõi ($pkg) bị khóa cứng để tránh lỗi khởi động.")
                }
                if (!removalTier.equals("Recommended", ignoreCase = true)) {
                    return SafetyDecision.Blocked("Gói thuộc mức '$removalTier' (không phải Khuyên dùng) nên bị khóa để đảm bảo an toàn.")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.FREEZE_SUSPEND -> {
                if (driver == null) {
                    return SafetyDecision.Blocked("Chưa tải được hồ sơ máy nên đã khóa tính năng đóng băng để bảo vệ gói hệ thống.")
                }
                val pkg = targetPackage.orEmpty().trim()
                if (!isValidPackageName(pkg)) {
                    return SafetyDecision.Blocked("Mã gói ứng dụng không hợp lệ ($pkg).")
                }
                if (pkg in ProtectedPackages.CORE_SYSTEM || pkg in driver.protectedPackages) {
                    return SafetyDecision.Blocked("Không được phép đóng băng gói hệ thống lõi ($pkg).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.FIX_GMS_NOTIFICATION -> {
                if (!device.hasGms && (driver == null || !driver.gmsCapable)) {
                    return SafetyDecision.Blocked("Thiết bị không có Dịch vụ Google gốc (ví dụ Huawei nội địa). Không thể sửa thông báo qua ADB.")
                }
                if (targetPackage != null && !isValidPackageName(targetPackage)) {
                    return SafetyDecision.Blocked("Mã gói ứng dụng không hợp lệ ($targetPackage).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.FORCE_LOCALE_VI -> {
                if (driver == null) {
                    return SafetyDecision.Blocked("Chưa có hồ sơ máy xác nhận hệ điều hành hỗ trợ ép ngôn ngữ an toàn.")
                }
                if (!driver.supportsLocaleForce) {
                    return SafetyDecision.Blocked("Hệ điều hành hiện tại không cần hoặc không hỗ trợ ép Tiếng Việt (vi-VN).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.PRIVATE_DNS -> {
                if (targetValue != null && !isValidDnsHostname(targetValue)) {
                    return SafetyDecision.Blocked("Tên miền DNS riêng tư không hợp lệ ($targetValue).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.ANIMATION_SCALE -> {
                if (targetValue != null && !isValidAnimationScale(targetValue)) {
                    return SafetyDecision.Blocked("Giá trị tỉ lệ hiệu ứng không hợp lệ ($targetValue).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.ART_DEXOPT,
            SafeActionType.BANKING_HIDE_ADB -> SafetyDecision.Allowed
        }
    }
}
