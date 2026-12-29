package vn.xachandgo.adb.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.xachandgo.adb.testutil.TestFixtures

class SafetyGateTest {

    @Test
    fun `blocks all actions when ADB is disconnected`() {
        val device = TestFixtures.device()
        val driver = TestFixtures.xiaomiCnDriver()

        SafeActionType.entries.forEach { action ->
            val decision = SafetyGate.evaluate(
                action = action,
                device = device,
                driver = driver,
                isAdbConnected = false,
                targetPackage = "com.miui.analytics"
            )
            assertTrue("Expected $action to be blocked when ADB disconnected", decision is SafetyDecision.Blocked)
        }
    }

    @Test
    fun `blocks all actions on pre-2020 device (firstApiLevel less than 29)`() {
        val oldDevice = TestFixtures.device(sdkInt = 31, firstApiLevel = 28)
        val driver = TestFixtures.xiaomiCnDriver()

        SafeActionType.entries.forEach { action ->
            val decision = SafetyGate.evaluate(
                action = action,
                device = oldDevice,
                driver = driver,
                isAdbConnected = true,
                targetPackage = "com.miui.analytics"
            )
            assertTrue("Expected $action blocked on firstApiLevel=28", decision is SafetyDecision.Blocked)
        }
    }

    @Test
    fun `allows actions at exact 2020 boundary (firstApiLevel 29 and sdkInt 29)`() {
        val device2020 = TestFixtures.device(sdkInt = 29, firstApiLevel = 29)
        val driver = TestFixtures.xiaomiCnDriver()

        val decision = SafetyGate.evaluate(
            action = SafeActionType.DEBLOAT_PACKAGE,
            device = device2020,
            driver = driver,
            isAdbConnected = true,
            targetPackage = "com.miui.analytics",
            removalTier = "Recommended"
        )
        assertTrue(decision is SafetyDecision.Allowed)
    }

    @Test
    fun `blocks debloat when driver is missing`() {
        val device = TestFixtures.device()
        val decision = SafetyGate.evaluate(
            action = SafeActionType.DEBLOAT_PACKAGE,
            device = device,
            driver = null,
            isAdbConnected = true,
            targetPackage = "com.miui.analytics"
        )
        assertTrue(decision is SafetyDecision.Blocked)
    }

    @Test
    fun `hard-blocks all core system packages and driver protected packages`() {
        val device = TestFixtures.device()
        val driver = TestFixtures.xiaomiCnDriver()

        (ProtectedPackages.CORE_SYSTEM + driver.protectedPackages).forEach { pkg ->
            val debloat = SafetyGate.evaluate(
                action = SafeActionType.DEBLOAT_PACKAGE,
                device = device,
                driver = driver,
                isAdbConnected = true,
                targetPackage = pkg,
                removalTier = "Recommended"
            )
            assertTrue("Core/protected $pkg must be blocked for debloat", debloat is SafetyDecision.Blocked)

            val freeze = SafetyGate.evaluate(
                action = SafeActionType.FREEZE_SUSPEND,
                device = device,
                driver = driver,
                isAdbConnected = true,
                targetPackage = pkg
            )
            assertTrue("Core/protected $pkg must be blocked for freeze", freeze is SafetyDecision.Blocked)
        }
    }

    @Test
    fun `blocks non-Recommended bloatware tiers (Advanced, Expert, Unsafe)`() {
        val device = TestFixtures.device()
        val driver = TestFixtures.xiaomiCnDriver()

        listOf("Advanced", "Expert", "Unsafe", "").forEach { tier ->
            val decision = SafetyGate.evaluate(
                action = SafeActionType.DEBLOAT_PACKAGE,
                device = device,
                driver = driver,
                isAdbConnected = true,
                targetPackage = "com.xiaomi.joyose",
                removalTier = tier
            )
            assertTrue("Tier '$tier' should be blocked", decision is SafetyDecision.Blocked)
        }
    }

    @Test
    fun `blocks shell injection payloads in package names, DNS hostnames, and animation scales`() {
        val device = TestFixtures.device()
        val driver = TestFixtures.xiaomiCnDriver()

        val badPackages = listOf("com.foo; rm -rf /", "bad pkg", "singleword", "$(id)")
        badPackages.forEach { pkg ->
            assertTrue(
                SafetyGate.evaluate(
                    SafeActionType.DEBLOAT_PACKAGE,
                    device,
                    driver,
                    true,
                    targetPackage = pkg
                ) is SafetyDecision.Blocked
            )
            assertTrue(
                SafetyGate.evaluate(
                    SafeActionType.FIX_GMS_NOTIFICATION,
                    device,
                    driver,
                    true,
                    targetPackage = pkg
                ) is SafetyDecision.Blocked
            )
        }

        val badHosts = listOf("dns.adguard.com; id", "http://bad/path", "no_underscore.com", "invalid host")
        badHosts.forEach { host ->
            assertTrue(
                SafetyGate.evaluate(
                    SafeActionType.PRIVATE_DNS,
                    device,
                    driver,
                    true,
                    targetValue = host
                ) is SafetyDecision.Blocked
            )
        }

        val badScales = listOf("-1", "0.5; reboot", "abc", "99.9")
        badScales.forEach { scale ->
            assertTrue(
                SafetyGate.evaluate(
                    SafeActionType.ANIMATION_SCALE,
                    device,
                    driver,
                    true,
                    targetValue = scale
                ) is SafetyDecision.Blocked
            )
        }
    }

