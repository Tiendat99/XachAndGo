package vn.xachandgo.adb.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class PopularAppsCatalogTest {

    @Test
    fun `displayNameFor resolves friendly names for known apps and formats unknown packages cleanly`() {
        assertEquals("Zalo", PopularAppsCatalog.displayNameFor("com.zing.zalo"))
        assertEquals("Messenger", PopularAppsCatalog.displayNameFor("com.facebook.orca"))
        assertEquals("Shopee", PopularAppsCatalog.displayNameFor("com.shopee.vn"))
        assertEquals("Whatsapp", PopularAppsCatalog.displayNameFor("com.example.whatsapp"))
    }

    @Test
    fun `messagingAppsOnDevice filters by installed packages and provides sensible fallback`() {
        val filtered = PopularAppsCatalog.messagingAppsOnDevice(
            setOf("com.zing.zalo", "org.telegram.messenger", "com.shopee.vn")
        )
        assertEquals(listOf("com.zing.zalo", "org.telegram.messenger"), filtered.map { it.pkg })

        val fallback = PopularAppsCatalog.messagingAppsOnDevice(emptySet())
        assertTrue(fallback.any { it.pkg == "com.zing.zalo" })
        assertTrue(fallback.any { it.pkg == "com.facebook.orca" })
    }

    @Test
    fun `autoDetectNotificationPackages avoids overly broad token false positives and uses Locale ROOT`() {
        val installed = setOf(
            "com.camera.zoom",
            "com.wifi.signalmeter",
            "com.baking.cake",
            "com.sports.teams",
            "com.mservice.momotransfer",
            "us.zoom.videomeetings",
            "com.microsoft.teams",
            "xyz.be.cake"
        )
        val detected = PopularAppsCatalog.autoDetectNotificationPackages(
            installedPackages = installed,
            thirdPartyPackages = installed
        )
        assertFalse("com.camera.zoom" in detected)
        assertFalse("com.wifi.signalmeter" in detected)
        assertFalse("com.baking.cake" in detected)
        assertFalse("com.sports.teams" in detected)
        assertTrue("com.mservice.momotransfer" in detected)
        assertTrue("us.zoom.videomeetings" in detected)
        assertTrue("com.microsoft.teams" in detected)
        assertTrue("xyz.be.cake" in detected)

        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            assertEquals("Instagram", PopularAppsCatalog.displayNameFor("com.example.instagram"))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun `detects major Vietnamese banks and wallets without broad token false positives`() {
        val installed = setOf(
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
            "com.airpay.vn",
            "com.bplus.vtpay",
            "vnptpay.vnptmedia.vnpt.com.vnptpay",
            "com.VCB",
            "com.custom.vietcombank.notify",
            // False-positive traps that must NOT match
            "com.example.vibrator",
            "com.example.dashboard",
            "com.example.shbtools"
        )
        val detected = PopularAppsCatalog.autoDetectNotificationPackages(
            installedPackages = installed,
            thirdPartyPackages = installed
        )
        listOf(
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
            "com.airpay.vn",
            "com.bplus.vtpay",
            "vnptpay.vnptmedia.vnpt.com.vnptpay",
            "com.VCB",
            "com.custom.vietcombank.notify"
        ).forEach { pkg ->
            assertTrue("Expected $pkg to be detected", pkg in detected)
        }
        assertFalse("com.example.vibrator" in detected)
        assertFalse("com.example.dashboard" in detected)
        assertFalse("com.example.shbtools" in detected)
        assertEquals("VietinBank iPay", PopularAppsCatalog.displayNameFor("com.vietinbank.ipay"))
        assertEquals("ShopeePay", PopularAppsCatalog.displayNameFor("com.airpay.vn"))
        assertEquals("VNPT Money", PopularAppsCatalog.displayNameFor("vnptpay.vnptmedia.vnpt.com.vnptpay"))
    }
}
