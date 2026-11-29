package vn.droidtune.adb.ui

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.droidtune.adb.DroidTuneApp
import vn.droidtune.adb.core.DriverLoadResult
import vn.droidtune.adb.core.RomRegion
import vn.droidtune.adb.core.SnapshotManager
import vn.droidtune.adb.testutil.FakeAdbShellGateway
import vn.droidtune.adb.testutil.FakeDriverRepository
import vn.droidtune.adb.testutil.TestFixtures
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DroidTuneUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun createVm(
        isTablet: Boolean = false,
        firstApiLevel: Int = 34,
        isConnected: Boolean = true,
        supportsLocaleForce: Boolean = true,
        hasGms: Boolean = true
    ): MainViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        File(app.filesDir, "rollback_snapshots.json").delete()
        val adb = FakeAdbShellGateway(isSessionConnected = isConnected)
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
            autoLoadDriver = true
        )
    }

    @Test
    fun `phone uses NavigationBar while tablet uses NavigationRail`() {
        val phoneVm = createVm(isTablet = false)
        composeRule.setContent {
            MaterialTheme { DroidTuneApp(vm = phoneVm) }
        }
        composeRule.onNodeWithTag("phone_nav_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("tablet_nav_rail").assertDoesNotExist()
    }

    @Test
    fun `tablet renders NavigationRail`() {
        val tabletVm = createVm(isTablet = true)
        composeRule.setContent {
            MaterialTheme { DroidTuneApp(vm = tabletVm) }
        }
        composeRule.onNodeWithTag("tablet_nav_rail").assertIsDisplayed()
        composeRule.onNodeWithTag("phone_nav_bar").assertDoesNotExist()
    }

    @Test
    fun `pre-2020 device disables optimization buttons even when ADB connected`() {
        val oldVm = createVm(firstApiLevel = 28, isConnected = true)
        composeRule.setContent {
            MaterialTheme { DroidTuneApp(vm = oldVm) }
        }
        composeRule.onNodeWithTag("device_year_status").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithTag("btn_fix_notifications").assertIsNotEnabled()
        composeRule.onNodeWithTag("btn_dns_adguard").assertIsNotEnabled()
        composeRule.onNodeWithTag("optimize_list").performScrollToIndex(2)
        composeRule.onNodeWithTag("btn_anim_scale").assertIsNotEnabled()
        composeRule.onNodeWithTag("btn_hide_adb").assertIsNotEnabled()
    }

    @Test
    fun `CN ROM enables force locale while Global ROM disables it and debloat locks Advanced tier`() {
        val cnVm = createVm(isConnected = true, supportsLocaleForce = true)
        composeRule.setContent {
            MaterialTheme { DroidTuneApp(vm = cnVm) }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithTag("optimize_list").performScrollToIndex(2)
        composeRule.onNodeWithTag("btn_force_locale").assertIsEnabled()

        composeRule.onNodeWithTag("nav_tab_2").performClick()
        composeRule.onNodeWithTag("btn_debloat_com.miui.analytics").assertIsEnabled()
        composeRule.onNodeWithTag("btn_debloat_com.xiaomi.joyose").assertIsNotEnabled()
        composeRule.onNodeWithText("Khóa").assertIsDisplayed()
    }

    @Test
    fun `Global ROM keeps force locale button disabled`() {
        val globalVm = createVm(isConnected = true, supportsLocaleForce = false)
        composeRule.setContent {
            MaterialTheme { DroidTuneApp(vm = globalVm) }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_tab_1").performClick()
        composeRule.onNodeWithTag("optimize_list").performScrollToIndex(2)
        composeRule.onNodeWithTag("btn_force_locale").assertIsNotEnabled()
    }
}
