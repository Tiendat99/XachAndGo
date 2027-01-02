package vn.xachandgo.adb.ui

import android.app.Application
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
import kotlinx.coroutines.withContext
import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.LocalAdbManager
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.adb.WirelessPairingBridge
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.AppReleaseInfo
import vn.xachandgo.adb.core.AppUpdateRepository
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DeviceInspector
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.GitHubDriverLoader
import vn.xachandgo.adb.core.GitHubUpdateChecker
import vn.xachandgo.adb.core.OemDriverRepository
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SavedAppGroup
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.features.AuditRecommendation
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

    private val prefsStore = AppPrefsStore(application)
    private val engine = OptimizationEngine(adb, snapshotManager)
    private val operationMutex = Mutex()
    private val driverMutex = Mutex()
    private val userOperationInFlight = java.util.concurrent.atomic.AtomicBoolean(false)
    private var customNotifAuditJob: Job? = null

    private val sessionFlags = OptimizationSessionFlags(
        bankingAppliedThisSession = prefsStore.readBankingSafeLock()
    )

    private val _uiState = MutableStateFlow(
        OptimizationStateMapper.buildInitialState(
            engine = engine,
            device = initialDevice,
            isAdbConnected = adb.isSessionConnected,
            hasPairedPreviously = adb.hasPairedPreviously,
            bankingApplied = sessionFlags.bankingAppliedThisSession,
            snapshots = emptyList(),
            language = prefsStore.readLanguage(),
            themeMode = prefsStore.readThemeMode(),
            selectedNotifPackages = prefsStore.readNotifPackages(),
            savedAppGroups = prefsStore.readSavedAppGroups(),
            includeArtInOneTap = prefsStore.readIncludeArt()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    @Volatile
    private var pendingSaveProfileJson: String? = null
    private val _importedProfileJsonDraft = MutableStateFlow("")
    val importedProfileJsonDraft: StateFlow<String> = _importedProfileJsonDraft.asStateFlow()

    fun setPendingSaveProfileJson(json: String?) {
        pendingSaveProfileJson = json
    }

    fun consumePendingSaveProfileJson(): String? {
        val current = pendingSaveProfileJson
        pendingSaveProfileJson = null
        return current
    }

    fun setImportedProfileJsonDraft(draft: String) {
        _importedProfileJsonDraft.value = draft
    }

    private val updateController = UpdateController(
        updateChecker = updateChecker,
        uiState = _uiState,
        appendLog = ::appendLog
    )

    private val optimizationRunner = OptimizationRunner(
        adb = adb,
        engine = engine,
        snapshotManager = snapshotManager,
        operationMutex = operationMutex,
        uiState = _uiState,
        sessionFlags = sessionFlags,
        requireReadyForMutation = ::requireReadyForMutation,
        syncAutoDetectedNotifPackages = ::syncAutoDetectedNotifPackages,
        appendLog = ::appendLog
    )

    private val driverSync = DriverSyncCoordinator(
        driverLoader = driverLoader,
        adb = adb,
        engine = engine,
        driverMutex = driverMutex,
        operationMutex = operationMutex,
        uiState = _uiState,
        optimizationRunner = optimizationRunner,
        appendLog = ::appendLog
    )

    private val connectionController = ConnectionController(
        application = application,
        adb = adb,
        operationMutex = operationMutex,
        uiState = _uiState,
        optimizationRunner = optimizationRunner,
        isBankingLocked = { sessionFlags.bankingAppliedThisSession },
        clearBankingSafeLock = ::clearBankingSafeLock,
        appendLog = ::appendLog
    )

    private val profileController = ProfileController(
        engine = engine,
        operationMutex = operationMutex,
        uiState = _uiState,
        optimizationRunner = optimizationRunner,
        requireReadyForMutation = ::requireReadyForMutation,
        readExcludedNotifPackages = prefsStore::readExcludedNotifPackages,
        persistNotifSelection = prefsStore::saveNotifSelection,
        persistIncludeArtAndNotif = prefsStore::saveIncludeArtAndNotif,
        persistSavedAppGroups = prefsStore::saveAppGroups,
        updateStateAndAudit = ::updateStateAndAudit,
        appendLog = ::appendLog
    )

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
            val (frozen, restricted, uninstalledU0) = OptimizationStateMapper.extractSnapshotSets(loaded)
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
                connectionController.handlePairingBridgeEvent(
                    pairing = pairing,
                    onRequestRefresh = ::refreshDeviceStatus
                )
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
                ) return@collect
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
        connectionController.autoConnectAttemptedThisResume = false
        val localAdb = adb as? LocalAdbManager ?: return
        if (!WirelessPairingBridge.status.value.isNotificationRunning) {
            runCatching { localAdb.discoveryGateway.stopDiscovery() }
        }
    }

    fun syncConnectionState() {
        viewModelScope.launch { connectionController.syncConnectionState() }
    }

    // --- UI Preferences & Simple Toggles ---

    fun setThemeMode(mode: ThemeMode) {
        prefsStore.saveThemeMode(mode)
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun toggleThemeMode(currentlyDark: Boolean) {
        setThemeMode(if (currentlyDark) ThemeMode.LIGHT else ThemeMode.DARK)
    }

    fun setLanguage(language: AppLanguage) {
        prefsStore.saveLanguage(language)
        _uiState.update { state ->
            state.copy(
                language = language,
                driverStatus = DriverSyncCoordinator.formatDriverStatusOnLanguageChange(state, language),
                adbStatusMessage = ConnectionController.buildAdbStatusText(
                    state.isAdbConnected,
                    state.installedPackages.size,
                    language
                )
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
        val excluded = prefsStore.readExcludedNotifPackages().toMutableSet()
        val next = if (clean in cur.selectedNotifPackages) {
            excluded += clean
            cur.selectedNotifPackages - clean
        } else {
            excluded -= clean
            cur.selectedNotifPackages + clean
        }
        prefsStore.saveNotifSelection(next, excluded)
        updateStateAndAudit { it.copy(selectedNotifPackages = next) }
    }

    fun setCustomNotifInput(input: String) {
        if (!_uiState.value.isAdbConnected) return
        _uiState.update { it.copy(customNotifInput = input) }
        customNotifAuditJob?.cancel()
        customNotifAuditJob = viewModelScope.launch {
            delay(CUSTOM_NOTIF_AUDIT_DEBOUNCE_MS)
            val snapshot = _uiState.value
            val report = withContext(Dispatchers.Default) {
                OptimizationStateMapper.computeAuditReport(snapshot)
            }
            _uiState.update { cur ->
                if (cur.customNotifInput == snapshot.customNotifInput &&
                    cur.installedPackages === snapshot.installedPackages &&
                    cur.selectedPreset == snapshot.selectedPreset &&
                    cur.driver === snapshot.driver &&
                    cur.featureStatuses === snapshot.featureStatuses &&
                    cur.tweakStatuses === snapshot.tweakStatuses
                ) cur.copy(auditReport = report) else cur
            }
        }
    }

    fun toggleIncludeArtInOneTap() {
        if (!_uiState.value.isAdbConnected) return
        val next = !_uiState.value.includeArtInOneTap
        prefsStore.saveIncludeArt(next)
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
                } else cur.deselectedRecommendationIds + rec.id
                cur.copy(deselectedRecommendationIds = next)
            } else {
                val next = if (rec.id in cur.customSelectedRecommendationIds) {
                    cur.customSelectedRecommendationIds - rec.id
                } else cur.customSelectedRecommendationIds + rec.id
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

    fun dismissUpdateBanner() = updateController.dismissUpdateBanner()

    fun updateDriverBaseUrl(newUrl: String) {
        _uiState.update { it.copy(driverBaseUrl = newUrl.trim()) }
    }

    fun reportNotificationPermissionNeeded() {
        val (err, msg) = ConnectionController.notificationPermissionError(_uiState.value.language)
        _uiState.update { it.copy(activeError = err) }
        appendLog(LogSeverity.WARNING, msg)
    }

    fun notifyNotificationPairingStarted() {
        val msg = ConnectionController.notificationPairingStartedMessage(_uiState.value.language)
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
        viewModelScope.launch { driverSync.loadDriver(baseUrlOverride) }
    }

    fun pairWirelessAdb(portText: String, code: String) {
        val curState = _uiState.value
        if (!checkYear2020SafetyGate(curState.device, curState.language)) return
        val valid = connectionController.validatePairingInput(portText, code, _uiState.value.language) ?: return
        launchExclusiveUserOperation { connectionController.pairAndConnect(valid) }
    }

    fun connectWirelessAdb(portText: String = "") {
        val curState = _uiState.value
        if (!checkYear2020SafetyGate(curState.device, curState.language)) return
        launchExclusiveUserOperation { connectionController.connectWirelessAdb(portText) }
    }

    fun refreshDeviceStatus() {
        viewModelScope.launch { connectionController.refreshDeviceStatus() }
    }

    // --- 1-Tap Presets, Audit & Batch App Management ---

    fun applyPreset(
        preset: OptimizationPreset,
        extraNotifPackages: List<String>,
        includeArt: Boolean = false
    ) {
        launchExclusiveUserOperation { optimizationRunner.applyPreset(preset, extraNotifPackages, includeArt) }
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
        launchExclusiveUserOperation { optimizationRunner.applyAuditRecommendations(extraNotifPackages) }
    }

    fun debloatAllRecommended() {
        launchExclusiveUserOperation { optimizationRunner.debloatAllRecommended() }
    }

    fun restrictAllBatteryHogs() {
        launchExclusiveUserOperation { optimizationRunner.restrictAllBatteryHogs() }
    }

    fun restoreAllManagedApps() {
        launchExclusiveUserOperation { optimizationRunner.restoreAllManagedApps() }
    }

    // --- Individual Feature & Package Actions ---

    fun fixNotifications(extraPackages: List<String>) {
        val targets = OptimizationStateMapper.resolveNotificationTargets(_uiState.value, extraPackages)
        runFeatureAction(
            FeatureId.NOTIFICATIONS,
            "Chống trễ thông báo (${targets.size} app)",
            "${targets.size} ứng dụng",
            explicitNotifTargets = targets
        ) { engine.fixGmsNotifications(_uiState.value.device, _uiState.value.driver, targets) }
    }

    fun applyPrivateDns(hostname: String) {
        val clean = hostname.trim()
        runFeatureAction(
            FeatureId.PRIVATE_DNS,
            if (clean.isBlank()) "Khôi phục DNS mặc định" else "Đặt DNS riêng tư ($clean)",
            clean.ifBlank { "Mặc định" },
            targetPhaseOnSuccess = if (clean.isBlank()) ApplyPhase.NOT_APPLIED else ApplyPhase.APPLIED
        ) { engine.setPrivateDns(_uiState.value.device, _uiState.value.driver, clean) }
    }

    fun applyAnimationScale(scale: String) {
        val clean = scale.trim()
        val isDefault = (clean.toDoubleOrNull() ?: 1.0) > 0.5
        runFeatureAction(
            FeatureId.ANIMATION_SCALE,
            "Chỉnh tốc độ hiệu ứng ${clean}x",
            "${clean}x",
            targetPhaseOnSuccess = if (isDefault) ApplyPhase.NOT_APPLIED else ApplyPhase.APPLIED
        ) { engine.setAnimationScale(_uiState.value.device, _uiState.value.driver, clean) }
    }

    fun applyLocaleVi() {
        runFeatureAction(FeatureId.FORCE_LOCALE_VI, "Bật Tiếng Việt hệ thống (vi-VN)", "vi-VN") {
            engine.forceLocaleVi(_uiState.value.device, _uiState.value.driver)
        }
    }

    fun runArtDexopt() {
        runFeatureAction(
            FeatureId.ART_DEXOPT,
            "Tối ưu biên dịch ứng dụng (ART)",
            "Đã hoàn tất",
            onSuccessMark = { sessionFlags.artAppliedThisSession = true }
        ) { engine.runArtDexopt(_uiState.value.device, _uiState.value.driver) }
    }

    fun applyWindowBlurs(disable: Boolean) {
        val isVi = _uiState.value.language == AppLanguage.VI
        val label = if (disable) {
            if (isVi) "Tắt làm mờ cửa sổ GPU" else "Disable GPU Window Blurs"
        } else {
            if (isVi) "Khôi phục làm mờ mặc định" else "Restore Window Blurs"
        }
        runFeatureAction(
            FeatureId.DISABLE_WINDOW_BLURS,
            label,
            if (disable) "Tắt mờ" else "",
            targetPhaseOnSuccess = if (disable) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ) { engine.setWindowBlursDisabled(_uiState.value.device, _uiState.value.driver, disable) }
    }

    fun applyRefreshRate(minHz: String, peakHz: String) {
        val isReset = minHz.isBlank() ||
            minHz.equals("default", ignoreCase = true) ||
            peakHz.equals("default", ignoreCase = true) ||
            minHz.trim() == "0" ||
            peakHz.trim() == "0"
        val labelHz = if (isReset) "Mặc định" else "${peakHz.substringBefore('.')}Hz"
        val label = if (_uiState.value.language == AppLanguage.VI) {
            "Chỉnh tần số quét ($labelHz)"
        } else "Set Refresh Rate ($labelHz)"
        runFeatureAction(
            FeatureId.REFRESH_RATE,
            label,
            if (isReset) "" else labelHz,
            targetPhaseOnSuccess = if (isReset) ApplyPhase.NOT_APPLIED else ApplyPhase.APPLIED
        ) { engine.setRefreshRate(_uiState.value.device, _uiState.value.driver, minHz, peakHz) }
    }

    fun applyDisplayDensity(density: String) {
        val clean = density.trim().lowercase()
        val isReset = clean == "reset"
        val label = if (_uiState.value.language == AppLanguage.VI) {
            if (isReset) "Khôi phục DPI mặc định" else "Chỉnh tỉ lệ hiển thị ${clean}dpi"
        } else {
            if (isReset) "Reset Display DPI" else "Set Display DPI ${clean}dpi"
        }
        runFeatureAction(
            FeatureId.DISPLAY_DENSITY,
            label,
            if (isReset) "" else "${clean}dpi",
            targetPhaseOnSuccess = if (isReset) ApplyPhase.NOT_APPLIED else ApplyPhase.APPLIED
        ) { engine.setDisplayDensity(_uiState.value.device, _uiState.value.driver, clean) }
    }

    fun applyFixedPerformance(enabled: Boolean) {
        val isVi = _uiState.value.language == AppLanguage.VI
        val label = if (enabled) {
            if (isVi) "Bật hiệu năng cố định (Game)" else "Enable Fixed Performance Mode"
        } else {
            if (isVi) "Tắt hiệu năng cố định" else "Disable Fixed Performance Mode"
        }
        runFeatureAction(
            FeatureId.FIXED_PERFORMANCE,
            label,
            if (enabled) "Đang bật" else "",
            targetPhaseOnSuccess = if (enabled) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED,
            onSuccessMark = { sessionFlags.fixedPerfAppliedThisSession = enabled }
        ) { engine.setFixedPerformanceMode(_uiState.value.device, _uiState.value.driver, enabled) }
    }

    fun trimAppCaches() {
        val isVi = _uiState.value.language == AppLanguage.VI
        runFeatureAction(
            FeatureId.TRIM_CACHES,
            if (isVi) "Dọn bộ nhớ đệm (Cache) toàn máy" else "Trim App Caches",
            if (isVi) "Đã dọn" else "Trimmed",
            onSuccessMark = { sessionFlags.trimCachesAppliedThisSession = true }
        ) { engine.trimAllAppCaches(_uiState.value.device, _uiState.value.driver) }
    }

    fun applyAggressiveDoze(enable: Boolean) {
        val isVi = _uiState.value.language == AppLanguage.VI
        val label = if (enable) {
            if (isVi) "Bật ngủ sâu Doze nhanh" else "Enable Fast Doze Sleep"
        } else {
            if (isVi) "Khôi phục Doze mặc định" else "Reset Doze Tuning"
        }
        runFeatureAction(
            FeatureId.AGGRESSIVE_DOZE,
            label,
            if (enable) "5m Doze" else "",
            targetPhaseOnSuccess = if (enable) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ) { engine.setAggressiveDoze(_uiState.value.device, _uiState.value.driver, enable) }
    }

    fun applyRamExpandSize(sizeMb: String) {
        val isVi = _uiState.value.language == AppLanguage.VI
        val isOff = sizeMb.trim() == "0"
        val label = if (isOff) {
            if (isVi) "Tắt RAM Ảo (0 MB)" else "Disable Virtual RAM (0 MB)"
        } else {
            if (isVi) "Đặt RAM Ảo ($sizeMb MB)" else "Set Virtual RAM ($sizeMb MB)"
        }
        runFeatureAction(
            FeatureId.RAM_PLUS_OFF,
            label,
            "$sizeMb MB",
            targetPhaseOnSuccess = if (isOff) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ) { engine.setRamExpandSize(_uiState.value.device, _uiState.value.driver, sizeMb) }
    }

    fun applyCaptivePortalMode(mode: String) {
        val isVi = _uiState.value.language == AppLanguage.VI
        val isOff = mode.trim() == "0"
        val label = if (isOff) {
            if (isVi) "Tắt kiểm tra cổng Wi-Fi" else "Disable Captive Portal Probe"
        } else {
            if (isVi) "Khôi phục kiểm tra Wi-Fi" else "Restore Captive Portal Probe"
        }
        runFeatureAction(
            FeatureId.CAPTIVE_PORTAL_OFF,
            label,
            mode,
            targetPhaseOnSuccess = if (isOff) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ) { engine.setCaptivePortalMode(_uiState.value.device, _uiState.value.driver, mode) }
    }

    fun hideAdbForBanking() {
        val isVi = _uiState.value.language == AppLanguage.VI
        val detail = if (isVi) "Đã đóng ADB" else "ADB Closed"
        runFeatureAction(
            FeatureId.BANKING_HIDE_ADB,
            if (isVi) "Tự đóng ADB & Kết thúc" else "Close ADB & Finish",
            detail,
            requireYear2020 = false,
            skipVerificationAfterSuccess = true,
            onSuccessMark = {
                setBankingSafeLock(true)
                connectionController.autoConnectAttemptedThisResume = true
                _uiState.update {
                    OptimizationStateMapper.clearLiveDeviceState(it).copy(
                        bankingApplied = true,
                        isAdbConnected = false,
                        adbConnectionPhase = AdbConnectionPhase.DISCONNECTED,
                        adbStatusMessage = ConnectionController.buildAdbStatusText(false, 0, it.language),
                        featureStatuses = mapOf(
                            FeatureId.BANKING_HIDE_ADB to FeatureStatus(
                                phase = ApplyPhase.APPLIED,
                                detail = detail,
                                verifiedFromDevice = true,
                                updatedAtMs = System.currentTimeMillis()
                            )
                        )
                    )
                }
            }
        ) { engine.hideAdbForBanking(_uiState.value.device, _uiState.value.driver) }
    }

    fun applyDriverTweak(tweak: DriverTweak) {
        val label = if (_uiState.value.language == AppLanguage.VI) tweak.titleVi else tweak.titleEn
        runSingleTrackedAction(
            featureId = null,
            tweakId = tweak.id,
            label = label,
            successDetail = "${tweak.settings.size}/${tweak.settings.size}",
            source = "TWEAK:${tweak.id}"
        ) { engine.applyDriverTweak(_uiState.value.device, _uiState.value.driver, tweak) }
    }

    fun revertDriverTweak(tweakId: String) {
        val snap = _uiState.value.snapshots.firstOrNull { it.type == "tweak_settings" && it.target == tweakId } ?: return
        rollback(snap)
    }

    fun restrictAppBackground(pkg: String, restricted: Boolean) {
        val name = PopularAppsCatalog.displayNameFor(pkg)
        val isVi = _uiState.value.language == AppLanguage.VI
        val label = if (restricted) {
            if (isVi) "Hạn chế chạy nền: $name" else "Restrict background: $name"
        } else {
            if (isVi) "Mở lại chạy nền: $name" else "Restore background: $name"
        }
        runPackageAction(label, refreshInventoryOnSuccess = false, requireYear2020 = false) {
            engine.setAppStandbyRestriction(_uiState.value.device, _uiState.value.driver, pkg, restricted)
        }
    }

    fun prioritizeAppNotifications(pkg: String) {
        val name = PopularAppsCatalog.displayNameFor(pkg)
        val label = if (_uiState.value.language == AppLanguage.VI) "Ưu tiên thông báo: $name" else "Prioritize alerts: $name"
        runPackageAction(label, refreshInventoryOnSuccess = false) {
            engine.fixGmsNotifications(_uiState.value.device, _uiState.value.driver, listOf(pkg))
        }
    }

    fun grantRestrictedSettings(pkg: String) {
        val name = PopularAppsCatalog.displayNameFor(pkg)
        val label = if (_uiState.value.language == AppLanguage.VI) {
            "Mở quyền cài đặt hạn chế: $name"
        } else "Allow restricted settings: $name"
        runPackageAction(label, refreshInventoryOnSuccess = false, requireYear2020 = false) {
            engine.grantRestrictedSettings(_uiState.value.device, _uiState.value.driver, pkg)
        }
    }

    fun debloatItem(entry: BloatwareEntry) {
        val label = if (_uiState.value.language == AppLanguage.VI) "Tắt ứng dụng ${entry.label}" else "Disable ${entry.label}"
        runPackageAction(label, refreshInventoryOnSuccess = true) {
            engine.disableBloatwareSafe(_uiState.value.device, _uiState.value.driver, entry)
        }
    }

    fun freezeItem(entry: BloatwareEntry) {
        val label = if (_uiState.value.language == AppLanguage.VI) "Đóng băng ${entry.label}" else "Freeze ${entry.label}"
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
            val label = if (_uiState.value.language == AppLanguage.VI) "Bật lại $name" else "Re-enable $name"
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
            val label = if (_uiState.value.language == AppLanguage.VI) "Gỡ đóng băng $name" else "Unfreeze $name"
            runPackageAction(label, refreshInventoryOnSuccess = true, requireYear2020 = false) {
                engine.rollback(SnapshotEntry("unsuspend_$pkg", "package_suspend", pkg, "unsuspended", 0L))
            }
        }
    }

    fun rollback(entry: SnapshotEntry) {
        val shouldRefresh = entry.type == "package_disable" ||
            entry.type == "package_uninstall_user0" ||
            entry.type == "package_suspend"
        val label = if (_uiState.value.language == AppLanguage.VI) "Khôi phục ${entry.target}" else "Restore ${entry.target}"
        runPackageAction(label, refreshInventoryOnSuccess = shouldRefresh, requireYear2020 = false) {
            val res = engine.rollback(entry)
            if (res.isSuccess && entry.type == "power_fixed_perf") {
                sessionFlags.fixedPerfAppliedThisSession = false
            }
            res
        }
    }

    fun rollbackAll() {
        launchExclusiveUserOperation { optimizationRunner.rollbackAll() }
    }

    // --- App Updates ---

    fun checkForUpdates(userInitiated: Boolean = true) =
        updateController.checkForUpdates(viewModelScope, userInitiated)

    fun downloadUpdate(release: AppReleaseInfo) =
        updateController.downloadUpdate(viewModelScope, release)

    // --- Contextual App Lists & JSON Profile Export/Import ---

    fun saveAppGroup(name: String, context: AppGroupContext, packages: List<String>) =
        profileController.saveAppGroup(name, context, packages)

    fun deleteAppGroup(groupId: String) =
        profileController.deleteAppGroup(groupId)

    fun applyAppGroup(group: SavedAppGroup) {
        val curState = _uiState.value
        val lang = curState.language
        if (!requireReadyForMutation(curState, lang, "AppGroups", requireYear2020 = false)) return
        val validPkgs = group.packages.map { it.trim() }.filter { SafetyGate.isValidPackageName(it) }.distinct()
        if (validPkgs.isEmpty()) return

        when (group.context) {
            AppGroupContext.NOTIFY_KEEP_ALIVE -> {
                profileController.mergeNotifPackagesForGroup(validPkgs)
                fixNotifications(validPkgs)
            }
            AppGroupContext.BATTERY_RESTRICT -> {
                launchExclusiveUserOperation { profileController.applyBatteryRestrictGroup(group, validPkgs, lang) }
            }
        }
    }

    fun exportConfigProfileJson(profileName: String? = null): String =
        profileController.exportConfigProfileJson(profileName)

    fun importAndApplyProfile(jsonText: String, applyToDevice: Boolean = true) {
        if (_uiState.value.isBusy || userOperationInFlight.get()) return
        if (profileController.rejectIfOversized(jsonText, _uiState.value.language)) return
        launchExclusiveUserOperation { profileController.importAndApplyProfile(jsonText, applyToDevice) }
    }

    // --- Shared Facade Helpers ---

    private fun launchExclusiveUserOperation(block: suspend () -> Unit) {
        if (_uiState.value.isBusy || !userOperationInFlight.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                block()
            } finally {
                userOperationInFlight.set(false)
            }
        }
    }

    private fun runFeatureAction(
        featureId: FeatureId,
        label: String,
        successDetail: String,
        targetPhaseOnSuccess: ApplyPhase = ApplyPhase.APPLIED,
        explicitNotifTargets: List<String>? = null,
        requireYear2020: Boolean = true,
        skipVerificationAfterSuccess: Boolean = false,
        onSuccessMark: (() -> Unit)? = null,
        block: suspend () -> ShellResult
    ) = runSingleTrackedAction(
        featureId, null, label, successDetail, targetPhaseOnSuccess,
        featureId.name, explicitNotifTargets, requireYear2020, skipVerificationAfterSuccess, onSuccessMark, block
    )

    private fun runSingleTrackedAction(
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
        launchExclusiveUserOperation {
            optimizationRunner.runSingleTrackedAction(
                featureId, tweakId, label, successDetail, targetPhaseOnSuccess,
                source, explicitNotifTargets, requireYear2020, skipVerificationAfterSuccess, onSuccessMark, block
            )
        }
    }

    private fun runPackageAction(
        label: String,
        refreshInventoryOnSuccess: Boolean = false,
        requireYear2020: Boolean = true,
        block: suspend () -> ShellResult
    ) {
        launchExclusiveUserOperation {
            optimizationRunner.runPackageAction(label, refreshInventoryOnSuccess, requireYear2020, block)
        }
    }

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
        return !requireYear2020 || checkYear2020SafetyGate(state.device, lang)
    }

    private fun setBankingSafeLock(locked: Boolean) {
        sessionFlags.bankingAppliedThisSession = locked
        prefsStore.saveBankingSafeLock(locked)
    }

    private fun clearBankingSafeLock() {
        if (sessionFlags.bankingAppliedThisSession || prefsStore.readBankingSafeLock()) {
            setBankingSafeLock(false)
        }
    }

    private fun appendLog(severity: LogSeverity, msg: String) {
        val ts = LOG_TIME_FORMAT.get()?.format(Date()).orEmpty()
        val entry = LogEntry(timestamp = ts, severity = severity, message = UiErrorFormatter.truncateLogLine(msg))
        _uiState.update { state -> state.copy(logEntries = (listOf(entry) + state.logEntries).take(60)) }
    }

    private fun syncAutoDetectedNotifPackages(
        inventory: PackageInventory,
        curState: MainUiState,
        uninstalledU0: Set<String>
    ): Set<String> {
        if (inventory.allPackages.isEmpty()) return curState.selectedNotifPackages
        val excluded = prefsStore.readExcludedNotifPackages()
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
        if (merged != curState.selectedNotifPackages) prefsStore.saveNotifPackages(merged)
        return merged
    }

    private fun updateStateAndAudit(transform: (MainUiState) -> MainUiState) {
        _uiState.update(transform)
        val snapshot = _uiState.value
        val report = OptimizationStateMapper.computeAuditReport(snapshot)
        _uiState.update { cur -> if (cur === snapshot) cur.copy(auditReport = report) else cur }
    }

    companion object {
        private const val CUSTOM_NOTIF_AUDIT_DEBOUNCE_MS = 250L
        private val LOG_TIME_FORMAT = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
        }
    }
}
