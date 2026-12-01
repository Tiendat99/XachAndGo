package vn.droidtune.adb.core

import org.junit.Assert.assertTrue
import org.junit.Test
import vn.droidtune.adb.testutil.TestFixtures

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
}
