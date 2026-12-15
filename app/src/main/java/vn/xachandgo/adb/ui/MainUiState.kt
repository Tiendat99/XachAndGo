package vn.xachandgo.adb.ui

import vn.xachandgo.adb.BuildConfig
import vn.xachandgo.adb.adb.AdbSetupReadiness
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.SavedAppGroup
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.features.AuditRecommendation
import vn.xachandgo.adb.features.DeviceAuditReport
import vn.xachandgo.adb.features.DeviceCapabilities
import vn.xachandgo.adb.features.DeviceDiagnostics
import java.io.File

enum class AppLanguage(val code: String) {
    VI("vi"),
    EN("en")
}

enum class MainTab {
    HOME,
    TWEAKS,
    APPS,
    SETTINGS
}

enum class OptimizationPreset {
    RECOMMENDED,
    BATTERY,
    SMOOTH
}

enum class TweakCategoryFilter {
    ALL,
    NOTIFICATIONS,
    DISPLAY_SMOOTH,
    BATTERY_BACKGROUND,
    PRIVACY_NETWORK,
    CN_BANKING
}

enum class ErrorSuggestedAction {
    NONE,
    OPEN_DEV_OPTIONS,
    OPEN_PAIRING,
    RELOAD_DRIVER
}

enum class ThemeMode(val code: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromCode(code: String?): ThemeMode = when (code) {
            LIGHT.code -> LIGHT
            DARK.code -> DARK
            else -> SYSTEM
        }
    }
}

enum class AdbConnectionPhase {
    DISCONNECTED,
    DISCOVERING,
    PAIRING,
    CONNECTING,
    VERIFYING,
    CONNECTED,
    PAIRING_REQUIRED,
    ERROR
}

enum class FeatureId {
    NOTIFICATIONS,
    PRIVATE_DNS,
    ANIMATION_SCALE,
    FORCE_LOCALE_VI,
    ART_DEXOPT,
    BANKING_HIDE_ADB,
    REFRESH_RATE,
    DISABLE_WINDOW_BLURS,
    TRIM_CACHES,
    AGGRESSIVE_DOZE,
    FIXED_PERFORMANCE,
    DISPLAY_DENSITY,
    RAM_PLUS_OFF,
    CAPTIVE_PORTAL_OFF
}

enum class ApplyPhase {
    NOT_APPLIED,
    APPLYING,
    APPLIED,
    FAILED,
    UNAVAILABLE
}

data class FeatureStatus(
    val phase: ApplyPhase = ApplyPhase.NOT_APPLIED,
    val detail: String = "",
    val verifiedFromDevice: Boolean = false,
    val updatedAtMs: Long = 0L
)

data class OperationProgress(
    val title: String,
    val currentStepLabel: String = "",
    val completedSteps: Int = 0,
    val totalSteps: Int = 0,
    val isIndeterminate: Boolean = totalSteps <= 0
) {
    val percent: Int
        get() = if (totalSteps > 0) ((completedSteps * 100) / totalSteps).coerceIn(0, 100) else 0

    val fraction: Float
        get() = if (totalSteps > 0) (completedSteps.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f) else 0f
}

data class AppErrorInfo(
    val title: String,
    val message: String,
    val technicalDetails: String = "",
    val suggestedAction: ErrorSuggestedAction = ErrorSuggestedAction.NONE,
    val source: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val latestVersion: String) : UpdateUiState
    data class Available(val release: AppReleaseInfo) : UpdateUiState
    data class Downloading(val release: AppReleaseInfo, val progress: Float) : UpdateUiState
    data class ReadyToInstall(
        val release: AppReleaseInfo,
        val apkFile: File,
        val sha256Verified: Boolean,
        val signatureMatchesInstalled: Boolean = true,
        val installedCertSha256: String? = null,
        val downloadedCertSha256: String? = null
    ) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

enum class LogSeverity {
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}

data class LogEntry(
    val timestamp: String,
    val severity: LogSeverity,
    val message: String
) {
    fun formattedLine(): String = "[$timestamp] [${severity.name}] $message"
}

