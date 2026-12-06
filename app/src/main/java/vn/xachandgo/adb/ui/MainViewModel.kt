package vn.xachandgo.adb.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import vn.xachandgo.adb.core.JunkCategory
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

    private var artAppliedThisSession = false
    private var bankingAppliedThisSession = false
    private var trimCachesAppliedThisSession = false
    private var fixedPerfAppliedThisSession = false
    private var autoConnectAttemptedThisResume = false
    private var lastNotificationTargets = listOf("com.google.android.gms", "com.zing.zalo", "com.facebook.orca")
    private var lastHandledPairingEventId = WirelessPairingBridge.status.value.eventId

    private val _uiState = MutableStateFlow(
        buildInitialState(
            device = initialDevice,
            isAdbConnected = adb.isSessionConnected,
            hasPairedPreviously = adb.hasPairedPreviously,
            snapshots = snapshotManager.loadAll(),
            language = readSavedLanguage(),
            themeMode = readSavedThemeMode(),
            selectedNotifPackages = readSavedNotifPackages(),
            savedAppGroups = readSavedAppGroups(),
            includeArtInOneTap = readSavedIncludeArt()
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
        autoConnectAttemptedThisResume = false
        val localAdb = adb as? LocalAdbManager ?: return
        if (!WirelessPairingBridge.status.value.isNotificationRunning) {
            runCatching { localAdb.discoveryGateway.stopDiscovery() }
        }
    }

    fun syncConnectionState() {
        val bridge = WirelessPairingBridge.status.value
        val readiness = AdbSetupInspector.inspect(getApplication(), _uiState.value.device)
        _uiState.update {
            it.copy(
                isNotificationPairingActive = bridge.isNotificationRunning,
                hasPairedPreviously = it.hasPairedPreviously || adb.hasPairedPreviously,
                adbSetupReadiness = readiness
            )
        }
        if (adb.isSessionConnected &&
            !operationMutex.isLocked &&
            !_uiState.value.isBusy &&
            (!_uiState.value.isAdbConnected || _uiState.value.installedPackages.isEmpty())
        ) {
            refreshDeviceStatus()
        } else if (!adb.isSessionConnected &&
            !autoConnectAttemptedThisResume &&
            !bankingAppliedThisSession &&
            !operationMutex.isLocked &&
            !_uiState.value.isBusy &&
            (adb.hasPairedPreviously || _uiState.value.discoveredConnectPort != null) &&
            readiness.wirelessDebuggingEnabled != false
        ) {
            autoConnectAttemptedThisResume = true
            attemptSilentForegroundConnect()
        }
    }

    private fun attemptSilentForegroundConnect() {
        viewModelScope.launch {
            operationMutex.withLock {
                if (adb.isSessionConnected) return@withLock
                val res = runCatching { adb.connectLocal(null) }.getOrNull()
                if (res?.getOrDefault(false) == true && adb.isSessionConnected) {
                    performConnectInternal(portText = "", startStep = 0, totalSteps = 2)
                }
            }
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

    fun toggleNotifPackage(pkg: String) {
        val clean = pkg.trim()
        if (clean.isEmpty()) return
        _uiState.update { cur ->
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
            cur.copy(selectedNotifPackages = next)
        }
    }

    fun setCustomNotifInput(input: String) {
        _uiState.update { it.copy(customNotifInput = input) }
    }

    fun toggleIncludeArtInOneTap() {
        _uiState.update { cur ->
            val next = !cur.includeArtInOneTap
            prefs.edit().putBoolean(KEY_INCLUDE_ART, next).apply()
            rebuildAudit(cur.copy(includeArtInOneTap = next))
        }
    }

    fun toggleShowAllHardwareTweaks() {
        _uiState.update { it.copy(showAllHardwareTweaks = !it.showAllHardwareTweaks) }
    }

    fun toggleRecommendationSelection(rec: AuditRecommendation) {
        if (rec.isApplied) return
        _uiState.update { cur ->
            if (rec.defaultSelected) {
                val nextDeselected = if (rec.id in cur.deselectedRecommendationIds) {
                    cur.deselectedRecommendationIds - rec.id
                } else {
                    cur.deselectedRecommendationIds + rec.id
                }
                cur.copy(deselectedRecommendationIds = nextDeselected)
            } else {
                val nextCustom = if (rec.id in cur.customSelectedRecommendationIds) {
                    cur.customSelectedRecommendationIds - rec.id
                } else {
                    cur.customSelectedRecommendationIds + rec.id
                }
                cur.copy(customSelectedRecommendationIds = nextCustom)
            }
        }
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
            operationMutex.withLock {
                val dev = _uiState.value.device
                val lang = _uiState.value.language
                if (!dev.isYear2020OrNewer) {
                    val msg = "Bị khóa an toàn: Thiết bị ra mắt trước 2020 (API gốc ${dev.firstApiLevel} < 29)."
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
                _uiState.update {
                    it.copy(
                        isBusy = true,
                        isDriverLoading = true,
                        driverBaseUrl = urlToUse,
                        driverError = false,
                        driverStatus = "Đang tải hồ sơ máy cho ${dev.manufacturer}...",
                        operationProgress = OperationProgress(
                            title = if (lang == AppLanguage.VI) "Đang chuẩn bị hồ sơ máy" else "Loading Device Profile",
                            currentStepLabel = if (lang == AppLanguage.VI) {
                                "1/2 • Đang tải hồ sơ tối ưu cho ${dev.manufacturer}..."
                            } else {
                                "1/2 • Fetching OEM profile for ${dev.manufacturer}..."
                            },
                            completedSteps = 0,
                            totalSteps = 2
                        )
                    )
                }
                when (val res = driverLoader.loadForDevice(dev, urlToUse)) {
                    is DriverLoadResult.Success -> {
                        val src = if (res.driver.fromCache) "bộ nhớ đệm ngoại tuyến" else "GitHub"
                        _uiState.update {
                            it.copy(
                                operationProgress = it.operationProgress?.copy(
                                    currentStepLabel = if (lang == AppLanguage.VI) {
                                        "2/2 • Đồng bộ danh sách tối ưu (${res.driver.brand})..."
                                    } else {
                                        "2/2 • Syncing profile (${res.driver.brand})..."
                                    },
                                    completedSteps = 1
                                )
                            )
                        }
                        val inventory = if (adb.isSessionConnected && _uiState.value.installedPackages.isEmpty()) {
                            engine.queryPackageInventory()
                        } else {
                            null
                        }
                        val mergedNotifSelected = if (inventory != null) {
                            syncAutoDetectedNotifPackages(inventory, _uiState.value)
                        } else {
                            _uiState.value.selectedNotifPackages
                        }
                        val notifInspectTargets = resolveNotificationTargets(
                            device = dev,
                            selectedNotifPackages = mergedNotifSelected,
                            installedPackages = inventory?.allPackages ?: _uiState.value.installedPackages,
                            thirdPartyPackages = inventory?.thirdPartyPackages ?: _uiState.value.thirdPartyPackages,
                            disabledPackages = (inventory?.disabledPackages ?: _uiState.value.disabledPackages) + _uiState.value.uninstalledUser0Packages
                        )
                        if (notifInspectTargets.isNotEmpty()) {
                            lastNotificationTargets = notifInspectTargets
                        }
                        val inspected = if (adb.isSessionConnected) {
                            engine.inspectAppliedFeatures(
                                dev,
                                res.driver,
                                lastNotificationTargets,
                                artAppliedThisSession,
                                bankingAppliedThisSession,
                                trimCachesAppliedThisSession,
                                fixedPerfAppliedThisSession
                            )
                        } else {
                            null
                        }
                        val diagnostics = if (adb.isSessionConnected) engine.readDeviceDiagnostics() else null
                        val currentSnapshots = snapshotManager.loadAll()
                        val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)
                        val baseStatuses = inspected?.featureStatuses
                            ?: mergeAvailabilityWithExisting(_uiState.value.featureStatuses, dev, res.driver)
                        val tweakStatuses = inspected?.tweakStatuses
                            ?: engine.buildOfflineTweakStatuses(dev, res.driver)
                        val caps = buildCapabilities(dev, inspected, diagnostics)
                        val hogsUnrestricted = if (adb.isSessionConnected) {
                            probeUnrestrictedHogs(inventory?.allPackages ?: _uiState.value.installedPackages)
                        } else {
                            _uiState.value.unrestrictedHogPackages
                        }
                        _uiState.update {
                            rebuildAudit(
                                it.copy(
                                    isBusy = false,
                                    isDriverLoading = false,
                                    operationProgress = null,
                                    driver = res.driver,
                                    driverError = false,
                                    driverStatus = "${res.driver.brand} ($src)",
                                    diagnostics = diagnostics ?: it.diagnostics,
                                    deviceCapabilities = caps,
                                    unrestrictedHogPackages = hogsUnrestricted,
                                    snapshots = currentSnapshots,
                                    frozenPackages = frozen,
                                    restrictedPackages = restricted,
                                    uninstalledUser0Packages = uninstalledU0,
                                    selectedNotifPackages = mergedNotifSelected,
                                    installedPackages = inventory?.allPackages ?: it.installedPackages,
                                    enabledPackages = inventory?.enabledPackages ?: it.enabledPackages,
                                    disabledPackages = inventory?.disabledPackages ?: it.disabledPackages,
                                    thirdPartyPackages = inventory?.thirdPartyPackages ?: it.thirdPartyPackages,
                                    featureStatuses = baseStatuses,
                                    tweakStatuses = tweakStatuses,
                                    prioritizedPackages = inspected?.whitelistedPackages ?: it.prioritizedPackages,
                                    activeDnsHost = inspected?.privateDnsHost ?: it.activeDnsHost,
                                    activeAnimationScale = inspected?.windowScale ?: it.activeAnimationScale,
                                    activeRefreshRateLabel = inspected?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: it.activeRefreshRateLabel,
                                    activeDensityLabel = inspected?.featureStatuses?.get(FeatureId.DISPLAY_DENSITY)?.detail ?: it.activeDensityLabel
                                )
                            )
                        }
                        appendLog(LogSeverity.SUCCESS, "Đã nạp hồ sơ máy ${res.driver.id} từ $src.")
                    }
                    is DriverLoadResult.Error -> {
                        _uiState.update {
                            it.copy(
                                isBusy = false,
                                isDriverLoading = false,
                                operationProgress = null,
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
                        appendLog(LogSeverity.ERROR, "Lỗi hồ sơ máy: ${res.message}")
                    }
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
    }

    fun connectWirelessAdb(portText: String = "") {
        if (_uiState.value.isBusy) return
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
            bankingAppliedThisSession = false
            _uiState.update {
                it.copy(
                    bankingApplied = false,
                    adbConnectionPhase = AdbConnectionPhase.VERIFYING,
                    operationProgress = OperationProgress(
                        title = if (lang == AppLanguage.VI) "Đang đồng bộ thiết bị" else "Syncing Device State",
                        currentStepLabel = if (lang == AppLanguage.VI) {
                            "Đang đọc danh sách ứng dụng..."
                        } else {
                            "Reading installed package inventory..."
                        },
                        completedSteps = (startStep + 1).coerceAtMost(effectiveTotal - 1),
                        totalSteps = effectiveTotal
                    )
                )
            }
        }

        val inventory = if (connected) engine.queryPackageInventory() else null
        val currentState = _uiState.value
        val mergedNotifSelected = if (connected && inventory != null) {
            syncAutoDetectedNotifPackages(inventory, currentState)
        } else {
            currentState.selectedNotifPackages
        }
        val notifInspectTargets = if (connected) {
            resolveNotificationTargets(
                device = currentState.device,
                selectedNotifPackages = mergedNotifSelected,
                installedPackages = inventory?.allPackages ?: currentState.installedPackages,
                thirdPartyPackages = inventory?.thirdPartyPackages ?: currentState.thirdPartyPackages,
                disabledPackages = (inventory?.disabledPackages ?: currentState.disabledPackages) + currentState.uninstalledUser0Packages
            )
        } else {
            emptyList()
        }
        if (notifInspectTargets.isNotEmpty()) {
            lastNotificationTargets = notifInspectTargets
        }
        val inspection = if (connected) {
            engine.inspectAppliedFeatures(
                device = currentState.device,
                driver = currentState.driver,
                notificationTargets = lastNotificationTargets,
                artAlreadyApplied = artAppliedThisSession,
                bankingAlreadyApplied = bankingAppliedThisSession,
                trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                fixedPerfAlreadyApplied = fixedPerfAppliedThisSession,
                onProgress = { done, total, label ->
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
        val diagnostics = if (connected) engine.readDeviceDiagnostics() else null
        val caps = if (connected) buildCapabilities(currentState.device, inspection, diagnostics) else currentState.deviceCapabilities
        val hogsUnrestricted = if (connected && inventory != null) {
            probeUnrestrictedHogs(inventory.allPackages)
        } else {
            currentState.unrestrictedHogPackages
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
        val suggestedFix = when (failure?.kind) {
            AdbErrorKind.PAIRING_REQUIRED, AdbErrorKind.AUTH_FAILED -> ErrorSuggestedAction.OPEN_PAIRING
            else -> ErrorSuggestedAction.OPEN_DEV_OPTIONS
        }
        _uiState.update { state ->
            val updated = state.copy(
                isBusy = false,
                isAdbConnected = connected,
                adbConnectionPhase = nextPhase,
                hasPairedPreviously = state.hasPairedPreviously || connected || adb.hasPairedPreviously,
                operationProgress = null,
                adbStatusMessage = buildAdbStatusText(connected, inventory?.allPackages?.size ?: 0, state.language),
                diagnostics = diagnostics ?: state.diagnostics,
                deviceCapabilities = caps,
                unrestrictedHogPackages = hogsUnrestricted,
                selectedNotifPackages = mergedNotifSelected,
                installedPackages = inventory?.allPackages ?: emptySet(),
                enabledPackages = inventory?.enabledPackages ?: emptySet(),
                disabledPackages = inventory?.disabledPackages ?: emptySet(),
                thirdPartyPackages = inventory?.thirdPartyPackages ?: emptySet(),
                prioritizedPackages = inspection?.whitelistedPackages ?: state.prioritizedPackages,
                featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
                tweakStatuses = inspection?.tweakStatuses ?: state.tweakStatuses,
                activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: state.activeRefreshRateLabel,
                activeDensityLabel = inspection?.featureStatuses?.get(FeatureId.DISPLAY_DENSITY)?.detail ?: state.activeDensityLabel,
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
                } else {
                    null
                }
            )
            if (connected) rebuildAudit(updated) else updated
        }
        if (connected) {
            appendLog(LogSeverity.SUCCESS, "Đã kết nối Gỡ lỗi không dây (đọc ${inventory?.allPackages?.size ?: 0} gói).")
        } else {
            appendLog(LogSeverity.ERROR, "Kết nối ADB thất bại: $errMsg")
        }
    }

    fun refreshDeviceStatus() {
        viewModelScope.launch {
            operationMutex.withLock {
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
                    return@withLock
                }
                _uiState.update {
                    it.copy(
                        isBusy = true,
                        operationProgress = OperationProgress(
                            title = if (lang == AppLanguage.VI) "Đang đồng bộ trạng thái" else "Syncing Device Status",
                            currentStepLabel = if (lang == AppLanguage.VI) {
                                "1/3 • Đọc danh sách gói ứng dụng..."
                            } else {
                                "1/3 • Reading installed packages..."
                            },
                            completedSteps = 0,
                            totalSteps = 3
                        )
                    )
                }
                val inventory = engine.queryPackageInventory()
                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) {
                                "2/3 • Kiểm tra các tinh chỉnh đang bật..."
                            } else {
                                "2/3 • Verifying active optimizations..."
                            },
                            completedSteps = 1
                        )
                    )
                }
                val cur = _uiState.value
                val mergedNotifSelected = syncAutoDetectedNotifPackages(inventory, cur)
                val notifInspectTargets = resolveNotificationTargets(
                    device = cur.device,
                    selectedNotifPackages = mergedNotifSelected,
                    installedPackages = inventory.allPackages,
                    thirdPartyPackages = inventory.thirdPartyPackages,
                    disabledPackages = inventory.disabledPackages + cur.uninstalledUser0Packages
                )
                if (notifInspectTargets.isNotEmpty()) {
                    lastNotificationTargets = notifInspectTargets
                }
                val inspection = engine.inspectAppliedFeatures(
                    device = cur.device,
                    driver = cur.driver,
                    notificationTargets = lastNotificationTargets,
                    artAlreadyApplied = artAppliedThisSession,
                    bankingAlreadyApplied = bankingAppliedThisSession,
                    trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                    fixedPerfAlreadyApplied = fixedPerfAppliedThisSession
                )
                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) {
                                "3/3 • Đọc thông số pin, RAM & bộ nhớ..."
                            } else {
                                "3/3 • Reading battery, RAM & storage health..."
                            },
                            completedSteps = 2
                        )
                    )
                }
                val diagnostics = engine.readDeviceDiagnostics()
                val currentSnapshots = snapshotManager.loadAll()
                val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)
                val caps = buildCapabilities(_uiState.value.device, inspection, diagnostics)
                val hogsUnrestricted = probeUnrestrictedHogs(inventory.allPackages)
                _uiState.update { state ->
                    rebuildAudit(
                        state.copy(
                            isBusy = false,
                            isAdbConnected = true,
                            adbConnectionPhase = AdbConnectionPhase.CONNECTED,
                            operationProgress = null,
                            adbStatusMessage = buildAdbStatusText(true, inventory.allPackages.size, state.language),
                            diagnostics = diagnostics,
                            deviceCapabilities = caps,
                            unrestrictedHogPackages = hogsUnrestricted,
                            snapshots = currentSnapshots,
                            frozenPackages = frozen,
                            restrictedPackages = restricted,
                            uninstalledUser0Packages = uninstalledU0,
                            selectedNotifPackages = mergedNotifSelected,
                            installedPackages = inventory.allPackages,
                            enabledPackages = inventory.enabledPackages,
                            disabledPackages = inventory.disabledPackages,
                            thirdPartyPackages = inventory.thirdPartyPackages,
                            prioritizedPackages = inspection.whitelistedPackages,
                            featureStatuses = inspection.featureStatuses,
                            tweakStatuses = inspection.tweakStatuses,
                            activeDnsHost = inspection.privateDnsHost,
                            activeAnimationScale = inspection.windowScale,
                            activeRefreshRateLabel = inspection.featureStatuses[FeatureId.REFRESH_RATE]?.detail.orEmpty(),
                            activeDensityLabel = inspection.featureStatuses[FeatureId.DISPLAY_DENSITY]?.detail.orEmpty()
                        )
                    )
                }
                appendLog(LogSeverity.INFO, "Đã đồng bộ trạng thái thiết bị (${inventory.allPackages.size} gói).")
            }
        }
    }

    fun setPreset(preset: OptimizationPreset) {
        _uiState.update {
            rebuildAudit(
                it.copy(
                    selectedPreset = preset,
                    deselectedRecommendationIds = emptySet(),
                    customSelectedRecommendationIds = emptySet()
                )
            )
        }
    }

    /**
     * 1-Tap Apply optimizations according to the selected preset (or Recommended by default)
     * with clear step-by-step % progress including final device verification.
     */
    fun applyAllRecommended(
        extraNotifPackages: List<String>,
        includeArt: Boolean = false
    ) {
        applyPreset(_uiState.value.selectedPreset, extraNotifPackages, includeArt)
    }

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
                val dev = snapshotState.device
                val driver = snapshotState.driver

                if (!snapshotState.isAdbConnected) {
                    _uiState.update {
                        it.copy(
                            activeError = AppErrorInfo(
                                title = if (lang == AppLanguage.VI) "Chưa kết nối ADB" else "ADB Disconnected",
                                message = if (lang == AppLanguage.VI) {
                                    "Vui lòng kết nối Gỡ lỗi không dây ở Bước 1 trước khi tối ưu."
                                } else {
                                    "Please connect Wireless ADB in Step 1 before optimizing."
                                },
                                suggestedAction = ErrorSuggestedAction.OPEN_PAIRING,
                                source = "ApplyAll"
                            )
                        )
                    }
                    return@withLock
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
                    return@withLock
                }

                val notifTargets = resolveNotificationTargets(
                    device = dev,
                    selectedNotifPackages = extraNotifPackages,
                    installedPackages = snapshotState.installedPackages,
                    thirdPartyPackages = snapshotState.thirdPartyPackages,
                    disabledPackages = snapshotState.disabledPackages + snapshotState.uninstalledUser0Packages
                )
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

                val driverDebloatTargets = if (driver != null && snapshotState.installedPackages.isNotEmpty()) {
                    driver.bloatware.filter { entry ->
                        entry.removal.equals("Recommended", ignoreCase = true) &&
                            entry.pkg in snapshotState.installedPackages &&
                            entry.pkg !in snapshotState.disabledPackages &&
                            entry.pkg !in snapshotState.uninstalledUser0Packages &&
                            entry.pkg !in snapshotState.frozenPackages
                    }
                } else {
                    emptyList()
                }
                val universalJunkTargets = if (driver != null && snapshotState.installedPackages.isNotEmpty()) {
                    val alreadyListed = driverDebloatTargets.map { it.pkg }.toSet()
                    SmartJunkCatalog.scanInstalledJunk(
                        installedPackages = snapshotState.installedPackages,
                        thirdPartyPackages = snapshotState.thirdPartyPackages,
                        disabledPackages = snapshotState.disabledPackages,
                        frozenPackages = snapshotState.frozenPackages,
                        uninstalledUser0Packages = snapshotState.uninstalledUser0Packages,
                        driver = driver
                    ).filter {
                        it.category == JunkCategory.SAFE_BLOAT && it.pkg !in alreadyListed
                    }.map {
                        BloatwareEntry(it.pkg, it.label, "Recommended", it.reasonVi)
                    }
                } else {
                    emptyList()
                }
                val debloatTargets = driverDebloatTargets + universalJunkTargets

            val hasUnwhitelistedNotif = notifTargets.any { it !in snapshotState.prioritizedPackages }
            val steps = buildList {
                if (engine.needsNotificationFix(dev, driver) &&
                    (snapshotState.featureStatuses[FeatureId.NOTIFICATIONS]?.phase != ApplyPhase.APPLIED ||
                        hasUnwhitelistedNotif)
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
                    .filter { tweak ->
                        when (preset) {
                            OptimizationPreset.RECOMMENDED -> tweak.recommendedDefault
                            OptimizationPreset.BATTERY -> tweak.recommendedDefault || tweak.category == "battery"
                            OptimizationPreset.SMOOTH -> tweak.recommendedDefault || tweak.category == "performance" || tweak.category == "display"
                        }
                    }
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
                if (preset == OptimizationPreset.BATTERY && dev.sdkInt >= 30 &&
                    snapshotState.featureStatuses[FeatureId.AGGRESSIVE_DOZE]?.phase != ApplyPhase.APPLIED
                ) {
                    add(
                        BatchStep(
                            featureId = FeatureId.AGGRESSIVE_DOZE,
                            labelVi = "Bật ngủ sâu Doze nhanh",
                            labelEn = "Enable fast Doze sleep",
                            detail = "5m Doze",
                            run = { engine.setAggressiveDoze(dev, driver, true) }
                        )
                    )
                }
                val smoothHz = snapshotState.deviceCapabilities.recommendedSmoothHz()
                if (preset == OptimizationPreset.SMOOTH &&
                    smoothHz != null &&
                    snapshotState.featureStatuses[FeatureId.REFRESH_RATE]?.phase != ApplyPhase.APPLIED
                ) {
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
                if ((preset == OptimizationPreset.BATTERY || preset == OptimizationPreset.SMOOTH) &&
                    snapshotState.featureStatuses[FeatureId.TRIM_CACHES]?.phase != ApplyPhase.APPLIED
                ) {
                    add(
                        BatchStep(
                            featureId = FeatureId.TRIM_CACHES,
                            labelVi = "Dọn sạch bộ nhớ đệm ứng dụng",
                            labelEn = "Trim system app caches",
                            detail = "Hoàn tất",
                            run = { engine.trimAllAppCaches(dev, driver) }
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
                return@withLock
            }

            val stepCount = steps.size
            val totalWithVerify = stepCount + 1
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
                            currentStepLabel = "${index + 1}/$stepCount • $stepLabel",
                            completedSteps = index,
                            totalSteps = totalWithVerify
                        )
                    )
                }

                val res = step.run()
                if (res.isSuccess) {
                    succeeded++
                    if (step.featureId == FeatureId.ART_DEXOPT) artAppliedThisSession = true
                    if (step.featureId == FeatureId.TRIM_CACHES) trimCachesAppliedThisSession = true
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

            // Final verification sync on device (stepCount / totalWithVerify)
            _uiState.update { state ->
                state.copy(
                    operationProgress = state.operationProgress?.copy(
                        currentStepLabel = if (lang == AppLanguage.VI) {
                            "Đang xác minh lại trạng thái trên thiết bị..."
                        } else {
                            "Verifying applied settings on device..."
                        },
                        completedSteps = stepCount
                    )
                )
            }
            val connectedNow = adb.isSessionConnected
            val refreshedInventory = if (connectedNow && ranDebloat) engine.queryPackageInventory() else null
            val inspection = if (connectedNow) {
                val cur = _uiState.value
                engine.inspectAppliedFeatures(
                    device = cur.device,
                    driver = cur.driver,
                    notificationTargets = lastNotificationTargets,
                    artAlreadyApplied = artAppliedThisSession,
                    bankingAlreadyApplied = bankingAppliedThisSession,
                    trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                    fixedPerfAlreadyApplied = fixedPerfAppliedThisSession
                )
            } else {
                null
            }
            val diagnostics = if (connectedNow) engine.readDeviceDiagnostics() else null
            val currentSnapshots = snapshotManager.loadAll()
            val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)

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
                    frozenPackages = frozen,
                    restrictedPackages = restricted,
                    uninstalledUser0Packages = uninstalledU0,
                    diagnostics = diagnostics ?: state.diagnostics,
                    prioritizedPackages = inspection?.whitelistedPackages ?: state.prioritizedPackages,
                    installedPackages = refreshedInventory?.allPackages ?: state.installedPackages,
                    enabledPackages = refreshedInventory?.enabledPackages ?: state.enabledPackages,
                    disabledPackages = refreshedInventory?.disabledPackages ?: state.disabledPackages,
                    thirdPartyPackages = refreshedInventory?.thirdPartyPackages ?: state.thirdPartyPackages,
                    featureStatuses = mergedMap,
                    tweakStatuses = mergedTweaks,
                    activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                    activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                    activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: state.activeRefreshRateLabel,
                    activeDensityLabel = inspection?.featureStatuses?.get(FeatureId.DISPLAY_DENSITY)?.detail ?: state.activeDensityLabel,
                    activeError = if (failures.isEmpty()) null else buildFriendlyError(
                        title = if (lang == AppLanguage.VI) {
                            "Một số mục chưa áp dụng được ($succeeded/$stepCount)"
                        } else {
                            "Some optimizations failed ($succeeded/$stepCount)"
                        },
                        rawDetail = failures.joinToString("\n"),
                        driver = state.driver,
                        lang = lang,
                        source = "ApplyAll"
                    ),
                    lastSuccessBanner = null
                )
                val finalPercent = finalState.appliedPercent
                rebuildAudit(
                    finalState.copy(
                        lastSuccessBanner = if (failures.isEmpty()) {
                            if (lang == AppLanguage.VI) {
                                "Đã áp dụng xong $succeeded/$stepCount mục ($finalPercent%)!"
                            } else {
                                "Applied $succeeded/$stepCount optimizations ($finalPercent%)!"
                            }
                        } else {
                            null
                        }
                    )
                )
            }
            }
        }
    }

    /**
     * Applies the user's personalized audit selections from HomeScreen (core tweaks, driver tweaks,
     * safe bloatware, optional heuristic freeze, battery hog restrictions, and cache trim).
     */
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
                if (!curState.isAdbConnected) {
                    _uiState.update {
                        it.copy(
                            activeError = AppErrorInfo(
                                title = if (lang == AppLanguage.VI) "Chưa kết nối ADB" else "ADB Disconnected",
                                message = if (lang == AppLanguage.VI) {
                                    "Vui lòng kết nối Gỡ lỗi không dây trước khi tối ưu."
                                } else {
                                    "Please connect Wireless ADB before optimizing."
                                },
                                suggestedAction = ErrorSuggestedAction.OPEN_PAIRING,
                                source = "ApplyAudit"
                            )
                        )
                    }
                    return@withLock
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
                    return@withLock
                }

                val notifTargets = resolveNotificationTargets(
                    device = dev,
                    selectedNotifPackages = extraNotifPackages,
                    installedPackages = curState.installedPackages,
                    thirdPartyPackages = curState.thirdPartyPackages,
                    disabledPackages = curState.disabledPackages + curState.uninstalledUser0Packages
                )
                lastNotificationTargets = notifTargets

                val todo = curState.effectiveSelectedRecommendations
                if (todo.isEmpty()) {
                    val msg = if (lang == AppLanguage.VI) {
                        "Tất cả mục bạn chọn đã hoàn tất 100%!"
                    } else {
                        "All selected optimizations are already applied!"
                    }
                    _uiState.update { it.copy(lastSuccessBanner = msg, activeError = null) }
                    return@withLock
                }

                val totalWithVerify = todo.size + 1
                var succeeded = 0
                val failures = mutableListOf<String>()
                var touchedPackages = false

                todo.forEachIndexed { idx, rec ->
                    val label = if (lang == AppLanguage.VI) rec.titleVi else rec.titleEn
                    _uiState.update {
                        it.copy(
                            isBusy = true,
                            activeError = null,
                            lastSuccessBanner = null,
                            operationProgress = OperationProgress(
                                title = if (lang == AppLanguage.VI) "Đang tối ưu theo đề xuất" else "Applying Smart Recommendations",
                                currentStepLabel = "${idx + 1}/${todo.size} • $label",
                                completedSteps = idx,
                                totalSteps = totalWithVerify
                            )
                        )
                    }
                    val res = when {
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
                        rec.featureId == FeatureId.REFRESH_RATE -> {
                            val hz = curState.deviceCapabilities.recommendedSmoothHz() ?: 120
                            engine.setRefreshRate(dev, driver, "$hz.0", "$hz.0")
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
                        rec.junkEntry != null && rec.isBatteryHog -> {
                            touchedPackages = true
                            engine.setAppStandbyRestriction(dev, driver, rec.junkEntry.pkg, true)
                        }
                        rec.junkEntry != null && rec.isFreezeJunk -> {
                            touchedPackages = true
                            engine.suspendPackageSafe(dev, driver, rec.junkEntry.pkg)
                        }
                        rec.junkEntry != null -> {
                            touchedPackages = true
                            engine.disableBloatwareSafe(dev, driver, rec.junkEntry)
                        }
                        else -> ShellResult(0, "")
                    }
                    if (res.isSuccess) {
                        succeeded++
                        if (rec.featureId == FeatureId.ART_DEXOPT) artAppliedThisSession = true
                        if (rec.featureId == FeatureId.TRIM_CACHES || rec.isTrimCache) trimCachesAppliedThisSession = true
                        appendLog(LogSeverity.SUCCESS, "[SmartApply OK] $label")
                    } else {
                        val reason = enrichSecurityExceptionHint(
                            res.error.ifBlank { res.output.ifBlank { "Lỗi ADB" } },
                            driver,
                            lang
                        )
                        failures += "$label: $reason"
                        appendLog(LogSeverity.ERROR, "[SmartApply LỖI] $label: $reason")
                    }
                }

                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "Đang xác minh lại thiết bị..." else "Verifying device state...",
                            completedSteps = todo.size
                        )
                    )
                }

                val connectedNow = adb.isSessionConnected
                val refreshedInventory = if (connectedNow && touchedPackages) engine.queryPackageInventory() else null
                val inspection = if (connectedNow) {
                    val nowSt = _uiState.value
                    engine.inspectAppliedFeatures(
                        device = nowSt.device,
                        driver = nowSt.driver,
                        notificationTargets = lastNotificationTargets,
                        artAlreadyApplied = artAppliedThisSession,
                        bankingAlreadyApplied = bankingAppliedThisSession,
                        trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                        fixedPerfAlreadyApplied = fixedPerfAppliedThisSession
                    )
                } else null
                val diagnostics = if (connectedNow) engine.readDeviceDiagnostics() else null
                val currentSnapshots = snapshotManager.loadAll()
                val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)
                val hogsUnrestricted = if (connectedNow && refreshedInventory != null) {
                    probeUnrestrictedHogs(refreshedInventory.allPackages)
                } else curState.unrestrictedHogPackages

                _uiState.update { state ->
                    val nextCaps = if (connectedNow) buildCapabilities(state.device, inspection, diagnostics) else state.deviceCapabilities
                    val updated = state.copy(
                        isBusy = false,
                        isAdbConnected = connectedNow,
                        adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                        operationProgress = null,
                        snapshots = currentSnapshots,
                        frozenPackages = frozen,
                        restrictedPackages = restricted,
                        uninstalledUser0Packages = uninstalledU0,
                        diagnostics = diagnostics ?: state.diagnostics,
                        deviceCapabilities = nextCaps,
                        unrestrictedHogPackages = hogsUnrestricted,
                        prioritizedPackages = inspection?.whitelistedPackages ?: state.prioritizedPackages,
                        installedPackages = refreshedInventory?.allPackages ?: state.installedPackages,
                        enabledPackages = refreshedInventory?.enabledPackages ?: state.enabledPackages,
                        disabledPackages = refreshedInventory?.disabledPackages ?: state.disabledPackages,
                        thirdPartyPackages = refreshedInventory?.thirdPartyPackages ?: state.thirdPartyPackages,
                        featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
                        tweakStatuses = inspection?.tweakStatuses ?: state.tweakStatuses,
                        activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                        activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                        activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: state.activeRefreshRateLabel,
                        activeDensityLabel = inspection?.featureStatuses?.get(FeatureId.DISPLAY_DENSITY)?.detail ?: state.activeDensityLabel,
                        activeError = if (failures.isEmpty()) null else buildFriendlyError(
                            title = if (lang == AppLanguage.VI) "Một số mục chưa áp dụng được ($succeeded/${todo.size})" else "Some items failed ($succeeded/${todo.size})",
                            rawDetail = failures.joinToString("\n"),
                            driver = state.driver,
                            lang = lang,
                            source = "ApplyAudit"
                        ),
                        lastSuccessBanner = if (failures.isEmpty()) {
                            if (lang == AppLanguage.VI) {
                                "Đã tối ưu hoàn tất $succeeded/${todo.size} mục!"
                            } else {
                                "Applied $succeeded/${todo.size} recommended items!"
                            }
                        } else null
                    )
                    rebuildAudit(updated)
                }
            }
        }
    }

    /**
     * 1-Tap safe batch debloat for all Recommended bloatware packages currently installed & active.
     */
    fun debloatAllRecommended() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val state = _uiState.value
                val lang = state.language
                val driver = state.driver ?: return@withLock
                val driverTargets = driver.bloatware.filter { entry ->
                    entry.removal.equals("Recommended", ignoreCase = true) &&
                        (state.installedPackages.isEmpty() || entry.pkg in state.installedPackages) &&
                        entry.pkg !in state.disabledPackages &&
                        entry.pkg !in state.uninstalledUser0Packages &&
                        entry.pkg !in state.frozenPackages
                }
                val universalTargets = if (state.installedPackages.isNotEmpty()) {
                    val existing = driverTargets.map { it.pkg }.toSet()
                    SmartJunkCatalog.scanInstalledJunk(
                        installedPackages = state.installedPackages,
                        thirdPartyPackages = state.thirdPartyPackages,
                        disabledPackages = state.disabledPackages,
                        frozenPackages = state.frozenPackages,
                        uninstalledUser0Packages = state.uninstalledUser0Packages,
                        driver = driver
                    ).filter { it.category == JunkCategory.SAFE_BLOAT && it.pkg !in existing }
                        .map { BloatwareEntry(it.pkg, it.label, "Recommended", it.reasonVi) }
                } else emptyList()
                val targets = driverTargets + universalTargets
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
                    return@withLock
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
                val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)

                _uiState.update { cur ->
                    rebuildAudit(
                        cur.copy(
                            isBusy = false,
                            isAdbConnected = connectedNow,
                            operationProgress = null,
                            snapshots = currentSnapshots,
                            frozenPackages = frozen,
                            restrictedPackages = restricted,
                            uninstalledUser0Packages = uninstalledU0,
                            installedPackages = inventory?.allPackages ?: cur.installedPackages,
                            enabledPackages = inventory?.enabledPackages ?: cur.enabledPackages,
                            disabledPackages = inventory?.disabledPackages ?: cur.disabledPackages,
                            thirdPartyPackages = inventory?.thirdPartyPackages ?: cur.thirdPartyPackages,
                            activeError = if (failures.isEmpty()) null else buildFriendlyError(
                                title = if (lang == AppLanguage.VI) {
                                    "Dọn rác hoàn tất một phần ($cleaned/$total)"
                                } else {
                                    "Partial clean completed ($cleaned/$total)"
                                },
                                rawDetail = failures.joinToString("\n"),
                                driver = cur.driver,
                                lang = lang,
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
                    )
                }
            }
        }
    }

    fun restrictAllBatteryHogs() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val state = _uiState.value
                val lang = state.language
                val hogs = state.auditReport?.batteryHogs ?: SmartJunkCatalog.scanBatteryHogs(
                    installedPackages = state.installedPackages,
                    disabledPackages = state.disabledPackages,
                    frozenPackages = state.frozenPackages,
                    restrictedPackages = state.restrictedPackages,
                    unrestrictedConfirmed = state.unrestrictedHogPackages
                )
                if (hogs.isEmpty()) return@withLock
                var restrictedCount = 0
                val failures = mutableListOf<String>()
                hogs.forEachIndexed { idx, hog ->
                    _uiState.update {
                        it.copy(
                            isBusy = true,
                            activeError = null,
                            lastSuccessBanner = null,
                            operationProgress = OperationProgress(
                                title = if (lang == AppLanguage.VI) "Hạn chế chạy nền" else "Restricting Background Hogs",
                                currentStepLabel = "${idx + 1}/${hogs.size} • ${hog.label}",
                                completedSteps = idx,
                                totalSteps = hogs.size
                            )
                        )
                    }
                    val res = engine.setAppStandbyRestriction(state.device, state.driver, hog.pkg, true)
                    if (res.isSuccess) {
                        restrictedCount++
                        appendLog(LogSeverity.SUCCESS, "[Hạn chế nền OK] ${hog.pkg}")
                    } else {
                        failures += "${hog.label}: ${res.error.ifBlank { res.output }}"
                    }
                }
                val currentSnapshots = snapshotManager.loadAll()
                val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)
                val nextUnrestricted = probeUnrestrictedHogs(_uiState.value.installedPackages)
                _uiState.update { cur ->
                    rebuildAudit(
                        cur.copy(
                            isBusy = false,
                            operationProgress = null,
                            snapshots = currentSnapshots,
                            frozenPackages = frozen,
                            restrictedPackages = restricted,
                            uninstalledUser0Packages = uninstalledU0,
                            unrestrictedHogPackages = nextUnrestricted,
                            activeError = if (failures.isEmpty()) null else buildFriendlyError(
                                title = if (lang == AppLanguage.VI) "Hạn chế một phần ($restrictedCount/${hogs.size})" else "Partial restrict ($restrictedCount/${hogs.size})",
                                rawDetail = failures.joinToString("\n"),
                                driver = cur.driver,
                                lang = lang,
                                source = "RestrictHogs"
                            ),
                            lastSuccessBanner = if (failures.isEmpty()) {
                                if (lang == AppLanguage.VI) "Đã hạn chế chạy nền $restrictedCount app tốn pin!" else "Restricted $restrictedCount background battery hogs!"
                            } else null
                        )
                    )
                }
            }
        }
    }

    fun fixNotifications(extraPackages: List<String>) {
        val cur = _uiState.value
        val targets = resolveNotificationTargets(
            device = cur.device,
            selectedNotifPackages = extraPackages,
            installedPackages = cur.installedPackages,
            thirdPartyPackages = cur.thirdPartyPackages,
            disabledPackages = cur.disabledPackages + cur.uninstalledUser0Packages
        )
        lastNotificationTargets = targets
        runFeatureAction(
            featureId = FeatureId.NOTIFICATIONS,
            label = "Chống trễ thông báo (${targets.size} app)",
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

    fun applyDriverTweak(tweak: DriverTweak) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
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
                            currentStepLabel = if (lang == AppLanguage.VI) "1/3 • Lưu điểm khôi phục..." else "1/3 • Saving snapshot...",
                            completedSteps = 0,
                            totalSteps = 3
                        ),
                        activeError = null,
                        lastSuccessBanner = null,
                        tweakStatuses = nextTweaks
                    )
                }

                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "2/3 • Đang áp dụng qua ADB..." else "2/3 • Applying via ADB...",
                            completedSteps = 1
                        )
                    )
                }
                val res = engine.applyDriverTweak(_uiState.value.device, _uiState.value.driver, tweak)
                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "3/3 • Xác minh trạng thái..." else "3/3 • Verifying state...",
                            completedSteps = 2
                        )
                    )
                }
                val connectedNow = adb.isSessionConnected
                val inspection = if (connectedNow) {
                    val nowState = _uiState.value
                    engine.inspectAppliedFeatures(
                        device = nowState.device,
                        driver = nowState.driver,
                        notificationTargets = lastNotificationTargets,
                        artAlreadyApplied = artAppliedThisSession,
                        bankingAlreadyApplied = bankingAppliedThisSession,
                        trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                        fixedPerfAlreadyApplied = fixedPerfAppliedThisSession
                    )
                } else {
                    null
                }
                val currentSnapshots = snapshotManager.loadAll()

                _uiState.update { state ->
                    val nextTweaks = (inspection?.tweakStatuses ?: state.tweakStatuses).toMutableMap()
                    val rawErr = res.error.ifBlank { res.output.ifBlank { "Lỗi thực thi lệnh ADB" } }
                    val reason = enrichSecurityExceptionHint(rawErr, state.driver, lang)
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
                    rebuildAudit(
                        state.copy(
                            isBusy = false,
                            operationProgress = null,
                            isAdbConnected = connectedNow,
                            adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                            snapshots = currentSnapshots,
                            featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
                            tweakStatuses = nextTweaks,
                            activeError = if (res.isSuccess) null else buildFriendlyError(
                                title = if (lang == AppLanguage.VI) "Không áp dụng được: $label" else "Failed: $label",
                                rawDetail = rawErr,
                                driver = state.driver,
                                lang = lang,
                                source = "TWEAK:${tweak.id}"
                            ),
                            lastSuccessBanner = if (res.isSuccess) {
                                if (lang == AppLanguage.VI) "Đã áp dụng: $label" else "Applied: $label"
                            } else null
                        )
                    )
                }
                if (res.isSuccess) {
                    appendLog(LogSeverity.SUCCESS, "[OK] $label")
                } else {
                    appendLog(LogSeverity.ERROR, "[LỖI] $label: ${res.error.ifBlank { res.output }}")
                }
            }
        }
    }

    fun revertDriverTweak(tweakId: String) {
        val snap = _uiState.value.snapshots.firstOrNull { it.type == "tweak_settings" && it.target == tweakId }
            ?: return
        rollback(snap)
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
        val labelHz = if (isReset) {
            "Mặc định"
        } else {
            "${peakHz.substringBefore('.')}Hz"
        }
        runFeatureAction(
            featureId = FeatureId.REFRESH_RATE,
            label = if (_uiState.value.language == AppLanguage.VI) {
                "Chỉnh tần số quét ($labelHz)"
            } else {
                "Set Refresh Rate ($labelHz)"
            },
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
                if (lang == AppLanguage.VI) "Đặt RAM Ảo (${sizeMb} MB)" else "Set Virtual RAM (${sizeMb} MB)"
            },
            successDetail = "${sizeMb} MB",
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

    fun restrictAppBackground(pkg: String, restricted: Boolean) {
        val name = vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(pkg)
        val lang = _uiState.value.language
        val label = if (restricted) {
            if (lang == AppLanguage.VI) "Hạn chế chạy nền: $name" else "Restrict background: $name"
        } else {
            if (lang == AppLanguage.VI) "Mở lại chạy nền: $name" else "Restore background: $name"
        }
        runPackageAction(label, refreshInventoryOnSuccess = false) {
            engine.setAppStandbyRestriction(_uiState.value.device, _uiState.value.driver, pkg, restricted)
        }
    }

    fun prioritizeAppNotifications(pkg: String) {
        val name = vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(pkg)
        val lang = _uiState.value.language
        val label = if (lang == AppLanguage.VI) "Ưu tiên thông báo: $name" else "Prioritize alerts: $name"
        runPackageAction(label, refreshInventoryOnSuccess = false) {
            engine.fixGmsNotifications(_uiState.value.device, _uiState.value.driver, listOf(pkg))
        }
    }

    fun grantRestrictedSettings(pkg: String) {
        val name = vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(pkg)
        val lang = _uiState.value.language
        val label = if (lang == AppLanguage.VI) "Mở quyền cài đặt hạn chế: $name" else "Allow restricted settings: $name"
        runPackageAction(label, refreshInventoryOnSuccess = false) {
            engine.grantRestrictedSettings(_uiState.value.device, _uiState.value.driver, pkg)
        }
    }

    fun reEnablePackage(pkg: String) {
        val existingSnap = _uiState.value.snapshots.firstOrNull {
            (it.type == "package_disable" || it.type == "package_uninstall_user0") && it.target == pkg
        }
        if (existingSnap != null) {
            rollback(existingSnap)
        } else {
            val name = vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(pkg)
            runPackageAction("Bật lại $name", refreshInventoryOnSuccess = true) {
                engine.rollback(SnapshotEntry("enable_$pkg", "package_disable", pkg, "enabled", 0L))
            }
        }
    }

    fun unfreezePackage(pkg: String) {
        val existingSnap = _uiState.value.snapshots.firstOrNull { it.type == "package_suspend" && it.target == pkg }
        if (existingSnap != null) {
            rollback(existingSnap)
        } else {
            val name = vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(pkg)
            runPackageAction("Gỡ đóng băng $name", refreshInventoryOnSuccess = true) {
                engine.rollback(SnapshotEntry("unsuspend_$pkg", "package_suspend", pkg, "unsuspended", 0L))
            }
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
                if (!state.isAdbConnected) {
                    _uiState.update {
                        it.copy(
                            activeError = AppErrorInfo(
                                title = if (lang == AppLanguage.VI) "Chưa kết nối ADB" else "ADB Disconnected",
                                message = if (lang == AppLanguage.VI) {
                                    "Vui lòng kết nối ADB trước khi khôi phục thay đổi."
                                } else {
                                    "Please connect Wireless ADB before restoring."
                                },
                                suggestedAction = ErrorSuggestedAction.OPEN_PAIRING,
                                source = "RollbackAll"
                            )
                        )
                    }
                    return@withLock
                }

                val total = targets.size + 1
                var restored = 0
                val failures = mutableListOf<String>()

                targets.forEachIndexed { idx, snap ->
                    val itemName = vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(snap.target)
                    _uiState.update {
                        it.copy(
                            isBusy = true,
                            activeError = null,
                            lastSuccessBanner = null,
                            operationProgress = OperationProgress(
                                title = if (lang == AppLanguage.VI) "Đang khôi phục tất cả" else "Restoring All Changes",
                                currentStepLabel = "${idx + 1}/${targets.size} • $itemName",
                                completedSteps = idx,
                                totalSteps = total
                            )
                        )
                    }
                    val res = engine.rollback(snap)
                    if (res.isSuccess) {
                        restored++
                        if (snap.type == "power_fixed_perf") {
                            fixedPerfAppliedThisSession = false
                        }
                        appendLog(LogSeverity.SUCCESS, "[Khôi phục OK] ${snap.target}")
                    } else {
                        val err = res.error.ifBlank { res.output.ifBlank { "Lỗi" } }
                        failures += "${snap.target}: $err"
                        appendLog(LogSeverity.ERROR, "[Khôi phục LỖI] ${snap.target}: $err")
                    }
                }

                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "Đang đồng bộ lại thiết bị..." else "Syncing device...",
                            completedSteps = targets.size
                        )
                    )
                }
                val connectedNow = adb.isSessionConnected
                val inventory = if (connectedNow) engine.queryPackageInventory() else null
                val inspection = if (connectedNow) {
                    val cur = _uiState.value
                    engine.inspectAppliedFeatures(
                        device = cur.device,
                        driver = cur.driver,
                        notificationTargets = lastNotificationTargets,
                        artAlreadyApplied = artAppliedThisSession,
                        bankingAlreadyApplied = bankingAppliedThisSession,
                        trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                        fixedPerfAlreadyApplied = fixedPerfAppliedThisSession
                    )
                } else {
                    null
                }
                val diagnostics = if (connectedNow) engine.readDeviceDiagnostics() else null
                val remainingSnaps = snapshotManager.loadAll()
                val (frozen, restricted, uninstalledU0) = extractSnapshotSets(remainingSnaps)

                _uiState.update { cur ->
                    rebuildAudit(
                        cur.copy(
                            isBusy = false,
                            operationProgress = null,
                            isAdbConnected = connectedNow,
                            snapshots = remainingSnaps,
                            frozenPackages = frozen,
                            restrictedPackages = restricted,
                            uninstalledUser0Packages = uninstalledU0,
                            prioritizedPackages = inspection?.whitelistedPackages ?: cur.prioritizedPackages,
                            diagnostics = diagnostics ?: cur.diagnostics,
                            installedPackages = inventory?.allPackages ?: cur.installedPackages,
                            enabledPackages = inventory?.enabledPackages ?: cur.enabledPackages,
                            disabledPackages = inventory?.disabledPackages ?: cur.disabledPackages,
                            thirdPartyPackages = inventory?.thirdPartyPackages ?: cur.thirdPartyPackages,
                            featureStatuses = inspection?.featureStatuses ?: cur.featureStatuses,
                            tweakStatuses = inspection?.tweakStatuses ?: cur.tweakStatuses,
                            activeDnsHost = inspection?.privateDnsHost ?: cur.activeDnsHost,
                            activeAnimationScale = inspection?.windowScale ?: cur.activeAnimationScale,
                            activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: cur.activeRefreshRateLabel,
                            activeDensityLabel = inspection?.featureStatuses?.get(FeatureId.DISPLAY_DENSITY)?.detail ?: cur.activeDensityLabel,
                            activeError = if (failures.isEmpty()) null else buildFriendlyError(
                                title = if (lang == AppLanguage.VI) {
                                    "Khôi phục hoàn tất một phần ($restored/${targets.size})"
                                } else {
                                    "Partial restore ($restored/${targets.size})"
                                },
                                rawDetail = failures.joinToString("\n"),
                                driver = cur.driver,
                                lang = lang,
                                source = "RollbackAll"
                            ),
                            lastSuccessBanner = if (failures.isEmpty()) {
                                if (lang == AppLanguage.VI) {
                                    "Đã khôi phục sạch sẽ $restored/${targets.size} thay đổi!"
                                } else {
                                    "Restored $restored/${targets.size} changes!"
                                }
                            } else null
                        )
                    )
                }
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
                autoConnectAttemptedThisResume = true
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
        val shouldRefresh = entry.type == "package_disable" ||
            entry.type == "package_uninstall_user0" ||
            entry.type == "package_suspend"
        runPackageAction("Khôi phục ${entry.target}", refreshInventoryOnSuccess = shouldRefresh) {
            val res = engine.rollback(entry)
            if (res.isSuccess && entry.type == "power_fixed_perf") {
                fixedPerfAppliedThisSession = false
            }
            res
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
                            "Xung đột chữ ký APK ${release.versionTag}: bản đang cài (${result.installedCertSha256?.take(12) ?: "?"}) khác bản mới (${result.downloadedCertSha256?.take(12) ?: "?"}). Cần gỡ bản cũ trước khi cài."
                        )
                    } else {
                        appendLog(
                            LogSeverity.SUCCESS,
                            "Đã tải APK ${release.versionTag} (SHA-256 verified=${result.sha256Verified})."
                        )
                    }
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

    fun saveAppGroup(name: String, context: AppGroupContext, packages: List<String>) {
        val cleanName = name.trim()
        val validPkgs = packages.map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
            .distinct()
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
        val matched = existing.firstOrNull {
            it.name.equals(cleanName, ignoreCase = true) && it.context == context
        }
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
        val lang = _uiState.value.language
        val validPkgs = group.packages.map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
            .distinct()
        if (validPkgs.isEmpty()) return

        when (group.context) {
            AppGroupContext.NOTIFY_KEEP_ALIVE -> {
                val mergedNotif = (_uiState.value.selectedNotifPackages + validPkgs).toSet()
                prefs.edit().putStringSet(KEY_NOTIF_PACKAGES, mergedNotif).apply()
                _uiState.update { it.copy(selectedNotifPackages = mergedNotif) }
                if (_uiState.value.isAdbConnected) {
                    fixNotifications(validPkgs)
                } else {
                    _uiState.update {
                        it.copy(
                            lastSuccessBanner = if (lang == AppLanguage.VI) {
                                "Đã nạp danh sách \"${group.name}\" (${validPkgs.size} app)."
                            } else {
                                "Loaded list \"${group.name}\" (${validPkgs.size} apps)."
                            }
                        )
                    }
                }
            }
            AppGroupContext.BATTERY_RESTRICT -> {
                if (_uiState.value.isBusy) return
                viewModelScope.launch {
                    operationMutex.withLock {
                        val state = _uiState.value
                        if (!state.isAdbConnected) {
                            _uiState.update {
                                it.copy(
                                    activeError = AppErrorInfo(
                                        title = if (lang == AppLanguage.VI) "Chưa kết nối ADB" else "ADB Disconnected",
                                        message = if (lang == AppLanguage.VI) {
                                            "Vui lòng kết nối ADB trước khi hạn chế chạy nền."
                                        } else {
                                            "Connect Wireless ADB before restricting background apps."
                                        },
                                        suggestedAction = ErrorSuggestedAction.OPEN_PAIRING,
                                        source = "AppGroups"
                                    )
                                )
                            }
                            return@withLock
                        }
                        val targets = if (state.installedPackages.isNotEmpty()) {
                            validPkgs.filter { it in state.installedPackages }
                        } else {
                            validPkgs
                        }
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
                        var okCount = 0
                        val failures = mutableListOf<String>()
                        targets.forEachIndexed { idx, pkg ->
                            _uiState.update {
                                it.copy(
                                    isBusy = true,
                                    activeError = null,
                                    lastSuccessBanner = null,
                                    operationProgress = OperationProgress(
                                        title = if (lang == AppLanguage.VI) "Áp dụng nhóm: ${group.name}" else "Applying list: ${group.name}",
                                        currentStepLabel = "${idx + 1}/${targets.size} • $pkg",
                                        completedSteps = idx,
                                        totalSteps = targets.size
                                    )
                                )
                            }
                            val res = engine.setAppStandbyRestriction(state.device, state.driver, pkg, true)
                            if (res.isSuccess) {
                                okCount++
                            } else {
                                failures += "$pkg: ${res.error.ifBlank { res.output }}"
                            }
                        }
                        val snaps = snapshotManager.loadAll()
                        val (frozen, restricted, uninstalledU0) = extractSnapshotSets(snaps)
                        _uiState.update { cur ->
                            cur.copy(
                                isBusy = false,
                                operationProgress = null,
                                snapshots = snaps,
                                frozenPackages = frozen,
                                restrictedPackages = restricted,
                                uninstalledUser0Packages = uninstalledU0,
                                activeError = if (failures.isEmpty()) null else buildFriendlyError(
                                    title = if (lang == AppLanguage.VI) "Hạn chế một phần ($okCount/${targets.size})" else "Partial restrict ($okCount/${targets.size})",
                                    rawDetail = failures.joinToString("\n"),
                                    driver = cur.driver,
                                    lang = lang,
                                    source = "AppGroups"
                                ),
                                lastSuccessBanner = if (failures.isEmpty()) {
                                    if (lang == AppLanguage.VI) {
                                        "Đã hạn chế chạy nền $okCount/${targets.size} app từ \"${group.name}\"."
                                    } else {
                                        "Restricted $okCount/${targets.size} apps from \"${group.name}\"."
                                    }
                                } else null
                            )
                        }
                    }
                }
            }
        }
    }

    fun restoreAllManagedApps() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val state = _uiState.value
                val lang = state.language
                if (!state.isAdbConnected) {
                    _uiState.update {
                        it.copy(
                            activeError = AppErrorInfo(
                                title = if (lang == AppLanguage.VI) "Chưa kết nối ADB" else "ADB Disconnected",
                                message = if (lang == AppLanguage.VI) {
                                    "Vui lòng kết nối ADB trước khi khôi phục ứng dụng."
                                } else {
                                    "Please connect Wireless ADB before restoring apps."
                                },
                                suggestedAction = ErrorSuggestedAction.OPEN_PAIRING,
                                source = "RestoreApps"
                            )
                        )
                    }
                    return@withLock
                }

                val appSnapTypes = setOf("package_disable", "package_uninstall_user0", "package_suspend", "app_standby")
                val snapEntries = state.snapshots.filter { it.type in appSnapTypes }.toMutableList()
                val coveredTargets = snapEntries.map { it.type to it.target }.toMutableSet()

                state.uninstalledUser0Packages.forEach { pkg ->
                    if (("package_uninstall_user0" to pkg) !in coveredTargets) {
                        snapEntries += SnapshotEntry("uninstall_u0_$pkg", "package_uninstall_user0", pkg, "installed", 0L)
                        coveredTargets += ("package_uninstall_user0" to pkg)
                    }
                }
                state.disabledPackages.forEach { pkg ->
                    if (("package_disable" to pkg) !in coveredTargets && pkg !in state.uninstalledUser0Packages) {
                        snapEntries += SnapshotEntry("disable_$pkg", "package_disable", pkg, "enabled", 0L)
                        coveredTargets += ("package_disable" to pkg)
                    }
                }
                state.frozenPackages.forEach { pkg ->
                    if (("package_suspend" to pkg) !in coveredTargets) {
                        snapEntries += SnapshotEntry("suspend_$pkg", "package_suspend", pkg, "unsuspended", 0L)
                        coveredTargets += ("package_suspend" to pkg)
                    }
                }
                state.restrictedPackages.forEach { pkg ->
                    if (("app_standby" to pkg) !in coveredTargets) {
                        snapEntries += SnapshotEntry("standby_$pkg", "app_standby", pkg, "active", 0L)
                        coveredTargets += ("app_standby" to pkg)
                    }
                }

                if (snapEntries.isEmpty()) return@withLock

                var restored = 0
                val failures = mutableListOf<String>()
                snapEntries.forEachIndexed { idx, entry ->
                    val display = vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(entry.target)
                    _uiState.update {
                        it.copy(
                            isBusy = true,
                            activeError = null,
                            lastSuccessBanner = null,
                            operationProgress = OperationProgress(
                                title = if (lang == AppLanguage.VI) "Đang khôi phục ứng dụng" else "Restoring Managed Apps",
                                currentStepLabel = "${idx + 1}/${snapEntries.size} • $display",
                                completedSteps = idx,
                                totalSteps = snapEntries.size + 1
                            )
                        )
                    }
                    val res = engine.rollback(entry)
                    if (res.isSuccess) {
                        restored++
                        appendLog(LogSeverity.SUCCESS, "[Khôi phục App OK] ${entry.target}")
                    } else {
                        val err = res.error.ifBlank { res.output.ifBlank { "Lỗi" } }
                        failures += "${entry.target}: $err"
                        appendLog(LogSeverity.ERROR, "[Khôi phục App LỖI] ${entry.target}: $err")
                    }
                }

                val connectedNow = adb.isSessionConnected
                val inventory = if (connectedNow) engine.queryPackageInventory() else null
                val remainingSnaps = snapshotManager.loadAll()
                val (frozen, restricted, uninstalledU0) = extractSnapshotSets(remainingSnaps)

                _uiState.update { cur ->
                    rebuildAudit(
                        cur.copy(
                            isBusy = false,
                            operationProgress = null,
                            isAdbConnected = connectedNow,
                            snapshots = remainingSnaps,
                            frozenPackages = frozen,
                            restrictedPackages = restricted,
                            uninstalledUser0Packages = uninstalledU0,
                            installedPackages = inventory?.allPackages ?: cur.installedPackages,
                            enabledPackages = inventory?.enabledPackages ?: cur.enabledPackages,
                            disabledPackages = inventory?.disabledPackages ?: cur.disabledPackages,
                            thirdPartyPackages = inventory?.thirdPartyPackages ?: cur.thirdPartyPackages,
                            activeError = if (failures.isEmpty()) null else buildFriendlyError(
                                title = if (lang == AppLanguage.VI) {
                                    "Khôi phục app một phần ($restored/${snapEntries.size})"
                                } else {
                                    "Partial app restore ($restored/${snapEntries.size})"
                                },
                                rawDetail = failures.joinToString("\n"),
                                driver = cur.driver,
                                lang = lang,
                                source = "RestoreApps"
                            ),
                            lastSuccessBanner = if (failures.isEmpty()) {
                                if (lang == AppLanguage.VI) {
                                    "Đã khôi phục nhanh $restored/${snapEntries.size} ứng dụng!"
                                } else {
                                    "Quickly restored $restored/${snapEntries.size} apps!"
                                }
                            } else null
                        )
                    )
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
        val state = _uiState.value
        val lang = state.language
        when (val parsed = ConfigProfileManager.parseAndValidate(jsonText, state.device, state.driver)) {
            is ProfileParseResult.Invalid -> {
                _uiState.update {
                    it.copy(
                        activeError = AppErrorInfo(
                            title = if (lang == AppLanguage.VI) "Cấu hình JSON không hợp lệ" else "Invalid JSON Profile",
                            message = parsed.reason,
                            source = "ConfigProfile"
                        )
                    )
                }
                appendLog(LogSeverity.ERROR, "[Import JSON] ${parsed.reason}")
                return
            }
            is ProfileParseResult.Valid -> {
                val profile = parsed.profile
                val preset = OptimizationPreset.entries.firstOrNull {
                    it.name.equals(profile.selectedPreset, ignoreCase = true)
                } ?: state.selectedPreset

                val nextNotif = if (profile.notificationPackages.isNotEmpty()) {
                    profile.notificationPackages.toSet()
                } else {
                    state.selectedNotifPackages
                }
                val mergedGroups = buildList {
                    addAll(profile.savedAppGroups)
                    state.savedAppGroups.forEach { existing ->
                        if (none { it.id == existing.id || (it.name.equals(existing.name, true) && it.context == existing.context) }) {
                            add(existing)
                        }
                    }
                }.take(24)

                prefs.edit()
                    .putBoolean(KEY_INCLUDE_ART, profile.includeArtInOneTap)
                    .putStringSet(KEY_NOTIF_PACKAGES, nextNotif)
                    .apply()
                persistSavedAppGroups(mergedGroups)

                _uiState.update {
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
                            lastSuccessBanner = if (lang == AppLanguage.VI) {
                                "Đã nhập preset & nhóm app từ \"${profile.profileName}\"."
                            } else {
                                "Imported presets & app lists from \"${profile.profileName}\"."
                            }
                        )
                    }
                    return
                }

                viewModelScope.launch {
                    operationMutex.withLock {
                        val cur = _uiState.value
                        val dev = cur.device
                        val drv = cur.driver
                        val actions = mutableListOf<Pair<String, suspend () -> ShellResult>>()

                        if (profile.privateDnsHost.isNotBlank()) {
                            actions += "Private DNS (${profile.privateDnsHost})" to { engine.setPrivateDns(dev, drv, profile.privateDnsHost) }
                        }
                        if (profile.animationScale.isNotBlank()) {
                            actions += "Animation (${profile.animationScale}x)" to { engine.setAnimationScale(dev, drv, profile.animationScale) }
                        }
                        if (profile.refreshRatePeakHz.isNotBlank()) {
                            actions += "Refresh Rate (${profile.refreshRatePeakHz}Hz)" to { engine.setRefreshRate(dev, drv, profile.refreshRateMinHz, profile.refreshRatePeakHz) }
                        }
                        profile.disableWindowBlurs?.let { disableBlur ->
                            if (dev.sdkInt >= 31) {
                                actions += "Window Blurs" to { engine.setWindowBlursDisabled(dev, drv, disableBlur) }
                            }
                        }
                        profile.aggressiveDoze?.let { doze ->
                            if (dev.sdkInt >= 30) {
                                actions += "Aggressive Doze" to { engine.setAggressiveDoze(dev, drv, doze) }
                            }
                        }
                        if (profile.ramExpandSize.isNotBlank()) {
                            actions += "RAM Plus (${profile.ramExpandSize})" to { engine.setRamExpandSize(dev, drv, profile.ramExpandSize) }
                        }
                        if (profile.captivePortalMode.isNotBlank()) {
                            actions += "Captive Portal (${profile.captivePortalMode})" to { engine.setCaptivePortalMode(dev, drv, profile.captivePortalMode) }
                        }
                        if (profile.forceLocaleVi && drv?.supportsLocaleForce == true) {
                            actions += "Locale vi-VN" to { engine.forceLocaleVi(dev, drv) }
                        }
                        if (drv != null) {
                            val tweakById = drv.tweaks.associateBy { it.id }
                            profile.appliedDriverTweakIds.forEach { tid ->
                                val tw = tweakById[tid]
                                if (tw != null && dev.sdkInt >= tw.minSdk) {
                                    actions += "Tweak ${tw.id}" to { engine.applyDriverTweak(dev, drv, tw) }
                                }
                            }
                        }
                        if (profile.notificationPackages.isNotEmpty() && engine.needsNotificationFix(dev, drv)) {
                            lastNotificationTargets = profile.notificationPackages
                            actions += "Notification Fix" to { engine.fixGmsNotifications(dev, drv, profile.notificationPackages) }
                        }
                        if (drv != null) {
                            val recBloatMap = drv.bloatware
                                .filter { it.removal.equals("Recommended", ignoreCase = true) }
                                .associateBy { it.pkg }
                            profile.disabledPackages.forEach { pkg ->
                                val entry = recBloatMap[pkg]
                                if (entry != null && (cur.installedPackages.isEmpty() || pkg in cur.installedPackages)) {
                                    actions += "Disable $pkg" to { engine.disableBloatwareSafe(dev, drv, entry) }
                                }
                            }
                            profile.frozenPackages.forEach { pkg ->
                                if (cur.installedPackages.isEmpty() || pkg in cur.installedPackages) {
                                    actions += "Freeze $pkg" to { engine.suspendPackageSafe(dev, drv, pkg) }
                                }
                            }
                            profile.restrictedPackages.forEach { pkg ->
                                if (cur.installedPackages.isEmpty() || pkg in cur.installedPackages) {
                                    actions += "Restrict $pkg" to { engine.setAppStandbyRestriction(dev, drv, pkg, true) }
                                }
                            }
                        }

                        var ok = 0
                        val failures = mutableListOf<String>()
                        val totalSteps = actions.size + 1
                        actions.forEachIndexed { idx, (stepName, block) ->
                            _uiState.update {
                                it.copy(
                                    isBusy = true,
                                    activeError = null,
                                    lastSuccessBanner = null,
                                    operationProgress = OperationProgress(
                                        title = if (lang == AppLanguage.VI) "Áp dụng cấu hình: ${profile.profileName}" else "Applying profile: ${profile.profileName}",
                                        currentStepLabel = "${idx + 1}/${actions.size} • $stepName",
                                        completedSteps = idx,
                                        totalSteps = totalSteps
                                    )
                                )
                            }
                            val res = block()
                            if (res.isSuccess) {
                                ok++
                            } else {
                                failures += "$stepName: ${res.error.ifBlank { res.output }}"
                            }
                        }

                        val connectedNow = adb.isSessionConnected
                        val inventory = if (connectedNow) engine.queryPackageInventory() else null
                        val inspection = if (connectedNow) {
                            engine.inspectAppliedFeatures(
                                device = dev,
                                driver = drv,
                                notificationTargets = lastNotificationTargets,
                                artAlreadyApplied = artAppliedThisSession,
                                bankingAlreadyApplied = bankingAppliedThisSession,
                                trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                                fixedPerfAlreadyApplied = fixedPerfAppliedThisSession
                            )
                        } else null
                        val diagnostics = if (connectedNow) engine.readDeviceDiagnostics() else null
                        val currentSnapshots = snapshotManager.loadAll()
                        val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)

                        _uiState.update { st ->
                            rebuildAudit(
                                st.copy(
                                    isBusy = false,
                                    operationProgress = null,
                                    isAdbConnected = connectedNow,
                                    snapshots = currentSnapshots,
                                    frozenPackages = frozen,
                                    restrictedPackages = restricted,
                                    uninstalledUser0Packages = uninstalledU0,
                                    diagnostics = diagnostics ?: st.diagnostics,
                                    prioritizedPackages = inspection?.whitelistedPackages ?: st.prioritizedPackages,
                                    installedPackages = inventory?.allPackages ?: st.installedPackages,
                                    enabledPackages = inventory?.enabledPackages ?: st.enabledPackages,
                                    disabledPackages = inventory?.disabledPackages ?: st.disabledPackages,
                                    thirdPartyPackages = inventory?.thirdPartyPackages ?: st.thirdPartyPackages,
                                    featureStatuses = inspection?.featureStatuses ?: st.featureStatuses,
                                    tweakStatuses = inspection?.tweakStatuses ?: st.tweakStatuses,
                                    activeDnsHost = inspection?.privateDnsHost ?: st.activeDnsHost,
                                    activeAnimationScale = inspection?.windowScale ?: st.activeAnimationScale,
                                    activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: st.activeRefreshRateLabel,
                                    activeDensityLabel = inspection?.featureStatuses?.get(FeatureId.DISPLAY_DENSITY)?.detail ?: st.activeDensityLabel,
                                    activeError = if (failures.isEmpty()) null else buildFriendlyError(
                                        title = if (lang == AppLanguage.VI) "Áp dụng cấu hình một phần ($ok/${actions.size})" else "Partial profile apply ($ok/${actions.size})",
                                        rawDetail = failures.joinToString("\n"),
                                        driver = st.driver,
                                        lang = lang,
                                        source = "ConfigProfile"
                                    ),
                                    lastSuccessBanner = if (failures.isEmpty()) {
                                        if (lang == AppLanguage.VI) {
                                            "Đã áp dụng cấu hình \"${profile.profileName}\" ($ok/${actions.size} mục)!"
                                        } else {
                                            "Applied profile \"${profile.profileName}\" ($ok/${actions.size} items)!"
                                        }
                                    } else null
                                )
                            )
                        }
                        appendLog(LogSeverity.SUCCESS, "[Import JSON] Hoàn tất áp dụng \"${profile.profileName}\" ($ok/${actions.size}).")
                    }
                }
            }
        }
    }

    private fun runFeatureAction(
        featureId: FeatureId,
        label: String,
        successDetail: String,
        targetPhaseOnSuccess: ApplyPhase = ApplyPhase.APPLIED,
        onSuccessMark: (() -> Unit)? = null,
        block: suspend () -> ShellResult
    ) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val lang = _uiState.value.language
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
                            currentStepLabel = if (lang == AppLanguage.VI) "1/3 • Lưu điểm khôi phục..." else "1/3 • Saving snapshot...",
                            completedSteps = 0,
                            totalSteps = 3
                        ),
                        activeError = null,
                        lastSuccessBanner = null,
                        featureStatuses = updatedMap
                    )
                }
                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "2/3 • Đang thực thi qua ADB..." else "2/3 • Executing via ADB...",
                            completedSteps = 1
                        )
                    )
                }
                val res = block()
                if (res.isSuccess) {
                    onSuccessMark?.invoke()
                }
                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "3/3 • Xác minh trạng thái..." else "3/3 • Verifying device state...",
                            completedSteps = 2
                        )
                    )
                }
                val connectedNow = adb.isSessionConnected
                val inspection = if (connectedNow) {
                    val cur = _uiState.value
                    engine.inspectAppliedFeatures(
                        device = cur.device,
                        driver = cur.driver,
                        notificationTargets = lastNotificationTargets,
                        artAlreadyApplied = artAppliedThisSession,
                        bankingAlreadyApplied = bankingAppliedThisSession,
                        trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                        fixedPerfAlreadyApplied = fixedPerfAppliedThisSession
                    )
                } else {
                    null
                }
                val diagnostics = if (connectedNow) engine.readDeviceDiagnostics() else null
                val currentSnapshots = snapshotManager.loadAll()
                val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)

                _uiState.update { state ->
                    val nextMap = (inspection?.featureStatuses ?: state.featureStatuses).toMutableMap()
                    if (res.isSuccess) {
                        val inspectedEntry = nextMap[featureId]
                        if (targetPhaseOnSuccess == ApplyPhase.NOT_APPLIED) {
                            val resolvedPhase = if (inspectedEntry?.phase == ApplyPhase.UNAVAILABLE) {
                                ApplyPhase.UNAVAILABLE
                            } else {
                                ApplyPhase.NOT_APPLIED
                            }
                            nextMap[featureId] = FeatureStatus(
                                phase = resolvedPhase,
                                detail = inspectedEntry?.detail?.takeIf { it.isNotBlank() } ?: successDetail,
                                verifiedFromDevice = inspectedEntry?.verifiedFromDevice == true,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        } else {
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
                        }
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
                    rebuildAudit(
                        state.copy(
                            isBusy = false,
                            operationProgress = null,
                            isAdbConnected = connectedNow,
                            adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                            snapshots = currentSnapshots,
                            diagnostics = diagnostics ?: state.diagnostics,
                            deviceCapabilities = if (connectedNow) buildCapabilities(state.device, inspection, diagnostics) else state.deviceCapabilities,
                            frozenPackages = frozen,
                            restrictedPackages = restricted,
                            uninstalledUser0Packages = uninstalledU0,
                            prioritizedPackages = inspection?.whitelistedPackages ?: state.prioritizedPackages,
                            featureStatuses = nextMap,
                            activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                            activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                            activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: state.activeRefreshRateLabel,
                            activeDensityLabel = inspection?.featureStatuses?.get(FeatureId.DISPLAY_DENSITY)?.detail ?: state.activeDensityLabel,
                            tweakStatuses = inspection?.tweakStatuses ?: state.tweakStatuses,
                            activeError = if (res.isSuccess) null else buildFriendlyError(
                                title = if (state.language == AppLanguage.VI) "Không áp dụng được: $label" else "Failed: $label",
                                rawDetail = errMsg,
                                driver = state.driver,
                                lang = state.language,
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
                    )
                }
                if (res.isSuccess) {
                    appendLog(LogSeverity.SUCCESS, "[OK] $label")
                } else {
                    appendLog(LogSeverity.ERROR, "[LỖI] $label: ${res.error.ifBlank { res.output }}")
                }
            }
        }
    }

    private fun runPackageAction(
        label: String,
        refreshInventoryOnSuccess: Boolean = false,
        block: suspend () -> ShellResult
    ) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            operationMutex.withLock {
                val lang = _uiState.value.language
                _uiState.update {
                    it.copy(
                        isBusy = true,
                        operationProgress = OperationProgress(
                            title = label,
                            currentStepLabel = if (lang == AppLanguage.VI) "1/3 • Lưu điểm khôi phục..." else "1/3 • Saving snapshot...",
                            completedSteps = 0,
                            totalSteps = 3
                        ),
                        activeError = null,
                        lastSuccessBanner = null
                    )
                }
                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "2/3 • Đang áp dụng qua ADB..." else "2/3 • Applying via ADB...",
                            completedSteps = 1
                        )
                    )
                }
                val res = block()
                _uiState.update {
                    it.copy(
                        operationProgress = it.operationProgress?.copy(
                            currentStepLabel = if (lang == AppLanguage.VI) "3/3 • Đồng bộ danh sách gói..." else "3/3 • Refreshing app state...",
                            completedSteps = 2
                        )
                    )
                }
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
                        bankingAlreadyApplied = bankingAppliedThisSession,
                        trimCachesAlreadyApplied = trimCachesAppliedThisSession,
                        fixedPerfAlreadyApplied = fixedPerfAppliedThisSession
                    )
                } else {
                    null
                }
                val currentSnapshots = snapshotManager.loadAll()
                val (frozen, restricted, uninstalledU0) = extractSnapshotSets(currentSnapshots)
                val errMsg = res.error.ifBlank { res.output.ifBlank { "Không thể thực thi thao tác." } }

                _uiState.update { state ->
                    rebuildAudit(
                        state.copy(
                            isBusy = false,
                            operationProgress = null,
                            isAdbConnected = connectedNow,
                            adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                            snapshots = currentSnapshots,
                            frozenPackages = frozen,
                            restrictedPackages = restricted,
                            uninstalledUser0Packages = uninstalledU0,
                            prioritizedPackages = inspection?.whitelistedPackages ?: state.prioritizedPackages,
                            installedPackages = refreshedInventory?.allPackages ?: state.installedPackages,
                            enabledPackages = refreshedInventory?.enabledPackages ?: state.enabledPackages,
                            disabledPackages = refreshedInventory?.disabledPackages ?: state.disabledPackages,
                            thirdPartyPackages = refreshedInventory?.thirdPartyPackages ?: state.thirdPartyPackages,
                            featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
                            tweakStatuses = inspection?.tweakStatuses ?: state.tweakStatuses,
                            activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                            activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                            activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: state.activeRefreshRateLabel,
                            activeDensityLabel = inspection?.featureStatuses?.get(FeatureId.DISPLAY_DENSITY)?.detail ?: state.activeDensityLabel,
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
                    )
                }
                if (res.isSuccess) {
                    appendLog(LogSeverity.SUCCESS, "[OK] $label")
                } else {
                    appendLog(LogSeverity.ERROR, "[CHẶN/LỖI] $label: $errMsg")
                }
            }
        }
    }

    private fun buildFriendlyError(
        title: String,
        rawDetail: String,
        driver: OemDriver?,
        lang: AppLanguage,
        source: String,
        defaultAction: ErrorSuggestedAction = ErrorSuggestedAction.NONE
    ): AppErrorInfo {
        val normalizedRaw = rawDetail.replace(Regex(":\\s*\\n+"), ": ")
        val enriched = enrichSecurityExceptionHint(normalizedRaw, driver, lang)
        val isPermError = normalizedRaw.contains("SecurityException", ignoreCase = true) ||
            normalizedRaw.contains("WRITE_SECURE_SETTINGS", ignoreCase = true) ||
            normalizedRaw.contains("Permission denial", ignoreCase = true) ||
            normalizedRaw.contains("no root permission", ignoreCase = true)
        val lines = enriched.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        val conciseSummary = when {
            isPermError -> {
                val tip = lines.lastOrNull {
                    it.contains("Gợi ý", ignoreCase = true) || it.contains("tip", ignoreCase = true)
                }
                val head = (lines.firstOrNull { !it.startsWith("Gợi ý", ignoreCase = true) && !it.contains("tip:", ignoreCase = true) }
                    ?: lines.firstOrNull().orEmpty()).take(85)
                if (!tip.isNullOrBlank()) "$tip ($head)" else head.ifBlank {
                    if (lang == AppLanguage.VI) "Thiếu quyền SecurityException trong Tùy chọn nhà phát triển." else "SecurityException: check Developer Options."
                }
            }
            lines.size > 1 -> "${lines.first().take(95)} (+${lines.size - 1})"
            else -> lines.firstOrNull()?.take(130) ?: normalizedRaw.take(130)
        }
        val action = if (isPermError) ErrorSuggestedAction.OPEN_DEV_OPTIONS else defaultAction
        return AppErrorInfo(
            title = title,
            message = conciseSummary,
            technicalDetails = enriched,
            suggestedAction = action,
            source = source
        )
    }

    private fun mergeAvailabilityWithExisting(
        existing: Map<FeatureId, FeatureStatus>,
        device: DeviceInfo,
        driver: OemDriver
    ): Map<FeatureId, FeatureStatus> {
        val base = engine.buildOfflineStatuses(
            device,
            driver,
            artAppliedThisSession,
            bankingAppliedThisSession,
            trimCachesAppliedThisSession,
            fixedPerfAppliedThisSession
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

    private fun enrichSecurityExceptionHint(raw: String, driver: OemDriver?, lang: AppLanguage): String {
        val isPermError = raw.contains("SecurityException", ignoreCase = true) ||
            raw.contains("WRITE_SECURE_SETTINGS", ignoreCase = true) ||
            raw.contains("Permission denial", ignoreCase = true) ||
            raw.contains("no root permission", ignoreCase = true)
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
            id.startsWith("vivo") -> if (lang == AppLanguage.VI) {
                "Gợi ý vivo/OriginOS: Một số ứng dụng hệ thống được hãng khóa bảo vệ không thể tắt hoàn toàn không root; hãy dùng Đóng băng hoặc Hạn chế chạy nền."
            } else {
                "vivo/OriginOS tip: Some OEM system packages block disable without root; use Freeze or Restrict Background instead."
            }
            id.startsWith("honor") || id.startsWith("huawei") -> if (lang == AppLanguage.VI) {
                "Gợi ý HONOR/Huawei: Bật 'Cho phép cài đặt ADB ở chế độ chỉ sạc' và dùng Đóng băng nếu gói bị khóa."
            } else {
                "HONOR/Huawei tip: Enable ADB permissions in Developer Options or use Freeze for locked packages."
            }
            else -> ""
        }
        return if (hint.isNotBlank() && !raw.contains(hint)) "$raw\n$hint" else raw
    }

    private fun extractSnapshotSets(snapshots: List<SnapshotEntry>): Triple<Set<String>, Set<String>, Set<String>> {
        val frozen = snapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
        val restricted = snapshots.filter { it.type == "app_standby" }.map { it.target }.toSet()
        val uninstalledU0 = snapshots.filter { it.type == "package_uninstall_user0" }.map { it.target }.toSet()
        return Triple(frozen, restricted, uninstalledU0)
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
            adbStatusMessage = buildAdbStatusText(isAdbConnected, 0, language),
            driverStatus = "Đang kiểm tra thiết bị...",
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

    private fun syncAutoDetectedNotifPackages(
        inventory: PackageInventory?,
        curState: MainUiState
    ): Set<String> {
        if (inventory == null || inventory.allPackages.isEmpty()) {
            return curState.selectedNotifPackages
        }
        val excluded = readExcludedNotifPackages()
        val detected = PopularAppsCatalog.autoDetectNotificationPackages(
            installedPackages = inventory.allPackages,
            thirdPartyPackages = inventory.thirdPartyPackages,
            disabledPackages = inventory.disabledPackages + curState.uninstalledUser0Packages
        )
        val activeExisting = curState.selectedNotifPackages.filter {
            it in inventory.allPackages && it !in inventory.disabledPackages
        }.toSet()
        val merged = activeExisting + (detected - excluded)
        if (merged != curState.selectedNotifPackages) {
            prefs.edit().putStringSet(KEY_NOTIF_PACKAGES, merged).apply()
        }
        return merged
    }

    private fun resolveNotificationTargets(
        device: DeviceInfo,
        selectedNotifPackages: Collection<String>,
        installedPackages: Set<String>,
        thirdPartyPackages: Set<String>,
        disabledPackages: Set<String>
    ): List<String> = buildList<String> {
        if (device.hasGms) add("com.google.android.gms")
        selectedNotifPackages
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filter { installedPackages.isEmpty() || it in installedPackages }
            .forEach(::add)
        if (installedPackages.isNotEmpty()) {
            PopularAppsCatalog.autoDetectNotificationPackages(
                installedPackages = installedPackages,
                thirdPartyPackages = thirdPartyPackages,
                disabledPackages = disabledPackages
            ).forEach(::add)
        }
    }.distinct()

    private fun readSavedNotifPackages(): Set<String> =
        prefs.getStringSet(KEY_NOTIF_PACKAGES, null)?.toSet()
            ?: setOf("com.zing.zalo", "com.facebook.orca")

    private fun readExcludedNotifPackages(): Set<String> =
        prefs.getStringSet(KEY_NOTIF_EXCLUDED_PACKAGES, null)?.toSet()
            ?: emptySet()

    private fun readSavedIncludeArt(): Boolean =
        prefs.getBoolean(KEY_INCLUDE_ART, false)

    private fun readSavedAppGroups(): List<SavedAppGroup> =
        ConfigProfileManager.decodeAppGroups(prefs.getString(KEY_SAVED_APP_GROUPS, null))

    private fun persistSavedAppGroups(groups: List<SavedAppGroup>) {
        prefs.edit().putString(KEY_SAVED_APP_GROUPS, ConfigProfileManager.encodeAppGroups(groups)).apply()
    }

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
        val currentHz = inspection?.peakRefreshRate
            ?.toDoubleOrNull()
            ?.toInt()
            ?.takeIf { it > 0 }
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

    private fun rebuildAudit(state: MainUiState): MainUiState {
        if (!state.isAdbConnected && state.installedPackages.isEmpty()) {
            return state.copy(auditReport = null)
        }
        val customList = state.customNotifInput.split(",").map { it.trim() }.filter { it.isNotBlank() }
        val notifTargets = resolveNotificationTargets(
            device = state.device,
            selectedNotifPackages = state.selectedNotifPackages + customList,
            installedPackages = state.installedPackages,
            thirdPartyPackages = state.thirdPartyPackages,
            disabledPackages = state.disabledPackages + state.uninstalledUser0Packages
        )
        val report = DeviceAuditScanner.buildReport(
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
        return state.copy(auditReport = report)
    }

    companion object {
        private const val PREFS_NAME = "xach_and_go_prefs"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_NOTIF_PACKAGES = "selected_notif_packages"
        private const val KEY_NOTIF_EXCLUDED_PACKAGES = "excluded_notif_packages"
        private const val KEY_SAVED_APP_GROUPS = "saved_app_groups"
        private const val KEY_INCLUDE_ART = "include_art_in_one_tap"
    }
}
