package vn.xachandgo.adb.ui

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xachandgo.adb.adb.AdbErrorKind
import vn.xachandgo.adb.adb.AdbFailureException
import vn.xachandgo.adb.adb.AdbSetupInspector
import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.PairingInputParser
import vn.xachandgo.adb.adb.PairingParseResult
import vn.xachandgo.adb.adb.WirelessPairingBridge
import vn.xachandgo.adb.adb.WirelessPairingStatus

/**
 * Coordinates Wireless ADB pairing, connection, auto-reconnect, status sync,
 * and notification-pairing bridge event mapping.
 */
internal class ConnectionController(
    private val application: Application,
    private val adb: AdbShellGateway,
    private val operationMutex: Mutex,
    private val uiState: MutableStateFlow<MainUiState>,
    private val optimizationRunner: OptimizationRunner,
    private val isBankingLocked: () -> Boolean,
    private val clearBankingSafeLock: () -> Unit,
    private val appendLog: (LogSeverity, String) -> Unit
) {

    var autoConnectAttemptedThisResume: Boolean = false
    private var lastHandledPairingEventId: Long = WirelessPairingBridge.status.value.eventId

    fun handlePairingBridgeEvent(
        pairing: WirelessPairingStatus,
        onRequestRefresh: () -> Unit
    ) {
        uiState.update { state ->
            state.copy(
                isNotificationPairingActive = pairing.isNotificationRunning,
                discoveredPairingPort = pairing.discoveredPairingPort ?: state.discoveredPairingPort,
                discoveredConnectPort = pairing.discoveredConnectPort ?: state.discoveredConnectPort
            )
        }
        if (pairing.eventId <= lastHandledPairingEventId) return
        lastHandledPairingEventId = pairing.eventId
        when {
            pairing.isBusy && pairing.statusMessage.isNotBlank() -> {
                if (!operationMutex.isLocked) {
                    uiState.update {
                        it.copy(
                            adbConnectionPhase = AdbConnectionPhase.PAIRING,
                            operationProgress = OperationProgress(
                                title = if (it.language == AppLanguage.VI) "Đang ghép đôi ADB..." else "Pairing ADB...",
                                currentStepLabel = pairing.statusMessage,
                                isIndeterminate = true
                            )
                        )
                    }
                }
            }
            pairing.isConnected -> {
                val lang = uiState.value.language
                val tag = if (lang == AppLanguage.VI) "Ghép đôi nhanh" else "QuickPairing"
                appendLog(LogSeverity.SUCCESS, "[$tag] ${pairing.statusMessage}")
                clearBankingSafeLock()
                val sessionAlive = adb.isSessionConnected
                val ownsLock = operationMutex.isLocked
                uiState.update {
                    it.copy(
                        hasPairedPreviously = true,
                        bankingApplied = false,
                        adbConnectionPhase = when {
                            ownsLock -> it.adbConnectionPhase
                            sessionAlive -> AdbConnectionPhase.CONNECTED
                            else -> AdbConnectionPhase.CONNECTING
                        },
                        operationProgress = if (ownsLock) it.operationProgress else null,
                        lastSuccessBanner = pairing.statusMessage,
                        activeError = null
                    )
                }
                if (!ownsLock) onRequestRefresh()
            }
            pairing.isError && pairing.statusMessage.isNotBlank() -> {
                val lang = uiState.value.language
                val tag = if (lang == AppLanguage.VI) "Ghép đôi nhanh" else "QuickPairing"
                appendLog(LogSeverity.ERROR, "[$tag] ${pairing.statusMessage}")
                if (!operationMutex.isLocked) {
                    uiState.update {
                        it.copy(
                            adbConnectionPhase = AdbConnectionPhase.ERROR,
                            operationProgress = null,
                            discoveredPairingPort = null,
                            discoveredConnectPort = null,
                            activeError = AppErrorInfo(
                                title = if (it.language == AppLanguage.VI) "Ghép đôi chưa thành công" else "Pairing Failed",
                                message = pairing.statusMessage,
                                source = "NotificationPairing"
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun syncConnectionState() {
        val bridge = WirelessPairingBridge.status.value
        val device = uiState.value.device
        val readiness = withContext(Dispatchers.IO) {
            AdbSetupInspector.inspect(application, device)
        }
        uiState.update {
            it.copy(
                isNotificationPairingActive = bridge.isNotificationRunning,
                hasPairedPreviously = it.hasPairedPreviously || adb.hasPairedPreviously,
                adbSetupReadiness = readiness
            )
        }
        if (!operationMutex.tryLock()) return
        try {
            val state = uiState.value
            if (adb.isSessionConnected &&
                !state.isBusy &&
                (!state.isAdbConnected || state.installedPackages.isEmpty())
            ) {
                refreshDeviceStatusInternal()
            } else if (!adb.isSessionConnected &&
                !autoConnectAttemptedThisResume &&
                !isBankingLocked() &&
                !state.isBusy &&
                (adb.hasPairedPreviously || state.discoveredConnectPort != null) &&
                readiness.wirelessDebuggingEnabled != false
            ) {
                autoConnectAttemptedThisResume = true
                val res = try {
                    adb.connectLocal(null)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
                if (res?.getOrDefault(false) == true && adb.isSessionConnected) {
                    uiState.update {
                        it.copy(
                            hasPairedPreviously = true,
                            bankingApplied = false,
                            activeError = null
                        )
                    }
                    refreshDeviceStatusInternal()
                }
            }
        } finally {
            operationMutex.unlock()
        }
    }

    fun validatePairingInput(portText: String, code: String, lang: AppLanguage): PairingParseResult.Valid? {
        val parsed = PairingInputParser.parseAndValidate(portText, code)
        if (parsed is PairingParseResult.Invalid) {
            val msg = if (lang == AppLanguage.VI) parsed.messageVi else parsed.messageEn
            uiState.update {
                it.copy(
                    adbConnectionPhase = AdbConnectionPhase.ERROR,
                    activeError = AppErrorInfo(
                        title = if (lang == AppLanguage.VI) "Thông tin ghép đôi chưa hợp lệ" else "Invalid pairing details",
                        message = msg,
                        source = "WirelessADB"
                    )
                )
            }
            appendLog(LogSeverity.WARNING, msg)
            return null
        }
        return parsed as PairingParseResult.Valid
    }

    suspend fun pairAndConnect(valid: PairingParseResult.Valid) {
        operationMutex.withLock {
            try {
                val lang = uiState.value.language
                uiState.update {
                    it.copy(
                        isBusy = true,
                        adbConnectionPhase = AdbConnectionPhase.PAIRING,
                        operationProgress = OperationProgress(
                            title = if (lang == AppLanguage.VI) "Đang ghép đôi & kết nối ADB" else "Pairing & Connecting ADB",
                            currentStepLabel = if (lang == AppLanguage.VI) {
                                "Bước 1/3 • Xác thực mã ghép đôi cổng ${valid.port}..."
                            } else {
                                "Step 1/3 • Pairing on port ${valid.port}..."
                            },
                            completedSteps = 0,
                            totalSteps = 3
                        ),
                        activeError = null
                    )
                }
                val res = adb.pairLocal(valid.port, valid.code, valid.host)
                if (res.isSuccess && res.getOrDefault(false)) {
                    clearBankingSafeLock()
                    appendLog(
                        LogSeverity.SUCCESS,
                        if (lang == AppLanguage.VI) {
                            "Ghép đôi cổng ${valid.port} thành công. Đang tự động kết nối..."
                        } else {
                            "Paired on port ${valid.port}. Auto-connecting..."
                        }
                    )
                    uiState.update { it.copy(hasPairedPreviously = true, bankingApplied = false) }
                    performConnectInternal(portText = "", startStep = 1, totalSteps = 3)
                } else {
                    val errDetail = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                        ?: if (lang == AppLanguage.VI) {
                            "Không xác nhận được ghép đôi. Hãy kiểm tra lại Cổng và Mã 6 số đang hiển thị."
                        } else {
                            "Could not confirm pairing. Verify the displayed port and 6-digit code."
                        }
                    uiState.update {
                        OptimizationStateMapper.clearLiveDeviceState(it).copy(
                            isBusy = false,
                            isAdbConnected = false,
                            adbConnectionPhase = AdbConnectionPhase.ERROR,
                            operationProgress = null,
                            adbStatusMessage = buildAdbStatusText(false, 0, it.language),
                            activeError = AppErrorInfo(
                                title = if (lang == AppLanguage.VI) "Ghép đôi ADB thất bại" else "ADB Pairing Failed",
                                message = errDetail,
                                source = "WirelessADB"
                            )
                        )
                    }
                    appendLog(
                        LogSeverity.ERROR,
                        if (lang == AppLanguage.VI) {
                            "Ghép đôi thất bại (cổng ${valid.port}): $errDetail"
                        } else {
                            "Pairing failed (port ${valid.port}): $errDetail"
                        }
                    )
                }
            } finally {
                uiState.update { st ->
                    if (st.isBusy || st.operationProgress != null) {
                        st.copy(isBusy = false, operationProgress = null)
                    } else st
                }
            }
        }
    }

    suspend fun connectWirelessAdb(portText: String) {
        operationMutex.withLock {
            performConnectInternal(portText = portText, startStep = 0, totalSteps = 2)
        }
    }

    suspend fun refreshDeviceStatus() {
        operationMutex.withLock {
            refreshDeviceStatusInternal()
        }
    }

    suspend fun performConnectInternal(portText: String, startStep: Int, totalSteps: Int) {
        val lang = uiState.value.language
        val effectiveTotal = totalSteps + 2
        uiState.update {
            it.copy(
                isBusy = true,
                adbConnectionPhase = AdbConnectionPhase.CONNECTING,
                operationProgress = OperationProgress(
                    title = if (lang == AppLanguage.VI) "Đang kết nối Gỡ lỗi không dây" else "Connecting Wireless ADB",
                    currentStepLabel = if (lang == AppLanguage.VI) {
                        "Đang dò cổng & bắt tay TLS cục bộ..."
                    } else {
                        "Discovering port & performing TLS handshake..."
                    },
                    completedSteps = startStep,
                    totalSteps = effectiveTotal
                ),
                activeError = null
            )
        }

        try {
            val port = portText.trim().toIntOrNull()
            val res = adb.connectLocal(port)
            val connected = res.getOrDefault(false) && adb.isSessionConnected

            if (connected) {
                clearBankingSafeLock()
                uiState.update {
                    it.copy(
                        bankingApplied = false,
                        adbConnectionPhase = AdbConnectionPhase.VERIFYING,
                        operationProgress = OperationProgress(
                            title = if (lang == AppLanguage.VI) "Đang đồng bộ thiết bị" else "Syncing Device State",
                            currentStepLabel = if (lang == AppLanguage.VI) "Đang đọc danh sách ứng dụng..." else "Reading installed package inventory...",
                            completedSteps = (startStep + 1).coerceAtMost(effectiveTotal - 1),
                            totalSteps = effectiveTotal
                        )
                    )
                }
            }

            val synced = if (connected) {
                optimizationRunner.fetchSyncedState(
                    refreshInventory = true,
                    readDiagnostics = true,
                    probeHogs = true,
                    onInspectProgress = { done, total, label ->
                        val ratio = if (total > 0) done.toFloat() / total.toFloat() else 0.5f
                        val mappedStep = (startStep + 2 + (ratio * (effectiveTotal - startStep - 2)).toInt())
                            .coerceIn(0, effectiveTotal - 1)
                        uiState.update { st ->
                            st.copy(
                                operationProgress = st.operationProgress?.copy(
                                    currentStepLabel = if (lang == AppLanguage.VI) "Kiểm tra: $label" else "Checking: $label",
                                    completedSteps = mappedStep
                                )
                            )
                        }
                    }
                )
            } else {
                null
            }

            val (nextPhase, errMsg, suggestedFix) = mapConnectionResult(connected, res, lang)
            val auditReport = if (connected && synced != null) {
                val preview = optimizationRunner.applySyncedState(uiState.value, synced, connectedNow = true)
                    .copy(isAdbConnected = true)
                withContext(Dispatchers.Default) { optimizationRunner.computeAuditReport(preview) }
            } else null

            uiState.update { state ->
                val base = if (connected && synced != null) {
                    optimizationRunner.applySyncedState(state, synced, connectedNow = true)
                } else {
                    OptimizationStateMapper.clearLiveDeviceState(state)
                }
                base.copy(
                    isBusy = false,
                    isAdbConnected = connected,
                    adbConnectionPhase = nextPhase,
                    hasPairedPreviously = state.hasPairedPreviously || connected || adb.hasPairedPreviously,
                    operationProgress = null,
                    auditReport = if (connected) auditReport else null,
                    adbStatusMessage = buildAdbStatusText(connected, synced?.inventory?.allPackages?.size ?: 0, state.language),
                    activeError = if (connected) null else UiErrorFormatter.buildFriendlyError(
                        title = if (lang == AppLanguage.VI) "Kết nối ADB thất bại" else "ADB Connection Failed",
                        rawDetail = errMsg,
                        driver = state.driver,
                        lang = lang,
                        source = "WirelessADB",
                        defaultAction = suggestedFix
                    ),
                    lastSuccessBanner = if (connected) {
                        if (lang == AppLanguage.VI) "Đã kết nối ADB cục bộ thành công." else "Connected to local Wireless ADB."
                    } else null
                )
            }
            if (connected) {
                appendLog(
                    LogSeverity.SUCCESS,
                    if (lang == AppLanguage.VI) {
                        "Đã kết nối Gỡ lỗi không dây (đọc ${synced?.inventory?.allPackages?.size ?: 0} gói)."
                    } else {
                        "Connected to Wireless ADB (${synced?.inventory?.allPackages?.size ?: 0} packages)."
                    }
                )
            } else {
                appendLog(
                    LogSeverity.ERROR,
                    if (lang == AppLanguage.VI) "Kết nối ADB thất bại: $errMsg" else "ADB connection failed: $errMsg"
                )
            }
        } finally {
            uiState.update { st ->
                if (st.isBusy || st.operationProgress != null) {
                    st.copy(isBusy = false, operationProgress = null)
                } else st
            }
        }
    }

    suspend fun refreshDeviceStatusInternal() {
        val lang = uiState.value.language
        if (!adb.isSessionConnected) {
            uiState.update {
                OptimizationStateMapper.clearLiveDeviceState(it).copy(
                    isBusy = false,
                    isAdbConnected = false,
                    adbConnectionPhase = AdbConnectionPhase.DISCONNECTED,
                    operationProgress = null,
                    adbStatusMessage = buildAdbStatusText(false, 0, it.language)
                )
            }
            return
        }
        uiState.update {
            it.copy(
                isBusy = true,
                operationProgress = OperationProgress(
                    title = if (lang == AppLanguage.VI) "Đang đồng bộ trạng thái" else "Syncing Device Status",
                    currentStepLabel = if (lang == AppLanguage.VI) "1/2 • Đọc ứng dụng & tinh chỉnh..." else "1/2 • Reading packages & settings...",
                    completedSteps = 0,
                    totalSteps = 2
                )
            )
        }
        try {
            val synced = optimizationRunner.fetchSyncedState(
                refreshInventory = true,
                readDiagnostics = true,
                probeHogs = true,
                onInspectProgress = { done, total, _ ->
                    if (done >= total / 2) {
                        uiState.update { st ->
                            st.copy(
                                operationProgress = st.operationProgress?.copy(
                                    currentStepLabel = if (lang == AppLanguage.VI) "2/2 • Đọc thông số pin, RAM & bộ nhớ..." else "2/2 • Reading battery, RAM & storage...",
                                    completedSteps = 1
                                )
                            )
                        }
                    }
                }
            )
            val connectedNow = adb.isSessionConnected
            val auditReport = if (connectedNow) {
                val preview = optimizationRunner.applySyncedState(uiState.value, synced, connectedNow = true)
                    .copy(isAdbConnected = true)
                withContext(Dispatchers.Default) { optimizationRunner.computeAuditReport(preview) }
            } else null
            uiState.update { state ->
                val base = if (connectedNow) {
                    optimizationRunner.applySyncedState(state, synced, connectedNow = true)
                } else {
                    OptimizationStateMapper.clearLiveDeviceState(state)
                }
                base.copy(
                    isBusy = false,
                    isAdbConnected = connectedNow,
                    adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                    operationProgress = null,
                    auditReport = auditReport,
                    adbStatusMessage = buildAdbStatusText(
                        connectedNow,
                        if (connectedNow) synced.inventory?.allPackages?.size ?: state.installedPackages.size else 0,
                        state.language
                    )
                )
            }
            appendLog(
                LogSeverity.INFO,
                if (lang == AppLanguage.VI) {
                    "Đã đồng bộ trạng thái thiết bị (${synced.inventory?.allPackages?.size ?: 0} gói)."
                } else {
                    "Synced device state (${synced.inventory?.allPackages?.size ?: 0} packages)."
                }
            )
        } finally {
            uiState.update { st ->
                if (st.isBusy || st.operationProgress != null) {
                    st.copy(isBusy = false, operationProgress = null)
                } else st
            }
        }
    }

    companion object {
        fun buildAdbStatusText(connected: Boolean, packageCount: Int, language: AppLanguage): String =
            when (language) {
                AppLanguage.VI -> if (connected) {
                    if (packageCount > 0) "Đã kết nối ($packageCount gói)" else "Đã kết nối"
                } else "Chưa kết nối"
                AppLanguage.EN -> if (connected) {
                    if (packageCount > 0) "Connected ($packageCount packages)" else "Connected"
                } else "Disconnected"
            }

        fun notificationPermissionError(lang: AppLanguage): Pair<AppErrorInfo, String> {
            val msg = if (lang == AppLanguage.VI) {
                "Cần quyền Thông báo để hiển thị khung nhập mã 6 số trực tiếp trên thanh thông báo."
            } else {
                "Notification permission is required to show the inline 6-digit pairing reply."
            }
            val err = AppErrorInfo(
                title = if (lang == AppLanguage.VI) "Cần quyền Thông báo" else "Notification Permission Required",
                message = msg,
                source = "NotificationPermission"
            )
            return err to msg
        }

        fun notificationPairingStartedMessage(lang: AppLanguage): String =
            if (lang == AppLanguage.VI) {
                "Đã bật ghép đôi qua thông báo! Mở Ghép đôi bằng mã trên Cài đặt, kéo thông báo xuống và nhập 6 số."
            } else {
                "Notification pairing active! Open Pair with pairing code in Settings, pull down the shade and enter 6 digits."
            }

        fun mapConnectionResult(
            connected: Boolean,
            res: Result<Boolean>,
            lang: AppLanguage
        ): Triple<AdbConnectionPhase, String, ErrorSuggestedAction> {
            val failure = res.exceptionOrNull() as? AdbFailureException
            val nextPhase = when {
                connected -> AdbConnectionPhase.CONNECTED
                failure?.kind == AdbErrorKind.PAIRING_REQUIRED -> AdbConnectionPhase.PAIRING_REQUIRED
                else -> AdbConnectionPhase.ERROR
            }
            val errMsg = if (!connected) {
                res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                    ?: if (lang == AppLanguage.VI) {
                        "Không tìm thấy dịch vụ Gỡ lỗi không dây đang bật trên máy."
                    } else {
                        "Wireless debugging service was not found on this device."
                    }
            } else ""
            val suggestedFix = when (failure?.kind) {
                AdbErrorKind.PAIRING_REQUIRED, AdbErrorKind.AUTH_FAILED -> ErrorSuggestedAction.OPEN_PAIRING
                else -> ErrorSuggestedAction.OPEN_DEV_OPTIONS
            }
            return Triple(nextPhase, errMsg, suggestedFix)
        }
    }
}