    @Test
    fun `blocks GMS notification fix on Huawei without GMS and blocks force locale on Global ROM`() {
        val huawei = TestFixtures.device(
            manufacturer = "HUAWEI",
            brand = "HUAWEI",
            romRegion = RomRegion.CN,
            hasGms = false
        )
        val huaweiDriver = TestFixtures.huaweiCnDriver()

        assertTrue(
            SafetyGate.evaluate(
                SafeActionType.FIX_GMS_NOTIFICATION,
                huawei,
                huaweiDriver,
                true,
                targetPackage = "com.zing.zalo"
            ) is SafetyDecision.Blocked
        )
        assertTrue(
            SafetyGate.evaluate(
                SafeActionType.FIX_GMS_NOTIFICATION,
                huawei,
                null,
                true,
                targetPackage = "com.zing.zalo"
            ) is SafetyDecision.Blocked
        )

        val samsung = TestFixtures.device(manufacturer = "samsung", romRegion = RomRegion.GLOBAL)
        val samsungDriver = TestFixtures.samsungGlobalDriver()
        assertTrue(
            SafetyGate.evaluate(SafeActionType.FORCE_LOCALE_VI, samsung, samsungDriver, true)
                is SafetyDecision.Blocked
        )

        val xiaomiCn = TestFixtures.device(manufacturer = "Xiaomi", romRegion = RomRegion.CN)
        assertTrue(
            SafetyGate.evaluate(SafeActionType.FORCE_LOCALE_VI, xiaomiCn, TestFixtures.xiaomiCnDriver(), true)
                is SafetyDecision.Allowed
        )
    }

    @Test
    fun `validates driver tweaks against allowlist and SDK requirement`() {
        val device = TestFixtures.device(sdkInt = 30)
        val driver = TestFixtures.samsungGlobalDriver()

        val valid = TestFixtures.sampleBleTweak()
        assertTrue(
            SafetyGate.evaluate(
                SafeActionType.APPLY_DRIVER_TWEAK,
                device,
                driver,
                true,
                tweak = valid
            ) is SafetyDecision.Allowed
        )

        val blockedMinSdk = valid.copy(id = "android12_only", minSdk = 31)
        assertTrue(
            SafetyGate.evaluate(
                SafeActionType.APPLY_DRIVER_TWEAK,
                device,
                driver,
                true,
                tweak = blockedMinSdk
            ) is SafetyDecision.Blocked
        )

        val dangerousKey = valid.copy(
            id = "bad_key",
            settings = listOf(DriverTweakSetting("global", "adb_enabled", "0"))
        )
        assertTrue(
            SafetyGate.evaluate(
                SafeActionType.APPLY_DRIVER_TWEAK,
                device,
                driver,
                true,
                tweak = dangerousKey
            ) is SafetyDecision.Blocked
        )

        val badValue = valid.copy(
            id = "bad_val",
            settings = listOf(DriverTweakSetting("global", "ble_scan_always_enabled", "1; rm -rf /"))
        )
        assertTrue(
            SafetyGate.evaluate(
                SafeActionType.APPLY_DRIVER_TWEAK,
                device,
                driver,
                true,
                tweak = badValue
            ) is SafetyDecision.Blocked
        )
    }

