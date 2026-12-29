package vn.xachandgo.adb

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import vn.xachandgo.adb.adb.LocalAdbManager
import vn.xachandgo.adb.core.DeviceInspector
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager
import java.io.File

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
    fun localAdbManagerStoresEncryptedPrivateKey() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val manager = LocalAdbManager.getInstance(ctx)
        val getCert = LocalAdbManager::class.java.getDeclaredMethod("getCertificate").apply {
            isAccessible = true
        }
        val cert = getCert.invoke(manager)
        assertNotNull(cert)

        val encryptedKeyFile = File(ctx.filesDir, "adb_private.pk8.enc")
        val plaintextKeyFile = File(ctx.filesDir, "adb_private.pk8")
        assertTrue("Expected Keystore-wrapped adb_private.pk8.enc on Android API 29+", encryptedKeyFile.exists())
        assertTrue("Encrypted key file must not be empty", encryptedKeyFile.length() > 0L)
        assertFalse("Plaintext adb_private.pk8 must not remain on disk", plaintextKeyFile.exists())
    }

    @Test
    fun fileProviderResolvesSharedCachePaths() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val authority = "${ctx.packageName}.fileprovider"
        val targets = listOf(
            "updates" to "smoke_update.apk",
            "logs" to "smoke_diag.txt",
            "profiles" to "smoke_profile.json"
        )
        targets.forEach { (dirName, fileName) ->
            val dir = File(ctx.cacheDir, dirName)
            val createdDir = !dir.exists() && dir.mkdirs()
            val tempFile = File(dir, fileName)
            try {
                tempFile.writeText("smoke-check", Charsets.UTF_8)
                val uri = FileProvider.getUriForFile(ctx, authority, tempFile)
                assertEquals("content", uri.scheme)
                assertEquals(authority, uri.authority)
                assertTrue("Expected URI path to contain '/$dirName/': $uri", uri.toString().contains("/$dirName/"))
            } finally {
                tempFile.delete()
                if (createdDir && dir.listFiles().isNullOrEmpty()) {
                    dir.delete()
                }
            }
        }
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
    fun snapshotManagerQuarantinesCorruptJson() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val filesDir = ctx.filesDir
        val snapshotFile = File(filesDir, "rollback_snapshots.json")
        val hadOriginal = snapshotFile.exists()
        val originalBytes = if (hadOriginal) snapshotFile.readBytes() else null
        val preExistingQuarantines = filesDir.listFiles { _, name ->
            name.startsWith("rollback_snapshots.corrupt-") && name.endsWith(".json")
        }?.map { it.name }?.toSet().orEmpty()

        try {
            snapshotFile.writeText("{not valid json!!!", Charsets.UTF_8)
            val loaded = SnapshotManager(ctx).loadAll()
            assertTrue("Expected empty list when snapshot file is corrupt", loaded.isEmpty())
            assertFalse("Corrupt rollback_snapshots.json should be moved aside", snapshotFile.exists())

            val newQuarantines = filesDir.listFiles { _, name ->
                name.startsWith("rollback_snapshots.corrupt-") &&
                    name.endsWith(".json") &&
                    name !in preExistingQuarantines
            }.orEmpty()
            assertTrue("Expected quarantined backup file to be created", newQuarantines.isNotEmpty())
        } finally {
            filesDir.listFiles { _, name ->
                name.startsWith("rollback_snapshots.corrupt-") &&
                    name.endsWith(".json") &&
                    name !in preExistingQuarantines
            }?.forEach { it.delete() }

            if (hadOriginal && originalBytes != null) {
                snapshotFile.writeBytes(originalBytes)
            } else if (snapshotFile.exists()) {
                snapshotFile.delete()
            }
        }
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
