package vn.xachandgo.adb.adb

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.xachandgo.adb.testutil.TestFixtures
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AdbSetupInspectorTest {

    @Test
    fun `inspect reads developer options and adb_wifi_enabled from Settings Global`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putInt(app.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)
        Settings.Global.putInt(app.contentResolver, "adb_wifi_enabled", 0)

        val samsung = TestFixtures.device(manufacturer = "Samsung", brand = "samsung")
        val initial = AdbSetupInspector.inspect(app, samsung)
        assertFalse(initial.devOptionsEnabled)
        assertEquals(false, initial.wirelessDebuggingEnabled)
        assertTrue(initial.brandHintVi.contains("Thông tin phần mềm"))
        assertTrue(initial.brandHintEn.contains("Build number"))

        Settings.Global.putInt(app.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
        Settings.Global.putInt(app.contentResolver, "adb_wifi_enabled", 1)

        val enabled = AdbSetupInspector.inspect(app, samsung)
        assertTrue(enabled.devOptionsEnabled)
        assertEquals(true, enabled.wirelessDebuggingEnabled)
        assertTrue(enabled.brandHintVi.contains("Gỡ lỗi không dây"))
    }

    @Test
    fun `buildBrandHint tailors guidance for Xiaomi OPPO Vivo and Generic`() {
        val xiaomi = TestFixtures.device(manufacturer = "Xiaomi", brand = "Redmi")
        val (xiaomiOffVi, xiaomiOffEn) = AdbSetupInspector.buildBrandHint(xiaomi, devEnabled = false)
        assertTrue(xiaomiOffVi.contains("Phiên bản OS"))
        assertTrue(xiaomiOffEn.contains("OS version"))
        val (xiaomiOnVi, xiaomiOnEn) = AdbSetupInspector.buildBrandHint(xiaomi, devEnabled = true)
        assertTrue(xiaomiOnVi.contains("Cài đặt bảo mật"))
        assertTrue(xiaomiOnEn.contains("Security settings"))

        val oppo = TestFixtures.device(manufacturer = "OPPO", brand = "realme")
        val (oppoOffVi, _) = AdbSetupInspector.buildBrandHint(oppo, devEnabled = false)
        assertTrue(oppoOffVi.contains("Giới thiệu về thiết bị"))
        val (oppoOnVi, _) = AdbSetupInspector.buildBrandHint(oppo, devEnabled = true)
        assertTrue(oppoOnVi.contains("Tắt giám sát quyền"))

        val vivo = TestFixtures.device(manufacturer = "vivo", brand = "iQOO")
        val (vivoOffVi, _) = AdbSetupInspector.buildBrandHint(vivo, devEnabled = false)
        assertTrue(vivoOffVi.contains("Số phiên bản"))

        val generic = TestFixtures.device(manufacturer = "Google", brand = "google")
        val (_, genericOffEn) = AdbSetupInspector.buildBrandHint(generic, devEnabled = false)
        assertTrue(genericOffEn.contains("Build number"))

        val samsung = TestFixtures.device(manufacturer = "Samsung", brand = "samsung")
        val (samsungOffVi, _) = AdbSetupInspector.buildBrandHint(samsung, devEnabled = false)
        assertTrue(samsungOffVi.contains("Số bản dựng"))
    }

    @Test
    fun `buildBrandHint uses Locale ROOT under Turkish locale`() {
        val prev = Locale.getDefault()
        Locale.setDefault(Locale("tr", "TR"))
        try {
            val xiaomiUpper = TestFixtures.device(manufacturer = "XIAOMI", brand = "REDMI")
            val (xiaomiVi, xiaomiEn) = AdbSetupInspector.buildBrandHint(xiaomiUpper, devEnabled = false)
            assertTrue(xiaomiVi.contains("Phiên bản OS"))
            assertTrue(xiaomiEn.contains("OS version"))

            val vivoUpper = TestFixtures.device(manufacturer = "VIVO", brand = "IQOO")
            val (vivoVi, vivoEn) = AdbSetupInspector.buildBrandHint(vivoUpper, devEnabled = false)
            assertTrue(vivoVi.contains("Số phiên bản"))
            assertTrue(vivoEn.contains("Software version"))
        } finally {
            Locale.setDefault(prev)
        }
    }
}
