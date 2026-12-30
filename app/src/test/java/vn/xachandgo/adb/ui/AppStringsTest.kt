package vn.xachandgo.adb.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.testutil.TestFixtures
import java.util.Locale

class AppStringsTest {

    @Test
    fun `Vietnamese strings contain no leftover mixed English UI labels and map all enums cleanly`() {
        val vi = AppStrings.Vietnamese
        val uiValues = listOf(
            vi.topStatusConnected, vi.topStatusDisconnected,
            vi.statusConnected, vi.statusDisconnected, vi.statusBusy,
            vi.sectionDeviceAndDriver, vi.sectionWirelessAdb, vi.sectionAppUpdate,
            vi.featNotifTitle, vi.featDnsTitle, vi.featAnimTitle,
            vi.featLocaleTitle, vi.featArtTitle, vi.featBankingTitle,
            vi.btnApplyNotif, vi.btnOpenAutostart, vi.btnHideAdb,
            vi.sectionRollback, vi.sectionLogsAndReport,
            vi.btnQuickPairNotif, vi.btnStopQuickPairNotif, vi.quickPairNotifActiveBadge,
            vi.quickPairNotifDesc, vi.btnApplyAllOneTap, vi.btnApplyAllDone,
            vi.stepFinishTitle, vi.btnAutoCloseAdb,
            vi.finishDoneTitle, vi.finishDoneDesc,
            vi.sectionDriverTweaks, vi.toggleThemeDesc,
            vi.navHome, vi.navTweaks, vi.navApps, vi.navSettings,
            vi.presetRecommendedTitle, vi.presetBatteryTitle, vi.presetSmoothTitle,
            vi.featRefreshTitle, vi.featBlurTitle, vi.featTrimCacheTitle, vi.featDozeTitle,
            vi.featFixedPerfTitle, vi.featDensityTitle, vi.featRamPlusTitle, vi.featCaptiveTitle,
            vi.btnRollbackAll(3), vi.sectionAdvancedDiagTitle, vi.catCnBanking,
            vi.adbGateTitle, vi.adbGateTweaksDesc, vi.adbGateAppsDesc,
            vi.adbGatePre2020Desc, vi.btnGoConnectAdb,
            vi.rollbackNeedAdbHint, vi.profileApplyNeedAdbHint,
            vi.dnsCustomToggle, vi.dnsCustomHide,
            vi.sectionPrivacyNoticeTitle, vi.privacyKeyStorageNote,
            vi.privacyNoTelemetryNote, vi.privacyDnsNote,
            vi.privacyRiskRollbackNote, vi.dnsThirdPartyNotice,
            vi.sectionPreflightTitle, vi.btnRefreshPreflight,
            vi.preflightDevOptionsLabel, vi.preflightUsbAdbLabel,
            vi.preflightWirelessAdbLabel, vi.preflightVpnLabel,
            vi.preflightAccessibilityLabel, vi.preflightManualItemsLabel,
            vi.preflightStatusOn, vi.preflightStatusOff, vi.preflightStatusUnknown,
            vi.preflightVpnActive, vi.preflightVpnNone,
            vi.preflightManualCheckValue, vi.preflightDisclaimer,
            vi.preflightAccessibilityValue(emptyList()),
            vi.preflightAccessibilityValue(listOf("com.example.a", "com.example.b", "com.example.c")),
            vi.optimizeActionableCounts(3, 2),
            vi.updateManagedExternallyNote, vi.btnOpenPrivacyPolicy
        )
        val forbiddenMixedFragments = listOf(
            "ADB Online", "Whitelist Doze", "AppOps", "Port ghép", "Phone", "Tablet",
            "Recommended", "Snapshot", "cache offline", "Driver Raw URL", "ART Dexopt"
        )
        uiValues.forEach { text ->
            forbiddenMixedFragments.forEach { bad ->
                assertFalse("Vietnamese UI text '$text' contains mixed fragment '$bad'", text.contains(bad))
            }
        }

        assertTrue(vi.tierLabel("Recommended") == "Khuyên dùng")
        assertTrue(vi.tierLabel("Advanced") == "Nâng cao")
        assertTrue(vi.snapshotTypeLabel("package_disable") == "Tắt ứng dụng")
        assertTrue(vi.snapshotTypeLabel("package_suspend") == "Đóng băng ứng dụng")
        assertTrue(vi.snapshotTypeLabel("tweak_settings") == "Tinh chỉnh hệ thống")
        assertTrue(vi.snapshotTypeLabel("setting_refresh_rate") == "Tần số quét màn hình")
        assertTrue(vi.friendlySnapshotTitle("setting_global", "private_dns").contains("DNS"))
        assertTrue(vi.friendlySnapshotTitle("package_disable", "com.zing.zalo") == "Zalo")
        assertTrue(vi.romRegionLabel(RomRegion.CN).contains("Trung Quốc"))
        assertTrue(vi.gmsLabel(TestFixtures.device(hasGms = false)).contains("Không có"))
    }

