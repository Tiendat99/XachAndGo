package vn.xachandgo.adb.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceInspectorTest {

    @Test
    @Config(qualifiers = "sw360dp")
    fun `detects Phone layout when smallestScreenWidthDp is below 600`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val info = DeviceInspector.inspect(ctx)
        assertFalse(info.isTablet)
    }

    @Test
    @Config(qualifiers = "sw720dp")
    fun `detects Tablet layout when smallestScreenWidthDp is 600 or greater`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val info = DeviceInspector.inspect(ctx)
        assertTrue(info.isTablet)
    }

    @Test
    fun `detectRegion classifies CN, Global, and Carrier ROMs accurately across OEMs`() {
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("Xiaomi", "Redmi") { if (it == "ro.miui.region") "CN" else "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("Xiaomi", "POCO") { if (it == "ro.miui.region") "VN" else "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("OnePlus", "OnePlus") { if (it == "ro.oplus.regionmark") "CN" else "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("OPPO", "realme") { "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("vivo", "iQOO") { if (it == "ro.vivo.product.overseas") "no" else "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("vivo", "vivo") { if (it == "ro.vivo.product.overseas") "yes" else "" }
        )
        assertEquals(
            RomRegion.CARRIER,
            DeviceInspector.detectRegion("samsung", "samsung") { if (it == "ro.csc.countryiso_code") "KR" else "" }
        )
        assertEquals(
            RomRegion.CARRIER,
            DeviceInspector.detectRegion("samsung", "samsung") { if (it == "ro.csc.sales_code") "VZW" else "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("samsung", "samsung") { if (it == "ro.csc.countryiso_code") "VN" else "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("LENOVO", "Lenovo") {
                when (it) {
                    "ro.zui.version" -> "16.0"
                    "ro.product.locale.region" -> "CN"
                    else -> ""
                }
            }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("LENOVO", "Lenovo") { "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("HONOR", "HONOR") { if (it == "ro.config.hw_optb") "156" else "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("HONOR", "HONOR") { "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("nubia", "REDMAGIC") { if (it == "ro.product.locale.region") "CN" else "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("nubia", "REDMAGIC") { "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("samsung", "samsung") { if (it == "ro.csc.sales_code") "XAA" else "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("HUAWEI", "HUAWEI") { if (it == "ro.config.hw_optb") "156" else "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("HUAWEI", "HUAWEI") { if (it == "ro.hw.country") "cn" else "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("HUAWEI", "HUAWEI") { "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("Meizu", "meizu") { if (it == "ro.meizu.region") "CN" else "" }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("Meizu", "meizu") { if (it == "ro.product.locale.region") "CN" else "" }
        )
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("Meizu", "meizu") { "" }
        )
    }

    @Test
    fun `inspectFromProps evaluates firstApiLevel fallback and year 2020 boundary`() {
        val pre2020 = DeviceInspector.inspectFromProps(
            manufacturer = "Xiaomi",
            brand = "Xiaomi",
            model = "MI 9",
            sdkInt = 30,
            isTablet = false,
            hasGms = true,
            isGmsSystemApp = true,
            propReader = { if (it == "ro.product.first_api_level") "28" else "" }
        )
        assertEquals(28, pre2020.firstApiLevel)
        assertFalse(pre2020.isYear2020OrNewer)

        val fallbackSdk = DeviceInspector.inspectFromProps(
            manufacturer = "Google",
            brand = "google",
            model = "Pixel 8",
            sdkInt = 34,
            isTablet = false,
            hasGms = true,
            isGmsSystemApp = true,
            propReader = { "" }
        )
        assertEquals(34, fallbackSdk.firstApiLevel)
        assertTrue(fallbackSdk.isYear2020OrNewer)
    }

    @Test
    fun `detectRegion does not misclassify Global Nubia-RedMagic ROMs as CN and supports vivo-OEM fallbacks`() {
        assertEquals(
            RomRegion.GLOBAL,
            DeviceInspector.detectRegion("nubia", "REDMAGIC") {
                if (it == "ro.build.nubia.rom.code") "GLOBAL_EEA" else ""
            }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("nubia", "REDMAGIC") {
                if (it == "ro.build.nubia.rom.code") "CN_V5" else ""
            }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("vivo", "iQOO") {
                if (it == "ro.product.locale.region") "CN" else ""
            }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("Xiaomi", "Redmi") {
                if (it == "ro.boot.hwc") "CN" else ""
            }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("OPPO", "OnePlus") {
                if (it == "persist.sys.oplus.region") "CN" else ""
            }
        )
        assertEquals(
            RomRegion.CN,
            DeviceInspector.detectRegion("HONOR", "HONOR") {
                if (it == "msc.config.country") "CN" else ""
            }
        )
    }

    @Test
    fun `detectRegion and firstApiLevel fallback behave consistently under Turkish locale and invalid API level`() {
        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            assertEquals(
                RomRegion.CN,
                DeviceInspector.detectRegion("XIAOMI", "REDMI") {
                    if (it == "ro.miui.region") "cn" else ""
                }
            )
            assertEquals(
                RomRegion.CARRIER,
                DeviceInspector.detectRegion("SAMSUNG", "samsung") {
                    if (it == "ro.csc.sales_code") "vzw" else ""
                }
            )
        } finally {
            Locale.setDefault(prevLocale)
        }

        val zeroApi = DeviceInspector.inspectFromProps(
            manufacturer = "Google",
            brand = "google",
            model = "Pixel 9",
            sdkInt = 35,
            isTablet = false,
            hasGms = true,
            isGmsSystemApp = true,
            propReader = { if (it == "ro.product.first_api_level") "0" else "" }
        )
        assertEquals(35, zeroApi.firstApiLevel)
        assertTrue(zeroApi.isYear2020OrNewer)
    }
}
