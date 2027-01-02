package vn.xachandgo.adb.features

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.testutil.FakeAdbShellGateway
import vn.xachandgo.adb.testutil.TestFixtures
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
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
        assertTrue(adb.executedCommands.contains("pm enable --user 0 com.miui.analytics"))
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
        assertTrue(adb.executedCommands.contains("settings delete global private_dns_specifier"))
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
        var dozeLight = "null"
        var inactiveTo = "null"
        var dozeSensing = "null"
        var dozeLocating = "null"
        adb.handler = { cmd ->
            when {
                cmd == "settings get system min_refresh_rate" -> ShellResult(0, minHz)
                cmd == "settings get system peak_refresh_rate" -> ShellResult(0, peakHz)
                cmd.contains("min_refresh_rate 120.0") -> { minHz = "120.0"; peakHz = "120.0"; ShellResult(0, "") }
                cmd.contains("settings delete system min_refresh_rate") -> { minHz = ""; peakHz = ""; ShellResult(0, "") }
                cmd == "wm density" -> ShellResult(0, if (ovrDpi == null) "Physical density: 440" else "Physical density: 440\nOverride density: $ovrDpi")
                cmd.startsWith("wm density 400") -> { ovrDpi = "400"; ShellResult(0, "") }
                cmd == "wm density reset" -> { ovrDpi = null; ShellResult(0, "") }
                cmd == "cmd device_config get device_idle light_after_inactive_to" -> ShellResult(0, dozeLight)
                cmd == "cmd device_config get device_idle inactive_to" -> ShellResult(0, inactiveTo)
                cmd == "cmd device_config get device_idle sensing_to" -> ShellResult(0, dozeSensing)
                cmd == "cmd device_config get device_idle locating_to" -> ShellResult(0, dozeLocating)
                cmd.contains("inactive_to 300000") -> {
                    dozeLight = "60000"
                    inactiveTo = "300000"
                    dozeSensing = "0"
                    dozeLocating = "0"
                    ShellResult(0, "")
                }
                cmd.contains("device_config delete device_idle light_after_inactive_to") -> { dozeLight = ""; ShellResult(0, "") }
                cmd.contains("device_config delete device_idle inactive_to") -> { inactiveTo = ""; ShellResult(0, "") }
                cmd.contains("device_config delete device_idle sensing_to") -> { dozeSensing = ""; ShellResult(0, "") }
                cmd.contains("device_config delete device_idle locating_to") -> { dozeLocating = ""; ShellResult(0, "") }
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
                cmd == "df -Pk /data" -> ShellResult(0, "Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/sda 104857600 52428800 52428800 50% /data")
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

    @Test
    fun `disableBloatwareSafe falls back to reversible uninstall-user0 and suspend when disable-user throws SecurityException (Issue #1)`() = runBlocking {
        adb.handler = { cmd ->
            when {
                cmd.startsWith("pm disable-user --user 0 ") ->
                    ShellResult(0, "\nException occurred while executing 'disable-user':\njava.lang.SecurityException: Cannot disable com.vivo.browser no root permission")
                cmd == "pm uninstall -k --user 0 com.vivo.browser" ->
                    ShellResult(0, "Success")
                cmd == "pm uninstall -k --user 0 com.bbk.iqoo.logsystem" ->
                    ShellResult(1, "", "Failure [DELETE_FAILED_INTERNAL_ERROR]")
                cmd == "pm suspend --user 0 com.bbk.iqoo.logsystem" ->
                    ShellResult(0, "Package com.bbk.iqoo.logsystem new suspended state: true")
                cmd == "cmd package install-existing --user 0 com.vivo.browser" ->
                    ShellResult(1, "", "Unknown command: install-existing")
                cmd == "pm install-existing --user 0 com.vivo.browser" ->
                    ShellResult(0, "Package com.vivo.browser installed for user: 0")
                else -> ShellResult(0, "")
            }
        }
        val dev = TestFixtures.device(manufacturer = "vivo", model = "V2361A", sdkInt = 36, romRegion = RomRegion.CN)
        val drv = TestFixtures.xiaomiCnDriver()

        val browserEntry = BloatwareEntry("com.vivo.browser", "vivo Browser", "Recommended", "Browser")
        val browserRes = engine.disableBloatwareSafe(dev, drv, browserEntry)
        assertTrue("Expected uninstall -k --user 0 fallback to succeed", browserRes.isSuccess)
        val u0Snap = snapshots.loadAll().single { it.target == "com.vivo.browser" }
        assertEquals("package_uninstall_user0", u0Snap.type)

        val logEntry = BloatwareEntry("com.bbk.iqoo.logsystem", "iQOO Log", "Recommended", "Log")
        val logRes = engine.disableBloatwareSafe(dev, drv, logEntry)
        assertTrue("Expected pm suspend fallback to succeed", logRes.isSuccess)
        val suspSnap = snapshots.loadAll().single { it.target == "com.bbk.iqoo.logsystem" }
        assertEquals("package_suspend", suspSnap.type)

        // Rollback uninstall-user0 via install-existing (including pm fallback) and unsuspend
        assertTrue(engine.rollback(u0Snap).isSuccess)
        assertTrue(adb.executedCommands.contains("cmd package install-existing --user 0 com.vivo.browser"))
        assertTrue(adb.executedCommands.contains("pm install-existing --user 0 com.vivo.browser"))
        assertTrue(engine.rollback(suspSnap).isSuccess)
        assertTrue(adb.executedCommands.contains("pm unsuspend --user 0 com.bbk.iqoo.logsystem"))
        assertTrue(snapshots.loadAll().isEmpty())
    }

    @Test
    fun `hideAdbForBanking disables developer options before adb_enabled and normalizeShellFailure picks real error line`() = runBlocking {
        val dev = TestFixtures.device(sdkInt = 35)
        val drv = TestFixtures.xiaomiCnDriver()

        val bankRes = engine.hideAdbForBanking(dev, drv)
        assertTrue(bankRes.isSuccess)
        val devIdx = adb.executedCommands.indexOf("settings put global development_settings_enabled 0")
        val adbIdx = adb.executedCommands.indexOf("settings put global adb_enabled 0")
        assertTrue("development_settings_enabled 0 must run before adb_enabled 0", devIdx in 0 until adbIdx)

        // Reconnect and verify normalizeShellFailure extracts SecurityException over generic wrapper line
        adb.isSessionConnected = true
        adb.handler = {
            ShellResult(0, "\nException occurred while executing 'disable-user':\njava.lang.SecurityException: Cannot disable com.foo no root permission\n\tat android.os.Binder")
        }
        val failRes = engine.disableBloatwareSafe(
            dev,
            drv,
            BloatwareEntry("com.foo.bar", "Foo", "Recommended", "Desc")
        )
        assertFalse(failRes.isSuccess)
        assertTrue("Expected real SecurityException line, got: ${failRes.error}", failRes.error.contains("SecurityException"))
    }

    @Test
    fun `tweak snapshot sanitizes Setting not found and 144Hz plus formatted animation scale inspect cleanly`() = runBlocking {
        var peakHz = "144.0"
        adb.handler = { cmd ->
            when {
                cmd == "settings get global ble_scan_always_enabled" -> ShellResult(0, "Setting not found")
                cmd == "settings get system min_refresh_rate" -> ShellResult(0, "144.0")
                cmd == "settings get system peak_refresh_rate" -> ShellResult(0, peakHz)
                cmd.contains("delete system peak_refresh_rate") -> { peakHz = ""; ShellResult(0, "") }
                cmd.startsWith("settings get global window_animation_scale") -> ShellResult(0, "0.500000")
                cmd.startsWith("settings get global transition_animation_scale") -> ShellResult(0, "0.500000")
                cmd.startsWith("settings get global animator_duration_scale") -> ShellResult(0, "0.500000")
                else -> ShellResult(0, "")
            }
        }
        val dev = TestFixtures.device(sdkInt = 35)
        val drv = TestFixtures.xiaomiCnDriver(tweaks = listOf(TestFixtures.sampleBleTweak()))

        assertTrue(engine.applyDriverTweak(dev, drv, TestFixtures.sampleBleTweak()).isSuccess)
        val bleSnap = snapshots.loadAll().single { it.target == "ble_scan_off" }
        assertTrue(engine.rollback(bleSnap).isSuccess)
        assertTrue(adb.executedCommands.contains("settings delete global ble_scan_always_enabled"))

        assertTrue(engine.setRefreshRate(dev, drv, "144.0", "144.0").isSuccess)
        val inspected = engine.inspectAppliedFeatures(dev, drv, emptyList())
        assertEquals("144Hz", inspected.featureStatuses[FeatureId.REFRESH_RATE]?.detail)
        assertEquals("0.5x", inspected.featureStatuses[FeatureId.ANIMATION_SCALE]?.detail)

        // "0" / "0" refresh rate resets cleanly via delete
        assertTrue(engine.setRefreshRate(dev, drv, "0", "0").isSuccess)
        assertTrue(adb.executedCommands.contains("settings delete system peak_refresh_rate"))
    }

    @Test
    fun `inspectAppliedFeatures tracks whitelistedPackages on Global GMS devices even when needsNotificationFix is false`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "dumpsys deviceidle whitelist" -> ShellResult(0, "system,com.shopee.vn,10234")
                else -> ShellResult(0, "")
            }
        }
        val globalDev = TestFixtures.device(
            manufacturer = "samsung",
            model = "SM-S928B",
            sdkInt = 35,
            romRegion = RomRegion.GLOBAL,
            hasGms = true
        )
        val globalDrv = TestFixtures.samsungGlobalDriver()

        val inspected = engine.inspectAppliedFeatures(globalDev, globalDrv, emptyList())
        assertTrue("Global GMS device must inspect whitelist", "com.shopee.vn" in inspected.whitelistedPackages)
        assertEquals(ApplyPhase.UNAVAILABLE, inspected.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)
    }

    @Test
    fun `normalizeShellFailure promotes real exception line past blank colon prefix and stack frames`() = runBlocking {
        adb.handler = {
            ShellResult(
                exitCode = 1,
                output = "",
                error = "Error:\n\tat android.os.BinderProxy.transact(Native Method)\njava.lang.SecurityException: Permission denial: writing to settings requires WRITE_SECURE_SETTINGS"
            )
        }
        val dev = TestFixtures.device(sdkInt = 35)
        val drv = TestFixtures.xiaomiCnDriver()
        val res = engine.setCaptivePortalMode(dev, drv, "0")
        assertFalse(res.isSuccess)
        assertTrue(
            "Expected SecurityException promoted to first line, got: ${res.error}",
            res.error.lineSequence().first().contains("SecurityException")
        )
    }

    @Test
    fun `rollback rejects injection in setting_system, private_dns, animation_scale, and refresh_rate`() = runBlocking {
        val badSystemKey = SnapshotEntry("s1", "setting_system", "screen_off_timeout; reboot", "15000", 1L)
        val badLocaleVal = SnapshotEntry("s2", "setting_system", "system_locales", "vi-VN; id", 1L)
        val badDnsMode = SnapshotEntry("d1", "setting_global", "private_dns", "invalid;reboot|", 1L)
        val badDnsHost = SnapshotEntry("d2", "setting_global", "private_dns", "hostname|dns.com;reboot", 1L)
        val badDnsHostEmpty = SnapshotEntry("d3", "setting_global", "private_dns", "HOSTNAME|", 1L)
        val badAnim = SnapshotEntry("a1", "setting_global", "animation_scale", "1.0|0.5;id|1.0", 1L)
        val badRefresh = SnapshotEntry("r1", "setting_refresh_rate", "refresh_rate", "60.0|999;id", 1L)
        snapshots.record(badRefresh)

        listOf(badSystemKey, badLocaleVal, badDnsMode, badDnsHost, badDnsHostEmpty, badAnim, badRefresh).forEach {
            assertFalse("Expected rollback to reject $it", engine.rollback(it).isSuccess)
        }
        assertTrue("No ADB command should have run for rejected rollbacks", adb.executedCommands.isEmpty())
        assertEquals("Invalid refresh_rate snapshot must stay recorded", 1, snapshots.loadAll().size)

        // Valid uppercase HOSTNAME restores case-insensitively
        val okDns = SnapshotEntry("d4", "setting_global", "private_dns", "HOSTNAME|dns.quad9.net", 1L)
        assertTrue(engine.rollback(okDns).isSuccess)
        assertTrue(adb.executedCommands.contains("settings put global private_dns_mode hostname"))
        assertTrue(adb.executedCommands.contains("settings put global private_dns_specifier dns.quad9.net"))
    }

    @Test
    fun `fixGmsNotifications and doze delete tolerate partial failures without aborting remaining commands`() = runBlocking {
        adb.handler = { cmd ->
            when {
                cmd.contains("com.missing.app") -> ShellResult(1, "", "Unknown package: com.missing.app")
                cmd == "cmd device_config delete device_idle light_after_inactive_to" -> ShellResult(1, "", "not found")
                else -> ShellResult(0, "")
            }
        }
        val notifRes = engine.fixGmsNotifications(
            TestFixtures.device(),
            TestFixtures.xiaomiCnDriver(),
            listOf("com.missing.app", "com.zing.zalo")
        )
        assertFalse(notifRes.isSuccess)
        assertTrue(adb.executedCommands.contains("dumpsys deviceidle whitelist +com.zing.zalo"))
        assertTrue(adb.executedCommands.contains("am set-standby-bucket com.zing.zalo active"))

        val dozeRes = engine.setAggressiveDoze(TestFixtures.device(sdkInt = 34), TestFixtures.xiaomiCnDriver(), false)
        assertFalse(dozeRes.isSuccess)
        assertTrue(adb.executedCommands.contains("cmd device_config delete device_idle inactive_to"))
        assertTrue(adb.executedCommands.contains("cmd device_config delete device_idle locating_to"))

        adb.executedCommands.clear()
        val dozeRb = engine.rollback(SnapshotEntry("doze", "device_config_doze", "aggressive_doze", "|||", 1L))
        assertFalse(dozeRb.isSuccess)
        assertTrue(adb.executedCommands.contains("cmd device_config delete device_idle sensing_to"))
        assertTrue(adb.executedCommands.contains("cmd device_config delete device_idle locating_to"))
    }

    @Test
    fun `banking check requires adb_wifi_enabled off and hideAdbForBanking disables it`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "settings get global adb_enabled" -> ShellResult(0, "0")
                "settings get global development_settings_enabled" -> ShellResult(0, "0")
                "settings get global adb_wifi_enabled" -> ShellResult(0, "1")
                else -> ShellResult(0, "")
            }
        }
        val inspected = engine.inspectAppliedFeatures(TestFixtures.device(), TestFixtures.xiaomiCnDriver(), emptyList())
        assertEquals(ApplyPhase.NOT_APPLIED, inspected.featureStatuses[FeatureId.BANKING_HIDE_ADB]?.phase)

        assertTrue(engine.hideAdbForBanking(TestFixtures.device(), TestFixtures.xiaomiCnDriver()).isSuccess)
        val devIdx = adb.executedCommands.indexOf("settings put global development_settings_enabled 0")
        val adbIdx = adb.executedCommands.indexOf("settings put global adb_enabled 0")
        val wifiIdx = adb.executedCommands.indexOf("settings put global adb_wifi_enabled 0")
        assertTrue("Expected order dev -> adb_enabled -> adb_wifi_enabled", devIdx in 0 until adbIdx && adbIdx < wifiIdx)
        assertFalse("Commands must not be batched with &&", adb.executedCommands.any { it.contains("&&") })
    }

    @Test
    fun `hideAdbForBanking handles step 1 failure, step 2 disconnect, and step 2 or 3 failures honestly`() = runBlocking {
        val dev = TestFixtures.device()
        val drv = TestFixtures.xiaomiCnDriver()

        // Step 1 fails -> abort before disabling ADB or disconnecting
        adb.handler = { cmd ->
            if (cmd == "settings put global development_settings_enabled 0") {
                ShellResult(1, "", "SecurityException: denied")
            } else {
                ShellResult(0, "")
            }
        }
        val step1Fail = engine.hideAdbForBanking(dev, drv)
        assertFalse(step1Fail.isSuccess)
        assertTrue(adb.isSessionConnected)
        assertEquals(listOf("settings put global development_settings_enabled 0"), adb.executedCommands)

        // Step 2 fails while connected -> do not call adb_wifi_enabled 0 or disconnect
        adb.executedCommands.clear()
        adb.handler = { cmd ->
            if (cmd == "settings put global adb_enabled 0") {
                ShellResult(1, "", "SecurityException: adb_enabled denied")
            } else {
                ShellResult(0, "")
            }
        }
        val step2Fail = engine.hideAdbForBanking(dev, drv)
        assertFalse(step2Fail.isSuccess)
        assertTrue(step2Fail.error.contains("adb_enabled"))
        assertTrue(adb.isSessionConnected)
        assertFalse(adb.executedCommands.contains("settings put global adb_wifi_enabled 0"))

        // Step 2 succeeds and tears down session -> skip step 3, disconnect cleanly, report success
        adb.executedCommands.clear()
        adb.handler = { cmd ->
            if (cmd == "settings put global adb_enabled 0") {
                adb.isSessionConnected = false
            }
            ShellResult(0, "")
        }
        val step2Drop = engine.hideAdbForBanking(dev, drv)
        assertTrue(step2Drop.isSuccess)
        assertFalse(adb.isSessionConnected)
        assertFalse(adb.executedCommands.contains("settings put global adb_wifi_enabled 0"))
        assertTrue(adb.executedCommands.contains("DISCONNECT"))

        // Step 3 fails while session is still alive -> report honest partial failure
        adb.isSessionConnected = true
        adb.executedCommands.clear()
        adb.handler = { cmd ->
            if (cmd == "settings put global adb_wifi_enabled 0") {
                ShellResult(1, "", "SecurityException: adb_wifi_enabled denied")
            } else {
                ShellResult(0, "")
            }
        }
        val step3Fail = engine.hideAdbForBanking(dev, drv)
        assertFalse(step3Fail.isSuccess)
        assertTrue(step3Fail.error.contains("adb_wifi_enabled"))
        assertTrue(adb.isSessionConnected)
    }

    @Test
    fun `readDeviceDiagnostics handles wrapped df -Pk lines and negative battery temp`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "dumpsys battery" -> ShellResult(0, "level: 50\ntemperature: -15")
                "df -Pk /data" -> ShellResult(
                    0,
                    "Filesystem 1024-blocks Used Available Capacity Mounted on\n" +
                        "/dev/block/platform/soc/1d84000.ufshc/by-name/userdata\n" +
                        "    104857600 52428800 41943040 50% /data"
                )
                "cat /proc/meminfo" -> ShellResult(1, "", "Permission denied")
                else -> ShellResult(0, "")
            }
        }
        val diag = engine.readDeviceDiagnostics()
        assertEquals(50, diag.batteryLevel)
        assertEquals(-1.5, diag.batteryTempC!!, 0.01)
        assertEquals(40.0, diag.freeStorageGb!!, 0.1)
        assertEquals(null, diag.totalRamMb)
    }

    @Test
    fun `inspectAppliedFeatures checks locales regex, stock 60Hz refresh rate, and failed setting errors`() = runBlocking {
        adb.handler = { cmd ->
            when (cmd) {
                "settings get system system_locales" -> ShellResult(0, "device")
                "settings get system peak_refresh_rate" -> ShellResult(0, "60.0")
                "dumpsys display" -> ShellResult(0, "DisplayMode{id=1, fps=60.0}\nDisplayMode{id=2, fps=120.0}")
                "settings get global ram_expand_size" -> ShellResult(1, "", "SecurityException: denied")
                else -> ShellResult(0, "")
            }
        }
        val inspected = engine.inspectAppliedFeatures(TestFixtures.device(sdkInt = 34), TestFixtures.xiaomiCnDriver(), emptyList())
        assertEquals(ApplyPhase.NOT_APPLIED, inspected.featureStatuses[FeatureId.FORCE_LOCALE_VI]?.phase)
        assertEquals(ApplyPhase.NOT_APPLIED, inspected.featureStatuses[FeatureId.REFRESH_RATE]?.phase)
        assertFalse(inspected.ramExpandSupported)
        assertEquals(ApplyPhase.UNAVAILABLE, inspected.featureStatuses[FeatureId.RAM_PLUS_OFF]?.phase)
    }

    @Test
    fun `probeUnrestrictedPackages fails closed on error or unparsed output and chunks over 20 packages`() = runBlocking {
        adb.handler = { ShellResult(1, "", "shell error") }
        assertEquals(emptySet<String>(), engine.probeUnrestrictedPackages(listOf("com.a.one", "com.b.two")))

        adb.handler = { ShellResult(0, "garbled non-matching output") }
        assertEquals(emptySet<String>(), engine.probeUnrestrictedPackages(listOf("com.a.one", "com.b.two")))

        adb.executedCommands.clear()
        val many = (1..25).map { "com.test.app$it" }
        adb.handler = { cmd ->
            val lines = many.filter { cmd.contains("__PKG__:$it=") }.joinToString("\n") {
                "__PKG__:$it=10|allow"
            }
            ShellResult(0, lines)
        }
        val result = engine.probeUnrestrictedPackages(many)
        assertEquals(25, result.size)
        assertEquals(2, adb.executedCommands.size)
    }

    @Test
    fun `disableBloatwareSafe returns last fallback error and normalizes not allowed`() = runBlocking {
        adb.handler = { cmd ->
            when {
                cmd.startsWith("pm disable-user") -> ShellResult(0, "Exception: not allowed to disable")
                cmd.startsWith("pm uninstall") -> ShellResult(1, "", "Failure [DELETE_FAILED_INTERNAL_ERROR]")
                cmd.startsWith("pm suspend") -> ShellResult(1, "", "Suspend denied on OEM ROM")
                else -> ShellResult(0, "")
            }
        }
        val res = engine.disableBloatwareSafe(
            TestFixtures.device(),
            TestFixtures.xiaomiCnDriver(),
            BloatwareEntry("com.oem.bloat", "Bloat", "Recommended", "Desc")
        )
        assertFalse(res.isSuccess)
        assertTrue(res.error.contains("Suspend denied on OEM ROM"))
    }

    @Test
    fun `runArtDexopt times out cleanly and prior state snapshots are removed on direct disable`() = runBlocking {
        val slowAdb = object : FakeAdbShellGateway(isSessionConnected = true) {
            override suspend fun exec(command: String): ShellResult {
                if (command == "cmd package bg-dexopt-job") {
                    delay(250L)
                }
                return super.exec(command)
            }
        }
        val shortEngine = OptimizationEngine(slowAdb, snapshots, dexoptTimeoutMs = 40L)
        val artRes = shortEngine.runArtDexopt(TestFixtures.device(), TestFixtures.xiaomiCnDriver())
        assertFalse(artRes.isSuccess)
        assertTrue(artRes.error.contains("quá thời gian chờ"))

        adb.handler = { cmd ->
            when (cmd) {
                "dumpsys power" -> ShellResult(0, "mFixedPerformanceModeEnabled=true")
                "am get-standby-bucket com.shopee.vn" -> ShellResult(0, "20")
                "cmd appops get com.shopee.vn RUN_ANY_IN_BACKGROUND" -> ShellResult(0, "RUN_ANY_IN_BACKGROUND: ignore")
                else -> ShellResult(0, "")
            }
        }
        val dev = TestFixtures.device(sdkInt = 34)
        val drv = TestFixtures.xiaomiCnDriver()
        assertTrue(engine.setFixedPerformanceMode(dev, drv, true).isSuccess)
        assertEquals("true", snapshots.loadAll().single { it.type == "power_fixed_perf" }.previousValue)
        assertTrue(engine.setFixedPerformanceMode(dev, drv, false).isSuccess)
        assertTrue(snapshots.loadAll().none { it.type == "power_fixed_perf" })

        assertTrue(engine.setAppStandbyRestriction(dev, drv, "com.shopee.vn", true).isSuccess)
        assertEquals("working_set|ignore", snapshots.loadAll().single { it.type == "app_standby" }.previousValue)
        assertTrue(engine.setAppStandbyRestriction(dev, drv, "com.shopee.vn", false).isSuccess)
        assertTrue(snapshots.loadAll().none { it.type == "app_standby" })
    }
}