    @Test
    fun `English strings contain no Vietnamese diacritics and map all enums cleanly`() {
        val en = AppStrings.English
        val uiValues = listOf(
            en.topStatusConnected, en.topStatusDisconnected,
            en.statusConnected, en.statusDisconnected,
            en.sectionDeviceAndDriver, en.sectionWirelessAdb,
            en.featNotifTitle, en.featDnsTitle, en.featAnimTitle,
            en.sectionRollback, en.sectionLogsAndReport,
            en.btnQuickPairNotif, en.btnStopQuickPairNotif, en.quickPairNotifActiveBadge,
            en.quickPairNotifDesc, en.btnApplyAllOneTap, en.btnApplyAllDone,
            en.stepFinishTitle, en.btnAutoCloseAdb,
            en.finishDoneTitle, en.finishDoneDesc,
            en.sectionDriverTweaks, en.toggleThemeDesc,
            en.navHome, en.navTweaks, en.navApps, en.navSettings,
            en.presetRecommendedTitle, en.presetBatteryTitle, en.presetSmoothTitle,
            en.featRefreshTitle, en.featBlurTitle, en.featTrimCacheTitle, en.featDozeTitle,
            en.featFixedPerfTitle, en.featDensityTitle, en.featRamPlusTitle, en.featCaptiveTitle,
            en.btnRollbackAll(3), en.sectionAdvancedDiagTitle, en.catCnBanking,
            en.adbGateTitle, en.adbGateTweaksDesc, en.adbGateAppsDesc,
            en.adbGatePre2020Desc, en.btnGoConnectAdb,
            en.rollbackNeedAdbHint, en.profileApplyNeedAdbHint,
            en.dnsCustomToggle, en.dnsCustomHide,
            en.sectionPrivacyNoticeTitle, en.privacyKeyStorageNote,
            en.privacyNoTelemetryNote, en.privacyDnsNote,
            en.privacyRiskRollbackNote, en.dnsThirdPartyNotice,
            en.sectionPreflightTitle, en.btnRefreshPreflight,
            en.preflightDevOptionsLabel, en.preflightUsbAdbLabel,
            en.preflightWirelessAdbLabel, en.preflightVpnLabel,
            en.preflightAccessibilityLabel, en.preflightManualItemsLabel,
            en.preflightStatusOn, en.preflightStatusOff, en.preflightStatusUnknown,
            en.preflightVpnActive, en.preflightVpnNone,
            en.preflightManualCheckValue, en.preflightDisclaimer,
            en.preflightAccessibilityValue(emptyList()),
            en.preflightAccessibilityValue(listOf("com.example.a", "com.example.b", "com.example.c")),
            en.optimizeActionableCounts(3, 2),
            en.updateManagedExternallyNote, en.btnOpenPrivacyPolicy
        )
        val viChars = Regex("[ăâđêôơưàáạảãằắặẳẵầấậẩẫèéẹẻẽềếệểễìíịỉĩòóọỏõồốộổỗờớợởỡùúụủũừứựửữỳýỵỷỹ]", RegexOption.IGNORE_CASE)
        uiValues.forEach { text ->
            assertFalse("English UI text '$text' leaked Vietnamese characters", viChars.containsMatchIn(text))
        }
        assertTrue(en.tierLabel("recommended") == "Recommended")
        assertTrue(en.tierLabel("advanced") == "Advanced")
        assertTrue(en.snapshotTypeLabel("package_disable") == "Disabled App")
        assertTrue(en.snapshotTypeLabel("package_uninstall_user0") == "Removed (Current User)")
        assertTrue(en.snapshotTypeLabel("tweak_settings") == "System Tweak")

        val vi = AppStrings.Vietnamese
        val animSnap = vn.xachandgo.adb.core.SnapshotEntry("1", "setting_global", "animation_scale", "1.0|1.5|1.0", 1L)
        assertTrue(vi.formatSnapshotPreviousValue(animSnap).contains("1.0x"))
        assertTrue(en.formatSnapshotPreviousValue(animSnap).contains("1.0x"))
        val tweakSnap = vn.xachandgo.adb.core.SnapshotEntry("2", "tweak_settings", "ble_scan_off", "global|ble_scan_always_enabled|1", 1L)
        assertTrue(vi.formatSnapshotPreviousValue(tweakSnap).contains("ble_scan_always_enabled=1"))
        val dnsSnap = vn.xachandgo.adb.core.SnapshotEntry("3", "setting_global", "private_dns", "opportunistic|", 1L)
        assertTrue(vi.formatSnapshotPreviousValue(dnsSnap).contains("Mặc định"))
        assertTrue(en.formatSnapshotPreviousValue(dnsSnap).contains("Default"))
        assertFalse(vi.dialogBugTitle.contains("@Tiendat99"))
        assertFalse(en.dialogBugTitle.contains("@Tiendat99"))
        assertFalse(vi.quickPairNotifDesc.contains("->"))
        assertFalse(en.quickPairNotifDesc.contains("->"))
        assertTrue(vi.quickPairNotifDesc.contains("→"))
        assertTrue(en.quickPairNotifDesc.contains("→"))
    }

