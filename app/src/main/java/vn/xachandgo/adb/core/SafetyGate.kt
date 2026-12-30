package vn.xachandgo.adb.core

import java.util.Locale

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

    val ESSENTIAL_PROTECTED: Set<String> = CORE_SYSTEM + setOf(
        // WebView & browsers
        "com.google.android.webview",
        "com.android.webview",
        "com.android.chrome",
        // Critical Android system services & permission/storage/connectivity stacks
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.telecom",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.android.documentsui",
        "com.google.android.documentsui",
        "com.android.externalstorage",
        "com.android.providers.downloads",
        "com.android.providers.media",
        "com.google.android.providers.media.module",
        "com.android.bluetooth",
        "com.android.nfc",
        "com.android.keychain",
        "com.android.certinstaller",
        "com.android.captiveportallogin",
        "com.google.android.captiveportallogin",
        "com.android.networkstack",
        "com.google.android.networkstack",
        // Keyboards / IMEs
        "com.android.inputmethod.latin",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.sohu.inputmethod.sogou.xiaomi",
        "com.baidu.input_mi",
        "com.iflytek.inputmethod.miui",
        "com.vng.inputmethod.labankey",
        "com.touchtype.swiftkey",
        // Launchers
        "com.sec.android.app.launcher",
        "com.miui.home",
        "com.oppo.launcher",
        "com.android.launcher",
        "com.bbk.launcher2",
        "com.zui.launcher",
        "com.hihonor.android.launcher",
        "com.huawei.android.launcher",
        "com.google.android.apps.nexuslauncher",
        "com.transsion.XOSLauncher",
        "com.transsion.hilauncher",
        // Dialer, Messaging & Camera
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.camera",
        "com.sec.android.app.camera",
        "com.google.android.GoogleCamera",
        // OEM security / battery managers & accessibility
        "com.miui.securitycenter",
        "com.coloros.safecenter",
        "com.oplus.battery",
        "com.iqoo.secure",
        "com.samsung.android.lool",
        "com.samsung.android.knox.containercore",
        "com.zui.safecenter",
        "com.hihonor.systemmanager",
        "com.huawei.systemmanager",
        "com.google.android.marvin.talkback",
        // National ID, self-protection, and Vietnamese banking / e-wallet apps
        "com.vnid",
        "vn.xachandgo.adb",
        "com.VCB",
        "vn.com.techcombank.bb.app",
        "com.mbmobile",
        "com.vnpay.bidv",
        "mobile.acb.com.vn",
        "com.tpb.mb.gprsandroid",
        "com.vnpay.vpbankonline",
        "xyz.be.cake",
        "com.vietinbank.ipay",
        "com.vnpay.Agribank3g",
        "com.sacombank.ewallet",
        "com.vib.myvib2",
        "com.vnpay.hdbank",
        "vn.shb.mbanking",
        "vn.com.msb.smartBanking",
        "com.ocb.omni",
        "vn.com.seabank.mb1",
        "com.vnpay.EximBankOmni",
        "vn.com.lpb.lienviet24h",
        "com.mservice.momotransfer",
        "vn.com.vng.zalopay",
        "com.airpay.vn",
        "com.bplus.vtpay",
        "vnptpay.vnptmedia.vnpt.com.vnptpay"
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
    BANKING_HIDE_ADB,
    TRIM_CACHES,
    REFRESH_RATE,
    DISPLAY_DENSITY,
    FIXED_PERFORMANCE_MODE,
    APP_STANDBY_BUCKET,
    DEVICE_CONFIG_DOZE,
    GRANT_RESTRICTED_SETTINGS,
    SYSTEM_SETTING_TWEAK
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
    private val VALID_STANDBY_BUCKETS = setOf("active", "working_set", "frequent", "rare", "restricted")
    private val ALLOWED_DOZE_KEYS = mapOf(
        "light_after_inactive_to" to (0..3_600_000),
        "inactive_to" to (0..3_600_000),
        "sensing_to" to (0..3_600_000),
        "locating_to" to (0..3_600_000)
    )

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
        ("global" to "enhanced_processing") to { it in setOf("0", "1", "2") },
        ("global" to "disable_window_blurs") to { it in ALLOWED_BINARY_FLAGS },
        ("global" to "ram_expand_size") to { it in setOf("0", "1024", "2048", "4096", "6144", "8192") },
        ("global" to "captive_portal_mode") to { it in setOf("0", "1", "2") },
        ("global" to "stay_on_while_plugged_in") to { it in setOf("0", "1", "2", "3", "7") },
        ("secure" to "upload_log_pref") to { it in ALLOWED_BINARY_FLAGS },
        ("secure" to "upload_deferred_log_files_allowed") to { it in ALLOWED_BINARY_FLAGS },
        ("secure" to "speed_mode_enable") to { it in ALLOWED_BINARY_FLAGS },
        ("secure" to "send_action_app_error") to { it in ALLOWED_BINARY_FLAGS },
        ("secure" to "tap_duration_threshold") to { it in setOf("0", "0.0", "0.1") },
        ("secure" to "long_press_timeout") to { (it.toIntOrNull() ?: -1) in 150..1000 },
        ("secure" to "multi_press_timeout") to { (it.toIntOrNull() ?: -1) in 150..1000 },
        ("system" to "nearby_scanning_enabled") to { it in ALLOWED_BINARY_FLAGS },
        ("system" to "samsung_errorlog_agree") to { it in ALLOWED_BINARY_FLAGS },
        ("system" to "send_security_reports") to { it in ALLOWED_BINARY_FLAGS },
        ("system" to "min_refresh_rate") to { isValidRefreshRate(it) },
        ("system" to "peak_refresh_rate") to { isValidRefreshRate(it) },
        ("system" to "font_scale") to { isValidFontScale(it) }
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

    fun isValidRefreshRate(rate: String): Boolean {
        val r = rate.trim()
        if (r.isEmpty() || r.equals("default", ignoreCase = true) || r == "0" || r == "0.0") return true
        if (!SCALE_REGEX.matches(r)) return false
        val num = r.toDoubleOrNull() ?: return false
        return num in 24.0..240.0
    }

    fun isValidFontScale(scale: String): Boolean {
        val s = scale.trim()
        if (!SCALE_REGEX.matches(s)) return false
        val num = s.toDoubleOrNull() ?: return false
        return num in 0.85..1.30
    }

    fun isValidDisplayDensity(density: String): Boolean {
        val d = density.trim()
        if (d.equals("reset", ignoreCase = true)) return true
        val num = d.toIntOrNull() ?: return false
        return num in 120..640
    }

    fun isValidStandbyBucket(bucket: String): Boolean =
        bucket.trim().lowercase(Locale.ROOT) in VALID_STANDBY_BUCKETS

    fun isValidDozeConfig(key: String, value: String): Boolean {
        val range = ALLOWED_DOZE_KEYS[key.trim()] ?: return false
        val num = value.trim().toIntOrNull() ?: return false
        return num in range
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
                if (pkg in ProtectedPackages.ESSENTIAL_PROTECTED || pkg in driver.protectedPackages) {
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
                if (pkg in ProtectedPackages.ESSENTIAL_PROTECTED || pkg in driver.protectedPackages) {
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
                if (targetValue == null || !isValidDnsHostname(targetValue)) {
                    return SafetyDecision.Blocked("Tên miền DNS riêng tư không hợp lệ (${targetValue ?: "null"}).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.ANIMATION_SCALE -> {
                if (targetValue == null || !isValidAnimationScale(targetValue)) {
                    return SafetyDecision.Blocked("Giá trị tỉ lệ hiệu ứng không hợp lệ (${targetValue ?: "null"}).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.APPLY_DRIVER_TWEAK -> {
                if (driver == null) {
                    return SafetyDecision.Blocked("Chưa tải được hồ sơ máy xác thực danh sách tinh chỉnh.")
                }
                validateTweak(device, tweak)
            }

            SafeActionType.ART_DEXOPT,
            SafeActionType.BANKING_HIDE_ADB,
            SafeActionType.TRIM_CACHES -> SafetyDecision.Allowed

            SafeActionType.REFRESH_RATE -> {
                val raw = targetValue?.trim().orEmpty()
                if (raw.isEmpty()) {
                    return SafetyDecision.Blocked("Tần số quét màn hình không được để trống.")
                }
                val parts = raw.split("|")
                if (parts.size !in 1..2 || parts.any { it.trim().isEmpty() || !isValidRefreshRate(it) }) {
                    return SafetyDecision.Blocked("Tần số quét màn hình không hợp lệ ($raw).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.DISPLAY_DENSITY -> {
                val d = targetValue.orEmpty().trim()
                if (!isValidDisplayDensity(d)) {
                    return SafetyDecision.Blocked("Giá trị DPI không nằm trong ngưỡng an toàn 120..640 ($d).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.FIXED_PERFORMANCE_MODE -> {
                if (device.sdkInt < 30) {
                    return SafetyDecision.Blocked("Chế độ hiệu năng cố định yêu cầu Android 11 (SDK 30+).")
                }
                val v = targetValue.orEmpty().trim().lowercase(Locale.ROOT)
                if (v !in setOf("true", "false")) {
                    return SafetyDecision.Blocked("Tham số chế độ hiệu năng không hợp lệ ($v).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.APP_STANDBY_BUCKET -> {
                val pkg = targetPackage.orEmpty().trim()
                if (!isValidPackageName(pkg)) {
                    return SafetyDecision.Blocked("Mã gói ứng dụng không hợp lệ ($pkg).")
                }
                val bucket = targetValue.orEmpty().trim().lowercase(Locale.ROOT)
                if (!isValidStandbyBucket(bucket)) {
                    return SafetyDecision.Blocked("Mức giới hạn nền không hợp lệ ($bucket).")
                }
                val isRestrictive = bucket == "restricted" || bucket == "rare"
                if (isRestrictive) {
                    if (driver == null) {
                        return SafetyDecision.Blocked("Chưa tải hồ sơ máy nên đã khóa giới hạn chạy nền.")
                    }
                    if (pkg in ProtectedPackages.ESSENTIAL_PROTECTED || pkg in driver.protectedPackages) {
                        return SafetyDecision.Blocked("Không được phép giới hạn chạy nền gói hệ thống lõi ($pkg).")
                    }
                }
                SafetyDecision.Allowed
            }

            SafeActionType.DEVICE_CONFIG_DOZE -> {
                if (device.sdkInt < 30) {
                    return SafetyDecision.Blocked("Tinh chỉnh Doze qua device_config yêu cầu Android 11 (SDK 30+).")
                }
                val mode = targetValue.orEmpty().trim().lowercase(Locale.ROOT)
                if (mode !in setOf("aggressive", "default")) {
                    return SafetyDecision.Blocked("Chế độ Doze không hợp lệ ($mode).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.GRANT_RESTRICTED_SETTINGS -> {
                if (device.sdkInt < 33) {
                    return SafetyDecision.Blocked("Tính năng mở khóa Cài đặt bị hạn chế chỉ cần trên Android 13+ (SDK 33+).")
                }
                val pkg = targetPackage.orEmpty().trim()
                if (!isValidPackageName(pkg)) {
                    return SafetyDecision.Blocked("Mã gói ứng dụng không hợp lệ ($pkg).")
                }
                if (pkg in ProtectedPackages.ESSENTIAL_PROTECTED || pkg in driver?.protectedPackages.orEmpty()) {
                    return SafetyDecision.Blocked("Không thay đổi quyền này cho gói hệ thống ($pkg).")
                }
                SafetyDecision.Allowed
            }

            SafeActionType.SYSTEM_SETTING_TWEAK -> validateTweak(device, tweak)
        }
    }

    private fun validateTweak(device: DeviceInfo, tweak: DriverTweak?): SafetyDecision {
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
        return SafetyDecision.Allowed
    }
}
