package vn.xachandgo.adb.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DriverLoadResult
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.OemDriverRepository
import vn.xachandgo.adb.features.DeviceAuditReport
import vn.xachandgo.adb.features.OptimizationEngine

/**
 * Coordinates OEM driver URL validation, localized status formatting, and serialized loading.
 */
internal class DriverSyncCoordinator(
    private val driverLoader: OemDriverRepository,
    private val adb: AdbShellGateway,
    private val engine: OptimizationEngine,
    private val driverMutex: Mutex,
    private val operationMutex: Mutex,
    private val uiState: MutableStateFlow<MainUiState>,
    private val optimizationRunner: OptimizationRunner,
    private val appendLog: (LogSeverity, String) -> Unit
) {

    suspend fun loadDriver(baseUrlOverride: String? = null) {
        val urlToUse = (baseUrlOverride ?: uiState.value.driverBaseUrl).trim()
        driverMutex.withLock {
            val dev = uiState.value.device
            val lang = uiState.value.language
            if (!dev.isYear2020OrNewer) {
                val msg = pre2020StatusMessage(dev, lang)
                uiState.update {
                    it.copy(
                        isDriverLoading = false,
                        driverStatus = msg,
                        driverError = true,
                        featureStatuses = engine.buildOfflineStatuses(dev, null)
                    )
                }
                appendLog(LogSeverity.WARNING, msg)
                return@withLock
            }
            if (!UiErrorFormatter.isAllowedDriverUrl(urlToUse)) {
                val msg = untrustedUrlMessage(lang)
                uiState.update {
                    it.copy(
                        isDriverLoading = false,
                        driverStatus = msg,
                        driverError = true,
                        activeError = untrustedUrlError(lang)
                    )
                }
                appendLog(LogSeverity.WARNING, msg)
                return@withLock
            }

            val progressTitle = if (lang == AppLanguage.VI) "Đang chuẩn bị hồ sơ máy" else "Loading Device Profile"
            uiState.update {
                it.copy(
                    isDriverLoading = true,
                    driverBaseUrl = urlToUse,
                    driverError = false,
                    driverStatus = if (lang == AppLanguage.VI) {
                        "Đang tải hồ sơ máy cho ${dev.manufacturer}..."
                    } else {
                        "Loading device profile for ${dev.manufacturer}..."
                    },
                    operationProgress = if (!it.isBusy) {
                        OperationProgress(
                            title = progressTitle,
                            currentStepLabel = if (lang == AppLanguage.VI) {
                                "1/2 • Đang tải hồ sơ tối ưu cho ${dev.manufacturer}..."
                            } else {
                                "1/2 • Fetching OEM profile for ${dev.manufacturer}..."
                            },
                            completedSteps = 0,
                            totalSteps = 2
                        )
                    } else it.operationProgress
                )
            }
            try {
                when (val res = driverLoader.loadForDevice(dev, urlToUse)) {
                    is DriverLoadResult.Success -> handleDriverSuccess(res.driver, lang, progressTitle)
                    is DriverLoadResult.Error -> handleDriverError(res.message, lang, progressTitle)
                }
            } finally {
                uiState.update { st ->
                    if (st.isDriverLoading || st.operationProgress?.title == progressTitle) {
                        st.copy(
                            isDriverLoading = false,
                            operationProgress = if (st.operationProgress?.title == progressTitle) null else st.operationProgress
                        )
                    } else st
                }
            }
        }
    }

    private suspend fun handleDriverSuccess(
        driver: OemDriver,
        lang: AppLanguage,
        progressTitle: String
    ) {
        val src = formatDriverSource(driver.fromCache, lang)
        uiState.update {
            it.copy(
                driver = driver,
                operationProgress = if (it.operationProgress?.title == progressTitle) {
                    it.operationProgress.copy(
                        currentStepLabel = if (lang == AppLanguage.VI) {
                            "2/2 • Đồng bộ danh sách tối ưu (${driver.brand})..."
                        } else {
                            "2/2 • Syncing profile (${driver.brand})..."
                        },
                        completedSteps = 1
                    )
                } else it.operationProgress
            )
        }
        val acquiredOpLock = operationMutex.tryLock()
        if (acquiredOpLock) {
            try {
                val connectedNow = adb.isSessionConnected
                val needInventory = connectedNow && uiState.value.installedPackages.isEmpty()
                val synced = optimizationRunner.fetchSyncedState(
                    driverOverride = driver,
                    refreshInventory = needInventory,
                    readDiagnostics = connectedNow,
                    probeHogs = connectedNow
                )
                uiState.update { st ->
                    optimizationRunner.applySyncedState(st, synced, connectedNow = connectedNow).copy(
                        isDriverLoading = false,
                        operationProgress = if (st.operationProgress?.title == progressTitle) null else st.operationProgress,
                        driver = driver,
                        driverError = false,
                        driverStatus = "${driver.brand} ($src)"
                    )
                }
            } finally {
                operationMutex.unlock()
            }
        } else {
            uiState.update { st ->
                st.copy(
                    isDriverLoading = false,
                    operationProgress = if (st.operationProgress?.title == progressTitle) null else st.operationProgress,
                    driver = driver,
                    driverError = false,
                    driverStatus = "${driver.brand} ($src)"
                )
            }
        }
        val auditSnap = uiState.value
        val report: DeviceAuditReport? = withContext(Dispatchers.Default) {
            optimizationRunner.computeAuditReport(auditSnap)
        }
        uiState.update { cur ->
            if (cur.driver === auditSnap.driver &&
                cur.installedPackages === auditSnap.installedPackages &&
                cur.featureStatuses === auditSnap.featureStatuses &&
                cur.tweakStatuses === auditSnap.tweakStatuses &&
                cur.selectedPreset == auditSnap.selectedPreset
            ) {
                cur.copy(auditReport = report)
            } else cur
        }
        appendLog(
            LogSeverity.SUCCESS,
            if (lang == AppLanguage.VI) {
                "Đã nạp hồ sơ máy ${driver.id} từ $src."
            } else {
                "Loaded device profile ${driver.id} from $src."
            }
        )
    }

    private fun handleDriverError(
        message: String,
        lang: AppLanguage,
        progressTitle: String
    ) {
        uiState.update {
            it.copy(
                isDriverLoading = false,
                operationProgress = if (it.operationProgress?.title == progressTitle) null else it.operationProgress,
                driverError = true,
                driverStatus = message,
                activeError = UiErrorFormatter.buildFriendlyError(
                    title = if (lang == AppLanguage.VI) "Không tải được hồ sơ máy" else "Profile Load Failed",
                    rawDetail = message,
                    driver = it.driver,
                    lang = lang,
                    source = "DriverLoader",
                    defaultAction = ErrorSuggestedAction.RELOAD_DRIVER
                )
            )
        }
        appendLog(
            LogSeverity.ERROR,
            if (lang == AppLanguage.VI) "Lỗi hồ sơ máy: $message" else "Driver error: $message"
        )
    }

    companion object {
        fun formatDriverSource(fromCache: Boolean, language: AppLanguage): String = if (fromCache) {
            if (language == AppLanguage.VI) "bộ nhớ đệm ngoại tuyến" else "offline cache"
        } else "GitHub"

        fun formatDriverStatusOnLanguageChange(state: MainUiState, language: AppLanguage): String =
            state.driver?.let { drv ->
                "${drv.brand} (${formatDriverSource(drv.fromCache, language)})"
            } ?: if (!state.device.isYear2020OrNewer || state.driverError) {
                state.driverStatus
            } else if (state.isDriverLoading) {
                if (language == AppLanguage.VI) {
                    "Đang tải hồ sơ máy cho ${state.device.manufacturer}..."
                } else {
                    "Loading device profile for ${state.device.manufacturer}..."
                }
            } else {
                if (language == AppLanguage.VI) "Đang kiểm tra thiết bị..." else "Checking device..."
            }

        fun pre2020StatusMessage(device: DeviceInfo, lang: AppLanguage): String =
            if (lang == AppLanguage.VI) {
                "Bị khóa an toàn: Thiết bị ra mắt trước 2020 (API gốc ${device.firstApiLevel} < 29)."
            } else {
                "Safety locked: Device launched before 2020 (first API ${device.firstApiLevel} < 29)."
            }

        fun untrustedUrlMessage(lang: AppLanguage): String =
            if (lang == AppLanguage.VI) {
                "URL nguồn hồ sơ không hợp lệ. Chỉ chấp nhận HTTPS từ raw.githubusercontent.com hoặc github.com."
            } else {
                "Invalid driver source URL. Only HTTPS from raw.githubusercontent.com or github.com is allowed."
            }

        fun untrustedUrlError(lang: AppLanguage): AppErrorInfo = AppErrorInfo(
            title = if (lang == AppLanguage.VI) "Nguồn hồ sơ không tin cậy" else "Untrusted Driver URL",
            message = untrustedUrlMessage(lang),
            suggestedAction = ErrorSuggestedAction.RELOAD_DRIVER,
            source = "DriverLoader"
        )
    }
}
