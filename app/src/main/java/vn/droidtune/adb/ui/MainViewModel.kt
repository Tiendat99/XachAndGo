package vn.droidtune.adb.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.droidtune.adb.BuildConfig
import vn.droidtune.adb.adb.AdbErrorKind
import vn.droidtune.adb.adb.AdbFailureException
import vn.droidtune.adb.adb.AdbShellGateway
import vn.droidtune.adb.adb.LocalAdbManager
import vn.droidtune.adb.adb.PairingInputParser
import vn.droidtune.adb.adb.PairingParseResult
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.adb.WirelessPairingBridge
import vn.droidtune.adb.core.ApkDownloadResult
import vn.droidtune.adb.core.AppReleaseInfo
import vn.droidtune.adb.core.AppUpdateRepository
import vn.droidtune.adb.core.BloatwareEntry
import vn.droidtune.adb.core.DeviceInfo
import vn.droidtune.adb.core.DeviceInspector
import vn.droidtune.adb.core.DriverLoadResult
import vn.droidtune.adb.core.DriverTweak
import vn.droidtune.adb.core.GitHubDriverLoader
import vn.droidtune.adb.core.GitHubUpdateChecker
import vn.droidtune.adb.core.OemDriver
import vn.droidtune.adb.core.OemDriverRepository
import vn.droidtune.adb.core.SnapshotEntry
import vn.droidtune.adb.core.SnapshotManager
import vn.droidtune.adb.core.UpdateCheckResult
import vn.droidtune.adb.features.OptimizationEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainViewModel(
    application: Application,
    private val adb: AdbShellGateway,
    private val driverLoader: OemDriverRepository,
    private val snapshotManager: SnapshotManager,
    initialDevice: DeviceInfo,
    autoLoadDriver: Boolean = true,
    private val updateChecker: AppUpdateRepository = GitHubUpdateChecker(application.applicationContext),
    autoCheckUpdates: Boolean = false
) : AndroidViewModel(application) {

    @Suppress("unused")
    constructor(application: Application) : this(
        application = application,
        adb = LocalAdbManager.getInstance(application.applicationContext),
        driverLoader = GitHubDriverLoader(application.applicationContext),
        snapshotManager = SnapshotManager(application.applicationContext),
        initialDevice = DeviceInspector.inspect(application.applicationContext),
        autoLoadDriver = true,
        updateChecker = GitHubUpdateChecker(application.applicationContext),
        autoCheckUpdates = true
    )

    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val engine = OptimizationEngine(adb, snapshotManager)

    private var artAppliedThisSession = false
    private var bankingAppliedThisSession = false
    private var lastNotificationTargets = listOf("com.google.android.gms", "com.zing.zalo", "com.facebook.orca")
    private var lastHandledPairingEventId = WirelessPairingBridge.status.value.eventId

    private val _uiState = MutableStateFlow(
        buildInitialState(
            device = initialDevice,
            isAdbConnected = adb.isSessionConnected,
            hasPairedPreviously = adb.hasPairedPreviously,
            snapshots = snapshotManager.loadAll(),
            language = readSavedLanguage(),
            themeMode = readSavedThemeMode()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        observeNotificationPairing()
        observeMdnsDiscoveryIfAvailable()
        if (autoLoadDriver) {
            loadDriver()
        }
        if (autoCheckUpdates) {
            checkForUpdates(userInitiated = false)
        }
    }

    private fun observeNotificationPairing() {
        viewModelScope.launch {
            WirelessPairingBridge.status.collect { pairing ->
                _uiState.update { state ->
                    state.copy(
                        isNotificationPairingActive = pairing.isNotificationRunning,
                        discoveredPairingPort = pairing.discoveredPairingPort ?: state.discoveredPairingPort,
                        discoveredConnectPort = pairing.discoveredConnectPort ?: state.discoveredConnectPort
                    )
                }
                if (pairing.eventId > lastHandledPairingEventId) {
                    lastHandledPairingEventId = pairing.eventId
                    when {
                        pairing.isBusy && pairing.statusMessage.isNotBlank() -> {
                            _uiState.update {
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
                        pairing.isConnected -> {
                            appendLog(LogSeverity.SUCCESS, "[Ghép đôi nhanh] ${pairing.statusMessage}")
                            bankingAppliedThisSession = false
                            _uiState.update {
                                it.copy(
                                    hasPairedPreviously = true,
                                    bankingApplied = false,
                                    adbConnectionPhase = AdbConnectionPhase.CONNECTED,
                                    operationProgress = null,
                                    lastSuccessBanner = pairing.statusMessage,
                                    activeError = null
                                )
                            }
                            refreshDeviceStatus()
                        }
                        pairing.isError && pairing.statusMessage.isNotBlank() -> {
                            appendLog(LogSeverity.ERROR, "[Ghép đôi nhanh] ${pairing.statusMessage}")
                            _uiState.update {
                                it.copy(
                                    adbConnectionPhase = AdbConnectionPhase.ERROR,
                                    operationProgress = null,
                                    activeError = AppErrorInfo(
                                        title = if (it.language == AppLanguage.VI) {
                                            "Ghép đôi chưa thành công"
                                        } else {
                                            "Pairing Failed"
                                        },
                                        message = pairing.statusMessage,
                                        source = "NotificationPairing"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun observeMdnsDiscoveryIfAvailable() {
        val localAdb = adb as? LocalAdbManager ?: return
        viewModelScope.launch {
            localAdb.discoveryGateway.state.collect { discovered ->
                _uiState.update {
                    it.copy(
                        discoveredPairingPort = discovered.pairingEndpoint?.port,
                        discoveredConnectPort = discovered.connectEndpoint?.port
                    )
                }
            }
        }
    }

    fun startPassiveDiscovery() {
        val localAdb = adb as? LocalAdbManager ?: return
        runCatching {
            localAdb.discoveryGateway.startDiscovery(includePairing = true, includeConnect = true)
        }
    }

    fun stopPassiveDiscovery() {
        val localAdb = adb as? LocalAdbManager ?: return
        if (!WirelessPairingBridge.status.value.isNotificationRunning) {
            runCatching { localAdb.discoveryGateway.stopDiscovery() }
        }
    }

    fun syncConnectionState() {
        val bridge = WirelessPairingBridge.status.value
        _uiState.update {
            it.copy(
                isNotificationPairingActive = bridge.isNotificationRunning,
                hasPairedPreviously = it.hasPairedPreviously || adb.hasPairedPreviously
            )
        }
        if (adb.isSessionConnected && (!_uiState.value.isAdbConnected || _uiState.value.installedPackages.isEmpty())) {
            refreshDeviceStatus()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.code).apply()
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun toggleThemeMode(currentlyDark: Boolean) {
        val next = if (currentlyDark) ThemeMode.LIGHT else ThemeMode.DARK
        setThemeMode(next)
    }

    fun reportNotificationPermissionNeeded() {
        val lang = _uiState.value.language
        val msg = if (lang == AppLanguage.VI) {
            "Cần quyền Thông báo để hiển thị khung nhập mã 6 số trực tiếp trên thanh thông báo."
        } else {
            "Notification permission is required to show the inline 6-digit pairing reply."
        }
        _uiState.update {
            it.copy(
                activeError = AppErrorInfo(
                    title = if (lang == AppLanguage.VI) "Cần quyền Thông báo" else "Notification Permission Required",
                    message = msg,
                    source = "NotificationPermission"
                )
            )
        }
        appendLog(LogSeverity.WARNING, msg)
    }

    fun notifyNotificationPairingStarted() {
        val lang = _uiState.value.language
        val msg = if (lang == AppLanguage.VI) {
            "Đã bật ghép đôi qua thông báo! Mở Ghép đôi bằng mã trên Cài đặt, kéo thông báo xuống và chỉ cần nhập 6 số."
        } else {
            "Notification pairing active! Open Pair with pairing code in Settings, pull down the notification and enter the 6 digits."
        }
        _uiState.update {
            it.copy(
                isNotificationPairingActive = true,
                adbConnectionPhase = AdbConnectionPhase.DISCOVERING,
                lastSuccessBanner = msg,
                activeError = null
            )
        }
        appendLog(LogSeverity.INFO, msg)
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
        _uiState.update { state ->
            state.copy(
                language = language,
                adbStatusMessage = buildAdbStatusText(state.isAdbConnected, state.installedPackages.size, language)
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(activeError = null) }
    }

    fun clearSuccessBanner() {
        _uiState.update { it.copy(lastSuccessBanner = null) }
    }

    fun dismissUpdateBanner() {
        _uiState.update { it.copy(updateState = UpdateUiState.Idle) }
    }

    fun updateDriverBaseUrl(newUrl: String) {
        _uiState.update { it.copy(driverBaseUrl = newUrl.trim()) }
    }

    fun loadDriver(baseUrlOverride: String? = null) {
        val urlToUse = (baseUrlOverride ?: _uiState.value.driverBaseUrl).trim()
        viewModelScope.launch {
            val dev = _uiState.value.device
            if (!dev.isYear2020OrNewer) {
                val msg = "Bị khóa an toàn: Thiết bị ra mắt trước 2020 (API gốc ${dev.firstApiLevel} < 29)."
                _uiState.update {
                    it.copy(
                        driverStatus = msg,
                        driverError = true,
                        featureStatuses = engine.buildOfflineStatuses(dev, null)
                    )
                }
                appendLog(LogSeverity.WARNING, msg)
                return@launch
            }
            _uiState.update {
                it.copy(
                    isBusy = true,
                    driverBaseUrl = urlToUse,
                    driverError = false,
                    driverStatus = "Đang tải hồ sơ máy cho ${dev.manufacturer}..."
                )
            }
            when (val res = driverLoader.loadForDevice(dev, urlToUse)) {
                is DriverLoadResult.Success -> {
                    val src = if (res.driver.fromCache) "bộ nhớ đệm ngoại tuyến" else "GitHub"
                    val inspected = if (adb.isSessionConnected) {
                        engine.inspectAppliedFeatures(
                            dev,
                            res.driver,
                            lastNotificationTargets,
                            artAppliedThisSession,
                            bankingAppliedThisSession
                        )
                    } else {
                        null
                    }
                    val baseStatuses = inspected?.featureStatuses
                        ?: mergeAvailabilityWithExisting(_uiState.value.featureStatuses, dev, res.driver)
                    val tweakStatuses = inspected?.tweakStatuses
                        ?: engine.buildOfflineTweakStatuses(dev, res.driver)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            driver = res.driver,
                            driverError = false,
                            driverStatus = "${res.driver.brand} ($src)",
                            featureStatuses = baseStatuses,
                            tweakStatuses = tweakStatuses
                        )
                    }
                    appendLog(LogSeverity.SUCCESS, "Đã nạp hồ sơ máy ${res.driver.id} từ $src.")
                }
                is DriverLoadResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            driverError = true,
                            driverStatus = res.message,
                            activeError = AppErrorInfo(
                                title = "Không tải được hồ sơ máy",
                                message = res.message,
                                source = "DriverLoader"
                            )
                        )
                    }
                    appendLog(LogSeverity.ERROR, "Lỗi hồ sơ máy: ${res.message}")
                }
            }
        }
    }

    fun pairWirelessAdb(portText: String, code: String) {
        val parsed = PairingInputParser.parseAndValidate(portText, code)
        if (parsed is PairingParseResult.Invalid) {
            val msg = if (_uiState.value.language == AppLanguage.VI) parsed.messageVi else parsed.messageEn
            _uiState.update {
                it.copy(
                    adbConnectionPhase = AdbConnectionPhase.ERROR,
                    activeError = AppErrorInfo(
                        title = if (_uiState.value.language == AppLanguage.VI) {
                            "Thông tin ghép đôi chưa hợp lệ"
                        } else {
                            "Invalid pairing details"
                        },
                        message = msg,
                        source = "WirelessADB"
                    )
                )
            }
            appendLog(LogSeverity.WARNING, msg)
            return
        }
        val valid = parsed as PairingParseResult.Valid
        val port = valid.port
        val cleanCode = valid.code
        viewModelScope.launch {
            val lang = _uiState.value.language
            _uiState.update {
                it.copy(
                    isBusy = true,
                    adbConnectionPhase = AdbConnectionPhase.PAIRING,
                    operationProgress = OperationProgress(
                        title = if (lang == AppLanguage.VI) "Đang ghép đôi & kết nối ADB" else "Pairing & Connecting ADB",
                        currentStepLabel = if (lang == AppLanguage.VI) {
                            "Bước 1/3 • Xác thực mã ghép đôi cổng $port..."
                        } else {
                            "Step 1/3 • Pairing on port $port..."
                        },
                        completedSteps = 0,
                        totalSteps = 3
                    ),
                    activeError = null
                )
            }
            val res = adb.pairLocal(port, cleanCode, valid.host)
            if (res.isSuccess && res.getOrDefault(false)) {
                appendLog(LogSeverity.SUCCESS, "Ghép đôi cổng $port thành công. Đang tự động kết nối...")
                _uiState.update { it.copy(hasPairedPreviously = true) }
                performConnectInternal(portText = "", startStep = 1, totalSteps = 3)
            } else {
                val errDetail = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                    ?: "Không xác nhận được ghép đôi. Hãy kiểm tra lại Cổng và Mã 6 số đang hiển thị."
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        adbConnectionPhase = AdbConnectionPhase.ERROR,
                        operationProgress = null,
                        activeError = AppErrorInfo(
                            title = if (lang == AppLanguage.VI) "Ghép đôi ADB thất bại" else "ADB Pairing Failed",
                            message = errDetail,
                            source = "WirelessADB"
                        )
                    )
                }
                appendLog(LogSeverity.ERROR, "Ghép đôi thất bại (cổng $port): $errDetail")
            }
        }
    }

    fun connectWirelessAdb(portText: String = "") {
        viewModelScope.launch {
            performConnectInternal(portText = portText, startStep = 0, totalSteps = 2)
        }
    }

    private suspend fun performConnectInternal(portText: String, startStep: Int, totalSteps: Int) {
        val lang = _uiState.value.language
        _uiState.update {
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
                    totalSteps = totalSteps
                ),
                activeError = null
            )
        }

        val port = portText.trim().toIntOrNull()
        val res = adb.connectLocal(port)
        val connected = res.getOrDefault(false) && adb.isSessionConnected

        if (connected) {
            bankingAppliedThisSession = false
            _uiState.update {
                it.copy(
                    bankingApplied = false,
                    adbConnectionPhase = AdbConnectionPhase.VERIFYING,
                    operationProgress = OperationProgress(
                        title = if (lang == AppLanguage.VI) "Đang đồng bộ thiết bị" else "Syncing Device State",
                        currentStepLabel = if (lang == AppLanguage.VI) {
                            "Đang đọc danh sách gói & trạng thái tối ưu..."
                        } else {
                            "Reading package inventory & optimization state..."
                        },
                        completedSteps = (totalSteps - 1).coerceAtLeast(1),
                        totalSteps = totalSteps
                    )
                )
            }
        }

        val inventory = if (connected) engine.queryPackageInventory() else null
        val currentState = _uiState.value
        val inspection = if (connected) {
            engine.inspectAppliedFeatures(
                device = currentState.device,
                driver = currentState.driver,
                notificationTargets = lastNotificationTargets,
                artAlreadyApplied = artAppliedThisSession,
                bankingAlreadyApplied = bankingAppliedThisSession
            )
        } else {
            null
        }

        val failure = res.exceptionOrNull() as? AdbFailureException
        val nextPhase = when {
            connected -> AdbConnectionPhase.CONNECTED
            failure?.kind == AdbErrorKind.PAIRING_REQUIRED -> AdbConnectionPhase.PAIRING_REQUIRED
            else -> AdbConnectionPhase.ERROR
        }

        val errMsg = if (!connected) {
            res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                ?: "Không tìm thấy dịch vụ Gỡ lỗi không dây đang bật trên máy."
        } else {
            ""
        }
        _uiState.update { state ->
            state.copy(
                isBusy = false,
                isAdbConnected = connected,
                adbConnectionPhase = nextPhase,
                hasPairedPreviously = state.hasPairedPreviously || connected || adb.hasPairedPreviously,
                operationProgress = null,
                adbStatusMessage = buildAdbStatusText(connected, inventory?.allPackages?.size ?: 0, state.language),
                installedPackages = inventory?.allPackages ?: emptySet(),
                enabledPackages = inventory?.enabledPackages ?: emptySet(),
                disabledPackages = inventory?.disabledPackages ?: emptySet(),
                featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
                tweakStatuses = inspection?.tweakStatuses ?: state.tweakStatuses,
                activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                activeError = if (connected) null else AppErrorInfo(
                    title = if (lang == AppLanguage.VI) "Kết nối ADB thất bại" else "ADB Connection Failed",
                    message = errMsg,
                    source = "WirelessADB"
                ),
                lastSuccessBanner = if (connected) {
                    if (lang == AppLanguage.VI) "Đã kết nối ADB cục bộ thành công." else "Connected to local Wireless ADB."
                } else {
                    null
                }
            )
        }
        if (connected) {
            appendLog(LogSeverity.SUCCESS, "Đã kết nối Gỡ lỗi không dây (đọc ${inventory?.allPackages?.size ?: 0} gói).")
        } else {
            appendLog(LogSeverity.ERROR, "Kết nối ADB thất bại: $errMsg")
        }
    }

    fun refreshDeviceStatus() {
        viewModelScope.launch {
            val lang = _uiState.value.language
            val connected = adb.isSessionConnected
            if (!connected) {
                _uiState.update {
                    it.copy(
                        isAdbConnected = false,
                        adbConnectionPhase = AdbConnectionPhase.DISCONNECTED,
                        operationProgress = null,
                        adbStatusMessage = buildAdbStatusText(false, 0, it.language)
                    )
                }
                return@launch
            }
            _uiState.update {
                it.copy(
                    isBusy = true,
                    operationProgress = OperationProgress(
                        title = if (lang == AppLanguage.VI) "Đang đồng bộ trạng thái" else "Syncing Device Status",
                        currentStepLabel = if (lang == AppLanguage.VI) {
                            "Kiểm tra gói ứng dụng & thông số hệ thống..."
                        } else {
                            "Inspecting packages & system settings..."
                        },
                        isIndeterminate = true
                    )
                )
            }
            val inventory = engine.queryPackageInventory()
            val cur = _uiState.value
            val inspection = engine.inspectAppliedFeatures(
                device = cur.device,
                driver = cur.driver,
                notificationTargets = lastNotificationTargets,
                artAlreadyApplied = artAppliedThisSession,
                bankingAlreadyApplied = bankingAppliedThisSession
            )
            _uiState.update { state ->
                state.copy(
                    isBusy = false,
                    isAdbConnected = true,
                    adbConnectionPhase = AdbConnectionPhase.CONNECTED,
                    operationProgress = null,
                    adbStatusMessage = buildAdbStatusText(true, inventory.allPackages.size, state.language),
                    installedPackages = inventory.allPackages,
                    enabledPackages = inventory.enabledPackages,
                    disabledPackages = inventory.disabledPackages,
                    featureStatuses = inspection.featureStatuses,
                    tweakStatuses = inspection.tweakStatuses,
                    activeDnsHost = inspection.privateDnsHost,
                    activeAnimationScale = inspection.windowScale
                )
            }
            appendLog(LogSeverity.INFO, "Đã đồng bộ trạng thái thiết bị (${inventory.allPackages.size} gói).")
        }
    }

    /**
     * 1-Tap Apply All Recommended optimizations sequentially with clear step-by-step % progress.
     */
    fun applyAllRecommended(
        extraNotifPackages: List<String>,
        includeArt: Boolean = false
    ) {
        viewModelScope.launch {
            val snapshotState = _uiState.value
            val lang = snapshotState.language
            val dev = snapshotState.device
            val driver = snapshotState.driver

            if (!snapshotState.isAdbConnected) {
                _uiState.update {
                    it.copy(
                        activeError = AppErrorInfo(
                            title = if (lang == AppLanguage.VI) "Chưa kết nối ADB" else "ADB Disconnected",
                            message = if (lang == AppLanguage.VI) {
                                "Vui lòng kết nối Gỡ lỗi không dây trước khi tối ưu 1 chạm."
                            } else {
                                "Please connect Wireless ADB before running 1-tap optimization."
                            },
                            source = "ApplyAll"
                        )
                    )
                }
                return@launch
            }

            if (!dev.isYear2020OrNewer) {
                _uiState.update {
                    it.copy(
                        activeError = AppErrorInfo(
                            title = if (lang == AppLanguage.VI) "Khóa an toàn (< 2020)" else "Pre-2020 Safety Lock",
                            message = "Thiết bị ra mắt trước 2020 (API gốc ${dev.firstApiLevel} < 29).",
                            source = "SafetyGate"
                        )
                    )
                }
                return@launch
            }

            val notifTargets = buildList {
                if (dev.hasGms) add("com.google.android.gms")
                addAll(extraNotifPackages.map { it.trim() }.filter { it.isNotEmpty() })
            }.distinct()
            lastNotificationTargets = notifTargets

            data class BatchStep(
                val featureId: FeatureId? = null,
                val tweakId: String? = null,
                val isDebloat: Boolean = false,
                val labelVi: String,
                val labelEn: String,
                val detail: String,
                val run: suspend () -> ShellResult
            )

            val debloatTargets = if (driver != null && snapshotState.installedPackages.isNotEmpty()) {
                driver.bloatware.filter { entry ->
                    entry.removal.equals("Recommended", ignoreCase = true) &&
                        entry.pkg in snapshotState.installedPackages &&
                        entry.pkg !in snapshotState.disabledPackages
                }
            } else {
                emptyList()
            }

            val steps = buildList {
                if (engine.needsNotificationFix(dev, driver) &&
                    snapshotState.featureStatuses[FeatureId.NOTIFICATIONS]?.phase != ApplyPhase.APPLIED
                ) {
                    add(
                        BatchStep(
                            featureId = FeatureId.NOTIFICATIONS,
                            labelVi = "Chống trễ thông báo (${notifTargets.size} app)",
                            labelEn = "Notification delay fix (${notifTargets.size} apps)",
                            detail = "${notifTargets.size} ứng dụng",
                            run = { engine.fixGmsNotifications(dev, driver, notifTargets) }
                        )
                    )
                }
                if (snapshotState.featureStatuses[FeatureId.PRIVATE_DNS]?.phase != ApplyPhase.APPLIED) {
                    add(
                        BatchStep(
                            featureId = FeatureId.PRIVATE_DNS,
                            labelVi = "Chặn quảng cáo DNS (AdGuard)",
                            labelEn = "AdGuard Private DNS",
                            detail = "dns.adguard-dns.com",
                            run = { engine.setPrivateDns(dev, driver, "dns.adguard-dns.com") }
                        )
                    )
                }
                if (snapshotState.featureStatuses[FeatureId.ANIMATION_SCALE]?.phase != ApplyPhase.APPLIED) {
                    add(
                        BatchStep(
                            featureId = FeatureId.ANIMATION_SCALE,
                            labelVi = "Tăng tốc hiệu ứng 0.5x",
                            labelEn = "0.5x Animation speed",
                            detail = "0.5x",
                            run = { engine.setAnimationScale(dev, driver, "0.5") }
                        )
                    )
                }
                if (driver?.supportsLocaleForce == true &&
                    snapshotState.featureStatuses[FeatureId.FORCE_LOCALE_VI]?.phase != ApplyPhase.APPLIED
                ) {
                    add(
                        BatchStep(
                            featureId = FeatureId.FORCE_LOCALE_VI,
                            labelVi = "Bật Tiếng Việt hệ thống (vi-VN)",
                            labelEn = "Force Vietnamese locale (vi-VN)",
                            detail = "vi-VN",
                            run = { engine.forceLocaleVi(dev, driver) }
                        )
                    )
                }
                driver?.tweaks.orEmpty()
                    .filter { dev.sdkInt >= it.minSdk }
                    .forEach { tweak ->
                        if (snapshotState.tweakStatuses[tweak.id]?.phase != ApplyPhase.APPLIED) {
                            add(
                                BatchStep(
                                    tweakId = tweak.id,
                                    labelVi = tweak.titleVi,
                                    labelEn = tweak.titleEn,
                                    detail = "${tweak.settings.size}/${tweak.settings.size}",
                                    run = { engine.applyDriverTweak(dev, driver, tweak) }
                                )
                            )
                        }
                    }
                debloatTargets.forEach { entry ->
                    add(
                        BatchStep(
                            isDebloat = true,
                            labelVi = "Tắt ứng dụng rác: ${entry.label}",
                            labelEn = "Disable bloatware: ${entry.label}",
                            detail = entry.pkg,
                            run = { engine.disableBloatwareSafe(dev, driver, entry) }
                        )
                    )
                }
                if (includeArt &&
                    snapshotState.featureStatuses[FeatureId.ART_DEXOPT]?.phase != ApplyPhase.APPLIED
                ) {
                    add(
                        BatchStep(
                            featureId = FeatureId.ART_DEXOPT,
                            labelVi = "Biên dịch mượt ứng dụng (ART)",
                            labelEn = "ART app compilation",
                            detail = "Hoàn tất",
                            run = { engine.runArtDexopt(dev, driver) }
                        )
                    )
                }
            }

            if (steps.isEmpty()) {
                val msg = if (lang == AppLanguage.VI) {
                    "Tất cả mục tối ưu khả dụng đã đạt 100%!"
                } else {
                    "All available optimizations are already 100% applied!"
                }
                _uiState.update { it.copy(lastSuccessBanner = msg, activeError = null) }
                return@launch
            }

            val total = steps.size
            val failures = mutableListOf<String>()
            var succeeded = 0
            var ranDebloat = false

            steps.forEachIndexed { index, step ->
                if (step.isDebloat) ranDebloat = true
                val stepLabel = if (lang == AppLanguage.VI) step.labelVi else step.labelEn
                _uiState.update { state ->
                    val nextMap = state.featureStatuses.toMutableMap()
                    val nextTweakMap = state.tweakStatuses.toMutableMap()
                    if (step.featureId != null) {
                        nextMap[step.featureId] = FeatureStatus(
                            phase = ApplyPhase.APPLYING,
                            detail = "",
                            updatedAtMs = System.currentTimeMillis()
                        )
                    }
                    if (step.tweakId != null) {
                        nextTweakMap[step.tweakId] = FeatureStatus(
                            phase = ApplyPhase.APPLYING,
                            detail = "",
                            updatedAtMs = System.currentTimeMillis()
                        )
                    }
                    state.copy(
                        isBusy = true,
                        activeError = null,
                        lastSuccessBanner = null,
                        featureStatuses = nextMap,
                        tweakStatuses = nextTweakMap,
                        operationProgress = OperationProgress(
                            title = if (lang == AppLanguage.VI) "Đang tối ưu 1 chạm" else "1-Tap Optimizing",
                            currentStepLabel = "${index + 1}/$total • $stepLabel",
                            completedSteps = index,
                            totalSteps = total
                        )
                    )
                }

                val res = step.run()
                if (res.isSuccess) {
                    succeeded++
                    if (step.featureId == FeatureId.ART_DEXOPT) {
                        artAppliedThisSession = true
                    }
                    appendLog(LogSeverity.SUCCESS, "[1-Tap OK] $stepLabel")
                } else {
                    val reason = enrichSecurityExceptionHint(
                        res.error.ifBlank { res.output.ifBlank { "Lỗi thực thi lệnh ADB" } },
                        driver,
                        lang
                    )
                    failures += "$stepLabel: $reason"
                    appendLog(LogSeverity.ERROR, "[1-Tap LỖI] $stepLabel: $reason")
                }

                _uiState.update { state ->
                    val nextMap = state.featureStatuses.toMutableMap()
                    val nextTweakMap = state.tweakStatuses.toMutableMap()
                    val statusResult = if (res.isSuccess) {
                        FeatureStatus(
                            phase = ApplyPhase.APPLIED,
                            detail = step.detail,
                            verifiedFromDevice = false,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    } else {
                        FeatureStatus(
                            phase = ApplyPhase.FAILED,
                            detail = res.error.ifBlank { res.output },
                            verifiedFromDevice = false,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    }
                    if (step.featureId != null) nextMap[step.featureId] = statusResult
                    if (step.tweakId != null) nextTweakMap[step.tweakId] = statusResult
                    state.copy(
                        featureStatuses = nextMap,
                        tweakStatuses = nextTweakMap,
                        operationProgress = state.operationProgress?.copy(completedSteps = index + 1)
                    )
                }
            }

            // Final verification sync on device
            val connectedNow = adb.isSessionConnected
            val refreshedInventory = if (connectedNow && ranDebloat) engine.queryPackageInventory() else null
            val inspection = if (connectedNow) {
                val cur = _uiState.value
                engine.inspectAppliedFeatures(
                    device = cur.device,
                    driver = cur.driver,
                    notificationTargets = lastNotificationTargets,
                    artAlreadyApplied = artAppliedThisSession,
                    bankingAlreadyApplied = bankingAppliedThisSession
                )
            } else {
                null
            }
            val currentSnapshots = snapshotManager.loadAll()

            _uiState.update { state ->
                val mergedMap = (inspection?.featureStatuses ?: state.featureStatuses).toMutableMap()
                val mergedTweaks = (inspection?.tweakStatuses ?: state.tweakStatuses).toMutableMap()
                steps.forEach { step ->
                    if (step.featureId != null) {
                        val curEntry = state.featureStatuses[step.featureId]
                        val inspectedEntry = mergedMap[step.featureId]
                        if (curEntry?.phase == ApplyPhase.FAILED) {
                            mergedMap[step.featureId] = curEntry
                        } else if (curEntry?.phase == ApplyPhase.APPLIED && inspectedEntry?.phase != ApplyPhase.APPLIED) {
                            mergedMap[step.featureId] = curEntry
                        }
                    }
                    if (step.tweakId != null) {
                        val curEntry = state.tweakStatuses[step.tweakId]
                        val inspectedEntry = mergedTweaks[step.tweakId]
                        if (curEntry?.phase == ApplyPhase.FAILED) {
                            mergedTweaks[step.tweakId] = curEntry
                        } else if (curEntry?.phase == ApplyPhase.APPLIED && inspectedEntry?.phase != ApplyPhase.APPLIED) {
                            mergedTweaks[step.tweakId] = curEntry
                        }
                    }
                }
                val finalState = state.copy(
                    isBusy = false,
                    isAdbConnected = connectedNow,
                    adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                    operationProgress = null,
                    snapshots = currentSnapshots,
                    installedPackages = refreshedInventory?.allPackages ?: state.installedPackages,
                    enabledPackages = refreshedInventory?.enabledPackages ?: state.enabledPackages,
                    disabledPackages = refreshedInventory?.disabledPackages ?: state.disabledPackages,
                    featureStatuses = mergedMap,
                    tweakStatuses = mergedTweaks,
                    activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                    activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                    activeError = if (failures.isEmpty()) null else AppErrorInfo(
                        title = if (lang == AppLanguage.VI) {
                            "Một số mục chưa áp dụng được ($succeeded/$total)"
                        } else {
                            "Some optimizations failed ($succeeded/$total)"
                        },
                        message = failures.joinToString("\n"),
                        source = "ApplyAll"
                    ),
                    lastSuccessBanner = null
                )
                val finalPercent = finalState.appliedPercent
                finalState.copy(
                    lastSuccessBanner = if (failures.isEmpty()) {
                        if (lang == AppLanguage.VI) {
                            "Đã áp dụng xong $succeeded/$total mục ($finalPercent%)!"
                        } else {
                            "Applied $succeeded/$total optimizations ($finalPercent%)!"
                        }
                    } else {
                        null
                    }
                )
            }
        }
    }

    /**
     * 1-Tap safe batch debloat for all Recommended bloatware packages currently installed & active.
     */
    fun debloatAllRecommended() {
        viewModelScope.launch {
            val state = _uiState.value
            val lang = state.language
            val driver = state.driver ?: return@launch
            val targets = driver.bloatware.filter { entry ->
                entry.removal.equals("Recommended", ignoreCase = true) &&
                    (state.installedPackages.isEmpty() || entry.pkg in state.installedPackages) &&
                    entry.pkg !in state.disabledPackages
            }
            if (targets.isEmpty()) {
                _uiState.update {
                    it.copy(
                        lastSuccessBanner = if (lang == AppLanguage.VI) {
                            "Tất cả ứng dụng rác Khuyên dùng đã được dọn!"
                        } else {
                            "All recommended bloatware apps are already cleaned!"
                        }
                    )
                }
                return@launch
            }

            val total = targets.size
            val failures = mutableListOf<String>()
            var cleaned = 0

            targets.forEachIndexed { index, entry ->
                _uiState.update {
                    it.copy(
                        isBusy = true,
                        activeError = null,
                        lastSuccessBanner = null,
                        operationProgress = OperationProgress(
                            title = if (lang == AppLanguage.VI) "Đang dọn ứng dụng rác" else "Cleaning Recommended Apps",
                            currentStepLabel = "${index + 1}/$total • ${entry.label}",
                            completedSteps = index,
                            totalSteps = total
                        )
                    )
                }
                val res = engine.disableBloatwareSafe(_uiState.value.device, driver, entry)
                if (res.isSuccess) {
                    cleaned++
                    appendLog(LogSeverity.SUCCESS, "[Debloat OK] ${entry.label} (${entry.pkg})")
                } else {
                    val err = res.error.ifBlank { res.output.ifBlank { "Lỗi" } }
                    failures += "${entry.label}: $err"
                    appendLog(LogSeverity.ERROR, "[Debloat LỖI] ${entry.pkg}: $err")
                }
            }

            val connectedNow = adb.isSessionConnected
            val inventory = if (connectedNow) engine.queryPackageInventory() else null
            val currentSnapshots = snapshotManager.loadAll()

            _uiState.update { cur ->
                cur.copy(
                    isBusy = false,
                    isAdbConnected = connectedNow,
                    operationProgress = null,
                    snapshots = currentSnapshots,
                    installedPackages = inventory?.allPackages ?: cur.installedPackages,
                    enabledPackages = inventory?.enabledPackages ?: cur.enabledPackages,
                    disabledPackages = inventory?.disabledPackages ?: cur.disabledPackages,
                    activeError = if (failures.isEmpty()) null else AppErrorInfo(
                        title = if (lang == AppLanguage.VI) {
                            "Dọn rác hoàn tất một phần ($cleaned/$total)"
                        } else {
                            "Partial clean completed ($cleaned/$total)"
                        },
                        message = failures.joinToString("\n"),
                        source = "DebloatAll"
                    ),
                    lastSuccessBanner = if (failures.isEmpty()) {
                        if (lang == AppLanguage.VI) {
                            "Đã tắt an toàn $cleaned/$total ứng dụng rác!"
                        } else {
                            "Safely disabled $cleaned/$total recommended apps!"
                        }
                    } else {
                        null
                    }
                )
            }
        }
    }

    fun fixNotifications(extraPackages: List<String>) {
        val targets = buildList {
            if (_uiState.value.device.hasGms) add("com.google.android.gms")
            addAll(extraPackages.map { it.trim() }.filter { it.isNotEmpty() })
        }.distinct()
        lastNotificationTargets = targets
        runFeatureAction(
            featureId = FeatureId.NOTIFICATIONS,
            label = "Chống trễ thông báo",
            successDetail = "${targets.size} ứng dụng"
        ) {
            engine.fixGmsNotifications(_uiState.value.device, _uiState.value.driver, targets)
        }
    }

    fun applyPrivateDns(hostname: String) {
        val clean = hostname.trim()
        val label = if (clean.isBlank()) "Khôi phục DNS mặc định" else "Đặt DNS riêng tư ($clean)"
        runFeatureAction(
            featureId = FeatureId.PRIVATE_DNS,
            label = label,
            successDetail = clean.ifBlank { "Mặc định" }
        ) {
            engine.setPrivateDns(_uiState.value.device, _uiState.value.driver, clean)
        }
    }

    fun applyAnimationScale(scale: String) {
        val clean = scale.trim()
        runFeatureAction(
            featureId = FeatureId.ANIMATION_SCALE,
            label = "Chỉnh tốc độ hiệu ứng ${clean}x",
            successDetail = "${clean}x"
        ) {
            engine.setAnimationScale(_uiState.value.device, _uiState.value.driver, clean)
        }
    }

    fun applyLocaleVi() {
        runFeatureAction(
            featureId = FeatureId.FORCE_LOCALE_VI,
            label = "Bật Tiếng Việt hệ thống (vi-VN)",
            successDetail = "vi-VN"
        ) {
            engine.forceLocaleVi(_uiState.value.device, _uiState.value.driver)
        }
    }

    fun runArtDexopt() {
        runFeatureAction(
            featureId = FeatureId.ART_DEXOPT,
            label = "Tối ưu biên dịch ứng dụng (ART)",
            successDetail = "Đã hoàn tất",
            onSuccessMark = { artAppliedThisSession = true }
        ) {
            engine.runArtDexopt(_uiState.value.device, _uiState.value.driver)
        }
    }

    fun applyDriverTweak(tweak: DriverTweak) {
        viewModelScope.launch {
            val cur = _uiState.value
            val lang = cur.language
            val label = if (lang == AppLanguage.VI) tweak.titleVi else tweak.titleEn
            _uiState.update { state ->
                val nextTweaks = state.tweakStatuses.toMutableMap()
                nextTweaks[tweak.id] = FeatureStatus(
                    phase = ApplyPhase.APPLYING,
                    updatedAtMs = System.currentTimeMillis()
                )
                state.copy(
                    isBusy = true,
                    operationProgress = OperationProgress(
                        title = label,
                        currentStepLabel = if (lang == AppLanguage.VI) "Đang thực thi qua ADB..." else "Executing via ADB...",
                        isIndeterminate = true
                    ),
                    activeError = null,
                    lastSuccessBanner = null,
                    tweakStatuses = nextTweaks
                )
            }

            val res = engine.applyDriverTweak(_uiState.value.device, _uiState.value.driver, tweak)
            val connectedNow = adb.isSessionConnected
            val inspection = if (connectedNow) {
                val nowState = _uiState.value
                engine.inspectAppliedFeatures(
                    device = nowState.device,
                    driver = nowState.driver,
                    notificationTargets = lastNotificationTargets,
                    artAlreadyApplied = artAppliedThisSession,
                    bankingAlreadyApplied = bankingAppliedThisSession
                )
            } else {
                null
            }
            val currentSnapshots = snapshotManager.loadAll()

            _uiState.update { state ->
                val nextTweaks = (inspection?.tweakStatuses ?: state.tweakStatuses).toMutableMap()
                val reason = enrichSecurityExceptionHint(
                    res.error.ifBlank { res.output.ifBlank { "Lỗi thực thi lệnh ADB" } },
                    state.driver,
                    lang
                )
                nextTweaks[tweak.id] = if (res.isSuccess) {
                    FeatureStatus(
                        phase = ApplyPhase.APPLIED,
                        detail = "${tweak.settings.size}/${tweak.settings.size}",
                        verifiedFromDevice = nextTweaks[tweak.id]?.verifiedFromDevice == true,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    FeatureStatus(
                        phase = ApplyPhase.FAILED,
                        detail = reason,
                        verifiedFromDevice = false,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
                state.copy(
                    isBusy = false,
                    operationProgress = null,
                    isAdbConnected = connectedNow,
                    adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                    snapshots = currentSnapshots,
                    featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
                    tweakStatuses = nextTweaks,
                    activeError = if (res.isSuccess) null else AppErrorInfo(
                        title = "Không áp dụng được: $label",
                        message = reason,
                        source = "TWEAK:${tweak.id}"
                    ),
                    lastSuccessBanner = if (res.isSuccess) {
                        if (lang == AppLanguage.VI) "Đã áp dụng: $label" else "Applied: $label"
                    } else null
                )
            }
            if (res.isSuccess) {
                appendLog(LogSeverity.SUCCESS, "[OK] $label")
            } else {
                appendLog(LogSeverity.ERROR, "[LỖI] $label: ${res.error.ifBlank { res.output }}")
            }
        }
    }

    fun hideAdbForBanking() {
        val lang = _uiState.value.language
        runFeatureAction(
            featureId = FeatureId.BANKING_HIDE_ADB,
            label = if (lang == AppLanguage.VI) "Tự đóng ADB & Kết thúc" else "Close ADB & Finish",
            successDetail = if (lang == AppLanguage.VI) "Đã đóng ADB" else "ADB Closed",
            onSuccessMark = {
                bankingAppliedThisSession = true
                _uiState.update {
                    it.copy(
                        bankingApplied = true,
                        isAdbConnected = false,
                        adbConnectionPhase = AdbConnectionPhase.DISCONNECTED,
                        adbStatusMessage = buildAdbStatusText(false, 0, it.language)
                    )
                }
            }
        ) {
            engine.hideAdbForBanking(_uiState.value.device, _uiState.value.driver)
        }
    }

    fun debloatItem(entry: BloatwareEntry) {
        runPackageAction("Tắt ứng dụng ${entry.label}", refreshInventoryOnSuccess = true) {
            engine.disableBloatwareSafe(_uiState.value.device, _uiState.value.driver, entry)
        }
    }

    fun freezeItem(entry: BloatwareEntry) {
        runPackageAction("Đóng băng ${entry.label}", refreshInventoryOnSuccess = true) {
            engine.suspendPackageSafe(_uiState.value.device, _uiState.value.driver, entry.pkg)
        }
    }

    fun rollback(entry: SnapshotEntry) {
        val shouldRefresh = entry.type == "package_disable" || entry.type == "package_suspend"
        runPackageAction("Khôi phục ${entry.target}", refreshInventoryOnSuccess = shouldRefresh) {
            engine.rollback(entry)
        }
    }

    fun checkForUpdates(userInitiated: Boolean = true) {
        viewModelScope.launch {
            _uiState.update { it.copy(updateState = UpdateUiState.Checking) }
            when (val res = updateChecker.checkForUpdate(BuildConfig.VERSION_NAME, BuildConfig.GITHUB_REPO)) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.update { it.copy(updateState = UpdateUiState.Available(res.release)) }
                    appendLog(LogSeverity.INFO, "Phát hiện bản cập nhật mới: ${res.release.versionTag}.")
                }
                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
                        it.copy(
                            updateState = if (userInitiated) UpdateUiState.UpToDate(res.latestVersion) else UpdateUiState.Idle
                        )
                    }
                    if (userInitiated) {
                        appendLog(LogSeverity.INFO, "Ứng dụng đang ở phiên bản mới nhất (${res.currentVersion}).")
                    }
                }
                is UpdateCheckResult.Error -> {
                    val nextState = if (!userInitiated) {
                        UpdateUiState.Idle
                    } else {
                        UpdateUiState.Error(res.message)
                    }
                    _uiState.update { it.copy(updateState = nextState) }
                    if (userInitiated) {
                        appendLog(LogSeverity.WARNING, "Kiểm tra cập nhật: ${res.message}")
                    }
                }
            }
        }
    }

    fun downloadUpdate(release: AppReleaseInfo) {
        viewModelScope.launch {
            _uiState.update { it.copy(updateState = UpdateUiState.Downloading(release, 0f)) }
            val result = updateChecker.downloadAndVerifyApk(release) { progress ->
                _uiState.update { state ->
                    if (state.updateState is UpdateUiState.Downloading) {
                        state.copy(updateState = UpdateUiState.Downloading(release, progress))
                    } else {
                        state
                    }
                }
            }
            when (result) {
                is ApkDownloadResult.Success -> {
                    _uiState.update {
                        it.copy(
                            updateState = UpdateUiState.ReadyToInstall(
                                release = release,
                                apkFile = result.apkFile,
                                sha256Verified = result.sha256Verified
                            ),
                            lastSuccessBanner = "Đã tải xong bản cập nhật ${release.versionTag}."
                        )
                    }
                    appendLog(
                        LogSeverity.SUCCESS,
                        "Đã tải APK ${release.versionTag} (SHA-256 verified=${result.sha256Verified})."
                    )
                }
                is ApkDownloadResult.Error -> {
                    _uiState.update {
                        it.copy(
                            updateState = UpdateUiState.Error(result.message),
                            activeError = AppErrorInfo(
                                title = "Tải bản cập nhật thất bại",
                                message = result.message,
                                source = "Updater"
                            )
                        )
                    }
                    appendLog(LogSeverity.ERROR, "Tải cập nhật thất bại: ${result.message}")
                }
            }
        }
    }

    private fun runFeatureAction(
        featureId: FeatureId,
        label: String,
        successDetail: String,
        onSuccessMark: (() -> Unit)? = null,
        block: suspend () -> ShellResult
    ) {
        viewModelScope.launch {
            _uiState.update { state ->
                val updatedMap = state.featureStatuses.toMutableMap()
                updatedMap[featureId] = FeatureStatus(
                    phase = ApplyPhase.APPLYING,
                    detail = "",
                    updatedAtMs = System.currentTimeMillis()
                )
                state.copy(
                    isBusy = true,
                    operationProgress = OperationProgress(
                        title = label,
                        currentStepLabel = if (state.language == AppLanguage.VI) {
                            "Đang thực thi qua ADB..."
                        } else {
                            "Executing via ADB..."
                        },
                        isIndeterminate = true
                    ),
                    activeError = null,
                    lastSuccessBanner = null,
                    featureStatuses = updatedMap
                )
            }
            val res = block()
            if (res.isSuccess) {
                onSuccessMark?.invoke()
            }
            val connectedNow = adb.isSessionConnected
            val inspection = if (connectedNow) {
                val cur = _uiState.value
                engine.inspectAppliedFeatures(
                    device = cur.device,
                    driver = cur.driver,
                    notificationTargets = lastNotificationTargets,
                    artAlreadyApplied = artAppliedThisSession,
                    bankingAlreadyApplied = bankingAppliedThisSession
                )
            } else {
                null
            }
            val currentSnapshots = snapshotManager.loadAll()
            val frozen = currentSnapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()

            _uiState.update { state ->
                val nextMap = (inspection?.featureStatuses ?: state.featureStatuses).toMutableMap()
                if (res.isSuccess) {
                    val inspectedEntry = nextMap[featureId]
                    val confirmedApplied = inspectedEntry?.phase == ApplyPhase.APPLIED
                    nextMap[featureId] = FeatureStatus(
                        phase = ApplyPhase.APPLIED,
                        detail = if (confirmedApplied && inspectedEntry?.detail?.isNotBlank() == true) {
                            inspectedEntry.detail
                        } else {
                            successDetail
                        },
                        verifiedFromDevice = confirmedApplied,
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    val reason = res.error.ifBlank { res.output.ifBlank { "Lỗi thực thi lệnh ADB" } }
                    nextMap[featureId] = FeatureStatus(
                        phase = ApplyPhase.FAILED,
                        detail = reason,
                        verifiedFromDevice = false,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }

                val errMsg = res.error.ifBlank { res.output.ifBlank { "Không thể thực thi lệnh." } }
                state.copy(
                    isBusy = false,
                    operationProgress = null,
                    isAdbConnected = connectedNow,
                    adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                    snapshots = currentSnapshots,
                    frozenPackages = frozen,
                    featureStatuses = nextMap,
                    activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                    activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                    tweakStatuses = inspection?.tweakStatuses ?: state.tweakStatuses,
                    activeError = if (res.isSuccess) null else AppErrorInfo(
                        title = "Không áp dụng được: $label",
                        message = enrichSecurityExceptionHint(errMsg, state.driver, state.language),
                        source = featureId.name
                    ),
                    lastSuccessBanner = if (res.isSuccess) {
                        if (featureId == FeatureId.BANKING_HIDE_ADB) {
                            if (state.language == AppLanguage.VI) {
                                "Đã đóng ADB an toàn! Có thể dùng Ngân hàng / VNeID ngay."
                            } else {
                                "ADB closed safely! Ready for Banking / VNeID."
                            }
                        } else {
                            if (state.language == AppLanguage.VI) {
                                "Đã áp dụng thành công: $label"
                            } else {
                                "Applied successfully: $label"
                            }
                        }
                    } else null
                )
            }
            if (res.isSuccess) {
                appendLog(LogSeverity.SUCCESS, "[OK] $label")
            } else {
                appendLog(LogSeverity.ERROR, "[LỖI] $label: ${res.error.ifBlank { res.output }}")
            }
        }
    }

    private fun runPackageAction(
        label: String,
        refreshInventoryOnSuccess: Boolean = false,
        block: suspend () -> ShellResult
    ) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBusy = true,
                    operationProgress = OperationProgress(
                        title = label,
                        currentStepLabel = if (it.language == AppLanguage.VI) {
                            "Đang áp dụng & lưu điểm khôi phục..."
                        } else {
                            "Applying & saving rollback snapshot..."
                        },
                        isIndeterminate = true
                    ),
                    activeError = null,
                    lastSuccessBanner = null
                )
            }
            val res = block()
            val connectedNow = adb.isSessionConnected
            val refreshedInventory = if (res.isSuccess && refreshInventoryOnSuccess && connectedNow) {
                engine.queryPackageInventory()
            } else {
                null
            }
            val inspection = if (res.isSuccess && connectedNow) {
                val cur = _uiState.value
                engine.inspectAppliedFeatures(
                    device = cur.device,
                    driver = cur.driver,
                    notificationTargets = lastNotificationTargets,
                    artAlreadyApplied = artAppliedThisSession,
                    bankingAlreadyApplied = bankingAppliedThisSession
                )
            } else {
                null
            }
            val currentSnapshots = snapshotManager.loadAll()
            val frozen = currentSnapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
            val errMsg = res.error.ifBlank { res.output.ifBlank { "Không thể thực thi thao tác." } }

            _uiState.update { state ->
                state.copy(
                    isBusy = false,
                    operationProgress = null,
                    isAdbConnected = connectedNow,
                    adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                    snapshots = currentSnapshots,
                    frozenPackages = frozen,
                    installedPackages = refreshedInventory?.allPackages ?: state.installedPackages,
                    enabledPackages = refreshedInventory?.enabledPackages ?: state.enabledPackages,
                    disabledPackages = refreshedInventory?.disabledPackages ?: state.disabledPackages,
                    featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
                    tweakStatuses = inspection?.tweakStatuses ?: state.tweakStatuses,
                    activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                    activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                    activeError = if (res.isSuccess) null else AppErrorInfo(
                        title = "Thao tác thất bại: $label",
                        message = errMsg,
                        source = "PackageAction"
                    ),
                    lastSuccessBanner = if (res.isSuccess) "Thành công: $label" else null
                )
            }
            if (res.isSuccess) {
                appendLog(LogSeverity.SUCCESS, "[OK] $label")
            } else {
                appendLog(LogSeverity.ERROR, "[CHẶN/LỖI] $label: $errMsg")
            }
        }
    }

    private fun mergeAvailabilityWithExisting(
        existing: Map<FeatureId, FeatureStatus>,
        device: DeviceInfo,
        driver: OemDriver
    ): Map<FeatureId, FeatureStatus> {
        val base = engine.buildOfflineStatuses(device, driver, artAppliedThisSession, bankingAppliedThisSession)
        return base.mapValues { (id, defaultStatus) ->
            val old = existing[id]
            when {
                defaultStatus.phase == ApplyPhase.UNAVAILABLE -> defaultStatus
                old != null && old.phase != ApplyPhase.UNAVAILABLE -> old
                else -> defaultStatus
            }
        }
    }

    private fun enrichSecurityExceptionHint(raw: String, driver: OemDriver?, lang: AppLanguage): String {
        val isPermError = raw.contains("SecurityException", ignoreCase = true) ||
            raw.contains("WRITE_SECURE_SETTINGS", ignoreCase = true) ||
            raw.contains("Permission denial", ignoreCase = true)
        if (!isPermError) return raw
        val id = driver?.id.orEmpty()
        val hint = when {
            id.startsWith("xiaomi") -> if (lang == AppLanguage.VI) {
                "Gợi ý Xiaomi/HyperOS: Bật thêm 'Gỡ lỗi USB (Cài đặt bảo mật)' trong Tùy chọn nhà phát triển."
            } else {
                "Xiaomi tip: Enable 'USB debugging (Security settings)' in Developer Options."
            }
            id.startsWith("oppo") -> if (lang == AppLanguage.VI) {
                "Gợi ý OPPO/realme: Bật 'Tắt giám sát quyền' trong Tùy chọn nhà phát triển."
            } else {
                "OPPO/realme tip: Enable 'Disable permission monitoring' in Developer Options."
            }
            else -> ""
        }
        return if (hint.isNotBlank() && !raw.contains(hint)) "$raw\n$hint" else raw
    }

    private fun appendLog(severity: LogSeverity, msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = LogEntry(timestamp = ts, severity = severity, message = msg)
        _uiState.update { state ->
            val nextEntries = (listOf(entry) + state.logEntries).take(60)
            state.copy(
                logEntries = nextEntries,
                logs = nextEntries.map { it.formattedLine() }
            )
        }
    }

    private fun buildInitialState(
        device: DeviceInfo,
        isAdbConnected: Boolean,
        hasPairedPreviously: Boolean,
        snapshots: List<SnapshotEntry>,
        language: AppLanguage,
        themeMode: ThemeMode
    ): MainUiState {
        val frozen = snapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
        return MainUiState(
            language = language,
            themeMode = themeMode,
            device = device,
            isAdbConnected = isAdbConnected,
            adbConnectionPhase = if (isAdbConnected) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
            hasPairedPreviously = hasPairedPreviously,
            adbStatusMessage = buildAdbStatusText(isAdbConnected, 0, language),
            driverStatus = "Đang kiểm tra thiết bị...",
            featureStatuses = engine.buildOfflineStatuses(device, null),
            snapshots = snapshots,
            frozenPackages = frozen
        )
    }

    private fun buildAdbStatusText(connected: Boolean, packageCount: Int, language: AppLanguage): String =
        when (language) {
            AppLanguage.VI -> if (connected) {
                if (packageCount > 0) "Đã kết nối ($packageCount gói)" else "Đã kết nối"
            } else {
                "Chưa kết nối"
            }
            AppLanguage.EN -> if (connected) {
                if (packageCount > 0) "Connected ($packageCount packages)" else "Connected"
            } else {
                "Disconnected"
            }
        }

    private fun readSavedLanguage(): AppLanguage {
        val saved = prefs.getString(KEY_LANGUAGE, AppLanguage.VI.code)
        return if (saved == AppLanguage.EN.code) AppLanguage.EN else AppLanguage.VI
    }

    private fun readSavedThemeMode(): ThemeMode =
        ThemeMode.fromCode(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.code))

    companion object {
        private const val PREFS_NAME = "xach_and_go_prefs"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_THEME_MODE = "theme_mode"
    }
}
