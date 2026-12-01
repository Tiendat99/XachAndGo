package vn.droidtune.adb.ui

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.droidtune.adb.adb.AdbErrorKind
import vn.droidtune.adb.adb.AdbFailureException
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.adb.WirelessPairingBridge
import vn.droidtune.adb.core.ApkDownloadResult
import vn.droidtune.adb.core.AppReleaseInfo
import vn.droidtune.adb.core.DriverLoadResult
import vn.droidtune.adb.core.RomRegion
import vn.droidtune.adb.core.SnapshotManager
import vn.droidtune.adb.core.UpdateCheckResult
import vn.droidtune.adb.testutil.FakeAdbShellGateway
import vn.droidtune.adb.testutil.FakeDriverRepository
import vn.droidtune.adb.testutil.FakeUpdateRepository
import vn.droidtune.adb.testutil.TestFixtures
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainViewModelTest {

    private lateinit var app: Application
    private lateinit var adb: FakeAdbShellGateway
    private lateinit var snapshots: SnapshotManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        File(app.filesDir, "rollback_snapshots.json").delete()
        app.getSharedPreferences("xach_and_go_prefs", 0).edit().clear().commit()
        WirelessPairingBridge.reset()
        adb = FakeAdbShellGateway(isSessionConnected = false)
        snapshots = SnapshotManager(app)
    }

    private fun awaitCondition(timeoutMs: Long = 2500L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition timed out", predicate())
    }

    @Test
    fun `pre-2020 device locks driver load and logs SafetyGate reason`() {
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(sdkInt = 30, firstApiLevel = 28),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.logs.isNotEmpty() }

        assertNull(vm.uiState.value.driver)
        assertTrue(vm.uiState.value.driverStatus.contains("2020"))
        assertTrue(vm.uiState.value.driverError)
    }

    @Test
    fun `pair, connect, debloat, freeze, and rollback update UI state and package lists`() {
        val disabled = mutableSetOf<String>()
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.miui.analytics\npackage:com.xiaomi.joyose")
                cmd == "pm list packages -e" -> {
                    val active = listOf("com.miui.analytics", "com.xiaomi.joyose").filter { it !in disabled }
                    ShellResult(0, active.joinToString("\n") { "package:$it" })
                }
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd.startsWith("pm disable-user --user 0 ") -> {
                    disabled += cmd.removePrefix("pm disable-user --user 0 ").trim()
                    ShellResult(0, "Package disabled")
                }
                cmd.startsWith("pm enable ") -> {
                    disabled -= cmd.removePrefix("pm enable ").trim()
                    ShellResult(0, "Package enabled")
                }
                else -> ShellResult(0, "")
            }
        }

        val driver = TestFixtures.xiaomiCnDriver()
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(driver)),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }
        assertNotNull(vm.uiState.value.driver)

        // Invalid pairing payloads produce activeError without touching ADB
        vm.pairWirelessAdb("bad", "123")
        awaitCondition { vm.uiState.value.activeError != null }
        assertFalse(vm.uiState.value.isAdbConnected)

        vm.pairWirelessAdb("70000", "123456")
        awaitCondition { vm.uiState.value.activeError != null }
        assertFalse(vm.uiState.value.isAdbConnected)

        vm.pairWirelessAdb("37123", "abcdef")
        awaitCondition { vm.uiState.value.activeError != null }
        assertFalse(vm.uiState.value.isAdbConnected)

        // Valid pairing succeeds and auto-connects
        vm.pairWirelessAdb("37123", "123456")
        awaitCondition { vm.uiState.value.isAdbConnected }
        assertNull(vm.uiState.value.activeError)
        assertEquals(setOf("com.miui.analytics", "com.xiaomi.joyose"), vm.uiState.value.enabledPackages)

        val recommended = driver.bloatware.first { it.pkg == "com.miui.analytics" }
        vm.debloatItem(recommended)
        awaitCondition { "com.miui.analytics" in vm.uiState.value.disabledPackages }
        assertFalse("com.miui.analytics" in vm.uiState.value.enabledPackages)

        val joyose = driver.bloatware.first { it.pkg == "com.xiaomi.joyose" }
        vm.freezeItem(joyose)
        awaitCondition { "com.xiaomi.joyose" in vm.uiState.value.frozenPackages }

        val disableSnap = vm.uiState.value.snapshots.first { it.target == "com.miui.analytics" }
        vm.rollback(disableSnap)
        awaitCondition { "com.miui.analytics" !in vm.uiState.value.disabledPackages }
        assertTrue("com.miui.analytics" in vm.uiState.value.enabledPackages)
    }

    @Test
    fun `feature apply transitions featureStatuses to APPLIED on success and FAILED with activeError on failure`() {
        var failDns = false
        var dnsHost = ""
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> {
                    if (failDns) {
                        ShellResult(-1, "", "SecurityException: denied")
                    } else {
                        dnsHost = "dns.adguard-dns.com"
                        ShellResult(0, "")
                    }
                }
                cmd == "settings get global private_dns_mode" ->
                    ShellResult(0, if (dnsHost.isNotEmpty()) "hostname" else "opportunistic")
                cmd == "settings get global private_dns_specifier" ->
                    ShellResult(0, dnsHost)
                else -> ShellResult(0, "")
            }
        }

        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        vm.applyPrivateDns("dns.adguard-dns.com")
        awaitCondition { vm.uiState.value.featureStatuses[FeatureId.PRIVATE_DNS]?.phase == ApplyPhase.APPLIED }
        assertEquals("dns.adguard-dns.com", vm.uiState.value.featureStatuses[FeatureId.PRIVATE_DNS]?.detail)
        assertNotNull(vm.uiState.value.lastSuccessBanner)

        failDns = true
        vm.applyPrivateDns("dns.adguard-dns.com")
        awaitCondition { vm.uiState.value.featureStatuses[FeatureId.PRIVATE_DNS]?.phase == ApplyPhase.FAILED }
        assertNotNull(vm.uiState.value.activeError)
        assertTrue(vm.uiState.value.activeError!!.message.contains("SecurityException"))

        vm.clearError()
        vm.clearSuccessBanner()
        assertNull(vm.uiState.value.activeError)
        assertNull(vm.uiState.value.lastSuccessBanner)
    }

    @Test
    fun `hideAdbForBanking updates isAdbConnected to false and marks BANKING_HIDE_ADB applied`() {
        adb.isSessionConnected = true
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }
        assertTrue(vm.uiState.value.isAdbConnected)

        vm.hideAdbForBanking()
        awaitCondition { !vm.uiState.value.isAdbConnected }
        assertFalse(vm.uiState.value.isAdbConnected)
        assertTrue(vm.uiState.value.bankingApplied)
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.BANKING_HIDE_ADB]?.phase)
    }

    @Test
    fun `update checker detects new release, downloads verified APK, and handles errors cleanly`() {
        val dummyApk = File(app.cacheDir, "test-update.apk").apply { writeText("apk") }
        val release = AppReleaseInfo(
            versionTag = "v2.0.0",
            versionName = "2.0.0",
            title = "v2.0.0",
            releaseNotes = "New KitKat UI",
            htmlUrl = "https://github.com/Tiendat99/XachAndGo/releases/tag/v2.0.0",
            apkDownloadUrl = "https://github.com/Tiendat99/XachAndGo/releases/download/v2.0.0/XachAndGo.apk",
            apkFileName = "XachAndGo.apk",
            apkSizeBytes = 6_000_000L
        )
        val updater = FakeUpdateRepository(
            checkResult = UpdateCheckResult.UpdateAvailable("1.1.0", release),
            downloadResult = ApkDownloadResult.Success(dummyApk, sha256Verified = true, sha256Hex = "abc123")
        )
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true,
            updateChecker = updater,
            autoCheckUpdates = true
        )

        awaitCondition { vm.uiState.value.updateState is UpdateUiState.Available }
        assertEquals(1, updater.checkCalls)

        vm.downloadUpdate(release)
        awaitCondition { vm.uiState.value.updateState is UpdateUiState.ReadyToInstall }
        val ready = vm.uiState.value.updateState as UpdateUiState.ReadyToInstall
        assertTrue(ready.sha256Verified)
        assertEquals(dummyApk, ready.apkFile)

        updater.downloadResult = ApkDownloadResult.Error("SHA-256 mismatch")
        vm.downloadUpdate(release)
        awaitCondition { vm.uiState.value.updateState is UpdateUiState.Error }
        assertNotNull(vm.uiState.value.activeError)

        vm.dismissUpdateBanner()
        assertEquals(UpdateUiState.Idle, vm.uiState.value.updateState)
    }

    @Test
    fun `language switch persists across MainViewModel instances`() {
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = false
        )
        assertEquals(AppLanguage.VI, vm.uiState.value.language)
        vm.setLanguage(AppLanguage.EN)
        assertEquals(AppLanguage.EN, vm.uiState.value.language)

        val vmReloaded = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = false
        )
        assertEquals(AppLanguage.EN, vmReloaded.uiState.value.language)
    }

    @Test
    fun `MainViewModel pairs via pasted IP-Port and syncs with WirelessPairingBridge events`() {
        adb.handler = { cmd ->
            if (cmd == "pm list packages") ShellResult(0, "package:com.zing.zalo") else ShellResult(0, "")
        }
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        vm.pairWirelessAdb("192.168.1.8:39111", "445 566")
        awaitCondition { vm.uiState.value.isAdbConnected }
        assertTrue(adb.executedCommands.contains("PAIR:39111:445566@192.168.1.8"))

        WirelessPairingBridge.emitResult(connected = false, isError = true, message = "Pair timeout")
        awaitCondition { vm.uiState.value.activeError?.source == "NotificationPairing" }

        adb.isSessionConnected = true
        WirelessPairingBridge.emitResult(connected = true, isError = false, message = "Connected from notification")
        awaitCondition { vm.uiState.value.lastSuccessBanner == "Connected from notification" }
        assertNull(vm.uiState.value.activeError)

        vm.reportNotificationPermissionNeeded()
        assertEquals("NotificationPermission", vm.uiState.value.activeError?.source)

        vm.notifyNotificationPairingStarted()
        assertNull(vm.uiState.value.activeError)
        assertTrue(vm.uiState.value.isNotificationPairingActive)
        assertEquals(AdbConnectionPhase.DISCOVERING, vm.uiState.value.adbConnectionPhase)
    }

    @Test
    fun `theme mode toggles and persists across MainViewModel restarts`() {
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = false
        )
        assertEquals(ThemeMode.SYSTEM, vm.uiState.value.themeMode)

        vm.toggleThemeMode(currentlyDark = false)
        assertEquals(ThemeMode.DARK, vm.uiState.value.themeMode)

        val reloaded = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = false
        )
        assertEquals(ThemeMode.DARK, reloaded.uiState.value.themeMode)

        reloaded.toggleThemeMode(currentlyDark = true)
        assertEquals(ThemeMode.LIGHT, reloaded.uiState.value.themeMode)
    }

    @Test
    fun `applyAllRecommended runs 1-tap optimization to 100 percent and handles partial failure cleanly`() {
        var dnsMode = "opportunistic"
        var dnsHost = ""
        var animScale = "1.0"
        var locale = "zh-CN"
        var whitelisted = false
        var failLocale = false

        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd.contains("dumpsys deviceidle whitelist +") -> {
                    whitelisted = true
                    ShellResult(0, "")
                }
                cmd == "dumpsys deviceidle whitelist" -> ShellResult(
                    0,
                    if (whitelisted) "user,com.google.android.gms,1000\nuser,com.zing.zalo,1001" else ""
                )
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> {
                    dnsMode = "hostname"
                    dnsHost = "dns.adguard-dns.com"
                    ShellResult(0, "")
                }
                cmd == "settings get global private_dns_mode" -> ShellResult(0, dnsMode)
                cmd == "settings get global private_dns_specifier" -> ShellResult(0, dnsHost)
                cmd.contains("window_animation_scale 0.5") -> {
                    animScale = "0.5"
                    ShellResult(0, "")
                }
                cmd.startsWith("settings get global window_animation_scale") -> ShellResult(0, animScale)
                cmd.startsWith("settings get global transition_animation_scale") -> ShellResult(0, animScale)
                cmd.startsWith("settings get global animator_duration_scale") -> ShellResult(0, animScale)
                cmd.contains("settings put system system_locales vi-VN") -> {
                    if (failLocale) ShellResult(1, "", "Locale denied") else {
                        locale = "vi-VN"
                        ShellResult(0, "")
                    }
                }
                cmd == "settings get system system_locales" -> ShellResult(0, locale)
                else -> ShellResult(0, "")
            }
        }

        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }
        assertEquals(0, vm.uiState.value.appliedPercent)

        // Partial failure on locale keeps the other 3 features APPLIED (75%) and shows activeError
        failLocale = true
        vm.applyAllRecommended(listOf("com.zing.zalo"))
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.operationProgress == null && vm.uiState.value.appliedPercent == 75 }
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.PRIVATE_DNS]?.phase)
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.ANIMATION_SCALE]?.phase)
        assertEquals(ApplyPhase.FAILED, vm.uiState.value.featureStatuses[FeatureId.FORCE_LOCALE_VI]?.phase)
        assertNotNull(vm.uiState.value.activeError)

        // Retry 1-tap when locale succeeds -> reaches 100%
        failLocale = false
        vm.applyAllRecommended(listOf("com.zing.zalo"))
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.appliedPercent == 100 }
        assertEquals(100, vm.uiState.value.appliedPercent)
        assertNull(vm.uiState.value.activeError)
    }

    @Test
    fun `debloatAllRecommended disables all recommended bloatware with rollback snapshots and updates percent`() {
        val disabled = mutableSetOf<String>()
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.miui.analytics\npackage:com.xiaomi.joyose")
                cmd == "pm list packages -e" -> {
                    val active = listOf("com.miui.analytics", "com.xiaomi.joyose").filter { it !in disabled }
                    ShellResult(0, active.joinToString("\n") { "package:$it" })
                }
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd.startsWith("pm disable-user --user 0 ") -> {
                    disabled += cmd.removePrefix("pm disable-user --user 0 ").trim()
                    ShellResult(0, "Success")
                }
                else -> ShellResult(0, "")
            }
        }

        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        vm.debloatAllRecommended()
        awaitCondition { !vm.uiState.value.isBusy && "com.miui.analytics" in vm.uiState.value.disabledPackages }
        assertEquals(100, vm.uiState.value.debloatRecommendedPercent)
        assertFalse("com.xiaomi.joyose" in vm.uiState.value.disabledPackages) // Advanced tier remains protected
        assertTrue(vm.uiState.value.snapshots.any { it.target == "com.miui.analytics" })
    }

    @Test
    fun `connectWirelessAdb maps PAIRING_REQUIRED to AdbConnectionPhase_PAIRING_REQUIRED`() {
        adb.isSessionConnected = false
        adb.connectShouldSucceed = false
        adb.connectExceptionOverride = AdbFailureException(
            AdbErrorKind.PAIRING_REQUIRED,
            "Device requires new pairing"
        )
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = false
        )
        vm.connectWirelessAdb()
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.activeError != null }
        assertEquals(AdbConnectionPhase.PAIRING_REQUIRED, vm.uiState.value.adbConnectionPhase)
    }

    @Test
    fun `Global ROM excludes notifications and locale while 1-tap applies driver tweaks and debloat to 100 percent`() {
        var dnsMode = "opportunistic"
        var dnsHost = ""
        var animScale = "1.0"
        var bleScan = "1"
        val disabled = mutableSetOf<String>()
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.samsung.android.app.tips")
                cmd == "pm list packages -e" -> ShellResult(
                    0,
                    if ("com.samsung.android.app.tips" in disabled) "" else "package:com.samsung.android.app.tips"
                )
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd.startsWith("pm disable-user --user 0 ") -> {
                    disabled += cmd.removePrefix("pm disable-user --user 0 ").trim()
                    ShellResult(0, "Success")
                }
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> {
                    dnsMode = "hostname"; dnsHost = "dns.adguard-dns.com"; ShellResult(0, "")
                }
                cmd == "settings get global private_dns_mode" -> ShellResult(0, dnsMode)
                cmd == "settings get global private_dns_specifier" -> ShellResult(0, dnsHost)
                cmd.contains("window_animation_scale 0.5") -> { animScale = "0.5"; ShellResult(0, "") }
                cmd.startsWith("settings get global window_animation_scale") -> ShellResult(0, animScale)
                cmd.startsWith("settings get global transition_animation_scale") -> ShellResult(0, animScale)
                cmd.startsWith("settings get global animator_duration_scale") -> ShellResult(0, animScale)
                cmd == "settings get global ble_scan_always_enabled" -> ShellResult(0, bleScan)
                cmd.contains("settings put global ble_scan_always_enabled 0") -> { bleScan = "0"; ShellResult(0, "") }
                else -> ShellResult(0, "")
            }
        }

        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.samsungGlobalDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }
        vm.refreshDeviceStatus()
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.installedPackages.isNotEmpty() }

        // Global ROM must exclude NOTIFICATIONS & FORCE_LOCALE_VI
        assertFalse(FeatureId.NOTIFICATIONS in vm.uiState.value.coreOptimizeFeatures)
        assertFalse(FeatureId.FORCE_LOCALE_VI in vm.uiState.value.coreOptimizeFeatures)
        assertEquals(0, vm.uiState.value.appliedPercent)

        // 1-Tap applies DNS + Anim + BLE tweak + Samsung Tips debloat -> 100%
        vm.applyAllRecommended(emptyList())
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.appliedPercent == 100 }
        assertEquals(100, vm.uiState.value.appliedPercent)
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.tweakStatuses["ble_scan_off"]?.phase)
        assertTrue("com.samsung.android.app.tips" in vm.uiState.value.disabledPackages)
    }
}
