package vn.xachandgo.adb.features

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.DriverTweakSetting
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.testutil.TestFixtures
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.OptimizationPreset

class DeviceAuditScannerTest {

    @Test
    fun `parseSupportedRefreshRates extracts unique snapped hardware Hz rates`() {
        val sampleDumpsys = """
            DisplayDeviceInfo{"Built-in Screen": uniqueId="local:0"}
            supportedModes [
              DisplayMode{id=1, width=1080, height=2400, fps=120.00001},
              DisplayMode{id=2, width=1080, height=2400, fps=90.00000},
              DisplayMode{id=3, width=1080, height=2400, fps=59.94006}
            ]
        """.trimIndent()
        assertEquals(listOf(60, 90, 120), DeviceAuditScanner.parseSupportedRefreshRates(sampleDumpsys))

        val panel60Only = "supportedModes [DisplayMode{id=1, width=1080, height=2400, fps=60.0}]"
        val caps60 = DeviceCapabilities(supportedRefreshRatesHz = DeviceAuditScanner.parseSupportedRefreshRates(panel60Only))
        assertNull(caps60.recommendedSmoothHz())
        assertTrue(caps60.supportsHzOption(60))
        assertFalse(caps60.supportsHzOption(120))
    }

    @Test
    fun `buildReport tailors recommendations to hardware, ROM region, and installed junk`() {
        val ramPlusTweak = DriverTweak(
            id = "ram_plus_off",
            category = "battery",
            titleVi = "Tắt RAM ảo",
            titleEn = "Disable Virtual RAM",
            descVi = "",
            descEn = "",
            settings = listOf(DriverTweakSetting("global", "ram_expand_size", "0"))
        )
        val driver = TestFixtures.samsungGlobalDriver(
            tweaks = listOf(TestFixtures.sampleBleTweak(), ramPlusTweak)
        )
        val caps = DeviceCapabilities(
            supportedRefreshRatesHz = listOf(60, 90),
            maxRefreshRateHz = 90,
            supportsWindowBlurs = true,
            supportsRamExpand = false,
            freeStorageGb = 32.5
        )
        val report = DeviceAuditScanner.buildReport(
            device = TestFixtures.device(manufacturer = "Google", brand = "google", romRegion = RomRegion.GLOBAL, sdkInt = 34),
            driver = driver,
            preset = OptimizationPreset.SMOOTH,
            capabilities = caps,
            installedPackages = setOf("com.facebook.services", "com.shopee.vn", "com.zing.zalo"),
            thirdPartyPackages = setOf("com.shopee.vn", "com.zing.zalo"),
            disabledPackages = emptySet(),
            frozenPackages = emptySet(),
            restrictedPackages = emptySet(),
            uninstalledUser0Packages = emptySet(),
            prioritizedPackages = emptySet(),
            notificationTargets = emptyList(),
            unrestrictedHogPackages = setOf("com.shopee.vn"),
            featureStatuses = mapOf(
                FeatureId.NOTIFICATIONS to FeatureStatus(ApplyPhase.UNAVAILABLE),
                FeatureId.PRIVATE_DNS to FeatureStatus(ApplyPhase.NOT_APPLIED),
                FeatureId.ANIMATION_SCALE to FeatureStatus(ApplyPhase.APPLIED),
                FeatureId.DISABLE_WINDOW_BLURS to FeatureStatus(ApplyPhase.NOT_APPLIED)
            ),
            tweakStatuses = mapOf("ble_scan_off" to FeatureStatus(ApplyPhase.NOT_APPLIED))
        )

        // RAM Plus hidden when device does not support ram_expand_size
        assertFalse(report.recommendations.any { it.tweakId == "ram_plus_off" || it.featureId == FeatureId.RAM_PLUS_OFF })
        // SMOOTH preset selects 90Hz (actual hardware max) instead of blind 120Hz
        val refreshRec = report.recommendations.firstOrNull { it.featureId == FeatureId.REFRESH_RATE }
        assertTrue(refreshRec != null && refreshRec.titleEn.contains("90Hz") && refreshRec.defaultSelected)
        // Universal bloat and battery hog detected
        assertEquals(1, report.safeJunkCount)
        assertEquals(1, report.batteryHogCount)
        // PRIVATE_DNS (AdGuard) and CAPTIVE_PORTAL_OFF are opt-in in Smart Audit
        val dnsRec = report.recommendations.firstOrNull { it.featureId == FeatureId.PRIVATE_DNS }
        assertTrue(dnsRec != null && !dnsRec.defaultSelected)
        val captiveRec = report.recommendations.firstOrNull { it.featureId == FeatureId.CAPTIVE_PORTAL_OFF }
        assertTrue(captiveRec != null && !captiveRec.defaultSelected)
        // EN descriptions match VI parity for 5m Doze and free GB
        val trimRec = report.recommendations.firstOrNull { it.isTrimCache }
        assertTrue(trimRec != null && trimRec.impactEn.contains("32.5 GB"))
    }

