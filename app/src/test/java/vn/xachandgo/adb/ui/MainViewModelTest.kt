package vn.xachandgo.adb.ui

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
import vn.xachandgo.adb.adb.AdbErrorKind
import vn.xachandgo.adb.adb.AdbFailureException
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.adb.WirelessPairingBridge
import vn.xachandgo.adb.core.ApkDownloadResult
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.ConfigProfileManager
import vn.xachandgo.adb.core.DriverLoadResult
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.core.UpdateCheckResult
import vn.xachandgo.adb.testutil.FakeAdbShellGateway
import vn.xachandgo.adb.testutil.FakeDriverRepository
import vn.xachandgo.adb.testutil.FakeUpdateRepository
import vn.xachandgo.adb.testutil.TestFixtures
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

    private fun awaitCondition(timeoutMs: Long = 5000L, predicate: () -> Boolean) {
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
                cmd.startsWith("pm enable --user 0 ") -> {
                    disabled -= cmd.removePrefix("pm enable --user 0 ").trim()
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
        assertEquals(setOf("com.miui.analytics", "com.xiaomi.joyose"), vm.uiState.value.installedPackages)
        assertTrue(vm.uiState.value.disabledPackages.isEmpty())

        val recommended = driver.bloatware.first { it.pkg == "com.miui.analytics" }
        vm.debloatItem(recommended)
        awaitCondition { "com.miui.analytics" in vm.uiState.value.disabledPackages }

        val joyose = driver.bloatware.first { it.pkg == "com.xiaomi.joyose" }
        vm.freezeItem(joyose)
        awaitCondition { "com.xiaomi.joyose" in vm.uiState.value.frozenPackages }

        val disableSnap = vm.uiState.value.snapshots.first { it.target == "com.miui.analytics" }
        vm.rollback(disableSnap)
        awaitCondition { "com.miui.analytics" !in vm.uiState.value.disabledPackages }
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
        assertFalse(vm.uiState.value.activeError!!.message.contains("SecurityException"))
        assertTrue(vm.uiState.value.activeError!!.technicalDetails.contains("SecurityException"))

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
            releaseNotes = "Minimalist UI refresh",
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
        assertNull(vm.uiState.value.activeError)
        assertEquals("SHA-256 mismatch", (vm.uiState.value.updateState as UpdateUiState.Error).message)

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
        var dnsSetAttempted = false
        var animScale = "1.0"
        var locale = "zh-CN"
        val whitelistedPkgs = mutableSetOf<String>()
        var failLocale = false

        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd.contains("dumpsys deviceidle whitelist +") -> {
                    Regex("dumpsys deviceidle whitelist \\+([\\w.]+)").findAll(cmd)
                        .forEach { whitelistedPkgs += it.groupValues[1] }
                    ShellResult(0, "")
                }
                cmd == "dumpsys deviceidle whitelist" -> ShellResult(
                    0,
                    whitelistedPkgs.joinToString("\n") { "user,$it,1000" }
                )
                cmd.contains("private_dns_specifier") || cmd.contains("dns.adguard-dns.com") -> {
                    if (cmd.startsWith("settings put ") || cmd.contains("dns.adguard-dns.com")) {
                        dnsSetAttempted = true
                        dnsMode = "hostname"
                        dnsHost = "dns.adguard-dns.com"
                        ShellResult(0, "")
                    } else {
                        ShellResult(0, dnsHost)
                    }
                }
                cmd == "settings get global private_dns_mode" -> ShellResult(0, dnsMode)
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
        assertFalse(FeatureId.PRIVATE_DNS in vm.uiState.value.coreOptimizeFeatures)
        assertEquals(0, vm.uiState.value.appliedPercent)

        // Partial failure on locale keeps the other 2 core features APPLIED ((2 * 100) / 3 == 66%) and shows activeError
        failLocale = true
        vm.applyPreset(vm.uiState.value.selectedPreset, listOf("com.zing.zalo"))
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.operationProgress == null && vm.uiState.value.appliedPercent == 66 }
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.ANIMATION_SCALE]?.phase)
        assertEquals(ApplyPhase.FAILED, vm.uiState.value.featureStatuses[FeatureId.FORCE_LOCALE_VI]?.phase)
        assertFalse("applyPreset must not auto-apply AdGuard Private DNS", dnsSetAttempted)
        assertFalse(vm.uiState.value.featureStatuses[FeatureId.PRIVATE_DNS]?.phase == ApplyPhase.APPLIED)
        assertNotNull(vm.uiState.value.activeError)

        // Retry 1-tap when locale succeeds -> reaches 100% without touching Private DNS
        failLocale = false
        vm.applyPreset(vm.uiState.value.selectedPreset, listOf("com.zing.zalo"))
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.appliedPercent == 100 }
        assertEquals(100, vm.uiState.value.appliedPercent)
        assertFalse("applyPreset must not auto-apply AdGuard Private DNS", dnsSetAttempted)
        assertFalse(vm.uiState.value.featureStatuses[FeatureId.PRIVATE_DNS]?.phase == ApplyPhase.APPLIED)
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
        assertEquals(vm.uiState.value.recommendedDebloatTotalCount, vm.uiState.value.recommendedDebloatAppliedCount)
        assertTrue(vm.uiState.value.recommendedDebloatTotalCount > 0)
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

        // Global ROM must exclude NOTIFICATIONS, FORCE_LOCALE_VI, and opt-in PRIVATE_DNS
        assertFalse(FeatureId.NOTIFICATIONS in vm.uiState.value.coreOptimizeFeatures)
        assertFalse(FeatureId.FORCE_LOCALE_VI in vm.uiState.value.coreOptimizeFeatures)
        assertFalse(FeatureId.PRIVATE_DNS in vm.uiState.value.coreOptimizeFeatures)
        assertEquals(0, vm.uiState.value.appliedPercent)

        // 1-Tap applies Anim + BLE tweak + Samsung Tips debloat -> 100% (Private DNS stays opt-in)
        vm.applyPreset(vm.uiState.value.selectedPreset, emptyList())
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.appliedPercent == 100 }
        assertEquals(100, vm.uiState.value.appliedPercent)
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.tweakStatuses["ble_scan_off"]?.phase)
        assertTrue("com.samsung.android.app.tips" in vm.uiState.value.disabledPackages)
    }

    @Test
    fun `loadDriver emits determinate progress, presets apply cleanly, and rollbackAll restores everything`() {
        var dnsMode = "opportunistic"
        var dnsHost = ""
        var animScale = "1.0"
        var blur = "0"
        var minHz = ""
        var peakHz = ""
        var dozeLight = ""
        var dozeInactive = ""
        var dozeSensing = ""
        var dozeLocating = ""
        val disabled = mutableSetOf<String>()

        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.samsung.android.app.tips\npackage:com.shopee.vn")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.shopee.vn")
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd == "pm list packages -3" -> ShellResult(0, "package:com.shopee.vn")
                cmd.startsWith("pm disable-user --user 0 ") -> { disabled += cmd.removePrefix("pm disable-user --user 0 ").trim(); ShellResult(0, "Success") }
                cmd.startsWith("pm enable --user 0 ") -> { disabled -= cmd.removePrefix("pm enable --user 0 ").trim(); ShellResult(0, "Success") }
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> { dnsMode = "hostname"; dnsHost = "dns.adguard-dns.com"; ShellResult(0, "") }
                cmd.contains("private_dns_mode opportunistic") -> { dnsMode = "opportunistic"; dnsHost = ""; ShellResult(0, "") }
                cmd == "settings get global private_dns_mode" -> ShellResult(0, dnsMode)
                cmd == "settings get global private_dns_specifier" -> ShellResult(0, dnsHost)
                cmd.contains("window_animation_scale 0.5") -> { animScale = "0.5"; ShellResult(0, "") }
                cmd.contains("window_animation_scale 1.0") -> { animScale = "1.0"; ShellResult(0, "") }
                cmd.startsWith("settings get global window_animation_scale") -> ShellResult(0, animScale)
                cmd.startsWith("settings get global transition_animation_scale") -> ShellResult(0, animScale)
                cmd.startsWith("settings get global animator_duration_scale") -> ShellResult(0, animScale)
                cmd == "settings get global disable_window_blurs" -> ShellResult(0, blur)
                cmd.contains("disable_window_blurs 1") -> { blur = "1"; ShellResult(0, "") }
                cmd.contains("disable_window_blurs 0") -> { blur = "0"; ShellResult(0, "") }
                cmd == "settings get system min_refresh_rate" -> ShellResult(0, minHz)
                cmd == "settings get system peak_refresh_rate" -> ShellResult(0, peakHz)
                cmd.contains("peak_refresh_rate 120.0") -> { minHz = "120.0"; peakHz = "120.0"; ShellResult(0, "") }
                cmd.contains("delete system peak_refresh_rate") -> { minHz = ""; peakHz = ""; ShellResult(0, "") }
                cmd == "cmd device_config get device_idle light_after_inactive_to" -> ShellResult(0, dozeLight)
                cmd == "cmd device_config get device_idle inactive_to" -> ShellResult(0, dozeInactive)
                cmd == "cmd device_config get device_idle sensing_to" -> ShellResult(0, dozeSensing)
                cmd == "cmd device_config get device_idle locating_to" -> ShellResult(0, dozeLocating)
                cmd.contains("inactive_to 300000") -> {
                    dozeLight = "60000"
                    dozeInactive = "300000"
                    dozeSensing = "0"
                    dozeLocating = "0"
                    ShellResult(0, "")
                }
                cmd.contains("delete device_idle light_after_inactive_to") -> { dozeLight = ""; ShellResult(0, "") }
                cmd.contains("delete device_idle inactive_to") -> { dozeInactive = ""; ShellResult(0, "") }
                cmd.contains("delete device_idle sensing_to") -> { dozeSensing = ""; ShellResult(0, "") }
                cmd.contains("delete device_idle locating_to") -> { dozeLocating = ""; ShellResult(0, "") }
                cmd == "dumpsys battery" -> ShellResult(0, "level: 90\ntemperature: 320")
                else -> ShellResult(0, "")
            }
        }

        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.samsungGlobalDriver(tweaks = emptyList()))),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL, sdkInt = 34),
            autoLoadDriver = false
        )
        val observedProgress = mutableListOf<OperationProgress>()
        vm.loadDriver()
        awaitCondition {
            vm.uiState.value.operationProgress?.let { observedProgress += it }
            vm.uiState.value.driver != null && !vm.uiState.value.isDriverLoading
        }
        assertTrue(vm.uiState.value.diagnostics?.batteryLevel == 90)

        // Run BATTERY preset -> applies core + aggressive doze + cache trim
        vm.setPreset(OptimizationPreset.BATTERY)
        vm.applyPreset(OptimizationPreset.BATTERY, emptyList())
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.appliedPercent == 100 }
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.AGGRESSIVE_DOZE]?.phase)
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.TRIM_CACHES]?.phase)

        // Apply individual new features: blurs, refresh rate, standby restriction
        vm.applyWindowBlurs(true)
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.DISABLE_WINDOW_BLURS]?.phase == ApplyPhase.APPLIED }

        vm.applyRefreshRate("120.0", "120.0")
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.REFRESH_RATE]?.phase == ApplyPhase.APPLIED }

        vm.restrictAppBackground("com.shopee.vn", true)
        awaitCondition { !vm.uiState.value.isBusy && "com.shopee.vn" in vm.uiState.value.restrictedPackages }
        assertTrue(vm.uiState.value.snapshots.size >= 4)

        // 1-Tap Rollback All clears every snapshot cleanly
        vm.rollbackAll()
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.snapshots.isEmpty() }
        assertTrue(vm.uiState.value.restrictedPackages.isEmpty())
        assertEquals("0", blur)
        assertEquals("", dozeInactive)
    }

    @Test
    fun `buildFriendlyError keeps error message concise on multi-line failures while preserving technicalDetails`() {
        adb.isSessionConnected = true
        adb.handler = { ShellResult(-1, "", "Line 1 failure detail\nLine 2 failure detail\nLine 3 failure detail") }
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        vm.applyPreset(vm.uiState.value.selectedPreset, listOf("com.zing.zalo"))
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.activeError != null }

        val err = vm.uiState.value.activeError!!
        assertTrue("Concise error summary too long: ${err.message}", err.message.length <= 150)
        assertFalse(err.message.contains("\n"))
        assertTrue(err.technicalDetails.contains("Line 3 failure detail"))
    }

    @Test
    fun `Issue 1 vivo CN debloat falls back to uninstall-user0, reports real SecurityException reason, and restores cleanly`() {
        val uninstalled = mutableSetOf<String>()
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> {
                    val active = listOf("com.vivo.browser", "com.bbk.iqoo.logsystem").filter { it !in uninstalled }
                    ShellResult(0, active.joinToString("\n") { "package:$it" })
                }
                cmd == "pm list packages -e" -> {
                    val active = listOf("com.vivo.browser", "com.bbk.iqoo.logsystem").filter { it !in uninstalled }
                    ShellResult(0, active.joinToString("\n") { "package:$it" })
                }
                cmd == "pm list packages -d" -> ShellResult(0, "")
                cmd.startsWith("pm disable-user --user 0 ") ->
                    ShellResult(0, "\nException occurred while executing 'disable-user':\njava.lang.SecurityException: Cannot disable package no root permission")
                cmd == "pm uninstall -k --user 0 com.vivo.browser" -> {
                    uninstalled += "com.vivo.browser"
                    ShellResult(0, "Success")
                }
                cmd == "pm uninstall -k --user 0 com.bbk.iqoo.logsystem" ->
                    ShellResult(1, "", "Failure [DELETE_FAILED_INTERNAL_ERROR]")
                cmd == "pm suspend --user 0 com.bbk.iqoo.logsystem" ->
                    ShellResult(0, "\nException occurred while executing 'suspend':\njava.lang.SecurityException: Cannot suspend protected daemon no root permission")
                cmd == "cmd package install-existing --user 0 com.vivo.browser" -> {
                    uninstalled -= "com.vivo.browser"
                    ShellResult(0, "Package com.vivo.browser installed")
                }
                else -> ShellResult(0, "")
            }
        }

        val vivoDriver = TestFixtures.xiaomiCnDriver().copy(
            id = "vivo_cn",
            brand = "vivo / iQOO (OriginOS CN)",
            bloatware = listOf(
                vn.xachandgo.adb.core.BloatwareEntry("com.vivo.browser", "vivo Browser (Nội địa)", "Recommended", "Browser"),
                vn.xachandgo.adb.core.BloatwareEntry("com.bbk.iqoo.logsystem", "iQOO Log System", "Recommended", "Log")
            )
        )
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(vivoDriver)),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(manufacturer = "vivo", model = "V2361A", sdkInt = 36, firstApiLevel = 34),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }
        vm.refreshDeviceStatus()
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.installedPackages.isNotEmpty() }

        vm.debloatAllRecommended()
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.activeError != null }

        assertTrue("com.vivo.browser" in vm.uiState.value.uninstalledUser0Packages)
        assertEquals(1, vm.uiState.value.recommendedDebloatAppliedCount)
        assertEquals(2, vm.uiState.value.recommendedDebloatTotalCount)
        val errMsg = vm.uiState.value.activeError!!.message
        assertFalse("Error message must not end with colon only: $errMsg", errMsg.trim().endsWith(":"))
        assertTrue("Error message must include SecurityException or vivo hint: $errMsg", errMsg.contains("SecurityException") || errMsg.contains("vivo/OriginOS"))

        vm.rollbackAll()
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.snapshots.isEmpty() }
        assertTrue(vm.uiState.value.uninstalledUser0Packages.isEmpty())
    }

    @Test
    fun `fixed performance rollback resets FIXED_PERFORMANCE status and notif-ART preferences persist`() {
        var bleScan = "1"
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "settings get global ble_scan_always_enabled" -> ShellResult(0, bleScan)
                cmd.contains("ble_scan_always_enabled 0") -> { bleScan = "0"; ShellResult(0, "") }
                cmd.contains("ble_scan_always_enabled 1") -> { bleScan = "1"; ShellResult(0, "") }
                else -> ShellResult(0, "")
            }
        }
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.samsungGlobalDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL, sdkInt = 34),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        // Preset pending count reflects BATTERY extras even when compared to RECOMMENDED
        val recPending = vm.uiState.value.pendingCountForPreset(OptimizationPreset.RECOMMENDED, false)
        val batPending = vm.uiState.value.pendingCountForPreset(OptimizationPreset.BATTERY, false)
        assertTrue("Expected BATTERY preset to have more items than RECOMMENDED", batPending > recPending)

        // Apply Fixed Performance then rollback -> status must return to NOT_APPLIED
        vm.applyFixedPerformance(true)
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.FIXED_PERFORMANCE]?.phase == ApplyPhase.APPLIED }
        val perfSnap = vm.uiState.value.snapshots.single { it.type == "power_fixed_perf" }
        vm.rollback(perfSnap)
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.FIXED_PERFORMANCE]?.phase == ApplyPhase.NOT_APPLIED }

        // Apply driver tweak then revert via revertDriverTweak
        vm.applyDriverTweak(TestFixtures.sampleBleTweak())
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.tweakStatuses["ble_scan_off"]?.phase == ApplyPhase.APPLIED }
        vm.revertDriverTweak("ble_scan_off")
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.tweakStatuses["ble_scan_off"]?.phase == ApplyPhase.NOT_APPLIED }
        assertEquals("1", bleScan)

        // Notification packages & includeArt persist across VM restarts
        vm.toggleNotifPackage("org.telegram.messenger")
        vm.toggleIncludeArtInOneTap()
        val reloaded = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.samsungGlobalDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL, sdkInt = 34),
            autoLoadDriver = false
        )
        assertTrue("org.telegram.messenger" in reloaded.uiState.value.selectedNotifPackages)
        assertTrue(reloaded.uiState.value.includeArtInOneTap)
    }

    @Test
    fun `resetting tweaks transitions badge back to NOT_APPLIED and syncConnectionState skips while busy`() {
        var dnsMode = "opportunistic"
        var dnsHost = ""
        var minHz = ""
        var peakHz = ""
        var blur = "0"
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "settings get global private_dns_mode" -> ShellResult(0, dnsMode)
                cmd == "settings get global private_dns_specifier" -> ShellResult(0, dnsHost)
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> { dnsMode = "hostname"; dnsHost = "dns.adguard-dns.com"; ShellResult(0, "") }
                cmd.contains("private_dns_mode opportunistic") -> { dnsMode = "opportunistic"; dnsHost = ""; ShellResult(0, "") }
                cmd == "settings get system min_refresh_rate" -> ShellResult(0, minHz)
                cmd == "settings get system peak_refresh_rate" -> ShellResult(0, peakHz)
                cmd.contains("peak_refresh_rate 144.0") -> { minHz = "144.0"; peakHz = "144.0"; ShellResult(0, "") }
                cmd.contains("delete system peak_refresh_rate") -> { minHz = ""; peakHz = ""; ShellResult(0, "") }
                cmd == "settings get global disable_window_blurs" -> ShellResult(0, blur)
                cmd.contains("disable_window_blurs 1") -> { blur = "1"; ShellResult(0, "") }
                cmd.contains("disable_window_blurs 0") -> { blur = "0"; ShellResult(0, "") }
                else -> ShellResult(0, "")
            }
        }
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(sdkInt = 35),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        vm.applyPrivateDns("dns.adguard-dns.com")
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.PRIVATE_DNS]?.phase == ApplyPhase.APPLIED }
        vm.applyPrivateDns("")
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.PRIVATE_DNS]?.phase == ApplyPhase.NOT_APPLIED }

        vm.applyRefreshRate("144.0", "144.0")
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.REFRESH_RATE]?.phase == ApplyPhase.APPLIED }
        vm.applyRefreshRate("default", "default")
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.REFRESH_RATE]?.phase == ApplyPhase.NOT_APPLIED }
        assertEquals("", vm.uiState.value.activeRefreshRateLabel)

        vm.applyWindowBlurs(true)
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.DISABLE_WINDOW_BLURS]?.phase == ApplyPhase.APPLIED }
        vm.applyWindowBlurs(false)
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.DISABLE_WINDOW_BLURS]?.phase == ApplyPhase.NOT_APPLIED }

        vm.applyFixedPerformance(true)
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.FIXED_PERFORMANCE]?.phase == ApplyPhase.APPLIED }
        vm.applyFixedPerformance(false)
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.featureStatuses[FeatureId.FIXED_PERFORMANCE]?.phase == ApplyPhase.NOT_APPLIED }
    }

    @Test
    fun `contextual app groups, quick restoreAllManagedApps, and JSON profile export-import work end-to-end`() {
        val disabled = mutableSetOf<String>()
        val suspended = mutableSetOf<String>()
        val whitelisted = mutableSetOf<String>()
        var dnsMode = "opportunistic"
        var dnsHost = ""
        var bleScan = "1"
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.miui.analytics\npackage:com.shopee.vn\npackage:com.zing.zalo")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.shopee.vn\npackage:com.zing.zalo")
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd == "pm list packages -3" -> ShellResult(0, "package:com.shopee.vn\npackage:com.zing.zalo")
                cmd.startsWith("pm disable-user --user 0 ") -> { disabled += cmd.removePrefix("pm disable-user --user 0 ").trim(); ShellResult(0, "Success") }
                cmd.startsWith("pm enable --user 0 ") -> { disabled -= cmd.removePrefix("pm enable --user 0 ").trim(); ShellResult(0, "Success") }
                cmd.startsWith("pm suspend --user 0 ") -> { suspended += cmd.removePrefix("pm suspend --user 0 ").trim(); ShellResult(0, "Success") }
                cmd.startsWith("pm unsuspend --user 0 ") -> { suspended -= cmd.removePrefix("pm unsuspend --user 0 ").trim(); ShellResult(0, "Success") }
                cmd.startsWith("dumpsys deviceidle whitelist +") -> {
                    val p = cmd.substringAfter("+").substringBefore(" ").trim()
                    whitelisted += p
                    ShellResult(0, "Added")
                }
                cmd == "dumpsys deviceidle whitelist" -> ShellResult(0, whitelisted.joinToString("\n") { "system,$it,10234" })
                cmd == "settings get global private_dns_mode" -> ShellResult(0, dnsMode)
                cmd == "settings get global private_dns_specifier" -> ShellResult(0, dnsHost)
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> { dnsMode = "hostname"; dnsHost = "dns.adguard-dns.com"; ShellResult(0, "") }
                cmd == "settings get global ble_scan_always_enabled" -> ShellResult(0, bleScan)
                cmd.contains("ble_scan_always_enabled 0") -> { bleScan = "0"; ShellResult(0, "") }
                else -> ShellResult(0, "")
            }
        }

        val drv = TestFixtures.xiaomiCnDriver(tweaks = listOf(TestFixtures.sampleBleTweak()))
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(drv)),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(sdkInt = 35),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null && vm.uiState.value.installedPackages.isNotEmpty() }

        // Save and apply contextual battery-restrict group
        vm.saveAppGroup("Battery Hogs", AppGroupContext.BATTERY_RESTRICT, listOf("com.shopee.vn"))
        val savedBatteryGroup = vm.uiState.value.savedAppGroups.single { it.name == "Battery Hogs" }
        vm.applyAppGroup(savedBatteryGroup)
        awaitCondition { !vm.uiState.value.isBusy && "com.shopee.vn" in vm.uiState.value.restrictedPackages }

        // Save contextual notification group
        vm.saveAppGroup("Chat Apps", AppGroupContext.NOTIFY_KEEP_ALIVE, listOf("com.zing.zalo", "org.telegram.messenger"))
        assertEquals(2, vm.uiState.value.savedAppGroups.size)

        // Debloat & freeze apps, apply DNS & tweak, then export profile
        vm.debloatAllRecommended()
        awaitCondition { !vm.uiState.value.isBusy && "com.miui.analytics" in vm.uiState.value.disabledPackages }
        vm.applyPrivateDns("dns.adguard-dns.com")
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.activeDnsHost == "dns.adguard-dns.com" }
        vm.applyDriverTweak(TestFixtures.sampleBleTweak())
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.tweakStatuses["ble_scan_off"]?.phase == ApplyPhase.APPLIED }

        val exportedJson = vm.exportConfigProfileJson("Xiaomi Backup")
        assertTrue(exportedJson.contains("dns.adguard-dns.com"))
        assertTrue(exportedJson.contains("Battery Hogs"))

        // Quick restore all managed apps
        vm.restoreAllManagedApps()
        awaitCondition {
            !vm.uiState.value.isBusy &&
                vm.uiState.value.disabledPackages.isEmpty() &&
                vm.uiState.value.restrictedPackages.isEmpty()
        }

        // Reset local DNS & prefs, then import exported JSON back onto fresh VM state
        dnsMode = "opportunistic"; dnsHost = ""; bleScan = "1"
        vm.deleteAppGroup(savedBatteryGroup.id)
        assertEquals(1, vm.uiState.value.savedAppGroups.size)

        vm.importAndApplyProfile(exportedJson, applyToDevice = true)
        awaitCondition {
            !vm.uiState.value.isBusy &&
                vm.uiState.value.activeDnsHost == "dns.adguard-dns.com" &&
                "com.miui.analytics" in vm.uiState.value.disabledPackages &&
                "com.shopee.vn" in vm.uiState.value.restrictedPackages
        }
        assertEquals("0", bleScan)
        assertTrue(vm.uiState.value.savedAppGroups.any { it.name == "Battery Hogs" })
        assertTrue(ConfigProfileManager.parseAndValidate(exportedJson) is vn.xachandgo.adb.core.ProfileParseResult.Valid)
    }

    @Test
    fun `autoDetectNotificationPackages discovers installed messaging apps and re-optimizes missing whitelist targets`() {
        val whitelisted = mutableSetOf("com.google.android.gms", "com.zing.zalo")
        var includeTelegram = false
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(
                    0,
                    if (includeTelegram) {
                        "package:com.zing.zalo\npackage:org.telegram.messenger\npackage:com.shopee.vn"
                    } else {
                        "package:com.zing.zalo\npackage:com.shopee.vn"
                    }
                )
                cmd == "pm list packages -e" -> ShellResult(
                    0,
                    if (includeTelegram) {
                        "package:com.zing.zalo\npackage:org.telegram.messenger\npackage:com.shopee.vn"
                    } else {
                        "package:com.zing.zalo\npackage:com.shopee.vn"
                    }
                )
                cmd == "pm list packages -3" -> ShellResult(
                    0,
                    if (includeTelegram) {
                        "package:com.zing.zalo\npackage:org.telegram.messenger\npackage:com.shopee.vn"
                    } else {
                        "package:com.zing.zalo\npackage:com.shopee.vn"
                    }
                )
                cmd == "dumpsys deviceidle whitelist" -> ShellResult(
                    0,
                    whitelisted.joinToString("\n") { "system,$it,10234" }
                )
                cmd.startsWith("dumpsys deviceidle whitelist +") -> {
                    Regex("whitelist \\+(\\S+)").findAll(cmd).forEach { m ->
                        whitelisted += m.groupValues[1].trim()
                    }
                    ShellResult(0, "Added")
                }
                cmd == "settings get global private_dns_mode" -> ShellResult(0, "hostname")
                cmd == "settings get global private_dns_specifier" -> ShellResult(0, "dns.adguard-dns.com")
                cmd.startsWith("settings get global window_animation_scale") -> ShellResult(0, "0.5")
                cmd.startsWith("settings get global transition_animation_scale") -> ShellResult(0, "0.5")
                cmd.startsWith("settings get global animator_duration_scale") -> ShellResult(0, "0.5")
                cmd == "settings get system system_locales" -> ShellResult(0, "vi-VN")
                else -> ShellResult(0, "")
            }
        }

        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(sdkInt = 35),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null && vm.uiState.value.installedPackages.isNotEmpty() }
        assertTrue("com.zing.zalo" in vm.uiState.value.selectedNotifPackages)
        assertTrue("com.shopee.vn" !in vm.uiState.value.selectedNotifPackages)
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)

        // Simulate user installing Telegram while device already had notifications applied once
        includeTelegram = true
        vm.refreshDeviceStatus()
        awaitCondition { !vm.uiState.value.isBusy && "org.telegram.messenger" in vm.uiState.value.selectedNotifPackages }
        assertEquals(ApplyPhase.NOT_APPLIED, vm.uiState.value.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)

        // 1-tap Optimize automatically picks up missing detected messaging app & re-whitelists it
        vm.applyPreset(vm.uiState.value.selectedPreset, vm.uiState.value.selectedNotifPackages.toList())
        awaitCondition { !vm.uiState.value.isBusy && "org.telegram.messenger" in whitelisted }
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.NOTIFICATIONS]?.phase)
    }

    @Test
    fun `smart device audit detects universal junk, toggles recommendations, applies bundle, and restricts battery hogs`() {
        val disabled = mutableSetOf<String>()
        val restricted = mutableSetOf<String>()
        val installed = listOf(
            "com.miui.analytics",
            "com.facebook.system",
            "com.shopee.vn",
            "com.zing.zalo"
        )
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, installed.joinToString("\n") { "package:$it" })
                cmd == "pm list packages -3" -> ShellResult(0, listOf("com.shopee.vn", "com.zing.zalo").joinToString("\n") { "package:$it" })
                cmd == "pm list packages -e" -> ShellResult(
                    0,
                    installed.filter { it !in disabled }.joinToString("\n") { "package:$it" }
                )
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd == "dumpsys display" -> ShellResult(
                    0,
                    "supportedModes [DisplayMode{id=1, width=1080, height=2400, fps=120.0}, DisplayMode{id=2, width=1080, height=2400, fps=60.0}]"
                )
                cmd == "getprop ro.surface_flinger.supports_background_blur" -> ShellResult(0, "1")
                cmd == "settings get global ram_expand_size" -> ShellResult(0, "0")
                cmd.contains("echo \"__PKG__:") -> {
                    val lines = Regex("echo \"__PKG__:([^=]+)=").findAll(cmd).map { match ->
                        val pkg = match.groupValues[1]
                        val ops = if (pkg in restricted) "RUN_ANY_IN_BACKGROUND: ignore" else "RUN_ANY_IN_BACKGROUND: allow"
                        val bucket = if (pkg in restricted) "45" else "10"
                        "__PKG__:$pkg=$bucket|$ops"
                    }.joinToString("\n")
                    ShellResult(0, lines)
                }
                cmd.contains("cmd appops get ") -> {
                    val pkg = Regex("cmd appops get (\\S+) RUN_ANY_IN_BACKGROUND").find(cmd)?.groupValues?.get(1).orEmpty()
                    ShellResult(0, if (pkg in restricted) "RUN_ANY_IN_BACKGROUND: ignore" else "RUN_ANY_IN_BACKGROUND: allow")
                }
                cmd.contains("pm disable-user --user 0 ") -> {
                    Regex("pm disable-user --user 0 (\\S+)").findAll(cmd).forEach { disabled += it.groupValues[1].trim() }
                    ShellResult(0, "new state: disabled-user")
                }
                cmd.contains("RUN_ANY_IN_BACKGROUND ignore") -> {
                    Regex("cmd appops set (\\S+) RUN_ANY_IN_BACKGROUND ignore").findAll(cmd).forEach {
                        restricted += it.groupValues[1].trim()
                    }
                    ShellResult(0, "")
                }
                else -> ShellResult(0, "")
            }
        }

        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(sdkInt = 35),
            autoLoadDriver = true
        )
        awaitCondition {
            val s = vm.uiState.value
            !s.isBusy && s.driver != null && s.installedPackages.isNotEmpty() && !s.auditReport?.recommendations.isNullOrEmpty()
        }

        val before = vm.uiState.value
        val beforeRecs = before.auditReport!!.recommendations
        assertEquals(120, before.deviceCapabilities.maxRefreshRateHz)
        assertTrue((before.auditReport?.safeJunkCount ?: 0) >= 1)
        assertTrue((before.auditReport?.batteryHogCount ?: 0) >= 1)
        assertTrue(beforeRecs.any { it.id == "junk_com.facebook.system" })
        assertTrue(beforeRecs.any { it.id == "hog_com.shopee.vn" })

        // Toggle optional Private DNS recommendation and verify effective selection updates cleanly
        beforeRecs.firstOrNull { it.id == "feat_private_dns" }?.let { dnsRec ->
            val wasSelected = before.isRecommendationSelected(dnsRec)
            vm.toggleRecommendationSelection(dnsRec)
            val toggled = vm.uiState.value
            val refreshedRec = toggled.auditReport!!.recommendations.first { it.id == "feat_private_dns" }
            assertEquals(!wasSelected, toggled.isRecommendationSelected(refreshedRec))
        }

        // Apply currently selected audit recommendations and verify universal + driver junk are disabled
        vm.applyAuditRecommendations(extraNotifPackages = emptyList())
        awaitCondition { !vm.uiState.value.isBusy && "com.facebook.system" in disabled }
        assertTrue("com.miui.analytics" in disabled)
        assertTrue("com.facebook.system" in disabled)

        // Bulk-restrict remaining background battery hogs
        vm.restrictAllBatteryHogs()
        awaitCondition { !vm.uiState.value.isBusy && "com.shopee.vn" in restricted }
        assertTrue("com.shopee.vn" in vm.uiState.value.restrictedPackages)
    }

    @Test
    fun `applyAuditRecommendations applies CAPTIVE_PORTAL_OFF when selected`() {
        var captiveMode = "1"
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.zing.zalo")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.zing.zalo")
                cmd == "settings get global captive_portal_mode" -> ShellResult(0, captiveMode)
                cmd.contains("captive_portal_mode 0") -> {
                    captiveMode = "0"
                    ShellResult(0, "")
                }
                else -> ShellResult(0, "")
            }
        }
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.samsungGlobalDriver(tweaks = emptyList()))),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL, sdkInt = 34),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.auditReport?.recommendations?.any { it.featureId == FeatureId.CAPTIVE_PORTAL_OFF } == true }
        val captiveRec = vm.uiState.value.auditReport!!.recommendations.first { it.featureId == FeatureId.CAPTIVE_PORTAL_OFF }
        assertFalse(vm.uiState.value.isRecommendationSelected(captiveRec))
        vm.toggleRecommendationSelection(captiveRec)
        vm.applyAuditRecommendations(extraNotifPackages = emptyList())
        awaitCondition { !vm.uiState.value.isBusy && captiveMode == "0" }
        assertEquals(ApplyPhase.APPLIED, vm.uiState.value.featureStatuses[FeatureId.CAPTIVE_PORTAL_OFF]?.phase)
    }

    @Test
    fun `pendingCountForPreset does not count REFRESH_RATE for SMOOTH when recommendedSmoothHz is null`() {
        val state = MainUiState(
            device = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL, sdkInt = 34),
            isAdbConnected = true,
            deviceCapabilities = vn.xachandgo.adb.features.DeviceCapabilities(supportedRefreshRatesHz = emptyList()),
            featureStatuses = mapOf(
                FeatureId.NOTIFICATIONS to FeatureStatus(ApplyPhase.UNAVAILABLE),
                FeatureId.FORCE_LOCALE_VI to FeatureStatus(ApplyPhase.UNAVAILABLE),
                FeatureId.PRIVATE_DNS to FeatureStatus(ApplyPhase.APPLIED),
                FeatureId.ANIMATION_SCALE to FeatureStatus(ApplyPhase.APPLIED),
                FeatureId.TRIM_CACHES to FeatureStatus(ApplyPhase.APPLIED)
            )
        )
        assertNull(state.deviceCapabilities.recommendedSmoothHz())
        assertEquals(0, state.pendingCountForPreset(OptimizationPreset.SMOOTH, includeArt = false))

        val stateWith120 = state.copy(
            deviceCapabilities = vn.xachandgo.adb.features.DeviceCapabilities(
                supportedRefreshRatesHz = listOf(60, 120),
                maxRefreshRateHz = 120
            )
        )
        assertEquals(1, stateWith120.pendingCountForPreset(OptimizationPreset.SMOOTH, includeArt = false))
    }

    @Test
    fun `banking_safe_lock persists across VM restarts and clears only on explicit connect`() {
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
        vm.hideAdbForBanking()
        awaitCondition { !vm.uiState.value.isAdbConnected && vm.uiState.value.bankingApplied }

        val prefs = app.getSharedPreferences("xach_and_go_prefs", 0)
        assertTrue(prefs.getBoolean("banking_safe_lock", false))

        adb.hasPairedPreviously = true
        adb.executedCommands.clear()
        val restarted = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = false
        )
        assertTrue(restarted.uiState.value.bankingApplied)
        restarted.syncConnectionState()
        Thread.sleep(60)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, adb.executedCommands.count { it.startsWith("CONNECT:") })

        restarted.connectWirelessAdb("")
        awaitCondition { !restarted.uiState.value.isBusy && restarted.uiState.value.isAdbConnected }
        assertFalse(restarted.uiState.value.bankingApplied)
        assertFalse(prefs.getBoolean("banking_safe_lock", true))
    }

    @Test
    fun `dismissUpdateBanner cancels in-flight update job so stale result cannot overwrite Idle`() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val slowUpdater = object : vn.xachandgo.adb.core.AppUpdateRepository {
            override suspend fun checkForUpdate(currentVersionName: String, repoSlug: String): UpdateCheckResult {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    gate.await(5, java.util.concurrent.TimeUnit.SECONDS)
                }
                return UpdateCheckResult.UpToDate("9.9.9", currentVersionName)
            }
            override suspend fun downloadAndVerifyApk(
                release: AppReleaseInfo,
                onProgress: (Float) -> Unit
            ): ApkDownloadResult = ApkDownloadResult.Error("unused")
        }
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = false,
            updateChecker = slowUpdater
        )
        vm.checkForUpdates(userInitiated = true)
        awaitCondition { vm.uiState.value.updateState is UpdateUiState.Checking }
        vm.dismissUpdateBanner()
        assertEquals(UpdateUiState.Idle, vm.uiState.value.updateState)
        gate.countDown()
        Thread.sleep(80)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(UpdateUiState.Idle, vm.uiState.value.updateState)
    }

    @Test
    fun `disconnect and failed connect invoke clearLiveDeviceState`() {
        adb.isSessionConnected = true
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.miui.analytics\npackage:com.shopee.vn")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.shopee.vn")
                cmd == "pm list packages -d" -> ShellResult(0, "package:com.miui.analytics")
                cmd == "dumpsys deviceidle whitelist" -> ShellResult(0, "user,com.zing.zalo,1001")
                cmd == "dumpsys battery" -> ShellResult(0, "level: 85\ntemperature: 310")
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
        awaitCondition { vm.uiState.value.installedPackages.isNotEmpty() && vm.uiState.value.auditReport != null }

        adb.isSessionConnected = false
        vm.refreshDeviceStatus()
        awaitCondition { !vm.uiState.value.isAdbConnected && vm.uiState.value.installedPackages.isEmpty() }
        val cleared = vm.uiState.value
        assertTrue(cleared.installedPackages.isEmpty())
        assertTrue(cleared.disabledPackages.isEmpty())
        assertTrue(cleared.frozenPackages.isEmpty())
        assertTrue(cleared.uninstalledUser0Packages.isEmpty())
        assertTrue(cleared.prioritizedPackages.isEmpty())
        assertTrue(cleared.unrestrictedHogPackages.isEmpty())
        assertNull(cleared.diagnostics)
        assertNull(cleared.auditReport)
        assertTrue(cleared.featureStatuses.isEmpty())
    }

    @Test
    fun `applyAppGroup and importAndApplyProfile remove packages from excluded_notif_packages`() {
        adb.isSessionConnected = true
        val prefs = app.getSharedPreferences("xach_and_go_prefs", 0)
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        // Exclude org.telegram.messenger via toggleNotifPackage (add then remove)
        vm.toggleNotifPackage("org.telegram.messenger")
        vm.toggleNotifPackage("org.telegram.messenger")
        assertTrue("org.telegram.messenger" in prefs.getStringSet("excluded_notif_packages", emptySet()).orEmpty())

        // Applying NOTIFY_KEEP_ALIVE group clears it from excluded_notif_packages
        vm.saveAppGroup("Chat", AppGroupContext.NOTIFY_KEEP_ALIVE, listOf("org.telegram.messenger"))
        val group = vm.uiState.value.savedAppGroups.single { it.name == "Chat" }
        vm.applyAppGroup(group)
        awaitCondition { !vm.uiState.value.isBusy }
        assertFalse("org.telegram.messenger" in prefs.getStringSet("excluded_notif_packages", emptySet()).orEmpty())

        // Exclude com.viber.voip, then import JSON profile containing it
        vm.toggleNotifPackage("com.viber.voip")
        vm.toggleNotifPackage("com.viber.voip")
        assertTrue("com.viber.voip" in prefs.getStringSet("excluded_notif_packages", emptySet()).orEmpty())

        val json = """{"schemaVersion":1,"profileName":"NotifRestore","notificationPackages":["com.viber.voip"]}"""
        vm.importAndApplyProfile(json, applyToDevice = false)
        awaitCondition { "com.viber.voip" in vm.uiState.value.selectedNotifPackages }
        assertFalse("com.viber.voip" in prefs.getStringSet("excluded_notif_packages", emptySet()).orEmpty())
    }

    @Test
    fun `loadDriver rejects untrusted URL and importAndApplyProfile rejects oversized JSON`() {
        var repoCalls = 0
        val countingRepo = object : vn.xachandgo.adb.core.OemDriverRepository {
            override suspend fun loadForDevice(device: vn.xachandgo.adb.core.DeviceInfo, baseUrl: String): DriverLoadResult {
                repoCalls++
                return DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())
            }
        }
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = countingRepo,
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = false
        )
        vm.loadDriver("http://evil.example/drivers/")
        awaitCondition { vm.uiState.value.activeError?.source == "DriverLoader" }
        assertEquals(0, repoCalls)

        vm.importAndApplyProfile("a".repeat(256 * 1024 + 10), applyToDevice = false)
        awaitCondition { vm.uiState.value.activeError?.source == "ConfigProfile" }
        assertTrue(vm.uiState.value.activeError!!.message.contains("256"))
    }

    @Test
    fun `restrictAllBatteryHogs refuses to run when ADB is disconnected`() {
        adb.isSessionConnected = false
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        vm.restrictAllBatteryHogs()
        awaitCondition { vm.uiState.value.activeError?.source == "RestrictHogs" }
        assertTrue("Expected no shell commands when offline, got ${adb.executedCommands}", adb.executedCommands.isEmpty())
    }

    @Test
    fun `syncConnectionState auto-reconnects without calling connectLocal twice`() {
        adb.isSessionConnected = false
        adb.hasPairedPreviously = true
        adb.connectShouldSucceed = true
        adb.handler = { cmd ->
            if (cmd == "pm list packages") ShellResult(0, "package:com.android.settings")
            else ShellResult(0, "")
        }

        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null && !vm.uiState.value.isDriverLoading }

        vm.syncConnectionState()
        awaitCondition { vm.uiState.value.isAdbConnected && "com.android.settings" in vm.uiState.value.installedPackages }
        assertEquals(
            "Expected connectLocal(null) to be invoked exactly once during auto-reconnect",
            1,
            adb.executedCommands.count { it == "CONNECT:auto" }
        )
    }

    @Test
    fun `setLanguage updates driverStatus source label to match new language`() {
        val cachedDriver = TestFixtures.xiaomiCnDriver().copy(fromCache = true)
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(cachedDriver)),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }

        vm.setLanguage(AppLanguage.EN)
        assertTrue(
            "Expected EN offline cache label, got '${vm.uiState.value.driverStatus}'",
            vm.uiState.value.driverStatus.contains("offline cache")
        )
        vm.setLanguage(AppLanguage.VI)
        assertTrue(
            "Expected VI offline cache label, got '${vm.uiState.value.driverStatus}'",
            vm.uiState.value.driverStatus.contains("bộ nhớ đệm ngoại tuyến")
        )
    }
}
