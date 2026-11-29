package vn.droidtune.adb.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import vn.droidtune.adb.BuildConfig
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class BloatwareEntry(
    val pkg: String,
    val label: String,
    val removal: String,
    val desc: String
)

data class OemDriver(
    val id: String,
    val brand: String,
    val gmsCapable: Boolean,
    val supportsLocaleForce: Boolean,
    val limitations: List<String>,
    val autostartComponent: String,
    val protectedPackages: Set<String>,
    val bloatware: List<BloatwareEntry>,
    val fromCache: Boolean = false
)

sealed interface DriverLoadResult {
    data class Success(val driver: OemDriver) : DriverLoadResult
    data class Error(val message: String) : DriverLoadResult
}

fun interface DriverHttpFetcher {
    fun fetchText(urlString: String): String?
}

interface OemDriverRepository {
    suspend fun loadForDevice(device: DeviceInfo, baseUrl: String = BuildConfig.DRIVER_BASE_URL): DriverLoadResult
}

/**
 * Lean on-demand GitHub driver loader using built-in HttpURLConnection & org.json.
 * Checks device info first, then fetches ONLY the single matching driver JSON.
 */
class GitHubDriverLoader(
    context: Context,
    private val httpFetcher: DriverHttpFetcher = DefaultDriverHttpFetcher
) : OemDriverRepository {

    private val cacheDir = File(context.applicationContext.filesDir, "drivers").apply { mkdirs() }

    override suspend fun loadForDevice(device: DeviceInfo, baseUrl: String): DriverLoadResult =
        withContext(Dispatchers.IO) {
            val trimmedBase = baseUrl.trim()
            if (trimmedBase.isBlank() || trimmedBase.contains("YOUR_GITHUB_USER") || trimmedBase.contains("YOUR_REPO")) {
                return@withContext loadAnyCachedFallback(device)
                    ?: DriverLoadResult.Error("Chưa cấu hình GitHub DRIVER_BASE_URL (hãy cập nhật repo GitHub trong build.gradle.kts hoặc nhập URL ở tab Kết nối).")
            }

            val normalizedBase = if (trimmedBase.endsWith("/")) trimmedBase else "$trimmedBase/"
            val manifestJson = httpFetcher.fetchText("${normalizedBase}manifest.json")
            if (manifestJson == null) {
                return@withContext loadAnyCachedFallback(device)
                    ?: DriverLoadResult.Error("Không tải được manifest từ GitHub (kiểm tra mạng hoặc DRIVER_BASE_URL).")
            }

            val matched = runCatching { matchManifestEntry(manifestJson, device) }.getOrNull()
                ?: return@withContext DriverLoadResult.Error("Không tìm thấy driver phù hợp cho ${device.manufacturer} (${device.romRegion}).")

            runCatching { File(cacheDir, "manifest.json").writeText(manifestJson) }

            val fileName = matched.optString("file")
            if (fileName.isBlank()) {
                return@withContext DriverLoadResult.Error("Manifest thiếu tên file driver.")
            }
            val expectedSha = matched.optString("sha256", "")
            val cacheFile = File(cacheDir, fileName)

            val driverRaw = httpFetcher.fetchText("${normalizedBase}$fileName")
            if (driverRaw != null) {
                if (expectedSha.isNotBlank() && !verifySha256(driverRaw, expectedSha)) {
                    return@withContext DriverLoadResult.Error("Lỗi bảo mật: Driver $fileName sai mã kiểm tra SHA-256.")
                }
                val parsed = runCatching { parseDriver(driverRaw, fromCache = false) }.getOrNull()
                    ?: return@withContext DriverLoadResult.Error("Driver $fileName không đúng định dạng JSON.")
                cacheFile.writeText(driverRaw)
                return@withContext DriverLoadResult.Success(parsed)
            }

            if (cacheFile.exists()) {
                val cachedRaw = cacheFile.readText()
                if (expectedSha.isNotBlank() && !verifySha256(cachedRaw, expectedSha)) {
                    return@withContext DriverLoadResult.Error("Lỗi bảo mật: Driver cache $fileName sai mã kiểm tra SHA-256.")
                }
                val parsed = runCatching { parseDriver(cachedRaw, fromCache = true) }.getOrNull()
                if (parsed != null) {
                    return@withContext DriverLoadResult.Success(parsed)
                }
            }

            DriverLoadResult.Error("Không tải được driver $fileName từ GitHub.")
        }

    internal fun matchManifestEntry(manifestRaw: String, device: DeviceInfo): JSONObject? {
        val root = JSONObject(manifestRaw)
        val arr = root.getJSONArray("drivers")
        val m = device.manufacturer.lowercase()
        val b = device.brand.lowercase()
        val regionName = device.romRegion.name

        var regionFallback: JSONObject? = null
        var genericFallback: JSONObject? = null

        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val id = item.optString("id")
            if (id == "generic_global") genericFallback = item

            val manufacturers = item.optJSONArray("manufacturers") ?: continue
            val matchesBrand = (0 until manufacturers.length()).any { idx ->
                val token = manufacturers.getString(idx).lowercase()
                m.contains(token) || (b.isNotBlank() && b.contains(token))
            }
            if (!matchesBrand) continue

            if (item.optString("region").equals(regionName, ignoreCase = true)) {
                return item
            }
            if (regionFallback == null) regionFallback = item
        }
        return regionFallback ?: genericFallback
    }

    private fun loadAnyCachedFallback(device: DeviceInfo): DriverLoadResult? {
        val cachedManifest = File(cacheDir, "manifest.json")
        if (cachedManifest.exists()) {
            val matched = runCatching {
                matchManifestEntry(cachedManifest.readText(), device)
            }.getOrNull()
            val fileName = matched?.optString("file").orEmpty()
            val expectedSha = matched?.optString("sha256", "").orEmpty()
            if (fileName.isNotBlank()) {
                val cachedDriver = File(cacheDir, fileName)
                if (cachedDriver.exists()) {
                    val raw = cachedDriver.readText()
                    if (expectedSha.isBlank() || verifySha256(raw, expectedSha)) {
                        val parsed = runCatching { parseDriver(raw, fromCache = true) }.getOrNull()
                        if (parsed != null) return DriverLoadResult.Success(parsed)
                    }
                }
            }
        }

        val m = device.manufacturer.lowercase()
        val region = device.romRegion.name.lowercase()
        val driverFiles = cacheDir.listFiles()?.filter {
            it.isFile && it.name.endsWith(".json") && it.name != "manifest.json"
        }.orEmpty()
        val candidate = driverFiles.firstOrNull {
            it.name.contains(m) && it.name.contains(region)
        } ?: driverFiles.firstOrNull { it.name.contains("generic") }
        return candidate?.let { file ->
            runCatching { DriverLoadResult.Success(parseDriver(file.readText(), fromCache = true)) }.getOrNull()
        }
    }

    private fun parseDriver(raw: String, fromCache: Boolean): OemDriver {
        val obj = JSONObject(raw)
        val limitations = mutableListOf<String>()
        obj.optJSONArray("limitations")?.let { arr ->
            for (i in 0 until arr.length()) limitations += arr.getString(i)
        }

        val protected = mutableSetOf<String>()
        obj.optJSONArray("protectedPackages")?.let { arr ->
            for (i in 0 until arr.length()) protected += arr.getString(i)
        }

        val bloatware = mutableListOf<BloatwareEntry>()
        obj.optJSONArray("bloatware")?.let { arr ->
            for (i in 0 until arr.length()) {
                val b = arr.getJSONObject(i)
                bloatware += BloatwareEntry(
                    pkg = b.getString("pkg"),
                    label = b.optString("label", b.getString("pkg")),
                    removal = b.optString("removal", "Recommended"),
                    desc = b.optString("desc", "")
                )
            }
        }

        return OemDriver(
            id = obj.getString("id"),
            brand = obj.getString("brand"),
            gmsCapable = obj.optBoolean("gmsCapable", true),
            supportsLocaleForce = obj.optBoolean("supportsLocaleForce", false),
            limitations = limitations,
            autostartComponent = obj.optString("autostartComponent", ""),
            protectedPackages = protected,
            bloatware = bloatware,
            fromCache = fromCache
        )
    }

    companion object {
        internal fun verifySha256(content: String, expectedHex: String): Boolean {
            val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
            val actual = digest.joinToString("") { "%02x".format(it) }
            return actual.equals(expectedHex.trim(), ignoreCase = true)
        }
    }
}

private object DefaultDriverHttpFetcher : DriverHttpFetcher {
    override fun fetchText(urlString: String): String? = runCatching {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()
}
