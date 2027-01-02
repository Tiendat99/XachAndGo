package vn.xachandgo.adb.core

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import vn.xachandgo.adb.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

data class AppReleaseInfo(
    val versionTag: String,
    val versionName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val apkSizeBytes: Long,
    val sha256Url: String? = null,
    val publishedAt: String = ""
)

sealed interface UpdateCheckResult {
    data class UpToDate(val currentVersion: String, val latestVersion: String = currentVersion) : UpdateCheckResult
    data class UpdateAvailable(val currentVersion: String, val release: AppReleaseInfo) : UpdateCheckResult
    data class Error(val message: String, val isNotFound: Boolean = false, val isRateLimited: Boolean = false) : UpdateCheckResult
}

sealed interface ApkDownloadResult {
    data class Success(
        val apkFile: File,
        val sha256Verified: Boolean,
        val sha256Hex: String,
        val signatureMatchesInstalled: Boolean = true,
        val installedCertSha256: String? = null,
        val downloadedCertSha256: String? = null
    ) : ApkDownloadResult
    data class Error(val message: String) : ApkDownloadResult
}

data class HttpTextResponse(
    val code: Int,
    val body: String? = null,
    val errorMessage: String? = null
)

data class HttpDownloadResponse(
    val success: Boolean,
    val errorMessage: String? = null
)

interface UpdateHttpClient {
    fun getText(urlString: String, headers: Map<String, String> = emptyMap()): HttpTextResponse
    fun downloadToFile(
        urlString: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Boolean

    fun downloadToFileResult(
        urlString: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): HttpDownloadResponse = if (downloadToFile(urlString, destFile, onProgress)) {
        HttpDownloadResponse(success = true)
    } else {
        HttpDownloadResponse(success = false, errorMessage = null)
    }
}

interface AppUpdateRepository {
    suspend fun checkForUpdate(
        currentVersion: String = BuildConfig.VERSION_NAME,
        githubRepo: String = BuildConfig.GITHUB_REPO
    ): UpdateCheckResult

    suspend fun downloadAndVerifyApk(
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit = {}
    ): ApkDownloadResult
}

/**
 * Lightweight GitHub Releases update checker and SHA-256-verified APK downloader.
 * Zero extra dependencies: uses HttpURLConnection and org.json to keep APK size minimal.
 */
class GitHubUpdateChecker internal constructor(
    context: Context,
    private val httpClient: UpdateHttpClient = DefaultUpdateHttpClient,
    private val enforceHostAllowlist: Boolean = (httpClient === DefaultUpdateHttpClient),
    private val signingInspector: (Context, File) -> ApkSigningComparison = ::inspectInstalledAndArchiveSigning
) : AppUpdateRepository {

    private val appContext = context.applicationContext
    private val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }

