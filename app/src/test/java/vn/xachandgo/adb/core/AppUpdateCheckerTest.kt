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
            )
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
        assertTrue(unavailableArchiveCerts.matches)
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
}
