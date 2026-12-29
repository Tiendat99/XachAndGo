package vn.xachandgo.adb.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.xachandgo.adb.testutil.TestFixtures

class SmartJunkCatalogTest {

    @Test
    fun `scanInstalledJunk detects driver bloat, universal bloat, and heuristic telemetry while protecting core apps`() {
        val driver = TestFixtures.samsungGlobalDriver()
        val installed = setOf(
            "com.samsung.android.app.tips",       // driver Recommended
            "com.ironsource.appcloud.oobe",       // universal verified safe bloat
            "com.facebook.services",              // universal verified safe bloat
            "com.vendor.custom.analytics",        // heuristic suspect (system)
            "com.android.systemui",               // CORE_SYSTEM (must be protected)
            "com.sec.android.app.launcher",       // ESSENTIAL + driver protected (must be protected)
            "com.zing.zalo"                       // 3rd party user app (must NOT be flagged as system junk)
        )
        val detected = SmartJunkCatalog.scanInstalledJunk(
            installedPackages = installed,
            thirdPartyPackages = setOf("com.zing.zalo"),
            disabledPackages = emptySet(),
            frozenPackages = emptySet(),
            uninstalledUser0Packages = emptySet(),
            driver = driver
        )

        val pkgs = detected.map { it.pkg }.toSet()
        assertTrue("com.samsung.android.app.tips" in pkgs)
        assertTrue("com.ironsource.appcloud.oobe" in pkgs)
        assertTrue("com.facebook.services" in pkgs)
        assertTrue("com.vendor.custom.analytics" in pkgs)
        assertFalse("com.android.systemui" in pkgs)
        assertFalse("com.sec.android.app.launcher" in pkgs)
        assertFalse("com.zing.zalo" in pkgs)

        val heuristic = detected.first { it.pkg == "com.vendor.custom.analytics" }
        assertEquals(JunkCategory.HEURISTIC_AD_TELEMETRY, heuristic.category)
        assertEquals(JunkRecommendedAction.FREEZE_SAFE, heuristic.recommendedAction)
    }

    @Test
    fun `scanBatteryHogs detects unrestricted background hogs and skips already restricted apps`() {
        val installed = setOf("com.shopee.vn", "com.ss.android.ugc.trill", "com.grabtaxi.passenger")
        val hogs = SmartJunkCatalog.scanBatteryHogs(
            installedPackages = installed,
            disabledPackages = emptySet(),
            frozenPackages = emptySet(),
            restrictedPackages = setOf("com.grabtaxi.passenger"),
            unrestrictedConfirmed = setOf("com.shopee.vn")
        )
        assertEquals(listOf("com.shopee.vn"), hogs.map { it.pkg })
    }

    @Test
    fun `essential protected packages never appear in verified safe bloat list`() {
        val overlap = SmartJunkCatalog.VERIFIED_SAFE_PACKAGES intersect SmartJunkCatalog.ESSENTIAL_PROTECTED_PACKAGES
        assertTrue("Protected packages must not overlap verified safe bloat: $overlap", overlap.isEmpty())
        assertEquals(ProtectedPackages.ESSENTIAL_PROTECTED, SmartJunkCatalog.ESSENTIAL_PROTECTED_PACKAGES)
    }

    @Test
    fun `user-facing Android features are excluded from verified safe bloat`() {
        val userFacingFeatures = setOf(
            "com.android.printspooler",
            "com.google.android.apps.wellbeing",
            "com.google.android.apps.tachyon",
            "com.google.android.wallpaper.livepicker",
            "com.android.dreams.basic",
            "com.android.dreams.phototable"
        )
        val overlap = SmartJunkCatalog.VERIFIED_SAFE_PACKAGES intersect userFacingFeatures
        assertTrue("User-facing features must not be in VERIFIED_SAFE_BLOAT: $overlap", overlap.isEmpty())

        val detected = SmartJunkCatalog.scanInstalledJunk(
            installedPackages = userFacingFeatures,
            thirdPartyPackages = emptySet(),
            disabledPackages = emptySet(),
            frozenPackages = emptySet(),
            uninstalledUser0Packages = emptySet(),
            driver = null
        )
        assertTrue("User-facing features must not be auto-flagged for 1-tap removal: $detected", detected.isEmpty())
    }

    @Test
    fun `scanBatteryHogs distinguishes null (not probed) from emptySet (zero unrestricted hogs)`() {
        val installed = setOf("com.shopee.vn", "com.ss.android.ugc.trill")
        val probedEmpty = SmartJunkCatalog.scanBatteryHogs(
            installedPackages = installed,
            disabledPackages = emptySet(),
            frozenPackages = emptySet(),
            restrictedPackages = emptySet(),
            unrestrictedConfirmed = emptySet()
        )
        assertTrue("Empty confirmed set must return zero battery hogs", probedEmpty.isEmpty())

        val notProbed = SmartJunkCatalog.scanBatteryHogs(
            installedPackages = installed,
            disabledPackages = emptySet(),
            frozenPackages = emptySet(),
            restrictedPackages = emptySet(),
            unrestrictedConfirmed = null
        )
        assertEquals(installed, notProbed.map { it.pkg }.toSet())
    }
}
