package vn.xachandgo.adb.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppUpdateCheckerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, "updates").deleteRecursively()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `isNewerVersion compares semantic versions accurately across tags and suffixes`() {
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.0.0", "1.0.0-lean"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.1.0", "1.1.0"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.0.9", "1.1.0"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.1.0-beta.1", "1.1.0"))

        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.1.0", "1.0.0-lean"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.0.10", "1.0.2"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v2.0.0", "1.9.9"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.1.0", "1.1.0-beta.1"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.1.1", "1.1"))

        assertFalse(GitHubUpdateChecker.isNewerVersion("invalid-tag", "1.1.0"))
    }

    @Test
    fun `parseLatestRelease selects XachAndGo apk, sha256 asset, and ignores drafts`() {
        val draftJson = """{"draft": true, "tag_name": "v2.0.0", "assets": []}"""
        assertNull(GitHubUpdateChecker.parseLatestRelease(draftJson))

        val noApkJson = """
            {
              "draft": false,
              "tag_name": "v1.2.0",
              "assets": [{"name": "notes.txt", "browser_download_url": "https://example.test/notes.txt"}]
            }
        """.trimIndent()
        assertNull(GitHubUpdateChecker.parseLatestRelease(noApkJson))

        val validJson = """
            {
              "draft": false,
              "tag_name": "v1.2.0",
              "name": "Xach & Go v1.2.0",
              "body": "Fix bug & new minimalist theme",
              "html_url": "https://github.com/Tiendat99/XachAndGo/releases/tag/v1.2.0",
              "assets": [
                {"name": "debug.apk", "browser_download_url": "https://example.test/debug.apk", "size": 1000},
                {"name": "XachAndGo.apk", "browser_download_url": "https://example.test/XachAndGo.apk", "size": 5242880},
                {"name": "XachAndGo.apk.sha256", "browser_download_url": "https://example.test/XachAndGo.apk.sha256", "size": 80}
              ]
            }
        """.trimIndent()

        val parsed = GitHubUpdateChecker.parseLatestRelease(validJson)
        assertNotNull(parsed)
        assertEquals("v1.2.0", parsed!!.versionTag)
        assertEquals("1.2.0", parsed.versionName)
        assertEquals("https://example.test/XachAndGo.apk", parsed.apkDownloadUrl)
        assertEquals("https://example.test/XachAndGo.apk.sha256", parsed.sha256Url)
        assertEquals(5242880L, parsed.apkSizeBytes)
    }

    @Test
    fun `checkForUpdate handles available, up-to-date, 404, 403 rate limit, and network failures`() = runBlocking {
        val releaseJson = """
            {
              "draft": false,
              "tag_name": "v1.5.0",
              "name": "v1.5.0",
              "body": "Release notes",
              "html_url": "https://github.com/Tiendat99/XachAndGo/releases/tag/v1.5.0",
              "assets": [
                {"name": "XachAndGo.apk", "browser_download_url": "https://github.com/Tiendat99/XachAndGo/releases/download/v1.5.0/XachAndGo.apk", "size": 1024}
              ]
            }
        """.trimIndent()

        val checkerAvailable = GitHubUpdateChecker(context, FakeUpdateHttpClient(HttpTextResponse(200, releaseJson)))
        val availRes = checkerAvailable.checkForUpdate("1.1.0", "Tiendat99/XachAndGo")
        assertTrue(availRes is UpdateCheckResult.UpdateAvailable)

        val upToDateRes = checkerAvailable.checkForUpdate("1.5.0", "Tiendat99/XachAndGo")
        assertTrue(upToDateRes is UpdateCheckResult.UpToDate)

        val notFound = GitHubUpdateChecker(context, FakeUpdateHttpClient(HttpTextResponse(404)))
            .checkForUpdate("1.1.0", "Tiendat99/XachAndGo")
        assertTrue(notFound is UpdateCheckResult.Error && notFound.isNotFound)

        val rateLimited = GitHubUpdateChecker(context, FakeUpdateHttpClient(HttpTextResponse(403)))
            .checkForUpdate("1.1.0", "Tiendat99/XachAndGo")
        assertTrue(rateLimited is UpdateCheckResult.Error && rateLimited.isRateLimited)

        val offline = GitHubUpdateChecker(context, FakeUpdateHttpClient(HttpTextResponse(-1, errorMessage = "No internet")))
            .checkForUpdate("1.1.0", "Tiendat99/XachAndGo")
        assertTrue(offline is UpdateCheckResult.Error && !offline.isNotFound)

        val invalidRepo = checkerAvailable.checkForUpdate("1.1.0", "badrepo")
        assertTrue(invalidRepo is UpdateCheckResult.Error)
    }

    @Test
    fun `downloadAndVerifyApk validates HTTPS, verifies SHA-256, and deletes tampered files fail-closed`() = runBlocking {
        val apkBytes = "FAKE-APK-BINARY-CONTENT".toByteArray()
        val goodSha = sha256(apkBytes)

        val insecureRelease = AppReleaseInfo(
            versionTag = "v1.2.0",
            versionName = "1.2.0",
            title = "v1.2.0",
            releaseNotes = "",
            htmlUrl = "",
            apkDownloadUrl = "http://insecure.example/XachAndGo.apk",
            apkFileName = "XachAndGo.apk",
            apkSizeBytes = apkBytes.size.toLong()
        )
        val checker = GitHubUpdateChecker(
            context,
            FakeUpdateHttpClient(
                textResponse = HttpTextResponse(200, "$goodSha  XachAndGo.apk\n"),
                downloadBytes = apkBytes
            ),
            signingInspector = { _, _ ->
                GitHubUpdateChecker.Companion.ApkSigningComparison(
                    matches = true,
                    installedVersionCode = 12L,
                    archiveVersionCode = 13L,
                    installedCertSha256 = "certa",
                    downloadedCertSha256 = "certa"
                )
            }
        )
        assertTrue(checker.downloadAndVerifyApk(insecureRelease) is ApkDownloadResult.Error)

        val validRelease = insecureRelease.copy(
            apkDownloadUrl = "https://github.com/Tiendat99/XachAndGo/releases/download/v1.2.0/XachAndGo.apk",
            sha256Url = "https://github.com/Tiendat99/XachAndGo/releases/download/v1.2.0/XachAndGo.apk.sha256"
        )
        val ok = checker.downloadAndVerifyApk(validRelease)
        assertTrue(ok is ApkDownloadResult.Success)
        val success = ok as ApkDownloadResult.Success
        assertTrue(success.sha256Verified)
        assertEquals(goodSha, success.sha256Hex)
        assertTrue(success.apkFile.exists())

        val badShaChecker = GitHubUpdateChecker(
            context,
            FakeUpdateHttpClient(
                textResponse = HttpTextResponse(200, "0000000000000000000000000000000000000000000000000000000000000000  XachAndGo.apk"),
                downloadBytes = apkBytes
            )
        )
        val tamperedRes = badShaChecker.downloadAndVerifyApk(validRelease)
        assertTrue(tamperedRes is ApkDownloadResult.Error)
        assertTrue((tamperedRes as ApkDownloadResult.Error).message.contains("SHA-256"))
    }

    @Test
    fun `compareSigningDigests detects matching, rotated, mismatched, and wrong-package APKs`() {
        val matching = GitHubUpdateChecker.compareSigningDigests(
            installedPackage = "vn.xachandgo.adb",
            archivePackage = "vn.xachandgo.adb",
            installedDigests = setOf("8ea9beec"),
            archiveDigests = setOf("8ea9beec")
        )
        assertTrue(matching.matches)
        assertFalse(matching.packageMismatch)

        val rotatedHistory = GitHubUpdateChecker.compareSigningDigests(
            installedPackage = "vn.xachandgo.adb",
            archivePackage = "vn.xachandgo.adb",
            installedDigests = setOf("oldcert11", "newcert22"),
            archiveDigests = setOf("newcert22")
        )
        assertTrue(rotatedHistory.matches)

        val mismatchedCert = GitHubUpdateChecker.compareSigningDigests(
            installedPackage = "vn.xachandgo.adb",
            archivePackage = "vn.xachandgo.adb",
            installedDigests = setOf("c73c55b58b2f"),
            archiveDigests = setOf("8ea9beec6870")
        )
        assertFalse(mismatchedCert.matches)
        assertFalse(mismatchedCert.packageMismatch)
        assertEquals("c73c55b58b2f", mismatchedCert.installedCertSha256)
        assertEquals("8ea9beec6870", mismatchedCert.downloadedCertSha256)

        val wrongPackage = GitHubUpdateChecker.compareSigningDigests(
            installedPackage = "vn.xachandgo.adb",
            archivePackage = "com.evil.spoof",
            installedDigests = setOf("8ea9beec"),
            archiveDigests = setOf("8ea9beec")
        )
        assertFalse(wrongPackage.matches)
        assertTrue(wrongPackage.packageMismatch)

        val unavailableArchiveCerts = GitHubUpdateChecker.compareSigningDigests(
            installedPackage = "vn.xachandgo.adb",
            archivePackage = "vn.xachandgo.adb",
            installedDigests = setOf("8ea9beec"),
            archiveDigests = emptySet()
        )
        assertFalse(unavailableArchiveCerts.matches)
    }

    @Test
    fun `isNewerVersion follows SemVer 2_0_0 pre-release rules and single-strips v prefix`() {
        assertEquals("v1.0.0", GitHubUpdateChecker.normalizeVersionDisplay("vv1.0.0"))
        assertEquals("1.2.3", GitHubUpdateChecker.normalizeVersionDisplay("V1.2.3"))

        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.1.0-beta.10", "1.1.0-beta.2"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.1.0-beta.2", "1.1.0-beta.10"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.1.0-alpha.1", "1.1.0-alpha"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.1.0-rc.1", "1.1.0-beta.10"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.1.0-alpha.beta", "1.1.0-alpha.1"))
    }

    @Test
    fun `parseLatestRelease ranks XachAndGo apk over generic and debug apks and pairs matching sha256`() {
        val json = """
            {
              "draft": false,
              "tag_name": "v2.0.0",
              "assets": [
                {"name": "XachAndGo-debug.apk.sha256", "browser_download_url": "https://example.test/XachAndGo-debug.apk.sha256", "size": 70},
                {"name": "XachAndGo.apk.sha256", "browser_download_url": "https://example.test/XachAndGo.apk.sha256", "size": 70},
                {"name": "XachAndGo.apk", "browser_download_url": "https://example.test/XachAndGo.apk", "size": 1024},
                {"name": "XachAndGo-debug.apk", "browser_download_url": "https://example.test/XachAndGo-debug.apk", "size": 2048},
                {"name": "other-release.apk", "browser_download_url": "https://example.test/other-release.apk", "size": 1500}
              ]
            }
        """.trimIndent()
        val parsed = GitHubUpdateChecker.parseLatestRelease(json)
        assertNotNull(parsed)
        assertEquals("XachAndGo.apk", parsed!!.apkFileName)
        assertEquals("https://example.test/XachAndGo.apk.sha256", parsed.sha256Url)
    }

    @Test
    fun `downloadAndVerifyApk sanitizes versionName, prunes stale APKs, rejects invalid repo and unverified unsigned APK`() = runBlocking {
        val apkBytes = "FAKE-APK-BYTES".toByteArray()
        val goodSha = sha256(apkBytes)
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val staleFile = File(updatesDir, "old-1.0.0.apk").apply { writeText("stale") }

        val matchingInspector: (android.content.Context, File) -> GitHubUpdateChecker.Companion.ApkSigningComparison = { _, _ ->
            GitHubUpdateChecker.Companion.ApkSigningComparison(
                matches = true,
                installedVersionCode = 12L,
                archiveVersionCode = 13L,
                installedCertSha256 = "certa",
                downloadedCertSha256 = "certa"
            )
        }
        val checker = GitHubUpdateChecker(
            context,
            FakeUpdateHttpClient(
                textResponse = HttpTextResponse(200, "$goodSha  XachAndGo.apk\n"),
                downloadBytes = apkBytes
            ),
            signingInspector = matchingInspector
        )

        assertTrue(checker.checkForUpdate("1.0.0", "../evil") is UpdateCheckResult.Error)
        assertTrue(checker.checkForUpdate("1.0.0", "owner/repo/extra") is UpdateCheckResult.Error)
        assertTrue(checker.checkForUpdate("1.0.0", "owner/..") is UpdateCheckResult.Error)
        assertNull(GitHubUpdateChecker.resolveUpdateFile(updatesDir, "../escape.apk"))

        val traversalRelease = AppReleaseInfo(
            versionTag = "v1.2.3",
            versionName = "../../1.2.3",
            title = "Traversal",
            releaseNotes = "",
            htmlUrl = "",
            apkDownloadUrl = "https://github.com/Tiendat99/XachAndGo/releases/download/v1.2.3/XachAndGo.apk",
            apkFileName = "../XachAndGo.apk",
            apkSizeBytes = apkBytes.size.toLong(),
            sha256Url = "https://github.com/Tiendat99/XachAndGo/releases/download/v1.2.3/XachAndGo.apk.sha256"
        )
        val sanitizedOk = checker.downloadAndVerifyApk(traversalRelease)
        assertTrue(sanitizedOk is ApkDownloadResult.Success)
        val savedFile = (sanitizedOk as ApkDownloadResult.Success).apkFile
        assertTrue(savedFile.canonicalPath.startsWith(updatesDir.canonicalPath + File.separator))
        assertFalse(staleFile.exists())

        // Even when SHA-256 matches, a signing mismatch must fail closed and never land in updates/.
        val mismatchChecker = GitHubUpdateChecker(
            context = context,
            httpClient = FakeUpdateHttpClient(
                textResponse = HttpTextResponse(200, "$goodSha  XachAndGo.apk\n"),
                downloadBytes = apkBytes
            ),
            signingInspector = { _, _ ->
                GitHubUpdateChecker.Companion.ApkSigningComparison(
                    matches = false,
                    installedCertSha256 = "certa",
                    downloadedCertSha256 = "evilcert"
                )
            }
        )
        val mismatchRes = mismatchChecker.downloadAndVerifyApk(traversalRelease.copy(versionName = "1.2.6"))
        assertTrue(mismatchRes is ApkDownloadResult.Error)
        assertFalse(File(updatesDir, "1.2.6-_XachAndGo.apk").exists())

        val unverifiedRelease = traversalRelease.copy(versionName = "1.2.4", sha256Url = null)
        val unverifiedChecker = GitHubUpdateChecker(
            context,
            FakeUpdateHttpClient(
                textResponse = HttpTextResponse(200, "$goodSha  XachAndGo.apk\n"),
                downloadBytes = apkBytes
            )
        )
        val unverifiedRes = unverifiedChecker.downloadAndVerifyApk(unverifiedRelease)
        assertTrue(unverifiedRes is ApkDownloadResult.Error)

        val progressEvents = mutableListOf<Float>()
        val chattyClient = object : UpdateHttpClient {
            override fun getText(urlString: String, headers: Map<String, String>) =
                HttpTextResponse(200, "$goodSha  XachAndGo.apk\n")

            override fun downloadToFile(
                urlString: String,
                destFile: File,
                onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
            ): Boolean {
                destFile.parentFile?.mkdirs()
                destFile.writeBytes(apkBytes)
                for (i in 0..1000) {
                    onProgress(i.toLong(), 1000L)
                }
                return true
            }
        }
        val throttledRes = GitHubUpdateChecker(
            context,
            chattyClient,
            signingInspector = matchingInspector
        ).downloadAndVerifyApk(
            traversalRelease.copy(versionName = "1.2.5")
        ) { progressEvents += it }
        assertTrue(throttledRes is ApkDownloadResult.Success)
        assertTrue("Expected throttled progress callbacks (<< 1001), got ${progressEvents.size}", progressEvents.size in 50..110)

        val strictHostChecker = GitHubUpdateChecker(
            context = context,
            httpClient = FakeUpdateHttpClient(HttpTextResponse(200, "$goodSha"), apkBytes),
            enforceHostAllowlist = true,
            signingInspector = matchingInspector
        )
        val badHostRes = strictHostChecker.downloadAndVerifyApk(
            traversalRelease.copy(apkDownloadUrl = "https://evil.example/XachAndGo.apk")
        )
        assertTrue(badHostRes is ApkDownloadResult.Error)
        val otherRepoRes = strictHostChecker.downloadAndVerifyApk(
            traversalRelease.copy(apkDownloadUrl = "https://github.com/attacker/fake/releases/download/v1.2.3/XachAndGo.apk")
        )
        assertTrue(otherRepoRes is ApkDownloadResult.Error)
    }

    private class FakeUpdateHttpClient(
        private val textResponse: HttpTextResponse,
        private val downloadBytes: ByteArray? = null
    ) : UpdateHttpClient {
        override fun getText(urlString: String, headers: Map<String, String>): HttpTextResponse = textResponse

        override fun downloadToFile(
            urlString: String,
            destFile: File,
            onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
        ): Boolean {
            val bytes = downloadBytes ?: return false
            destFile.parentFile?.mkdirs()
            destFile.writeBytes(bytes)
            onProgress(bytes.size.toLong(), bytes.size.toLong())
            return true
        }
    }

    @Test
    fun `allows release-assets host, blocks versionCode downgrade, and handles multiple vs rotated signers`() {
        assertTrue(
            GitHubUpdateChecker.isAllowedUpdateUrl(
                "https://release-assets.githubusercontent.com/github-production-release-asset/123/XachAndGo.apk"
            )
        )

        val downgrade = GitHubUpdateChecker.compareSigningDigests(
            installedPackage = "vn.xachandgo.adb",
            archivePackage = "vn.xachandgo.adb",
            installedDigests = setOf("certA"),
            archiveDigests = setOf("certA"),
            installedVersionCode = 12L,
            archiveVersionCode = 11L
        )
        assertFalse(downgrade.matches)
        assertTrue(downgrade.isDowngrade)
        assertEquals(12L, downgrade.installedVersionCode)
        assertEquals(11L, downgrade.archiveVersionCode)

        val sameOrNewer = GitHubUpdateChecker.compareSigningDigests(
            installedPackage = "vn.xachandgo.adb",
            archivePackage = "vn.xachandgo.adb",
            installedDigests = setOf("certA"),
            archiveDigests = setOf("certA"),
            installedVersionCode = 12L,
            archiveVersionCode = 12L
        )
        assertTrue(sameOrNewer.matches)
        assertFalse(sameOrNewer.isDowngrade)

        val upgrade = GitHubUpdateChecker.compareSigningDigests(
            installedPackage = "vn.xachandgo.adb",
            archivePackage = "vn.xachandgo.adb",
            installedDigests = setOf("certA"),
            archiveDigests = setOf("certA"),
            installedVersionCode = 12L,
            archiveVersionCode = 13L
        )
        assertTrue(upgrade.matches)
        assertFalse(upgrade.isDowngrade)

        // Verify selectSigningCertificates uses apkContentsSigners when hasMultipleSigners==true
        // and prefers signingCertificateHistory when hasMultipleSigners==false (with fallback).
        assertTrue(GitHubUpdateChecker.extractSigningSha256Digests(null).isEmpty())
        val sigA = android.content.pm.Signature(byteArrayOf(1, 2, 3, 4))
        val sigB = android.content.pm.Signature(byteArrayOf(5, 6, 7, 8))
        val sigC = android.content.pm.Signature(byteArrayOf(9, 10, 11, 12))

        val multiSelected = GitHubUpdateChecker.selectSigningCertificates(
            hasMultipleSigners = true,
            apkContentsSigners = arrayOf(sigA, sigB),
            signingCertificateHistory = arrayOf(sigC)
        )
        assertEquals(listOf(sigA, sigB), multiSelected?.toList())

        val rotatedSelected = GitHubUpdateChecker.selectSigningCertificates(
            hasMultipleSigners = false,
            apkContentsSigners = arrayOf(sigC),
            signingCertificateHistory = arrayOf(sigA, sigB)
        )
        assertEquals(listOf(sigA, sigB), rotatedSelected?.toList())

        val fallbackSelected = GitHubUpdateChecker.selectSigningCertificates(
            hasMultipleSigners = false,
            apkContentsSigners = arrayOf(sigC),
            signingCertificateHistory = emptyArray()
        )
        assertEquals(listOf(sigC), fallbackSelected?.toList())
    }

    @Test
    fun `checkForUpdate prefers static latest json and falls back to GitHub API on 404 or invalid manifest`() = runBlocking {
        val manifestJson = """
            {
              "versionTag": "v3.2.0",
              "versionName": "3.2.0",
              "title": "Xach & Go v3.2.0",
              "releaseNotes": "Static manifest update",
              "htmlUrl": "https://github.com/Tiendat99/XachAndGo/releases/tag/v3.2.0",
              "apkDownloadUrl": "https://github.com/Tiendat99/XachAndGo/releases/download/v3.2.0/XachAndGo.apk",
              "apkFileName": "XachAndGo.apk",
              "apkSizeBytes": 12345678,
              "sha256Url": "https://github.com/Tiendat99/XachAndGo/releases/download/v3.2.0/XachAndGo.apk.sha256",
              "publishedAt": "2026-12-29T00:00:00Z"
            }
        """.trimIndent()
        val parsedManifest = GitHubUpdateChecker.parseLatestManifestJson(manifestJson)
        assertNotNull(parsedManifest)
        assertEquals("v3.2.0", parsedManifest!!.versionTag)
        assertEquals("3.2.0", parsedManifest.versionName)
        assertEquals(12345678L, parsedManifest.apkSizeBytes)
        assertEquals("https://github.com/Tiendat99/XachAndGo/releases/download/v3.2.0/XachAndGo.apk.sha256", parsedManifest.sha256Url)

        val nullShaManifest = """
            {
              "versionTag": "v3.2.0",
              "apkDownloadUrl": "https://github.com/Tiendat99/XachAndGo/releases/download/v3.2.0/XachAndGo.apk",
              "sha256Url": null
            }
        """.trimIndent()
        assertNull(GitHubUpdateChecker.parseLatestManifestJson(nullShaManifest)?.sha256Url)
        assertNull(
            GitHubUpdateChecker.parseLatestManifestJson(
                """{"versionTag":"v3.2.0","apkDownloadUrl":"http://insecure.example/a.apk"}"""
            )
        )

        val manifestRequestedUrls = mutableListOf<String>()
        val manifestHitChecker = GitHubUpdateChecker(
            context,
            object : UpdateHttpClient {
                override fun getText(urlString: String, headers: Map<String, String>): HttpTextResponse {
                    manifestRequestedUrls += urlString
                    return if (urlString.endsWith("/latest.json")) {
                        HttpTextResponse(200, manifestJson)
                    } else {
                        error("Must not hit GitHub API when static latest.json succeeds")
                    }
                }

                override fun downloadToFile(
                    urlString: String,
                    destFile: File,
                    onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
                ) = false
            }
        )
        val manifestHit = manifestHitChecker.checkForUpdate("3.0.0", "Tiendat99/XachAndGo")
        assertTrue(manifestHit is UpdateCheckResult.UpdateAvailable)
        assertEquals("3.2.0", (manifestHit as UpdateCheckResult.UpdateAvailable).release.versionName)
        assertEquals(listOf("https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/latest.json"), manifestRequestedUrls)

        val apiReleaseJson = """
            {
              "draft": false,
              "tag_name": "v3.1.0",
              "name": "v3.1.0",
              "body": "API fallback",
              "html_url": "https://github.com/Tiendat99/XachAndGo/releases/tag/v3.1.0",
              "assets": [
                {"name": "XachAndGo.apk", "browser_download_url": "https://github.com/Tiendat99/XachAndGo/releases/download/v3.1.0/XachAndGo.apk", "size": 1024}
              ]
            }
        """.trimIndent()
        val fallbackUrls = mutableListOf<String>()
        val fallbackChecker = GitHubUpdateChecker(
            context,
            object : UpdateHttpClient {
                override fun getText(urlString: String, headers: Map<String, String>): HttpTextResponse {
                    fallbackUrls += urlString
                    return when {
                        urlString.endsWith("/latest.json") -> HttpTextResponse(404)
                        urlString.contains("api.github.com") -> HttpTextResponse(200, apiReleaseJson)
                        else -> HttpTextResponse(500)
                    }
                }

                override fun downloadToFile(
                    urlString: String,
                    destFile: File,
                    onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
                ) = false
            }
        )
        val fallbackRes = fallbackChecker.checkForUpdate("3.0.0", "Tiendat99/XachAndGo")
        assertTrue(fallbackRes is UpdateCheckResult.UpdateAvailable)
        assertEquals("3.1.0", (fallbackRes as UpdateCheckResult.UpdateAvailable).release.versionName)
        assertEquals(
            listOf(
                "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/latest.json",
                "https://api.github.com/repos/Tiendat99/XachAndGo/releases/latest"
            ),
            fallbackUrls
        )
    }

    @Test
    fun `parseLatestManifestJson enforces host allowlist for apkDownloadUrl and sha256Url when enabled`() = runBlocking {
        val untrustedApk = """
            {
              "versionTag": "v3.2.0",
              "apkDownloadUrl": "https://evil.example/XachAndGo.apk",
              "sha256Url": "https://github.com/Tiendat99/XachAndGo/releases/download/v3.2.0/XachAndGo.apk.sha256"
            }
        """.trimIndent()
        val untrustedSha = """
            {
              "versionTag": "v3.2.0",
              "apkDownloadUrl": "https://github.com/Tiendat99/XachAndGo/releases/download/v3.2.0/XachAndGo.apk",
              "sha256Url": "https://evil.example/XachAndGo.apk.sha256"
            }
        """.trimIndent()
        val trustedBoth = """
            {
              "versionTag": "v3.2.0",
              "apkDownloadUrl": "https://release-assets.githubusercontent.com/123/XachAndGo.apk",
              "sha256Url": "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/XachAndGo.apk.sha256"
            }
        """.trimIndent()

        // Backward-compatible default (enforceHostAllowlist = false) allows custom HTTPS hosts
        assertNotNull(GitHubUpdateChecker.parseLatestManifestJson(untrustedApk))
        assertNotNull(GitHubUpdateChecker.parseLatestManifestJson(untrustedSha))

        // Strict mode rejects untrusted apkDownloadUrl and untrusted sha256Url at parse time
        assertNull(GitHubUpdateChecker.parseLatestManifestJson(untrustedApk, enforceHostAllowlist = true))
        assertNull(GitHubUpdateChecker.parseLatestManifestJson(untrustedSha, enforceHostAllowlist = true))
        assertNotNull(GitHubUpdateChecker.parseLatestManifestJson(trustedBoth, enforceHostAllowlist = true))

        // End-to-end checkForUpdate with enforceHostAllowlist = true skips untrusted latest.json and falls back
        val requested = mutableListOf<String>()
        val strictChecker = GitHubUpdateChecker(
            context = context,
            httpClient = object : UpdateHttpClient {
                override fun getText(urlString: String, headers: Map<String, String>): HttpTextResponse {
                    requested += urlString
                    return when {
                        urlString.endsWith("/latest.json") -> HttpTextResponse(200, untrustedSha)
                        urlString.contains("api.github.com") -> HttpTextResponse(404)
                        else -> HttpTextResponse(500)
                    }
                }

                override fun downloadToFile(
                    urlString: String,
                    destFile: File,
                    onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
                ) = false
            },
            enforceHostAllowlist = true
        )
        val res = strictChecker.checkForUpdate("3.0.0", "Tiendat99/XachAndGo")
        assertTrue(res is UpdateCheckResult.Error && res.isNotFound)
        assertEquals(
            listOf(
                "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/latest.json",
                "https://api.github.com/repos/Tiendat99/XachAndGo/releases/latest"
            ),
            requested
        )
    }
}
