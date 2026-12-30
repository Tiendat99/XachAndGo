package vn.xachandgo.adb.ui

import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SavedAppGroup
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.features.AppliedSystemInspection
import vn.xachandgo.adb.features.AuditRecommendation
import vn.xachandgo.adb.features.DeviceAuditReport
import vn.xachandgo.adb.features.DeviceAuditScanner
import vn.xachandgo.adb.features.DeviceCapabilities
import vn.xachandgo.adb.features.DeviceDiagnostics
import vn.xachandgo.adb.features.OptimizationEngine
import vn.xachandgo.adb.adb.ShellResult

internal data class BatchStep(
    val featureId: FeatureId? = null,
    val tweakId: String? = null,
    val touchesPackages: Boolean = false,
    val labelVi: String,
    val labelEn: String,
    val detail: String = "",
    val run: suspend () -> ShellResult
)

internal data class SyncedDeviceSnapshot(
    val inventory: vn.xachandgo.adb.features.PackageInventory?,
    val mergedNotifPackages: Set<String>,
    val inspection: AppliedSystemInspection?,
    val diagnostics: DeviceDiagnostics?,
    val snapshots: List<SnapshotEntry>,
    val frozenPackages: Set<String>,
    val restrictedPackages: Set<String>,
    val uninstalledUser0Packages: Set<String>,
    val capabilities: DeviceCapabilities,
    val unrestrictedHogs: Set<String>
)

internal class OptimizationSessionFlags(
    var artAppliedThisSession: Boolean = false,
    var bankingAppliedThisSession: Boolean = false,
    var trimCachesAppliedThisSession: Boolean = false,
    var fixedPerfAppliedThisSession: Boolean = false
)

/**
 * Pure state-mapping helpers for [MainUiState] snapshots, capabilities, and audit reports.
 */
internal object OptimizationStateMapper {

    fun extractSnapshotSets(snapshots: List<SnapshotEntry>): Triple<Set<String>, Set<String>, Set<String>> {
        val frozen = snapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
        val restricted = snapshots.filter { it.type == "app_standby" }.map { it.target }.toSet()
        val uninstalledU0 = snapshots.filter { it.type == "package_uninstall_user0" }.map { it.target }.toSet()
        return Triple(frozen, restricted, uninstalledU0)
    }

    fun buildCapabilities(
        device: DeviceInfo,
        inspection: AppliedSystemInspection?,
        diagnostics: DeviceDiagnostics?
    ): DeviceCapabilities {
        val supportedHz = inspection?.supportedRefreshRatesHz.orEmpty()
        val currentHz = inspection?.peakRefreshRate?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
        return DeviceCapabilities(
            supportedRefreshRatesHz = supportedHz,
            maxRefreshRateHz = supportedHz.maxOrNull(),
            currentRefreshRateHz = currentHz,
            supportsWindowBlurs = inspection?.windowBlursSupported ?: (device.sdkInt >= 31),
            supportsRamExpand = inspection?.ramExpandSupported ?: false,
            supportsCachedFreezer = device.sdkInt >= 30,
            supportsPhantomProcToggle = device.sdkInt >= 31,
            supportsEnhancedCpu = device.manufacturer.contains("samsung", ignoreCase = true),
            supportsSpeedMode = device.manufacturer.contains("xiaomi", ignoreCase = true) ||
                device.brand.contains("redmi", ignoreCase = true) ||
                device.brand.contains("poco", ignoreCase = true),
            supportsAggressiveDoze = device.sdkInt >= 30,
            freeStorageGb = diagnostics?.freeStorageGb,
            totalStorageGb = diagnostics?.totalStorageGb
        )
    }

    fun resolveNotificationTargets(
        state: MainUiState,
        extraPackages: Collection<String> = emptyList()
    ): List<String> = buildList {
        if (state.device.hasGms) add("com.google.android.gms")
        val selected = extraPackages.ifEmpty { state.selectedNotifPackages }
        val customPkgs = state.customNotifInput.split(",")
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
        (selected + customPkgs)
            .asSequence()
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
            .filter { state.installedPackages.isEmpty() || it in state.installedPackages }
            .forEach(::add)
        if (state.installedPackages.isNotEmpty()) {
            PopularAppsCatalog.autoDetectNotificationPackages(
                installedPackages = state.installedPackages,
                thirdPartyPackages = state.thirdPartyPackages,
                disabledPackages = state.disabledPackages + state.uninstalledUser0Packages
            ).forEach(::add)
        }
    }.distinct()

