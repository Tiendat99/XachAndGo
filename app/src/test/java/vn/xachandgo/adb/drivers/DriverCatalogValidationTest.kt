package vn.xachandgo.adb.drivers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.xachandgo.adb.core.GitHubDriverLoader
import vn.xachandgo.adb.core.ProtectedPackages
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.testutil.TestFixtures
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DriverCatalogValidationTest {

    private fun resolveDriversDir(): File {
        val candidates = listOf(
            File("drivers"),
            File("../drivers")
        )
        return candidates.firstOrNull { it.isDirectory && File(it, "manifest.json").exists() }
            ?: error("Could not locate drivers/ directory from working dir ${File(".").absolutePath}")
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `all 15 driver files match manifest schema, SHA-256 checksums, and core safety invariants`() {
        val dir = resolveDriversDir()
        val manifestFile = File(dir, "manifest.json")
        val manifestRaw = manifestFile.readText(Charsets.UTF_8)
        val manifest = JSONObject(manifestRaw)

        assertEquals(1, manifest.getInt("schemaVersion"))
        assertEquals(29, manifest.getInt("minFirstApiLevel"))

        val drivers = manifest.getJSONArray("drivers")
        assertTrue("Expected at least 15 drivers", drivers.length() >= 15)

        val userFacingNoAutoDisable = setOf(
            "com.android.printspooler",
            "com.google.android.apps.wellbeing",
            "com.google.android.apps.tachyon",
            "com.google.android.wallpaper.livepicker",
            "com.android.dreams.basic",
            "com.android.dreams.phototable"
        )
        val validTiers = setOf("Recommended", "Advanced", "Expert", "Unsafe")
        for (i in 0 until drivers.length()) {
            val entry = drivers.getJSONObject(i)
            val id = entry.getString("id")
            val fileName = entry.getString("file")
            val expectedSha = entry.optString("sha256", "")
            val driverFile = File(dir, fileName)

            assertTrue("Missing driver file $fileName", driverFile.exists())
            assertTrue("Missing sha256 in manifest for $id", expectedSha.isNotBlank())

            val bytes = driverFile.readBytes()
            assertEquals("SHA-256 mismatch for $fileName", expectedSha.lowercase(), sha256(bytes))

            val drv = JSONObject(bytes.toString(Charsets.UTF_8))
            assertEquals(id, drv.getString("id"))
            assertEquals(entry.getBoolean("gmsCapable"), drv.getBoolean("gmsCapable"))
            assertEquals(entry.getBoolean("supportsLocaleForce"), drv.getBoolean("supportsLocaleForce"))
            assertEquals(entry.getBoolean("needsNotificationFix"), drv.getBoolean("needsNotificationFix"))

            val tweaksArr = drv.getJSONArray("tweaks")
            assertTrue("Expected at least 8 tweaks in $fileName", tweaksArr.length() >= 8)
            val seenTweakIds = mutableSetOf<String>()
            for (t in 0 until tweaksArr.length()) {
                val tw = tweaksArr.getJSONObject(t)
                val tid = tw.getString("id")
                assertTrue("Duplicate tweak $tid in $fileName", seenTweakIds.add(tid))
                assertTrue("Missing titles for tweak $tid in $fileName", tw.getString("titleVi").isNotBlank() && tw.getString("titleEn").isNotBlank())
                if (tid == "ram_plus_off" || tid == "captive_portal_off") {
                    assertFalse("Situational tweak $tid must have recommendedDefault=false", tw.optBoolean("recommendedDefault", true))
                }
                val settingsArr = tw.getJSONArray("settings")
                assertTrue("Empty settings for tweak $tid in $fileName", settingsArr.length() > 0)
                for (s in 0 until settingsArr.length()) {
                    val setting = settingsArr.getJSONObject(s)
                    val ns = setting.getString("namespace")
                    val key = setting.getString("key")
                    val value = setting.getString("value")
                    assertTrue(
                        "Non-allowlisted tweak setting $ns/$key=$value in $fileName/$tid",
                        SafetyGate.isValidTweakSetting(ns, key, value)
                    )
                }
            }

            val protectedSet = mutableSetOf<String>()
            val protectedArr = drv.getJSONArray("protectedPackages")
            for (p in 0 until protectedArr.length()) {
                val pkg = protectedArr.getString(p)
                assertTrue("Invalid protected package $pkg in $fileName", SafetyGate.isValidPackageName(pkg))
                protectedSet += pkg
            }
            if (id == "generic_global") {
                assertTrue("generic_global must declare launcher protectedPackages", protectedSet.isNotEmpty())
            }

            val bloatArr = drv.getJSONArray("bloatware")
            assertTrue("Expected non-empty bloatware list in $fileName", bloatArr.length() > 0)
            for (b in 0 until bloatArr.length()) {
                val item = bloatArr.getJSONObject(b)
                val pkg = item.getString("pkg")
                val removal = item.getString("removal")
                assertTrue("Invalid package $pkg in $fileName", SafetyGate.isValidPackageName(pkg))
                assertTrue("Invalid removal tier $removal in $fileName", removal in validTiers)
                assertFalse(
                    "Bloatware $pkg overlaps CORE_SYSTEM in $fileName",
                    pkg in ProtectedPackages.CORE_SYSTEM
                )
                assertFalse(
                    "Bloatware $pkg overlaps protectedPackages in $fileName",
                    pkg in protectedSet
                )
                if (pkg in userFacingNoAutoDisable) {
                    assertFalse(
                        "User-facing feature $pkg must not be Recommended in $fileName",
                        removal.equals("Recommended", ignoreCase = true)
                    )
                }
                if (id == "xiaomi_cn") {
                    assertFalse(
                        "xiaomi_cn must not include global ad package com.miui.msa.global",
                        pkg == "com.miui.msa.global"
                    )
                }
            }
        }
    }

    @Test
    fun `manifest routes Top 10 official and Top 10 imported Vietnam brands to exact driverId`() {
        val dir = resolveDriversDir()
        val manifestRaw = File(dir, "manifest.json").readText(Charsets.UTF_8)
        val loader = GitHubDriverLoader(ApplicationProvider.getApplicationContext<Context>())

        val matrix = listOf(
            // Official VN brands
            TestFixtures.device("samsung", "samsung", "SM-S928B", romRegion = RomRegion.GLOBAL) to "samsung_global",
            TestFixtures.device("Xiaomi", "Redmi", "2312DRA50G", romRegion = RomRegion.GLOBAL) to "xiaomi_global",
            TestFixtures.device("Xiaomi", "POCO", "23113RKC6G", romRegion = RomRegion.GLOBAL) to "xiaomi_global",
            TestFixtures.device("OPPO", "OPPO", "CPH2581", romRegion = RomRegion.GLOBAL) to "oppo_global",
            TestFixtures.device("realme", "realme", "RMX3890", romRegion = RomRegion.GLOBAL) to "oppo_global",
            TestFixtures.device("vivo", "vivo", "V2307", romRegion = RomRegion.GLOBAL) to "vivo_global",
            TestFixtures.device("HONOR", "HONOR", "ALI-NX1", romRegion = RomRegion.GLOBAL) to "generic_global",
            TestFixtures.device("TECNO", "TECNO", "KL8", romRegion = RomRegion.GLOBAL) to "generic_global",
            TestFixtures.device("Infinix", "Infinix", "X6851", romRegion = RomRegion.GLOBAL) to "generic_global",
            TestFixtures.device("HMD Global", "Nokia", "TA-1588", romRegion = RomRegion.GLOBAL) to "generic_global",
            TestFixtures.device("LENOVO", "Lenovo", "TB350FU", romRegion = RomRegion.GLOBAL, isTablet = true) to "generic_global",
            // Imported VN brands
            TestFixtures.device("Xiaomi", "Redmi", "23127PN0CC", romRegion = RomRegion.CN) to "xiaomi_cn",
            TestFixtures.device("OnePlus", "OnePlus", "PJZ110", romRegion = RomRegion.CN) to "oppo_cn",
            TestFixtures.device("vivo", "iQOO", "V2324A", romRegion = RomRegion.CN) to "vivo_cn",
            TestFixtures.device("samsung", "samsung", "SM-S928N", romRegion = RomRegion.CARRIER) to "samsung_kr_us",
            TestFixtures.device("Google", "google", "Pixel 8", romRegion = RomRegion.GLOBAL) to "pixel_imported",
            TestFixtures.device("LENOVO", "Lenovo", "TB371FC", romRegion = RomRegion.CN, isTablet = true) to "lenovo_cn",
            TestFixtures.device("HONOR", "HONOR", "BVL-AN16", romRegion = RomRegion.CN) to "honor_cn",
            TestFixtures.device("nubia", "REDMAGIC", "NX769J", romRegion = RomRegion.CN) to "zte_nubia_cn",
            TestFixtures.device("Meizu", "meizu", "M481Q", romRegion = RomRegion.CN) to "meizu_cn",
            TestFixtures.device("HUAWEI", "HUAWEI", "ALN-AL00", romRegion = RomRegion.CN, hasGms = false) to "huawei_cn"
        )

        matrix.forEach { (device, expectedDriverId) ->
            val matched = loader.matchManifestEntry(manifestRaw, device)
            assertNotNull("Expected match for ${device.manufacturer}/${device.brand} (${device.romRegion})", matched)
            assertEquals(
                "Wrong driver for ${device.manufacturer}/${device.brand} (${device.romRegion})",
                expectedDriverId,
                matched!!.getString("id")
            )
        }
    }

    @Test
    fun `all 15 drivers match every canonical tweak in _common_json`() {
        val dir = resolveDriversDir()
        val commonFile = File(dir, "_common.json")
        assertTrue("Missing _common.json in ${dir.absolutePath}", commonFile.exists())
        val common = JSONObject(commonFile.readText(Charsets.UTF_8))
        assertEquals(1, common.getInt("schemaVersion"))
        val commonTweaksArr = common.getJSONArray("tweaks")
        assertEquals(6, commonTweaksArr.length())

        val commonById = linkedMapOf<String, JSONObject>()
        for (i in 0 until commonTweaksArr.length()) {
            val tw = commonTweaksArr.getJSONObject(i)
            val tid = tw.getString("id")
            assertTrue("Duplicate tweak $tid in _common.json", commonById.put(tid, tw) == null)
        }

        val manifest = JSONObject(File(dir, "manifest.json").readText(Charsets.UTF_8))
        val drivers = manifest.getJSONArray("drivers")
        assertTrue("Expected at least 15 drivers", drivers.length() >= 15)

        for (i in 0 until drivers.length()) {
            val fileName = drivers.getJSONObject(i).getString("file")
            val drv = JSONObject(File(dir, fileName).readText(Charsets.UTF_8))
            val tweaksArr = drv.getJSONArray("tweaks")
            val driverById = mutableMapOf<String, JSONObject>()
            for (t in 0 until tweaksArr.length()) {
                val tw = tweaksArr.getJSONObject(t)
                driverById[tw.getString("id")] = tw
            }
            commonById.forEach { (tid, canonical) ->
                val actual = driverById[tid]
                assertNotNull("$fileName is missing common tweak '$tid' from _common.json", actual)
                assertTrue(
                    "$fileName tweak '$tid' drifted from _common.json",
                    jsonEqual(canonical, actual)
                )
            }
        }
    }

    private fun jsonEqual(expected: Any?, actual: Any?): Boolean = when {
        expected === actual -> true
        expected == null || actual == null -> false
        expected is JSONObject && actual is JSONObject -> {
            val expectedKeys = expected.keys().asSequence().toSet()
            val actualKeys = actual.keys().asSequence().toSet()
            expectedKeys == actualKeys && expectedKeys.all { key ->
                jsonEqual(expected.get(key), actual.get(key))
            }
        }
        expected is org.json.JSONArray && actual is org.json.JSONArray -> {
            expected.length() == actual.length() && (0 until expected.length()).all { idx ->
                jsonEqual(expected.get(idx), actual.get(idx))
            }
        }
        else -> expected == actual
    }
}
