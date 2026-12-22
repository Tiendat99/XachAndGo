package vn.xachandgo.adb.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SnapshotManagerTest {

    private lateinit var context: Context
    private lateinit var manager: SnapshotManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "rollback_snapshots.json").delete()
        manager = SnapshotManager(context)
    }

    @Test
    fun `records, deduplicates, orders newest-first, persists, and removes snapshots`() {
        val dnsOld = SnapshotEntry("1", "setting_global", "private_dns", "opportunistic|", 100L)
        val dnsNew = SnapshotEntry("2", "setting_global", "private_dns", "hostname|dns.google", 200L)
        val pkg = SnapshotEntry("3", "package_disable", "com.miui.analytics", "enabled", 300L)

        assertTrue(manager.record(dnsOld))
        assertTrue(manager.record(dnsNew))
        assertTrue(manager.record(pkg))

        val loaded = SnapshotManager(context).loadAll()
        assertEquals(2, loaded.size)
        assertEquals("package_disable", loaded[0].type)
        // Default preserveExistingBaseline = true keeps the original baseline value.
        assertEquals("opportunistic|", loaded[1].previousValue)

        // Explicit preserveExistingBaseline = false replaces the baseline value.
        assertTrue(manager.record(dnsNew, preserveExistingBaseline = false))
        val overwritten = SnapshotManager(context).loadAll()
        assertEquals(2, overwritten.size)
        assertEquals("hostname|dns.google", overwritten.first { it.target == "private_dns" }.previousValue)

        // recordIfAbsent also preserves the existing baseline.
        assertTrue(manager.recordIfAbsent(dnsOld))
        assertEquals("hostname|dns.google", SnapshotManager(context).loadAll().first { it.target == "private_dns" }.previousValue)

        manager.remove(pkg)
        val remaining = manager.loadAll()
        assertEquals(1, remaining.size)
        assertEquals("private_dns", remaining[0].target)
    }

    @Test
    fun `record returns false fail-closed when snapshot file path is a directory`() {
        val badPath = File(context.filesDir, "rollback_snapshots.json")
        badPath.mkdirs()
        assertFalse(
            manager.record(SnapshotEntry("1", "package_disable", "com.miui.analytics", "enabled", 1L))
        )
        badPath.deleteRecursively()
    }

    @Test
    fun `recovers gracefully from corrupt snapshot JSON file and quarantines evidence`() {
        val file = File(context.filesDir, "rollback_snapshots.json")
        file.writeText("{not_valid_json")
        assertTrue(manager.loadAll().isEmpty())

        val quarantined = context.filesDir.listFiles().orEmpty()
            .filter { it.name.startsWith("rollback_snapshots.corrupt-") && it.name.endsWith(".json") }
        assertTrue("Expected corrupt snapshot file to be quarantined", quarantined.isNotEmpty())
        assertEquals("{not_valid_json", quarantined.first().readText())

        val entry = SnapshotEntry("u0_1", "package_uninstall_user0", "com.vivo.browser", "installed", 500L)
        assertTrue(manager.record(entry))
        assertEquals(1, manager.loadAll().size)
        assertEquals("package_uninstall_user0", manager.loadAll().single().type)
    }

    @Test
    fun `skips malformed individual entries while retaining valid entries`() {
        val file = File(context.filesDir, "rollback_snapshots.json")
        file.writeText(
            """
            [
              {"id": "ok1", "type": "package_disable", "target": "com.example.a", "previousValue": "enabled", "timestamp": 100},
              {"id": "", "type": "package_disable", "target": "com.example.bad"},
              "not_an_object",
              {"id": "ok2", "type": "setting_global", "target": "private_dns", "previousValue": "off|", "timestamp": 200}
            ]
            """.trimIndent()
        )
        val loaded = manager.loadAll()
        assertEquals(2, loaded.size)
        assertEquals(listOf("ok1", "ok2"), loaded.map { it.id })
    }
}
