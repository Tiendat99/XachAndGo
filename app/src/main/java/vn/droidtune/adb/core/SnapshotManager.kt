package vn.droidtune.adb.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SnapshotEntry(
    val id: String,
    val type: String, // "package_disable" | "package_suspend" | "setting_global" | "setting_system"
    val target: String,
    val previousValue: String,
    val timestamp: Long
)

/**
 * Mandatory pre-mutation snapshot store enabling 1-tap rollback.
 * If saving a snapshot fails, callers must abort the mutation.
 */
class SnapshotManager(context: Context) {

    private val snapshotFile = File(context.applicationContext.filesDir, "rollback_snapshots.json")

    @Synchronized
    fun record(entry: SnapshotEntry): Boolean = runCatching {
        val list = loadAll().toMutableList()
        list.removeAll { it.type == entry.type && it.target == entry.target }
        list.add(0, entry)
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("type", item.type)
                put("target", item.target)
                put("previousValue", item.previousValue)
                put("timestamp", item.timestamp)
            })
        }
        snapshotFile.writeText(arr.toString())
        true
    }.getOrDefault(false)

    @Synchronized
    fun loadAll(): List<SnapshotEntry> = runCatching {
        if (!snapshotFile.exists()) return emptyList()
        val arr = JSONArray(snapshotFile.readText())
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    SnapshotEntry(
                        id = o.getString("id"),
                        type = o.getString("type"),
                        target = o.getString("target"),
                        previousValue = o.getString("previousValue"),
                        timestamp = o.getLong("timestamp")
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun remove(entry: SnapshotEntry) {
        runCatching {
            val filtered = loadAll().filterNot { it.type == entry.type && it.target == entry.target }
            val arr = JSONArray()
            filtered.forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id)
                    put("type", item.type)
                    put("target", item.target)
                    put("previousValue", item.previousValue)
                    put("timestamp", item.timestamp)
                })
            }
            snapshotFile.writeText(arr.toString())
        }
    }
}
