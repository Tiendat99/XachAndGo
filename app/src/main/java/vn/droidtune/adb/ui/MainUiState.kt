package vn.droidtune.adb.ui

import vn.droidtune.adb.BuildConfig
import vn.droidtune.adb.core.AppReleaseInfo
import vn.droidtune.adb.core.DeviceInfo
import vn.droidtune.adb.core.OemDriver
import vn.droidtune.adb.core.SnapshotEntry
import java.io.File

enum class AppLanguage(val code: String) {
    VI("vi"),
    EN("en")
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
    BANKING_HIDE_ADB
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
        val sha256Verified: Boolean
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
    val isBusy: Boolean = false,
    val operationProgress: OperationProgress? = null,
    val isFloatingBubbleActive: Boolean = false,
    val isNotificationPairingActive: Boolean = false,
    val discoveredPairingPort: Int? = null,
    val discoveredConnectPort: Int? = null,
    val adbStatusMessage: String = "",
    val driverBaseUrl: String = BuildConfig.DRIVER_BASE_URL,
    val driverStatus: String = "",
    val driverError: Boolean = false,
    val driver: OemDriver? = null,
    val installedPackages: Set<String> = emptySet(),
    val enabledPackages: Set<String> = emptySet(),
    val disabledPackages: Set<String> = emptySet(),
    val frozenPackages: Set<String> = emptySet(),
    val featureStatuses: Map<FeatureId, FeatureStatus> = emptyMap(),
    val activeDnsHost: String = "",
    val activeAnimationScale: String = "",
    val activeError: AppErrorInfo? = null,
    val lastSuccessBanner: String? = null,
    val updateState: UpdateUiState = UpdateUiState.Idle,
    val snapshots: List<SnapshotEntry> = emptyList(),
    val logEntries: List<LogEntry> = emptyList(),
    val logs: List<String> = emptyList()
) {
    /**
     * Core recommended optimizations tracked in the primary % optimization score.
     * Excludes UNAVAILABLE features (e.g. non-GMS or Global locale) and utility/security actions
     * like Hide ADB (which intentionally disconnects ADB) so users can reach 100%.
     */
    val coreOptimizeFeatures: List<FeatureId>
        get() = listOf(
            FeatureId.NOTIFICATIONS,
            FeatureId.PRIVATE_DNS,
            FeatureId.ANIMATION_SCALE,
            FeatureId.FORCE_LOCALE_VI
        ).filter { (featureStatuses[it]?.phase ?: ApplyPhase.NOT_APPLIED) != ApplyPhase.UNAVAILABLE }

    val coreAppliedCount: Int
        get() = coreOptimizeFeatures.count { featureStatuses[it]?.phase == ApplyPhase.APPLIED }

    val coreTotalCount: Int
        get() = coreOptimizeFeatures.size

    val appliedPercent: Int
        get() = if (coreTotalCount == 0) 0 else ((coreAppliedCount * 100) / coreTotalCount).coerceIn(0, 100)

    val recommendedDebloatCandidatesCount: Int
        get() = driver?.bloatware?.count { entry ->
            entry.removal.equals("Recommended", ignoreCase = true) &&
                (installedPackages.isEmpty() || entry.pkg in installedPackages) &&
                entry.pkg !in disabledPackages
        } ?: 0

    val recommendedDebloatTotalCount: Int
        get() = driver?.bloatware?.count { entry ->
            entry.removal.equals("Recommended", ignoreCase = true) &&
                (installedPackages.isEmpty() || entry.pkg in installedPackages)
        } ?: 0

    val recommendedDebloatAppliedCount: Int
        get() = driver?.bloatware?.count { entry ->
            entry.removal.equals("Recommended", ignoreCase = true) &&
                entry.pkg in disabledPackages
        } ?: 0

    val debloatRecommendedPercent: Int
        get() = if (recommendedDebloatTotalCount == 0) {
            0
        } else {
            ((recommendedDebloatAppliedCount * 100) / recommendedDebloatTotalCount).coerceIn(0, 100)
        }
}
