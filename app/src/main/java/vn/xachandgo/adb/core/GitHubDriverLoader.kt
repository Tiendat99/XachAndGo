package vn.xachandgo.adb.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import vn.xachandgo.adb.BuildConfig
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

data class DriverTweakSetting(
    val namespace: String,
    val key: String,
    val value: String
)

data class DriverTweak(
    val id: String,
    val category: String,
    val titleVi: String,
    val titleEn: String,
    val descVi: String,
    val descEn: String,
    val minSdk: Int = 29,
    val recommendedDefault: Boolean = true,
    val settings: List<DriverTweakSetting>
)

data class OemDriver(
    val id: String,
    val brand: String,
    val gmsCapable: Boolean,
    val supportsLocaleForce: Boolean,
    val needsNotificationFix: Boolean = supportsLocaleForce,
    val limitations: List<String>,
    val autostartComponent: String,
    val protectedPackages: Set<String>,
    val tweaks: List<DriverTweak> = emptyList(),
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
                    ?: DriverLoadResult.Error("Chưa cấu hình địa chỉ nguồn hồ sơ máy GitHub.")
            }

            val normalizedBase = if (trimmedBase.endsWith("/")) trimmedBase else "$trimmedBase/"
            val manifestJson = httpFetcher.fetchText("${normalizedBase}manifest.json")
            if (manifestJson == null) {
                return@withContext loadAnyCachedFallback(device)
                    ?: DriverLoadResult.Error("Không tải được danh mục hồ sơ từ GitHub (hãy kiểm tra mạng hoặc đường dẫn nguồn).")
            }

            val matched = runCatching { matchManifestEntry(manifestJson, device) }.getOrNull()
                ?: return@withContext DriverLoadResult.Error("Không tìm thấy hồ sơ máy phù hợp cho ${device.manufacturer} (${device.romRegion}).")

            runCatching { File(cacheDir, "manifest.json").writeText(manifestJson) }

            val fileName = matched.optString("file")
            if (fileName.isBlank()) {
                return@withContext DriverLoadResult.Error("Danh mục thiếu tên tệp hồ sơ máy.")
            }
            val expectedSha = matched.optString("sha256", "")
            val cacheFile = File(cacheDir, fileName)

            val driverRaw = httpFetcher.fetchText("${normalizedBase}$fileName")
            if (driverRaw != null) {
                if (expectedSha.isNotBlank() && !verifySha256(driverRaw, expectedSha)) {
                    return@withContext DriverLoadResult.Error("Lỗi bảo mật: Hồ sơ $fileName sai mã kiểm tra SHA-256.")
                }
                val parsed = runCatching { parseDriver(driverRaw, fromCache = false) }.getOrNull()
                    ?: return@withContext DriverLoadResult.Error("Hồ sơ $fileName không đúng định dạng JSON.")
                cacheFile.writeText(driverRaw)
                return@withContext DriverLoadResult.Success(parsed)
            }

            if (cacheFile.exists()) {
                val cachedRaw = cacheFile.readText()
                if (expectedSha.isNotBlank() && !verifySha256(cachedRaw, expectedSha)) {
                    return@withContext DriverLoadResult.Error("Lỗi bảo mật: Hồ sơ đệm $fileName sai mã kiểm tra SHA-256.")
                }
                val parsed = runCatching { parseDriver(cachedRaw, fromCache = true) }.getOrNull()
                if (parsed != null) {
                    return@withContext DriverLoadResult.Success(parsed)
                }
            }

            DriverLoadResult.Error("Không tải được hồ sơ $fileName từ GitHub.")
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
            if (regionFallback == null || item.optString("region").equals("GLOBAL", ignoreCase = true)) {
                regionFallback = item
            }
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

        val tweaks = mutableListOf<DriverTweak>()
        obj.optJSONArray("tweaks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.getJSONObject(i)
                val settingsList = mutableListOf<DriverTweakSetting>()
                t.optJSONArray("settings")?.let { sArr ->
                    for (j in 0 until sArr.length()) {
                        val s = sArr.getJSONObject(j)
                        settingsList += DriverTweakSetting(
                            namespace = s.getString("namespace"),
                            key = s.getString("key"),
                            value = s.getString("value")
                        )
                    }
                }
                tweaks += DriverTweak(
                    id = t.getString("id"),
                    category = t.optString("category", "system"),
                    titleVi = t.optString("titleVi", t.getString("id")),
                    titleEn = t.optString("titleEn", t.getString("id")),
                    descVi = t.optString("descVi", ""),
                    descEn = t.optString("descEn", ""),
                    minSdk = t.optInt("minSdk", 29),
                    recommendedDefault = t.optBoolean("recommendedDefault", true),
                    settings = settingsList
                )
            }
        }

        val supportsLocaleForce = obj.optBoolean("supportsLocaleForce", false)
        val needsNotificationFix = if (obj.has("needsNotificationFix")) {
            obj.optBoolean("needsNotificationFix", false)
        } else {
            supportsLocaleForce
        }

        return OemDriver(
            id = obj.getString("id"),
            brand = obj.getString("brand"),
            gmsCapable = obj.optBoolean("gmsCapable", true),
            supportsLocaleForce = supportsLocaleForce,
            needsNotificationFix = needsNotificationFix,
            limitations = limitations,
            autostartComponent = obj.optString("autostartComponent", ""),
            protectedPackages = protected,
            tweaks = tweaks,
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
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "XachAndGo-Android")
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
