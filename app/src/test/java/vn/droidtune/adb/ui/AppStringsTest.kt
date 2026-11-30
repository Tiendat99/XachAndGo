package vn.droidtune.adb.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.droidtune.adb.core.RomRegion
import vn.droidtune.adb.testutil.TestFixtures

class AppStringsTest {

    @Test
    fun `Vietnamese strings contain no leftover mixed English UI labels and map all enums cleanly`() {
        val vi = AppStrings.Vietnamese
        val uiValues = listOf(
            vi.tabConnect, vi.tabOptimize, vi.tabDebloat, vi.tabRollback,
            vi.statusConnected, vi.statusDisconnected, vi.statusBusy,
            vi.sectionDeviceAndDriver, vi.sectionWirelessAdb, vi.sectionAppUpdate,
            vi.featNotifTitle, vi.featDnsTitle, vi.featAnimTitle,
            vi.featLocaleTitle, vi.featArtTitle, vi.featBankingTitle,
            vi.btnApplyNotif, vi.btnOpenAutostart, vi.btnHideAdb,
            vi.sectionRollback, vi.sectionLogsAndReport,
            vi.bubbleHint, vi.btnStartBubbleAndSettings, vi.btnStopBubble, vi.bubbleActiveBadge,
            vi.btnQuickPairNotif, vi.btnStopQuickPairNotif, vi.quickPairNotifActiveBadge,
            vi.quickPairNotifDesc, vi.btnApplyAllOneTap, vi.btnApplyAllDone,
            vi.sectionCoreTweaks, vi.sectionExtraTools, vi.toggleThemeDesc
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

        // Verify helper mappings
        assertTrue(vi.tierLabel("Recommended") == "Khuyên dùng")
        assertTrue(vi.tierLabel("Advanced") == "Nâng cao")
        assertTrue(vi.snapshotTypeLabel("package_disable") == "Tắt ứng dụng")
        assertTrue(vi.snapshotTypeLabel("package_suspend") == "Đóng băng ứng dụng")
        assertTrue(vi.romRegionLabel(RomRegion.CN).contains("Trung Quốc"))
        assertTrue(vi.gmsLabel(TestFixtures.device(hasGms = false)).contains("Không có"))
    }

    @Test
    fun `English strings contain no Vietnamese diacritics and map all enums cleanly`() {
        val en = AppStrings.English
        val uiValues = listOf(
            en.tabConnect, en.tabOptimize, en.tabDebloat, en.tabRollback,
            en.statusConnected, en.statusDisconnected,
            en.sectionDeviceAndDriver, en.sectionWirelessAdb,
            en.featNotifTitle, en.featDnsTitle, en.featAnimTitle,
            en.sectionRollback, en.sectionLogsAndReport,
            en.bubbleHint, en.btnStartBubbleAndSettings, en.btnStopBubble, en.bubbleActiveBadge,
            en.btnQuickPairNotif, en.btnStopQuickPairNotif, en.quickPairNotifActiveBadge,
            en.quickPairNotifDesc, en.btnApplyAllOneTap, en.btnApplyAllDone,
            en.sectionCoreTweaks, en.sectionExtraTools, en.toggleThemeDesc
        )
        val viChars = Regex("[ăâđêôơưàáạảãằắặẳẵầấậẩẫèéẹẻẽềếệểễìíịỉĩòóọỏõồốộổỗờớợởỡùúụủũừứựửữỳýỵỷỹ]", RegexOption.IGNORE_CASE)
        uiValues.forEach { text ->
            assertFalse("English UI text '$text' leaked Vietnamese characters", viChars.containsMatchIn(text))
        }
        assertTrue(en.tierLabel("Recommended") == "Recommended")
        assertTrue(en.snapshotTypeLabel("package_disable") == "Disabled App")
    }
}
