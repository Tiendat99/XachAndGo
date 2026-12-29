package vn.xachandgo.adb.features

import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus

data class PackageInventory(
    val allPackages: Set<String> = emptySet(),
    val enabledPackages: Set<String> = emptySet(),
    val disabledPackages: Set<String> = emptySet(),
    val thirdPartyPackages: Set<String> = emptySet()
)

data class DeviceDiagnostics(
    val batteryLevel: Int? = null,
    val batteryTempC: Double? = null,
    val freeStorageGb: Double? = null,
    val totalStorageGb: Double? = null,
    val freeRamMb: Long? = null,
    val totalRamMb: Long? = null,
    val currentDensity: Int? = null,
    val physicalDensity: Int? = null,
    val adbEnabled: Boolean = true,
    val devOptionsEnabled: Boolean = true
)

data class AppliedSystemInspection(
    val privateDnsMode: String = "",
    val privateDnsHost: String = "",
    val windowScale: String = "",
    val transitionScale: String = "",
    val animatorScale: String = "",
    val systemLocales: String = "",
    val minRefreshRate: String = "",
    val peakRefreshRate: String = "",
    val supportedRefreshRatesHz: List<Int> = emptyList(),
    val windowBlursDisabled: Boolean = false,
    val windowBlursSupported: Boolean = true,
    val ramExpandSizeMb: String = "",
    val ramExpandSupported: Boolean = false,
    val captivePortalMode: String = "",
    val aggressiveDoze: Boolean = false,
    val currentDensity: Int? = null,
    val physicalDensity: Int? = null,
    val whitelistedPackages: Set<String> = emptySet(),
    val adbEnabled: String = "",
    val devOptionsEnabled: String = "",
    val featureStatuses: Map<FeatureId, FeatureStatus> = emptyMap(),
    val tweakStatuses: Map<String, FeatureStatus> = emptyMap()
)

/**
 * Facade executing fail-closed, snapshot-backed optimizations over standalone Wireless ADB.
 * Delegates domain logic to [PackageEngine], [SystemSettingsEngine], [DiagnosticsEngine], and [RollbackEngine].
 */
