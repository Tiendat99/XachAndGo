package vn.xachandgo.adb.core

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.xachandgo.adb.testutil.TestFixtures
import java.io.File
import java.security.MessageDigest
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GitHubDriverLoaderTest {

    private lateinit var context: Context
    private lateinit var cacheDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cacheDir = File(context.filesDir, "drivers")
        cacheDir.deleteRecursively()
        cacheDir.mkdirs()
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun sampleDriverJson(id: String, brand: String) = """
        {
          "id": "$id",
          "brand": "$brand",
          "gmsCapable": true,
          "supportsLocaleForce": true,
          "limitations": ["Note"],
          "autostartComponent": "com.example/.Auto",
          "protectedPackages": ["com.example.core"],
          "bloatware": [
            {"pkg": "com.example.ads", "label": "Ads", "removal": "Recommended", "desc": "Ad"}
          ]
        }
    """.trimIndent()

    @Test
    fun `fetches only manifest and single matched driver and verifies SHA-256`() = runBlocking {
        val oppoDriver = sampleDriverJson("oppo_cn", "OPPO / OnePlus / realme (ColorOS CN)")
        val oppoSha = sha256(oppoDriver)
        val manifest = """
            {
              "schemaVersion": 1,
              "minFirstApiLevel": 29,
              "drivers": [
                {"id": "oppo_cn", "region": "CN", "file": "oppo_cn.json", "manufacturers": ["oppo", "oneplus", "realme"], "sha256": "$oppoSha"},
                {"id": "generic_global", "region": "GLOBAL", "file": "generic_global.json", "manufacturers": ["nokia"], "sha256": "unused"}
              ]
            }
        """.trimIndent()

        val requested = mutableListOf<String>()
        val loader = GitHubDriverLoader(context, httpFetcher = { url ->
            requested += url
            when {
                url.endsWith("manifest.json") -> manifest
                url.endsWith("oppo_cn.json") -> oppoDriver
                else -> null
            }
        })

        val onePlus = TestFixtures.device(manufacturer = "OnePlus", brand = "OnePlus", romRegion = RomRegion.CN)
        val result = loader.loadForDevice(onePlus, "https://example.test/drivers/")

        assertTrue(result is DriverLoadResult.Success)
        val loaded = (result as DriverLoadResult.Success).driver
        assertEquals("oppo_cn", loaded.id)
        assertFalse(loaded.fromCache)
        assertEquals(
            listOf("https://example.test/drivers/manifest.json", "https://example.test/drivers/oppo_cn.json"),
            requested
        )
        assertTrue(File(cacheDir, "oppo_cn.json").exists())
        assertTrue(File(cacheDir, "manifest.json").exists())
    }

    @Test
    fun `rejects driver when SHA-256 does not match manifest (fail-closed)`() = runBlocking {
        val driver = sampleDriverJson("xiaomi_cn", "Xiaomi CN")
        val manifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "xiaomi_cn", "region": "CN", "file": "xiaomi_cn.json", "manufacturers": ["xiaomi"], "sha256": "0000deadbeef"}
              ]
            }
        """.trimIndent()

        val loader = GitHubDriverLoader(context, httpFetcher = { url ->
            if (url.endsWith("manifest.json")) manifest else driver
        })

        val result = loader.loadForDevice(TestFixtures.device(), "https://example.test/drivers/")
        assertTrue(result is DriverLoadResult.Error)
        assertTrue((result as DriverLoadResult.Error).message.contains("SHA-256"))
    }

    @Test
    fun `offline fallback resolves brand aliases using cached manifest and driver`() = runBlocking {
        val oppoDriver = sampleDriverJson("oppo_cn", "OPPO / OnePlus / realme (ColorOS CN)")
        val oppoSha = sha256(oppoDriver)
        val manifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "oppo_cn", "region": "CN", "file": "oppo_cn.json", "manufacturers": ["oppo", "oneplus", "realme"], "sha256": "$oppoSha"}
              ]
            }
        """.trimIndent()

        val onlineLoader = GitHubDriverLoader(context, httpFetcher = { url ->
            if (url.endsWith("manifest.json")) manifest else oppoDriver
        })
        val onePlus = TestFixtures.device(manufacturer = "OnePlus", brand = "OnePlus", romRegion = RomRegion.CN)
        assertTrue(onlineLoader.loadForDevice(onePlus, "https://example.test/drivers/") is DriverLoadResult.Success)

        val offlineLoader = GitHubDriverLoader(context, httpFetcher = { null })
        val cachedResult = offlineLoader.loadForDevice(onePlus, "https://example.test/drivers/")
        assertTrue(cachedResult is DriverLoadResult.Success)
        val cachedDriver = (cachedResult as DriverLoadResult.Success).driver
        assertEquals("oppo_cn", cachedDriver.id)
        assertTrue(cachedDriver.fromCache)
    }

    @Test
    fun `rejects tampered cached driver when manifest specifies valid hash`() = runBlocking {
        val tampered = sampleDriverJson("xiaomi_cn", "Tampered")
        File(cacheDir, "xiaomi_cn.json").writeText(tampered)
        val manifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "xiaomi_cn", "region": "CN", "file": "xiaomi_cn.json", "manufacturers": ["xiaomi"], "sha256": "ffffffffffffffff"}
              ]
            }
        """.trimIndent()

        val loader = GitHubDriverLoader(context, httpFetcher = { url ->
            if (url.endsWith("manifest.json")) manifest else null
        })
        val res = loader.loadForDevice(TestFixtures.device(), "https://example.test/drivers/")
        assertTrue(res is DriverLoadResult.Error)
        assertTrue((res as DriverLoadResult.Error).message.contains("SHA-256"))
    }

    @Test
    fun `returns clear error on unconfigured placeholder URL without cache`() = runBlocking {
        val loader = GitHubDriverLoader(context, httpFetcher = { error("Must not hit network") })
        val res = loader.loadForDevice(
            TestFixtures.device(),
            "https://raw.githubusercontent.com/YOUR_GITHUB_USER/YOUR_REPO/main/drivers/"
        )
        assertTrue(res is DriverLoadResult.Error)
    }

    @Test
    fun `parses needsNotificationFix and tweaks array from driver JSON`() = runBlocking {
        val driverJson = """
            {
              "id": "samsung_global",
              "brand": "Samsung",
              "gmsCapable": true,
              "needsNotificationFix": false,
              "supportsLocaleForce": false,
              "limitations": [],
              "autostartComponent": "",
              "protectedPackages": [],
              "tweaks": [
                {
                  "id": "ble_scan_off",
                  "category": "battery",
                  "titleVi": "Tắt quét BLE",
                  "titleEn": "Disable BLE scan",
                  "descVi": "Tiết kiệm pin",
                  "descEn": "Save battery",
                  "minSdk": 29,
                  "settings": [{"namespace": "global", "key": "ble_scan_always_enabled", "value": "0"}]
                }
              ],
              "bloatware": []
            }
        """.trimIndent()
        val sha = sha256(driverJson)
        val manifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "samsung_global", "region": "GLOBAL", "file": "samsung_global.json", "manufacturers": ["samsung"], "sha256": "$sha"}
              ]
            }
        """.trimIndent()
        val loader = GitHubDriverLoader(context, httpFetcher = { url ->
            if (url.endsWith("manifest.json")) manifest else driverJson
        })
        val res = loader.loadForDevice(
            TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL),
            "https://example.test/drivers/"
        )
        assertTrue(res is DriverLoadResult.Success)
        val drv = (res as DriverLoadResult.Success).driver
        assertFalse(drv.needsNotificationFix)
        assertEquals(1, drv.tweaks.size)
        assertEquals("ble_scan_off", drv.tweaks[0].id)
    }

    @Test
    fun `prefers GLOBAL driver over CN when region is UNKNOWN or CARRIER and handles malformed JSON`() = runBlocking {
        val manifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "xiaomi_cn", "region": "CN", "file": "xiaomi_cn.json", "manufacturers": ["xiaomi"], "sha256": ""},
                {"id": "xiaomi_global", "region": "GLOBAL", "file": "xiaomi_global.json", "manufacturers": ["xiaomi"], "sha256": ""}
              ]
            }
        """.trimIndent()
        val loader = GitHubDriverLoader(context, httpFetcher = { url ->
            if (url.endsWith("manifest.json")) manifest else "{bad_json"
        })
        val unknownRegionDevice = TestFixtures.device(manufacturer = "Xiaomi", romRegion = RomRegion.UNKNOWN)
        val matched = loader.matchManifestEntry(manifest, unknownRegionDevice)
        assertEquals("xiaomi_global", matched?.getString("id"))

        val errRes = loader.loadForDevice(unknownRegionDevice, "https://example.test/drivers/")
        assertTrue(errRes is DriverLoadResult.Error)
    }

    @Test
    fun `rejects path traversal filenames, non-HTTPS URLs, untrusted hosts, and missing sha256 fail-closed`() = runBlocking {
        val traversalManifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "xiaomi_cn", "region": "CN", "file": "../evil.json", "manufacturers": ["xiaomi"], "sha256": "${sha256("{}")}"}
              ]
            }
        """.trimIndent()
        val loader = GitHubDriverLoader(context, httpFetcher = { url ->
            if (url.endsWith("manifest.json")) traversalManifest else sampleDriverJson("xiaomi_cn", "Xiaomi CN")
        })
        val traversalRes = loader.loadForDevice(TestFixtures.device(), "https://example.test/drivers/")
        assertTrue(traversalRes is DriverLoadResult.Error)
        assertFalse(File(cacheDir, "manifest.json").exists())
        assertNull(GitHubDriverLoader.resolveCacheFile(cacheDir, "../evil.json"))
        assertNull(GitHubDriverLoader.resolveCacheFile(cacheDir, "sub/xiaomi_cn.json"))
        assertNull(GitHubDriverLoader.resolveCacheFile(cacheDir, "foo..bar.json"))

        val httpRes = loader.loadForDevice(TestFixtures.device(), "http://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/")
        assertTrue(httpRes is DriverLoadResult.Error)

        val strictHostLoader = GitHubDriverLoader(
            context = context,
            httpFetcher = { error("Untrusted host must not be fetched") },
            enforceHostAllowlist = true
        )
        val untrustedHostRes = strictHostLoader.loadForDevice(TestFixtures.device(), "https://evil.example/drivers/")
        assertTrue(untrustedHostRes is DriverLoadResult.Error)
        assertTrue(GitHubDriverLoader.isAllowedDriverUrl("https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/manifest.json"))
        assertFalse(GitHubDriverLoader.isAllowedDriverUrl("https://evil.example/drivers/manifest.json"))
        assertFalse(GitHubDriverLoader.isAllowedDriverUrl("http://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/manifest.json"))

        val missingShaManifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "xiaomi_cn", "region": "CN", "file": "xiaomi_cn.json", "manufacturers": ["xiaomi"], "sha256": ""}
              ]
            }
        """.trimIndent()
        val missingShaLoader = GitHubDriverLoader(context, httpFetcher = { url ->
            if (url.endsWith("manifest.json")) missingShaManifest else sampleDriverJson("xiaomi_cn", "Xiaomi CN")
        })
        val missingShaRes = missingShaLoader.loadForDevice(TestFixtures.device(), "https://example.test/drivers/")
        assertTrue(missingShaRes is DriverLoadResult.Error)
        assertTrue((missingShaRes as DriverLoadResult.Error).message.contains("SHA-256"))
        assertFalse(File(cacheDir, "manifest.json").exists())
    }

    @Test
    fun `falls back to cached driver on malformed remote manifest and preserves Turkish locale matching`() = runBlocking {
        val driverJson = sampleDriverJson("xiaomi_cn", "Xiaomi CN")
        val sha = sha256(driverJson)
        val validManifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "xiaomi_cn", "region": "CN", "file": "xiaomi_cn.json", "manufacturers": ["xiaomi"], "sha256": "$sha"}
              ]
            }
        """.trimIndent()
        File(cacheDir, "xiaomi_cn.json").writeText(driverJson)
        File(cacheDir, "manifest.json").writeText(validManifest)

        val brokenRemoteLoader = GitHubDriverLoader(context, httpFetcher = { "{not valid manifest json" })
        val fallbackRes = brokenRemoteLoader.loadForDevice(TestFixtures.device(), "https://example.test/drivers/")
        assertTrue(fallbackRes is DriverLoadResult.Success)
        assertTrue((fallbackRes as DriverLoadResult.Success).driver.fromCache)

        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale("tr", "TR"))
            val matched = brokenRemoteLoader.matchManifestEntry(
                validManifest,
                TestFixtures.device(manufacturer = "XIAOMI", brand = "REDMI", romRegion = RomRegion.CN)
            )
            assertEquals("xiaomi_cn", matched?.optString("id"))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun `offline fallback rejects unlisted and tampered cached drivers fail-closed without manifest match`() = runBlocking {
        // Case 1: Cached driver file exists matching manufacturer/region name, but NO manifest.json
        File(cacheDir, "xiaomi_cn.json").writeText(sampleDriverJson("xiaomi_cn", "Unverified"))
        File(cacheDir, "generic_global.json").writeText(sampleDriverJson("generic_global", "Unverified Generic"))
        val loader = GitHubDriverLoader(context, httpFetcher = { null })

        val noManifestRes = loader.loadForDevice(
            TestFixtures.device(manufacturer = "Xiaomi", romRegion = RomRegion.CN),
            "https://example.test/drivers/"
        )
        assertTrue("Unlisted cached file must be rejected without manifest.json", noManifestRes is DriverLoadResult.Error)

        // Case 2: manifest.json exists, but cached driver file is tampered (SHA-256 mismatch)
        val goodDriver = sampleDriverJson("xiaomi_cn", "Xiaomi CN")
        val manifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "xiaomi_cn", "region": "CN", "file": "xiaomi_cn.json", "manufacturers": ["xiaomi"], "sha256": "${sha256(goodDriver)}"}
              ]
            }
        """.trimIndent()
        File(cacheDir, "manifest.json").writeText(manifest)
        File(cacheDir, "xiaomi_cn.json").writeText(sampleDriverJson("xiaomi_cn", "Tampered Offline"))

        val tamperedOfflineRes = loader.loadForDevice(
            TestFixtures.device(manufacturer = "Xiaomi", romRegion = RomRegion.CN),
            "https://example.test/drivers/"
        )
        assertTrue("Tampered cached file must be rejected even offline", tamperedOfflineRes is DriverLoadResult.Error)

        // Case 3: manifest.json exists with empty sha256 -> still rejected fail-closed
        val emptyShaManifest = """
            {
              "schemaVersion": 1,
              "drivers": [
                {"id": "xiaomi_cn", "region": "CN", "file": "xiaomi_cn.json", "manufacturers": ["xiaomi"], "sha256": ""}
              ]
            }
        """.trimIndent()
        File(cacheDir, "manifest.json").writeText(emptyShaManifest)
        val emptyShaOfflineRes = loader.loadForDevice(
            TestFixtures.device(manufacturer = "Xiaomi", romRegion = RomRegion.CN),
            "https://example.test/drivers/"
        )
        assertTrue("Manifest entry without SHA-256 must be rejected offline", emptyShaOfflineRes is DriverLoadResult.Error)

        // Case 4: writeTextAtomic writes cleanly without leaving any .tmp files
        val target = File(cacheDir, "atomic_test.json")
        assertTrue(GitHubDriverLoader.writeTextAtomic(target, goodDriver))
        assertEquals(goodDriver, target.readText(Charsets.UTF_8))
        assertTrue(cacheDir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun `isDefaultPinnedRepoUrl matches only default HTTPS repo URL and subpaths`() {
        val defaultBase = "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/"
        assertTrue(GitHubDriverLoader.isDefaultPinnedRepoUrl(defaultBase, defaultBase))
        assertTrue(
            GitHubDriverLoader.isDefaultPinnedRepoUrl(
                "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers",
                defaultBase
            )
        )
        assertTrue(
            GitHubDriverLoader.isDefaultPinnedRepoUrl(
                "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/manifest.json",
                defaultBase
            )
        )
        assertFalse(
            GitHubDriverLoader.isDefaultPinnedRepoUrl(
                "https://raw.githubusercontent.com/evil/XachAndGo/main/drivers/",
                defaultBase
            )
        )
        assertFalse(
            GitHubDriverLoader.isDefaultPinnedRepoUrl(
                "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers-evil/manifest.json",
                defaultBase
            )
        )
        assertFalse(
            GitHubDriverLoader.isDefaultPinnedRepoUrl(
                "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/../../other/repo/main/drivers/",
                defaultBase
            )
        )
        assertFalse(
            GitHubDriverLoader.isDefaultPinnedRepoUrl(
                "http://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/",
                defaultBase
            )
        )
        assertFalse(
            GitHubDriverLoader.isDefaultPinnedRepoUrl(
                "https://raw.githubusercontent.com:8443/Tiendat99/XachAndGo/main/drivers/",
                defaultBase
            )
        )
        assertFalse(
            GitHubDriverLoader.isDefaultPinnedRepoUrl(
                "https://user@raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/",
                defaultBase
            )
        )
        // Percent-encoded, double-encoded, backslash, and double-slash traversal bypasses
        listOf(
            "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/%2e%2e/other",
            "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/%2E%2E/other",
            "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/%252e%252e/other",
            "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/a%2fb",
            "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/a%5cb",
            "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers//manifest.json"
        ).forEach { evilUrl ->
            assertFalse("Expected pinned check to reject $evilUrl", GitHubDriverLoader.isDefaultPinnedRepoUrl(evilUrl, defaultBase))
            assertFalse("Expected allowlist check to reject $evilUrl", GitHubDriverLoader.isAllowedDriverUrl(evilUrl))
        }
    }
}
