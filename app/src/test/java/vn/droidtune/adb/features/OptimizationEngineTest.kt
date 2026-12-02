package vn.droidtune.adb.features

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.core.BloatwareEntry
import vn.droidtune.adb.core.RomRegion
import vn.droidtune.adb.core.SnapshotEntry
import vn.droidtune.adb.core.SnapshotManager
import vn.droidtune.adb.testutil.FakeAdbShellGateway
import vn.droidtune.adb.testutil.TestFixtures
import vn.droidtune.adb.ui.ApplyPhase
import vn.droidtune.adb.ui.FeatureId
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OptimizationEngineTest {

    private lateinit var context: Context
    private lateinit var snapshotFile: File
    private lateinit var snapshots: SnapshotManager
    private lateinit var adb: FakeAdbShellGateway
    private lateinit var engine: OptimizationEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        snapshotFile = File(context.filesDir, "rollback_snapshots.json")
        snapshotFile.deleteRecursively()
        snapshots = SnapshotManager(context)
        adb = FakeAdbShellGateway(isSessionConnected = true)
        engine = OptimizationEngine(adb, snapshots)
    }

    @Test
    fun `disableBloatwareSafe aborts without ADB call if snapshot save fails`() = runBlocking {
        snapshotFile.mkdirs()
        val entry = BloatwareEntry("com.miui.analytics", "MIUI Analytics", "Recommended", "Telemetry")
        val res = engine.disableBloatwareSafe(TestFixtures.device(), TestFixtures.xiaomiCnDriver(), entry)

        assertFalse(res.isSuccess)
        assertTrue(adb.executedCommands.isEmpty())
    }

    @Test
    fun `disableBloatwareSafe records snapshot, runs disable-user, and rolls back cleanly`() = runBlocking {
        val entry = BloatwareEntry("com.miui.analytics", "MIUI Analytics", "Recommended", "Telemetry")
        val res = engine.disableBloatwareSafe(TestFixtures.device(), TestFixtures.xiaomiCnDriver(), entry)

        assertTrue(res.isSuccess)
        assertEquals(listOf("pm disable-user --user 0 com.miui.analytics"), adb.executedCommands)
        val saved = snapshots.loadAll()
        assertEquals(1, saved.size)
        assertEquals("package_disable", saved[0].type)

        val rb = engine.rollback(saved[0])
        assertTrue(rb.isSuccess)
        assertTrue(adb.executedCommands.contains("pm enable com.miui.analytics"))
        assertTrue(snapshots.loadAll().isEmpty())
    }

    @Test
    fun `disableBloatwareSafe cleans up snapshot if ADB fails with SecurityException`() = runBlocking {
        adb.handler = { ShellResult(0, "java.lang.SecurityException: Cannot disable protected package") }
        val entry = BloatwareEntry("com.miui.analytics", "MIUI Analytics", "Recommended", "Telemetry")

        val res = engine.disableBloatwareSafe(TestFixtures.device(), TestFixtures.xiaomiCnDriver(), entry)
        assertFalse(res.isSuccess)
        assertTrue(snapshots.loadAll().isEmpty())
    }

    @Test
    fun `suspendPackageSafe freezes package and rollback unsuspends it`() = runBlocking {
        val res = engine.suspendPackageSafe(
            TestFixtures.device(),
            TestFixtures.xiaomiCnDriver(),
            "com.xiaomi.joyose"
        )
        assertTrue(res.isSuccess)
        assertEquals(listOf("pm suspend --user 0 com.xiaomi.joyose"), adb.executedCommands)
        val snap = snapshots.loadAll().single()
        assertEquals("package_suspend", snap.type)

        val rb = engine.rollback(snap)
        assertTrue(rb.isSuccess)
        assertTrue(adb.executedCommands.contains("pm unsuspend --user 0 com.xiaomi.joyose"))
        assertTrue(snapshots.loadAll().isEmpty())
    }

    @Test
    fun `fixGmsNotifications executes whitelist and appops and rejects invalid package`() = runBlocking {
        val bad = engine.fixGmsNotifications(
            TestFixtures.device(),
            TestFixtures.xiaomiCnDriver(),
            listOf("com.zing.zalo; reboot")
        )
        assertFalse(bad.isSuccess)
        assertTrue(adb.executedCommands.isEmpty())

        val ok = engine.fixGmsNotifications(
            TestFixtures.device(),
            TestFixtures.xiaomiCnDriver(),
            listOf("com.google.android.gms", "com.zing.zalo")
        )
        assertTrue(ok.isSuccess)
        assertTrue(adb.executedCommands.contains("dumpsys deviceidle whitelist +com.zing.zalo"))
        assertTrue(adb.executedCommands.contains("cmd appops set com.zing.zalo RUN_ANY_IN_BACKGROUND allow"))
        assertTrue(adb.executedCommands.contains("cmd appops set com.zing.zalo WAKE_LOCK allow"))
    }

    @Test
    fun `setPrivateDns captures previous state including null and rolls back`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "settings get global private_dns_mode" -> ShellResult(0, "null")
                "settings get global private_dns_specifier" -> ShellResult(0, "null")
                else -> ShellResult(0, "")
            }
        }
        val res = engine.setPrivateDns(TestFixtures.device(), TestFixtures.xiaomiCnDriver(), "dns.adguard-dns.com")
        assertTrue(res.isSuccess)
        assertTrue(adb.executedCommands.contains("settings put global private_dns_mode hostname"))
        assertTrue(adb.executedCommands.contains("settings put global private_dns_specifier dns.adguard-dns.com"))

        val snap = snapshots.loadAll().single()
        assertEquals("opportunistic|", snap.previousValue)

        assertTrue(engine.rollback(snap).isSuccess)
        assertTrue(adb.executedCommands.contains("settings put global private_dns_mode opportunistic"))
    }

    @Test
    fun `setAnimationScale saves all 3 scales and restores them on rollback`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "settings get global window_animation_scale" -> ShellResult(0, "1.0")
                "settings get global transition_animation_scale" -> ShellResult(0, "1.5")
                "settings get global animator_duration_scale" -> ShellResult(0, "1.0")
                else -> ShellResult(0, "")
            }
        }
        val res = engine.setAnimationScale(TestFixtures.device(), TestFixtures.xiaomiCnDriver(), "0.5")
        assertTrue(res.isSuccess)
        val snap = snapshots.loadAll().single()
        assertEquals("1.0|1.5|1.0", snap.previousValue)

        assertTrue(engine.rollback(snap).isSuccess)
        assertTrue(adb.executedCommands.contains("settings put global transition_animation_scale 1.5"))
    }

    @Test
    fun `forceLocaleVi applies vi-VN on CN ROM and deletes setting when previous was null`() = runBlocking {
        val globalBlocked = engine.forceLocaleVi(
            TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL),
            TestFixtures.samsungGlobalDriver()
        )
        assertFalse(globalBlocked.isSuccess)

        adb.handler = { cmd ->
            if (cmd == "settings get system system_locales") ShellResult(0, "null") else ShellResult(0, "")
        }
        val ok = engine.forceLocaleVi(TestFixtures.device(), TestFixtures.xiaomiCnDriver())
        assertTrue(ok.isSuccess)
        assertTrue(adb.executedCommands.contains("settings put system system_locales vi-VN"))

        val snap = snapshots.loadAll().single()
        assertTrue(engine.rollback(snap).isSuccess)
        assertTrue(adb.executedCommands.contains("settings delete system system_locales"))
    }

    @Test
    fun `hideAdbForBanking disables ADB and disconnects local session`() = runBlocking {
        val res = engine.hideAdbForBanking(TestFixtures.device(), TestFixtures.xiaomiCnDriver())
        assertTrue(res.isSuccess)
        assertFalse(adb.isSessionConnected)
        assertTrue(adb.executedCommands.contains("settings put global adb_enabled 0"))
        assertTrue(adb.executedCommands.contains("settings put global development_settings_enabled 0"))
        assertTrue(adb.executedCommands.contains("DISCONNECT"))
    }

    @Test
    fun `queryPackageInventory parses enabled and disabled package lists`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "pm list packages" -> ShellResult(0, "package:com.a\npackage:com.b")
                "pm list packages -e" -> ShellResult(0, "package:com.a")
                "pm list packages -d" -> ShellResult(0, "package:com.b")
                else -> ShellResult(0, "")
            }
        }
        val inv = engine.queryPackageInventory()
        assertEquals(setOf("com.a", "com.b"), inv.allPackages)
        assertEquals(setOf("com.a"), inv.enabledPackages)
        assertEquals(setOf("com.b"), inv.disabledPackages)
    }

    @Test
    fun `rollback refuses unsupported type cleanly`() = runBlocking {
        val res = engine.rollback(SnapshotEntry("x", "unknown_type", "target", "val", 1L))
        assertFalse(res.isSuccess)
    }

    @Test
    fun `inspectAppliedFeatures verifies live device state across DNS, animation, locale, whitelist, and banking`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "settings get global private_dns_mode" -> ShellResult(0, "hostname")
                "settings get global private_dns_specifier" -> ShellResult(0, "dns.adguard-dns.com")
                "settings get global window_animation_scale" -> ShellResult(0, "0.5")
                "settings get global transition_animation_scale" -> ShellResult(0, "0.5")
                "settings get global animator_duration_scale" -> ShellResult(0, "0.5")
                "settings get system system_locales" -> ShellResult(0, "vi-VN")
                "settings get global adb_enabled" -> ShellResult(0, "1")
                "dumpsys deviceidle whitelist" -> ShellResult(
                    0,
                    "system,com.google.android.gms,10123\nuser,com.zing.zalo,10200\nsystem-ex:com.facebook.orca"
                )
                else -> ShellResult(0, "")
            }
        }
        val inspected = engine.inspectAppliedFeatures(
            device = TestFixtures.device(),
            driver = TestFixtures.xiaomiCnDriver(),
            notificationTargets = listOf("com.google.android.gms", "com.zing.zalo", "com.facebook.orca")
        )
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.PRIVATE_DNS]?.phase)
        assertEquals("dns.adguard-dns.com", inspected.featureStatuses[FeatureId.PRIVATE_DNS]?.detail)
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.ANIMATION_SCALE]?.phase)
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.FORCE_LOCALE_VI]?.phase)
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)
        assertEquals(ApplyPhase.NOT_APPLIED, inspected.featureStatuses[FeatureId.BANKING_HIDE_ADB]?.phase)
        assertTrue(inspected.featureStatuses[FeatureId.PRIVATE_DNS]?.verifiedFromDevice == true)
    }

    @Test
    fun `inspectAppliedFeatures detects mismatched animation scales and non-GMS unavailable status`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "settings get global private_dns_mode" -> ShellResult(0, "opportunistic")
                "settings get global window_animation_scale" -> ShellResult(0, "0.5")
                "settings get global transition_animation_scale" -> ShellResult(0, "1.0")
                "settings get global animator_duration_scale" -> ShellResult(0, "0.5")
                else -> ShellResult(0, "")
            }
        }
        val huawei = TestFixtures.device(manufacturer = "HUAWEI", romRegion = RomRegion.CN, hasGms = false)
        val inspected = engine.inspectAppliedFeatures(
            device = huawei,
            driver = TestFixtures.huaweiCnDriver(),
            notificationTargets = listOf("com.zing.zalo")
        )
        assertEquals(ApplyPhase.NOT_APPLIED, inspected.featureStatuses[FeatureId.PRIVATE_DNS]?.phase)
        assertEquals(ApplyPhase.NOT_APPLIED, inspected.featureStatuses[FeatureId.ANIMATION_SCALE]?.phase)
        assertEquals(ApplyPhase.UNAVAILABLE, inspected.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)
        assertEquals(ApplyPhase.UNAVAILABLE, inspected.featureStatuses[FeatureId.FORCE_LOCALE_VI]?.phase)
    }

    @Test
    fun `runArtDexopt and reset private DNS to opportunistic work and respect failures`() = runBlocking {
        val artOk = engine.runArtDexopt(TestFixtures.device(), TestFixtures.xiaomiCnDriver())
        assertTrue(artOk.isSuccess)
        assertTrue(adb.executedCommands.contains("cmd package bg-dexopt-job"))

        val dnsReset = engine.setPrivateDns(TestFixtures.device(), TestFixtures.xiaomiCnDriver(), "")
        assertTrue(dnsReset.isSuccess)
        assertTrue(adb.executedCommands.contains("settings put global private_dns_mode opportunistic"))

        adb.handler = { ShellResult(1, "", "Dexopt error") }
        val artFail = engine.runArtDexopt(TestFixtures.device(), TestFixtures.xiaomiCnDriver())
        assertFalse(artFail.isSuccess)
    }

    @Test
    fun `applyDriverTweak snapshots previous value, inspects applied state, and rolls back cleanly`() = runBlocking {
        var bleValue = "1"
        adb.handler = { cmd ->
            when {
                cmd == "settings get global ble_scan_always_enabled" -> ShellResult(0, bleValue)
                cmd == "settings put global ble_scan_always_enabled 0" -> {
                    bleValue = "0"
                    ShellResult(0, "")
                }
                cmd == "settings put global ble_scan_always_enabled 1" -> {
                    bleValue = "1"
                    ShellResult(0, "")
                }
                else -> ShellResult(0, "")
            }
        }

        val tweak = TestFixtures.sampleBleTweak()
        val driver = TestFixtures.samsungGlobalDriver(tweaks = listOf(tweak))
        val globalDevice = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL)

        val res = engine.applyDriverTweak(globalDevice, driver, tweak)
        assertTrue(res.isSuccess)
        assertEquals("0", bleValue)

        val snap = snapshots.loadAll().single { it.type == "tweak_settings" }
        assertEquals("global|ble_scan_always_enabled|1", snap.previousValue)

        val inspected = engine.inspectAppliedFeatures(globalDevice, driver, emptyList())
        assertEquals(ApplyPhase.UNAVAILABLE, inspected.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)
        assertEquals(ApplyPhase.UNAVAILABLE, inspected.featureStatuses[FeatureId.FORCE_LOCALE_VI]?.phase)
        assertEquals(ApplyPhase.APPLIED, inspected.tweakStatuses[tweak.id]?.phase)

        val rb = engine.rollback(snap)
        assertTrue(rb.isSuccess)
        assertEquals("1", bleValue)
        assertTrue(snapshots.loadAll().isEmpty())
    }

    @Test
    fun `setWindowBlursDisabled, setRamExpandSize, and setCaptivePortalMode work offline-driver and roll back`() = runBlocking {
        var blur = "0"
        var ramExpand = "4096"
        var captive = "1"
        adb.handler = { cmd ->
            when {
                cmd == "settings get global disable_window_blurs" -> ShellResult(0, blur)
                cmd.contains("settings put global disable_window_blurs 1") -> { blur = "1"; ShellResult(0, "") }
                cmd.contains("settings put global disable_window_blurs 0") -> { blur = "0"; ShellResult(0, "") }
                cmd == "settings get global ram_expand_size" -> ShellResult(0, ramExpand)
                cmd.contains("settings put global ram_expand_size 0") -> { ramExpand = "0"; ShellResult(0, "") }
                cmd.contains("settings put global ram_expand_size 4096") -> { ramExpand = "4096"; ShellResult(0, "") }
                cmd == "settings get global captive_portal_mode" -> ShellResult(0, captive)
                cmd.contains("settings put global captive_portal_mode 0") -> { captive = "0"; ShellResult(0, "") }
                cmd.contains("settings put global captive_portal_mode 1") -> { captive = "1"; ShellResult(0, "") }
                else -> ShellResult(0, "")
            }
        }
        val dev = TestFixtures.device(sdkInt = 34)
        assertTrue(engine.setWindowBlursDisabled(dev, null, true).isSuccess)
        assertEquals("1", blur)
        assertTrue(engine.setRamExpandSize(dev, null, "0").isSuccess)
        assertEquals("0", ramExpand)
        assertTrue(engine.setCaptivePortalMode(dev, null, "0").isSuccess)
        assertEquals("0", captive)

        val snaps = snapshots.loadAll()
        assertEquals(3, snaps.size)
        snaps.forEach { assertTrue(engine.rollback(it).isSuccess) }
        assertEquals("0", blur)
        assertEquals("4096", ramExpand)
        assertEquals("1", captive)
        assertTrue(snapshots.loadAll().isEmpty())
    }

    @Test
    fun `setRefreshRate, setDisplayDensity, setFixedPerformanceMode, trimAllAppCaches, and setAggressiveDoze execute and rollback`() = runBlocking {
        var minHz = "null"
        var peakHz = "null"
        var ovrDpi: String? = null
        var inactiveTo = "null"
        adb.handler = { cmd ->
            when {
                cmd == "settings get system min_refresh_rate" -> ShellResult(0, minHz)
                cmd == "settings get system peak_refresh_rate" -> ShellResult(0, peakHz)
                cmd.contains("min_refresh_rate 120.0") -> { minHz = "120.0"; peakHz = "120.0"; ShellResult(0, "") }
                cmd.contains("settings delete system min_refresh_rate") -> { minHz = ""; peakHz = ""; ShellResult(0, "") }
                cmd == "wm density" -> ShellResult(0, if (ovrDpi == null) "Physical density: 440" else "Physical density: 440\nOverride density: $ovrDpi")
                cmd.startsWith("wm density 400") -> { ovrDpi = "400"; ShellResult(0, "") }
                cmd == "wm density reset" -> { ovrDpi = null; ShellResult(0, "") }
                cmd == "cmd device_config get device_idle inactive_to" -> ShellResult(0, inactiveTo)
                cmd.contains("inactive_to 300000") -> { inactiveTo = "300000"; ShellResult(0, "") }
                cmd.contains("device_config delete device_idle inactive_to") -> { inactiveTo = ""; ShellResult(0, "") }
                else -> ShellResult(0, "")
            }
        }
        val dev = TestFixtures.device(sdkInt = 34)
        val drv = TestFixtures.xiaomiCnDriver()

        assertTrue(engine.setRefreshRate(dev, drv, "120.0", "120.0").isSuccess)
        assertTrue(engine.setDisplayDensity(dev, drv, "400").isSuccess)
        assertTrue(engine.setFixedPerformanceMode(dev, drv, true).isSuccess)
        assertTrue(engine.trimAllAppCaches(dev, drv).isSuccess)
        assertTrue(engine.setAggressiveDoze(dev, drv, true).isSuccess)

        assertTrue(adb.executedCommands.contains("pm trim-caches 999999999999"))
        assertTrue(adb.executedCommands.contains("cmd power set-fixed-performance-mode-enabled true"))
        assertEquals("400", ovrDpi)
        assertEquals("300000", inactiveTo)

        val inspected = engine.inspectAppliedFeatures(dev, drv, emptyList(), trimCachesAlreadyApplied = true, fixedPerfAlreadyApplied = true)
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.REFRESH_RATE]?.phase)
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.DISPLAY_DENSITY]?.phase)
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.AGGRESSIVE_DOZE]?.phase)
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.TRIM_CACHES]?.phase)
        assertEquals(ApplyPhase.APPLIED, inspected.featureStatuses[FeatureId.FIXED_PERFORMANCE]?.phase)

        snapshots.loadAll().forEach { assertTrue(engine.rollback(it).isSuccess) }
        assertTrue(adb.executedCommands.contains("cmd power set-fixed-performance-mode-enabled false"))
        assertEquals(null, ovrDpi)
        assertEquals("", minHz)
        assertEquals("", inactiveTo)
        assertTrue(snapshots.loadAll().isEmpty())
    }

    @Test
    fun `setAppStandbyRestriction, grantRestrictedSettings, and readDeviceDiagnostics work with safety guards`() = runBlocking {
        adb.handler = { cmd ->
            when {
                cmd == "dumpsys battery" -> ShellResult(0, "level: 85\ntemperature: 345")
                cmd == "df -k /data" -> ShellResult(0, "Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/sda 104857600 52428800 52428800 50% /data")
                cmd == "cat /proc/meminfo" -> ShellResult(0, "MemTotal: 8192000 kB\nMemAvailable: 4096000 kB")
                cmd == "wm density" -> ShellResult(0, "Physical density: 440\nOverride density: 400")
                cmd == "settings get global adb_enabled" -> ShellResult(0, "1")
                cmd == "settings get global development_settings_enabled" -> ShellResult(0, "1")
                cmd == "pm list packages -3" -> ShellResult(0, "package:com.shopee.vn")
                cmd == "pm list packages" -> ShellResult(0, "package:com.shopee.vn\npackage:com.android.systemui")
                else -> ShellResult(0, "")
            }
        }
        val dev = TestFixtures.device(sdkInt = 34)
        val drv = TestFixtures.xiaomiCnDriver()

        val inv = engine.queryPackageInventory()
        assertEquals(setOf("com.shopee.vn"), inv.thirdPartyPackages)

        val diag = engine.readDeviceDiagnostics()
        assertEquals(85, diag.batteryLevel)
        assertEquals(34.5, diag.batteryTempC!!, 0.01)
        assertEquals(50.0, diag.freeStorageGb!!, 0.1)
        assertEquals(4000L, diag.freeRamMb)
        assertEquals(400, diag.currentDensity)
        assertEquals(440, diag.physicalDensity)
        assertTrue(diag.adbEnabled)

        assertFalse(engine.setAppStandbyRestriction(dev, drv, "com.android.systemui", true).isSuccess)
        assertTrue(engine.setAppStandbyRestriction(dev, drv, "com.shopee.vn", true).isSuccess)
        assertTrue(adb.executedCommands.contains("am set-standby-bucket com.shopee.vn restricted"))
        assertTrue(adb.executedCommands.contains("cmd appops set com.shopee.vn RUN_ANY_IN_BACKGROUND ignore"))

        val snap = snapshots.loadAll().single { it.type == "app_standby" }
        assertTrue(engine.rollback(snap).isSuccess)
        assertTrue(adb.executedCommands.contains("am set-standby-bucket com.shopee.vn active"))
        assertTrue(adb.executedCommands.contains("cmd appops set com.shopee.vn RUN_ANY_IN_BACKGROUND allow"))

        assertTrue(engine.grantRestrictedSettings(dev, drv, "com.example.helper").isSuccess)
        assertTrue(adb.executedCommands.contains("cmd appops set com.example.helper ACCESS_RESTRICTED_SETTINGS allow"))
    }

    @Test
    fun `inspectAppliedFeatures emits incremental progress callbacks`() = runBlocking {
        val progressEvents = mutableListOf<Pair<Int, Int>>()
        val drv = TestFixtures.xiaomiCnDriver(tweaks = listOf(TestFixtures.sampleBleTweak()))
        engine.inspectAppliedFeatures(
            device = TestFixtures.device(sdkInt = 34),
            driver = drv,
            notificationTargets = listOf("com.zing.zalo"),
            onProgress = { done, total, _ -> progressEvents += done to total }
        )
        assertTrue(progressEvents.size >= 4)
        assertEquals(0, progressEvents.first().first)
    }
}