    override suspend fun checkForUpdate(
        currentVersion: String,
        githubRepo: String
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val cleanRepo = githubRepo.trim().trim('/')
        if (!isValidGithubRepo(cleanRepo)) {
            return@withContext UpdateCheckResult.Error("Cấu hình kho GitHub chưa hợp lệ ($githubRepo).")
        }

        val uaHeader = "XachAndGo-Android/${currentVersion.ifBlank { "1.0" }}"
        val staticManifestUrl = "https://raw.githubusercontent.com/$cleanRepo/main/latest.json"
        val manifestResp = httpClient.getText(
            staticManifestUrl,
            mapOf("User-Agent" to uaHeader)
        )
        if (manifestResp.code == 200) {
            val manifestRelease = runCatching {
                parseLatestManifestJson(
                    rawJson = manifestResp.body.orEmpty(),
                    enforceHostAllowlist = enforceHostAllowlist
                )
            }.getOrNull()
            if (manifestRelease != null) {
                return@withContext if (isNewerVersion(manifestRelease.versionTag, currentVersion)) {
                    UpdateCheckResult.UpdateAvailable(currentVersion = currentVersion, release = manifestRelease)
                } else {
                    UpdateCheckResult.UpToDate(
                        currentVersion = currentVersion,
                        latestVersion = manifestRelease.versionName
                    )
                }
            }
        }

        val apiUrl = "https://api.github.com/repos/$cleanRepo/releases/latest"
        val headers = mapOf(
            "Accept" to "application/vnd.github+json",
            "User-Agent" to uaHeader
        )
        val resp = httpClient.getText(apiUrl, headers)
        when (resp.code) {
            200 -> {
                val raw = resp.body.orEmpty()
                val release = runCatching { parseLatestRelease(raw, enforceHostAllowlist = enforceHostAllowlist) }.getOrNull()
                    ?: return@withContext UpdateCheckResult.Error(
                        "Không đọc được thông tin bản phát hành hoặc chưa có file APK hợp lệ."
                    )
                if (isNewerVersion(release.versionTag, currentVersion)) {
                    UpdateCheckResult.UpdateAvailable(currentVersion = currentVersion, release = release)
                } else {
                    UpdateCheckResult.UpToDate(
                        currentVersion = currentVersion,
                        latestVersion = release.versionName
                    )
                }
            }
            404 -> UpdateCheckResult.Error(
                message = "Chưa có bản phát hành công khai trên GitHub.",
                isNotFound = true
            )
            403, 429 -> UpdateCheckResult.Error(
                message = "GitHub tạm giới hạn lượt kiểm tra (HTTP ${resp.code}). Hãy thử lại sau ít phút.",
                isRateLimited = true
            )
            -1 -> UpdateCheckResult.Error(
                message = resp.errorMessage ?: "Không thể kết nối GitHub để kiểm tra cập nhật."
            )
            else -> UpdateCheckResult.Error(
                message = "Máy chủ GitHub phản hồi mã lỗi HTTP ${resp.code}."
            )
        }
    }

