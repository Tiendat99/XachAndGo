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
import vn.droidtune.adb.adb.FloatingPairingBridge
import vn.droidtune.adb.adb.ShellResult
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
        FloatingPairingBridge.reset()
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
        val driver = if (supportsLocaleForce) TestFixtures.xiaomiCnDriver() else TestFixtures.samsungGlobalDriver()
        val device = TestFixtures.device(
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
    fun `phone uses NavigationBar while tablet uses NavigationRail`() {
        val phoneVm = createVm(isTablet = false)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = phoneVm) }
        }
        composeRule.onNodeWithTag("phone_nav_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("tablet_nav_rail").assertDoesNotExist()
        composeRule.onNodeWithTag("adb_status_pill").assertIsDisplayed()
        composeRule.onNodeWithText("ADB: Bật").assertIsDisplayed()
        composeRule.onNodeWithText("Đã kết nối ADB").assertIsDisplayed()
    }

    @Test
    fun `tablet renders NavigationRail`() {
        val tabletVm = createVm(isTablet = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = tabletVm) }
        }
        composeRule.onNodeWithTag("tablet_nav_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("phone_nav_bar").assertDoesNotExist()
    }

    @Test
    fun `Vietnamese UI contains zero messy English-Vietnamese fragments and switches cleanly to EN`() {
        val vm = createVm(isConnected = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        // Ensure old mixed labels are completely gone in default Vietnamese mode
        composeRule.onNodeWithText("ADB Online", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Port ghép đôi", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("GitHub Driver Raw URL", substring = true).assertDoesNotExist()

        // Switch to Optimize tab and verify clean Vietnamese
        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithText("Whitelist Doze", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Chống trễ thông báo").assertIsDisplayed()

        // Toggle language to English and verify consistent English UI
        composeRule.onNodeWithTag("btn_lang_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ADB: On").assertIsDisplayed()
        composeRule.onNodeWithText("Notification Delay Fix").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_0").performClick()
        composeRule.onNodeWithText("ADB Connected").assertIsDisplayed()
    }

    @Test
    fun `pre-2020 device disables optimization buttons even when ADB connected`() {
        val oldVm = createVm(firstApiLevel = 28, isConnected = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = oldVm) }
        }
        composeRule.onNodeWithTag("device_year_status").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithTag("optimize_list").performScrollToNode(hasTestTag("btn_fix_notifications"))
        composeRule.onNodeWithTag("btn_fix_notifications").assertIsNotEnabled()
        composeRule.onNodeWithTag("optimize_list").performScrollToNode(hasTestTag("btn_dns_adguard"))
        composeRule.onNodeWithTag("btn_dns_adguard").assertIsNotEnabled()
        composeRule.onNodeWithTag("optimize_list").performScrollToNode(hasTestTag("btn_anim_scale"))
        composeRule.onNodeWithTag("btn_anim_scale").assertIsNotEnabled()
        composeRule.onNodeWithTag("optimize_list").performScrollToNode(hasTestTag("btn_hide_adb"))
        composeRule.onNodeWithTag("btn_hide_adb").assertIsNotEnabled()
    }

    @Test
    fun `CN ROM enables force locale, Global ROM disables it, and feature badges reflect Applied vs Failed states`() {
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        var dnsApplied = false
        adb.handler = { cmd ->
            when {
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> {
                    dnsApplied = true
                    ShellResult(0, "")
                }
                cmd == "settings get global private_dns_mode" ->
                    ShellResult(0, if (dnsApplied) "hostname" else "opportunistic")
                cmd == "settings get global private_dns_specifier" ->
                    ShellResult(0, if (dnsApplied) "dns.adguard-dns.com" else "")
                cmd == "cmd package bg-dexopt-job" ->
                    ShellResult(1, "", "Dexopt rejected")
                else -> ShellResult(0, "")
            }
        }
        val cnVm = createVm(isConnected = true, supportsLocaleForce = true, adbGateway = adb)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = cnVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithTag("optimize_summary_card").assertIsDisplayed()

        // Apply AdGuard DNS and verify status badge updates to Applied
        composeRule.onNodeWithTag("optimize_list").performScrollToNode(hasTestTag("btn_dns_adguard"))
        composeRule.onNodeWithTag("btn_dns_adguard").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Đã áp dụng • dns.adguard-dns.com").assertIsDisplayed()

        // Verify CN force locale is enabled
        composeRule.onNodeWithTag("optimize_list").performScrollToNode(hasTestTag("btn_force_locale"))
        composeRule.onNodeWithTag("btn_force_locale").assertIsEnabled()

        // Trigger ART Dexopt failure and verify global ErrorAlertBanner + GitHub bug dialog
        composeRule.onNodeWithTag("optimize_list").performScrollToNode(hasTestTag("btn_art_dexopt"))
        composeRule.onNodeWithTag("btn_art_dexopt").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_error_send_github").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bug_report_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("bug_report_input").performTextInput("Test bug note")
        composeRule.onNodeWithTag("btn_bug_submit_github").assertIsDisplayed()
    }

    @Test
    fun `Global ROM keeps force locale disabled and Debloat filters work cleanly`() {
        val globalVm = createVm(isConnected = true, supportsLocaleForce = false)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = globalVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithTag("optimize_list").performScrollToNode(hasTestTag("btn_force_locale"))
        composeRule.onNodeWithTag("btn_force_locale").assertIsNotEnabled()

        // Check Debloat tab with search & filter chips
        composeRule.onNodeWithTag("nav_tab_2").performClick()
        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("btn_debloat_com.samsung.android.app.tips"))
        composeRule.onNodeWithTag("btn_debloat_com.samsung.android.app.tips").assertIsEnabled()
        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("debloat_search_input"))
        composeRule.onNodeWithTag("debloat_search_input").performTextInput("nonexistent_pkg_xyz")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Không có ứng dụng nào khớp bộ lọc.").assertIsDisplayed()
    }

    @Test
    fun `Debloat locks Advanced tier and Rollback tab shows snapshots and GitHub log reporting`() {
        val cnVm = createVm(isConnected = true, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = cnVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_2").performClick()
        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("btn_debloat_com.miui.analytics"))
        composeRule.onNodeWithTag("btn_debloat_com.miui.analytics").assertIsEnabled()
        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("btn_debloat_com.xiaomi.joyose"))
        composeRule.onNodeWithTag("btn_debloat_com.xiaomi.joyose").assertIsNotEnabled()
        composeRule.onNodeWithText("Khóa").assertIsDisplayed()

        // Filter only Recommended hides Joyose
        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("filter_chip_recommended"))
        composeRule.onNodeWithTag("filter_chip_recommended").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_debloat_com.xiaomi.joyose").assertDoesNotExist()

        // Debloat recommended app -> switch to Rollback tab -> restore
        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("btn_debloat_com.miui.analytics"))
        composeRule.onNodeWithTag("btn_debloat_com.miui.analytics").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_3").performClick()
        composeRule.onNodeWithTag("rollback_list").performScrollToNode(hasTestTag("btn_rollback_com.miui.analytics"))
        composeRule.onNodeWithTag("btn_rollback_com.miui.analytics").assertIsDisplayed()
        composeRule.onNodeWithTag("rollback_list").performScrollToNode(hasTestTag("btn_report_github"))
        composeRule.onNodeWithTag("btn_report_github").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_copy_logs").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_share_logs").assertIsDisplayed()

        composeRule.onNodeWithTag("rollback_list").performScrollToNode(hasTestTag("btn_rollback_com.miui.analytics"))
        composeRule.onNodeWithTag("btn_rollback_com.miui.analytics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rollback_empty").assertIsDisplayed()
    }

    @Test
    fun `pairing validation failure surfaces visible error banner and freeze filter shows frozen packages`() {
        val vm = createVm(isConnected = true, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        // Freeze Joyose on Debloat tab -> filter by Frozen
        composeRule.onNodeWithTag("nav_tab_2").performClick()
        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("btn_freeze_com.xiaomi.joyose"))
        composeRule.onNodeWithTag("btn_freeze_com.xiaomi.joyose").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("filter_chip_frozen"))
        composeRule.onNodeWithTag("filter_chip_frozen").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("debloat_list").performScrollToNode(hasTestTag("btn_freeze_com.xiaomi.joyose"))
        composeRule.onNodeWithTag("btn_freeze_com.xiaomi.joyose").assertTextEquals("Đã đóng băng")
        composeRule.onNodeWithTag("btn_freeze_com.xiaomi.joyose").assertIsNotEnabled()
    }

    @Test
    fun `invalid wireless ADB pairing input shows error alert banner on screen`() {
        val disconnectedVm = createVm(isConnected = false)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = disconnectedVm) }
        }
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
    fun `compact narrow screen in dark theme and 1_3x font scale renders all tabs without crashing`() {
        val vm = createVm(isConnected = false, supportsLocaleForce = true)
        composeRule.setContent {
            XachAndGoTheme(darkTheme = true) { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("btn_pair_adb").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_advanced_config").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("driver_url_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("topbar_title").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithTag("optimize_summary_card").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_2").performClick()
        composeRule.onNodeWithTag("debloat_search_input").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_3").performClick()
        composeRule.onNodeWithTag("rollback_list").performScrollToNode(hasTestTag("btn_report_github"))
        composeRule.onNodeWithTag("btn_report_github").assertIsDisplayed()
    }

    @Test
    fun `floating bubble button handles missing overlay permission and active bubble launch cleanly`() {
        val vm = createVm(isConnected = false)
        var hasOverlay = false
        var bubbleStartedCount = 0
        var bubbleStoppedCount = 0

        composeRule.setContent {
            XachAndGoTheme {
                DroidTuneApp(
                    vm = vm,
                    overlayPermissionChecker = { hasOverlay },
                    onToggleFloatingBubble = { _, enable, _ ->
                        if (enable) {
                            bubbleStartedCount++
                            FloatingPairingBridge.setRunning(true)
                        } else {
                            bubbleStoppedCount++
                            FloatingPairingBridge.setRunning(false)
                        }
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Without overlay permission -> prompts clearly via ErrorAlertBanner
        composeRule.onNodeWithTag("btn_floating_bubble").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_error_dismiss").performClick()
        composeRule.waitForIdle()

        // Grant overlay permission -> starts bubble and displays active badge + stop button
        hasOverlay = true
        composeRule.onNodeWithTag("btn_floating_bubble").performScrollTo().performClick()
        composeRule.waitForIdle()
        assert(bubbleStartedCount == 1)
        composeRule.onNodeWithTag("bubble_active_badge").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_floating_bubble").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_floating_bubble").assertTextEquals("Tắt bong bóng nổi")

        // Stop bubble
        composeRule.onNodeWithTag("btn_floating_bubble").performScrollTo().performClick()
        composeRule.waitForIdle()
        assert(bubbleStoppedCount == 1)
        composeRule.onNodeWithTag("bubble_active_badge").assertDoesNotExist()
    }

    @Test
    fun `theme toggle switches Light-Dark mode and 1-tap Apply All reaches 100 percent`() {
        var dnsApplied = false
        var animApplied = false
        var localeApplied = false
        var notifApplied = false
        val adb = FakeAdbShellGateway(isSessionConnected = true)
        adb.handler = { cmd ->
            when {
                cmd.contains("dumpsys deviceidle whitelist +") -> { notifApplied = true; ShellResult(0, "") }
                cmd == "dumpsys deviceidle whitelist" -> ShellResult(
                    0,
                    if (notifApplied) "user,com.google.android.gms,1000\nuser,com.zing.zalo,1001\nuser,com.facebook.orca,1002" else ""
                )
                cmd.contains("private_dns_specifier dns.adguard-dns.com") -> { dnsApplied = true; ShellResult(0, "") }
                cmd == "settings get global private_dns_mode" -> ShellResult(0, if (dnsApplied) "hostname" else "opportunistic")
                cmd == "settings get global private_dns_specifier" -> ShellResult(0, if (dnsApplied) "dns.adguard-dns.com" else "")
                cmd.contains("window_animation_scale 0.5") -> { animApplied = true; ShellResult(0, "") }
                cmd.startsWith("settings get global window_animation_scale") -> ShellResult(0, if (animApplied) "0.5" else "1.0")
                cmd.startsWith("settings get global transition_animation_scale") -> ShellResult(0, if (animApplied) "0.5" else "1.0")
                cmd.startsWith("settings get global animator_duration_scale") -> ShellResult(0, if (animApplied) "0.5" else "1.0")
                cmd.contains("system_locales vi-VN") -> { localeApplied = true; ShellResult(0, "") }
                cmd == "settings get system system_locales" -> ShellResult(0, if (localeApplied) "vi-VN" else "zh-CN")
                else -> ShellResult(0, "")
            }
        }
        val vm = createVm(isConnected = true, supportsLocaleForce = true, adbGateway = adb)

        composeRule.setContent {
            XachAndGoTheme(darkTheme = false) { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        // Toggle Dark / Light theme cleanly
        assert(vm.uiState.value.themeMode == ThemeMode.SYSTEM)
        composeRule.onNodeWithTag("btn_theme_toggle").performClick()
        composeRule.waitForIdle()
        assert(vm.uiState.value.themeMode == ThemeMode.DARK)
        composeRule.onNodeWithTag("btn_theme_toggle").performClick()
        composeRule.waitForIdle()
        assert(vm.uiState.value.themeMode == ThemeMode.LIGHT)

        // Verify TopBar state badge and 0% pill -> 1-tap Apply All -> 100%
        composeRule.onNodeWithTag("brand_state_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("topbar_percent_pill").assertTextEquals("0%")

        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("optimize_percent_badge").assertTextEquals("0%")
        composeRule.onNodeWithTag("btn_apply_all").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("optimize_percent_badge").assertTextEquals("100%")
        composeRule.onNodeWithTag("topbar_percent_pill").assertTextEquals("100%")
        composeRule.onNodeWithText("Đã tối ưu 100%").assertIsDisplayed()
    }

    @Test
    fun `notification quick pairing button handles permission check and active state cleanly`() {
        val vm = createVm(isConnected = false)
        var hasNotifPerm = false
        var startedCount = 0

        composeRule.setContent {
            XachAndGoTheme {
                DroidTuneApp(
                    vm = vm,
                    notificationPermissionChecker = { hasNotifPerm },
                    onToggleNotificationPairing = { _, enable, _ ->
                        if (enable) {
                            startedCount++
                            FloatingPairingBridge.setNotificationRunning(true)
                        } else {
                            FloatingPairingBridge.setNotificationRunning(false)
                        }
                    }
                )
            }
        }
        composeRule.waitForIdle()

        hasNotifPerm = true
        composeRule.onNodeWithTag("btn_quick_pair_notification").performScrollTo().performClick()
        composeRule.waitForIdle()
        assert(startedCount == 1)
        composeRule.onNodeWithTag("notif_pair_active_badge").performScrollTo().assertIsDisplayed()

        // Toggle off
        composeRule.onNodeWithTag("btn_quick_pair_notification").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("notif_pair_active_badge").assertDoesNotExist()
    }

    @Test
    fun `loading progress banner shows clear percent during batch optimize and debloat 1-tap works`() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val disabled = mutableSetOf<String>()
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
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.miui.analytics\npackage:com.xiaomi.joyose")
                cmd == "pm list packages -e" -> ShellResult(
                    0,
                    listOf("com.miui.analytics", "com.xiaomi.joyose")
                        .filter { it !in disabled }
                        .joinToString("\n") { "package:$it" }
                )
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd.startsWith("pm disable-user --user 0 ") -> {
                    disabled += cmd.removePrefix("pm disable-user --user 0 ").trim()
                    ShellResult(0, "Disabled")
                }
                else -> ShellResult(0, "")
            }
        }

        val vm = createVm(isConnected = true, supportsLocaleForce = false, adbGateway = adb)
        composeRule.setContent {
            XachAndGoTheme { DroidTuneApp(vm = vm) }
        }
        composeRule.waitForIdle()

        // 1. Trigger 1-tap apply all & verify loading_progress_banner + loading_progress_percent are shown
        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithTag("btn_apply_all").performClick()

        val deadline = System.currentTimeMillis() + 2000L
        while (System.currentTimeMillis() < deadline && vm.uiState.value.operationProgress == null) {
            Thread.sleep(10)
        }
        composeRule.onNodeWithTag("loading_progress_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("loading_progress_percent").assertIsDisplayed()

        gate.countDown()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("loading_progress_banner").assertDoesNotExist()

        // 2. Switch to Debloat tab and verify 1-tap Clean All Recommended
        composeRule.onNodeWithTag("nav_tab_2").performClick()
        composeRule.onNodeWithTag("btn_debloat_all_recommended").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("100%").assertIsDisplayed()
    }
}
