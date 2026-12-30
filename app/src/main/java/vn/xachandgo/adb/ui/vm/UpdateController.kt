package vn.xachandgo.adb.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.xachandgo.adb.BuildConfig
import vn.xachandgo.adb.core.ApkDownloadResult
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.AppUpdateRepository
import vn.xachandgo.adb.core.UpdateCheckResult

/**
 * Manages app update check/download jobs with generation-token cancellation safety.
 */
internal class UpdateController(
    private val updateChecker: AppUpdateRepository,
    private val uiState: MutableStateFlow<MainUiState>,
    private val appendLog: (LogSeverity, String) -> Unit,
    private val selfUpdateEnabled: Boolean = BuildConfig.SELF_UPDATE_ENABLED
) {

    private var updateJob: Job? = null
    private var updateGeneration: Long = 0L

    fun dismissUpdateBanner() {
        updateJob?.cancel()
        updateJob = null
        updateGeneration++
        uiState.update { it.copy(updateState = UpdateUiState.Idle) }
    }

    fun checkForUpdates(scope: CoroutineScope, userInitiated: Boolean = true) {
        if (!selfUpdateEnabled) {
            dismissUpdateBanner()
            return
        }
        updateJob?.cancel()
        val token = ++updateGeneration
        updateJob = scope.launch {
            val lang = uiState.value.language
            uiState.update { it.copy(updateState = UpdateUiState.Checking) }
            val res = updateChecker.checkForUpdate(BuildConfig.VERSION_NAME, BuildConfig.GITHUB_REPO)
            if (token != updateGeneration) return@launch
            when (res) {
                is UpdateCheckResult.UpdateAvailable -> {
                    uiState.update { it.copy(updateState = UpdateUiState.Available(res.release)) }
                    appendLog(
                        LogSeverity.INFO,
                        if (lang == AppLanguage.VI) "Phát hiện bản cập nhật mới: ${res.release.versionTag}."
                        else "New update available: ${res.release.versionTag}."
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    uiState.update {
                        it.copy(updateState = if (userInitiated) UpdateUiState.UpToDate(res.latestVersion) else UpdateUiState.Idle)
                    }
                    if (userInitiated) {
                        appendLog(
                            LogSeverity.INFO,
                            if (lang == AppLanguage.VI) "Ứng dụng đang ở phiên bản mới nhất (${res.currentVersion})."
                            else "App is up to date (${res.currentVersion})."
                        )
                    }
                }
                is UpdateCheckResult.Error -> {
                    uiState.update {
                        it.copy(updateState = if (!userInitiated) UpdateUiState.Idle else UpdateUiState.Error(res.message))
                    }
                    if (userInitiated) {
                        appendLog(
                            LogSeverity.WARNING,
                            if (lang == AppLanguage.VI) "Kiểm tra cập nhật: ${res.message}" else "Update check: ${res.message}"
                        )
                    }
                }
            }
        }
    }

    fun downloadUpdate(scope: CoroutineScope, release: AppReleaseInfo) {
        if (!selfUpdateEnabled) {
            dismissUpdateBanner()
            return
        }
        updateJob?.cancel()
        val token = ++updateGeneration
        updateJob = scope.launch {
            val lang = uiState.value.language
            uiState.update { it.copy(updateState = UpdateUiState.Downloading(release, 0f)) }
            val result = updateChecker.downloadAndVerifyApk(release) { progress ->
                if (token != updateGeneration) return@downloadAndVerifyApk
                uiState.update { state ->
                    if (state.updateState is UpdateUiState.Downloading) {
                        state.copy(updateState = UpdateUiState.Downloading(release, progress))
                    } else state
                }
            }
            if (token != updateGeneration) return@launch
            when (result) {
                is ApkDownloadResult.Success -> {
                    uiState.update {
                        it.copy(
                            updateState = UpdateUiState.ReadyToInstall(
                                release = release,
                                apkFile = result.apkFile,
                                sha256Verified = result.sha256Verified,
                                signatureMatchesInstalled = result.signatureMatchesInstalled,
                                installedCertSha256 = result.installedCertSha256,
                                downloadedCertSha256 = result.downloadedCertSha256
                            ),
                            lastSuccessBanner = null
                        )
                    }
                    if (!result.signatureMatchesInstalled) {
                        appendLog(
                            LogSeverity.WARNING,
                            if (lang == AppLanguage.VI) {
                                "Xung đột chữ ký APK ${release.versionTag}: bản đang cài (${result.installedCertSha256?.take(12) ?: "?"}) khác bản mới (${result.downloadedCertSha256?.take(12) ?: "?"})."
                            } else {
                                "APK signature mismatch ${release.versionTag}: installed (${result.installedCertSha256?.take(12) ?: "?"}) vs new (${result.downloadedCertSha256?.take(12) ?: "?"})."
                            }
                        )
                    } else {
                        appendLog(
                            LogSeverity.SUCCESS,
                            if (lang == AppLanguage.VI) {
                                "Đã tải APK ${release.versionTag} (SHA-256 verified=${result.sha256Verified})."
                            } else {
                                "Downloaded APK ${release.versionTag} (SHA-256 verified=${result.sha256Verified})."
                            }
                        )
                    }
                }
                is ApkDownloadResult.Error -> {
                    uiState.update {
                        it.copy(
                            updateState = UpdateUiState.Error(result.message),
                            activeError = AppErrorInfo(
                                title = if (lang == AppLanguage.VI) "Tải bản cập nhật thất bại" else "Update Download Failed",
                                message = result.message,
                                source = "Updater"
                            )
                        )
                    }
                    appendLog(
                        LogSeverity.ERROR,
                        if (lang == AppLanguage.VI) "Tải cập nhật thất bại: ${result.message}" else "Update download failed: ${result.message}"
                    )
                }
            }
        }
    }
}