    override suspend fun downloadAndVerifyApk(
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        if (!isHttpsUrl(release.apkDownloadUrl)) {
            return@withContext ApkDownloadResult.Error("Liên kết tải APK không an toàn (yêu cầu HTTPS).")
        }
        if (enforceHostAllowlist && !isAllowedUpdateUrl(release.apkDownloadUrl)) {
            return@withContext ApkDownloadResult.Error("Liên kết tải APK không thuộc máy chủ GitHub tin cậy.")
        }

        val safeVersion = sanitizePathSegment(release.versionName, fallback = "update")
        val safeName = sanitizePathSegment(release.apkFileName, fallback = "XachAndGo-$safeVersion.apk")
        val targetFile = resolveUpdateFile(updatesDir, "$safeVersion-$safeName")
            ?: return@withContext ApkDownloadResult.Error("Tên tệp APK cập nhật không hợp lệ.")
        val tempFile = resolveUpdateFile(updatesDir, "$safeVersion-$safeName.tmp")
            ?: return@withContext ApkDownloadResult.Error("Tên tệp tạm cập nhật không hợp lệ.")

        // Prune stale APKs/temp files from previous update attempts.
        pruneStaleUpdates(updatesDir, keepFileName = targetFile.name)
        tempFile.delete()

        var lastReportedProgress = -1f
        val downloadResp = httpClient.downloadToFileResult(release.apkDownloadUrl, tempFile) { read, total ->
            val expectedTotal = if (total > 0L) total else release.apkSizeBytes
            if (expectedTotal > 0L) {
                val progress = (read.toFloat() / expectedTotal.toFloat()).coerceIn(0f, 1f)
                if (lastReportedProgress < 0f || progress - lastReportedProgress >= 0.01f || progress >= 1f) {
                    lastReportedProgress = progress
                    onProgress(progress)
                }
            }
        }
        if (!downloadResp.success || !tempFile.exists() || tempFile.length() == 0L) {
            tempFile.delete()
            val detail = downloadResp.errorMessage?.takeIf { it.isNotBlank() }
                ?.let { " ($it)" }
                .orEmpty()
            return@withContext ApkDownloadResult.Error(
                "Tải file APK cập nhật thất bại$detail. Kiểm tra kết nối mạng rồi thử lại."
            )
        }

        val actualSha = sha256OfFile(tempFile)
        val expectedShaUrl = release.sha256Url
        var verified = false
        if (!expectedShaUrl.isNullOrBlank()) {
            if (!isHttpsUrl(expectedShaUrl)) {
                tempFile.delete()
                return@withContext ApkDownloadResult.Error("Liên kết mã kiểm tra SHA-256 không an toàn.")
            }
            if (enforceHostAllowlist && !isAllowedUpdateUrl(expectedShaUrl)) {
                tempFile.delete()
                return@withContext ApkDownloadResult.Error("Liên kết mã kiểm tra SHA-256 không thuộc máy chủ GitHub tin cậy.")
            }
            val shaResp = httpClient.getText(
                expectedShaUrl,
                mapOf("User-Agent" to "XachAndGo-Android")
            )
            val expectedHex = if (shaResp.code in 200..299) {
                parseSha256Text(shaResp.body.orEmpty())
            } else {
                null
            }
            if (expectedHex == null) {
                tempFile.delete()
                return@withContext ApkDownloadResult.Error("Không tải được file xác thực SHA-256 của bản cập nhật.")
            }
            if (!actualSha.equals(expectedHex, ignoreCase = true)) {
                tempFile.delete()
                return@withContext ApkDownloadResult.Error(
                    "Lỗi bảo mật: File APK tải về không khớp mã kiểm tra SHA-256."
                )
            }
            verified = true
        }

        val signingCheck = runCatching {
            signingInspector(appContext, tempFile)
        }.getOrDefault(ApkSigningComparison(matches = false))
        if (signingCheck.packageMismatch) {
            tempFile.delete()
            return@withContext ApkDownloadResult.Error(
                "Lỗi bảo mật: File APK tải về không đúng mã gói ứng dụng (${appContext.packageName})."
            )
        }
        if (signingCheck.isDowngrade) {
            tempFile.delete()
            return@withContext ApkDownloadResult.Error(
                "Lỗi bảo mật: Từ chối hạ cấp phiên bản ứng dụng (versionCode ${signingCheck.archiveVersionCode} < ${signingCheck.installedVersionCode})."
            )
        }
        if (!signingCheck.matches) {
            tempFile.delete()
            return@withContext ApkDownloadResult.Error(
                if (!verified) {
                    "Lỗi bảo mật: Bản cập nhật thiếu mã kiểm tra SHA-256 và không xác minh được chữ ký APK."
                } else {
                    "Lỗi bảo mật: Chữ ký APK tải về không khớp với ứng dụng đang cài (hoặc không đọc được thông tin chữ ký)."
                }
            )
        }

        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            val moved = runCatching {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }.isSuccess
            if (!moved) {
                tempFile.delete()
                targetFile.delete()
                return@withContext ApkDownloadResult.Error("Không lưu được file APK cập nhật vào bộ nhớ đệm.")
            }
        }
        onProgress(1f)
        ApkDownloadResult.Success(
            apkFile = targetFile,
            sha256Verified = verified,
            sha256Hex = actualSha,
            signatureMatchesInstalled = true,
            installedCertSha256 = signingCheck.installedCertSha256,
            downloadedCertSha256 = signingCheck.downloadedCertSha256
        )
    }

    companion object {
        private val SHA256_REGEX = Regex("\\b([a-fA-F0-9]{64})\\b")
        private val GITHUB_REPO_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
        private val UNSAFE_PATH_CHARS_REGEX = Regex("[^a-zA-Z0-9._-]")
        internal const val MAX_JSON_BYTES = 2 * 1024 * 1024 // 2 MB
        internal const val MAX_APK_BYTES = 100L * 1024L * 1024L // 100 MB
        internal val ALLOWED_UPDATE_HOSTS = setOf(
            "github.com",
            "api.github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "raw.githubusercontent.com"
        )

        internal fun isValidGithubRepo(repo: String): Boolean {
            val clean = repo.trim().trim('/')
            if (!GITHUB_REPO_REGEX.matches(clean)) return false
            val segments = clean.split("/")
            return segments.size == 2 && segments.none { it == "." || it == ".." || it.isBlank() }
        }

        internal fun sanitizePathSegment(raw: String, fallback: String): String {
            var cleaned = raw.trim().replace(UNSAFE_PATH_CHARS_REGEX, "_")
            while (cleaned.contains("..")) {
                cleaned = cleaned.replace("..", "_")
            }
            cleaned = cleaned.trimStart('.')
            return cleaned.ifBlank { fallback }
        }

        internal fun resolveUpdateFile(updatesDir: File, fileName: String): File? {
            if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) {
                return null
            }
            return runCatching {
                val baseCanonical = updatesDir.canonicalPath + File.separator
                val target = File(updatesDir, fileName)
                val targetCanonical = target.canonicalPath
                if (targetCanonical.startsWith(baseCanonical)) target else null
            }.getOrNull()
        }

        internal fun isHttpsUrl(urlString: String): Boolean = runCatching {
            val uri = URI(urlString.trim())
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null
        }.getOrDefault(false)

        internal fun isAllowedUpdateUrl(
            urlString: String,
            allowedHosts: Set<String> = ALLOWED_UPDATE_HOSTS,
            expectedRepo: String = BuildConfig.GITHUB_REPO
        ): Boolean = runCatching {
            val uri = URI(urlString.trim())
            val host = uri.host?.lowercase(Locale.ROOT) ?: return@runCatching false
            if (!uri.scheme.equals("https", ignoreCase = true) || uri.userInfo != null || host !in allowedHosts) {
                return@runCatching false
            }
            val cleanRepo = expectedRepo.trim().trim('/')
            if (!isValidGithubRepo(cleanRepo)) return@runCatching true
            val normalizedPath = uri.normalize().path.orEmpty().lowercase(Locale.ROOT)
            val repoLower = cleanRepo.lowercase(Locale.ROOT)
            when (host) {
                "github.com", "raw.githubusercontent.com" ->
                    normalizedPath.startsWith("/$repoLower/")
                "api.github.com" ->
                    normalizedPath.startsWith("/repos/$repoLower/")
                else -> true // CDN hosts (objects.githubusercontent.com, release-assets.githubusercontent.com)
            }
        }.getOrDefault(false)

        private fun pruneStaleUpdates(updatesDir: File, keepFileName: String) {
            runCatching {
                updatesDir.listFiles()?.forEach { file ->
                    if (file.isFile && file.name != keepFileName) {
                        file.delete()
                    }
                }
            }
        }

        internal fun parseLatestManifestJson(
            rawJson: String,
            enforceHostAllowlist: Boolean = false
        ): AppReleaseInfo? {
            val obj = JSONObject(rawJson)
            val rawTag = obj.optString("versionTag").trim()
            val rawName = obj.optString("versionName").trim()
            val versionTag = rawTag.ifBlank { rawName }
            if (versionTag.isBlank()) return null
            val versionName = rawName.ifBlank { normalizeVersionDisplay(versionTag) }
            val apkDownloadUrl = obj.optString("apkDownloadUrl").trim()
            if (apkDownloadUrl.isBlank() || !isHttpsUrl(apkDownloadUrl)) return null
            if (enforceHostAllowlist && !isAllowedUpdateUrl(apkDownloadUrl)) return null
            val apkFileName = obj.optString("apkFileName").trim().ifBlank { "XachAndGo.apk" }
            val apkSizeBytes = obj.optLong("apkSizeBytes", 0L).coerceAtLeast(0L)
            val title = obj.optString("title").trim().ifBlank { "Xach & Go $versionName" }
            val releaseNotes = obj.optString("releaseNotes").trim()
            val htmlUrl = obj.optString("htmlUrl").trim()
            val sha256Url = if (obj.isNull("sha256Url")) {
                null
            } else {
                obj.optString("sha256Url").trim().ifBlank { null }
            }
            if (enforceHostAllowlist && sha256Url != null && !isAllowedUpdateUrl(sha256Url)) return null
            val publishedAt = obj.optString("publishedAt").trim()
            return AppReleaseInfo(
                versionTag = versionTag,
                versionName = versionName,
                title = title,
                releaseNotes = releaseNotes,
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkDownloadUrl,
                apkFileName = apkFileName,
                apkSizeBytes = apkSizeBytes,
                sha256Url = sha256Url,
                publishedAt = publishedAt
            )
        }

        internal fun parseLatestRelease(
            rawJson: String,
            enforceHostAllowlist: Boolean = false
        ): AppReleaseInfo? {
            val obj = JSONObject(rawJson)
            if (obj.optBoolean("draft", false)) return null
            val tag = obj.optString("tag_name").trim()
            if (tag.isBlank()) return null
            val cleanVersion = normalizeVersionDisplay(tag)
            val title = obj.optString("name").trim().ifBlank { "Xach & Go $cleanVersion" }
            val body = obj.optString("body").trim()
            val htmlUrl = obj.optString("html_url").trim()
            val publishedAt = obj.optString("published_at").trim()

            val assets = obj.optJSONArray("assets") ?: return null
            val apkCandidates = mutableListOf<ApkAssetCandidate>()
            val shaCandidates = mutableListOf<Pair<String, String>>()

            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                val downloadUrl = asset.optString("browser_download_url").trim()
                val size = asset.optLong("size", 0L)
                if (name.isBlank() || downloadUrl.isBlank() || !isHttpsUrl(downloadUrl)) continue
                if (enforceHostAllowlist && !isAllowedUpdateUrl(downloadUrl)) continue

                val lowerName = name.lowercase(Locale.ROOT)
                if (lowerName.endsWith(".apk")) {
                    val isDebug = lowerName.contains("debug")
                    val rank = when {
                        name.equals("XachAndGo.apk", ignoreCase = true) -> 4
                        !isDebug && lowerName.contains("xach") -> 3
                        !isDebug -> 2
                        lowerName.contains("xach") -> 1
                        else -> 0
                    }
                    apkCandidates += ApkAssetCandidate(name, downloadUrl, size, rank)
                } else if (lowerName.endsWith(".sha256")) {
                    shaCandidates += name to downloadUrl
                }
            }

            val chosenApk = apkCandidates.maxByOrNull { it.rank } ?: return null
            val preferredShaName = "${chosenApk.name}.sha256"
            val shaUrl = shaCandidates.firstOrNull { (n, _) -> n.equals(preferredShaName, ignoreCase = true) }?.second
                ?: shaCandidates.firstOrNull { (n, _) -> n.lowercase(Locale.ROOT).contains("apk") }?.second
                ?: shaCandidates.firstOrNull()?.second

            return AppReleaseInfo(
                versionTag = tag,
                versionName = cleanVersion,
                title = title,
                releaseNotes = body,
                htmlUrl = htmlUrl,
                apkDownloadUrl = chosenApk.url,
                apkFileName = chosenApk.name,
                apkSizeBytes = chosenApk.size,
                sha256Url = shaUrl,
                publishedAt = publishedAt
            )
        }

        internal fun normalizeVersionDisplay(raw: String): String {
            val trimmed = raw.trim()
            return when {
                trimmed.startsWith("v") -> trimmed.removePrefix("v")
                trimmed.startsWith("V") -> trimmed.removePrefix("V")
                else -> trimmed
            }
        }

        internal fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
            val remote = parseSemVer(remoteTag) ?: return false
            val local = parseSemVer(currentVersion) ?: return false
            val maxLen = maxOf(remote.numbers.size, local.numbers.size)
            for (i in 0 until maxLen) {
                val r = remote.numbers.getOrElse(i) { 0 }
                val l = local.numbers.getOrElse(i) { 0 }
                if (r != l) return r > l
            }
            // Equal numeric segments: stable > pre-release (e.g., 1.1.0 > 1.1.0-beta.1)
            return when {
                remote.preRelease.isEmpty() && local.preRelease.isNotEmpty() -> true
                remote.preRelease.isNotEmpty() && local.preRelease.isEmpty() -> false
                remote.preRelease.isNotEmpty() && local.preRelease.isNotEmpty() ->
                    comparePreRelease(remote.preRelease, local.preRelease) > 0
                else -> false
            }
        }

        /**
         * SemVer 2.0.0 §11.4 pre-release identifier comparison.
         * Numeric identifiers compare numerically (`beta.2 < beta.10`); numeric < non-numeric;
         * longer dot-separated identifier lists have higher precedence when shared prefixes match.
         */
        internal fun comparePreRelease(remote: String, local: String): Int {
            val rParts = remote.split(".")
            val lParts = local.split(".")
            val common = minOf(rParts.size, lParts.size)
            for (i in 0 until common) {
                val rId = rParts[i]
                val lId = lParts[i]
                if (rId == lId) continue
                val rNum = rId.isNotEmpty() && rId.all { it.isDigit() }
                val lNum = lId.isNotEmpty() && lId.all { it.isDigit() }
                val cmp = when {
                    rNum && lNum -> {
                        val rNorm = rId.trimStart('0').ifEmpty { "0" }
                        val lNorm = lId.trimStart('0').ifEmpty { "0" }
                        if (rNorm.length != lNorm.length) rNorm.length.compareTo(lNorm.length)
                        else rNorm.compareTo(lNorm)
                    }
                    rNum && !lNum -> -1
                    !rNum && lNum -> 1
                    else -> rId.compareTo(lId, ignoreCase = false)
                }
                if (cmp != 0) return cmp
            }
            return rParts.size.compareTo(lParts.size)
        }

        private data class ParsedSemVer(val numbers: List<Int>, val preRelease: String)

        private data class ApkAssetCandidate(val name: String, val url: String, val size: Long, val rank: Int)

        private fun parseSemVer(raw: String): ParsedSemVer? {
            val cleaned = normalizeVersionDisplay(raw).substringBefore("+")
            if (cleaned.isBlank()) return null
            val parts = cleaned.split("-", limit = 2)
            val core = parts[0]
            val suffix = parts.getOrNull(1).orEmpty().trim()
            // Treat "-lean" packaging suffix as a stable build label rather than an unstable pre-release
            val preRelease = if (suffix.equals("lean", ignoreCase = true)) "" else suffix
            val nums = core.split(".").map { segment ->
                segment.toIntOrNull() ?: return null
            }
            if (nums.isEmpty()) return null
            return ParsedSemVer(nums, preRelease)
        }

        internal fun parseSha256Text(raw: String): String? =
            SHA256_REGEX.find(raw.trim())?.groupValues?.getOrNull(1)?.lowercase(Locale.US)

        internal fun sha256OfFile(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(8192)
            file.inputStream().use { input ->
                var read = input.read(buf)
                while (read > 0) {
                    md.update(buf, 0, read)
                    read = input.read(buf)
                }
            }
            return md.digest().joinToString("") { "%02x".format(Locale.US, it) }
        }

        internal data class ApkSigningComparison(
            val matches: Boolean,
            val packageMismatch: Boolean = false,
            val isDowngrade: Boolean = false,
            val installedVersionCode: Long? = null,
            val archiveVersionCode: Long? = null,
            val installedCertSha256: String? = null,
            val downloadedCertSha256: String? = null
        )

        internal fun compareSigningDigests(
            installedPackage: String,
            archivePackage: String?,
            installedDigests: Set<String>,
            archiveDigests: Set<String>,
            installedVersionCode: Long? = null,
            archiveVersionCode: Long? = null
        ): ApkSigningComparison {
            if (archivePackage.isNullOrBlank() || archivePackage != installedPackage) {
                return ApkSigningComparison(
                    matches = false,
                    packageMismatch = true,
                    installedVersionCode = installedVersionCode,
                    archiveVersionCode = archiveVersionCode,
                    installedCertSha256 = installedDigests.firstOrNull(),
                    downloadedCertSha256 = archiveDigests.firstOrNull()
                )
            }
            val isDowngrade = installedVersionCode != null &&
                archiveVersionCode != null &&
                archiveVersionCode < installedVersionCode
            if (isDowngrade) {
                return ApkSigningComparison(
                    matches = false,
                    isDowngrade = true,
                    installedVersionCode = installedVersionCode,
                    archiveVersionCode = archiveVersionCode,
                    installedCertSha256 = installedDigests.firstOrNull(),
                    downloadedCertSha256 = archiveDigests.firstOrNull()
                )
            }
            // Fail-closed: if either digest set is missing, signature cannot be verified.
            if (installedDigests.isEmpty() || archiveDigests.isEmpty()) {
                return ApkSigningComparison(
                    matches = false,
                    installedVersionCode = installedVersionCode,
                    archiveVersionCode = archiveVersionCode,
                    installedCertSha256 = installedDigests.firstOrNull(),
                    downloadedCertSha256 = archiveDigests.firstOrNull()
                )
            }
            val matches = installedDigests.intersect(archiveDigests).isNotEmpty()
            return ApkSigningComparison(
                matches = matches,
                installedVersionCode = installedVersionCode,
                archiveVersionCode = archiveVersionCode,
                installedCertSha256 = installedDigests.firstOrNull(),
                downloadedCertSha256 = archiveDigests.firstOrNull()
            )
        }

        internal fun inspectInstalledAndArchiveSigning(context: Context, apkFile: File): ApkSigningComparison {
            val pm = context.packageManager
            val installedInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            val installedVersionCode = installedInfo?.longVersionCode
            val installedDigests = extractSigningSha256Digests(installedInfo?.signingInfo)
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            } ?: return ApkSigningComparison(
                matches = false,
                installedVersionCode = installedVersionCode,
                installedCertSha256 = installedDigests.firstOrNull()
            )
            val archiveVersionCode = archiveInfo.longVersionCode
            val archiveDigests = extractSigningSha256Digests(archiveInfo.signingInfo)
            return compareSigningDigests(
                installedPackage = context.packageName,
                archivePackage = archiveInfo.packageName,
                installedDigests = installedDigests,
                archiveDigests = archiveDigests,
                installedVersionCode = installedVersionCode,
                archiveVersionCode = archiveVersionCode
            )
        }

        internal fun selectSigningCertificates(
            hasMultipleSigners: Boolean,
            apkContentsSigners: Array<android.content.pm.Signature>?,
            signingCertificateHistory: Array<android.content.pm.Signature>?
        ): Array<android.content.pm.Signature>? = if (hasMultipleSigners) {
            apkContentsSigners
        } else {
            signingCertificateHistory?.takeIf { it.isNotEmpty() } ?: apkContentsSigners
        }

        internal fun extractSigningSha256Digests(signingInfo: SigningInfo?): Set<String> {
            if (signingInfo == null) return emptySet()
            val signers = selectSigningCertificates(
                hasMultipleSigners = signingInfo.hasMultipleSigners(),
                apkContentsSigners = signingInfo.apkContentsSigners,
                signingCertificateHistory = signingInfo.signingCertificateHistory
            ) ?: return emptySet()
            if (signers.isEmpty()) return emptySet()
            val md = MessageDigest.getInstance("SHA-256")
            return signers.map { sig ->
                md.reset()
                md.digest(sig.toByteArray()).joinToString("") { "%02x".format(Locale.US, it) }
            }.toSet()
        }

        fun formatSizeMb(bytes: Long): String {
            if (bytes <= 0L) return ""
            val mb = bytes / (1024.0 * 1024.0)
            return String.format(Locale.US, "%.1f MB", mb)
        }
    }
}

