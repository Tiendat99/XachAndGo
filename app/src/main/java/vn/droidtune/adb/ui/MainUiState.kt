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
    val device: DeviceInfo,
    val isAdbConnected: Boolean = false,
    val isBusy: Boolean = false,
    val isFloatingBubbleActive: Boolean = false,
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
)
