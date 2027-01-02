package vn.xachandgo.adb.features

import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DetectedJunkApp
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.JunkCategory
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.OptimizationPreset
import java.util.Locale

data class DeviceCapabilities(
    val supportedRefreshRatesHz: List<Int> = emptyList(),
    val maxRefreshRateHz: Int? = null,
    val currentRefreshRateHz: Int? = null,
    val supportsWindowBlurs: Boolean = true,
    val supportsRamExpand: Boolean = false,
    val supportsCachedFreezer: Boolean = true,
    val supportsPhantomProcToggle: Boolean = true,
    val supportsEnhancedCpu: Boolean = false,
    val supportsSpeedMode: Boolean = false,
    val supportsAggressiveDoze: Boolean = true,
    val freeStorageGb: Double? = null,
    val totalStorageGb: Double? = null
) {
    /** Best high refresh rate supported by this exact display (e.g., 165, 144, 120, 90), or null if unknown or 60Hz-only. */
    fun recommendedSmoothHz(): Int? {
        if (supportedRefreshRatesHz.isEmpty()) return null
        return supportedRefreshRatesHz.filter { it >= 90 }.maxOrNull()
    }

    fun supportsHzOption(hz: Int): Boolean =
        supportedRefreshRatesHz.isEmpty() || hz in supportedRefreshRatesHz
}

enum class AuditBucket {
    JUNK_AND_BACKGROUND,
    PERFORMANCE_AND_BATTERY,
    NOTIFICATIONS_AND_LOCALE
}

data class AuditRecommendation(
    val id: String,
    val bucket: AuditBucket,
    val titleVi: String,
    val titleEn: String,
    val impactVi: String,
    val impactEn: String,
    val isApplied: Boolean,
    val defaultSelected: Boolean,
    val featureId: FeatureId? = null,
    val tweakId: String? = null,
    val junkEntry: BloatwareEntry? = null,
    val isFreezeJunk: Boolean = false,
    val isBatteryHog: Boolean = false,
    val isTrimCache: Boolean = false
)

data class DeviceAuditReport(
    val scorePercent: Int,
    val capabilities: DeviceCapabilities,
    val detectedJunk: List<DetectedJunkApp>,
    val batteryHogs: List<DetectedJunkApp>,
    val unwhitelistedNotifyApps: List<String>,
    val recommendations: List<AuditRecommendation>,
    val scannedAtMs: Long = System.currentTimeMillis()
) {
    val safeJunkCount: Int get() = detectedJunk.count { it.category == JunkCategory.SAFE_BLOAT }
    private val heuristicJunkCount: Int get() = detectedJunk.count { it.category == JunkCategory.HEURISTIC_AD_TELEMETRY }
    val batteryHogCount: Int get() = batteryHogs.size
    val pendingRecommendations: List<AuditRecommendation> get() = recommendations.filter { !it.isApplied }

    fun summaryLine(language: AppLanguage): String = when (language) {
        AppLanguage.VI -> buildList {
            if (safeJunkCount > 0) add("$safeJunkCount ứng dụng rác")
            if (heuristicJunkCount > 0) add("$heuristicJunkCount app nghi vấn rác")
            if (batteryHogCount > 0) add("$batteryHogCount app tốn pin nền")
            if (recommendations.any { it.isTrimCache && !it.isApplied }) add("bộ nhớ đệm cần dọn")
            val tweakPending = recommendations.count {
                !it.isApplied && it.bucket != AuditBucket.JUNK_AND_BACKGROUND && it.defaultSelected
            }
            if (tweakPending > 0) add("$tweakPending tinh chỉnh đề xuất")
        }.joinToString(" · ").ifBlank { "Thiết bị đã được tối ưu sạch sẽ" }

        AppLanguage.EN -> buildList {
            if (safeJunkCount > 0) add("$safeJunkCount bloatware apps")
            if (heuristicJunkCount > 0) add("$heuristicJunkCount suspect apps")
            if (batteryHogCount > 0) add("$batteryHogCount background hogs")
            if (recommendations.any { it.isTrimCache && !it.isApplied }) add("cache trim pending")
            val tweakPending = recommendations.count {
                !it.isApplied && it.bucket != AuditBucket.JUNK_AND_BACKGROUND && it.defaultSelected
            }
            if (tweakPending > 0) add("$tweakPending smart tweaks")
        }.joinToString(" · ").ifBlank { "Device is clean and well optimized" }
    }
}