private object DefaultUpdateHttpClient : UpdateHttpClient {
    private const val MAX_REDIRECTS = 5

    override fun getText(urlString: String, headers: Map<String, String>): HttpTextResponse = runCatching {
        var currentUrl = urlString
        for (hop in 0..MAX_REDIRECTS) {
            if (!GitHubUpdateChecker.isAllowedUpdateUrl(currentUrl)) {
                return@runCatching HttpTextResponse(
                    code = -1,
                    errorMessage = "Liên kết không hợp lệ hoặc không thuộc máy chủ GitHub tin cậy."
                )
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
                instanceFollowRedirects = false
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim()
                        ?: return@runCatching HttpTextResponse(code = code, errorMessage = "Chuyển hướng HTTP thiếu đích.")
                    val nextUrl = URL(URL(currentUrl), location).toString()
                    if (hop == MAX_REDIRECTS) {
                        return@runCatching HttpTextResponse(code = -1, errorMessage = "Quá nhiều lần chuyển hướng HTTP.")
                    }
                    currentUrl = nextUrl
                    continue
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.let { readBoundedUtf8(it, GitHubUpdateChecker.MAX_JSON_BYTES) }
                return@runCatching HttpTextResponse(code = code, body = body)
            } finally {
                conn.disconnect()
            }
        }
        HttpTextResponse(code = -1, errorMessage = "Quá nhiều lần chuyển hướng HTTP.")
    }.getOrElse { e ->
        HttpTextResponse(code = -1, errorMessage = e.message ?: "Lỗi kết nối mạng")
    }