data class MainUiState(
    val language: AppLanguage = AppLanguage.VI,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val device: DeviceInfo,
    val isAdbConnected: Boolean = false,
    val adbConnectionPhase: AdbConnectionPhase = if (isAdbConnected) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
    val hasPairedPreviously: Boolean = false,
    val adbSetupReadiness: AdbSetupReadiness = AdbSetupReadiness(),
    val bankingApplied: Boolean = false,
    val isBusy: Boolean = false,
    val isDriverLoading: Boolean = false,
    val operationProgress: OperationProgress? = null,
    val selectedPreset: OptimizationPreset = OptimizationPreset.RECOMMENDED,
    val isNotificationPairingActive: Boolean = false,
    val discoveredPairingPort: Int? = null,
    val discoveredConnectPort: Int? = null,
    val adbStatusMessage: String = "",
    val driverBaseUrl: String = BuildConfig.DRIVER_BASE_URL,
    val driverStatus: String = "",
    val driverError: Boolean = false,
    val driver: OemDriver? = null,
    val diagnostics: DeviceDiagnostics? = null,
    val deviceCapabilities: DeviceCapabilities = DeviceCapabilities(),
    val unrestrictedHogPackages: Set<String> = emptySet(),
    val auditReport: DeviceAuditReport? = null,
    val deselectedRecommendationIds: Set<String> = emptySet(),
    val customSelectedRecommendationIds: Set<String> = emptySet(),
    val showAllHardwareTweaks: Boolean = false,
    val installedPackages: Set<String> = emptySet(),
    val enabledPackages: Set<String> = emptySet(),
    val disabledPackages: Set<String> = emptySet(),
    val uninstalledUser0Packages: Set<String> = emptySet(),
    val thirdPartyPackages: Set<String> = emptySet(),
    val frozenPackages: Set<String> = emptySet(),
    val restrictedPackages: Set<String> = emptySet(),
    val prioritizedPackages: Set<String> = emptySet(),
    val selectedNotifPackages: Set<String> = setOf("com.zing.zalo", "com.facebook.orca"),
    val savedAppGroups: List<SavedAppGroup> = emptyList(),
    val customNotifInput: String = "",
    val includeArtInOneTap: Boolean = false,
    val featureStatuses: Map<FeatureId, FeatureStatus> = emptyMap(),
    val tweakStatuses: Map<String, FeatureStatus> = emptyMap(),
    val activeDnsHost: String = "",
    val activeAnimationScale: String = "",
    val activeRefreshRateLabel: String = "",
    val activeDensityLabel: String = "",
    val activeError: AppErrorInfo? = null,
    val lastSuccessBanner: String? = null,
    val updateState: UpdateUiState = UpdateUiState.Idle,
    val snapshots: List<SnapshotEntry> = emptyList(),
    val logEntries: List<LogEntry> = emptyList()
) {
    val logs: List<String>
        get() = logEntries.map { it.formattedLine() }
    /**
     * Core optimizations applicable to this exact device & ROM (omits UNAVAILABLE items such as
     * CN notification fixes on Global phones or vi-VN locale forcing on Global ROMs).
     */
    val coreOptimizeFeatures: List<FeatureId>
        get() = listOf(
            FeatureId.NOTIFICATIONS,
            FeatureId.PRIVATE_DNS,
            FeatureId.ANIMATION_SCALE,
            FeatureId.FORCE_LOCALE_VI
        ).filter { (featureStatuses[it]?.phase ?: ApplyPhase.NOT_APPLIED) != ApplyPhase.UNAVAILABLE }

    val applicableTweaks: List<DriverTweak>
        get() = (driver?.tweaks ?: emptyList()).filter { device.sdkInt >= it.minSdk }

    val recommendedTweaks: List<DriverTweak>
        get() = applicableTweaks.filter { it.recommendedDefault && it.id != "disable_window_blurs" }

    val effectiveSelectedRecommendations: List<AuditRecommendation>
        get() = auditReport?.recommendations.orEmpty().filter { rec ->
            !rec.isApplied && (
                (rec.defaultSelected && rec.id !in deselectedRecommendationIds) ||
                    (!rec.defaultSelected && rec.id in customSelectedRecommendationIds)
                )
        }

    fun isRecommendationSelected(rec: AuditRecommendation): Boolean =
        if (rec.isApplied) true
        else if (rec.defaultSelected) rec.id !in deselectedRecommendationIds
        else rec.id in customSelectedRecommendationIds

    val detectedUniversalSafeJunkCount: Int
        get() = auditReport?.safeJunkCount ?: recommendedDebloatCandidatesCount

    val detectedBatteryHogsCount: Int
        get() = auditReport?.batteryHogCount ?: SmartJunkCatalog.scanBatteryHogs(
            installedPackages = installedPackages,
            disabledPackages = disabledPackages,
            frozenPackages = frozenPackages,
            restrictedPackages = restrictedPackages
        ).size

    val coreAppliedCount: Int
        get() = coreOptimizeFeatures.count { featureStatuses[it]?.phase == ApplyPhase.APPLIED }

    val coreTotalCount: Int
        get() = coreOptimizeFeatures.size

    val tweaksAppliedCount: Int
        get() = recommendedTweaks.count { tweakStatuses[it.id]?.phase == ApplyPhase.APPLIED }

    val tweaksTotalCount: Int
        get() = recommendedTweaks.size

    val recommendedDebloatCandidatesCount: Int
        get() = driver?.bloatware?.count { entry ->
            entry.removal.equals("Recommended", ignoreCase = true) &&
                (installedPackages.isEmpty() || entry.pkg in installedPackages) &&
                entry.pkg !in disabledPackages &&
                entry.pkg !in uninstalledUser0Packages &&
                entry.pkg !in frozenPackages
        } ?: 0

    val recommendedDebloatTotalCount: Int
        get() = driver?.bloatware?.count { entry ->
            entry.removal.equals("Recommended", ignoreCase = true) &&
                (installedPackages.isEmpty() ||
                    entry.pkg in installedPackages ||
                    entry.pkg in uninstalledUser0Packages)
        } ?: 0

    val recommendedDebloatAppliedCount: Int
        get() = driver?.bloatware?.count { entry ->
            entry.removal.equals("Recommended", ignoreCase = true) &&
                (entry.pkg in disabledPackages ||
                    entry.pkg in uninstalledUser0Packages ||
                    entry.pkg in frozenPackages)
        } ?: 0

    fun pendingCountForPreset(
        preset: OptimizationPreset = selectedPreset,
        includeArt: Boolean = includeArtInOneTap
    ): Int {
        var pending = coreOptimizeFeatures.count { featureStatuses[it]?.phase != ApplyPhase.APPLIED }
        pending += applicableTweaks.count { tweak ->
            val matchesPreset = when (preset) {
                OptimizationPreset.RECOMMENDED -> tweak.recommendedDefault
                OptimizationPreset.BATTERY -> tweak.recommendedDefault || tweak.category == "battery"
                OptimizationPreset.SMOOTH -> tweak.recommendedDefault || tweak.category == "performance" || tweak.category == "display"
            }
            matchesPreset && tweakStatuses[tweak.id]?.phase != ApplyPhase.APPLIED
        }
        if (hasDebloatMilestone && recommendedDebloatCandidatesCount > 0) {
            pending += 1
        }
        if (preset == OptimizationPreset.BATTERY && device.sdkInt >= 30 &&
            featureStatuses[FeatureId.AGGRESSIVE_DOZE]?.phase != ApplyPhase.APPLIED
        ) {
            pending += 1
        }
        if (preset == OptimizationPreset.SMOOTH &&
            featureStatuses[FeatureId.REFRESH_RATE]?.phase != ApplyPhase.APPLIED
        ) {
            pending += 1
        }
        if ((preset == OptimizationPreset.BATTERY || preset == OptimizationPreset.SMOOTH) &&
            featureStatuses[FeatureId.TRIM_CACHES]?.phase != ApplyPhase.APPLIED
        ) {
            pending += 1
        }
        if (includeArt && featureStatuses[FeatureId.ART_DEXOPT]?.phase != ApplyPhase.APPLIED) {
            pending += 1
        }
        return pending
    }

    val hasDebloatMilestone: Boolean
        get() = driver != null &&
            (!isAdbConnected || installedPackages.isNotEmpty()) &&
            recommendedDebloatTotalCount > 0

    val isDebloatMilestoneDone: Boolean
        get() = hasDebloatMilestone &&
            installedPackages.isNotEmpty() &&
            recommendedDebloatCandidatesCount == 0

    val totalOptimizationCount: Int
        get() = coreTotalCount + tweaksTotalCount + (if (hasDebloatMilestone) 1 else 0)

    val appliedOptimizationCount: Int
        get() = coreAppliedCount + tweaksAppliedCount + (if (isDebloatMilestoneDone) 1 else 0)

    val appliedPercent: Int
        get() = if (totalOptimizationCount == 0) {
            0
        } else {
            ((appliedOptimizationCount * 100) / totalOptimizationCount).coerceIn(0, 100)
        }

    val debloatRecommendedPercent: Int
        get() = if (recommendedDebloatTotalCount == 0) {
            0
        } else {
            ((recommendedDebloatAppliedCount * 100) / recommendedDebloatTotalCount).coerceIn(0, 100)
        }
}