    fun computeAuditReport(state: MainUiState): DeviceAuditReport? {
        if (!state.isAdbConnected && state.installedPackages.isEmpty()) return null
        val notifTargets = resolveNotificationTargets(state)
        return DeviceAuditScanner.buildReport(
            device = state.device,
            driver = state.driver,
            preset = state.selectedPreset,
            capabilities = state.deviceCapabilities,
            installedPackages = state.installedPackages,
            thirdPartyPackages = state.thirdPartyPackages,
            disabledPackages = state.disabledPackages,
            frozenPackages = state.frozenPackages,
            restrictedPackages = state.restrictedPackages,
            uninstalledUser0Packages = state.uninstalledUser0Packages,
            prioritizedPackages = state.prioritizedPackages,
            notificationTargets = notifTargets,
            unrestrictedHogPackages = state.unrestrictedHogPackages,
            featureStatuses = state.featureStatuses,
            tweakStatuses = state.tweakStatuses,
            includeArt = state.includeArtInOneTap
        )
    }

    fun buildInitialState(
        engine: OptimizationEngine,
        device: DeviceInfo,
        isAdbConnected: Boolean,
        hasPairedPreviously: Boolean,
        bankingApplied: Boolean,
        snapshots: List<SnapshotEntry>,
        language: AppLanguage,
        themeMode: ThemeMode,
        selectedNotifPackages: Set<String>,
        savedAppGroups: List<SavedAppGroup>,
        includeArtInOneTap: Boolean
    ): MainUiState {
        val (frozen, restricted, uninstalledU0) = extractSnapshotSets(snapshots)
        return MainUiState(
            language = language,
            themeMode = themeMode,
            device = device,
            isAdbConnected = isAdbConnected,
            adbConnectionPhase = if (isAdbConnected) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
            hasPairedPreviously = hasPairedPreviously,
            bankingApplied = bankingApplied,
            adbStatusMessage = ConnectionController.buildAdbStatusText(isAdbConnected, 0, language),
            driverStatus = if (language == AppLanguage.VI) "Đang kiểm tra thiết bị..." else "Checking device...",
            featureStatuses = engine.buildOfflineStatuses(device, null),
            snapshots = snapshots,
            frozenPackages = frozen,
            restrictedPackages = restricted,
            uninstalledUser0Packages = uninstalledU0,
            selectedNotifPackages = selectedNotifPackages,
            savedAppGroups = savedAppGroups,
            includeArtInOneTap = includeArtInOneTap
        )
    }

    fun clearLiveDeviceState(state: MainUiState): MainUiState = state.copy(
        installedPackages = emptySet(),
        disabledPackages = emptySet(),
        frozenPackages = emptySet(),
        uninstalledUser0Packages = emptySet(),
        thirdPartyPackages = emptySet(),
        restrictedPackages = emptySet(),
        prioritizedPackages = emptySet(),
        unrestrictedHogPackages = emptySet(),
        diagnostics = null,
        auditReport = null,
        featureStatuses = emptyMap(),
        discoveredPairingPort = null,
        discoveredConnectPort = null,
        activeRefreshRateMinHz = null,
        activeRefreshRatePeakHz = null
    )

    fun mergeAvailabilityWithExisting(
        engine: OptimizationEngine,
        flags: OptimizationSessionFlags,
        existing: Map<FeatureId, FeatureStatus>,
        device: DeviceInfo,
        driver: OemDriver
    ): Map<FeatureId, FeatureStatus> {
        val base = engine.buildOfflineStatuses(
            device,
            driver,
            flags.artAppliedThisSession,
            flags.bankingAppliedThisSession,
            flags.trimCachesAppliedThisSession,
            flags.fixedPerfAppliedThisSession
        )
        return base.mapValues { (id, defaultStatus) ->
            val old = existing[id]
            when {
                defaultStatus.phase == ApplyPhase.UNAVAILABLE -> defaultStatus
                old != null && old.phase != ApplyPhase.UNAVAILABLE -> old
                else -> defaultStatus
            }
        }
    }

