package vn.droidtune.adb.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.droidtune.adb.DroidTuneApp
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.core.ApkDownloadResult
import vn.droidtune.adb.core.AppReleaseInfo
import vn.droidtune.adb.core.DriverLoadResult
import vn.droidtune.adb.core.RomRegion
import vn.droidtune.adb.core.SnapshotManager
import vn.droidtune.adb.core.UpdateCheckResult
import vn.droidtune.adb.adb.WirelessPairingBridge
import vn.droidtune.adb.testutil.FakeAdbShellGateway
import vn.droidtune.adb.testutil.FakeDriverRepository
import vn.droidtune.adb.testutil.FakeUpdateRepository
import vn.droidtune.adb.testutil.TestFixtures
import vn.droidtune.adb.ui.theme.XachAndGoTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DroidTuneUiTest {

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
        isConnected: Boolean = true,
        supportsLocaleForce: Boolean = true,
        hasGms: Boolean = true,
        adbGateway: FakeAdbShellGateway? = null,
        updateRepo: FakeUpdateRepository = FakeUpdateRepository(),
        autoCheckUpdates: Boolean = false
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
            firstApiLevel = firstApiLevel,
            isTablet = isTablet,
            hasGms = hasGms,
            romRegion = if (supportsLocaleForce) RomRegion.CN else RomRegion.GLOBAL
        )
        return MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(driver)),
            snapshotManager = SnapshotManager(app),
            initialDevice = device,
            autoLoadDriver = true,
            updateChecker = updateRepo,
            autoCheckUpdates = autoCheckUpdates
        )
    }

    @Test
    fun `minimalist dashboard shows clean topbar, hero percent, 3-step flow, and no bubble UI`() {
        val vm = createVm(isConnected = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("topbar_title").assertIsDisplayed()
        composeRule.onNodeWithTag("adb_status_pill").assertIsDisplayed()
        composeRule.onNodeWithText("ADB: Bật").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_settings").assertIsDisplayed()
        composeRule.onNodeWithTag("optimize_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("optimize_percent_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("flow_card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_apply_all").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_hide_adb").performScrollTo().assertIsDisplayed()

        // No floating bubble or bottom navigation clutter
        composeRule.onNodeWithTag("btn_floating_bubble").assertDoesNotExist()
        composeRule.onNodeWithTag("phone_nav_bar").assertDoesNotExist()
    }

    @Test
    fun `Global ROM hides notification fix and force locale while CN ROM shows both`() {
        val globalVm = createVm(isConnected = true, supportsLocaleForce = false)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = globalVm) }
        }
        composeRule.waitForIdle()

        // Notification fix & locale force must NOT appear on Global checklist or Settings Tweaks
        composeRule.onNodeWithTag("checklist_feature_NOTIFICATIONS").assertDoesNotExist()
        composeRule.onNodeWithTag("checklist_feature_FORCE_LOCALE_VI").assertDoesNotExist()
        composeRule.onNodeWithTag("checklist_feature_PRIVATE_DNS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("checklist_tweak_ble_scan_off").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("btn_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_tweaks_list").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_fix_notifications").assertDoesNotExist()
        composeRule.onNodeWithTag("btn_force_locale").assertDoesNotExist()
    }

    @Test
    fun `CN ROM shows notification fix and force locale and language switches cleanly`() {
        val cnVm = createVm(isConnected = true, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = cnVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("checklist_feature_NOTIFICATIONS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("checklist_feature_FORCE_LOCALE_VI").performScrollTo().assertIsDisplayed()

        // Open Settings -> App tab -> switch to English
        composeRule.onNodeWithTag("btn_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_tab_2").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_lang_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ADB: On").assertIsDisplayed()

        composeRule.onNodeWithTag("btn_close_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Notification Delay Fix").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `pre-2020 device disables optimization buttons even when ADB connected`() {
        val oldVm = createVm(firstApiLevel = 28, isConnected = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = oldVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("device_year_status").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_apply_all").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("btn_hide_adb").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `full 3-step flow connects, optimizes to 100 percent, and closes ADB cleanly`() {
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
                else -> ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = false, adbGateway = adb)
        vm.refreshDeviceStatus()

        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("optimize_percent_badge").assertTextEquals("0%")
        composeRule.onNodeWithTag("btn_apply_all").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("optimize_percent_badge").assertTextEquals("100%")
        composeRule.onNodeWithTag("btn_apply_all").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Đã tối ưu 100%").assertIsDisplayed()

        // Step 3: Auto-close ADB to finish
        composeRule.onNodeWithTag("btn_hide_adb").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("finish_done_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("ADB: Tắt").assertIsDisplayed()
    }

    @Test
    fun `settings debloat locks Advanced tier and rollback restores snapshots and opens GitHub bug dialog`() {
        val cnVm = createVm(isConnected = true, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = cnVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_settings").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_tweaks_list").performScrollToNode(hasTestTag("btn_debloat_com.miui.analytics"))
        composeRule.onNodeWithTag("btn_debloat_com.miui.analytics").assertIsEnabled()
        composeRule.onNodeWithTag("settings_tweaks_list").performScrollToNode(hasTestTag("btn_debloat_com.xiaomi.joyose"))
        composeRule.onNodeWithTag("btn_debloat_com.xiaomi.joyose").assertIsNotEnabled()
        composeRule.onNodeWithText("Khóa").assertIsDisplayed()

        // Freeze Joyose -> filter Frozen
        composeRule.onNodeWithTag("settings_tweaks_list").performScrollToNode(hasTestTag("btn_freeze_com.xiaomi.joyose"))
        composeRule.onNodeWithTag("btn_freeze_com.xiaomi.joyose").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_tweaks_list").performScrollToNode(hasTestTag("filter_chip_frozen"))
        composeRule.onNodeWithTag("filter_chip_frozen").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_tweaks_list").performScrollToNode(hasTestTag("btn_freeze_com.xiaomi.joyose"))
        composeRule.onNodeWithTag("btn_freeze_com.xiaomi.joyose").assertTextEquals("Đã đóng băng")

        // Switch to Rollback tab -> restore + verify bug report dialog
        composeRule.onNodeWithTag("settings_tab_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rollback_list").performScrollToNode(hasTestTag("btn_rollback_com.xiaomi.joyose"))
        composeRule.onNodeWithTag("btn_rollback_com.xiaomi.joyose").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rollback_empty").assertIsDisplayed()

        composeRule.onNodeWithTag("rollback_list").performScrollToNode(hasTestTag("btn_report_github"))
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
                DroidTuneApp(
                    vm = vm,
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

        // Toggle manual pairing input -> invalid input shows error banner
        composeRule.onNodeWithTag("btn_toggle_manual_pair").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pair_port_input").performScrollTo().performTextInput("0")
        composeRule.onNodeWithTag("pair_code_input").performScrollTo().performTextInput("12")
        composeRule.onNodeWithTag("btn_pair_adb").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_error_dismiss").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("error_banner").assertDoesNotExist()
    }

    @Test
    fun `update banner shows available release and transitions to ready-to-install after download`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val apkFile = File(app.cacheDir, "ready.apk").apply { writeText("apk") }
        val release = AppReleaseInfo(
            versionTag = "v1.5.0",
            versionName = "1.5.0",
            title = "v1.5.0",
            releaseNotes = "Bug fixes",
            htmlUrl = "https://github.com/Tiendat99/XachAndGo/releases/tag/v1.5.0",
            apkDownloadUrl = "https://github.com/Tiendat99/XachAndGo/releases/download/v1.5.0/XachAndGo.apk",
            apkFileName = "XachAndGo.apk",
            apkSizeBytes = 5_000_000L
        )
        val updater = FakeUpdateRepository(
            checkResult = UpdateCheckResult.UpdateAvailable("1.1.0", release),
            downloadResult = ApkDownloadResult.Success(apkFile, sha256Verified = true, sha256Hex = "abc")
        )
        val vm = createVm(isConnected = false, updateRepo = updater, autoCheckUpdates = true)

        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("update_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_update_download").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_update_install").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h560dp-night", fontScale = 1.3f)
    fun `compact narrow screen in dark theme and 1_3x font scale renders cleanly without clipping`() {
        val vm = createVm(isConnected = false, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme(darkTheme = true) { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("topbar_title").assertIsDisplayed()
        composeRule.onNodeWithTag("adb_status_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_settings").assertIsDisplayed()
        composeRule.onNodeWithTag("optimize_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_quick_pair_notification").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("btn_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_tab_2").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("driver_url_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_theme_toggle").performScrollTo().performClick()
        composeRule.waitForIdle()
        assert(vm.uiState.value.themeMode == ThemeMode.LIGHT)
    }

    @Test
    fun `loading progress banner shows clear percent during batch optimize`() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val adb = object : FakeAdbShellGateway(isSessionConnected = true) {
            override suspend fun execBatch(commands: List<String>): ShellResult {
                if (commands.any { it.contains("private_dns_specifier") }) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        gate.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    }
                }
                return super.execBatch(commands)
            }
        }

        val vm = createVm(isConnected = true, supportsLocaleForce = false, adbGateway = adb)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_apply_all").performScrollTo().performClick()

        val deadline = System.currentTimeMillis() + 2000L
        while (System.currentTimeMillis() < deadline && vm.uiState.value.operationProgress == null) {
            Thread.sleep(10)
        }
        composeRule.onNodeWithTag("loading_progress_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("loading_progress_percent").assertIsDisplayed()

        gate.countDown()
        val endDeadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < endDeadline && vm.uiState.value.operationProgress != null) {
            Thread.sleep(10)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("loading_progress_banner").assertDoesNotExist()
    }
}
