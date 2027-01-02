package vn.xachandgo.adb.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.PopularAppCategory
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.features.OptimizationEngine
import vn.xachandgo.adb.features.PackageInventory

/**
 * Low-level execution engine for syncing device state and running serialized single/package/batch
 * ADB operations with throttled progress updates and post-action verification.
 */
internal class BatchExecutor(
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

    suspend fun fetchSyncedState(
        driverOverride: OemDriver? = null,
        refreshInventory: Boolean = false,
        inspectFeatures: Boolean = true,
        readDiagnostics: Boolean = false,
        probeHogs: Boolean = false,
        explicitNotifTargets: List<String>? = null,
        onInspectProgress: ((Int, Int, String) -> Unit)? = null
    ): SyncedDeviceSnapshot {
        val cur = uiState.value
        val activeDriver = driverOverride ?: cur.driver
        val connected = adb.isSessionConnected
        val inventory = if (connected && refreshInventory) engine.queryPackageInventory() else null
        val allPkgs = inventory?.allPackages ?: cur.installedPackages
        val thirdPartyPkgs = inventory?.thirdPartyPackages ?: cur.thirdPartyPackages
        val disabledPkgs = inventory?.disabledPackages ?: cur.disabledPackages
        val currentSnapshots = withContext(Dispatchers.IO) { snapshotManager.loadAll() }
        val (frozen, restricted, uninstalledU0) = OptimizationStateMapper.extractSnapshotSets(currentSnapshots)

        val mergedNotifSelected = if (inventory != null) {
            syncAutoDetectedNotifPackages(inventory, cur, uninstalledU0)
        } else {
            cur.selectedNotifPackages
        }
        val notifTargets = explicitNotifTargets ?: OptimizationStateMapper.resolveNotificationTargets(
            cur.copy(
                selectedNotifPackages = mergedNotifSelected,
                installedPackages = allPkgs,
                thirdPartyPackages = thirdPartyPkgs,
                disabledPackages = disabledPkgs,
                uninstalledUser0Packages = uninstalledU0
            )
        )

        val inspection = if (connected && inspectFeatures) {
            engine.inspectAppliedFeatures(
                device = cur.device,
                driver = activeDriver,
                notificationTargets = notifTargets,
                artAlreadyApplied = sessionFlags.artAppliedThisSession,
                bankingAlreadyApplied = sessionFlags.bankingAppliedThisSession,
                trimCachesAlreadyApplied = sessionFlags.trimCachesAppliedThisSession,
                fixedPerfAlreadyApplied = sessionFlags.fixedPerfAppliedThisSession,
                onProgress = onInspectProgress
            )
        } else null

        val diagnostics = if (connected && readDiagnostics) {
            engine.readDeviceDiagnostics(knownInspection = inspection)
        } else null

        val caps = if (connected && (inspection != null || diagnostics != null)) {
            OptimizationStateMapper.buildCapabilities(cur.device, inspection, diagnostics)
        } else cur.deviceCapabilities

        val hogsUnrestricted = if (connected && probeHogs && allPkgs.isNotEmpty()) {
            probeUnrestrictedHogs(allPkgs)
        } else cur.unrestrictedHogPackages

        return SyncedDeviceSnapshot(
            inventory = inventory,
            mergedNotifPackages = mergedNotifSelected,
            inspection = inspection,
            diagnostics = diagnostics,
            snapshots = currentSnapshots,
            frozenPackages = frozen,
            restrictedPackages = restricted,
            uninstalledUser0Packages = uninstalledU0,
            capabilities = caps,
            unrestrictedHogs = hogsUnrestricted
        )
    }

    private suspend fun probeUnrestrictedHogs(installedPackages: Set<String>): Set<String> {
        if (!adb.isSessionConnected || installedPackages.isEmpty()) return emptySet()
        val candidates = PopularAppsCatalog.ENTRIES
            .filter { it.category == PopularAppCategory.BACKGROUND_BATTERY_HOG && it.pkg in installedPackages }
            .map { it.pkg }
        if (candidates.isEmpty()) return emptySet()
        return engine.probeUnrestrictedPackages(candidates)
    }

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
    ) {
        val total = steps.size
        val totalWithVerify = total + 1
        val failures = mutableListOf<String>()
        var succeeded = 0
        var touchedPackages = false
        val featureResults = mutableMapOf<FeatureId, FeatureStatus>()
        val tweakResults = mutableMapOf<String, FeatureStatus>()
        var lastEmitMs = 0L

        uiState.update { state ->
            state.copy(
                isBusy = true,
                activeError = null,
                lastSuccessBanner = null,
                operationProgress = OperationProgress(
                    title = progressTitle,
                    currentStepLabel = steps.firstOrNull()?.let { "1/$total • ${if (lang == AppLanguage.VI) it.labelVi else it.labelEn}" }.orEmpty(),
                    completedSteps = 0,
                    totalSteps = totalWithVerify
                )
            )
        }

        try {
            steps.forEachIndexed { index, step ->
                if (step.touchesPackages) touchedPackages = true
                val stepLabel = if (lang == AppLanguage.VI) step.labelVi else step.labelEn
                val nowMs = System.currentTimeMillis()
                val shouldEmitStart = index == 0 || (nowMs - lastEmitMs) >= BATCH_PROGRESS_MIN_INTERVAL_MS
                if (shouldEmitStart) {
                    lastEmitMs = nowMs
                    uiState.update { state ->
                        val nextMap = if (step.featureId != null) {
                            state.featureStatuses.toMutableMap().apply {
                                putAll(featureResults)
                                this[step.featureId] = FeatureStatus(phase = ApplyPhase.APPLYING, updatedAtMs = nowMs)
                            }
                        } else state.featureStatuses
                        val nextTweakMap = if (step.tweakId != null) {
                            state.tweakStatuses.toMutableMap().apply {
                                putAll(tweakResults)
                                this[step.tweakId] = FeatureStatus(phase = ApplyPhase.APPLYING, updatedAtMs = nowMs)
                            }
                        } else state.tweakStatuses
                        state.copy(
                            featureStatuses = nextMap,
                            tweakStatuses = nextTweakMap,
                            operationProgress = OperationProgress(
                                title = progressTitle,
                                currentStepLabel = "${index + 1}/$total • $stepLabel",
                                completedSteps = index,
                                totalSteps = totalWithVerify
                            )
                        )
                    }
                }

                val res = step.run()
                val fallbackErr = if (lang == AppLanguage.VI) "Lỗi thực thi lệnh ADB" else "ADB command failed"
                if (res.isSuccess) {
                    succeeded++
                    if (step.featureId == FeatureId.ART_DEXOPT) sessionFlags.artAppliedThisSession = true
                    if (step.featureId == FeatureId.TRIM_CACHES) sessionFlags.trimCachesAppliedThisSession = true
                    if (step.featureId == FeatureId.FIXED_PERFORMANCE) sessionFlags.fixedPerfAppliedThisSession = true
                    appendLog(LogSeverity.SUCCESS, "[$logPrefix OK] $stepLabel")
                } else {
                    val reason = UiErrorFormatter.enrichSecurityExceptionHint(
                        res.error.ifBlank { res.output.ifBlank { fallbackErr } },
                        driver,
                        lang
                    )
                    failures += "$stepLabel: $reason"
                    appendLog(LogSeverity.ERROR, "[$logPrefix ERR] $stepLabel: $reason")
                }

                val doneMs = System.currentTimeMillis()
                val statusResult = if (res.isSuccess) {
                    FeatureStatus(ApplyPhase.APPLIED, step.detail, verifiedFromDevice = false, updatedAtMs = doneMs)
                } else {
                    FeatureStatus(ApplyPhase.FAILED, res.error.ifBlank { res.output.ifBlank { fallbackErr } }, verifiedFromDevice = false, updatedAtMs = doneMs)
                }
                if (step.featureId != null) featureResults[step.featureId] = statusResult
                if (step.tweakId != null) tweakResults[step.tweakId] = statusResult

                if (index == total - 1 || (doneMs - lastEmitMs) >= BATCH_PROGRESS_MIN_INTERVAL_MS) {
                    lastEmitMs = doneMs
                    uiState.update { state ->
                        state.copy(
                            featureStatuses = if (featureResults.isNotEmpty()) state.featureStatuses + featureResults else state.featureStatuses,
                            tweakStatuses = if (tweakResults.isNotEmpty()) state.tweakStatuses + tweakResults else state.tweakStatuses,
                            operationProgress = state.operationProgress?.copy(
                                completedSteps = index + 1,
                                currentStepLabel = "${index + 1}/$total • $stepLabel"
                            )
                        )
                    }
                }
            }

            uiState.update { state ->
                state.copy(
                    featureStatuses = if (featureResults.isNotEmpty()) state.featureStatuses + featureResults else state.featureStatuses,
                    tweakStatuses = if (tweakResults.isNotEmpty()) state.tweakStatuses + tweakResults else state.tweakStatuses,
                    operationProgress = state.operationProgress?.copy(
                        currentStepLabel = if (lang == AppLanguage.VI) "Đang xác minh lại trạng thái trên thiết bị..." else "Verifying device state...",
                        completedSteps = total
                    )
                )
            }

            val connectedNow = adb.isSessionConnected
            val synced = fetchSyncedState(
                refreshInventory = connectedNow && touchedPackages,
                inspectFeatures = connectedNow && inspectFeaturesAfter,
                readDiagnostics = connectedNow && inspectFeaturesAfter,
                probeHogs = connectedNow && (probeHogsAfter || touchedPackages),
                explicitNotifTargets = explicitNotifTargets
            )

            val previewState = uiState.value.let { st ->
                OptimizationStateMapper.applySyncedState(engine, sessionFlags, st, synced, preserveStepStatuses = steps, connectedNow = connectedNow)
                    .copy(isAdbConnected = connectedNow)
            }
            val nextAudit = withContext(Dispatchers.Default) { OptimizationStateMapper.computeAuditReport(previewState) }

            uiState.update { state ->
                val base = OptimizationStateMapper.applySyncedState(engine, sessionFlags, state, synced, preserveStepStatuses = steps, connectedNow = connectedNow)
                val preBannerState = base.copy(
                    isBusy = false,
                    isAdbConnected = connectedNow,
                    adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                    operationProgress = null,
                    auditReport = nextAudit,
                    activeError = if (failures.isEmpty()) null else UiErrorFormatter.buildFriendlyError(
                        title = partialFailTitle(succeeded, total),
                        rawDetail = failures.joinToString("\n"),
                        driver = state.driver,
                        lang = lang,
                        source = source
                    )
                )
                val banner = when {
                    failures.isEmpty() -> successBannerBuilder(succeeded, total, preBannerState)
                    succeeded > 0 -> if (lang == AppLanguage.VI) {
                        "Đã hoàn tất một phần: $succeeded/$total mục."
                    } else {
                        "Partially applied: $succeeded/$total items."
                    }
                    else -> null
                }
                preBannerState.copy(lastSuccessBanner = banner)
            }
        } finally {
            uiState.update { st ->
                if (st.isBusy || st.operationProgress != null) {
                    st.copy(isBusy = false, operationProgress = null)
                } else st
            }
        }
    }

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
    ) {
        operationMutex.withLock {
            try {
                val cur = uiState.value
                val lang = cur.language
                if (!requireReadyForMutation(cur, lang, source, requireYear2020)) return@withLock
                uiState.update { state ->
                    val nextFeatures = if (featureId != null) {
                        state.featureStatuses.toMutableMap().apply {
                            this[featureId] = FeatureStatus(ApplyPhase.APPLYING, "", updatedAtMs = System.currentTimeMillis())
                        }
                    } else state.featureStatuses
                    val nextTweaks = if (tweakId != null) {
                        state.tweakStatuses.toMutableMap().apply {
                            this[tweakId] = FeatureStatus(ApplyPhase.APPLYING, "", updatedAtMs = System.currentTimeMillis())
                        }
                    } else state.tweakStatuses
                    state.copy(
                        isBusy = true,
                        operationProgress = OperationProgress(
                            title = label,
                            currentStepLabel = if (lang == AppLanguage.VI) "1/2 • Đang thực thi qua ADB..." else "1/2 • Executing via ADB...",
                            completedSteps = 0,
                            totalSteps = 2
                        ),
                        activeError = null,
                        lastSuccessBanner = null,
                        featureStatuses = nextFeatures,
                        tweakStatuses = nextTweaks
                    )
                }

                val res = block()
                if (res.isSuccess) onSuccessMark?.invoke()

                val fallbackErr = if (lang == AppLanguage.VI) "Lỗi thực thi lệnh ADB" else "ADB command failed"
                val errMsg = res.error.ifBlank { res.output.ifBlank { fallbackErr } }

                if (res.isSuccess && skipVerificationAfterSuccess) {
                    uiState.update { state ->
                        state.copy(
                            isBusy = false,
                            operationProgress = null,
                            activeError = null,
                            lastSuccessBanner = if (featureId == FeatureId.BANKING_HIDE_ADB) {
                                if (state.language == AppLanguage.VI) {
                                    "Đã tắt ADB & Tùy chọn nhà phát triển. Nếu Ngân hàng / VNeID vẫn cảnh báo, hãy kiểm tra thêm Trợ năng, VPN, vị trí giả, bootloader hoặc root."
                                } else {
                                    "ADB & Developer Options turned off. Banking / VNeID apps may also check Accessibility, VPN, Mock Location, bootloader, or root status."
                                }
                            } else {
                                if (state.language == AppLanguage.VI) "Đã áp dụng thành công: $label" else "Applied successfully: $label"
                            }
                        )
                    }
                    appendLog(LogSeverity.SUCCESS, "[OK] $label")
                    return@withLock
                }

                uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "2/2 • Xác minh trạng thái..." else "2/2 • Verifying device state...",
                            completedSteps = 1
                        )
                    )
                }

                val connectedNow = adb.isSessionConnected
                val synced = if (connectedNow) {
                    fetchSyncedState(
                        refreshInventory = false,
                        inspectFeatures = true,
                        readDiagnostics = featureId != null,
                        explicitNotifTargets = explicitNotifTargets
                    )
                } else {
                    val snaps = withContext(Dispatchers.IO) { snapshotManager.loadAll() }
                    val (frozen, restricted, uninstalledU0) = OptimizationStateMapper.extractSnapshotSets(snaps)
                    SyncedDeviceSnapshot(
                        inventory = null,
                        mergedNotifPackages = uiState.value.selectedNotifPackages,
                        inspection = null,
                        diagnostics = null,
                        snapshots = snaps,
                        frozenPackages = frozen,
                        restrictedPackages = restricted,
                        uninstalledUser0Packages = uninstalledU0,
                        capabilities = uiState.value.deviceCapabilities,
                        unrestrictedHogs = uiState.value.unrestrictedHogPackages
                    )
                }

                val auditPreview = uiState.value.let { st ->
                    OptimizationStateMapper.applySyncedState(engine, sessionFlags, st, synced, connectedNow = connectedNow).copy(isAdbConnected = connectedNow)
                }
                val nextAudit = if (connectedNow) {
                    withContext(Dispatchers.Default) { OptimizationStateMapper.computeAuditReport(auditPreview) }
                } else null

                uiState.update { state ->
                    val base = OptimizationStateMapper.applySyncedState(engine, sessionFlags, state, synced, connectedNow = connectedNow)
                    val nextMap = base.featureStatuses.toMutableMap()
                    val nextTweaks = base.tweakStatuses.toMutableMap()
                    var resolvedPhase: ApplyPhase? = null
                    if (featureId != null) {
                        val inspected = nextMap[featureId]
                        val resolved = OptimizationStateMapper.resolveTrackedStatus(
                            res = res,
                            targetPhaseOnSuccess = targetPhaseOnSuccess,
                            inspectedEntry = inspected,
                            verificationRan = synced.inspection != null && inspected != null,
                            featureId = featureId,
                            tweakId = null,
                            successDetail = successDetail,
                            errMsg = errMsg,
                            driver = state.driver,
                            lang = lang
                        )
                        nextMap[featureId] = resolved
                        resolvedPhase = resolved.phase
                    }
                    if (tweakId != null) {
                        val inspected = nextTweaks[tweakId]
                        val resolved = OptimizationStateMapper.resolveTrackedStatus(
                            res = res,
                            targetPhaseOnSuccess = targetPhaseOnSuccess,
                            inspectedEntry = inspected,
                            verificationRan = synced.inspection != null && inspected != null,
                            featureId = null,
                            tweakId = tweakId,
                            successDetail = successDetail,
                            errMsg = errMsg,
                            driver = state.driver,
                            lang = lang
                        )
                        nextTweaks[tweakId] = resolved
                        resolvedPhase = resolved.phase
                    }

                    val verificationDisagreed = res.isSuccess &&
                        resolvedPhase != null &&
                        resolvedPhase != targetPhaseOnSuccess &&
                        featureId != FeatureId.BANKING_HIDE_ADB

                    base.copy(
                        isBusy = false,
                        operationProgress = null,
                        isAdbConnected = connectedNow,
                        adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                        featureStatuses = nextMap,
                        tweakStatuses = nextTweaks,
                        auditReport = nextAudit,
                        activeError = when {
                            !res.isSuccess -> UiErrorFormatter.buildFriendlyError(
                                title = if (state.language == AppLanguage.VI) "Không áp dụng được: $label" else "Failed: $label",
                                rawDetail = errMsg,
                                driver = state.driver,
                                lang = state.language,
                                source = source
                            )
                            verificationDisagreed -> AppErrorInfo(
                                title = if (state.language == AppLanguage.VI) "Chưa xác nhận được: $label" else "Could not verify: $label",
                                message = if (state.language == AppLanguage.VI) {
                                    "Lệnh ADB trả về thành công nhưng kiểm tra lại trên máy chưa khớp trạng thái mong muốn (có thể bị hãng/ROM chặn)."
                                } else {
                                    "The ADB command exited 0, but re-checking the device did not confirm the expected state (it may be overridden by the ROM)."
                                },
                                source = source
                            )
                            else -> null
                        },
                        lastSuccessBanner = if (res.isSuccess && !verificationDisagreed) {
                            if (featureId == FeatureId.BANKING_HIDE_ADB) {
                                if (state.language == AppLanguage.VI) {
                                    "Đã tắt ADB & Tùy chọn nhà phát triển. Nếu Ngân hàng / VNeID vẫn cảnh báo, hãy kiểm tra thêm Trợ năng, VPN, vị trí giả, bootloader hoặc root."
                                } else {
                                    "ADB & Developer Options turned off. Banking / VNeID apps may also check Accessibility, VPN, Mock Location, bootloader, or root status."
                                }
                            } else {
                                if (state.language == AppLanguage.VI) "Đã áp dụng thành công: $label" else "Applied successfully: $label"
                            }
                        } else null
                    )
                }
                appendLog(
                    if (res.isSuccess) LogSeverity.SUCCESS else LogSeverity.ERROR,
                    if (res.isSuccess) "[OK] $label" else "[ERR] $label: $errMsg"
                )
            } finally {
                uiState.update { st ->
                    if (st.isBusy || st.operationProgress != null) {
                        st.copy(isBusy = false, operationProgress = null)
                    } else st
                }
            }
        }
    }

    suspend fun runPackageAction(
        label: String,
        refreshInventoryOnSuccess: Boolean = false,
        requireYear2020: Boolean = true,
        block: suspend () -> ShellResult
    ) {
        operationMutex.withLock {
            try {
                val cur = uiState.value
                val lang = cur.language
                if (!requireReadyForMutation(cur, lang, "PackageAction", requireYear2020)) return@withLock
                uiState.update {
                    it.copy(
                        isBusy = true,
                        operationProgress = OperationProgress(
                            title = label,
                            currentStepLabel = if (lang == AppLanguage.VI) "1/2 • Đang áp dụng qua ADB..." else "1/2 • Applying via ADB...",
                            completedSteps = 0,
                            totalSteps = 2
                        ),
                        activeError = null,
                        lastSuccessBanner = null
                    )
                }
                val res = block()
                uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "2/2 • Đồng bộ danh sách gói..." else "2/2 • Refreshing app state...",
                            completedSteps = 1
                        )
                    )
                }

                val connectedNow = adb.isSessionConnected
                val synced = fetchSyncedState(
                    refreshInventory = res.isSuccess && refreshInventoryOnSuccess && connectedNow,
                    inspectFeatures = res.isSuccess && connectedNow,
                    readDiagnostics = false,
                    probeHogs = res.isSuccess && connectedNow && refreshInventoryOnSuccess
                )
                val fallbackErr = if (lang == AppLanguage.VI) "Không thể thực thi thao tác." else "Could not execute action."
                val errMsg = res.error.ifBlank { res.output.ifBlank { fallbackErr } }

                val previewState = uiState.value.let { st ->
                    OptimizationStateMapper.applySyncedState(engine, sessionFlags, st, synced, connectedNow = connectedNow).copy(isAdbConnected = connectedNow)
                }
                val nextAudit = if (connectedNow) {
                    withContext(Dispatchers.Default) { OptimizationStateMapper.computeAuditReport(previewState) }
                } else null

                uiState.update { state ->
                    applySyncedStateAndFinishPackageAction(state, synced, connectedNow, nextAudit, res, label, errMsg)
                }
                appendLog(
                    if (res.isSuccess) LogSeverity.SUCCESS else LogSeverity.ERROR,
                    if (res.isSuccess) "[OK] $label" else "[ERR] $label: $errMsg"
                )
            } finally {
                uiState.update { st ->
                    if (st.isBusy || st.operationProgress != null) {
                        st.copy(isBusy = false, operationProgress = null)
                    } else st
                }
            }
        }
    }

    private fun applySyncedStateAndFinishPackageAction(
        state: MainUiState,
        synced: SyncedDeviceSnapshot,
        connectedNow: Boolean,
        nextAudit: vn.xachandgo.adb.features.DeviceAuditReport?,
        res: ShellResult,
        label: String,
        errMsg: String
    ): MainUiState = OptimizationStateMapper.applySyncedState(
        engine = engine,
        flags = sessionFlags,
        state = state,
        synced = synced,
        connectedNow = connectedNow
    ).copy(
        isBusy = false,
        operationProgress = null,
        isAdbConnected = connectedNow,
        adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
        auditReport = nextAudit,
        activeError = if (res.isSuccess) null else UiErrorFormatter.buildFriendlyError(
            title = if (state.language == AppLanguage.VI) "Thao tác thất bại: $label" else "Action failed: $label",
            rawDetail = errMsg,
            driver = state.driver,
            lang = state.language,
            source = "PackageAction"
        ),
        lastSuccessBanner = if (res.isSuccess) {
            if (state.language == AppLanguage.VI) "Thành công: $label" else "Completed: $label"
        } else null
    )

    companion object {
        private const val BATCH_PROGRESS_MIN_INTERVAL_MS = 100L
    }
}