    fun applySyncedState(
        engine: OptimizationEngine,
        flags: OptimizationSessionFlags,
        state: MainUiState,
        synced: SyncedDeviceSnapshot,
        preserveStepStatuses: List<BatchStep> = emptyList(),
        connectedNow: Boolean = state.isAdbConnected
    ): MainUiState {
        val inspection = synced.inspection
        val baseFeatures = (inspection?.featureStatuses ?: state.featureStatuses).toMutableMap()
        val baseTweaks = (inspection?.tweakStatuses ?: state.tweakStatuses).toMutableMap()

        preserveStepStatuses.forEach { step ->
            step.featureId?.let { fid ->
                val curEntry = state.featureStatuses[fid]
                val inspectedEntry = baseFeatures[fid]
                if (curEntry?.phase == ApplyPhase.FAILED ||
                    (inspection == null && curEntry?.phase == ApplyPhase.APPLIED) ||
                    (inspection != null && curEntry?.phase == ApplyPhase.APPLIED && inspectedEntry == null)
                ) {
                    baseFeatures[fid] = curEntry
                }
            }
            step.tweakId?.let { tid ->
                val curEntry = state.tweakStatuses[tid]
                val inspectedEntry = baseTweaks[tid]
                if (curEntry?.phase == ApplyPhase.FAILED ||
                    (inspection == null && curEntry?.phase == ApplyPhase.APPLIED) ||
                    (inspection != null && curEntry?.phase == ApplyPhase.APPLIED && inspectedEntry == null)
                ) {
                    baseTweaks[tid] = curEntry
                }
            }
        }

        val driver = state.driver
        val offlineMergedFeatures = if (inspection == null && driver != null && !connectedNow) {
            mergeAvailabilityWithExisting(engine, flags, baseFeatures, state.device, driver)
        } else baseFeatures

        val tweakStatuses = if (inspection != null) {
            baseTweaks
        } else if (state.tweakStatuses.isEmpty() && driver != null) {
            engine.buildOfflineTweakStatuses(state.device, driver)
        } else {
            baseTweaks
        }

        return state.copy(
            diagnostics = synced.diagnostics ?: state.diagnostics,
            deviceCapabilities = synced.capabilities,
            unrestrictedHogPackages = synced.unrestrictedHogs,
            snapshots = synced.snapshots,
            frozenPackages = synced.frozenPackages,
            restrictedPackages = synced.restrictedPackages,
            uninstalledUser0Packages = synced.uninstalledUser0Packages,
            selectedNotifPackages = synced.mergedNotifPackages,
            installedPackages = synced.inventory?.allPackages ?: state.installedPackages,
            disabledPackages = synced.inventory?.disabledPackages ?: state.disabledPackages,
            thirdPartyPackages = synced.inventory?.thirdPartyPackages ?: state.thirdPartyPackages,
            prioritizedPackages = inspection?.whitelistedPackages ?: state.prioritizedPackages,
            featureStatuses = offlineMergedFeatures,
            tweakStatuses = tweakStatuses,
            activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
            activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
            activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: state.activeRefreshRateLabel,
            activeRefreshRateMinHz = inspection?.minRefreshRate?.takeIf { it.isNotBlank() } ?: state.activeRefreshRateMinHz,
            activeRefreshRatePeakHz = inspection?.peakRefreshRate?.takeIf { it.isNotBlank() } ?: state.activeRefreshRatePeakHz
        )
    }

    fun buildPresetBatchSteps(
        engine: OptimizationEngine,
        state: MainUiState,
        preset: OptimizationPreset,
        notifTargets: List<String>,
        debloatTargets: List<BloatwareEntry>,
        includeArt: Boolean
    ): List<BatchStep> = OptimizationStepBuilders.buildPresetBatchSteps(
        engine, state, preset, notifTargets, debloatTargets, includeArt
    )

    fun buildAuditBatchSteps(
        engine: OptimizationEngine,
        curState: MainUiState,
        todo: List<AuditRecommendation>,
        notifTargets: List<String>
    ): List<BatchStep> = OptimizationStepBuilders.buildAuditBatchSteps(engine, curState, todo, notifTargets)

