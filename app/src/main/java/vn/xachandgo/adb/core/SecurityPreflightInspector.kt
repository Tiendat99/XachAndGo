package vn.xachandgo.adb.core

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

data class SecurityPreflightReport(
    val devOptionsEnabled: Boolean,
    val adbEnabled: Boolean,
    val wirelessAdbEnabled: Boolean?, // null on API < 30 or unreadable
    val vpnActive: Boolean,
    val enabledAccessibilityServices: List<String> // package names, distinct, sorted
)

/**
 * Read-only pre-flight inspector surfacing local flags that Vietnamese banking apps and VNeID
 * commonly check. Requires no new permissions and never mutates system state.
 */
object SecurityPreflightInspector {

    fun inspect(context: Context): SecurityPreflightReport {
        val appContext = context.applicationContext ?: context
        val resolver = appContext.contentResolver

        val devOptionsEnabled = runCatching {
            Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)

        val adbEnabled = runCatching {
            Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)

        val wirelessAdbEnabled = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            null
        } else {
            runCatching {
                Settings.Global.getInt(resolver, "adb_wifi_enabled") == 1
            }.getOrNull()
        }

        val vpnActive = runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val network = cm?.activeNetwork
            val caps = if (network != null) cm.getNetworkCapabilities(network) else null
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }.getOrDefault(false)

        val accessibilityPackages = runCatching {
            val am = appContext.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .orEmpty()
                .mapNotNull { it.resolveInfo?.serviceInfo?.packageName }
        }.getOrDefault(emptyList())

        return buildReport(
            devOptionsEnabled = devOptionsEnabled,
            adbEnabled = adbEnabled,
            wirelessAdbEnabled = wirelessAdbEnabled,
            vpnActive = vpnActive,
            accessibilityPackages = accessibilityPackages
        )
    }

    internal fun buildReport(
        devOptionsEnabled: Boolean,
        adbEnabled: Boolean,
        wirelessAdbEnabled: Boolean?,
        vpnActive: Boolean,
        accessibilityPackages: Iterable<String>
    ): SecurityPreflightReport = SecurityPreflightReport(
        devOptionsEnabled = devOptionsEnabled,
        adbEnabled = adbEnabled,
        wirelessAdbEnabled = wirelessAdbEnabled,
        vpnActive = vpnActive,
        enabledAccessibilityServices = accessibilityPackages
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
    )
}
