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
import vn.droidtune.adb.adb.AdbShellGateway
import vn.droidtune.adb.adb.FloatingPairingBridge
import vn.droidtune.adb.adb.LocalAdbManager
import vn.droidtune.adb.adb.PairingInputParser
import vn.droidtune.adb.adb.PairingParseResult
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.core.ApkDownloadResult
import vn.droidtune.adb.core.AppReleaseInfo
import vn.droidtune.adb.core.AppUpdateRepository
import vn.droidtune.adb.core.BloatwareEntry
import vn.droidtune.adb.core.DeviceInfo
import vn.droidtune.adb.core.DeviceInspector
import vn.droidtune.adb.core.DriverLoadResult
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
    private var lastHandledBubbleEventId = FloatingPairingBridge.status.value.eventId

    private val _uiState = MutableStateFlow(
        buildInitialState(
            device = initialDevice,
            isAdbConnected = adb.isSessionConnected,
            snapshots = snapshotManager.loadAll(),
            language = readSavedLanguage()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        observeFloatingBubble()
        if (autoLoadDriver) {
            loadDriver()
        }
        if (autoCheckUpdates) {
            checkForUpdates(userInitiated = false)
        }
    }

    private fun observeFloatingBubble() {
        viewModelScope.launch {
            FloatingPairingBridge.status.collect { bubble ->
                _uiState.update { it.copy(isFloatingBubbleActive = bubble.isRunning) }
                if (bubble.eventId > lastHandledBubbleEventId) {
                    lastHandledBubbleEventId = bubble.eventId
                    when {
                        bubble.isConnected -> {
                            appendLog(LogSeverity.SUCCESS, "[Bong bóng] ${bubble.statusMessage}")
                            _uiState.update { it.copy(lastSuccessBanner = bubble.statusMessage, activeError = null) }
                            refreshDeviceStatus()
                        }
                        bubble.isError && bubble.statusMessage.isNotBlank() -> {
                            appendLog(LogSeverity.ERROR, "[Bong bóng] ${bubble.statusMessage}")
                            _uiState.update {
                                it.copy(
                                    activeError = AppErrorInfo(
                                        title = "Ghép đôi qua bong bóng thất bại",
                                        message = bubble.statusMessage,
                                        source = "FloatingBubble"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun syncBubbleAndConnectionState() {
        val bubbleRunning = FloatingPairingBridge.status.value.isRunning
        _uiState.update { it.copy(isFloatingBubbleActive = bubbleRunning) }
        if (adb.isSessionConnected && (!_uiState.value.isAdbConnected || _uiState.value.installedPackages.isEmpty())) {
            refreshDeviceStatus()
        }
    }

    fun reportOverlayPermissionNeeded() {
        val lang = _uiState.value.language
        val msg = if (lang == AppLanguage.VI) {
            "Vui lòng cấp quyền 'Hiển thị trên ứng dụng khác' cho Xach & Go, sau đó quay lại bấm Bật bong bóng nổi."
        } else {
            "Please allow 'Display over other apps' for Xach & Go, then return and tap Enable Floating Bubble."
        }
        _uiState.update {
            it.copy(
                activeError = AppErrorInfo(
                    title = if (lang == AppLanguage.VI) "Cần quyền bong bóng nổi" else "Overlay Permission Required",
                    message = msg,
                    source = "OverlayPermission"
                )
            )
        }
        appendLog(LogSeverity.WARNING, msg)
    }

    fun notifyFloatingBubbleStarted() {
        val lang = _uiState.value.language
        val msg = if (lang == AppLanguage.VI) {
            "Đã bật bong bóng nổi! Hãy mở Gỡ lỗi không dây -> Ghép đôi bằng mã và chạm bong bóng để nhập."
        } else {
            "Floating bubble enabled! Open Wireless Debugging -> Pair with code and tap the bubble."
        }
        _uiState.update { it.copy(isFloatingBubbleActive = true, lastSuccessBanner = msg, activeError = null) }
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
                    val baseStatuses = if (adb.isSessionConnected) {
                        engine.inspectAppliedFeatures(
                            dev,
                            res.driver,
                            lastNotificationTargets,
                            artAppliedThisSession,
                            bankingAppliedThisSession
                        ).featureStatuses
                    } else {
                        mergeAvailabilityWithExisting(_uiState.value.featureStatuses, dev, res.driver)
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            driver = res.driver,
                            driverError = false,
                            driverStatus = "${res.driver.brand} ($src)",
                            featureStatuses = baseStatuses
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
            _uiState.update { it.copy(isBusy = true, activeError = null) }
            val res = adb.pairLocal(port, cleanCode)
            _uiState.update { it.copy(isBusy = false) }
            if (res.isSuccess && res.getOrDefault(false)) {
                appendLog(LogSeverity.SUCCESS, "Ghép đôi cổng $port thành công. Đang tự động kết nối...")
                connectWirelessAdb()
            } else {
                val errDetail = res.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                    ?: "Không xác nhận được ghép đôi. Hãy kiểm tra lại Cổng và Mã 6 số đang hiển thị."
                _uiState.update {
                    it.copy(
                        activeError = AppErrorInfo(
                            title = "Ghép đôi ADB thất bại",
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
            _uiState.update { it.copy(isBusy = true, activeError = null) }
            val port = portText.trim().toIntOrNull()
            val res = adb.connectLocal(port)
            val connected = res.getOrDefault(false) && adb.isSessionConnected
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
                    adbStatusMessage = buildAdbStatusText(connected, inventory?.allPackages?.size ?: 0, state.language),
                    installedPackages = inventory?.allPackages ?: emptySet(),
                    enabledPackages = inventory?.enabledPackages ?: emptySet(),
                    disabledPackages = inventory?.disabledPackages ?: emptySet(),
                    featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
                    activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                    activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                    activeError = if (connected) null else AppErrorInfo(
                        title = "Kết nối ADB thất bại",
                        message = errMsg,
                        source = "WirelessADB"
                    ),
                    lastSuccessBanner = if (connected) "Đã kết nối ADB cục bộ thành công." else null
                )
            }
            if (connected) {
                appendLog(LogSeverity.SUCCESS, "Đã kết nối Gỡ lỗi không dây (đọc ${inventory?.allPackages?.size ?: 0} gói).")
            } else {
                appendLog(LogSeverity.ERROR, "Kết nối ADB thất bại: $errMsg")
            }
        }
    }

    fun refreshDeviceStatus() {
        viewModelScope.launch {
            val connected = adb.isSessionConnected
            if (!connected) {
                _uiState.update {
                    it.copy(
                        isAdbConnected = false,
                        adbStatusMessage = buildAdbStatusText(false, 0, it.language)
                    )
                }
                return@launch
            }
            _uiState.update { it.copy(isBusy = true) }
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
                    adbStatusMessage = buildAdbStatusText(true, inventory.allPackages.size, state.language),
                    installedPackages = inventory.allPackages,
                    enabledPackages = inventory.enabledPackages,
                    disabledPackages = inventory.disabledPackages,
                    featureStatuses = inspection.featureStatuses,
                    activeDnsHost = inspection.privateDnsHost,
                    activeAnimationScale = inspection.windowScale
                )
            }
            appendLog(LogSeverity.INFO, "Đã đồng bộ trạng thái thiết bị (${inventory.allPackages.size} gói).")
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

    fun hideAdbForBanking() {
        runFeatureAction(
            featureId = FeatureId.BANKING_HIDE_ADB,
            label = "Ẩn gỡ lỗi cho Ngân hàng / VNeID",
            successDetail = "Đã ẩn ADB",
            onSuccessMark = {
                bankingAppliedThisSession = true
                _uiState.update {
                    it.copy(
                        isAdbConnected = false,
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
                    val nextState = if (!userInitiated && res.isNotFound) {
                        UpdateUiState.Idle
                    } else if (!userInitiated) {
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
                    isAdbConnected = connectedNow,
                    snapshots = currentSnapshots,
                    frozenPackages = frozen,
                    featureStatuses = nextMap,
                    activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
                    activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
                    activeError = if (res.isSuccess) null else AppErrorInfo(
                        title = "Không áp dụng được: $label",
                        message = errMsg,
                        source = featureId.name
                    ),
                    lastSuccessBanner = if (res.isSuccess) "Đã áp dụng thành công: $label" else null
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
            _uiState.update { it.copy(isBusy = true, activeError = null, lastSuccessBanner = null) }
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
                    isAdbConnected = connectedNow,
                    snapshots = currentSnapshots,
                    frozenPackages = frozen,
                    installedPackages = refreshedInventory?.allPackages ?: state.installedPackages,
                    enabledPackages = refreshedInventory?.enabledPackages ?: state.enabledPackages,
                    disabledPackages = refreshedInventory?.disabledPackages ?: state.disabledPackages,
                    featureStatuses = inspection?.featureStatuses ?: state.featureStatuses,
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
        snapshots: List<SnapshotEntry>,
        language: AppLanguage
    ): MainUiState {
        val frozen = snapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
        return MainUiState(
            language = language,
            device = device,
            isAdbConnected = isAdbConnected,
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

    companion object {
        private const val PREFS_NAME = "xach_and_go_prefs"
        private const val KEY_LANGUAGE = "app_language"
    }
}