    fun collectBatchDebloatTargets(state: MainUiState): List<BloatwareEntry> {
        val driver = state.driver
        return if (state.installedPackages.isEmpty() && driver != null) {
            driver.bloatware.filter { entry ->
                entry.removal.equals("Recommended", ignoreCase = true) &&
                    entry.pkg !in state.disabledPackages &&
                    entry.pkg !in state.uninstalledUser0Packages &&
                    entry.pkg !in state.frozenPackages
            }
        } else {
            PresetStepBuilder.collectDebloatTargets(state)
        }
    }

    fun collectManagedAppSnapshots(state: MainUiState): List<SnapshotEntry> {
        val snapEntries = state.snapshots.filter { it.type in PresetStepBuilder.PACKAGE_SNAPSHOT_TYPES }.toMutableList()
        val covered = snapEntries.map { it.type to it.target }.toMutableSet()
        fun addMissing(type: String, idPrefix: String, previousValue: String, packages: Set<String>) {
            packages.forEach { pkg ->
                val key = type to pkg
                if (key !in covered) {
                    snapEntries += SnapshotEntry("${idPrefix}_$pkg", type, pkg, previousValue, 0L)
                    covered += key
                }
            }
        }
        addMissing("package_uninstall_user0", "uninstall_u0", "installed", state.uninstalledUser0Packages)
        addMissing("package_disable", "disable", "enabled", state.disabledPackages - state.uninstalledUser0Packages)
        addMissing("package_suspend", "suspend", "unsuspended", state.frozenPackages)
        addMissing("app_standby", "standby", "active", state.restrictedPackages)
        return snapEntries
    }

    fun buildRestoreManagedAppsSteps(
        engine: OptimizationEngine,
        snapEntries: List<SnapshotEntry>
    ): List<BatchStep> = OptimizationStepBuilders.buildRestoreManagedAppsSteps(engine, snapEntries)

    fun buildRollbackAllSteps(
        engine: OptimizationEngine,
        flags: OptimizationSessionFlags,
        targets: List<SnapshotEntry>
    ): List<BatchStep> = OptimizationStepBuilders.buildRollbackAllSteps(engine, flags, targets)

    fun resolveTrackedStatus(
        res: ShellResult,
        targetPhaseOnSuccess: ApplyPhase,
        inspectedEntry: FeatureStatus?,
        verificationRan: Boolean,
        featureId: FeatureId?,
        tweakId: String?,
        successDetail: String,
        errMsg: String,
        driver: OemDriver?,
        lang: AppLanguage
    ): FeatureStatus = if (res.isSuccess) {
        if (targetPhaseOnSuccess == ApplyPhase.NOT_APPLIED) {
            val resolvedPhase = if (inspectedEntry?.phase == ApplyPhase.UNAVAILABLE) {
                ApplyPhase.UNAVAILABLE
            } else ApplyPhase.NOT_APPLIED
            FeatureStatus(
                phase = resolvedPhase,
                detail = inspectedEntry?.detail?.takeIf { it.isNotBlank() } ?: successDetail,
                verifiedFromDevice = inspectedEntry?.verifiedFromDevice == true,
                updatedAtMs = System.currentTimeMillis()
            )
        } else {
            val confirmed = inspectedEntry?.phase == ApplyPhase.APPLIED
            val finalPhase = if (verificationRan && !confirmed && featureId != FeatureId.BANKING_HIDE_ADB) {
                inspectedEntry!!.phase
            } else {
                ApplyPhase.APPLIED
            }
            FeatureStatus(
                phase = finalPhase,
                detail = if (confirmed && !inspectedEntry?.detail.isNullOrBlank()) inspectedEntry!!.detail else successDetail,
                verifiedFromDevice = confirmed,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    } else {
        val failDetail = if (tweakId != null) {
            UiErrorFormatter.enrichSecurityExceptionHint(errMsg, driver, lang)
        } else errMsg
        FeatureStatus(
            phase = ApplyPhase.FAILED,
            detail = failDetail,
            verifiedFromDevice = false,
            updatedAtMs = System.currentTimeMillis()
        )
    }
}
