package vn.xachandgo.adb.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import vn.xachandgo.adb.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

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
    private val httpFetcher: DriverHttpFetcher = DefaultDriverHttpFetcher,
    private val enforceHostAllowlist: Boolean = (httpFetcher === DefaultDriverHttpFetcher)
) : OemDriverRepository {

    private val cacheDir = File(context.applicationContext.filesDir, "drivers").apply { mkdirs() }

    override suspend fun loadForDevice(device: DeviceInfo, baseUrl: String): DriverLoadResult =
        withContext(Dispatchers.IO) {
            val trimmedBase = baseUrl.trim()
            if (trimmedBase.isBlank() || trimmedBase.contains("YOUR_GITHUB_USER") || trimmedBase.contains("YOUR_REPO")) {
                return@withContext loadAnyCachedFallback(device)
                    ?: DriverLoadResult.Error("Chưa cấu hình địa chỉ nguồn hồ sơ máy GitHub.")
            }

            if (!isHttpsUrl(trimmedBase)) {
                return@withContext DriverLoadResult.Error(
                    "Lỗi bảo mật: Địa chỉ nguồn hồ sơ máy phải sử dụng HTTPS."
                )
            }
            val normalizedBase = if (trimmedBase.endsWith("/")) trimmedBase else "$trimmedBase/"
            if (enforceHostAllowlist && (!isAllowedDriverUrl(normalizedBase) || !isDefaultPinnedRepoUrl(normalizedBase))) {
                return@withContext DriverLoadResult.Error(
                    "Lỗi bảo mật: Máy chủ nguồn hồ sơ máy không nằm trong danh sách tin cậy."
                )
            }

            val manifestUrl = "${normalizedBase}manifest.json"
            val manifestJson = httpFetcher.fetchText(manifestUrl)
            if (manifestJson == null) {
                return@withContext loadAnyCachedFallback(device)
                    ?: DriverLoadResult.Error("Không tải được danh mục hồ sơ từ GitHub (hãy kiểm tra mạng hoặc đường dẫn nguồn).")
            }

            val matched = try {
                matchManifestEntry(manifestJson, device)
            } catch (_: Throwable) {
                return@withContext loadAnyCachedFallback(device)
                    ?: DriverLoadResult.Error("Danh mục hồ sơ máy trên máy chủ không đúng định dạng JSON.")
            } ?: return@withContext DriverLoadResult.Error(
                "Không tìm thấy hồ sơ máy phù hợp cho ${device.manufacturer} (${device.romRegion})."
            )

            val fileName = matched.optString("file").trim()
            if (fileName.isBlank()) {
                return@withContext DriverLoadResult.Error("Danh mục thiếu tên tệp hồ sơ máy.")
            }
            val cacheFile = resolveCacheFile(cacheDir, fileName)
                ?: return@withContext DriverLoadResult.Error("Lỗi bảo mật: Tên tệp hồ sơ máy không hợp lệ ($fileName).")

            val expectedSha = matched.optString("sha256", "").trim()
            if (expectedSha.isBlank()) {
                return@withContext DriverLoadResult.Error(
                    "Lỗi bảo mật: Danh mục thiếu mã kiểm tra SHA-256 cho hồ sơ $fileName."
                )
            }

            val driverUrl = "$normalizedBase$fileName"
            if (enforceHostAllowlist && (!isAllowedDriverUrl(driverUrl) || !isDefaultPinnedRepoUrl(driverUrl))) {
                return@withContext DriverLoadResult.Error(
                    "Lỗi bảo mật: Đường dẫn hồ sơ $fileName không nằm trong máy chủ tin cậy."
                )
            }

            val driverRaw = httpFetcher.fetchText(driverUrl)
            if (driverRaw != null) {
                if (!verifySha256(driverRaw, expectedSha)) {
                    return@withContext DriverLoadResult.Error("Lỗi bảo mật: Hồ sơ $fileName sai mã kiểm tra SHA-256.")
                }
                val parsed = runCatching { parseDriver(driverRaw, fromCache = false) }.getOrNull()
                    ?: return@withContext DriverLoadResult.Error("Hồ sơ $fileName không đúng định dạng JSON.")
                val savedDriver = writeTextAtomic(cacheFile, driverRaw)
                if (savedDriver) {
                    // Only cache manifest.json after driver JSON downloads and passes SHA-256 verification.
                    writeTextAtomic(File(cacheDir, "manifest.json"), manifestJson)
                }
                return@withContext DriverLoadResult.Success(parsed)
            }

            if (cacheFile.exists() && cacheFile.isFile) {
                val cachedRaw = runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull()
                if (cachedRaw != null) {
                    if (!verifySha256(cachedRaw, expectedSha)) {
                        return@withContext DriverLoadResult.Error("Lỗi bảo mật: Hồ sơ đệm $fileName sai mã kiểm tra SHA-256.")
                    }
                    val parsed = runCatching { parseDriver(cachedRaw, fromCache = true) }.getOrNull()
                    if (parsed != null) {
                        writeTextAtomic(File(cacheDir, "manifest.json"), manifestJson)
                        return@withContext DriverLoadResult.Success(parsed)
                    }
                }
            }

            DriverLoadResult.Error("Không tải được hồ sơ $fileName từ GitHub.")
        }

    internal fun matchManifestEntry(manifestRaw: String, device: DeviceInfo): JSONObject? {
        val root = JSONObject(manifestRaw)
        val arr = root.getJSONArray("drivers")
        val m = device.manufacturer.lowercase(Locale.ROOT)
        val b = device.brand.lowercase(Locale.ROOT)
        val regionName = device.romRegion.name

        var regionFallback: JSONObject? = null
        var genericFallback: JSONObject? = null

        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            if (id == "generic_global") genericFallback = item

            val manufacturers = item.optJSONArray("manufacturers") ?: continue
            val matchesBrand = (0 until manufacturers.length()).any { idx ->
                val token = manufacturers.optString(idx).trim().lowercase(Locale.ROOT)
                token.isNotEmpty() && ((m.isNotBlank() && m.contains(token)) || (b.isNotBlank() && b.contains(token)))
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
        if (!cachedManifest.exists() || !cachedManifest.isFile) return null
        val matched = runCatching {
            matchManifestEntry(cachedManifest.readText(Charsets.UTF_8), device)
        }.getOrNull() ?: return null
        val fileName = matched.optString("file").trim()
        val expectedSha = matched.optString("sha256", "").trim()
        if (fileName.isBlank() || expectedSha.isBlank()) return null
        val cachedDriver = resolveCacheFile(cacheDir, fileName) ?: return null
        if (!cachedDriver.exists() || !cachedDriver.isFile) return null
        val raw = runCatching { cachedDriver.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        if (!verifySha256(raw, expectedSha)) return null
        val parsed = runCatching { parseDriver(raw, fromCache = true) }.getOrNull() ?: return null
        return DriverLoadResult.Success(parsed)
    }

    private fun parseDriver(raw: String, fromCache: Boolean): OemDriver {
        val obj = JSONObject(raw)
        val id = obj.optString("id").trim()
        val brand = obj.optString("brand").trim()
        require(id.isNotEmpty() && brand.isNotEmpty()) { "Driver JSON missing id or brand" }

        val limitations = mutableListOf<String>()
        obj.optJSONArray("limitations")?.let { arr ->
            for (i in 0 until arr.length()) {
                val line = arr.optString(i).trim()
                if (line.isNotEmpty()) limitations += line
            }
        }

        val protected = mutableSetOf<String>()
        obj.optJSONArray("protectedPackages")?.let { arr ->
            for (i in 0 until arr.length()) {
                val pkg = arr.optString(i).trim()
                if (pkg.isNotEmpty()) protected += pkg
            }
        }

        val bloatware = mutableListOf<BloatwareEntry>()
        obj.optJSONArray("bloatware")?.let { arr ->
            for (i in 0 until arr.length()) {
                val b = arr.optJSONObject(i) ?: continue
                val pkg = b.optString("pkg").trim()
                if (pkg.isEmpty()) continue
                bloatware += BloatwareEntry(
                    pkg = pkg,
                    label = b.optString("label").trim().ifBlank { pkg },
                    removal = b.optString("removal").trim().ifBlank { "Recommended" },
                    desc = b.optString("desc", "")
                )
            }
        }

        val tweaks = mutableListOf<DriverTweak>()
        obj.optJSONArray("tweaks")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optJSONObject(i) ?: continue
                val tweakId = t.optString("id").trim()
                if (tweakId.isEmpty()) continue
                val settingsList = mutableListOf<DriverTweakSetting>()
                t.optJSONArray("settings")?.let { sArr ->
                    for (j in 0 until sArr.length()) {
                        val s = sArr.optJSONObject(j) ?: continue
                        val ns = s.optString("namespace").trim()
                        val key = s.optString("key").trim()
                        val value = s.optString("value").trim()
                        if (ns.isEmpty() || key.isEmpty() || !s.has("value")) continue
                        settingsList += DriverTweakSetting(
                            namespace = ns,
                            key = key,
                            value = value
                        )
                    }
                }
                tweaks += DriverTweak(
                    id = tweakId,
                    category = t.optString("category").trim().ifBlank { "system" },
                    titleVi = t.optString("titleVi").trim().ifBlank { tweakId },
                    titleEn = t.optString("titleEn").trim().ifBlank { tweakId },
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
            id = id,
            brand = brand,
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
        private val MANIFEST_FILE_REGEX = Regex("^[a-zA-Z0-9._-]+\\.json$")
        internal const val MAX_JSON_BYTES = 2 * 1024 * 1024 // 2 MB
        internal val ALLOWED_DRIVER_HOSTS = setOf(
            "raw.githubusercontent.com",
            "github.com"
        )

        internal fun isSafeFileName(fileName: String): Boolean {
            if (!MANIFEST_FILE_REGEX.matches(fileName)) return false
            if (fileName.contains("..")) return false
            if (fileName.equals("manifest.json", ignoreCase = true)) return false
            return true
        }

        internal fun resolveCacheFile(cacheDir: File, fileName: String): File? {
            if (!isSafeFileName(fileName)) return null
            return runCatching {
                val baseCanonical = cacheDir.canonicalPath + File.separator
                val target = File(cacheDir, fileName)
                val targetCanonical = target.canonicalPath
                if (targetCanonical.startsWith(baseCanonical)) target else null
            }.getOrNull()
        }

        internal fun isHttpsUrl(urlString: String): Boolean = runCatching {
            val uri = URI(urlString.trim())
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null
        }.getOrDefault(false)

        internal fun isAllowedDriverUrl(
            urlString: String,
            allowedHosts: Set<String> = ALLOWED_DRIVER_HOSTS
        ): Boolean = runCatching {
            val uri = URI(urlString.trim())
            val host = uri.host?.lowercase(Locale.ROOT) ?: return@runCatching false
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.userInfo == null &&
                host in allowedHosts &&
                !hasPathTraversal(uri)
        }.getOrDefault(false)

        internal fun isDefaultPinnedRepoUrl(
            urlString: String,
            defaultBaseUrl: String = BuildConfig.DRIVER_BASE_URL
        ): Boolean {
            val candidate = runCatching { URI(urlString.trim()) }.getOrNull() ?: return false
            val defaultUri = runCatching { URI(defaultBaseUrl.trim()) }.getOrNull() ?: return false
            if (!candidate.scheme.equals("https", ignoreCase = true) ||
                !defaultUri.scheme.equals("https", ignoreCase = true)
            ) return false
            if (candidate.userInfo != null || defaultUri.userInfo != null) return false
            if (hasPathTraversal(candidate) || hasPathTraversal(defaultUri)) return false
            val candidateHost = candidate.host?.lowercase(Locale.ROOT) ?: return false
            val defaultHost = defaultUri.host?.lowercase(Locale.ROOT) ?: return false
            if (candidateHost != defaultHost) return false
            val candidatePort = if (candidate.port == -1) 443 else candidate.port
            val defaultPort = if (defaultUri.port == -1) 443 else defaultUri.port
            if (candidatePort != defaultPort) return false
            val candidatePath = candidate.normalize().path.orEmpty().trimEnd('/')
            val defaultPath = defaultUri.normalize().path.orEmpty().trimEnd('/')
            if (defaultPath.isEmpty()) return false
            return candidatePath == defaultPath || candidatePath.startsWith("$defaultPath/")
        }

        private fun hasPathTraversal(uri: URI): Boolean {
            val rawPath = uri.rawPath.orEmpty()
            val lowerRaw = rawPath.lowercase(Locale.ROOT)
            if (lowerRaw.contains("%2e") || lowerRaw.contains("%2f") || lowerRaw.contains("%5c") ||
                rawPath.contains('\\') || rawPath.contains("//") || rawPath.contains('\u0000')
            ) {
                return true
            }
            if (lowerRaw.contains("%25")) {
                var current = rawPath
                repeat(3) {
                    val next = runCatching {
                        java.net.URLDecoder.decode(current.replace("+", "%2B"), Charsets.UTF_8.name())
                    }.getOrNull() ?: return true
                    val lowerNext = next.lowercase(Locale.ROOT)
                    if (lowerNext.contains("%2e") || lowerNext.contains("%2f") || lowerNext.contains("%5c") ||
                        next.contains('\\') || next.contains("//") || next.contains('\u0000') ||
                        next.split('/').any { it == ".." || it == "." }
                    ) {
                        return true
                    }
                    if (next == current) return@repeat
                    current = next
                }
            }
            val decoded = uri.path.orEmpty()
            if (decoded.contains('\\') || decoded.contains("//") || decoded.contains('\u0000')) return true
            return decoded.split('/').any { it == ".." || it == "." }
        }

        internal fun verifySha256(content: String, expectedHex: String): Boolean {
            val cleanExpected = expectedHex.trim()
            if (cleanExpected.isBlank()) return false
            val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
            val actual = digest.joinToString("") { "%02x".format(Locale.US, it) }
            return actual.equals(cleanExpected, ignoreCase = true)
        }

        internal fun writeTextAtomic(target: File, content: String): Boolean {
            if (target.isDirectory) return false
            val parent = target.parentFile ?: return false
            if (!parent.exists() && !parent.mkdirs()) return false
            val tempFile = File(parent, "${target.name}.${System.nanoTime()}.tmp")
            return try {
                FileOutputStream(tempFile).use { fos ->
                    fos.write(content.toByteArray(Charsets.UTF_8))
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                if (tempFile.renameTo(target)) {
                    true
                } else {
                    tempFile.copyTo(target, overwrite = true)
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
    }
}

private object DefaultDriverHttpFetcher : DriverHttpFetcher {
    private const val MAX_REDIRECTS = 3

    override fun fetchText(urlString: String): String? = runCatching {
        var currentUrl = urlString
        for (hop in 0..MAX_REDIRECTS) {
            if (!GitHubDriverLoader.isAllowedDriverUrl(currentUrl) ||
                !GitHubDriverLoader.isDefaultPinnedRepoUrl(currentUrl)
            ) return@runCatching null
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "XachAndGo-Android")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim() ?: return@runCatching null
                    val nextUrl = URL(URL(currentUrl), location).toString()
                    if (hop == MAX_REDIRECTS) return@runCatching null
                    currentUrl = nextUrl
                    continue
                }
                if (code !in 200..299) return@runCatching null
                val contentLength = conn.contentLengthLong
                if (contentLength > GitHubDriverLoader.MAX_JSON_BYTES) return@runCatching null
                return@runCatching readBoundedUtf8(conn.inputStream, GitHubDriverLoader.MAX_JSON_BYTES)
            } finally {
                conn.disconnect()
            }
        }
        null
    }.getOrNull()

    private fun readBoundedUtf8(input: java.io.InputStream, maxBytes: Int): String? {
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) return null
                out.write(buf, 0, read)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }
}