class OptimizationEngine(
    private val adb: AdbShellGateway,
    private val snapshots: SnapshotManager,
    private val dexoptTimeoutMs: Long = DEFAULT_DEXOPT_TIMEOUT_MS
) {
    private val packageEngine = PackageEngine(adb, snapshots)
    private val systemSettingsEngine = SystemSettingsEngine(adb, snapshots, dexoptTimeoutMs)
    private val diagnosticsEngine = DiagnosticsEngine(adb)
    private val rollbackEngine = RollbackEngine(adb, snapshots)

    companion object {
        private const val DEFAULT_DEXOPT_TIMEOUT_MS = 180_000L
    }

    suspend fun queryPackageInventory(): PackageInventory =
        packageEngine.queryPackageInventory()

    suspend fun probeUnrestrictedPackages(candidates: List<String>): Set<String> =
        packageEngine.probeUnrestrictedPackages(candidates)

    suspend fun readDeviceDiagnostics(
        knownInspection: AppliedSystemInspection? = null
    ): DeviceDiagnostics =
        diagnosticsEngine.readDeviceDiagnostics(knownInspection)

    fun needsNotificationFix(device: DeviceInfo, driver: OemDriver?): Boolean =
        diagnosticsEngine.needsNotificationFix(device, driver)

    suspend fun inspectAppliedFeatures(
        device: DeviceInfo,
        driver: OemDriver?,
        notificationTargets: List<String>,
        artAlreadyApplied: Boolean = false,
        bankingAlreadyApplied: Boolean = false,
        trimCachesAlreadyApplied: Boolean = false,
        fixedPerfAlreadyApplied: Boolean = false,
        onProgress: ((completed: Int, total: Int, stepLabel: String) -> Unit)? = null
    ): AppliedSystemInspection =
        diagnosticsEngine.inspectAppliedFeatures(
            device = device,
            driver = driver,
            notificationTargets = notificationTargets,
            artAlreadyApplied = artAlreadyApplied,
            bankingAlreadyApplied = bankingAlreadyApplied,
            trimCachesAlreadyApplied = trimCachesAlreadyApplied,
            fixedPerfAlreadyApplied = fixedPerfAlreadyApplied,
            onProgress = onProgress
        )

    fun buildOfflineStatuses(
        device: DeviceInfo,
        driver: OemDriver?,
        artAlreadyApplied: Boolean = false,
        bankingAlreadyApplied: Boolean = false,
        trimCachesAlreadyApplied: Boolean = false,
        fixedPerfAlreadyApplied: Boolean = false
    ): Map<FeatureId, FeatureStatus> =
        diagnosticsEngine.buildOfflineStatuses(
            device = device,
            driver = driver,
            artAlreadyApplied = artAlreadyApplied,
            bankingAlreadyApplied = bankingAlreadyApplied,
            trimCachesAlreadyApplied = trimCachesAlreadyApplied,
            fixedPerfAlreadyApplied = fixedPerfAlreadyApplied
        )

    fun buildOfflineTweakStatuses(
        device: DeviceInfo,
        driver: OemDriver?
    ): Map<String, FeatureStatus> =
        diagnosticsEngine.buildOfflineTweakStatuses(device, driver)

    suspend fun fixGmsNotifications(
        device: DeviceInfo,
        driver: OemDriver?,
        packages: List<String>
    ): ShellResult =
        packageEngine.fixGmsNotifications(device, driver, packages)

    suspend fun disableBloatwareSafe(
        device: DeviceInfo,
        driver: OemDriver?,
        entry: BloatwareEntry
    ): ShellResult =
        packageEngine.disableBloatwareSafe(device, driver, entry)

    suspend fun suspendPackageSafe(
        device: DeviceInfo,
        driver: OemDriver?,
        pkg: String
    ): ShellResult =
        packageEngine.suspendPackageSafe(device, driver, pkg)

    suspend fun setPrivateDns(device: DeviceInfo, driver: OemDriver?, hostname: String): ShellResult =
        systemSettingsEngine.setPrivateDns(device, driver, hostname)

    suspend fun setAnimationScale(device: DeviceInfo, driver: OemDriver?, scale: String): ShellResult =
        systemSettingsEngine.setAnimationScale(device, driver, scale)

    suspend fun forceLocaleVi(device: DeviceInfo, driver: OemDriver?): ShellResult =
        systemSettingsEngine.forceLocaleVi(device, driver)

    suspend fun applyDriverTweak(
        device: DeviceInfo,
        driver: OemDriver?,
        tweak: DriverTweak
    ): ShellResult =
        systemSettingsEngine.applyDriverTweak(device, driver, tweak)

    suspend fun runArtDexopt(device: DeviceInfo, driver: OemDriver?): ShellResult =
        systemSettingsEngine.runArtDexopt(device, driver)

    suspend fun hideAdbForBanking(device: DeviceInfo, driver: OemDriver?): ShellResult =
        systemSettingsEngine.hideAdbForBanking(device, driver)

    suspend fun setWindowBlursDisabled(device: DeviceInfo, driver: OemDriver?, disable: Boolean): ShellResult =
        systemSettingsEngine.setWindowBlursDisabled(device, driver, disable)

    suspend fun setRamExpandSize(device: DeviceInfo, driver: OemDriver?, sizeMb: String): ShellResult =
        systemSettingsEngine.setRamExpandSize(device, driver, sizeMb)

    suspend fun setCaptivePortalMode(device: DeviceInfo, driver: OemDriver?, mode: String): ShellResult =
        systemSettingsEngine.setCaptivePortalMode(device, driver, mode)

    suspend fun setRefreshRate(device: DeviceInfo, driver: OemDriver?, minHz: String, peakHz: String): ShellResult =
        systemSettingsEngine.setRefreshRate(device, driver, minHz, peakHz)

    suspend fun setDisplayDensity(device: DeviceInfo, driver: OemDriver?, density: String): ShellResult =
        systemSettingsEngine.setDisplayDensity(device, driver, density)

    suspend fun setFixedPerformanceMode(device: DeviceInfo, driver: OemDriver?, enabled: Boolean): ShellResult =
        systemSettingsEngine.setFixedPerformanceMode(device, driver, enabled)

    suspend fun trimAllAppCaches(device: DeviceInfo, driver: OemDriver?): ShellResult =
        systemSettingsEngine.trimAllAppCaches(device, driver)

    suspend fun setAppStandbyRestriction(
        device: DeviceInfo,
        driver: OemDriver?,
        pkg: String,
        restricted: Boolean
    ): ShellResult =
        packageEngine.setAppStandbyRestriction(device, driver, pkg, restricted)

    suspend fun setAggressiveDoze(device: DeviceInfo, driver: OemDriver?, enable: Boolean): ShellResult =
        systemSettingsEngine.setAggressiveDoze(device, driver, enable)

    suspend fun grantRestrictedSettings(device: DeviceInfo, driver: OemDriver?, pkg: String): ShellResult =
        packageEngine.grantRestrictedSettings(device, driver, pkg)

    suspend fun rollback(entry: SnapshotEntry): ShellResult =
        rollbackEngine.rollback(entry)
}
