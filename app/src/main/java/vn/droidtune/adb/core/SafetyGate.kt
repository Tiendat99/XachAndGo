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
    APPLY_DRIVER_TWEAK,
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
    private val SAFE_ROLLBACK_VAL_REGEX = Regex("^[a-zA-Z0-9._,-]+$")

    private val ALLOWED_BINARY_FLAGS = setOf("0", "1")
    private val ALLOWED_TWEAK_SETTINGS: Map<Pair<String, String>, (String) -> Boolean> = mapOf(
        ("global" to "ble_scan_always_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "wifi_scan_always_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "wifi_scan_throttle_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "activity_starts_logging_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "cached_apps_freezer") to { it in setOf("enabled", "disabled", "device_default") },
        ("global" to "settings_enable_monitor_phantom_procs") to { it in setOf("false", "true") },
        ("global" to "adaptive_battery_management_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "app_standby_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "app_auto_restriction_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "personalized_ad_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "sem_enhanced_cpu_responsiveness") to { it in ALLOWED_BINARY_FLAGS },
        ("secure" to "upload_log_pref") to { it in ALLOWED_BINARY_FLAGS },
        ("secure" to "speed_mode_enable") to { it in ALLOWED_BINARY_FLAGS },
        ("secure" to "send_action_app_error") to { it in ALLOWED_BINARY_FLAGS },
        ("secure" to "long_press_timeout") to { (it.toIntOrNull() ?: -1) in 150..1000 },
        ("secure" to "multi_press_timeout") to { (it.toIntOrNull() ?: -1) in 150..1000 },
        ("system" to "nearby_scanning_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("system" to "samsung_errorlog_agree") to { it in ALLOWED_BINARY_FLAGS },
        ("system" to "send_security_reports") to { it in ALLOWED_BINARY_FLAGS }
    )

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

    fun isValidSettingKey(namespace: String, key: String): Boolean =
        (namespace.trim() to key.trim()) in ALLOWED_TWEAK_SETTINGS

    fun isValidTweakSetting(namespace: String, key: String, value: String): Boolean {
        val validator = ALLOWED_TWEAK_SETTINGS[namespace.trim() to key.trim()] ?: return false
        return validator(value.trim())
    }

    fun isValidRollbackSettingValue(value: String): Boolean =
        SAFE_ROLLBACK_VAL_REGEX.matches(value.trim())

    fun evaluate(
        action: SafeActionType,
        device: DeviceInfo,
        driver: OemDriver?,
        isAdbConnected: Boolean,
        targetPackage: String? = null,
        removalTier: String = "Recommended",
        targetValue: String? = null,
        tweak: DriverTweak? = null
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

            SafeActionType.APPLY_DRIVER_TWEAK -> {
                if (driver == null) {
                    return SafetyDecision.Blocked("Chưa tải được hồ sơ máy xác thực danh sách tinh chỉnh.")
                }
                if (tweak == null || tweak.settings.isEmpty()) {
                    return SafetyDecision.Blocked("Tinh chỉnh không hợp lệ hoặc thiếu thông số.")
                }
                if (device.sdkInt < tweak.minSdk) {
                    return SafetyDecision.Blocked("Tinh chỉnh '${tweak.id}' yêu cầu Android SDK ${tweak.minSdk}+.")
                }
                val invalidSetting = tweak.settings.firstOrNull {
                    !isValidTweakSetting(it.namespace, it.key, it.value)
                }
                if (invalidSetting != null) {
                    return SafetyDecision.Blocked(
                        "Thông số tinh chỉnh không nằm trong danh sách an toàn (${invalidSetting.namespace}/${invalidSetting.key})."
                    )
                }
                SafetyDecision.Allowed
            }

            SafeActionType.ART_DEXOPT,
            SafeActionType.BANKING_HIDE_ADB -> SafetyDecision.Allowed
        }
    }
}
