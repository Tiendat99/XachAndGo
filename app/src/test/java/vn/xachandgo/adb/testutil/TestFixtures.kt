package vn.xachandgo.adb.testutil

import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.ApkDownloadResult
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.AppUpdateRepository
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DriverLoadResult
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.DriverTweakSetting
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.OemDriverRepository
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.core.UpdateCheckResult
import java.io.File

open class FakeAdbShellGateway(
    override var isSessionConnected: Boolean = true
) : AdbShellGateway {

    val executedCommands = mutableListOf<String>()
    var pairShouldSucceed: Boolean = true
    var connectShouldSucceed: Boolean = true
    var connectExceptionOverride: Throwable? = null
    override var hasPairedPreviously: Boolean = false
    var handler: (String) -> ShellResult = { ShellResult(0, "") }

    override suspend fun pairLocal(port: Int, pairingCode: String): Result<Boolean> =
        pairLocal(port, pairingCode, host = null)

    override suspend fun pairLocal(port: Int, pairingCode: String, host: String?): Result<Boolean> {
        val suffix = if (!host.isNullOrBlank()) "@$host" else ""
        executedCommands += "PAIR:$port:$pairingCode$suffix"
        return if (pairShouldSucceed) {
            hasPairedPreviously = true
            Result.success(true)
        } else {
            Result.failure(IllegalStateException("Pair failed"))
        }
    }

    override suspend fun connectLocal(port: Int?): Result<Boolean> =
        connectLocal(port, host = null)

    override suspend fun connectLocal(port: Int?, host: String?): Result<Boolean> {
        executedCommands += "CONNECT:${port ?: "auto"}"
        return if (connectShouldSucceed) {
            isSessionConnected = true
            hasPairedPreviously = true
            Result.success(true)
        } else {
            isSessionConnected = false
            Result.failure(connectExceptionOverride ?: IllegalStateException("Connect failed"))
        }
    }

    override suspend fun exec(command: String): ShellResult {
        if (!isSessionConnected) return ShellResult(-1, "", "Chưa kết nối Wireless ADB.")
        executedCommands += command
        return handler(command)
    }

    override suspend fun execBatch(commands: List<String>): ShellResult {
        if (!isSessionConnected) return ShellResult(-1, "", "Chưa kết nối Wireless ADB.")
        if (commands.isEmpty()) return ShellResult(0, "")
        executedCommands.addAll(commands)
        val joined = commands.joinToString(" && ")
        return handler(joined)
    }

    override fun disconnectSession() {
        isSessionConnected = false
        executedCommands += "DISCONNECT"
    }
}

class FakeDriverRepository(
    var result: DriverLoadResult
) : OemDriverRepository {
    var requestedBaseUrls = mutableListOf<String>()

    override suspend fun loadForDevice(device: DeviceInfo, baseUrl: String): DriverLoadResult {
        requestedBaseUrls += baseUrl
        return result
    }
}

class FakeUpdateRepository(
    var checkResult: UpdateCheckResult = UpdateCheckResult.UpToDate("1.1.0"),
    var downloadResult: ApkDownloadResult = ApkDownloadResult.Error("No binary configured")
) : AppUpdateRepository {
    var checkCalls = 0
    var downloadCalls = 0

    override suspend fun checkForUpdate(currentVersion: String, githubRepo: String): UpdateCheckResult {
        checkCalls++
        return checkResult
    }

    override suspend fun downloadAndVerifyApk(
        release: AppReleaseInfo,
        onProgress: (Float) -> Unit
    ): ApkDownloadResult {
        downloadCalls++
        onProgress(0.5f)
        onProgress(1.0f)
        return downloadResult
    }
}

object TestFixtures {
    fun device(
        manufacturer: String = "Xiaomi",
        brand: String = "Redmi",
        model: String = "23127PN0CC",
        sdkInt: Int = 34,
        firstApiLevel: Int = 34,
        romRegion: RomRegion = RomRegion.CN,
        isTablet: Boolean = false,
        hasGms: Boolean = true,
        isGmsSystemApp: Boolean = false
    ) = DeviceInfo(
        manufacturer = manufacturer,
        brand = brand,
        model = model,
        sdkInt = sdkInt,
        firstApiLevel = firstApiLevel,
        romRegion = romRegion,
        isTablet = isTablet,
        hasGms = hasGms,
        isGmsSystemApp = isGmsSystemApp
    )

    fun sampleBleTweak() = DriverTweak(
        id = "ble_scan_off",
        category = "battery",
        titleVi = "Tắt quét Bluetooth nền",
        titleEn = "Disable Background BLE Scan",
        descVi = "Tiết kiệm pin chờ",
        descEn = "Save standby battery",
        minSdk = 29,
        settings = listOf(DriverTweakSetting("global", "ble_scan_always_enabled", "0"))
    )

    fun xiaomiCnDriver(tweaks: List<DriverTweak> = emptyList()) = OemDriver(
        id = "xiaomi_cn",
        brand = "Xiaomi / Redmi (HyperOS CN)",
        gmsCapable = true,
        supportsLocaleForce = true,
        needsNotificationFix = true,
        limitations = listOf("Thong bao GMS dat ~90-95%"),
        autostartComponent = "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
        protectedPackages = setOf("com.miui.securitycenter", "com.miui.home", "com.xiaomi.xmsf"),
        tweaks = tweaks,
        bloatware = listOf(
            BloatwareEntry("com.miui.analytics", "MIUI Analytics", "Recommended", "Telemetry"),
            BloatwareEntry("com.xiaomi.joyose", "Joyose", "Advanced", "Game tuner")
        )
    )

    fun samsungGlobalDriver(tweaks: List<DriverTweak> = listOf(sampleBleTweak())) = OemDriver(
        id = "samsung_global",
        brand = "Samsung (One UI Global / VN)",
        gmsCapable = true,
        supportsLocaleForce = false,
        needsNotificationFix = false,
        limitations = listOf("May chinh hang da co san GMS"),
        autostartComponent = "com.samsung.android.lool/com.samsung.android.sm.ui.battery.BatteryActivity",
        protectedPackages = setOf("com.sec.android.app.launcher", "com.samsung.android.lool"),
        tweaks = tweaks,
        bloatware = listOf(
            BloatwareEntry("com.samsung.android.app.tips", "Samsung Tips", "Recommended", "Tips")
        )
    )

    fun huaweiCnDriver() = OemDriver(
        id = "huawei_cn",
        brand = "Huawei (HarmonyOS / EMUI)",
        gmsCapable = false,
        supportsLocaleForce = false,
        needsNotificationFix = false,
        limitations = listOf("KHONG co khung GMS goc"),
        autostartComponent = "com.huawei.systemmanager/com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
        protectedPackages = setOf("com.huawei.systemmanager", "com.huawei.android.launcher"),
        bloatware = listOf(
            BloatwareEntry("com.huawei.browser", "Huawei Browser", "Recommended", "Browser")
        )
    )
}
