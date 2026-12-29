package vn.xachandgo.adb.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.xachandgo.adb.testutil.TestFixtures
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.OptimizationPreset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConfigProfileManagerTest {

    @Test
    fun `encodeAppGroups and decodeAppGroups roundtrip valid groups and strip invalid packages`() {
        val groups = listOf(
            SavedAppGroup(
                id = "g1",
                name = "Work Messaging",
                context = AppGroupContext.NOTIFY_KEEP_ALIVE,
                packages = listOf("com.zing.zalo", "bad pkg; rm -rf /", "org.telegram.messenger"),
                updatedAtMs = 12345L
            ),
            SavedAppGroup(
                id = "g2",
                name = "Battery Hogs",
                context = AppGroupContext.BATTERY_RESTRICT,
                packages = listOf("com.shopee.vn"),
                updatedAtMs = 67890L
            )
        )

        val json = ConfigProfileManager.encodeAppGroups(groups)
        val decoded = ConfigProfileManager.decodeAppGroups(json)

        assertEquals(2, decoded.size)
        assertEquals(listOf("com.zing.zalo", "org.telegram.messenger"), decoded[0].packages)
        assertEquals(AppGroupContext.NOTIFY_KEEP_ALIVE, decoded[0].context)
        assertEquals(AppGroupContext.BATTERY_RESTRICT, decoded[1].context)
        assertEquals(listOf("com.shopee.vn"), decoded[1].packages)
    }

    @Test
    fun `exportFromState and parseAndValidate roundtrip full profile cleanly`() {
        val dev = TestFixtures.device(manufacturer = "Xiaomi", model = "23127PN0CC", romRegion = RomRegion.CN, sdkInt = 35)
        val drv = TestFixtures.xiaomiCnDriver(tweaks = listOf(TestFixtures.sampleBleTweak()))
        val state = MainUiState(
            device = dev,
            driver = drv,
            selectedPreset = OptimizationPreset.SMOOTH,
            includeArtInOneTap = true,
            selectedNotifPackages = setOf("com.zing.zalo", "com.facebook.orca"),
            prioritizedPackages = setOf("org.telegram.messenger"),
            disabledPackages = setOf("com.miui.analytics"),
            frozenPackages = setOf("com.shopee.vn"),
            restrictedPackages = setOf("com.ss.android.ugc.trill"),
            savedAppGroups = listOf(
                SavedAppGroup("g1", "Chat", AppGroupContext.NOTIFY_KEEP_ALIVE, listOf("com.zing.zalo"))
            ),
            activeDnsHost = "dns.adguard-dns.com",
            activeAnimationScale = "0.5",
            activeRefreshRateLabel = "144Hz",
            featureStatuses = mapOf(
                FeatureId.PRIVATE_DNS to FeatureStatus(ApplyPhase.APPLIED, "dns.adguard-dns.com"),
                FeatureId.ANIMATION_SCALE to FeatureStatus(ApplyPhase.APPLIED, "0.5x"),
                FeatureId.REFRESH_RATE to FeatureStatus(ApplyPhase.APPLIED, "144Hz"),
                FeatureId.DISABLE_WINDOW_BLURS to FeatureStatus(ApplyPhase.APPLIED, "Tắt mờ"),
                FeatureId.AGGRESSIVE_DOZE to FeatureStatus(ApplyPhase.APPLIED, "5m Doze"),
                FeatureId.RAM_PLUS_OFF to FeatureStatus(ApplyPhase.APPLIED, "0 MB"),
                FeatureId.CAPTIVE_PORTAL_OFF to FeatureStatus(ApplyPhase.APPLIED, "0"),
                FeatureId.FORCE_LOCALE_VI to FeatureStatus(ApplyPhase.APPLIED, "vi-VN")
            ),
            tweakStatuses = mapOf(
                "ble_scan_off" to FeatureStatus(ApplyPhase.APPLIED, "1/1")
            )
        )

        val json = ConfigProfileManager.exportFromState(state, "My Xiaomi Setup")
        val parsed = ConfigProfileManager.parseAndValidate(json, dev, drv)

        assertTrue(parsed is ProfileParseResult.Valid)
        val valid = parsed as ProfileParseResult.Valid
        assertTrue(valid.warnings.isEmpty())
        val p = valid.profile
        assertEquals("My Xiaomi Setup", p.profileName)
        assertEquals("SMOOTH", p.selectedPreset)
        assertTrue(p.includeArtInOneTap)
        assertEquals("dns.adguard-dns.com", p.privateDnsHost)
        assertEquals("0.5", p.animationScale)
        assertEquals("144.0", p.refreshRatePeakHz)
        assertEquals(true, p.disableWindowBlurs)
        assertEquals(true, p.aggressiveDoze)
        assertEquals("0", p.ramExpandSize)
        assertEquals("0", p.captivePortalMode)
        assertTrue(p.forceLocaleVi)
        assertEquals(listOf("ble_scan_off"), p.appliedDriverTweakIds)
        assertEquals(listOf("com.facebook.orca", "com.zing.zalo", "org.telegram.messenger"), p.notificationPackages)
        assertEquals(listOf("com.miui.analytics"), p.disabledPackages)
        assertEquals(listOf("com.shopee.vn"), p.frozenPackages)
        assertEquals(listOf("com.ss.android.ugc.trill"), p.restrictedPackages)
        assertEquals(1, p.savedAppGroups.size)
    }

    @Test
    fun `parseAndValidate rejects invalid schema and filters unsafe or core packages fail-closed`() {
        val badSchema = """{"schemaVersion": 99}"""
        assertTrue(ConfigProfileManager.parseAndValidate(badSchema) is ProfileParseResult.Invalid)
        assertTrue(ConfigProfileManager.parseAndValidate("not json") is ProfileParseResult.Invalid)

        val unsafeJson = """
            {
              "schemaVersion": 1,
              "driverId": "xiaomi_cn",
              "romRegion": "CN",
              "privateDnsHost": "bad host; reboot",
              "animationScale": "999",
              "refreshRatePeakHz": "999",
              "ramExpandSize": "999999",
              "captivePortalMode": "9",
              "disabledPackages": ["com.android.systemui", "android", "com.miui.analytics", "bad;cmd"],
              "frozenPackages": ["com.google.android.gms", "com.shopee.vn"]
            }
        """.trimIndent()

        val targetDev = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL)
        val targetDrv = TestFixtures.samsungGlobalDriver()
        val res = ConfigProfileManager.parseAndValidate(unsafeJson, targetDev, targetDrv)

        assertTrue(res is ProfileParseResult.Valid)
        val valid = res as ProfileParseResult.Valid
        assertEquals("", valid.profile.privateDnsHost)
        assertEquals("", valid.profile.animationScale)
        assertEquals("", valid.profile.refreshRatePeakHz)
        assertEquals("", valid.profile.ramExpandSize)
        assertEquals("", valid.profile.captivePortalMode)
        assertFalse("com.android.systemui" in valid.profile.disabledPackages)
        assertFalse("android" in valid.profile.disabledPackages)
        assertTrue("com.miui.analytics" in valid.profile.disabledPackages)
        assertFalse("com.google.android.gms" in valid.profile.frozenPackages)
        assertTrue("com.shopee.vn" in valid.profile.frozenPackages)
        assertTrue(valid.warnings.size >= 5)
    }

    @Test
    fun `filters essential protected and VN banking packages and encodes savedAppGroups as JSON array`() {
        val dev = TestFixtures.device()
        val drv = TestFixtures.xiaomiCnDriver()
        val state = MainUiState(
            device = dev,
            driver = drv,
            disabledPackages = setOf("com.VCB", "com.android.permissioncontroller", "com.miui.analytics"),
            frozenPackages = setOf("com.mservice.momotransfer", "com.shopee.vn"),
            restrictedPackages = setOf("vn.com.techcombank.bb.app", "com.ss.android.ugc.trill"),
            savedAppGroups = listOf(
                SavedAppGroup("g1", "Chat", AppGroupContext.NOTIFY_KEEP_ALIVE, listOf("com.zing.zalo"))
            )
        )
        val exported = ConfigProfileManager.exportFromState(state, "BankingGuard")
        val jsonObj = org.json.JSONObject(exported)
        // Must be a real JSONArray (not a double-encoded JSONArray of a JSON string)
        val rawGroups = jsonObj.getJSONArray("savedAppGroups")
        assertEquals(1, rawGroups.length())
        assertTrue(rawGroups.get(0) is org.json.JSONObject)

        val parsed = ConfigProfileManager.parseAndValidate(exported, dev, drv) as ProfileParseResult.Valid
        assertEquals(listOf("com.miui.analytics"), parsed.profile.disabledPackages)
        assertEquals(listOf("com.shopee.vn"), parsed.profile.frozenPackages)
        assertEquals(listOf("com.ss.android.ugc.trill"), parsed.profile.restrictedPackages)

        val importUnsafe = """
            {
              "schemaVersion": 1,
              "disabledPackages": ["com.VCB", "com.android.telecom", "com.miui.analytics"],
              "frozenPackages": ["vn.com.vng.zalopay", "com.shopee.vn"],
              "restrictedPackages": ["com.mbmobile", "com.ss.android.ugc.trill"]
            }
        """.trimIndent()
        val importRes = ConfigProfileManager.parseAndValidate(importUnsafe, dev, drv) as ProfileParseResult.Valid
        assertEquals(listOf("com.miui.analytics"), importRes.profile.disabledPackages)
        assertEquals(listOf("com.shopee.vn"), importRes.profile.frozenPackages)
        assertEquals(listOf("com.ss.android.ugc.trill"), importRes.profile.restrictedPackages)
    }

    @Test
    fun `parseAndValidate enforces 256KB UTF-8 cap and filters targetDriver protectedPackages with warnings`() {
        val padding = "a".repeat(ConfigProfileManager.MAX_PROFILE_BYTES)
        val oversizedAscii = """{"schemaVersion": 1, "profileName": "$padding"}"""
        val oversizedRes = ConfigProfileManager.parseAndValidate(oversizedAscii)
        assertTrue("Expected oversized profile to be rejected", oversizedRes is ProfileParseResult.Invalid)

        // Multibyte UTF-8 exceeding 256 KB even when char count is below 256K
        val utf8Pad = "é".repeat(140_000) // 280,000 UTF-8 bytes
        val oversizedUtf8 = """{"schemaVersion": 1, "profileName": "$utf8Pad"}"""
        assertTrue(oversizedUtf8.length < ConfigProfileManager.MAX_PROFILE_BYTES)
        assertTrue(oversizedUtf8.toByteArray(Charsets.UTF_8).size > ConfigProfileManager.MAX_PROFILE_BYTES)
        assertTrue(ConfigProfileManager.parseAndValidate(oversizedUtf8) is ProfileParseResult.Invalid)

        val dev = TestFixtures.device()
        val driverWithCustomProtected = TestFixtures.xiaomiCnDriver().copy(
            protectedPackages = setOf("com.vendor.critical.service", "com.vendor.safe.guard")
        )
        val json = """
            {
              "schemaVersion": 1,
              "driverId": "xiaomi_cn",
              "romRegion": "CN",
              "disabledPackages": ["com.vendor.critical.service", "com.miui.analytics"],
              "frozenPackages": ["com.vendor.safe.guard", "com.shopee.vn"],
              "restrictedPackages": ["com.vendor.critical.service", "com.ss.android.ugc.trill"]
            }
        """.trimIndent()
        val parsed = ConfigProfileManager.parseAndValidate(json, dev, driverWithCustomProtected)
        assertTrue(parsed is ProfileParseResult.Valid)
        val valid = parsed as ProfileParseResult.Valid
        assertEquals(listOf("com.miui.analytics"), valid.profile.disabledPackages)
        assertEquals(listOf("com.shopee.vn"), valid.profile.frozenPackages)
        assertEquals(listOf("com.ss.android.ugc.trill"), valid.profile.restrictedPackages)
        assertTrue(valid.warnings.any { it.contains("disabledPackages") && it.contains("com.vendor.critical.service") })
        assertTrue(valid.warnings.any { it.contains("frozenPackages") && it.contains("com.vendor.safe.guard") })
        assertTrue(valid.warnings.any { it.contains("restrictedPackages") && it.contains("com.vendor.critical.service") })
    }
}
