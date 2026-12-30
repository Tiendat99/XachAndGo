package vn.xachandgo.adb.ui

import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.JunkCategory
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.features.DeviceAuditScanner

internal object PresetStepBuilder {

    val DEFAULT_NOTIF_PACKAGES: Set<String> = setOf("com.zing.zalo", "com.facebook.orca")

    val PACKAGE_SNAPSHOT_TYPES: Set<String> = setOf(
        "package_disable",
        "package_uninstall_user0",
        "package_suspend",
        "app_standby"
    )

    sealed interface StepSpec {
        data class Feature(val featureId: FeatureId) : StepSpec
        data class Tweak(val tweak: DriverTweak) : StepSpec
        data object DebloatMilestone : StepSpec
    }

    fun matchesPreset(tweak: DriverTweak, preset: OptimizationPreset): Boolean {
        if (tweak.id in DeviceAuditScanner.BUILTIN_COVERED_TWEAK_IDS) return false
        return when (preset) {
            OptimizationPreset.RECOMMENDED -> tweak.recommendedDefault
            OptimizationPreset.BATTERY -> tweak.recommendedDefault || tweak.category == "battery"
            OptimizationPreset.SMOOTH -> tweak.recommendedDefault || tweak.category == "performance" || tweak.category == "display"
        }
    }

    fun collectDebloatTargets(state: MainUiState): List<BloatwareEntry> {
        if (state.installedPackages.isEmpty()) return emptyList()
        val driver = state.driver
        val driverTargets = driver?.bloatware.orEmpty().filter { entry ->
            entry.removal.equals("Recommended", ignoreCase = true) &&
                entry.pkg in state.installedPackages &&
                entry.pkg !in state.disabledPackages &&
                entry.pkg !in state.uninstalledUser0Packages &&
                entry.pkg !in state.frozenPackages
        }
        val alreadyListed = driverTargets.mapTo(mutableSetOf()) { it.pkg }
        val universalTargets = SmartJunkCatalog.scanInstalledJunk(
            installedPackages = state.installedPackages,
            thirdPartyPackages = state.thirdPartyPackages,
            disabledPackages = state.disabledPackages,
            frozenPackages = state.frozenPackages,
            uninstalledUser0Packages = state.uninstalledUser0Packages,
            driver = driver
        ).filter { it.category == JunkCategory.SAFE_BLOAT && it.pkg !in alreadyListed }
            .map { BloatwareEntry(it.pkg, it.label, "Recommended", it.reasonVi) }
        return driverTargets + universalTargets
    }

    /**
     * Single source of truth for both [MainUiState.pendingCountForPreset] and preset batch step execution.
     */
    fun pendingSpecsForPreset(
        state: MainUiState,
        preset: OptimizationPreset,
        includeArt: Boolean,
        includeNotifWhenUnwhitelisted: Boolean = false,
        debloatPendingOverride: Boolean? = null
    ): List<StepSpec> = buildList {
        val coreFeatures = state.coreOptimizeFeatures
        coreFeatures.forEach { fid ->
            if (fid == FeatureId.PRIVATE_DNS) return@forEach
            val applied = state.featureStatuses[fid]?.phase == ApplyPhase.APPLIED
            if (!applied || (fid == FeatureId.NOTIFICATIONS && includeNotifWhenUnwhitelisted)) {
                add(StepSpec.Feature(fid))
            }
        }
        state.applicableTweaks
            .filter { matchesPreset(it, preset) }
            .filter { state.tweakStatuses[it.id]?.phase != ApplyPhase.APPLIED }
            .forEach { add(StepSpec.Tweak(it)) }

        val debloatPending = debloatPendingOverride
            ?: (state.hasDebloatMilestone && state.recommendedDebloatCandidatesCount > 0)
        if (debloatPending) {
            add(StepSpec.DebloatMilestone)
        }
        if (preset == OptimizationPreset.BATTERY && state.device.sdkInt >= 30 &&
            state.featureStatuses[FeatureId.AGGRESSIVE_DOZE]?.phase != ApplyPhase.APPLIED
        ) {
            add(StepSpec.Feature(FeatureId.AGGRESSIVE_DOZE))
        }
        if (preset == OptimizationPreset.SMOOTH &&
            state.deviceCapabilities.recommendedSmoothHz() != null &&
            state.featureStatuses[FeatureId.REFRESH_RATE]?.phase != ApplyPhase.APPLIED
        ) {
            add(StepSpec.Feature(FeatureId.REFRESH_RATE))
        }
        if ((preset == OptimizationPreset.BATTERY || preset == OptimizationPreset.SMOOTH) &&
            state.featureStatuses[FeatureId.TRIM_CACHES]?.phase != ApplyPhase.APPLIED
        ) {
            add(StepSpec.Feature(FeatureId.TRIM_CACHES))
        }
        if (includeArt && state.featureStatuses[FeatureId.ART_DEXOPT]?.phase != ApplyPhase.APPLIED) {
            add(StepSpec.Feature(FeatureId.ART_DEXOPT))
        }
    }

    fun pendingCountForPreset(
        state: MainUiState,
        preset: OptimizationPreset,
        includeArt: Boolean
    ): Int = pendingSpecsForPreset(
        state = state,
        preset = preset,
        includeArt = includeArt,
        includeNotifWhenUnwhitelisted = false,
        debloatPendingOverride = null
    ).size
}