    @Test
    fun `recommendedSmoothHz returns null when supported list is empty`() {
        val unknownCaps = DeviceCapabilities(supportedRefreshRatesHz = emptyList())
        assertNull(unknownCaps.recommendedSmoothHz())
    }

    @Test
    fun `parseSupportedRefreshRates supports 75 100 165Hz and ignores noisy log numbers`() {
        val dumpsys = """
            Log line dropped fps 120 frames during animation
            otherMetric=144
            DisplayMode{id=1, fps=75.0}
            DisplayMode{id=2, refreshRate: 100.0}
            DisplayMode{id=3, vsyncRate=165.0}
            DisplayMode{id=4, renderFrameRate=120.0}
        """.trimIndent()
        assertEquals(listOf(75, 100, 120, 165), DeviceAuditScanner.parseSupportedRefreshRates(dumpsys))
    }

    @Test
    fun `scorePercent is 100 when empty and notifications omitted when targets empty`() {
        val report = DeviceAuditScanner.buildReport(
            device = TestFixtures.device(manufacturer = "Google", brand = "google", romRegion = RomRegion.GLOBAL, sdkInt = 29),
            driver = null,
            preset = OptimizationPreset.RECOMMENDED,
            capabilities = DeviceCapabilities(supportedRefreshRatesHz = emptyList(), supportsWindowBlurs = false, supportsRamExpand = false),
            installedPackages = emptySet(),
            thirdPartyPackages = emptySet(),
            disabledPackages = emptySet(),
            frozenPackages = emptySet(),
            restrictedPackages = emptySet(),
            uninstalledUser0Packages = emptySet(),
            prioritizedPackages = emptySet(),
            notificationTargets = emptyList(),
            unrestrictedHogPackages = emptySet(),
            featureStatuses = mapOf(
                FeatureId.NOTIFICATIONS to FeatureStatus(ApplyPhase.NOT_APPLIED),
                FeatureId.PRIVATE_DNS to FeatureStatus(ApplyPhase.APPLIED),
                FeatureId.ANIMATION_SCALE to FeatureStatus(ApplyPhase.APPLIED),
                FeatureId.TRIM_CACHES to FeatureStatus(ApplyPhase.APPLIED)
            ),
            tweakStatuses = emptyMap()
        )
        assertFalse(report.recommendations.any { it.featureId == FeatureId.NOTIFICATIONS })
        assertEquals(100, report.scorePercent)

        val emptyScoreReport = report.copy(
            recommendations = emptyList()
        )
        assertEquals(100, emptyScoreReport.scorePercent)

        val heuristicReport = report.copy(
            detectedJunk = listOf(
                vn.xachandgo.adb.core.DetectedJunkApp(
                    pkg = "com.ads.tracker",
                    label = "Ad Tracker",
                    category = vn.xachandgo.adb.core.JunkCategory.HEURISTIC_AD_TELEMETRY,
                    reasonVi = "Theo dõi",
                    reasonEn = "Telemetry",
                    recommendedAction = vn.xachandgo.adb.core.JunkRecommendedAction.FREEZE_SAFE
                )
            ),
            recommendations = listOf(
                AuditRecommendation(
                    id = "feat_trim_caches",
                    bucket = AuditBucket.JUNK_AND_BACKGROUND,
                    titleVi = "Dọn cache",
                    titleEn = "Trim cache",
                    impactVi = "",
                    impactEn = "",
                    isApplied = false,
                    defaultSelected = false,
                    isTrimCache = true
                )
            )
        )
        assertTrue(heuristicReport.summaryLine(vn.xachandgo.adb.ui.AppLanguage.EN).contains("1 suspect apps"))
        assertTrue(heuristicReport.summaryLine(vn.xachandgo.adb.ui.AppLanguage.EN).contains("cache trim pending"))
        assertTrue(heuristicReport.summaryLine(vn.xachandgo.adb.ui.AppLanguage.VI).contains("1 app nghi vấn rác"))
    }
}
