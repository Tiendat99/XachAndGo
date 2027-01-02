package vn.xachandgo.adb.ui

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.features.DeviceAuditReport
import vn.xachandgo.adb.features.OptimizationEngine
import vn.xachandgo.adb.features.PackageInventory

/**
 * Facade orchestrating preset, Smart Audit, debloat, battery restriction, restore, and rollback
 * optimization flows by delegating to [OptimizationStateMapper], [OptimizationStepBuilders],
 * and [BatchExecutor].
 */
internal class OptimizationRunner(
    private val adb: AdbShellGateway,
    private val engine: OptimizationEngine,
    private val snapshotManager: SnapshotManager,
    private val operationMutex: Mutex,
    private val uiState: MutableStateFlow<MainUiState>,
    private val sessionFlags: OptimizationSessionFlags,
    private val requireReadyForMutation: (MainUiState, AppLanguage, String, Boolean) -> Boolean,
    private val syncAutoDetectedNotifPackages: (PackageInventory, MainUiState, Set<String>) -> Set<String>,
    private val appendLog: (LogSeverity, String) -> Unit
) {
    private val executor = BatchExecutor(
        adb = adb,
        engine = engine,
        snapshotManager = snapshotManager,
        operationMutex = operationMutex,
        uiState = uiState,
        sessionFlags = sessionFlags,
        requireReadyForMutation = requireReadyForMutation,
        syncAutoDetectedNotifPackages = syncAutoDetectedNotifPackages,
        appendLog = appendLog
    )

    fun computeAuditReport(state: MainUiState): DeviceAuditReport? =
        OptimizationStateMapper.computeAuditReport(state)

    fun applySyncedState(
        state: MainUiState,
        synced: SyncedDeviceSnapshot,
        preserveStepStatuses: List<BatchStep> = emptyList(),
        connectedNow: Boolean = state.isAdbConnected
    ): MainUiState = OptimizationStateMapper.applySyncedState(
        engine = engine,
        flags = sessionFlags,
        state = state,
        synced = synced,
        preserveStepStatuses = preserveStepStatuses,
        connectedNow = connectedNow
    )

    suspend fun fetchSyncedState(
        driverOverride: OemDriver? = null,
        refreshInventory: Boolean = false,
        inspectFeatures: Boolean = true,
        readDiagnostics: Boolean = false,
        probeHogs: Boolean = false,
        explicitNotifTargets: List<String>? = null,
        onInspectProgress: ((Int, Int, String) -> Unit)? = null
    ): SyncedDeviceSnapshot = executor.fetchSyncedState(
        driverOverride = driverOverride,
        refreshInventory = refreshInventory,
        inspectFeatures = inspectFeatures,
        readDiagnostics = readDiagnostics,
        probeHogs = probeHogs,
        explicitNotifTargets = explicitNotifTargets,
        onInspectProgress = onInspectProgress
    )

    suspend fun executeBatchSteps(
        steps: List<BatchStep>,
        lang: AppLanguage,
        driver: OemDriver?,
        progressTitle: String,
        source: String,
        logPrefix: String,
        inspectFeaturesAfter: Boolean = true,
        probeHogsAfter: Boolean = false,
        explicitNotifTargets: List<String>? = null,
        partialFailTitle: (succeeded: Int, total: Int) -> String,
        successBannerBuilder: (succeeded: Int, total: Int, state: MainUiState) -> String
    ) = executor.executeBatchSteps(
        steps = steps,
        lang = lang,
        driver = driver,
        progressTitle = progressTitle,
        source = source,
        logPrefix = logPrefix,
        inspectFeaturesAfter = inspectFeaturesAfter,
        probeHogsAfter = probeHogsAfter,
        explicitNotifTargets = explicitNotifTargets,
        partialFailTitle = partialFailTitle,
        successBannerBuilder = successBannerBuilder
    )

    suspend fun runSingleTrackedAction(
        featureId: FeatureId?,
        tweakId: String?,
        label: String,
        successDetail: String,
        targetPhaseOnSuccess: ApplyPhase = ApplyPhase.APPLIED,
        source: String,
        explicitNotifTargets: List<String>? = null,
        requireYear2020: Boolean = true,
        skipVerificationAfterSuccess: Boolean = false,
        onSuccessMark: (() -> Unit)? = null,
        block: suspend () -> ShellResult
    ) = executor.runSingleTrackedAction(
        featureId = featureId,
        tweakId = tweakId,
        label = label,
        successDetail = successDetail,
        targetPhaseOnSuccess = targetPhaseOnSuccess,
        source = source,
        explicitNotifTargets = explicitNotifTargets,
        requireYear2020 = requireYear2020,
        skipVerificationAfterSuccess = skipVerificationAfterSuccess,
        onSuccessMark = onSuccessMark,
        block = block
    )

    suspend fun runPackageAction(
        label: String,
        refreshInventoryOnSuccess: Boolean = false,
        requireYear2020: Boolean = true,
        block: suspend () -> ShellResult
    ) = executor.runPackageAction(
        label = label,
        refreshInventoryOnSuccess = refreshInventoryOnSuccess,
        requireYear2020 = requireYear2020,
        block = block
    )

    suspend fun applyPreset(
        preset: OptimizationPreset,
        extraNotifPackages: List<String>,
        includeArt: Boolean
    ) {
        if (!operationMutex.tryLock()) return
        try {
            val snapshotState = uiState.value
            val lang = snapshotState.language
            val driver = snapshotState.driver
            if (!requireReadyForMutation(snapshotState, lang, "ApplyAll", true)) return

            val notifTargets = OptimizationStateMapper.resolveNotificationTargets(snapshotState, extraNotifPackages)
            val debloatTargets = PresetStepBuilder.collectDebloatTargets(snapshotState)
            val steps = OptimizationStepBuilders.buildPresetBatchSteps(
                engine, snapshotState, preset, notifTargets, debloatTargets, includeArt
            )

            if (steps.isEmpty()) {
                val msg = if (lang == AppLanguage.VI) {
                    "Tất cả mục tối ưu khả dụng đã đạt 100%!"
                } else {
                    "All available optimizations are already 100% applied!"
                }
                uiState.update { it.copy(lastSuccessBanner = msg, activeError = null) }
                return
            }

            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang tối ưu 1 chạm" else "1-Tap Optimizing",
                source = "ApplyAll",
                logPrefix = "1-Tap",
                explicitNotifTargets = notifTargets,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Một số mục chưa áp dụng được ($ok/$total)" else "Some optimizations failed ($ok/$total)"
                },
                successBannerBuilder = { ok, total, finalState ->
                    if (lang == AppLanguage.VI) {
                        "Đã áp dụng xong $ok/$total mục (${finalState.appliedPercent}%)!"
                    } else {
                        "Applied $ok/$total optimizations (${finalState.appliedPercent}%)!"
                    }
                }
            )
        } finally {
            operationMutex.unlock()
        }
    }

    suspend fun applyAuditRecommendations(extraNotifPackages: List<String>) {
        if (!operationMutex.tryLock()) return
        try {
            val curState = uiState.value
            val lang = curState.language
            if (!requireReadyForMutation(curState, lang, "ApplyAudit", true)) return

            val notifTargets = OptimizationStateMapper.resolveNotificationTargets(curState, extraNotifPackages)
            val todo = curState.effectiveSelectedRecommendations
            if (todo.isEmpty()) {
                val msg = if (lang == AppLanguage.VI) {
                    "Tất cả mục bạn chọn đã hoàn tất 100%!"
                } else {
                    "All selected optimizations are already applied!"
                }
                uiState.update { it.copy(lastSuccessBanner = msg, activeError = null) }
                return
            }

            val steps = OptimizationStepBuilders.buildAuditBatchSteps(engine, curState, todo, notifTargets)
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = curState.driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang tối ưu theo đề xuất" else "Applying Smart Recommendations",
                source = "ApplyAudit",
                logPrefix = "SmartApply",
                explicitNotifTargets = notifTargets,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Một số mục chưa áp dụng được ($ok/$total)" else "Some items failed ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) "Đã tối ưu hoàn tất $ok/$total mục!" else "Applied $ok/$total recommended items!"
                }
            )
        } finally {
            operationMutex.unlock()
        }
    }

    suspend fun debloatAllRecommended() {
        if (!operationMutex.tryLock()) return
        try {
            val state = uiState.value
            val lang = state.language
            if (!requireReadyForMutation(state, lang, "DebloatAll", true)) return
            val driver = state.driver
            val targets = OptimizationStateMapper.collectBatchDebloatTargets(state)
            if (targets.isEmpty()) {
                val msg = if (state.installedPackages.isEmpty() && driver == null) {
                    if (lang == AppLanguage.VI) {
                        "Chưa có danh sách gói hoặc hồ sơ máy để quét ứng dụng rác. Hãy đồng bộ lại thiết bị."
                    } else {
                        "No package inventory or device profile available to scan bloatware. Please refresh device state."
                    }
                } else {
                    if (lang == AppLanguage.VI) {
                        "Tất cả ứng dụng rác Khuyên dùng đã được dọn!"
                    } else {
                        "All recommended bloatware apps are already cleaned!"
                    }
                }
                uiState.update { it.copy(lastSuccessBanner = msg) }
                return
            }

            val steps = targets.map { entry ->
                BatchStep(
                    touchesPackages = true,
                    labelVi = "${entry.label} (${entry.pkg})",
                    labelEn = "${entry.label} (${entry.pkg})",
                    run = { engine.disableBloatwareSafe(uiState.value.device, driver, entry) }
                )
            }
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang dọn ứng dụng rác" else "Cleaning Recommended Apps",
                source = "DebloatAll",
                logPrefix = "Debloat",
                inspectFeaturesAfter = false,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Dọn rác hoàn tất một phần ($ok/$total)" else "Partial clean completed ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) "Đã tắt an toàn $ok/$total ứng dụng rác!" else "Safely disabled $ok/$total recommended apps!"
                }
            )
        } finally {
            operationMutex.unlock()
        }
    }

    suspend fun restrictAllBatteryHogs() {
        if (!operationMutex.tryLock()) return
        try {
            val state = uiState.value
            val lang = state.language
            if (!requireReadyForMutation(state, lang, "RestrictHogs", true)) return
            val hogs = state.auditReport?.batteryHogs ?: SmartJunkCatalog.scanBatteryHogs(
                installedPackages = state.installedPackages,
                disabledPackages = state.disabledPackages,
                frozenPackages = state.frozenPackages,
                restrictedPackages = state.restrictedPackages,
                unrestrictedConfirmed = state.unrestrictedHogPackages
            )
            if (hogs.isEmpty()) return

            val steps = hogs.map { hog ->
                BatchStep(
                    labelVi = hog.label,
                    labelEn = hog.label,
                    run = { engine.setAppStandbyRestriction(state.device, state.driver, hog.pkg, true) }
                )
            }
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = state.driver,
                progressTitle = if (lang == AppLanguage.VI) "Hạn chế chạy nền" else "Restricting Background Hogs",
                source = "RestrictHogs",
                logPrefix = "Hạn chế nền",
                inspectFeaturesAfter = false,
                probeHogsAfter = true,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Hạn chế một phần ($ok/$total)" else "Partial restrict ($ok/$total)"
                },
                successBannerBuilder = { ok, _, _ ->
                    if (lang == AppLanguage.VI) "Đã hạn chế chạy nền $ok app tốn pin!" else "Restricted $ok background battery hogs!"
                }
            )
        } finally {
            operationMutex.unlock()
        }
    }

    suspend fun restoreAllManagedApps() {
        if (!operationMutex.tryLock()) return
        try {
            val state = uiState.value
            val lang = state.language
            if (!requireReadyForMutation(state, lang, "RestoreApps", false)) return

            val snapEntries = OptimizationStateMapper.collectManagedAppSnapshots(state)
            if (snapEntries.isEmpty()) return
            val steps = OptimizationStepBuilders.buildRestoreManagedAppsSteps(engine, snapEntries)
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = state.driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang khôi phục ứng dụng" else "Restoring Managed Apps",
                source = "RestoreApps",
                logPrefix = "Khôi phục App",
                inspectFeaturesAfter = false,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Khôi phục app một phần ($ok/$total)" else "Partial app restore ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) "Đã khôi phục nhanh $ok/$total ứng dụng!" else "Quickly restored $ok/$total apps!"
                }
            )
        } finally {
            operationMutex.unlock()
        }
    }

    suspend fun rollbackAll() {
        if (!operationMutex.tryLock()) return
        try {
            val state = uiState.value
            val lang = state.language
            val targets = state.snapshots.toList()
            if (targets.isEmpty()) return
            if (!requireReadyForMutation(state, lang, "RollbackAll", false)) return

            val steps = OptimizationStepBuilders.buildRollbackAllSteps(engine, sessionFlags, targets)
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = state.driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang khôi phục tất cả" else "Restoring All Changes",
                source = "RollbackAll",
                logPrefix = "Khôi phục",
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Khôi phục hoàn tất một phần ($ok/$total)" else "Partial restore ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) "Đã khôi phục sạch sẽ $ok/$total thay đổi!" else "Restored $ok/$total changes!"
                }
            )
        } finally {
            operationMutex.unlock()
        }
    }
}
