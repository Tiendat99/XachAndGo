package vn.xachandgo.adb.core

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecurityPreflightInspectorTest {

    @Test
    fun `buildReport normalizes, deduplicates, and sorts accessibility service packages`() {
        val report = SecurityPreflightInspector.buildReport(
            devOptionsEnabled = true,
            adbEnabled = false,
            wirelessAdbEnabled = true,
            vpnActive = true,
            accessibilityPackages = listOf("com.zeta.tool", " ", "com.alpha.clicker", "com.zeta.tool", "  com.mid.macro  ")
        )
        assertTrue(report.devOptionsEnabled)
        assertFalse(report.adbEnabled)
        assertEquals(true, report.wirelessAdbEnabled)
        assertTrue(report.vpnActive)
        assertEquals(
            listOf("com.alpha.clicker", "com.mid.macro", "com.zeta.tool"),
            report.enabledAccessibilityServices
        )
    }

    @Test
    fun `inspect reads global flags and VPN transport safely on API 35`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val resolver = ctx.contentResolver
        Settings.Global.putInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
        Settings.Global.putInt(resolver, Settings.Global.ADB_ENABLED, 1)
        Settings.Global.putInt(resolver, "adb_wifi_enabled", 1)

        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork
        if (activeNetwork != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_VPN)
            shadowOf(cm).setNetworkCapabilities(activeNetwork, caps)
        }

        val report = SecurityPreflightInspector.inspect(ctx)
        assertTrue(report.devOptionsEnabled)
        assertTrue(report.adbEnabled)
        assertEquals(true, report.wirelessAdbEnabled)
        if (activeNetwork != null) {
            assertTrue(report.vpnActive)
        }
    }

    @Test
    @Config(sdk = [29])
    fun `inspect returns null wirelessAdbEnabled on API below 30`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val resolver = ctx.contentResolver
        Settings.Global.putInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0)
        Settings.Global.putInt(resolver, Settings.Global.ADB_ENABLED, 0)
        Settings.Global.putInt(resolver, "adb_wifi_enabled", 1)

        val report = SecurityPreflightInspector.inspect(ctx)
        assertFalse(report.devOptionsEnabled)
        assertFalse(report.adbEnabled)
        assertNull(report.wirelessAdbEnabled)
    }
}