/**
 * Synthesizes installed packages, hardware capabilities, live system settings, and driver data
 * into a unified, personalized DeviceAuditReport for 1-tap optimization.
 */
object DeviceAuditScanner {

    val BUILTIN_COVERED_TWEAK_IDS: Set<String> = setOf(
        "disable_window_blurs",
        "captive_portal_off",
        "ram_plus_off"
    )

    fun buildReport(
        device: DeviceInfo,
        driver: OemDriver?,
        preset: OptimizationPreset,
        capabilities: DeviceCapabilities,
        installedPackages: Set<String>,
        thirdPartyPackages: Set<String>,
        disabledPackages: Set<String>,
        frozenPackages: Set<String>,
        restrictedPackages: Set<String>,
        uninstalledUser0Packages: Set<String>,
        prioritizedPackages: Set<String>,
        notificationTargets: List<String>,
        unrestrictedHogPackages: Set<String>,
        featureStatuses: Map<FeatureId, FeatureStatus>,
        tweakStatuses: Map<String, FeatureStatus>,
        includeArt: Boolean = false
    ): DeviceAuditReport {
        val detectedJunk = SmartJunkCatalog.scanInstalledJunk(
            installedPackages = installedPackages,
            thirdPartyPackages = thirdPartyPackages,
            disabledPackages = disabledPackages,
            frozenPackages = frozenPackages,
            uninstalledUser0Packages = uninstalledUser0Packages,
            driver = driver
        )

        val batteryHogs = SmartJunkCatalog.scanBatteryHogs(
            installedPackages = installedPackages,
            disabledPackages = disabledPackages,
            frozenPackages = frozenPackages,
            restrictedPackages = restrictedPackages,
            unrestrictedConfirmed = unrestrictedHogPackages
        )

        val needsNotif = driver?.needsNotificationFix ?: (device.romRegion.name == "CN")
        val unwhitelistedNotify = if ((device.hasGms || driver?.gmsCapable == true) && needsNotif) {
            notificationTargets.filter { it !in prioritizedPackages }
        } else {
            emptyList()
        }

        val recommendations = buildList {
            // 1. Notifications & Locale (when relevant to this ROM)
            val notifStatus = featureStatuses[FeatureId.NOTIFICATIONS]
            if (notifStatus?.phase != ApplyPhase.UNAVAILABLE && notificationTargets.isNotEmpty()) {
                val isApplied = notifStatus?.phase == ApplyPhase.APPLIED && unwhitelistedNotify.isEmpty()
                add(
                    AuditRecommendation(
                        id = "feat_notifications",
                        bucket = AuditBucket.NOTIFICATIONS_AND_LOCALE,
                        titleVi = "Giữ thông báo tức thì (${notificationTargets.size} ứng dụng)",
                        titleEn = "Instant Notifications (${notificationTargets.size} apps)",
                        impactVi = "Ngăn hệ thống bóp thông báo Zalo, Messenger, ngân hàng khi tắt màn hình",
                        impactEn = "Prevents delayed alerts for messaging and banking apps",
                        isApplied = isApplied,
                        defaultSelected = true,
                        featureId = FeatureId.NOTIFICATIONS
                    )
                )
            }

            if (driver?.supportsLocaleForce == true) {
                val localeStatus = featureStatuses[FeatureId.FORCE_LOCALE_VI]
                if (localeStatus?.phase != ApplyPhase.UNAVAILABLE) {
                    add(
                        AuditRecommendation(
                            id = "feat_locale_vi",
                            bucket = AuditBucket.NOTIFICATIONS_AND_LOCALE,
                            titleVi = "Bật Tiếng Việt cho ứng dụng (vi-VN)",
                            titleEn = "Force Vietnamese App Locale (vi-VN)",
                            impactVi = "Tự động chuyển app hỗ trợ đa ngôn ngữ sang Tiếng Việt",
                            impactEn = "Switches supported apps to Vietnamese on CN ROMs",
                            isApplied = localeStatus?.phase == ApplyPhase.APPLIED,
                            defaultSelected = true,
                            featureId = FeatureId.FORCE_LOCALE_VI
                        )
                    )
                }
            }

            // 2. Core Universal System Tweaks
            val dnsApplied = featureStatuses[FeatureId.PRIVATE_DNS]?.phase == ApplyPhase.APPLIED
            add(
                AuditRecommendation(
                    id = "feat_private_dns",
                    bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                    titleVi = "Chặn quảng cáo toàn máy (DNS AdGuard)",
                    titleEn = "System-Wide Ad Blocker (AdGuard DNS)",
                    impactVi = "Chặn quảng cáo trong app, trình duyệt và theo dõi mạng",
                    impactEn = "Blocks in-app ads and trackers via encrypted Private DNS",
                    isApplied = dnsApplied,
                    defaultSelected = false,
                    featureId = FeatureId.PRIVATE_DNS
                )
            )

            val animApplied = featureStatuses[FeatureId.ANIMATION_SCALE]?.phase == ApplyPhase.APPLIED
            add(
                AuditRecommendation(
                    id = "feat_anim_scale",
                    bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                    titleVi = "Tăng tốc hiệu ứng chuyển cảnh (0.5x)",
                    titleEn = "Snappy 0.5x Animations",
                    impactVi = "Mở ứng dụng và chuyển trang nhanh gấp đôi nhưng vẫn mượt mắt",
                    impactEn = "Makes window and app transitions twice as fast",
                    isApplied = animApplied,
                    defaultSelected = true,
                    featureId = FeatureId.ANIMATION_SCALE
                )
            )

            if (device.sdkInt >= 31 && capabilities.supportsWindowBlurs) {
                val blurApplied = featureStatuses[FeatureId.DISABLE_WINDOW_BLURS]?.phase == ApplyPhase.APPLIED
                add(
                    AuditRecommendation(
                        id = "feat_window_blurs",
                        bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                        titleVi = "Giảm tải GPU (Tắt hiệu ứng mờ nền)",
                        titleEn = "Reduce GPU Blur Overhead",
                        impactVi = "Kéo thanh thông báo và đa nhiệm mượt hơn, mát máy hơn",
                        impactEn = "Cuts heavy Gaussian window blur overhead on GPU",
                        isApplied = blurApplied,
                        defaultSelected = preset == OptimizationPreset.SMOOTH,
                        featureId = FeatureId.DISABLE_WINDOW_BLURS
                    )
                )
            }

            // Hardware-aware smooth refresh rate
            val smoothHz = capabilities.recommendedSmoothHz()
            if (smoothHz != null && (preset == OptimizationPreset.SMOOTH || capabilities.maxRefreshRateHz != null)) {
                val refreshApplied = featureStatuses[FeatureId.REFRESH_RATE]?.phase == ApplyPhase.APPLIED
                add(
                    AuditRecommendation(
                        id = "feat_refresh_rate",
                        bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                        titleVi = "Mở khóa tần số quét ${smoothHz}Hz",
                        titleEn = "Prefer Smooth ${smoothHz}Hz Display",
                        impactVi = "Giữ màn hình cuộn mượt tối đa theo phần cứng ${smoothHz}Hz của máy",
                        impactEn = "Keeps display scrolling fluid at hardware ${smoothHz}Hz",
                        isApplied = refreshApplied,
                        defaultSelected = preset == OptimizationPreset.SMOOTH,
                        featureId = FeatureId.REFRESH_RATE
                    )
                )
            }

            // Driver tweaks filtered by hardware/SDK & deduplicated against built-in controls
            driver?.tweaks.orEmpty()
                .filter { device.sdkInt >= it.minSdk }
                .filter { it.id !in BUILTIN_COVERED_TWEAK_IDS }
                .forEach { tweak ->
                    val isApplied = tweakStatuses[tweak.id]?.phase == ApplyPhase.APPLIED
                    val matchesPreset = when (preset) {
                        OptimizationPreset.RECOMMENDED -> tweak.recommendedDefault
                        OptimizationPreset.BATTERY -> tweak.recommendedDefault || tweak.category == "battery"
                        OptimizationPreset.SMOOTH -> tweak.recommendedDefault || tweak.category == "performance" || tweak.category == "display"
                    }
                    add(
                        AuditRecommendation(
                            id = "tweak_${tweak.id}",
                            bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                            titleVi = tweak.titleVi,
                            titleEn = tweak.titleEn,
                            impactVi = tweak.descVi,
                            impactEn = tweak.descEn,
                            isApplied = isApplied,
                            defaultSelected = matchesPreset,
                            tweakId = tweak.id
                        )
                    )
                }

            if (device.sdkInt >= 30 && capabilities.supportsAggressiveDoze) {
                val dozeApplied = featureStatuses[FeatureId.AGGRESSIVE_DOZE]?.phase == ApplyPhase.APPLIED
                add(
                    AuditRecommendation(
                        id = "feat_aggressive_doze",
                        bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                        titleVi = "Ngủ sâu tiết kiệm pin chờ (Fast Doze)",
                        titleEn = "Fast Doze Standby Sleep",
                        impactVi = "Đưa máy vào trạng thái nghỉ sâu sau 5 phút tắt màn hình",
                        impactEn = "Enters deep standby sleep after 5m with screen off",
                        isApplied = dozeApplied,
                        defaultSelected = preset == OptimizationPreset.BATTERY,
                        featureId = FeatureId.AGGRESSIVE_DOZE
                    )
                )
            }

            if (capabilities.supportsRamExpand && featureStatuses[FeatureId.RAM_PLUS_OFF]?.phase != ApplyPhase.UNAVAILABLE) {
                val ramOffApplied = featureStatuses[FeatureId.RAM_PLUS_OFF]?.phase == ApplyPhase.APPLIED
                add(
                    AuditRecommendation(
                        id = "feat_ram_plus_off",
                        bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                        titleVi = "Tắt RAM ảo gây hao mòn bộ nhớ",
                        titleEn = "Disable Virtual RAM Swap",
                        impactVi = "Giảm giật nhẹ và bảo vệ tuổi thọ chip nhớ UFS",
                        impactEn = "Reduces background flash swap wear and micro-stutter",
                        isApplied = ramOffApplied,
                        defaultSelected = false,
                        featureId = FeatureId.RAM_PLUS_OFF
                    )
                )
            }

            val captiveStatus = featureStatuses[FeatureId.CAPTIVE_PORTAL_OFF]
            if (captiveStatus?.phase != ApplyPhase.UNAVAILABLE) {
                add(
                    AuditRecommendation(
                        id = "feat_captive_portal_off",
                        bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                        titleVi = "Tắt kiểm tra cổng Wi-Fi (Captive Portal)",
                        titleEn = "Disable Captive Portal Probe",
                        impactVi = "Giảm kết nối nền kiểm tra mạng và hạn chế dấu chấm than Wi-Fi giả",
                        impactEn = "Reduces background connectivity probes and false Wi-Fi warnings",
                        isApplied = captiveStatus?.phase == ApplyPhase.APPLIED,
                        defaultSelected = false,
                        featureId = FeatureId.CAPTIVE_PORTAL_OFF
                    )
                )
            }

            // Cache trim recommendation
            val trimApplied = featureStatuses[FeatureId.TRIM_CACHES]?.phase == ApplyPhase.APPLIED
            add(
                AuditRecommendation(
                    id = "feat_trim_caches",
                    bucket = AuditBucket.JUNK_AND_BACKGROUND,
                    titleVi = "Dọn sạch bộ nhớ đệm rác toàn máy",
                    titleEn = "Trim System & App Caches",
                    impactVi = capabilities.freeStorageGb?.let {
                        "Giải phóng dung lượng tạm (trống hiện tại ${"%.1f".format(Locale.US, it)} GB)"
                    } ?: "Giải phóng bộ nhớ đệm tạm của các ứng dụng",
                    impactEn = capabilities.freeStorageGb?.let {
                        "Reclaims temporary cached files (${"%.1f".format(Locale.US, it)} GB free)"
                    } ?: "Reclaims temporary cached files across apps",
                    isApplied = trimApplied,
                    defaultSelected = preset == OptimizationPreset.BATTERY || preset == OptimizationPreset.SMOOTH,
                    featureId = FeatureId.TRIM_CACHES,
                    isTrimCache = true
                )
            )

            if (includeArt) {
                val artApplied = featureStatuses[FeatureId.ART_DEXOPT]?.phase == ApplyPhase.APPLIED
                add(
                    AuditRecommendation(
                        id = "feat_art_dexopt",
                        bucket = AuditBucket.PERFORMANCE_AND_BATTERY,
                        titleVi = "Biên dịch mượt ứng dụng (ART)",
                        titleEn = "Optimize App Runtime (ART)",
                        impactVi = "Tối ưu tốc độ mở app sau khi cập nhật (mất 1–2 phút)",
                        impactEn = "Compiles apps ahead of time for smoother launches",
                        isApplied = artApplied,
                        defaultSelected = true,
                        featureId = FeatureId.ART_DEXOPT
                    )
                )
            }

            // 3. Detected Safe Bloat & Heuristic Junk
            detectedJunk.forEach { junk ->
                val isHeuristic = junk.category == JunkCategory.HEURISTIC_AD_TELEMETRY
                add(
                    AuditRecommendation(
                        id = "junk_${junk.pkg}",
                        bucket = AuditBucket.JUNK_AND_BACKGROUND,
                        titleVi = if (isHeuristic) "Đóng băng nghi vấn rác: ${junk.label}" else "Tắt rác: ${junk.label}",
                        titleEn = if (isHeuristic) "Freeze suspect: ${junk.label}" else "Disable bloat: ${junk.label}",
                        impactVi = junk.reasonVi,
                        impactEn = junk.reasonEn,
                        isApplied = false,
                        defaultSelected = !isHeuristic, // Safe verified bloat checked by default; heuristic optional
                        junkEntry = BloatwareEntry(
                            pkg = junk.pkg,
                            label = junk.label,
                            removal = "Recommended",
                            desc = junk.reasonVi
                        ),
                        isFreezeJunk = isHeuristic
                    )
                )
            }

            // 4. Detected Background Battery Hogs (opt-in highlight by default to never miss shopping/ride alerts)
            batteryHogs.forEach { hog ->
                add(
                    AuditRecommendation(
                        id = "hog_${hog.pkg}",
                        bucket = AuditBucket.JUNK_AND_BACKGROUND,
                        titleVi = "Hạn chế chạy nền: ${hog.label}",
                        titleEn = "Restrict background: ${hog.label}",
                        impactVi = hog.reasonVi,
                        impactEn = hog.reasonEn,
                        isApplied = false,
                        defaultSelected = preset == OptimizationPreset.BATTERY,
                        junkEntry = BloatwareEntry(
                            pkg = hog.pkg,
                            label = hog.label,
                            removal = "Advanced",
                            desc = hog.reasonVi
                        ),
                        isBatteryHog = true
                    )
                )
            }
        }

        val scoreItems = recommendations.filter { it.defaultSelected || it.isApplied }
        val scorePercent = if (scoreItems.isEmpty()) {
            100
        } else {
            val done = scoreItems.count { it.isApplied }
            ((done * 100) / scoreItems.size).coerceIn(0, 100)
        }

        return DeviceAuditReport(
            scorePercent = scorePercent,
            capabilities = capabilities,
            detectedJunk = detectedJunk,
            batteryHogs = batteryHogs,
            unwhitelistedNotifyApps = unwhitelistedNotify,
            recommendations = recommendations
        )
    }

    private val REFRESH_RATE_REGEX = Regex(
        "\\b(?:fps|refreshRate|vsyncRate|renderFrameRate)\\s*[=:]\\s*(\\d+(?:\\.\\d+)?)",
        RegexOption.IGNORE_CASE
    )

    fun parseSupportedRefreshRates(dumpsysDisplayOutput: String): List<Int> {
        if (dumpsysDisplayOutput.isBlank()) return emptyList()
        val found = sortedSetOf<Int>()
        REFRESH_RATE_REGEX.findAll(dumpsysDisplayOutput).forEach { match ->
            val fps = match.groupValues[1].toDoubleOrNull() ?: return@forEach
            val snapped = when {
                fps in 58.0..62.0 -> 60
                fps in 73.0..77.0 -> 75
                fps in 88.0..92.0 -> 90
                fps in 98.0..102.0 -> 100
                fps in 118.0..122.0 -> 120
                fps in 140.0..146.0 -> 144
                fps in 162.0..168.0 -> 165
                fps in 182.0..188.0 -> 185
                else -> null
            }
            if (snapped != null) found += snapped
        }
        return found.toList()
    }
}
