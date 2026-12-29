package vn.xachandgo.adb.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xachandgo.adb.BuildConfig
import vn.xachandgo.adb.adb.AdbErrorKind
import vn.xachandgo.adb.adb.AdbFailureException
import vn.xachandgo.adb.adb.AdbSetupInspector
import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.LocalAdbManager
import vn.xachandgo.adb.adb.PairingInputParser
import vn.xachandgo.adb.adb.PairingParseResult
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.adb.WirelessPairingBridge
import vn.xachandgo.adb.core.ApkDownloadResult
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.AppUpdateRepository
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.ConfigProfileManager
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DeviceInspector
import vn.xachandgo.adb.core.DriverLoadResult
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.GitHubDriverLoader
import vn.xachandgo.adb.core.GitHubUpdateChecker
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.OemDriverRepository
import vn.xachandgo.adb.core.PopularAppCategory
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.ProfileParseResult
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SavedAppGroup
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.core.UpdateCheckResult
import vn.xachandgo.adb.features.AppliedSystemInspection
import vn.xachandgo.adb.features.AuditRecommendation
import vn.xachandgo.adb.features.DeviceAuditScanner
import vn.xachandgo.adb.features.DeviceCapabilities
import vn.xachandgo.adb.features.DeviceDiagnostics
import vn.xachandgo.adb.features.OptimizationEngine
import vn.xachandgo.adb.features.PackageInventory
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
    private val operationMutex = Mutex()
    private val driverMutex = Mutex()

    private var updateJob: Job? = null
    private var updateGeneration: Long = 0L
    private var customNotifAuditJob: Job? = null

    private var artAppliedThisSession = false
    private var bankingAppliedThisSession = prefs.getBoolean(KEY_BANKING_SAFE_LOCK, false)
    private var trimCachesAppliedThisSession = false
    private var fixedPerfAppliedThisSession = false
    private var autoConnectAttemptedThisResume = false
    private var lastHandledPairingEventId = WirelessPairingBridge.status.value.eventId

    private val _uiState = MutableStateFlow(
        buildInitialState(
            device = initialDevice,
            isAdbConnected = adb.isSessionConnected,
            hasPairedPreviously = adb.hasPairedPreviously,
            bankingApplied = bankingAppliedThisSession,
            snapshots = emptyList(),
            language = readSavedLanguage(),
            themeMode = readSavedThemeMode(),
            selectedNotifPackages = readSavedNotifPackages(),
            savedAppGroups = readSavedAppGroups(),
            includeArtInOneTap = readSavedIncludeArt()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        loadInitialSnapshotsAsync()
        observeNotificationPairing()
        observeMdnsDiscoveryIfAvailable()
        if (autoLoadDriver) loadDriver()
        if (autoCheckUpdates) checkForUpdates(userInitiated = false)
    }

    private fun loadInitialSnapshotsAsync() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { snapshotManager.loadAll() }
            if (loaded.isEmpty()) return@launch
            val (frozen, restricted, uninstalledU0) = extractSnapshotSets(loaded)
            _uiState.update { state ->
                if (state.snapshots.isNotEmpty()) state
                else state.copy(
                    snapshots = loaded,
                    frozenPackages = frozen,
                    restrictedPackages = restricted,
                    uninstalledUser0Packages = uninstalledU0
                )
            }
        }
    }

    // --- Discovery & Lifecycle ---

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
                if (pairing.eventId <= lastHandledPairingEventId) return@collect
                lastHandledPairingEventId = pairing.eventId
                when {
                    pairing.isBusy && pairing.statusMessage.isNotBlank() -> {
                        if (!operationMutex.isLocked) {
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
                    }
                    pairing.isConnected -> {
                        val lang = _uiState.value.language
                        val tag = if (lang == AppLanguage.VI) "Ghép đôi nhanh" else "QuickPairing"
                        appendLog(LogSeverity.SUCCESS, "[$tag] ${pairing.statusMessage}")
                        clearBankingSafeLock()
                        val sessionAlive = adb.isSessionConnected
                        val ownsLock = operationMutex.isLocked
                        _uiState.update {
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
                        if (!ownsLock) refreshDeviceStatus()
                    }
                    pairing.isError && pairing.statusMessage.isNotBlank() -> {
                        val lang = _uiState.value.language
                        val tag = if (lang == AppLanguage.VI) "Ghép đôi nhanh" else "QuickPairing"
                        appendLog(LogSeverity.ERROR, "[$tag] ${pairing.statusMessage}")
                        if (!operationMutex.isLocked) {
                            _uiState.update {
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
        }
    }

    private fun observeMdnsDiscoveryIfAvailable() {
        val localAdb = adb as? LocalAdbManager ?: return
        viewModelScope.launch {
            localAdb.discoveryGateway.state.collect { discovered ->
                if (operationMutex.isLocked &&
                    discovered.pairingEndpoint == null &&
                    discovered.connectEndpoint == null
                ) {
                    return@collect
                }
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
        runCatching { localAdb.discoveryGateway.startDiscovery(includePairing = true, includeConnect = true) }
    }

    fun stopPassiveDiscovery() {
        autoConnectAttemptedThisResume = false
        val localAdb = adb as? LocalAdbManager ?: return
        if (!WirelessPairingBridge.status.value.isNotificationRunning) {
            runCatching { localAdb.discoveryGateway.stopDiscovery() }
        }
    }

    fun syncConnectionState() {
        viewModelScope.launch {
            val bridge = WirelessPairingBridge.status.value
            val device = _uiState.value.device
            val readiness = withContext(Dispatchers.IO) {
                AdbSetupInspector.inspect(getApplication(), device)
            }
            _uiState.update {
                it.copy(
                    isNotificationPairingActive = bridge.isNotificationRunning,
                    hasPairedPreviously = it.hasPairedPreviously || adb.hasPairedPreviously,
                    adbSetupReadiness = readiness
                )
            }
            if (!operationMutex.tryLock()) return@launch
            try {
                val state = _uiState.value
                if (adb.isSessionConnected &&
                    !state.isBusy &&
                    (!state.isAdbConnected || state.installedPackages.isEmpty())
                ) {
                    refreshDeviceStatusInternal()
                } else if (!adb.isSessionConnected &&
                    !autoConnectAttemptedThisResume &&
                    !bankingAppliedThisSession &&
                    !state.isBusy &&
                    (adb.hasPairedPreviously || state.discoveredConnectPort != null) &&
                    readiness.wirelessDebuggingEnabled != false
                ) {
                    autoConnectAttemptedThisResume = true
                    val res = runCatching { adb.connectLocal(null) }.getOrNull()
                    if (res?.getOrDefault(false) == true && adb.isSessionConnected) {
                        _uiState.update {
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
    }

    // --- UI Preferences & Simple Toggles ---

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.code).apply()
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun toggleThemeMode(currentlyDark: Boolean) {
        setThemeMode(if (currentlyDark) ThemeMode.LIGHT else ThemeMode.DARK)
    }

    fun setLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
        _uiState.update { state ->
            val nextDriverStatus = state.driver?.let { drv ->
                val src = if (drv.fromCache) {
                    if (language == AppLanguage.VI) "bộ nhớ đệm ngoại tuyến" else "offline cache"
                } else "GitHub"
                "${drv.brand} ($src)"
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
            state.copy(
                language = language,
                driverStatus = nextDriverStatus,
                adbStatusMessage = buildAdbStatusText(state.isAdbConnected, state.installedPackages.size, language)
            )
        }
    }

    fun toggleNotifPackage(pkg: String) {
        if (!_uiState.value.isAdbConnected) return
        val clean = pkg.trim()
        if (!SafetyGate.isValidPackageName(clean)) {
            appendLog(LogSeverity.WARNING, "Ignored invalid notification package: $clean")
            return
        }
        val cur = _uiState.value
        val excluded = readExcludedNotifPackages().toMutableSet()
        val next = if (clean in cur.selectedNotifPackages) {
            excluded += clean
            cur.selectedNotifPackages - clean
        } else {
            excluded -= clean
            cur.selectedNotifPackages + clean
        }
        prefs.edit()
            .putStringSet(KEY_NOTIF_PACKAGES, next)
            .putStringSet(KEY_NOTIF_EXCLUDED_PACKAGES, excluded)
            .apply()
        updateStateAndAudit { it.copy(selectedNotifPackages = next) }
    }

    fun setCustomNotifInput(input: String) {
        if (!_uiState.value.isAdbConnected) return
        _uiState.update { it.copy(customNotifInput = input) }
        customNotifAuditJob?.cancel()
        customNotifAuditJob = viewModelScope.launch {
            delay(CUSTOM_NOTIF_AUDIT_DEBOUNCE_MS)
            val snapshot = _uiState.value
            val report = withContext(Dispatchers.Default) { computeAuditReport(snapshot) }
            _uiState.update { cur ->
                if (cur.customNotifInput == snapshot.customNotifInput &&
                    cur.installedPackages === snapshot.installedPackages &&
                    cur.selectedPreset == snapshot.selectedPreset
                ) {
                    cur.copy(auditReport = report)
                } else cur
            }
        }
    }

    fun toggleIncludeArtInOneTap() {
        if (!_uiState.value.isAdbConnected) return
        val next = !_uiState.value.includeArtInOneTap
        prefs.edit().putBoolean(KEY_INCLUDE_ART, next).apply()
        updateStateAndAudit { it.copy(includeArtInOneTap = next) }
    }

    fun toggleShowAllHardwareTweaks() {
        _uiState.update { it.copy(showAllHardwareTweaks = !it.showAllHardwareTweaks) }
    }

    fun toggleRecommendationSelection(rec: AuditRecommendation) {
        if (!_uiState.value.isAdbConnected || rec.isApplied) return
        _uiState.update { cur ->
            if (rec.defaultSelected) {
                val next = if (rec.id in cur.deselectedRecommendationIds) {
                    cur.deselectedRecommendationIds - rec.id
                } else {
                    cur.deselectedRecommendationIds + rec.id
                }
                cur.copy(deselectedRecommendationIds = next)
            } else {
                val next = if (rec.id in cur.customSelectedRecommendationIds) {
                    cur.customSelectedRecommendationIds - rec.id
                } else {
                    cur.customSelectedRecommendationIds + rec.id
                }
                cur.copy(customSelectedRecommendationIds = next)
            }
        }
    }

    fun setPreset(preset: OptimizationPreset) {
        if (!_uiState.value.isAdbConnected) return
        updateStateAndAudit {
            it.copy(
                selectedPreset = preset,
                deselectedRecommendationIds = emptySet(),
                customSelectedRecommendationIds = emptySet()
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
        updateJob?.cancel()
        updateJob = null
        updateGeneration++
        _uiState.update { it.copy(updateState = UpdateUiState.Idle) }
    }

    fun updateDriverBaseUrl(newUrl: String) {
        _uiState.update { it.copy(driverBaseUrl = newUrl.trim()) }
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
            "Đã bật ghép đôi qua thông báo! Mở Ghép đôi bằng mã trên Cài đặt, kéo thông báo xuống và nhập 6 số."
        } else {
            "Notification pairing active! Open Pair with pairing code in Settings, pull down the shade and enter 6 digits."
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

    // --- Driver & Connection ---

    fun loadDriver(baseUrlOverride: String? = null) {
        val urlToUse = (baseUrlOverride ?: _uiState.value.driverBaseUrl).trim()
        viewModelScope.launch {
            driverMutex.withLock {
                val dev = _uiState.value.device
                val lang = _uiState.value.language
                if (!dev.isYear2020OrNewer) {
                    val msg = if (lang == AppLanguage.VI) {
                        "Bị khóa an toàn: Thiết bị ra mắt trước 2020 (API gốc ${dev.firstApiLevel} < 29)."
                    } else {
                        "Safety locked: Device launched before 2020 (first API ${dev.firstApiLevel} < 29)."
                    }
                    _uiState.update {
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
                    val msg = if (lang == AppLanguage.VI) {
                        "URL nguồn hồ sơ không hợp lệ. Chỉ chấp nhận HTTPS từ raw.githubusercontent.com hoặc github.com."
                    } else {
                        "Invalid driver source URL. Only HTTPS from raw.githubusercontent.com or github.com is allowed."
                    }
                    _uiState.update {
                        it.copy(
                            isDriverLoading = false,
                            driverStatus = msg,
                            driverError = true,
                            activeError = AppErrorInfo(
                                title = if (lang == AppLanguage.VI) "Nguồn hồ sơ không tin cậy" else "Untrusted Driver URL",
                                message = msg,
                                suggestedAction = ErrorSuggestedAction.RELOAD_DRIVER,
                                source = "DriverLoader"
                            )
                        )
                    }
                    appendLog(LogSeverity.WARNING, msg)
                    return@withLock
                }

                val progressTitle = if (lang == AppLanguage.VI) "Đang chuẩn bị hồ sơ máy" else "Loading Device Profile"
                _uiState.update {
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
                when (val res = driverLoader.loadForDevice(dev, urlToUse)) {
                    is DriverLoadResult.Success -> {
                        val src = if (res.driver.fromCache) {
                            if (lang == AppLanguage.VI) "bộ nhớ đệm ngoại tuyến" else "offline cache"
                        } else "GitHub"
                        _uiState.update {
                            it.copy(
                                driver = res.driver,
                                operationProgress = if (it.operationProgress?.title == progressTitle) {
                                    it.operationProgress.copy(
                                        currentStepLabel = if (lang == AppLanguage.VI) {
                                            "2/2 • Đồng bộ danh sách tối ưu (${res.driver.brand})..."
                                        } else {
                                            "2/2 • Syncing profile (${res.driver.brand})..."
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
                                val needInventory = connectedNow && _uiState.value.installedPackages.isEmpty()
                                val synced = fetchSyncedState(
                                    driverOverride = res.driver,
                                    refreshInventory = needInventory,
                                    readDiagnostics = connectedNow,
                                    probeHogs = connectedNow
                                )
                                _uiState.update { st ->
                                    applySyncedState(st, synced, connectedNow = connectedNow).copy(
                                        isDriverLoading = false,
                                        operationProgress = if (st.operationProgress?.title == progressTitle) null else st.operationProgress,
                                        driver = res.driver,
                                        driverError = false,
                                        driverStatus = "${res.driver.brand} ($src)"
                                    )
                                }
                            } finally {
                                operationMutex.unlock()
                            }
                        } else {
                            _uiState.update { st ->
                                st.copy(
                                    isDriverLoading = false,
                                    operationProgress = if (st.operationProgress?.title == progressTitle) null else st.operationProgress,
                                    driver = res.driver,
                                    driverError = false,
                                    driverStatus = "${res.driver.brand} ($src)"
                                )
                            }
                        }
                        val auditSnap = _uiState.value
                        val report = withContext(Dispatchers.Default) { computeAuditReport(auditSnap) }
                        _uiState.update { cur ->
                            if (cur.driver === auditSnap.driver && cur.installedPackages === auditSnap.installedPackages) {
                                cur.copy(auditReport = report)
                            } else cur
                        }
                        appendLog(
                            LogSeverity.SUCCESS,
                            if (lang == AppLanguage.VI) {
                                "Đã nạp hồ sơ máy ${res.driver.id} từ $src."
                            } else {
                                "Loaded device profile ${res.driver.id} from $src."
                            }
                        )
                    }
                    is DriverLoadResult.Error -> {
                        _uiState.update {
                            it.copy(
                                isDriverLoading = false,
                                operationProgress = if (it.operationProgress?.title == progressTitle) null else it.operationProgress,
                                driverError = true,
                                driverStatus = res.message,
                                activeError = buildFriendlyError(
                                    title = if (lang == AppLanguage.VI) "Không tải được hồ sơ máy" else "Profile Load Failed",
                                    rawDetail = res.message,
                                    driver = it.driver,
                                    lang = lang,
                                    source = "DriverLoader",
                                    defaultAction = ErrorSuggestedAction.RELOAD_DRIVER
                                )
                            )
                        }
                        appendLog(
                            LogSeverity.ERROR,
                            if (lang == AppLanguage.VI) "Lỗi hồ sơ máy: ${res.message}" else "Driver error: ${res.message}"
                        )
                    }
                }
            }
        }
    }

    fun pairWirelessAdb(portText: String, code: String) {
        val curState = _uiState.value
        if (!checkYear2020SafetyGate(curState.device, curState.language)) return
        val parsed = PairingInputParser.parseAndValidate(portText, code)
        if (parsed is PairingParseResult.Invalid) {
            val lang = _uiState.value.language
            val msg = if (lang == AppLanguage.VI) parsed.messageVi else parsed.messageEn
            _uiState.update {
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
            return
        }
        val valid = parsed as PairingParseResult.Valid
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val lang = _uiState.value.language
                _uiState.update {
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
                    _uiState.update { it.copy(hasPairedPreviously = true, bankingApplied = false) }
                    performConnectInternal(portText = "", startStep = 1, totalSteps = 3)
                } else {
                    val errDetail = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                        ?: if (lang == AppLanguage.VI) {
                            "Không xác nhận được ghép đôi. Hãy kiểm tra lại Cổng và Mã 6 số đang hiển thị."
                        } else {
                            "Could not confirm pairing. Verify the displayed port and 6-digit code."
                        }
                    _uiState.update {
                        clearLiveDeviceState(it).copy(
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
                        if (lang == AppLanguage.VI) "Ghép đôi thất bại (cổng ${valid.port}): $errDetail" else "Pairing failed (port ${valid.port}): $errDetail"
                    )
                }
            }
        }
    }

    fun connectWirelessAdb(portText: String = "") {
        val curState = _uiState.value
        if (!checkYear2020SafetyGate(curState.device, curState.language)) return
        if (curState.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                performConnectInternal(portText = portText, startStep = 0, totalSteps = 2)
            }
        }
    }

    private suspend fun performConnectInternal(portText: String, startStep: Int, totalSteps: Int) {
        val lang = _uiState.value.language
        val effectiveTotal = totalSteps + 2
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
                    totalSteps = effectiveTotal
                ),
                activeError = null
            )
        }

        val port = portText.trim().toIntOrNull()
        val res = adb.connectLocal(port)
        val connected = res.getOrDefault(false) && adb.isSessionConnected

        if (connected) {
            clearBankingSafeLock()
            _uiState.update {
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
            fetchSyncedState(
                refreshInventory = true,
                readDiagnostics = true,
                probeHogs = true,
                onInspectProgress = { done, total, label ->
                    val ratio = if (total > 0) done.toFloat() / total.toFloat() else 0.5f
                    val mappedStep = (startStep + 2 + (ratio * (effectiveTotal - startStep - 2)).toInt())
                        .coerceIn(0, effectiveTotal - 1)
                    _uiState.update { st ->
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

        val auditReport = if (connected && synced != null) {
            val preview = applySyncedState(_uiState.value, synced, connectedNow = true).copy(isAdbConnected = true)
            withContext(Dispatchers.Default) { computeAuditReport(preview) }
        } else null

        _uiState.update { state ->
            val base = if (connected && synced != null) {
                applySyncedState(state, synced, connectedNow = true)
            } else {
                clearLiveDeviceState(state)
            }
            base.copy(
                isBusy = false,
                isAdbConnected = connected,
                adbConnectionPhase = nextPhase,
                hasPairedPreviously = state.hasPairedPreviously || connected || adb.hasPairedPreviously,
                operationProgress = null,
                auditReport = if (connected) auditReport else null,
                adbStatusMessage = buildAdbStatusText(connected, synced?.inventory?.allPackages?.size ?: 0, state.language),
                activeError = if (connected) null else buildFriendlyError(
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
    }

    fun refreshDeviceStatus() {
        viewModelScope.launch {
            operationMutex.withLock {
                refreshDeviceStatusInternal()
            }
        }
    }

    private suspend fun refreshDeviceStatusInternal() {
        val lang = _uiState.value.language
        if (!adb.isSessionConnected) {
            _uiState.update {
                clearLiveDeviceState(it).copy(
                    isBusy = false,
                    isAdbConnected = false,
                    adbConnectionPhase = AdbConnectionPhase.DISCONNECTED,
                    operationProgress = null,
                    adbStatusMessage = buildAdbStatusText(false, 0, it.language)
                )
            }
            return
        }
        _uiState.update {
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
        val synced = fetchSyncedState(
            refreshInventory = true,
            readDiagnostics = true,
            probeHogs = true,
            onInspectProgress = { done, total, _ ->
                if (done >= total / 2) {
                    _uiState.update { st ->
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
            val preview = applySyncedState(_uiState.value, synced, connectedNow = true).copy(isAdbConnected = true)
            withContext(Dispatchers.Default) { computeAuditReport(preview) }
        } else null
        _uiState.update { state ->
            val base = if (connectedNow) applySyncedState(state, synced, connectedNow = true) else clearLiveDeviceState(state)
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
    }

    // --- 1-Tap Presets & Smart Audit ---

    fun applyPreset(
        preset: OptimizationPreset,
        extraNotifPackages: List<String>,
        includeArt: Boolean = false
    ) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val snapshotState = _uiState.value
                val lang = snapshotState.language
                val driver = snapshotState.driver
                if (!requireReadyForMutation(snapshotState, lang, "ApplyAll")) return@withLock

                val notifTargets = resolveNotificationTargets(snapshotState, extraNotifPackages)
                val debloatTargets = PresetStepBuilder.collectDebloatTargets(snapshotState)

                val steps = buildPresetBatchSteps(
                    state = snapshotState,
                    preset = preset,
                    notifTargets = notifTargets,
                    debloatTargets = debloatTargets,
                    includeArt = includeArt
                )

                if (steps.isEmpty()) {
                    val msg = if (lang == AppLanguage.VI) "Tất cả mục tối ưu khả dụng đã đạt 100%!" else "All available optimizations are already 100% applied!"
                    _uiState.update { it.copy(lastSuccessBanner = msg, activeError = null) }
                    return@withLock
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
            }
        }
    }

    fun applyAuditRecommendations(extraNotifPackages: List<String>) {
        val snapshotState = _uiState.value
        val hasCustomOverrides = snapshotState.deselectedRecommendationIds.isNotEmpty() ||
            snapshotState.customSelectedRecommendationIds.isNotEmpty()
        if (!hasCustomOverrides && snapshotState.auditReport == null) {
            applyPreset(snapshotState.selectedPreset, extraNotifPackages, snapshotState.includeArtInOneTap)
            return
        }
        val selected = snapshotState.effectiveSelectedRecommendations
        if (!hasCustomOverrides && selected.none { it.isBatteryHog || it.isFreezeJunk || it.isTrimCache }) {
            applyPreset(snapshotState.selectedPreset, extraNotifPackages, snapshotState.includeArtInOneTap)
            return
        }
        if (snapshotState.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val curState = _uiState.value
                val lang = curState.language
                val dev = curState.device
                val driver = curState.driver
                if (!requireReadyForMutation(curState, lang, "ApplyAudit")) return@withLock

                val notifTargets = resolveNotificationTargets(curState, extraNotifPackages)
                val todo = curState.effectiveSelectedRecommendations
                if (todo.isEmpty()) {
                    val msg = if (lang == AppLanguage.VI) "Tất cả mục bạn chọn đã hoàn tất 100%!" else "All selected optimizations are already applied!"
                    _uiState.update { it.copy(lastSuccessBanner = msg, activeError = null) }
                    return@withLock
                }

                val smoothHz = curState.deviceCapabilities.recommendedSmoothHz()
                val steps = todo.mapNotNull { rec ->
                    if (rec.featureId == FeatureId.REFRESH_RATE && smoothHz == null) {
                        return@mapNotNull null
                    }
                    val isPackageTouch = rec.junkEntry != null
                    val detail = when {
                        rec.featureId == FeatureId.NOTIFICATIONS ->
                            if (lang == AppLanguage.VI) "${notifTargets.size} ứng dụng" else "${notifTargets.size} apps"
                        rec.featureId == FeatureId.PRIVATE_DNS -> "dns.adguard-dns.com"
                        rec.featureId == FeatureId.ANIMATION_SCALE -> "0.5x"
                        rec.featureId == FeatureId.FORCE_LOCALE_VI -> "vi-VN"
                        rec.featureId == FeatureId.CAPTIVE_PORTAL_OFF -> "0"
                        rec.featureId == FeatureId.REFRESH_RATE -> "${smoothHz}Hz"
                        rec.tweakId != null -> {
                            val size = driver?.tweaks?.firstOrNull { it.id == rec.tweakId }?.settings?.size ?: 1
                            "$size/$size"
                        }
                        else -> ""
                    }
                    BatchStep(
                        featureId = rec.featureId,
                        tweakId = rec.tweakId,
                        touchesPackages = isPackageTouch,
                        labelVi = rec.titleVi,
                        labelEn = rec.titleEn,
                        detail = detail,
                        run = {
                            when {
                                rec.featureId == FeatureId.NOTIFICATIONS ->
                                    engine.fixGmsNotifications(dev, driver, notifTargets)
                                rec.featureId == FeatureId.PRIVATE_DNS ->
                                    engine.setPrivateDns(dev, driver, "dns.adguard-dns.com")
                                rec.featureId == FeatureId.ANIMATION_SCALE ->
                                    engine.setAnimationScale(dev, driver, "0.5")
                                rec.featureId == FeatureId.FORCE_LOCALE_VI ->
                                    engine.forceLocaleVi(dev, driver)
                                rec.featureId == FeatureId.DISABLE_WINDOW_BLURS ->
                                    engine.setWindowBlursDisabled(dev, driver, true)
                                rec.featureId == FeatureId.AGGRESSIVE_DOZE ->
                                    engine.setAggressiveDoze(dev, driver, true)
                                rec.featureId == FeatureId.RAM_PLUS_OFF ->
                                    engine.setRamExpandSize(dev, driver, "0")
                                rec.featureId == FeatureId.CAPTIVE_PORTAL_OFF ->
                                    engine.setCaptivePortalMode(dev, driver, "0")
                                rec.featureId == FeatureId.REFRESH_RATE -> {
                                    engine.setRefreshRate(dev, driver, "$smoothHz.0", "$smoothHz.0")
                                }
                                rec.featureId == FeatureId.TRIM_CACHES || rec.isTrimCache ->
                                    engine.trimAllAppCaches(dev, driver)
                                rec.featureId == FeatureId.ART_DEXOPT ->
                                    engine.runArtDexopt(dev, driver)
                                rec.tweakId != null -> {
                                    val tw = driver?.tweaks?.firstOrNull { it.id == rec.tweakId }
                                    if (tw != null) engine.applyDriverTweak(dev, driver, tw)
                                    else ShellResult(-1, "", "Missing tweak ${rec.tweakId}")
                                }
                                rec.junkEntry != null && rec.isBatteryHog ->
                                    engine.setAppStandbyRestriction(dev, driver, rec.junkEntry.pkg, true)
                                rec.junkEntry != null && rec.isFreezeJunk ->
                                    engine.suspendPackageSafe(dev, driver, rec.junkEntry.pkg)
                                rec.junkEntry != null ->
                                    engine.disableBloatwareSafe(dev, driver, rec.junkEntry)
                                else -> ShellResult(0, "")
                            }
                        }
                    )
                }

                executeBatchSteps(
                    steps = steps,
                    lang = lang,
                    driver = driver,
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
            }
        }
    }

    // --- Batch App Management ---

    fun debloatAllRecommended() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val state = _uiState.value
                val lang = state.language
                if (!requireReadyForMutation(state, lang, "DebloatAll")) return@withLock
                val driver = state.driver
                val targets = if (state.installedPackages.isEmpty() && driver != null) {
                    driver.bloatware.filter { entry ->
                        entry.removal.equals("Recommended", ignoreCase = true) &&
                            entry.pkg !in state.disabledPackages &&
                            entry.pkg !in state.uninstalledUser0Packages &&
                            entry.pkg !in state.frozenPackages
                    }
                } else {
                    PresetStepBuilder.collectDebloatTargets(state)
                }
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
                    _uiState.update { it.copy(lastSuccessBanner = msg) }
                    return@withLock
                }

                val steps = targets.map { entry ->
                    BatchStep(
                        touchesPackages = true,
                        labelVi = "${entry.label} (${entry.pkg})",
                        labelEn = "${entry.label} (${entry.pkg})",
                        run = { engine.disableBloatwareSafe(_uiState.value.device, driver, entry) }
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
            }
        }
    }

    fun restrictAllBatteryHogs() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val state = _uiState.value
                val lang = state.language
                if (!requireReadyForMutation(state, lang, "RestrictHogs")) return@withLock
                val hogs = state.auditReport?.batteryHogs ?: SmartJunkCatalog.scanBatteryHogs(
                    installedPackages = state.installedPackages,
                    disabledPackages = state.disabledPackages,
                    frozenPackages = state.frozenPackages,
                    restrictedPackages = state.restrictedPackages,
                    unrestrictedConfirmed = state.unrestrictedHogPackages
                )
                if (hogs.isEmpty()) return@withLock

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
            }
        }
    }

    fun restoreAllManagedApps() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val state = _uiState.value
                val lang = state.language
                if (!requireReadyForMutation(state, lang, "RestoreApps", requireYear2020 = false)) return@withLock

                val snapEntries = state.snapshots.filter { it.type in PresetStepBuilder.PACKAGE_SNAPSHOT_TYPES }.toMutableList()
                val covered = snapEntries.map { it.type to it.target }.toMutableSet()
                fun addMissing(type: String, idPrefix: String, previousValue: String, packages: Set<String>) {
                    packages.forEach { pkg ->
                        val key = type to pkg
                        if (key !in covered) {
                            snapEntries += SnapshotEntry("${idPrefix}_$pkg", type, pkg, previousValue, 0L)
                            covered += key
                        }
                    }
                }
                addMissing("package_uninstall_user0", "uninstall_u0", "installed", state.uninstalledUser0Packages)
                addMissing("package_disable", "disable", "enabled", state.disabledPackages - state.uninstalledUser0Packages)
                addMissing("package_suspend", "suspend", "unsuspended", state.frozenPackages)
                addMissing("app_standby", "standby", "active", state.restrictedPackages)
                if (snapEntries.isEmpty()) return@withLock

                val steps = snapEntries.map { entry ->
                    val display = PopularAppsCatalog.displayNameFor(entry.target)
                    BatchStep(
                        touchesPackages = true,
                        labelVi = display,
                        labelEn = display,
                        run = { engine.rollback(entry) }
                    )
                }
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
            }
        }
    }

    // --- Individual Feature & Package Actions ---

    fun fixNotifications(extraPackages: List<String>) {
        val cur = _uiState.value
        val targets = resolveNotificationTargets(cur, extraPackages)
        runFeatureAction(
            featureId = FeatureId.NOTIFICATIONS,
            label = "Chống trễ thông báo (${targets.size} app)",
            successDetail = "${targets.size} ứng dụng",
            explicitNotifTargets = targets
        ) {
            engine.fixGmsNotifications(_uiState.value.device, _uiState.value.driver, targets)
        }
    }

    fun applyPrivateDns(hostname: String) {
        val clean = hostname.trim()
        runFeatureAction(
            featureId = FeatureId.PRIVATE_DNS,
            label = if (clean.isBlank()) "Khôi phục DNS mặc định" else "Đặt DNS riêng tư ($clean)",
            successDetail = clean.ifBlank { "Mặc định" },
            targetPhaseOnSuccess = if (clean.isBlank()) ApplyPhase.NOT_APPLIED else ApplyPhase.APPLIED
        ) {
            engine.setPrivateDns(_uiState.value.device, _uiState.value.driver, clean)
        }
    }

    fun applyAnimationScale(scale: String) {
        val clean = scale.trim()
        val isDefault = (clean.toDoubleOrNull() ?: 1.0) > 0.5
        runFeatureAction(
            featureId = FeatureId.ANIMATION_SCALE,
            label = "Chỉnh tốc độ hiệu ứng ${clean}x",
            successDetail = "${clean}x",
            targetPhaseOnSuccess = if (isDefault) ApplyPhase.NOT_APPLIED else ApplyPhase.APPLIED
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

    fun applyWindowBlurs(disable: Boolean) {
        val lang = _uiState.value.language
        runFeatureAction(
            featureId = FeatureId.DISABLE_WINDOW_BLURS,
            label = if (disable) {
                if (lang == AppLanguage.VI) "Tắt làm mờ cửa sổ GPU" else "Disable GPU Window Blurs"
            } else {
                if (lang == AppLanguage.VI) "Khôi phục làm mờ mặc định" else "Restore Window Blurs"
            },
            successDetail = if (disable) "Tắt mờ" else "",
            targetPhaseOnSuccess = if (disable) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ) {
            engine.setWindowBlursDisabled(_uiState.value.device, _uiState.value.driver, disable)
        }
    }

    fun applyRefreshRate(minHz: String, peakHz: String) {
        val isReset = minHz.isBlank() ||
            minHz.equals("default", ignoreCase = true) ||
            peakHz.equals("default", ignoreCase = true) ||
            minHz.trim() == "0" ||
            peakHz.trim() == "0"
        val labelHz = if (isReset) "Mặc định" else "${peakHz.substringBefore('.')}Hz"
        runFeatureAction(
            featureId = FeatureId.REFRESH_RATE,
            label = if (_uiState.value.language == AppLanguage.VI) "Chỉnh tần số quét ($labelHz)" else "Set Refresh Rate ($labelHz)",
            successDetail = if (isReset) "" else labelHz,
            targetPhaseOnSuccess = if (isReset) ApplyPhase.NOT_APPLIED else ApplyPhase.APPLIED
        ) {
            engine.setRefreshRate(_uiState.value.device, _uiState.value.driver, minHz, peakHz)
        }
    }

    fun applyDisplayDensity(density: String) {
        val clean = density.trim().lowercase()
        val isReset = clean == "reset"
        runFeatureAction(
            featureId = FeatureId.DISPLAY_DENSITY,
            label = if (_uiState.value.language == AppLanguage.VI) {
                if (isReset) "Khôi phục DPI mặc định" else "Chỉnh tỉ lệ hiển thị ${clean}dpi"
            } else {
                if (isReset) "Reset Display DPI" else "Set Display DPI ${clean}dpi"
            },
            successDetail = if (isReset) "" else "${clean}dpi",
            targetPhaseOnSuccess = if (isReset) ApplyPhase.NOT_APPLIED else ApplyPhase.APPLIED
        ) {
            engine.setDisplayDensity(_uiState.value.device, _uiState.value.driver, clean)
        }
    }

    fun applyFixedPerformance(enabled: Boolean) {
        val lang = _uiState.value.language
        runFeatureAction(
            featureId = FeatureId.FIXED_PERFORMANCE,
            label = if (enabled) {
                if (lang == AppLanguage.VI) "Bật hiệu năng cố định (Game)" else "Enable Fixed Performance Mode"
            } else {
                if (lang == AppLanguage.VI) "Tắt hiệu năng cố định" else "Disable Fixed Performance Mode"
            },
            successDetail = if (enabled) "Đang bật" else "",
            targetPhaseOnSuccess = if (enabled) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED,
            onSuccessMark = { fixedPerfAppliedThisSession = enabled }
        ) {
            engine.setFixedPerformanceMode(_uiState.value.device, _uiState.value.driver, enabled)
        }
    }

    fun trimAppCaches() {
        val lang = _uiState.value.language
        runFeatureAction(
            featureId = FeatureId.TRIM_CACHES,
            label = if (lang == AppLanguage.VI) "Dọn bộ nhớ đệm (Cache) toàn máy" else "Trim App Caches",
            successDetail = if (lang == AppLanguage.VI) "Đã dọn" else "Trimmed",
            onSuccessMark = { trimCachesAppliedThisSession = true }
        ) {
            engine.trimAllAppCaches(_uiState.value.device, _uiState.value.driver)
        }
    }

    fun applyAggressiveDoze(enable: Boolean) {
        val lang = _uiState.value.language
        runFeatureAction(
            featureId = FeatureId.AGGRESSIVE_DOZE,
            label = if (enable) {
                if (lang == AppLanguage.VI) "Bật ngủ sâu Doze nhanh" else "Enable Fast Doze Sleep"
            } else {
                if (lang == AppLanguage.VI) "Khôi phục Doze mặc định" else "Reset Doze Tuning"
            },
            successDetail = if (enable) "5m Doze" else "",
            targetPhaseOnSuccess = if (enable) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ) {
            engine.setAggressiveDoze(_uiState.value.device, _uiState.value.driver, enable)
        }
    }

    fun applyRamExpandSize(sizeMb: String) {
        val lang = _uiState.value.language
        val isOff = sizeMb.trim() == "0"
        runFeatureAction(
            featureId = FeatureId.RAM_PLUS_OFF,
            label = if (isOff) {
                if (lang == AppLanguage.VI) "Tắt RAM Ảo (0 MB)" else "Disable Virtual RAM (0 MB)"
            } else {
                if (lang == AppLanguage.VI) "Đặt RAM Ảo ($sizeMb MB)" else "Set Virtual RAM ($sizeMb MB)"
            },
            successDetail = "$sizeMb MB",
            targetPhaseOnSuccess = if (isOff) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ) {
            engine.setRamExpandSize(_uiState.value.device, _uiState.value.driver, sizeMb)
        }
    }

    fun applyCaptivePortalMode(mode: String) {
        val lang = _uiState.value.language
        val isOff = mode.trim() == "0"
        runFeatureAction(
            featureId = FeatureId.CAPTIVE_PORTAL_OFF,
            label = if (isOff) {
                if (lang == AppLanguage.VI) "Tắt kiểm tra cổng Wi-Fi" else "Disable Captive Portal Probe"
            } else {
                if (lang == AppLanguage.VI) "Khôi phục kiểm tra Wi-Fi" else "Restore Captive Portal Probe"
            },
            successDetail = mode,
            targetPhaseOnSuccess = if (isOff) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ) {
            engine.setCaptivePortalMode(_uiState.value.device, _uiState.value.driver, mode)
        }
    }

    fun hideAdbForBanking() {
        val lang = _uiState.value.language
        runFeatureAction(
            featureId = FeatureId.BANKING_HIDE_ADB,
            label = if (lang == AppLanguage.VI) "Tự đóng ADB & Kết thúc" else "Close ADB & Finish",
            successDetail = if (lang == AppLanguage.VI) "Đã đóng ADB" else "ADB Closed",
            requireYear2020 = false,
            onSuccessMark = {
                setBankingSafeLock(true)
                autoConnectAttemptedThisResume = true
                _uiState.update {
                    val cleared = clearLiveDeviceState(it)
                    cleared.copy(
                        bankingApplied = true,
                        isAdbConnected = false,
                        adbConnectionPhase = AdbConnectionPhase.DISCONNECTED,
                        adbStatusMessage = buildAdbStatusText(false, 0, it.language),
                        featureStatuses = mapOf(
                            FeatureId.BANKING_HIDE_ADB to FeatureStatus(
                                phase = ApplyPhase.APPLIED,
                                detail = if (lang == AppLanguage.VI) "Đã đóng ADB" else "ADB Closed",
                                verifiedFromDevice = true,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        )
                    )
                }
            }
        ) {
            engine.hideAdbForBanking(_uiState.value.device, _uiState.value.driver)
        }
    }

    fun applyDriverTweak(tweak: DriverTweak) {
        val lang = _uiState.value.language
        val label = if (lang == AppLanguage.VI) tweak.titleVi else tweak.titleEn
        runSingleTrackedAction(
            featureId = null,
            tweakId = tweak.id,
            label = label,
            successDetail = "${tweak.settings.size}/${tweak.settings.size}",
            targetPhaseOnSuccess = ApplyPhase.APPLIED,
            source = "TWEAK:${tweak.id}",
            requireYear2020 = true
        ) {
            engine.applyDriverTweak(_uiState.value.device, _uiState.value.driver, tweak)
        }
    }

    fun revertDriverTweak(tweakId: String) {
        val snap = _uiState.value.snapshots.firstOrNull { it.type == "tweak_settings" && it.target == tweakId } ?: return
        rollback(snap)
    }

    fun restrictAppBackground(pkg: String, restricted: Boolean) {
        val name = PopularAppsCatalog.displayNameFor(pkg)
        val lang = _uiState.value.language
        val label = if (restricted) {
            if (lang == AppLanguage.VI) "Hạn chế chạy nền: $name" else "Restrict background: $name"
        } else {
            if (lang == AppLanguage.VI) "Mở lại chạy nền: $name" else "Restore background: $name"
        }
        runPackageAction(label, refreshInventoryOnSuccess = false, requireYear2020 = false) {
            engine.setAppStandbyRestriction(_uiState.value.device, _uiState.value.driver, pkg, restricted)
        }
    }

    fun prioritizeAppNotifications(pkg: String) {
        val name = PopularAppsCatalog.displayNameFor(pkg)
        val lang = _uiState.value.language
        val label = if (lang == AppLanguage.VI) "Ưu tiên thông báo: $name" else "Prioritize alerts: $name"
        runPackageAction(label, refreshInventoryOnSuccess = false) {
            engine.fixGmsNotifications(_uiState.value.device, _uiState.value.driver, listOf(pkg))
        }
    }

    fun grantRestrictedSettings(pkg: String) {
        val name = PopularAppsCatalog.displayNameFor(pkg)
        val lang = _uiState.value.language
        val label = if (lang == AppLanguage.VI) "Mở quyền cài đặt hạn chế: $name" else "Allow restricted settings: $name"
        runPackageAction(label, refreshInventoryOnSuccess = false, requireYear2020 = false) {
            engine.grantRestrictedSettings(_uiState.value.device, _uiState.value.driver, pkg)
        }
    }

    fun debloatItem(entry: BloatwareEntry) {
        val lang = _uiState.value.language
        val label = if (lang == AppLanguage.VI) "Tắt ứng dụng ${entry.label}" else "Disable ${entry.label}"
        runPackageAction(label, refreshInventoryOnSuccess = true) {
            engine.disableBloatwareSafe(_uiState.value.device, _uiState.value.driver, entry)
        }
    }

    fun freezeItem(entry: BloatwareEntry) {
        val lang = _uiState.value.language
        val label = if (lang == AppLanguage.VI) "Đóng băng ${entry.label}" else "Freeze ${entry.label}"
        runPackageAction(label, refreshInventoryOnSuccess = true) {
            engine.suspendPackageSafe(_uiState.value.device, _uiState.value.driver, entry.pkg)
        }
    }

    fun reEnablePackage(pkg: String) {
        val existingSnap = _uiState.value.snapshots.firstOrNull {
            (it.type == "package_disable" || it.type == "package_uninstall_user0") && it.target == pkg
        }
        if (existingSnap != null) {
            rollback(existingSnap)
        } else {
            val name = PopularAppsCatalog.displayNameFor(pkg)
            val lang = _uiState.value.language
            val label = if (lang == AppLanguage.VI) "Bật lại $name" else "Re-enable $name"
            runPackageAction(label, refreshInventoryOnSuccess = true, requireYear2020 = false) {
                engine.rollback(SnapshotEntry("enable_$pkg", "package_disable", pkg, "enabled", 0L))
            }
        }
    }

    fun unfreezePackage(pkg: String) {
        val existingSnap = _uiState.value.snapshots.firstOrNull { it.type == "package_suspend" && it.target == pkg }
        if (existingSnap != null) {
            rollback(existingSnap)
        } else {
            val name = PopularAppsCatalog.displayNameFor(pkg)
            val lang = _uiState.value.language
            val label = if (lang == AppLanguage.VI) "Gỡ đóng băng $name" else "Unfreeze $name"
            runPackageAction(label, refreshInventoryOnSuccess = true, requireYear2020 = false) {
                engine.rollback(SnapshotEntry("unsuspend_$pkg", "package_suspend", pkg, "unsuspended", 0L))
            }
        }
    }

    fun rollback(entry: SnapshotEntry) {
        val shouldRefresh = entry.type == "package_disable" ||
            entry.type == "package_uninstall_user0" ||
            entry.type == "package_suspend"
        val lang = _uiState.value.language
        val label = if (lang == AppLanguage.VI) "Khôi phục ${entry.target}" else "Restore ${entry.target}"
        runPackageAction(label, refreshInventoryOnSuccess = shouldRefresh, requireYear2020 = false) {
            val res = engine.rollback(entry)
            if (res.isSuccess && entry.type == "power_fixed_perf") fixedPerfAppliedThisSession = false
            res
        }
    }

    fun rollbackAll() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val state = _uiState.value
                val lang = state.language
                val targets = state.snapshots.toList()
                if (targets.isEmpty()) return@withLock
                if (!requireReadyForMutation(state, lang, "RollbackAll", requireYear2020 = false)) return@withLock

                val steps = targets.map { snap ->
                    val itemName = PopularAppsCatalog.displayNameFor(snap.target)
                    BatchStep(
                        touchesPackages = snap.type in PresetStepBuilder.PACKAGE_SNAPSHOT_TYPES,
                        labelVi = itemName,
                        labelEn = itemName,
                        run = {
                            val res = engine.rollback(snap)
                            if (res.isSuccess && snap.type == "power_fixed_perf") {
                                fixedPerfAppliedThisSession = false
                            }
                            res
                        }
                    )
                }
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
            }
        }
    }

    // --- App Updates ---

    fun checkForUpdates(userInitiated: Boolean = true) {
        updateJob?.cancel()
        val token = ++updateGeneration
        updateJob = viewModelScope.launch {
            val lang = _uiState.value.language
            _uiState.update { it.copy(updateState = UpdateUiState.Checking) }
            val res = updateChecker.checkForUpdate(BuildConfig.VERSION_NAME, BuildConfig.GITHUB_REPO)
            if (token != updateGeneration) return@launch
            when (res) {
                is UpdateCheckResult.UpdateAvailable -> {
                    _uiState.update { it.copy(updateState = UpdateUiState.Available(res.release)) }
                    appendLog(
                        LogSeverity.INFO,
                        if (lang == AppLanguage.VI) "Phát hiện bản cập nhật mới: ${res.release.versionTag}."
                        else "New update available: ${res.release.versionTag}."
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    _uiState.update {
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
                    _uiState.update {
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

    fun downloadUpdate(release: AppReleaseInfo) {
        updateJob?.cancel()
        val token = ++updateGeneration
        updateJob = viewModelScope.launch {
            val lang = _uiState.value.language
            _uiState.update { it.copy(updateState = UpdateUiState.Downloading(release, 0f)) }
            val result = updateChecker.downloadAndVerifyApk(release) { progress ->
                if (token != updateGeneration) return@downloadAndVerifyApk
                _uiState.update { state ->
                    if (state.updateState is UpdateUiState.Downloading) {
                        state.copy(updateState = UpdateUiState.Downloading(release, progress))
                    } else state
                }
            }
            if (token != updateGeneration) return@launch
            when (result) {
                is ApkDownloadResult.Success -> {
                    _uiState.update {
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
                    _uiState.update {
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

    // --- Contextual App Lists & JSON Profile Export/Import ---

    fun saveAppGroup(name: String, context: AppGroupContext, packages: List<String>) {
        val cleanName = name.trim()
        val validPkgs = packages.map { it.trim() }.filter { SafetyGate.isValidPackageName(it) }.distinct()
        val lang = _uiState.value.language
        if (cleanName.isEmpty() || validPkgs.isEmpty()) {
            _uiState.update {
                it.copy(
                    activeError = AppErrorInfo(
                        title = if (lang == AppLanguage.VI) "Danh sách chưa hợp lệ" else "Invalid App List",
                        message = if (lang == AppLanguage.VI) {
                            "Nhập tên nhóm và ít nhất 1 mã gói hợp lệ (vd: com.zing.zalo)."
                        } else {
                            "Provide a list name and at least 1 valid package ID."
                        },
                        source = "AppGroups"
                    )
                )
            }
            return
        }
        val existing = _uiState.value.savedAppGroups
        val matched = existing.firstOrNull { it.name.equals(cleanName, ignoreCase = true) && it.context == context }
        val group = SavedAppGroup(
            id = matched?.id ?: "grp_${System.currentTimeMillis()}_${existing.size}",
            name = cleanName,
            context = context,
            packages = validPkgs,
            updatedAtMs = System.currentTimeMillis()
        )
        val updated = (listOf(group) + existing.filterNot { it.id == group.id }).take(24)
        persistSavedAppGroups(updated)
        _uiState.update {
            it.copy(
                savedAppGroups = updated,
                activeError = null,
                lastSuccessBanner = if (lang == AppLanguage.VI) {
                    "Đã lưu danh sách \"$cleanName\" (${validPkgs.size} app)."
                } else {
                    "Saved list \"$cleanName\" (${validPkgs.size} apps)."
                }
            )
        }
        appendLog(LogSeverity.SUCCESS, "[AppGroup] Lưu \"$cleanName\" (${validPkgs.size} gói).")
    }

    fun deleteAppGroup(groupId: String) {
        val updated = _uiState.value.savedAppGroups.filterNot { it.id == groupId }
        persistSavedAppGroups(updated)
        _uiState.update { it.copy(savedAppGroups = updated) }
    }

    fun applyAppGroup(group: SavedAppGroup) {
        val curState = _uiState.value
        val lang = curState.language
        if (!requireReadyForMutation(curState, lang, "AppGroups", requireYear2020 = false)) return
        val validPkgs = group.packages.map { it.trim() }.filter { SafetyGate.isValidPackageName(it) }.distinct()
        if (validPkgs.isEmpty()) return

        when (group.context) {
            AppGroupContext.NOTIFY_KEEP_ALIVE -> {
                val mergedNotif = (_uiState.value.selectedNotifPackages + validPkgs).toSet()
                val updatedExcluded = readExcludedNotifPackages() - validPkgs.toSet()
                prefs.edit()
                    .putStringSet(KEY_NOTIF_PACKAGES, mergedNotif)
                    .putStringSet(KEY_NOTIF_EXCLUDED_PACKAGES, updatedExcluded)
                    .apply()
                updateStateAndAudit { it.copy(selectedNotifPackages = mergedNotif) }
                fixNotifications(validPkgs)
            }
            AppGroupContext.BATTERY_RESTRICT -> {
                if (_uiState.value.isBusy) return
                viewModelScope.launch {
                    operationMutex.withLock {
                        val state = _uiState.value
                        if (!requireReadyForMutation(state, lang, "AppGroups", requireYear2020 = false)) return@withLock
                        val targets = if (state.installedPackages.isNotEmpty()) {
                            validPkgs.filter { it in state.installedPackages }
                        } else validPkgs
                        if (targets.isEmpty()) {
                            _uiState.update {
                                it.copy(
                                    lastSuccessBanner = if (lang == AppLanguage.VI) {
                                        "Không có gói nào trong nhóm \"${group.name}\" đang cài trên máy."
                                    } else {
                                        "None of the packages in \"${group.name}\" are installed."
                                    }
                                )
                            }
                            return@withLock
                        }
                        val steps = targets.map { pkg ->
                            BatchStep(
                                labelVi = pkg,
                                labelEn = pkg,
                                run = { engine.setAppStandbyRestriction(state.device, state.driver, pkg, true) }
                            )
                        }
                        executeBatchSteps(
                            steps = steps,
                            lang = lang,
                            driver = state.driver,
                            progressTitle = if (lang == AppLanguage.VI) "Áp dụng nhóm: ${group.name}" else "Applying list: ${group.name}",
                            source = "AppGroups",
                            logPrefix = "AppGroup",
                            inspectFeaturesAfter = false,
                            partialFailTitle = { ok, total ->
                                if (lang == AppLanguage.VI) "Hạn chế một phần ($ok/$total)" else "Partial restrict ($ok/$total)"
                            },
                            successBannerBuilder = { ok, total, _ ->
                                if (lang == AppLanguage.VI) {
                                    "Đã hạn chế chạy nền $ok/$total app từ \"${group.name}\"."
                                } else {
                                    "Restricted $ok/$total apps from \"${group.name}\"."
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    fun exportConfigProfileJson(profileName: String? = null): String {
        val json = ConfigProfileManager.exportFromState(_uiState.value, profileName)
        appendLog(LogSeverity.INFO, "Đã xuất cấu hình JSON (${json.length} bytes).")
        return json
    }

    fun importAndApplyProfile(jsonText: String, applyToDevice: Boolean = true) {
        if (_uiState.value.isBusy) return
        val lang = _uiState.value.language
        if (jsonText.length > MAX_PROFILE_JSON_BYTES ||
            jsonText.toByteArray(Charsets.UTF_8).size > MAX_PROFILE_JSON_BYTES
        ) {
            val msg = if (lang == AppLanguage.VI) {
                "Tệp cấu hình JSON quá lớn (tối đa 256 KB)."
            } else {
                "JSON profile file is too large (max 256 KB)."
            }
            _uiState.update {
                it.copy(
                    activeError = AppErrorInfo(
                        title = if (lang == AppLanguage.VI) "Cấu hình JSON không hợp lệ" else "Invalid JSON Profile",
                        message = msg,
                        source = "ConfigProfile"
                    )
                )
            }
            appendLog(LogSeverity.ERROR, "[Import JSON] $msg")
            return
        }

        viewModelScope.launch {
            operationMutex.withLock {
                val state = _uiState.value
                val activeLang = state.language
                if (applyToDevice && !requireReadyForMutation(state, activeLang, "ConfigProfile")) return@withLock
                val parsed = withContext(Dispatchers.Default) {
                    ConfigProfileManager.parseAndValidate(jsonText, state.device, state.driver)
                }
                when (parsed) {
                    is ProfileParseResult.Invalid -> {
                        _uiState.update {
                            it.copy(
                                activeError = AppErrorInfo(
                                    title = if (activeLang == AppLanguage.VI) "Cấu hình JSON không hợp lệ" else "Invalid JSON Profile",
                                    message = parsed.reason,
                                    source = "ConfigProfile"
                                )
                            )
                        }
                        appendLog(LogSeverity.ERROR, "[Import JSON] ${parsed.reason}")
                        return@withLock
                    }
                    is ProfileParseResult.Valid -> {
                        val profile = parsed.profile
                        val warnings = parsed.warnings
                        if (warnings.isNotEmpty()) {
                            warnings.forEach { w -> appendLog(LogSeverity.WARNING, "[Import JSON] $w") }
                        }
                        val preset = OptimizationPreset.entries.firstOrNull {
                            it.name.equals(profile.selectedPreset, ignoreCase = true)
                        } ?: state.selectedPreset
                        val nextNotif = if (profile.notificationPackages.isNotEmpty()) {
                            profile.notificationPackages.toSet()
                        } else state.selectedNotifPackages
                        val updatedExcluded = if (profile.notificationPackages.isNotEmpty()) {
                            readExcludedNotifPackages() - profile.notificationPackages.toSet()
                        } else null
                        val mergedGroups = buildList {
                            addAll(profile.savedAppGroups)
                            state.savedAppGroups.forEach { existing ->
                                if (none { it.id == existing.id || (it.name.equals(existing.name, true) && it.context == existing.context) }) {
                                    add(existing)
                                }
                            }
                        }.take(24)

                        prefs.edit().apply {
                            putBoolean(KEY_INCLUDE_ART, profile.includeArtInOneTap)
                            putStringSet(KEY_NOTIF_PACKAGES, nextNotif)
                            if (updatedExcluded != null) {
                                putStringSet(KEY_NOTIF_EXCLUDED_PACKAGES, updatedExcluded)
                            }
                        }.apply()
                        persistSavedAppGroups(mergedGroups)

                        val warningSuffix = if (warnings.isNotEmpty()) {
                            if (activeLang == AppLanguage.VI) " (${warnings.size} lưu ý)" else " (${warnings.size} warnings)"
                        } else ""

                        updateStateAndAudit {
                            it.copy(
                                selectedPreset = preset,
                                includeArtInOneTap = profile.includeArtInOneTap,
                                selectedNotifPackages = nextNotif,
                                savedAppGroups = mergedGroups,
                                activeError = null
                            )
                        }

                        if (!applyToDevice || !state.isAdbConnected) {
                            _uiState.update {
                                it.copy(
                                    lastSuccessBanner = if (activeLang == AppLanguage.VI) {
                                        "Đã nhập preset & nhóm app từ \"${profile.profileName}\"$warningSuffix."
                                    } else {
                                        "Imported presets & app lists from \"${profile.profileName}\"$warningSuffix."
                                    }
                                )
                            }
                            return@withLock
                        }

                        val cur = _uiState.value
                        val dev = cur.device
                        val drv = cur.driver
                        val steps = buildList {
                            if (profile.privateDnsHost.isNotBlank()) {
                                add(BatchStep(labelVi = "Private DNS (${profile.privateDnsHost})", labelEn = "Private DNS (${profile.privateDnsHost})") {
                                    engine.setPrivateDns(dev, drv, profile.privateDnsHost)
                                })
                            }
                            if (profile.animationScale.isNotBlank()) {
                                add(BatchStep(labelVi = "Animation (${profile.animationScale}x)", labelEn = "Animation (${profile.animationScale}x)") {
                                    engine.setAnimationScale(dev, drv, profile.animationScale)
                                })
                            }
                            if (profile.refreshRatePeakHz.isNotBlank()) {
                                add(BatchStep(labelVi = "Refresh Rate (${profile.refreshRatePeakHz}Hz)", labelEn = "Refresh Rate (${profile.refreshRatePeakHz}Hz)") {
                                    engine.setRefreshRate(dev, drv, profile.refreshRateMinHz, profile.refreshRatePeakHz)
                                })
                            }
                            profile.disableWindowBlurs?.let { disableBlur ->
                                if (dev.sdkInt >= 31) {
                                    add(BatchStep(labelVi = "Window Blurs", labelEn = "Window Blurs") {
                                        engine.setWindowBlursDisabled(dev, drv, disableBlur)
                                    })
                                }
                            }
                            profile.aggressiveDoze?.let { doze ->
                                if (dev.sdkInt >= 30) {
                                    add(BatchStep(labelVi = "Aggressive Doze", labelEn = "Aggressive Doze") {
                                        engine.setAggressiveDoze(dev, drv, doze)
                                    })
                                }
                            }
                            if (profile.ramExpandSize.isNotBlank()) {
                                add(BatchStep(labelVi = "RAM Plus (${profile.ramExpandSize})", labelEn = "RAM Plus (${profile.ramExpandSize})") {
                                    engine.setRamExpandSize(dev, drv, profile.ramExpandSize)
                                })
                            }
                            if (profile.captivePortalMode.isNotBlank()) {
                                add(BatchStep(labelVi = "Captive Portal (${profile.captivePortalMode})", labelEn = "Captive Portal (${profile.captivePortalMode})") {
                                    engine.setCaptivePortalMode(dev, drv, profile.captivePortalMode)
                                })
                            }
                            if (profile.forceLocaleVi && drv?.supportsLocaleForce == true) {
                                add(BatchStep(labelVi = "Locale vi-VN", labelEn = "Locale vi-VN") {
                                    engine.forceLocaleVi(dev, drv)
                                })
                            }
                            if (drv != null) {
                                val tweakById = drv.tweaks.associateBy { it.id }
                                profile.appliedDriverTweakIds.forEach { tid ->
                                    val tw = tweakById[tid]
                                    if (tw != null && dev.sdkInt >= tw.minSdk) {
                                        add(BatchStep(labelVi = "Tweak ${tw.id}", labelEn = "Tweak ${tw.id}") {
                                            engine.applyDriverTweak(dev, drv, tw)
                                        })
                                    }
                                }
                            }
                            if (profile.notificationPackages.isNotEmpty() && engine.needsNotificationFix(dev, drv)) {
                                add(BatchStep(labelVi = "Notification Fix", labelEn = "Notification Fix") {
                                    engine.fixGmsNotifications(dev, drv, profile.notificationPackages)
                                })
                            }
                            if (drv != null) {
                                val recBloatMap = drv.bloatware
                                    .filter { it.removal.equals("Recommended", ignoreCase = true) }
                                    .associateBy { it.pkg }
                                profile.disabledPackages.forEach { pkg ->
                                    val entry = recBloatMap[pkg]
                                    if (entry != null && (cur.installedPackages.isEmpty() || pkg in cur.installedPackages)) {
                                        add(BatchStep(touchesPackages = true, labelVi = "Disable $pkg", labelEn = "Disable $pkg") {
                                            engine.disableBloatwareSafe(dev, drv, entry)
                                        })
                                    }
                                }
                                profile.frozenPackages.forEach { pkg ->
                                    if (cur.installedPackages.isEmpty() || pkg in cur.installedPackages) {
                                        add(BatchStep(touchesPackages = true, labelVi = "Freeze $pkg", labelEn = "Freeze $pkg") {
                                            engine.suspendPackageSafe(dev, drv, pkg)
                                        })
                                    }
                                }
                                profile.restrictedPackages.forEach { pkg ->
                                    if (cur.installedPackages.isEmpty() || pkg in cur.installedPackages) {
                                        add(BatchStep(labelVi = "Restrict $pkg", labelEn = "Restrict $pkg") {
                                            engine.setAppStandbyRestriction(dev, drv, pkg, true)
                                        })
                                    }
                                }
                            }
                        }

                        executeBatchSteps(
                            steps = steps,
                            lang = activeLang,
                            driver = drv,
                            progressTitle = if (activeLang == AppLanguage.VI) "Áp dụng cấu hình: ${profile.profileName}" else "Applying profile: ${profile.profileName}",
                            source = "ConfigProfile",
                            logPrefix = "Import JSON",
                            partialFailTitle = { ok, total ->
                                if (activeLang == AppLanguage.VI) "Áp dụng cấu hình một phần ($ok/$total)" else "Partial profile apply ($ok/$total)"
                            },
                            successBannerBuilder = { ok, total, _ ->
                                if (activeLang == AppLanguage.VI) {
                                    "Đã áp dụng cấu hình \"${profile.profileName}\" ($ok/$total mục)$warningSuffix!"
                                } else {
                                    "Applied profile \"${profile.profileName}\" ($ok/$total items)$warningSuffix!"
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // --- Shared Orchestration Helpers ---

    private data class BatchStep(
        val featureId: FeatureId? = null,
        val tweakId: String? = null,
        val touchesPackages: Boolean = false,
        val labelVi: String,
        val labelEn: String,
        val detail: String = "",
        val run: suspend () -> ShellResult
    )

    private data class SyncedDeviceSnapshot(
        val inventory: PackageInventory?,
        val mergedNotifPackages: Set<String>,
        val inspection: AppliedSystemInspection?,
        val diagnostics: DeviceDiagnostics?,
        val snapshots: List<SnapshotEntry>,
        val frozenPackages: Set<String>,
        val restrictedPackages: Set<String>,
        val uninstalledUser0Packages: Set<String>,
        val capabilities: DeviceCapabilities,
        val unrestrictedHogs: Set<String>
    )

    private fun buildPresetBatchSteps(
        state: MainUiState,
        preset: OptimizationPreset,
        notifTargets: List<String>,
        debloatTargets: List<BloatwareEntry>,
        includeArt: Boolean
    ): List<BatchStep> {
        val dev = state.device
        val driver = state.driver
        val hasUnwhitelistedNotif = notifTargets.any { it !in state.prioritizedPackages }
        val specs = PresetStepBuilder.pendingSpecsForPreset(
            state = state,
            preset = preset,
            includeArt = includeArt,
            includeNotifWhenUnwhitelisted = hasUnwhitelistedNotif,
            debloatPendingOverride = debloatTargets.isNotEmpty()
        )
        return buildList {
            specs.forEach { spec ->
                when (spec) {
                    is PresetStepBuilder.StepSpec.Feature -> when (spec.featureId) {
                        FeatureId.NOTIFICATIONS -> add(
                            BatchStep(
                                featureId = FeatureId.NOTIFICATIONS,
                                labelVi = "Chống trễ thông báo (${notifTargets.size} app)",
                                labelEn = "Notification delay fix (${notifTargets.size} apps)",
                                detail = if (state.language == AppLanguage.VI) "${notifTargets.size} ứng dụng" else "${notifTargets.size} apps",
                                run = { engine.fixGmsNotifications(dev, driver, notifTargets) }
                            )
                        )
                        FeatureId.PRIVATE_DNS -> add(
                            BatchStep(
                                featureId = FeatureId.PRIVATE_DNS,
                                labelVi = "Chặn quảng cáo DNS (AdGuard)",
                                labelEn = "AdGuard Private DNS",
                                detail = "dns.adguard-dns.com",
                                run = { engine.setPrivateDns(dev, driver, "dns.adguard-dns.com") }
                            )
                        )
                        FeatureId.ANIMATION_SCALE -> add(
                            BatchStep(
                                featureId = FeatureId.ANIMATION_SCALE,
                                labelVi = "Tăng tốc hiệu ứng 0.5x",
                                labelEn = "0.5x Animation speed",
                                detail = "0.5x",
                                run = { engine.setAnimationScale(dev, driver, "0.5") }
                            )
                        )
                        FeatureId.FORCE_LOCALE_VI -> add(
                            BatchStep(
                                featureId = FeatureId.FORCE_LOCALE_VI,
                                labelVi = "Bật Tiếng Việt hệ thống (vi-VN)",
                                labelEn = "Force Vietnamese locale (vi-VN)",
                                detail = "vi-VN",
                                run = { engine.forceLocaleVi(dev, driver) }
                            )
                        )
                        FeatureId.AGGRESSIVE_DOZE -> add(
                            BatchStep(
                                featureId = FeatureId.AGGRESSIVE_DOZE,
                                labelVi = "Bật ngủ sâu Doze nhanh",
                                labelEn = "Enable fast Doze sleep",
                                detail = "5m Doze",
                                run = { engine.setAggressiveDoze(dev, driver, true) }
                            )
                        )
                        FeatureId.REFRESH_RATE -> {
                            val smoothHz = state.deviceCapabilities.recommendedSmoothHz()
                            if (smoothHz != null) {
                                val hzStr = "$smoothHz.0"
                                add(
                                    BatchStep(
                                        featureId = FeatureId.REFRESH_RATE,
                                        labelVi = "Ưu tiên tần số quét mượt ${smoothHz}Hz",
                                        labelEn = "Prefer smooth ${smoothHz}Hz refresh rate",
                                        detail = "${smoothHz}Hz",
                                        run = { engine.setRefreshRate(dev, driver, hzStr, hzStr) }
                                    )
                                )
                            }
                        }
                        FeatureId.TRIM_CACHES -> add(
                            BatchStep(
                                featureId = FeatureId.TRIM_CACHES,
                                labelVi = "Dọn sạch bộ nhớ đệm ứng dụng",
                                labelEn = "Trim system app caches",
                                detail = if (state.language == AppLanguage.VI) "Hoàn tất" else "Done",
                                run = { engine.trimAllAppCaches(dev, driver) }
                            )
                        )
                        FeatureId.ART_DEXOPT -> add(
                            BatchStep(
                                featureId = FeatureId.ART_DEXOPT,
                                labelVi = "Biên dịch mượt ứng dụng (ART)",
                                labelEn = "ART app compilation",
                                detail = if (state.language == AppLanguage.VI) "Hoàn tất" else "Done",
                                run = { engine.runArtDexopt(dev, driver) }
                            )
                        )
                        FeatureId.CAPTIVE_PORTAL_OFF -> add(
                            BatchStep(
                                featureId = FeatureId.CAPTIVE_PORTAL_OFF,
                                labelVi = "Tắt kiểm tra cổng Wi-Fi",
                                labelEn = "Disable captive portal probe",
                                detail = "0",
                                run = { engine.setCaptivePortalMode(dev, driver, "0") }
                            )
                        )
                        else -> Unit
                    }
                    is PresetStepBuilder.StepSpec.Tweak -> {
                        val tweak = spec.tweak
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
                    PresetStepBuilder.StepSpec.DebloatMilestone -> {
                        debloatTargets.forEach { entry ->
                            add(
                                BatchStep(
                                    touchesPackages = true,
                                    labelVi = "Tắt ứng dụng rác: ${entry.label}",
                                    labelEn = "Disable bloatware: ${entry.label}",
                                    detail = entry.pkg,
                                    run = { engine.disableBloatwareSafe(dev, driver, entry) }
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun executeBatchSteps(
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

        _uiState.update { state ->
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

        steps.forEachIndexed { index, step ->
            if (step.touchesPackages) touchedPackages = true
            val stepLabel = if (lang == AppLanguage.VI) step.labelVi else step.labelEn
            val nowMs = System.currentTimeMillis()
            val shouldEmitStart = index == 0 || (nowMs - lastEmitMs) >= BATCH_PROGRESS_MIN_INTERVAL_MS
            if (shouldEmitStart) {
                lastEmitMs = nowMs
                _uiState.update { state ->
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
                if (step.featureId == FeatureId.ART_DEXOPT) artAppliedThisSession = true
                if (step.featureId == FeatureId.TRIM_CACHES) trimCachesAppliedThisSession = true
                if (step.featureId == FeatureId.FIXED_PERFORMANCE) fixedPerfAppliedThisSession = true
                appendLog(LogSeverity.SUCCESS, "[$logPrefix OK] $stepLabel")
            } else {
                val reason = enrichSecurityExceptionHint(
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
                _uiState.update { state ->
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

        _uiState.update { state ->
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

        val previewState = _uiState.value.let { st ->
            val base = applySyncedState(st, synced, preserveStepStatuses = steps, connectedNow = connectedNow)
            base.copy(isAdbConnected = connectedNow)
        }
        val nextAudit = withContext(Dispatchers.Default) { computeAuditReport(previewState) }

        _uiState.update { state ->
            val base = applySyncedState(state, synced, preserveStepStatuses = steps, connectedNow = connectedNow)
            val preBannerState = base.copy(
                isBusy = false,
                isAdbConnected = connectedNow,
                adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                operationProgress = null,
                auditReport = nextAudit,
                activeError = if (failures.isEmpty()) null else buildFriendlyError(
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
    }

    private fun runFeatureAction(
        featureId: FeatureId,
        label: String,
        successDetail: String,
        targetPhaseOnSuccess: ApplyPhase = ApplyPhase.APPLIED,
        explicitNotifTargets: List<String>? = null,
        requireYear2020: Boolean = true,
        onSuccessMark: (() -> Unit)? = null,
        block: suspend () -> ShellResult
    ) {
        runSingleTrackedAction(
            featureId = featureId,
            tweakId = null,
            label = label,
            successDetail = successDetail,
            targetPhaseOnSuccess = targetPhaseOnSuccess,
            source = featureId.name,
            explicitNotifTargets = explicitNotifTargets,
            requireYear2020 = requireYear2020,
            onSuccessMark = onSuccessMark,
            block = block
        )
    }

    private fun runSingleTrackedAction(
        featureId: FeatureId?,
        tweakId: String?,
        label: String,
        successDetail: String,
        targetPhaseOnSuccess: ApplyPhase = ApplyPhase.APPLIED,
        source: String,
        explicitNotifTargets: List<String>? = null,
        requireYear2020: Boolean = true,
        onSuccessMark: (() -> Unit)? = null,
        block: suspend () -> ShellResult
    ) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val cur = _uiState.value
                val lang = cur.language
                if (!requireReadyForMutation(cur, lang, source, requireYear2020 = requireYear2020)) return@withLock
                _uiState.update { state ->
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

                _uiState.update {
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
                    val (frozen, restricted, uninstalledU0) = extractSnapshotSets(snaps)
                    SyncedDeviceSnapshot(
                        inventory = null,
                        mergedNotifPackages = _uiState.value.selectedNotifPackages,
                        inspection = null,
                        diagnostics = null,
                        snapshots = snaps,
                        frozenPackages = frozen,
                        restrictedPackages = restricted,
                        uninstalledUser0Packages = uninstalledU0,
                        capabilities = _uiState.value.deviceCapabilities,
                        unrestrictedHogs = _uiState.value.unrestrictedHogPackages
                    )
                }
                val fallbackErr = if (lang == AppLanguage.VI) "Lỗi thực thi lệnh ADB" else "ADB command failed"
                val errMsg = res.error.ifBlank { res.output.ifBlank { fallbackErr } }

                val auditPreview = _uiState.value.let { st ->
                    val base = applySyncedState(st, synced, connectedNow = connectedNow)
                    base.copy(isAdbConnected = connectedNow)
                }
                val nextAudit = if (connectedNow) {
                    withContext(Dispatchers.Default) { computeAuditReport(auditPreview) }
                } else null

                _uiState.update { state ->
                    val base = applySyncedState(state, synced, connectedNow = connectedNow)
                    val nextMap = base.featureStatuses.toMutableMap()
                    val nextTweaks = base.tweakStatuses.toMutableMap()
                    fun resolveStatus(inspectedEntry: FeatureStatus?): FeatureStatus {
                        return if (res.isSuccess) {
                            if (targetPhaseOnSuccess == ApplyPhase.NOT_APPLIED) {
                                val resolvedPhase = if (inspectedEntry?.phase == ApplyPhase.UNAVAILABLE) ApplyPhase.UNAVAILABLE else ApplyPhase.NOT_APPLIED
                                FeatureStatus(
                                    phase = resolvedPhase,
                                    detail = inspectedEntry?.detail?.takeIf { it.isNotBlank() } ?: successDetail,
                                    verifiedFromDevice = inspectedEntry?.verifiedFromDevice == true,
                                    updatedAtMs = System.currentTimeMillis()
                                )
                            } else {
                                val confirmed = inspectedEntry?.phase == ApplyPhase.APPLIED
                                val verificationRan = synced.inspection != null && inspectedEntry != null
                                val finalPhase = if (verificationRan && !confirmed && featureId != FeatureId.BANKING_HIDE_ADB) {
                                    inspectedEntry!!.phase
                                } else {
                                    ApplyPhase.APPLIED
                                }
                                FeatureStatus(
                                    phase = finalPhase,
                                    detail = if (confirmed && !inspectedEntry?.detail.isNullOrBlank()) inspectedEntry!!.detail else successDetail,
                                    verifiedFromDevice = confirmed,
                                    updatedAtMs = System.currentTimeMillis()
                                )
                            }
                        } else {
                            val failDetail = if (tweakId != null) {
                                enrichSecurityExceptionHint(errMsg, state.driver, lang)
                            } else errMsg
                            FeatureStatus(
                                phase = ApplyPhase.FAILED,
                                detail = failDetail,
                                verifiedFromDevice = false,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        }
                    }
                    if (featureId != null) nextMap[featureId] = resolveStatus(nextMap[featureId])
                    if (tweakId != null) nextTweaks[tweakId] = resolveStatus(nextTweaks[tweakId])

                    base.copy(
                        isBusy = false,
                        operationProgress = null,
                        isAdbConnected = connectedNow,
                        adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                        featureStatuses = nextMap,
                        tweakStatuses = nextTweaks,
                        auditReport = nextAudit,
                        activeError = if (res.isSuccess) null else buildFriendlyError(
                            title = if (state.language == AppLanguage.VI) "Không áp dụng được: $label" else "Failed: $label",
                            rawDetail = errMsg,
                            driver = state.driver,
                            lang = state.language,
                            source = source
                        ),
                        lastSuccessBanner = if (res.isSuccess) {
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
            }
        }
    }

    private fun runPackageAction(
        label: String,
        refreshInventoryOnSuccess: Boolean = false,
        requireYear2020: Boolean = true,
        block: suspend () -> ShellResult
    ) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val cur = _uiState.value
                val lang = cur.language
                if (!requireReadyForMutation(cur, lang, "PackageAction", requireYear2020 = requireYear2020)) return@withLock
                _uiState.update {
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
                _uiState.update {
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

                val previewState = _uiState.value.let { st ->
                    applySyncedState(st, synced, connectedNow = connectedNow).copy(isAdbConnected = connectedNow)
                }
                val nextAudit = if (connectedNow) {
                    withContext(Dispatchers.Default) { computeAuditReport(previewState) }
                } else null

                _uiState.update { state ->
                    applySyncedState(state, synced, connectedNow = connectedNow).copy(
                        isBusy = false,
                        operationProgress = null,
                        isAdbConnected = connectedNow,
                        adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                        auditReport = nextAudit,
                        activeError = if (res.isSuccess) null else buildFriendlyError(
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
                }
                appendLog(
                    if (res.isSuccess) LogSeverity.SUCCESS else LogSeverity.ERROR,
                    if (res.isSuccess) "[OK] $label" else "[ERR] $label: $errMsg"
                )
            }
        }
    }

    private suspend fun fetchSyncedState(
        driverOverride: OemDriver? = null,
        refreshInventory: Boolean = false,
        inspectFeatures: Boolean = true,
        readDiagnostics: Boolean = false,
        probeHogs: Boolean = false,
        explicitNotifTargets: List<String>? = null,
        onInspectProgress: ((Int, Int, String) -> Unit)? = null
    ): SyncedDeviceSnapshot {
        val cur = _uiState.value
        val activeDriver = driverOverride ?: cur.driver
        val connected = adb.isSessionConnected
        val inventory = if (connected && refreshInventory) engine.queryPackageInventory() else null
        val allPkgs = inventory?.allPackages ?: cur.installedPackages
        val thirdPartyPkgs = inventory?.thirdPartyPackages ?: cur.thirdPartyPackages
        val disabledPkgs = inventory?.disabledPackages ?: cur.disabledPackages
        val currentSnapshots = withContext(Dispatchers.IO) { snapshotManager.loadAll() }
        val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)

        val mergedNotifSelected = if (inventory != null) {
            syncAutoDetectedNotifPackages(inventory, cur, uninstalledU0)
        } else {
            cur.selectedNotifPackages
        }
        val notifTargets = explicitNotifTargets ?: resolveNotificationTargets(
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
                artAlreadyApplied = artAppliedThisSession,
                bankingAlreadyApplied = bankingAppliedThisSession,
                trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                fixedPerfAlreadyApplied = fixedPerfAppliedThisSession,
                onProgress = onInspectProgress
            )
        } else null

        val diagnostics = if (connected && readDiagnostics) {
            engine.readDeviceDiagnostics(knownInspection = inspection)
        } else null

        val caps = if (connected && (inspection != null || diagnostics != null)) {
            buildCapabilities(cur.device, inspection, diagnostics)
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

    private fun applySyncedState(
        state: MainUiState,
        synced: SyncedDeviceSnapshot,
        preserveStepStatuses: List<BatchStep> = emptyList(),
        connectedNow: Boolean = state.isAdbConnected
    ): MainUiState {
        val inspection = synced.inspection
        val baseFeatures = (inspection?.featureStatuses ?: state.featureStatuses).toMutableMap()
        val baseTweaks = (inspection?.tweakStatuses ?: state.tweakStatuses).toMutableMap()

        preserveStepStatuses.forEach { step ->
            step.featureId?.let { fid ->
                val curEntry = state.featureStatuses[fid]
                val inspectedEntry = baseFeatures[fid]
                if (curEntry?.phase == ApplyPhase.FAILED ||
                    (inspection == null && curEntry?.phase == ApplyPhase.APPLIED) ||
                    (inspection != null && curEntry?.phase == ApplyPhase.APPLIED && inspectedEntry == null)
                ) {
                    baseFeatures[fid] = curEntry
                }
            }
            step.tweakId?.let { tid ->
                val curEntry = state.tweakStatuses[tid]
                val inspectedEntry = baseTweaks[tid]
                if (curEntry?.phase == ApplyPhase.FAILED ||
                    (inspection == null && curEntry?.phase == ApplyPhase.APPLIED) ||
                    (inspection != null && curEntry?.phase == ApplyPhase.APPLIED && inspectedEntry == null)
                ) {
                    baseTweaks[tid] = curEntry
                }
            }
        }

        val driver = state.driver
        val offlineMergedFeatures = if (inspection == null && driver != null && !connectedNow) {
            mergeAvailabilityWithExisting(baseFeatures, state.device, driver)
        } else baseFeatures

        val tweakStatuses = if (inspection != null) {
            baseTweaks
        } else if (state.tweakStatuses.isEmpty() && driver != null) {
            engine.buildOfflineTweakStatuses(state.device, driver)
        } else {
            baseTweaks
        }

        return state.copy(
            diagnostics = synced.diagnostics ?: state.diagnostics,
            deviceCapabilities = synced.capabilities,
            unrestrictedHogPackages = synced.unrestrictedHogs,
            snapshots = synced.snapshots,
            frozenPackages = synced.frozenPackages,
            restrictedPackages = synced.restrictedPackages,
            uninstalledUser0Packages = synced.uninstalledUser0Packages,
            selectedNotifPackages = synced.mergedNotifPackages,
            installedPackages = synced.inventory?.allPackages ?: state.installedPackages,
            disabledPackages = synced.inventory?.disabledPackages ?: state.disabledPackages,
            thirdPartyPackages = synced.inventory?.thirdPartyPackages ?: state.thirdPartyPackages,
            prioritizedPackages = inspection?.whitelistedPackages ?: state.prioritizedPackages,
            featureStatuses = offlineMergedFeatures,
            tweakStatuses = tweakStatuses,
            activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
            activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
            activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: state.activeRefreshRateLabel,
            activeRefreshRateMinHz = inspection?.minRefreshRate?.takeIf { it.isNotBlank() } ?: state.activeRefreshRateMinHz,
            activeRefreshRatePeakHz = inspection?.peakRefreshRate?.takeIf { it.isNotBlank() } ?: state.activeRefreshRatePeakHz
        )
    }

    private fun clearLiveDeviceState(state: MainUiState): MainUiState = state.copy(
        installedPackages = emptySet(),
        disabledPackages = emptySet(),
        frozenPackages = emptySet(),
        uninstalledUser0Packages = emptySet(),
        thirdPartyPackages = emptySet(),
        restrictedPackages = emptySet(),
        prioritizedPackages = emptySet(),
        unrestrictedHogPackages = emptySet(),
        diagnostics = null,
        auditReport = null,
        featureStatuses = emptyMap(),
        discoveredPairingPort = null,
        discoveredConnectPort = null,
        activeRefreshRateMinHz = null,
        activeRefreshRatePeakHz = null
    )

    private fun checkYear2020SafetyGate(device: DeviceInfo, lang: AppLanguage): Boolean {
        if (device.isYear2020OrNewer) return true
        val msg = if (lang == AppLanguage.VI) {
            "Thiết bị ra mắt trước 2020 (API gốc ${device.firstApiLevel} < 29)."
        } else {
            "Device launched before 2020 (first API ${device.firstApiLevel} < 29)."
        }
        _uiState.update {
            it.copy(
                activeError = AppErrorInfo(
                    title = if (lang == AppLanguage.VI) "Khóa an toàn (< 2020)" else "Pre-2020 Safety Lock",
                    message = msg,
                    source = "SafetyGate"
                )
            )
        }
        return false
    }

    private fun requireReadyForMutation(
        state: MainUiState,
        lang: AppLanguage,
        source: String,
        requireYear2020: Boolean = true
    ): Boolean {
        if (!state.isAdbConnected) {
            _uiState.update {
                it.copy(
                    activeError = AppErrorInfo(
                        title = if (lang == AppLanguage.VI) "Chưa kết nối ADB" else "ADB Disconnected",
                        message = if (lang == AppLanguage.VI) {
                            "Vui lòng kết nối Gỡ lỗi không dây trước khi thực hiện."
                        } else {
                            "Please connect Wireless ADB before proceeding."
                        },
                        suggestedAction = ErrorSuggestedAction.OPEN_PAIRING,
                        source = source
                    )
                )
            }
            return false
        }
        if (requireYear2020 && !checkYear2020SafetyGate(state.device, lang)) {
            return false
        }
        return true
    }

    private fun setBankingSafeLock(locked: Boolean) {
        bankingAppliedThisSession = locked
        prefs.edit().putBoolean(KEY_BANKING_SAFE_LOCK, locked).apply()
    }

    private fun clearBankingSafeLock() {
        if (bankingAppliedThisSession || prefs.getBoolean(KEY_BANKING_SAFE_LOCK, false)) {
            setBankingSafeLock(false)
        }
    }

    // --- Error Formatting, Capability Synthesis & Persistence Helpers ---

    private fun buildFriendlyError(
        title: String,
        rawDetail: String,
        driver: OemDriver?,
        lang: AppLanguage,
        source: String,
        defaultAction: ErrorSuggestedAction = ErrorSuggestedAction.NONE
    ): AppErrorInfo = UiErrorFormatter.buildFriendlyError(title, rawDetail, driver, lang, source, defaultAction)

    private fun enrichSecurityExceptionHint(raw: String, driver: OemDriver?, lang: AppLanguage): String =
        UiErrorFormatter.enrichSecurityExceptionHint(raw, driver, lang)

    private fun mergeAvailabilityWithExisting(
        existing: Map<FeatureId, FeatureStatus>,
        device: DeviceInfo,
        driver: OemDriver
    ): Map<FeatureId, FeatureStatus> {
        val base = engine.buildOfflineStatuses(
            device, driver,
            artAppliedThisSession, bankingAppliedThisSession, trimCachesAppliedThisSession, fixedPerfAppliedThisSession
        )
        return base.mapValues { (id, defaultStatus) ->
            val old = existing[id]
            when {
                defaultStatus.phase == ApplyPhase.UNAVAILABLE -> defaultStatus
                old != null && old.phase != ApplyPhase.UNAVAILABLE -> old
                else -> defaultStatus
            }
        }
    }

    private fun extractSnapshotSets(snapshots: List<SnapshotEntry>): Triple<Set<String>, Set<String>, Set<String>> {
        val frozen = snapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
        val restricted = snapshots.filter { it.type == "app_standby" }.map { it.target }.toSet()
        val uninstalledU0 = snapshots.filter { it.type == "package_uninstall_user0" }.map { it.target }.toSet()
        return Triple(frozen, restricted, uninstalledU0)
    }

    private fun appendLog(severity: LogSeverity, msg: String) {
        val ts = LOG_TIME_FORMAT.get()?.format(Date()).orEmpty()
        val cleanMsg = UiErrorFormatter.truncateLogLine(msg)
        val entry = LogEntry(timestamp = ts, severity = severity, message = cleanMsg)
        _uiState.update { state ->
            state.copy(logEntries = (listOf(entry) + state.logEntries).take(60))
        }
    }

    private fun buildInitialState(
        device: DeviceInfo,
        isAdbConnected: Boolean,
        hasPairedPreviously: Boolean,
        bankingApplied: Boolean,
        snapshots: List<SnapshotEntry>,
        language: AppLanguage,
        themeMode: ThemeMode,
        selectedNotifPackages: Set<String>,
        savedAppGroups: List<SavedAppGroup>,
        includeArtInOneTap: Boolean
    ): MainUiState {
        val (frozen, restricted, uninstalledU0) = extractSnapshotSets(snapshots)
        return MainUiState(
            language = language,
            themeMode = themeMode,
            device = device,
            isAdbConnected = isAdbConnected,
            adbConnectionPhase = if (isAdbConnected) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
            hasPairedPreviously = hasPairedPreviously,
            bankingApplied = bankingApplied,
            adbStatusMessage = buildAdbStatusText(isAdbConnected, 0, language),
            driverStatus = if (language == AppLanguage.VI) "Đang kiểm tra thiết bị..." else "Checking device...",
            featureStatuses = engine.buildOfflineStatuses(device, null),
            snapshots = snapshots,
            frozenPackages = frozen,
            restrictedPackages = restricted,
            uninstalledUser0Packages = uninstalledU0,
            selectedNotifPackages = selectedNotifPackages,
            savedAppGroups = savedAppGroups,
            includeArtInOneTap = includeArtInOneTap
        )
    }

    private fun buildAdbStatusText(connected: Boolean, packageCount: Int, language: AppLanguage): String =
        when (language) {
            AppLanguage.VI -> if (connected) {
                if (packageCount > 0) "Đã kết nối ($packageCount gói)" else "Đã kết nối"
            } else "Chưa kết nối"
            AppLanguage.EN -> if (connected) {
                if (packageCount > 0) "Connected ($packageCount packages)" else "Connected"
            } else "Disconnected"
        }

    private fun syncAutoDetectedNotifPackages(
        inventory: PackageInventory,
        curState: MainUiState,
        uninstalledU0: Set<String>
    ): Set<String> {
        if (inventory.allPackages.isEmpty()) return curState.selectedNotifPackages
        val excluded = readExcludedNotifPackages()
        val disabledOrUninstalled = inventory.disabledPackages + uninstalledU0
        val detected = PopularAppsCatalog.autoDetectNotificationPackages(
            installedPackages = inventory.allPackages,
            thirdPartyPackages = inventory.thirdPartyPackages,
            disabledPackages = disabledOrUninstalled
        )
        val activeExisting = curState.selectedNotifPackages.filter {
            it in inventory.allPackages && it !in disabledOrUninstalled
        }.toSet()
        val merged = activeExisting + (detected - excluded)
        if (merged != curState.selectedNotifPackages) {
            prefs.edit().putStringSet(KEY_NOTIF_PACKAGES, merged).apply()
        }
        return merged
    }

    private fun resolveNotificationTargets(
        state: MainUiState,
        extraPackages: Collection<String> = emptyList()
    ): List<String> = buildList {
        if (state.device.hasGms) add("com.google.android.gms")
        val selected = extraPackages.ifEmpty { state.selectedNotifPackages }
        val customPkgs = state.customNotifInput.split(",")
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
        (selected + customPkgs)
            .asSequence()
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
            .filter { state.installedPackages.isEmpty() || it in state.installedPackages }
            .forEach(::add)
        if (state.installedPackages.isNotEmpty()) {
            PopularAppsCatalog.autoDetectNotificationPackages(
                installedPackages = state.installedPackages,
                thirdPartyPackages = state.thirdPartyPackages,
                disabledPackages = state.disabledPackages + state.uninstalledUser0Packages
            ).forEach(::add)
        }
    }.distinct()

    private suspend fun probeUnrestrictedHogs(installedPackages: Set<String>): Set<String> {
        if (!adb.isSessionConnected || installedPackages.isEmpty()) return emptySet()
        val candidates = PopularAppsCatalog.ENTRIES
            .filter { it.category == PopularAppCategory.BACKGROUND_BATTERY_HOG && it.pkg in installedPackages }
            .map { it.pkg }
        if (candidates.isEmpty()) return emptySet()
        return engine.probeUnrestrictedPackages(candidates)
    }

    private fun buildCapabilities(
        device: DeviceInfo,
        inspection: AppliedSystemInspection?,
        diagnostics: DeviceDiagnostics?
    ): DeviceCapabilities {
        val supportedHz = inspection?.supportedRefreshRatesHz.orEmpty()
        val currentHz = inspection?.peakRefreshRate?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
        return DeviceCapabilities(
            supportedRefreshRatesHz = supportedHz,
            maxRefreshRateHz = supportedHz.maxOrNull(),
            currentRefreshRateHz = currentHz,
            supportsWindowBlurs = inspection?.windowBlursSupported ?: (device.sdkInt >= 31),
            supportsRamExpand = inspection?.ramExpandSupported ?: false,
            supportsCachedFreezer = device.sdkInt >= 30,
            supportsPhantomProcToggle = device.sdkInt >= 31,
            supportsEnhancedCpu = device.manufacturer.contains("samsung", ignoreCase = true),
            supportsSpeedMode = device.manufacturer.contains("xiaomi", ignoreCase = true) ||
                device.brand.contains("redmi", ignoreCase = true) ||
                device.brand.contains("poco", ignoreCase = true),
            supportsAggressiveDoze = device.sdkInt >= 30,
            freeStorageGb = diagnostics?.freeStorageGb,
            totalStorageGb = diagnostics?.totalStorageGb
        )
    }

    private fun updateStateAndAudit(transform: (MainUiState) -> MainUiState) {
        _uiState.update(transform)
        val snapshot = _uiState.value
        val report = computeAuditReport(snapshot)
        _uiState.update { cur ->
            if (cur === snapshot) cur.copy(auditReport = report) else cur
        }
    }

    private fun computeAuditReport(state: MainUiState): vn.xachandgo.adb.features.DeviceAuditReport? {
        if (!state.isAdbConnected && state.installedPackages.isEmpty()) return null
        val notifTargets = resolveNotificationTargets(state)
        return DeviceAuditScanner.buildReport(
            device = state.device,
            driver = state.driver,
            preset = state.selectedPreset,
            capabilities = state.deviceCapabilities,
            installedPackages = state.installedPackages,
            thirdPartyPackages = state.thirdPartyPackages,
            disabledPackages = state.disabledPackages,
            frozenPackages = state.frozenPackages,
            restrictedPackages = state.restrictedPackages,
            uninstalledUser0Packages = state.uninstalledUser0Packages,
            prioritizedPackages = state.prioritizedPackages,
            notificationTargets = notifTargets,
            unrestrictedHogPackages = state.unrestrictedHogPackages,
            featureStatuses = state.featureStatuses,
            tweakStatuses = state.tweakStatuses,
            includeArt = state.includeArtInOneTap
        )
    }

    private fun readSavedLanguage(): AppLanguage =
        if (prefs.getString(KEY_LANGUAGE, AppLanguage.VI.code) == AppLanguage.EN.code) AppLanguage.EN else AppLanguage.VI

    private fun readSavedThemeMode(): ThemeMode =
        ThemeMode.fromCode(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.code))

    private fun readSavedNotifPackages(): Set<String> =
        prefs.getStringSet(KEY_NOTIF_PACKAGES, null)?.toSet() ?: PresetStepBuilder.DEFAULT_NOTIF_PACKAGES

    private fun readExcludedNotifPackages(): Set<String> =
        prefs.getStringSet(KEY_NOTIF_EXCLUDED_PACKAGES, null)?.toSet() ?: emptySet()

    private fun readSavedIncludeArt(): Boolean = prefs.getBoolean(KEY_INCLUDE_ART, false)

    private fun readSavedAppGroups(): List<SavedAppGroup> =
        ConfigProfileManager.decodeAppGroups(prefs.getString(KEY_SAVED_APP_GROUPS, null))

    private fun persistSavedAppGroups(groups: List<SavedAppGroup>) {
        prefs.edit().putString(KEY_SAVED_APP_GROUPS, ConfigProfileManager.encodeAppGroups(groups)).apply()
    }

    companion object {
        private const val PREFS_NAME = "xach_and_go_prefs"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_NOTIF_PACKAGES = "selected_notif_packages"
        private const val KEY_NOTIF_EXCLUDED_PACKAGES = "excluded_notif_packages"
        private const val KEY_SAVED_APP_GROUPS = "saved_app_groups"
        private const val KEY_INCLUDE_ART = "include_art_in_one_tap"
        private const val KEY_BANKING_SAFE_LOCK = "banking_safe_lock"
        private const val MAX_PROFILE_JSON_BYTES = 256 * 1024
        private const val CUSTOM_NOTIF_AUDIT_DEBOUNCE_MS = 250L
        private const val BATCH_PROGRESS_MIN_INTERVAL_MS = 100L
        private val LOG_TIME_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        }
    }
}
