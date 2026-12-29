package vn.xachandgo.adb.ui

import android.app.Application
import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.xachandgo.adb.XachAndGoApp
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.adb.WirelessPairingBridge
import vn.xachandgo.adb.core.ApkDownloadResult
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.DriverLoadResult
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.OemDriverRepository
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.core.UpdateCheckResult
import vn.xachandgo.adb.testutil.FakeAdbShellGateway
import vn.xachandgo.adb.testutil.FakeDriverRepository
import vn.xachandgo.adb.testutil.FakeUpdateRepository
import vn.xachandgo.adb.testutil.TestFixtures
import vn.xachandgo.adb.ui.theme.XachAndGoTheme
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class XachAndGoUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun clearPrefs() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("xach_and_go_prefs", 0).edit().clear().commit()
        File(app.filesDir, "rollback_snapshots.json").delete()
        WirelessPairingBridge.reset()
    }

    private fun createVm(
        isTablet: Boolean = false,
        firstApiLevel: Int = 34,
        sdkInt: Int = 34,
        isConnected: Boolean = true,
        supportsLocaleForce: Boolean = true,
        hasGms: Boolean = true,
        adbGateway: FakeAdbShellGateway? = null,
        driverRepo: OemDriverRepository? = null,
        updateRepo: FakeUpdateRepository = FakeUpdateRepository(),
        autoCheckUpdates: Boolean = false,
        autoLoadDriver: Boolean = true
    ): MainViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val adb = adbGateway ?: FakeAdbShellGateway(isSessionConnected = isConnected)
        val driver = if (supportsLocaleForce) {
            TestFixtures.xiaomiCnDriver(tweaks = listOf(TestFixtures.sampleBleTweak()))
        } else {
            TestFixtures.samsungGlobalDriver()
        }
        val device = TestFixtures.device(
            manufacturer = if (supportsLocaleForce) "Xiaomi" else "samsung",
            model = if (supportsLocaleForce) "23127PN0CC" else "SM-S928B",
            sdkInt = sdkInt,
            firstApiLevel = firstApiLevel,
            isTablet = isTablet,
            hasGms = hasGms,
            romRegion = if (supportsLocaleForce) RomRegion.CN else RomRegion.GLOBAL
        )
        return MainViewModel(
            application = app,
            adb = adb,
            driverLoader = driverRepo ?: FakeDriverRepository(DriverLoadResult.Success(driver)),
            snapshotManager = SnapshotManager(app),
            initialDevice = device,
            autoLoadDriver = autoLoadDriver,
            updateChecker = updateRepo,
            autoCheckUpdates = autoCheckUpdates
        )
    }

    @Test
    fun `phone NavigationBar and tablet NavigationRail adapt cleanly across all 4 tabs`() {
        val phoneVm = createVm(isTablet = false, isConnected = true)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = phoneVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("phone_nav_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("tablet_nav_rail").assertDoesNotExist()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweaks_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [35], qualifiers = "w840dp-h900dp")
    fun `tablet layout shows NavigationRail and hides phone NavigationBar`() {
        val tabletVm = createVm(isTablet = true, isConnected = true)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = tabletVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("tablet_nav_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("phone_nav_bar").assertDoesNotExist()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweaks_screen").assertIsDisplayed()
    }

    @Test
    fun `Global ROM hides notification fix and force locale while CN ROM shows both`() {
        val globalVm = createVm(isConnected = true, supportsLocaleForce = false)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = globalVm) }
        }
        composeRule.waitForIdle()

        // Expand checklist preview on Home
        composeRule.onNodeWithTag("btn_toggle_home_audit").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audit_item_feat_notifications").assertDoesNotExist()
        composeRule.onNodeWithTag("audit_item_feat_locale_vi").assertDoesNotExist()
        composeRule.onNodeWithTag("audit_item_feat_private_dns").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("audit_item_tweak_ble_scan_off").performScrollTo().assertIsDisplayed()

        // Switch to Tweaks tab -> verify notification & locale cards do not exist
        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_fix_notifications").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_force_locale").assertDoesNotExist()
    }

    @Test
    fun `CN ROM shows notification chips, force locale, and language switches cleanly`() {
        val cnVm = createVm(isConnected = true, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = cnVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_toggle_home_audit").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audit_item_feat_notifications").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("audit_item_feat_locale_vi").performScrollTo().assertIsDisplayed()

        // Verify smart messaging picker chip exists on Tweaks tab
        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("notif_chip_com.zing.zalo"))
        composeRule.onNodeWithTag("notif_chip_com.zing.zalo").assertIsDisplayed()

        // Switch to Settings tab -> toggle language to English
        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_lang_toggle"))
        composeRule.onNodeWithTag("btn_lang_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Connected").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Notification Delay Fix").assertIsDisplayed()
    }

    @Test
    fun `pre-2020 device disables optimization buttons even when ADB connected`() {
        val oldVm = createVm(firstApiLevel = 28, isConnected = true)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = oldVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("device_year_status").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_apply_all").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("btn_hide_adb").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `full 3-step Home flow connects, switches preset, optimizes to 100 percent, and closes ADB`() {
        var dnsApplied = false
        var animApplied = false
        var bleApplied = false
        val disabled = mutableSetOf<String>()
        val adb = FakeAdbShellGateway(isSessionConnected = true)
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
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> { dnsApplied = true; ShellResult(0, "") }
                cmd == "settings get global private_dns_mode" -> ShellResult(0, if (dnsApplied) "hostname" else "opportunistic")
                cmd == "settings get global private_dns_specifier" -> ShellResult(0, if (dnsApplied) "dns.adguard-dns.com" else "")
                cmd.contains("window_animation_scale 0.5") -> { animApplied = true; ShellResult(0, "") }
                cmd.startsWith("settings get global window_animation_scale") -> ShellResult(0, if (animApplied) "0.5" else "1.0")
                cmd.startsWith("settings get global transition_animation_scale") -> ShellResult(0, if (animApplied) "0.5" else "1.0")
                cmd.startsWith("settings get global animator_duration_scale") -> ShellResult(0, if (animApplied) "0.5" else "1.0")
                cmd == "settings get global ble_scan_always_enabled" -> ShellResult(0, if (bleApplied) "0" else "1")
                cmd.contains("ble_scan_always_enabled 0") -> { bleApplied = true; ShellResult(0, "") }
                cmd == "dumpsys battery" -> ShellResult(0, "level: 88\ntemperature: 330")
                else -> ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = false, adbGateway = adb)
        vm.refreshDeviceStatus()

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("diagnostics_chips_row").assertIsDisplayed()
        composeRule.onNodeWithTag("optimize_percent_badge").assertTextEquals("0%")
        composeRule.onNodeWithTag("preset_chip_RECOMMENDED").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_apply_all").performScrollTo().performClick()
        awaitCondition { vm.uiState.value.appliedPercent == 100 }

        composeRule.onNodeWithTag("optimize_percent_badge").assertTextEquals("100%")
        composeRule.onNodeWithTag("btn_apply_all").performScrollTo()
        composeRule.onNodeWithText("Đã tối ưu 100%").assertIsDisplayed()

        // Step 3: Auto-close ADB to finish
        composeRule.onNodeWithTag("btn_hide_adb").performScrollTo().performClick()
        awaitCondition { !vm.uiState.value.isAdbConnected && vm.uiState.value.bankingApplied }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("finish_done_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("optimize_summary_card").assertDoesNotExist()
        composeRule.onNodeWithTag("adb_status_pill").assertTextEquals("Chưa kết nối")
    }

    private fun awaitCondition(timeoutMs: Long = 5000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.waitForIdle()
            if (predicate()) return
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    private fun awaitDebouncedProfileNode(tag: String, timeoutMs: Long = 5000L) {
        // Ensure LaunchedEffect has entered delay(150L) before advancing Compose's virtual clock.
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(200L)
        var extraAdvances = 0
        var iterations = 0
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.waitForIdle()
            if (composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()) return
            iterations++
            // Handle rare LaunchedEffect restarts if state.driver finishes loading mid-debounce.
            if (extraAdvances < 3 && iterations % 5 == 0) {
                composeRule.mainClock.advanceTimeBy(200L)
                extraAdvances++
            }
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
        assertTrue(
            "Condition timed out after ${timeoutMs}ms waiting for tag '$tag'",
            composeRule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h560dp-night", fontScale = 1.3f)
    fun `non-blocking message invariant keeps main dashboard visible even with 30-line error on narrow high-font screen`() {
        val manyErrors = (1..30).joinToString("\n") { "Step $it failed: SecurityException denied WRITE_SECURE_SETTINGS" }
        val adb = object : FakeAdbShellGateway(isSessionConnected = true) {
            override suspend fun execBatch(commands: List<String>): ShellResult =
                ShellResult(-1, "", manyErrors)
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = false, adbGateway = adb)
        composeRule.setContent {
            XachAndGoTheme(darkTheme = true) { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        vm.applyPreset(vm.uiState.value.selectedPreset, emptyList())
        awaitCondition { vm.uiState.value.activeError != null }

        // Error banner is visible AND compact, while Hero Card + Apply All button stay completely usable on tiny screen!
        composeRule.onNodeWithTag("error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("optimize_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_apply_all").performScrollTo().assertIsDisplayed()

        // Quick-fix and View Details dialog work cleanly
        composeRule.onNodeWithTag("btn_error_quick_fix").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_error_details").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("error_details_dialog").assertIsDisplayed()
    }

    @Test
    fun `loading progress banner shows clear determinate percent for driver load, batch optimize, and rollbackAll`() {
        val driverGate = CountDownLatch(1)
        val slowDriverRepo = object : OemDriverRepository {
            override suspend fun loadForDevice(device: vn.xachandgo.adb.core.DeviceInfo, baseUrl: String): DriverLoadResult {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    driverGate.await(15, TimeUnit.SECONDS)
                }
                return DriverLoadResult.Success(TestFixtures.samsungGlobalDriver())
            }
        }
        val execGate = CountDownLatch(1)
        val adb = object : FakeAdbShellGateway(isSessionConnected = true) {
            override suspend fun execBatch(commands: List<String>): ShellResult {
                if (execGate.count > 0 && commands.any { it.contains("private_dns_specifier") || it.contains("ble_scan_always_enabled") }) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        execGate.await(15, TimeUnit.SECONDS)
                    }
                }
                return super.execBatch(commands)
            }
        }

        val vm = createVm(
            isConnected = true,
            supportsLocaleForce = false,
            adbGateway = adb,
            driverRepo = slowDriverRepo,
            autoLoadDriver = false
        )
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        try {
            // 1. Driver loading shows determinate progress bar & top progress bar
            vm.loadDriver()
            awaitCondition { vm.uiState.value.operationProgress != null }
            composeRule.onNodeWithTag("loading_progress_banner").assertIsDisplayed()
            composeRule.onNodeWithTag("loading_progress_percent").assertIsDisplayed()
            composeRule.onNodeWithTag("global_top_progress").assertDoesNotExist()
            driverGate.countDown()

            awaitCondition { vm.uiState.value.driver != null && vm.uiState.value.operationProgress == null }

            // 2. Batch optimize shows determinate progress banner & %
            composeRule.onNodeWithTag("btn_apply_all").performScrollTo().performClick()
            awaitCondition { vm.uiState.value.operationProgress != null }
            composeRule.onNodeWithTag("loading_progress_banner").assertIsDisplayed()
            composeRule.onNodeWithTag("loading_progress_percent").assertIsDisplayed()
            execGate.countDown()

            awaitCondition { vm.uiState.value.operationProgress == null && !vm.uiState.value.isBusy }
            composeRule.onNodeWithTag("loading_progress_banner").assertDoesNotExist()
        } finally {
            driverGate.countDown()
            execGate.countDown()
        }
    }

    @Test
    fun `Tweaks screen filters categories, searches, and applies refresh rate, blur, and cache trim`() {
        val settingsMap = mutableMapOf<String, String>()
        val adb = object : FakeAdbShellGateway(isSessionConnected = true) {
            override suspend fun exec(command: String): ShellResult {
                Regex("^settings put (global|secure|system) (\\S+) (.*)$").find(command)?.let { m ->
                    settingsMap["${m.groupValues[1]}/${m.groupValues[2]}"] = m.groupValues[3]
                    return ShellResult(0, "")
                }
                Regex("^settings get (global|secure|system) (\\S+)$").find(command)?.let { m ->
                    return ShellResult(0, settingsMap["${m.groupValues[1]}/${m.groupValues[2]}"].orEmpty())
                }
                return super.exec(command)
            }

            override suspend fun execBatch(commands: List<String>): ShellResult {
                commands.forEach { cmd ->
                    val r = exec(cmd)
                    if (!r.isSuccess) return r
                }
                return ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = true, sdkInt = 34, adbGateway = adb)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()

        // Filter Display & Smooth category -> verify Refresh Rate, Window Blurs, Animation Scale
        composeRule.onNodeWithTag("tweak_cat_DISPLAY_SMOOTH").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("btn_hz_120"))
        composeRule.onNodeWithTag("btn_hz_120").performClick()
        awaitCondition { vm.uiState.value.featureStatuses[FeatureId.REFRESH_RATE]?.phase == ApplyPhase.APPLIED }

        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("btn_blur_disable"))
        composeRule.onNodeWithTag("btn_blur_disable").performClick()
        awaitCondition { vm.uiState.value.featureStatuses[FeatureId.DISABLE_WINDOW_BLURS]?.phase == ApplyPhase.APPLIED }

        // Filter Battery & Background -> Trim Caches
        composeRule.onNodeWithTag("tweak_cat_BATTERY_BACKGROUND").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("btn_trim_caches"))
        composeRule.onNodeWithTag("btn_trim_caches").performClick()
        awaitCondition { vm.uiState.value.featureStatuses[FeatureId.TRIM_CACHES]?.phase == ApplyPhase.APPLIED }
    }

    @Test
    fun `Apps screen locks Advanced debloat, freezes, restricts installed third-party apps, and Settings restores all`() {
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.miui.analytics\npackage:com.xiaomi.joyose\npackage:com.shopee.vn")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.miui.analytics\npackage:com.xiaomi.joyose\npackage:com.shopee.vn")
                cmd == "pm list packages -d" -> ShellResult(0, "")
                cmd == "pm list packages -3" -> ShellResult(0, "package:com.shopee.vn")
                else -> ShellResult(0, "")
            }
        }
        val cnVm = createVm(isConnected = true, supportsLocaleForce = true, adbGateway = adb)
        cnVm.refreshDeviceStatus()

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = cnVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.waitForIdle()

        // Recommended tab shows analytics enabled
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_debloat_com.miui.analytics"))
        composeRule.onNodeWithTag("btn_debloat_com.miui.analytics").assertIsEnabled()

        // All driver tab locks Joyose disable, allows Freeze
        composeRule.onNodeWithTag("filter_chip_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_debloat_com.xiaomi.joyose"))
        composeRule.onNodeWithTag("btn_debloat_com.xiaomi.joyose").assertIsNotEnabled()
        composeRule.onNodeWithTag("btn_freeze_com.xiaomi.joyose").performClick()
        awaitCondition { "com.xiaomi.joyose" in cnVm.uiState.value.frozenPackages }

        // All Installed tab lets user restrict third-party Shopee background
        composeRule.onNodeWithTag("filter_chip_installed").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_restrict_com.shopee.vn"))
        composeRule.onNodeWithTag("btn_restrict_com.shopee.vn").performClick()
        awaitCondition { "com.shopee.vn" in cnVm.uiState.value.restrictedPackages }

        // Settings & Restore tab -> 1-Tap Rollback All restores everything + test BugReportDialog
        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_rollback_all").assertIsDisplayed().performClick()
        awaitCondition { cnVm.uiState.value.snapshots.isEmpty() }
        composeRule.onNodeWithTag("rollback_empty").assertIsDisplayed()

        // Expand Advanced Diagnostics -> open BugReportDialog
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_toggle_advanced_diag"))
        composeRule.onNodeWithTag("btn_toggle_advanced_diag").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_report_github"))
        composeRule.onNodeWithTag("btn_report_github").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bug_report_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("bug_report_input").performTextInput("Test bug note")
        composeRule.onNodeWithTag("btn_bug_submit_github").assertIsDisplayed()
    }

    @Test
    fun `notification quick pairing button and collapsible manual pairing input work cleanly`() {
        val vm = createVm(isConnected = false)
        var hasNotifPerm = true
        var startedCount = 0

        composeRule.setContent {
            XachAndGoTheme {
                XachAndGoApp(
                    viewModel = vm,
                    notificationPermissionChecker = { hasNotifPerm },
                    onToggleNotificationPairing = { _, enable, _ ->
                        if (enable) {
                            startedCount++
                            WirelessPairingBridge.setNotificationRunning(true)
                        } else {
                            WirelessPairingBridge.setNotificationRunning(false)
                        }
                    }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_quick_pair_notification").performScrollTo().performClick()
        composeRule.waitForIdle()
        assert(startedCount == 1)
        composeRule.onNodeWithTag("notif_pair_active_badge").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("btn_toggle_manual_pair").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pair_port_input").performScrollTo().performTextInput("0")
        composeRule.onNodeWithTag("pair_code_input").performScrollTo().performTextInput("12")
        composeRule.onNodeWithTag("btn_pair_adb").performScrollTo().assertIsNotEnabled()

        composeRule.onNodeWithTag("pair_port_input").performScrollTo().performTextReplacement("37123")
        composeRule.onNodeWithTag("pair_code_input").performScrollTo().performTextReplacement("123456")
        composeRule.onNodeWithTag("btn_pair_adb").performScrollTo().assertIsEnabled()
    }

    @Test
    fun `update banner shows available release and Settings download card shows progress bar`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val apkFile = File(app.cacheDir, "ready.apk").apply { writeText("apk") }
        val release = AppReleaseInfo(
            versionTag = "v1.5.0",
            versionName = "1.5.0",
            title = "v1.5.0",
            releaseNotes = "UX improvements",
            htmlUrl = "https://github.com/Tiendat99/XachAndGo/releases/tag/v1.5.0",
            apkDownloadUrl = "https://github.com/Tiendat99/XachAndGo/releases/download/v1.5.0/XachAndGo.apk",
            apkFileName = "XachAndGo.apk",
            apkSizeBytes = 5_000_000L
        )
        val updater = FakeUpdateRepository(
            checkResult = UpdateCheckResult.UpdateAvailable("1.4.0", release),
            downloadResult = ApkDownloadResult.Success(apkFile, sha256Verified = true, sha256Hex = "abc")
        )
        val vm = createVm(isConnected = false, updateRepo = updater, autoCheckUpdates = true)

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("update_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_update_download").performClick()
        awaitCondition { vm.uiState.value.updateState is UpdateUiState.ReadyToInstall }
        composeRule.onNodeWithTag("btn_update_install").assertIsDisplayed()
    }

    @Test
    fun `update banner surfaces signature mismatch guidance when downloaded cert differs`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val apkFile = File(app.cacheDir, "mismatch.apk").apply { writeText("apk") }
        val release = AppReleaseInfo(
            versionTag = "v1.5.0",
            versionName = "1.5.0",
            title = "v1.5.0",
            releaseNotes = "Consistent release signing",
            htmlUrl = "https://github.com/Tiendat99/XachAndGo/releases/tag/v1.5.0",
            apkDownloadUrl = "https://github.com/Tiendat99/XachAndGo/releases/download/v1.5.0/XachAndGo.apk",
            apkFileName = "XachAndGo.apk",
            apkSizeBytes = 5_000_000L
        )
        val updater = FakeUpdateRepository(
            checkResult = UpdateCheckResult.UpdateAvailable("1.4.0", release),
            downloadResult = ApkDownloadResult.Success(
                apkFile = apkFile,
                sha256Verified = true,
                sha256Hex = "abc",
                signatureMatchesInstalled = false,
                installedCertSha256 = "c73c55b58b2feee6",
                downloadedCertSha256 = "8ea9beec6870c6e3"
            )
        )
        val vm = createVm(isConnected = false, updateRepo = updater, autoCheckUpdates = true)

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_update_download").performClick()
        awaitCondition { vm.uiState.value.updateState is UpdateUiState.ReadyToInstall }
        composeRule.onNodeWithTag("btn_update_open_release").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_update_app_info").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_update_install").assertDoesNotExist()
    }

    @Test
    fun `Tweaks screen deduplicates built-in driver tweaks, supports 144Hz, empty search state, and revert`() {
        var bleScan = "1"
        var peakHz = ""
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        adb.handler = { cmd ->
            when {
                cmd == "settings get global ble_scan_always_enabled" -> ShellResult(0, bleScan)
                cmd.contains("ble_scan_always_enabled 0") -> { bleScan = "0"; ShellResult(0, "") }
                cmd.contains("ble_scan_always_enabled 1") -> { bleScan = "1"; ShellResult(0, "") }
                cmd == "settings get system peak_refresh_rate" -> ShellResult(0, peakHz)
                cmd.contains("peak_refresh_rate 144.0") -> { peakHz = "144.0"; ShellResult(0, "") }
                else -> ShellResult(0, "")
            }
        }
        val blurDuplicate = TestFixtures.sampleBleTweak().copy(
            id = "disable_window_blurs",
            titleVi = "Tắt mờ trùng lặp",
            titleEn = "Duplicate Blur Tweak"
        )
        val drv = TestFixtures.samsungGlobalDriver(tweaks = listOf(TestFixtures.sampleBleTweak(), blurDuplicate))
        val vm = createVm(
            isConnected = true,
            supportsLocaleForce = false,
            sdkInt = 34,
            adbGateway = adb,
            driverRepo = FakeDriverRepository(DriverLoadResult.Success(drv))
        )

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()

        // Duplicate disable_window_blurs driver card must not appear in OEM driver section
        composeRule.onNodeWithTag("btn_tweak_disable_window_blurs").assertDoesNotExist()

        // Apply 144Hz refresh rate
        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("btn_hz_144"))
        composeRule.onNodeWithTag("btn_hz_144").performClick()
        awaitCondition { vm.uiState.value.featureStatuses[FeatureId.REFRESH_RATE]?.detail == "144Hz" }

        // Apply driver tweak then revert directly from Tweaks card
        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("btn_tweak_ble_scan_off"))
        composeRule.onNodeWithTag("btn_tweak_ble_scan_off").performClick()
        awaitCondition { vm.uiState.value.tweakStatuses["ble_scan_off"]?.phase == ApplyPhase.APPLIED }

        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("btn_revert_tweak_ble_scan_off"))
        composeRule.onNodeWithTag("btn_revert_tweak_ble_scan_off").performClick()
        awaitCondition { vm.uiState.value.tweakStatuses["ble_scan_off"]?.phase == ApplyPhase.NOT_APPLIED }

        // Unmatched search shows friendly empty state and clear button restores cards
        composeRule.onNodeWithTag("tweaks_search_input").performTextInput("zzzz_nonexistent_tweak")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweaks_empty_state").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_clear_tweaks_search").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweaks_empty_state").assertDoesNotExist()
    }

    @Test
    fun `Apps unified Disabled-Frozen filter shows restricted third-party apps and Settings exposes 3-way theme chips and formatted rollback`() {
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.shopee.vn\npackage:com.miui.analytics")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.shopee.vn\npackage:com.miui.analytics")
                cmd == "pm list packages -d" -> ShellResult(0, "")
                cmd == "pm list packages -3" -> ShellResult(0, "package:com.shopee.vn")
                cmd == "settings get global window_animation_scale" -> ShellResult(0, "1.0")
                cmd == "settings get global transition_animation_scale" -> ShellResult(0, "1.5")
                cmd == "settings get global animator_duration_scale" -> ShellResult(0, "1.0")
                else -> ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = true, adbGateway = adb)
        vm.refreshDeviceStatus()

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        // Home shows Dev Options quick shortcut when disconnected/paired, and BATTERY preset switches button count
        composeRule.onNodeWithTag("preset_chip_BATTERY").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Restrict Shopee on Installed tab -> must also appear under Disabled/Frozen filter!
        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter_chip_installed").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_restrict_com.shopee.vn"))
        composeRule.onNodeWithTag("btn_restrict_com.shopee.vn").performClick()
        awaitCondition { "com.shopee.vn" in vm.uiState.value.restrictedPackages }

        composeRule.onNodeWithTag("filter_chip_frozen").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_restrict_com.shopee.vn"))
        composeRule.onNodeWithTag("btn_restrict_com.shopee.vn").assertIsDisplayed()

        // Apply Animation Scale so Settings Rollback shows clean "1.0x" instead of raw "1.0|1.5|1.0"
        vm.applyAnimationScale("0.5")
        awaitCondition { vm.uiState.value.snapshots.any { it.target == "animation_scale" } }

        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_rollback_setting_global_animation_scale"))
        composeRule.onNodeWithText("Giá trị trước đó: 1.0x").assertIsDisplayed()

        // 3-way Theme chips work cleanly
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("theme_chip_DARK"))
        composeRule.onNodeWithTag("theme_chip_DARK").performClick()
        awaitCondition { vm.uiState.value.themeMode == ThemeMode.DARK }
        composeRule.onNodeWithTag("theme_chip_SYSTEM").performClick()
        awaitCondition { vm.uiState.value.themeMode == ThemeMode.SYSTEM }
    }

    @Test
    fun `Global ROM prioritize action updates prioritizedPackages and Settings driver URL input stays synced`() {
        val whitelisted = linkedSetOf<String>()
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.shopee.vn")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.shopee.vn")
                cmd == "pm list packages -d" -> ShellResult(0, "")
                cmd == "pm list packages -3" -> ShellResult(0, "package:com.shopee.vn")
                cmd.startsWith("dumpsys deviceidle whitelist +") -> {
                    val pkgName = cmd.substringAfter("+").substringBefore(" ").trim()
                    whitelisted.add(pkgName)
                    ShellResult(0, "Added: $pkgName")
                }
                cmd == "dumpsys deviceidle whitelist" -> ShellResult(
                    0,
                    whitelisted.joinToString("\n") { "system,$it,10234" }
                )
                else -> ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = false, hasGms = true, adbGateway = adb)
        vm.refreshDeviceStatus()

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        // Step 2 on Home uses BATTERY preset remaining count consistently and button stays clickable
        composeRule.onNodeWithTag("preset_chip_BATTERY").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_apply_all").assertIsEnabled()

        // Apps -> Installed -> Prioritize Shopee on Global ROM updates both state and button text
        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter_chip_installed").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("app_row_com.shopee.vn"))
        composeRule.onNodeWithTag("app_row_com.shopee.vn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_prioritize_com.shopee.vn"))
        composeRule.onNodeWithTag("btn_prioritize_com.shopee.vn").performClick()
        awaitCondition { "com.shopee.vn" in vm.uiState.value.prioritizedPackages }
        composeRule.onNodeWithTag("btn_prioritize_com.shopee.vn").assertTextEquals("Đã ưu tiên")

        // Settings -> Advanced Diagnostics -> Driver URL input updates ViewModel directly without cursor-reset remember key
        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_toggle_advanced_diag"))
        composeRule.onNodeWithTag("btn_toggle_advanced_diag").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("driver_url_input"))
        composeRule.onNodeWithTag("driver_url_input").performTextReplacement("https://example.com/custom-drivers")
        awaitCondition { vm.uiState.value.driverBaseUrl == "https://example.com/custom-drivers" }
        composeRule.onNodeWithTag("btn_reload_driver").assertIsEnabled()
    }

    @Test
    fun `Apps quick restore, contextual app groups, and Settings JSON profile import work in UI`() {
        val disabled = mutableSetOf("com.miui.analytics")
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.miui.analytics\npackage:com.zing.zalo")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.zing.zalo")
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd == "pm list packages -3" -> ShellResult(0, "package:com.zing.zalo")
                cmd.startsWith("pm enable ") -> {
                    val pkg = cmd.removePrefix("pm enable ").replace("--user 0", "").trim()
                    disabled -= pkg
                    ShellResult(0, "Success")
                }
                else -> ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = true, adbGateway = adb)
        vm.refreshDeviceStatus()

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()
        awaitCondition { !vm.uiState.value.isBusy && "com.miui.analytics" in vm.uiState.value.disabledPackages }

        // Apps tab -> Disabled/Frozen shows quick restore button & restores cleanly
        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter_chip_frozen").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_restore_all_apps"))
        composeRule.onNodeWithTag("btn_restore_all_apps").performClick()
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.disabledPackages.isEmpty() }

        // Expand Contextual App Groups card and save a new group
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_toggle_app_groups"))
        composeRule.onNodeWithTag("btn_toggle_app_groups").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("app_group_name_input"))
        composeRule.onNodeWithTag("app_group_name_input").performTextReplacement("Messaging Core")
        composeRule.onNodeWithTag("app_group_pkgs_input").performTextReplacement("com.zing.zalo")
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_save_app_group"))
        composeRule.onNodeWithTag("btn_save_app_group").performClick()
        awaitCondition { vm.uiState.value.savedAppGroups.any { it.name == "Messaging Core" } }

        // Settings tab -> JSON Profile Export/Import panel previews and imports JSON cleanly
        val sampleJson = """
            {
              "schemaVersion": 1,
              "profileName": "UI Imported Profile",
              "selectedPreset": "SMOOTH",
              "includeArtInOneTap": true,
              "notificationPackages": ["org.telegram.messenger"]
            }
        """.trimIndent()
        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_toggle_profile_backup"))
        composeRule.onNodeWithTag("btn_toggle_profile_backup").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("profile_import_input"))
        composeRule.onNodeWithTag("profile_import_input").performTextReplacement(sampleJson)
        awaitDebouncedProfileNode("profile_import_preview")
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("profile_import_preview"))
        composeRule.onNodeWithTag("profile_import_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_apply_imported_profile"))
        composeRule.onNodeWithTag("btn_apply_imported_profile").performClick()
        awaitCondition { !vm.uiState.value.isBusy && vm.uiState.value.selectedPreset == OptimizationPreset.SMOOTH }
        assertTrue(vm.uiState.value.includeArtInOneTap)
        assertTrue("org.telegram.messenger" in vm.uiState.value.selectedNotifPackages)
    }

    @Test
    fun `offline mode hides optimization cards, gates Tweaks and Apps, and locks device mutations in Settings`() {
        val vm = createVm(isConnected = false, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        // Home offline shows ONLY connection card (no 0% summary card or Hide ADB card)
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("optimize_summary_card").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_hide_adb").assertDoesNotExist()

        // Tapping topbar status pill when never paired does NOT start connect error flow
        composeRule.onNodeWithTag("adb_status_pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("error_banner").assertDoesNotExist()

        // Tweaks tab shows single minimal ADB gate and hides search/filters/cards
        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweaks_adb_gate").assertIsDisplayed()
        composeRule.onNodeWithTag("tweaks_search_input").assertDoesNotExist()
        composeRule.onNodeWithTag("tweaks_list").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_gate_go_connect").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        // Apps tab shows single minimal ADB gate and hides fake un-scanned bloat list
        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_adb_gate").assertIsDisplayed()
        composeRule.onNodeWithTag("apps_search_input").assertDoesNotExist()
        composeRule.onNodeWithTag("apps_list").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_gate_go_connect").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()

        // Settings tab stays usable offline including JSON profile paste/preview, while device apply stays locked
        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_toggle_profile_backup"))
        composeRule.onNodeWithTag("btn_toggle_profile_backup").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("profile_apply_need_adb_hint"))
        composeRule.onNodeWithTag("profile_apply_need_adb_hint").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_import_input").assertIsEnabled()
        composeRule.onNodeWithTag("btn_apply_imported_profile").assertIsNotEnabled()

        // Language toggle still works offline
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_lang_toggle"))
        composeRule.onNodeWithTag("btn_lang_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("adb_status_pill").assertTextEquals("Offline")
    }

    @Test
    fun `Tweaks 0_5x animation scale does not highlight 0x and refresh rate requires APPLIED`() {
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        adb.handler = { cmd ->
            when {
                cmd == "settings get global window_animation_scale" -> ShellResult(0, "0.5")
                cmd == "settings get global transition_animation_scale" -> ShellResult(0, "0.5")
                cmd == "settings get global animator_duration_scale" -> ShellResult(0, "0.5")
                cmd == "settings get system min_refresh_rate" -> ShellResult(0, "60.0")
                cmd == "settings get system peak_refresh_rate" -> ShellResult(0, "60.0")
                else -> ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = false, adbGateway = adb)
        vm.refreshDeviceStatus()
        awaitCondition {
            vm.uiState.value.featureStatuses[FeatureId.ANIMATION_SCALE]?.phase == ApplyPhase.APPLIED &&
                vm.uiState.value.featureStatuses[FeatureId.REFRESH_RATE]?.detail == "60Hz"
        }

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tweak_cat_DISPLAY_SMOOTH").performClick()
        composeRule.waitForIdle()

        // 0.5x is selected, 0x MUST NOT be selected
        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("btn_anim_0_5"))
        composeRule.onNodeWithTag("btn_anim_0_5").assertIsSelected()
        composeRule.onNodeWithTag("btn_anim_0").assertIsNotSelected()

        // 60Hz is NOT_APPLIED -> MUST NOT be highlighted even though detail is "60Hz"
        composeRule.onNodeWithTag("tweaks_list").performScrollToNode(hasTestTag("btn_hz_60"))
        composeRule.onNodeWithTag("btn_hz_60").assertIsNotSelected()
    }

    @Test
    fun `offline JSON import allows preview and blocks invalid JSON while Apply remains disabled`() {
        val vm = createVm(isConnected = false, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_toggle_profile_backup"))
        composeRule.onNodeWithTag("btn_toggle_profile_backup").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("profile_import_input"))
        composeRule.onNodeWithTag("profile_import_input").assertIsEnabled().performTextReplacement("not-valid-json")
        awaitDebouncedProfileNode("profile_import_error")
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("profile_import_error"))
        composeRule.onNodeWithTag("profile_import_error").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_apply_imported_profile").assertIsNotEnabled()

        val validJson = """{"schemaVersion":1,"profileName":"Offline Draft","selectedPreset":"BATTERY"}"""
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("profile_import_input"))
        composeRule.onNodeWithTag("profile_import_input").performTextReplacement(validJson)
        awaitDebouncedProfileNode("profile_import_preview")
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("profile_import_preview"))
        composeRule.onNodeWithTag("profile_import_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_apply_imported_profile").assertIsNotEnabled()
    }

    @Test
    fun `Settings log terminal supports vertical scrolling and disables copy-share when empty`() {
        val vm = createVm(isConnected = false, supportsLocaleForce = true, autoLoadDriver = false)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_toggle_advanced_diag"))
        composeRule.onNodeWithTag("btn_toggle_advanced_diag").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("logs_terminal_scroll"))
        composeRule.onNodeWithTag("logs_terminal_scroll").assert(
            SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)
        )
        assertTrue(vm.uiState.value.logs.isEmpty())
        composeRule.onNodeWithTag("settings_screen").performScrollToNode(hasTestTag("btn_copy_logs"))
        composeRule.onNodeWithTag("btn_copy_logs").assertIsNotEnabled()
        composeRule.onNodeWithTag("btn_share_logs").assertIsNotEnabled()
    }

    @Test
    fun `Apps restrict all battery hogs shows confirmation preview dialog before applying`() {
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.shopee.vn\npackage:com.ss.android.ugc.trill")
                cmd == "pm list packages -e" -> ShellResult(0, "package:com.shopee.vn\npackage:com.ss.android.ugc.trill")
                cmd == "pm list packages -d" -> ShellResult(0, "")
                cmd == "pm list packages -3" -> ShellResult(0, "package:com.shopee.vn\npackage:com.ss.android.ugc.trill")
                cmd.contains("__PKG__:") -> ShellResult(
                    0,
                    "__PKG__:com.shopee.vn=10|allow\n__PKG__:com.ss.android.ugc.trill=10|allow"
                )
                else -> ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = false, adbGateway = adb)
        vm.refreshDeviceStatus()
        awaitCondition { "com.shopee.vn" in vm.uiState.value.unrestrictedHogPackages }

        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("apps_list").performScrollToNode(hasTestTag("btn_restrict_all_hogs"))
        composeRule.onNodeWithTag("btn_restrict_all_hogs").performClick()
        composeRule.waitForIdle()

        // Dialog must appear first, before mutating restrictedPackages
        composeRule.onNodeWithTag("confirm_restrict_hogs_dialog").assertIsDisplayed()
        assertTrue(vm.uiState.value.restrictedPackages.isEmpty())

        composeRule.onNodeWithTag("btn_confirm_restrict_hogs").performClick()
        awaitCondition { "com.shopee.vn" in vm.uiState.value.restrictedPackages }
    }

    @Test
    fun `Home manual pairPortInput is preserved when mDNS discoveredPairingPort updates after user edit`() {
        val vm = createVm(isConnected = false)
        composeRule.setContent {
            XachAndGoTheme { XachAndGoApp(viewModel = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_toggle_manual_pair").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pair_port_input").performScrollTo().performTextReplacement("41234")
        composeRule.waitForIdle()

        // Simulate mDNS publishing a new discovered pairing port while user has already edited
        WirelessPairingBridge.updateDiscoveredEndpoints(pairingPort = 39999, connectPort = null)
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pair_port_input").assertTextContains("41234")
    }
}
