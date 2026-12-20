package vn.xachandgo.adb

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.xachandgo.adb.adb.LocalAdbManager
import vn.xachandgo.adb.core.DeviceInspector
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager

@RunWith(AndroidJUnit4::class)
class DeviceAndAppSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun deviceInspectorReadsValidDeviceMetadata() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val info = DeviceInspector.inspect(ctx)
        assertTrue(info.sdkInt >= 29)
        assertTrue(info.manufacturer.isNotBlank())
    }

    @Test
    fun localAdbManagerInitializesRsaAndX509CredentialsWithoutCrash() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val manager = LocalAdbManager.getInstance(ctx)
        assertNotNull(manager)
    }

    @Test
    fun snapshotManagerPersistsOnDeviceStorage() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val snapshots = SnapshotManager(ctx)
        val entry = SnapshotEntry(
            id = "android_test_dns",
            type = "setting_global",
            target = "private_dns",
            previousValue = "opportunistic|",
            timestamp = System.currentTimeMillis()
        )
        assertTrue(snapshots.record(entry))
        val loaded = snapshots.loadAll()
        assertTrue(loaded.any { it.id == "android_test_dns" })
        snapshots.remove(entry)
        assertEquals(false, snapshots.loadAll().any { it.id == "android_test_dns" })
    }

    @Test
    fun mainActivityLaunchesAndNavigatesAllTabs() {
        composeRule.onNodeWithTag("topbar_title").assertIsDisplayed()
        composeRule.onNodeWithTag("adb_status_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_TWEAKS").performClick()
        composeRule.onNodeWithTag("tweaks_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("tweaks_adb_gate").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_APPS").performClick()
        composeRule.onNodeWithTag("apps_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("apps_adb_gate").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_SETTINGS").performClick()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_tab_HOME").performClick()
        composeRule.onNodeWithTag("home_screen").assertIsDisplayed()
    }
}
