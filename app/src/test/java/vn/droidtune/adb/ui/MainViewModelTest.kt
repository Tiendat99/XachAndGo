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
import vn.droidtune.adb.adb.FloatingPairingBridge
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.core.ApkDownloadResult
import vn.droidtune.adb.core.AppReleaseInfo
import vn.droidtune.adb.core.DriverLoadResult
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
        FloatingPairingBridge.reset()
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
    fun `MainViewModel pairs via pasted IP-Port and syncs with FloatingPairingBridge events`() {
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

        // Test inline IP:Port + spaced code parsing
        vm.pairWirelessAdb("192.168.1.8:39111", "445 566")
        awaitCondition { vm.uiState.value.isAdbConnected }
        assertTrue(adb.executedCommands.contains("PAIR:39111:445566"))

        // Simulate floating bubble running & reporting error -> success
        FloatingPairingBridge.setRunning(running = true, expanded = false)
        awaitCondition { vm.uiState.value.isFloatingBubbleActive }

        FloatingPairingBridge.emitResult(connected = false, isError = true, message = "Pair timeout")
        awaitCondition { vm.uiState.value.activeError?.source == "FloatingBubble" }

        adb.isSessionConnected = true
        FloatingPairingBridge.emitResult(connected = true, isError = false, message = "Connected from bubble")
        awaitCondition { vm.uiState.value.lastSuccessBanner == "Connected from bubble" }
        assertNull(vm.uiState.value.activeError)

        vm.reportOverlayPermissionNeeded()
        assertEquals("OverlayPermission", vm.uiState.value.activeError?.source)

        vm.notifyFloatingBubbleStarted()
        assertNull(vm.uiState.value.activeError)
        assertTrue(vm.uiState.value.isFloatingBubbleActive)
    }
}
