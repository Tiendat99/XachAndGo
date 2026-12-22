package vn.xachandgo.adb.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class SnapshotEntry(
    val id: String,
    val type: String, // e.g. "package_disable" | "package_uninstall_user0" | "package_suspend" | "setting_*" | "tweak_settings" | "app_standby" | "device_config_doze" | "restricted_settings"
    val target: String,
    val previousValue: String,
    val timestamp: Long
)

/**
 * Mandatory pre-mutation snapshot store enabling 1-tap rollback across all reversible actions.
 * If saving a snapshot fails, callers must abort the mutation.
 */
class SnapshotManager(context: Context) {

    private val snapshotFile = File(context.applicationContext.filesDir, "rollback_snapshots.json")

    /**
     * Persists a pre-mutation snapshot entry.
     * When [preserveExistingBaseline] is true (default), an existing baseline `previousValue`
     * for the same `(type, target)` pair is retained so chained changes (e.g. animation 1.0 -> 0.5 -> 0.0)
     * still roll back to the original baseline.
     */
    @Synchronized
    fun record(entry: SnapshotEntry, preserveExistingBaseline: Boolean = true): Boolean = runCatching {
        if (snapshotFile.isDirectory) return false
        val list = loadAll().toMutableList()
        val existingIdx = list.indexOfFirst { it.type == entry.type && it.target == entry.target }
        val toStore = if (existingIdx >= 0) {
            val existing = list.removeAt(existingIdx)
            if (preserveExistingBaseline) existing else entry
        } else {
            entry
        }
        list.add(0, toStore)
        saveAll(list)
    }.getOrDefault(false)

    @Synchronized
    fun recordIfAbsent(entry: SnapshotEntry): Boolean =
        record(entry, preserveExistingBaseline = true)

    @Synchronized
    fun loadAll(): List<SnapshotEntry> = runCatching {
        if (!snapshotFile.exists() || snapshotFile.isDirectory) return emptyList()
        val raw = snapshotFile.readText(Charsets.UTF_8)
        if (raw.isBlank()) return emptyList()
        val arr = try {
            JSONArray(raw)
        } catch (_: Throwable) {
            quarantineCorruptFile()
            return emptyList()
        }
        buildList {
            for (i in 0 until arr.length()) {
                val entry = runCatching {
                    val o = arr.optJSONObject(i) ?: return@runCatching null
                    val id = o.optString("id").trim()
                    val type = o.optString("type").trim()
                    val target = o.optString("target").trim()
                    if (id.isEmpty() || type.isEmpty() || target.isEmpty() || !o.has("previousValue") || !o.has("timestamp")) {
                        return@runCatching null
                    }
                    SnapshotEntry(
                        id = id,
                        type = type,
                        target = target,
                        previousValue = o.getString("previousValue"),
                        timestamp = o.getLong("timestamp")
                    )
                }.getOrNull()
                if (entry != null) add(entry)
            }
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun remove(entry: SnapshotEntry) {
        runCatching {
            val filtered = loadAll().filterNot { it.type == entry.type && it.target == entry.target }
            saveAll(filtered)
        }
    }

    private fun saveAll(entries: List<SnapshotEntry>): Boolean {
        if (snapshotFile.isDirectory) return false
        val parent = snapshotFile.parentFile ?: return false
        if (!parent.exists() && !parent.mkdirs()) return false

        val arr = JSONArray()
        entries.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("type", item.type)
                    put("target", item.target)
                    put("previousValue", item.previousValue)
                    put("timestamp", item.timestamp)
                }
            )
        }
        val payload = arr.toString().toByteArray(Charsets.UTF_8)
        val tempFile = File(parent, "${snapshotFile.name}.tmp")
        return try {
            FileOutputStream(tempFile).use { fos ->
                fos.write(payload)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            if (tempFile.renameTo(snapshotFile)) {
                true
            } else {
                if (snapshotFile.isDirectory) return false
                tempFile.copyTo(snapshotFile, overwrite = true)
                tempFile.delete()
                true
            }
        } catch (_: Throwable) {
            false
        } finally {
            if (tempFile.exists()) {
                runCatching { tempFile.delete() }
            }
        }
    }

    private fun quarantineCorruptFile() {
        runCatching {
            val parent = snapshotFile.parentFile ?: return
            val backup = File(parent, "rollback_snapshots.corrupt-${System.currentTimeMillis()}.json")
            if (!snapshotFile.renameTo(backup)) {
                snapshotFile.copyTo(backup, overwrite = true)
                snapshotFile.delete()
            }
        }
    }
}