    override fun downloadToFile(
        urlString: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Boolean = downloadToFileResult(urlString, destFile, onProgress).success

    override fun downloadToFileResult(
        urlString: String,
        destFile: File,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): HttpDownloadResponse = runCatching {
        var currentUrl = urlString
        for (hop in 0..MAX_REDIRECTS) {
            if (!GitHubUpdateChecker.isAllowedUpdateUrl(currentUrl)) {
                return@runCatching HttpDownloadResponse(
                    success = false,
                    errorMessage = "Liên kết tải không thuộc máy chủ GitHub tin cậy."
                )
            }
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 20000
                requestMethod = "GET"
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "XachAndGo-Android")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")?.trim()
                        ?: return@runCatching HttpDownloadResponse(false, "Chuyển hướng tải HTTP thiếu đích.")
                    val nextUrl = URL(URL(currentUrl), location).toString()
                    if (hop == MAX_REDIRECTS) {
                        return@runCatching HttpDownloadResponse(false, "Quá nhiều lần chuyển hướng khi tải APK.")
                    }
                    currentUrl = nextUrl
                    continue
                }
                if (code !in 200..299) {
                    return@runCatching HttpDownloadResponse(false, "HTTP $code")
                }
                val total = conn.contentLengthLong
                if (total > GitHubUpdateChecker.MAX_APK_BYTES) {
                    return@runCatching HttpDownloadResponse(false, "Kích thước APK vượt giới hạn an toàn (100 MB).")
                }
                destFile.parentFile?.mkdirs()
                conn.inputStream.use { input ->
                    FileOutputStream(destFile).use { output ->
                        val buffer = ByteArray(8192)
                        var bytesReadTotal = 0L
                        var read = input.read(buffer)
                        while (read >= 0) {
                            if (read > 0) {
                                bytesReadTotal += read
                                if (bytesReadTotal > GitHubUpdateChecker.MAX_APK_BYTES) {
                                    return@runCatching HttpDownloadResponse(
                                        false,
                                        "Kích thước APK vượt giới hạn an toàn (100 MB)."
                                    )
                                }
                                output.write(buffer, 0, read)
                                onProgress(bytesReadTotal, total)
                            }
                            read = input.read(buffer)
                        }
                        output.flush()
                    }
                }
                return@runCatching HttpDownloadResponse(success = true)
            } finally {
                conn.disconnect()
            }
        }
        HttpDownloadResponse(false, "Quá nhiều lần chuyển hướng khi tải APK.")
    }.getOrElse { e ->
        HttpDownloadResponse(false, e.message ?: "Lỗi kết nối mạng")
    }

    private fun readBoundedUtf8(input: InputStream, maxBytes: Int): String? {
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