    @Test
    fun `formatSnapshotPreviousValue distinguishes private_dns off and non-positive refresh rates`() {
        val vi = AppStrings.Vietnamese
        val en = AppStrings.English

        val dnsOff = vn.xachandgo.adb.core.SnapshotEntry("10", "setting_global", "private_dns", "off|", 1L)
        assertTrue(vi.formatSnapshotPreviousValue(dnsOff).contains("Tắt"))
        assertFalse(vi.formatSnapshotPreviousValue(dnsOff).contains("Mặc định"))
        assertTrue(en.formatSnapshotPreviousValue(dnsOff).contains("Off"))
        assertFalse(en.formatSnapshotPreviousValue(dnsOff).contains("Default"))

        val hzZero = vn.xachandgo.adb.core.SnapshotEntry("11", "setting_refresh_rate", "refresh_rate", "60|0", 1L)
        val hzNeg = vn.xachandgo.adb.core.SnapshotEntry("12", "setting_refresh_rate", "refresh_rate", "60|-1.0", 1L)
        assertTrue(vi.formatSnapshotPreviousValue(hzZero).contains("Mặc định"))
        assertTrue(en.formatSnapshotPreviousValue(hzZero).contains("Auto"))
        assertFalse(en.formatSnapshotPreviousValue(hzZero).contains("0Hz"))
        assertTrue(vi.formatSnapshotPreviousValue(hzNeg).contains("Mặc định"))
        assertTrue(en.formatSnapshotPreviousValue(hzNeg).contains("Auto"))
        assertFalse(en.formatSnapshotPreviousValue(hzNeg).contains("-1Hz"))

        val hz120 = vn.xachandgo.adb.core.SnapshotEntry("13", "setting_refresh_rate", "refresh_rate", "60|120.0", 1L)
        assertTrue(en.formatSnapshotPreviousValue(hz120).contains("120Hz"))
    }

    @Test
    fun `tierLabel and decimal formatting are safe under Turkish locale`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            val vi = AppStrings.Vietnamese
            val en = AppStrings.English
            assertEquals("Recommended", en.tierLabel("RECOMMENDED"))
            assertEquals("Khuyên dùng", vi.tierLabel("RECOMMENDED"))
            assertTrue(en.healthBatteryLabel(80, 36.5).contains("36.5°C"))
            assertTrue(vi.healthBatteryLabel(80, 36.5).contains("36.5°C"))
            assertTrue(en.healthStorageLabel(12.3).contains("12.3 GB"))
            assertTrue(vi.healthStorageLabel(12.3).contains("12.3 GB"))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