    @Test
    fun `validates new ADB actions including refresh rate, DPI, standby bucket, fixed perf, doze, and restricted settings`() {
        val sdk33Device = TestFixtures.device(sdkInt = 33)
        val sdk29Device = TestFixtures.device(sdkInt = 29)
        val driver = TestFixtures.xiaomiCnDriver()

        // Trim caches allowed on 2020+ connected
        assertTrue(SafetyGate.evaluate(SafeActionType.TRIM_CACHES, sdk33Device, driver, true) is SafetyDecision.Allowed)

        // Refresh rate validation
        assertTrue(SafetyGate.evaluate(SafeActionType.REFRESH_RATE, sdk33Device, driver, true, targetValue = "120.0|120.0") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.REFRESH_RATE, sdk33Device, driver, true, targetValue = "default|default") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.REFRESH_RATE, sdk33Device, driver, true, targetValue = "999|999") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.REFRESH_RATE, sdk33Device, driver, true, targetValue = "60;reboot|60") is SafetyDecision.Blocked)

        // Display density safe range 120..640 or reset
        assertTrue(SafetyGate.evaluate(SafeActionType.DISPLAY_DENSITY, sdk33Device, driver, true, targetValue = "400") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.DISPLAY_DENSITY, sdk33Device, driver, true, targetValue = "reset") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.DISPLAY_DENSITY, sdk33Device, driver, true, targetValue = "80") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.DISPLAY_DENSITY, sdk33Device, driver, true, targetValue = "900") is SafetyDecision.Blocked)

        // Fixed performance & Doze require SDK 30+
        assertTrue(SafetyGate.evaluate(SafeActionType.FIXED_PERFORMANCE_MODE, sdk29Device, driver, true, targetValue = "true") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.FIXED_PERFORMANCE_MODE, sdk33Device, driver, true, targetValue = "true") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.FIXED_PERFORMANCE_MODE, sdk33Device, driver, true, targetValue = "invalid") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.DEVICE_CONFIG_DOZE, sdk29Device, driver, true, targetValue = "aggressive") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.DEVICE_CONFIG_DOZE, sdk33Device, driver, true, targetValue = "aggressive") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.DEVICE_CONFIG_DOZE, sdk33Device, driver, true, targetValue = "bad") is SafetyDecision.Blocked)

        // Standby bucket restricts user apps, hard-blocks core/protected packages
        assertTrue(SafetyGate.evaluate(SafeActionType.APP_STANDBY_BUCKET, sdk33Device, driver, true, targetPackage = "com.shopee.vn", targetValue = "restricted") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.APP_STANDBY_BUCKET, sdk33Device, driver, true, targetPackage = "com.android.systemui", targetValue = "restricted") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.APP_STANDBY_BUCKET, sdk33Device, driver, true, targetPackage = "com.miui.securitycenter", targetValue = "restricted") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.APP_STANDBY_BUCKET, sdk33Device, null, true, targetPackage = "com.shopee.vn", targetValue = "restricted") is SafetyDecision.Blocked)

        // Grant restricted settings requires SDK 33+ and blocks system/protected packages
        assertTrue(SafetyGate.evaluate(SafeActionType.GRANT_RESTRICTED_SETTINGS, sdk29Device, driver, true, targetPackage = "com.example.helper") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.GRANT_RESTRICTED_SETTINGS, sdk33Device, driver, true, targetPackage = "com.example.helper") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.GRANT_RESTRICTED_SETTINGS, sdk33Device, driver, true, targetPackage = "com.android.settings") is SafetyDecision.Blocked)

        // System setting tweak works even when driver is null if allowlisted, blocks unallowlisted keys
        val blurTweak = DriverTweak("disable_window_blurs", "display", "Tắt mờ", "Blur", "", "", 31, true, listOf(DriverTweakSetting("global", "disable_window_blurs", "1")))
        assertTrue(SafetyGate.evaluate(SafeActionType.SYSTEM_SETTING_TWEAK, sdk33Device, null, true, tweak = blurTweak) is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.SYSTEM_SETTING_TWEAK, sdk29Device, null, true, tweak = blurTweak) is SafetyDecision.Blocked)
        val evilTweak = blurTweak.copy(settings = listOf(DriverTweakSetting("global", "adb_enabled", "0")))
        assertTrue(SafetyGate.evaluate(SafeActionType.SYSTEM_SETTING_TWEAK, sdk33Device, null, true, tweak = evilTweak) is SafetyDecision.Blocked)
    }

    @Test
    fun `validates 144Hz boundary, rollback values, and empty tweak settings`() {
        val sdk34 = TestFixtures.device(sdkInt = 34)
        val drv = TestFixtures.xiaomiCnDriver()

        assertTrue(SafetyGate.evaluate(SafeActionType.REFRESH_RATE, sdk34, drv, true, targetValue = "144.0|144.0") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.REFRESH_RATE, sdk34, drv, true, targetValue = "240.0|240.0") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.REFRESH_RATE, sdk34, drv, true, targetValue = "241.0|241.0") is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.REFRESH_RATE, sdk34, drv, true, targetValue = "23.0|23.0") is SafetyDecision.Blocked)

        assertTrue(SafetyGate.isValidRollbackSettingValue("enabled"))
        assertTrue(SafetyGate.isValidRollbackSettingValue("0.5"))
        assertFalse(SafetyGate.isValidRollbackSettingValue(""))
        assertFalse(SafetyGate.isValidRollbackSettingValue("Setting not found"))
        assertFalse(SafetyGate.isValidRollbackSettingValue("1; rm -rf /"))

        val emptyTweak = DriverTweak("empty", "system", "T", "T", "", "", 29, true, emptyList())
        assertTrue(SafetyGate.evaluate(SafeActionType.APPLY_DRIVER_TWEAK, sdk34, drv, true, tweak = emptyTweak) is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.SYSTEM_SETTING_TWEAK, sdk34, drv, true, tweak = emptyTweak) is SafetyDecision.Blocked)
    }

    @Test
    fun `blocks Vietnamese banking apps and critical system packages across destructive actions`() {
        val device = TestFixtures.device(sdkInt = 34)
        val driver = TestFixtures.xiaomiCnDriver()
        val mustProtect = listOf(
            // VN banking & wallets
            "com.VCB",
            "vn.com.techcombank.bb.app",
            "com.mbmobile",
            "com.vnpay.bidv",
            "mobile.acb.com.vn",
            "com.tpb.mb.gprsandroid",
            "com.vnpay.vpbankonline",
            "xyz.be.cake",
            "com.vietinbank.ipay",
            "com.vnpay.Agribank3g",
            "com.sacombank.ewallet",
            "com.vib.myvib2",
            "com.vnpay.hdbank",
            "vn.shb.mbanking",
            "vn.com.msb.smartBanking",
            "com.ocb.omni",
            "vn.com.seabank.mb1",
            "com.vnpay.EximBankOmni",
            "vn.com.lpb.lienviet24h",
            "com.mservice.momotransfer",
            "vn.com.vng.zalopay",
            "com.airpay.vn",
            "com.bplus.vtpay",
            "vnptpay.vnptmedia.vnpt.com.vnptpay",
            // VN / popular keyboards
            "com.vng.inputmethod.labankey",
            "com.touchtype.swiftkey",
            // Critical system services
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.telecom",
            "com.android.server.telecom",
            "com.android.incallui",
            "com.android.documentsui",
            "com.google.android.documentsui",
            "com.android.externalstorage",
            "com.android.providers.downloads",
            "com.android.providers.media",
            "com.google.android.providers.media.module",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.keychain",
            "com.android.certinstaller",
            "com.android.inputmethod.latin",
            "com.android.captiveportallogin",
            "com.google.android.captiveportallogin",
            "com.android.networkstack",
            "com.google.android.networkstack"
        )
        mustProtect.forEach { pkg ->
            assertTrue("Missing $pkg in ESSENTIAL_PROTECTED", pkg in ProtectedPackages.ESSENTIAL_PROTECTED)
            assertTrue(
                "Expected $pkg blocked for debloat",
                SafetyGate.evaluate(SafeActionType.DEBLOAT_PACKAGE, device, driver, true, targetPackage = pkg) is SafetyDecision.Blocked
            )
            assertTrue(
                "Expected $pkg blocked for freeze",
                SafetyGate.evaluate(SafeActionType.FREEZE_SUSPEND, device, driver, true, targetPackage = pkg) is SafetyDecision.Blocked
            )
            assertTrue(
                "Expected $pkg blocked for standby restricted",
                SafetyGate.evaluate(SafeActionType.APP_STANDBY_BUCKET, device, driver, true, targetPackage = pkg, targetValue = "restricted") is SafetyDecision.Blocked
            )
            assertTrue(
                "Expected $pkg blocked for grant restricted settings",
                SafetyGate.evaluate(SafeActionType.GRANT_RESTRICTED_SETTINGS, device, driver, true, targetPackage = pkg) is SafetyDecision.Blocked
            )
        }
    }

    @Test
    fun `blocks null PRIVATE_DNS and ANIMATION_SCALE and empty or pipe REFRESH_RATE fail-closed`() {
        val device = TestFixtures.device(sdkInt = 34)
        val driver = TestFixtures.xiaomiCnDriver()

        assertTrue(SafetyGate.evaluate(SafeActionType.PRIVATE_DNS, device, driver, true, targetValue = null) is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.PRIVATE_DNS, device, driver, true, targetValue = "") is SafetyDecision.Allowed)
        assertTrue(SafetyGate.evaluate(SafeActionType.ANIMATION_SCALE, device, driver, true, targetValue = null) is SafetyDecision.Blocked)
        assertTrue(SafetyGate.evaluate(SafeActionType.ANIMATION_SCALE, device, driver, true, targetValue = "0.5") is SafetyDecision.Allowed)

        listOf(null, "", "|", "120|", "|120").forEach { badRate ->
            assertTrue(
                "Expected refresh rate '$badRate' to be blocked",
                SafetyGate.evaluate(SafeActionType.REFRESH_RATE, device, driver, true, targetValue = badRate) is SafetyDecision.Blocked
            )
        }
    }
}
