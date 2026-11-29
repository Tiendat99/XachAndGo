package vn.droidtune.adb.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vn.droidtune.adb.BuildConfig
import vn.droidtune.adb.adb.AdbShellGateway
import vn.droidtune.adb.adb.LocalAdbManager
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.core.BloatwareEntry
import vn.droidtune.adb.core.DeviceInfo
import vn.droidtune.adb.core.DeviceInspector
import vn.droidtune.adb.core.DriverLoadResult
import vn.droidtune.adb.core.GitHubDriverLoader
import vn.droidtune.adb.core.OemDriver
import vn.droidtune.adb.core.OemDriverRepository
import vn.droidtune.adb.core.SnapshotEntry
import vn.droidtune.adb.core.SnapshotManager
import vn.droidtune.adb.features.OptimizationEngine

data class MainUiState(
    val device: DeviceInfo,
    val isAdbConnected: Boolean = false,
    val isBusy: Boolean = false,
    val driverBaseUrl: String = BuildConfig.DRIVER_BASE_URL,
    val driverStatus: String = "Đang kiểm tra thiết bị...",
    val driver: OemDriver? = null,
    val installedPackages: Set<String> = emptySet(),
    val enabledPackages: Set<String> = emptySet(),
    val disabledPackages: Set<String> = emptySet(),
    val frozenPackages: Set<String> = emptySet(),
    val snapshots: List<SnapshotEntry> = emptyList(),
    val logs: List<String> = emptyList()
)

class MainViewModel(
    application: Application,
    private val adb: AdbShellGateway,
    private val driverLoader: OemDriverRepository,
    private val snapshotManager: SnapshotManager,
    initialDevice: DeviceInfo,
    autoLoadDriver: Boolean = true
) : AndroidViewModel(application) {

    @Suppress("unused")
    constructor(application: Application) : this(
        application = application,
        adb = LocalAdbManager.getInstance(application.applicationContext),
        driverLoader = GitHubDriverLoader(application.applicationContext),
        snapshotManager = SnapshotManager(application.applicationContext),
        initialDevice = DeviceInspector.inspect(application.applicationContext),
        autoLoadDriver = true
    )

    private val engine = OptimizationEngine(adb, snapshotManager)

    private val _uiState = MutableStateFlow(
        buildInitialState(initialDevice, adb.isSessionConnected, snapshotManager.loadAll())
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        if (autoLoadDriver) {
            loadDriver()
        }
    }

    fun updateDriverBaseUrl(newUrl: String) {
        _uiState.update { it.copy(driverBaseUrl = newUrl.trim()) }
    }

    fun loadDriver(baseUrlOverride: String? = null) {
        val urlToUse = (baseUrlOverride ?: _uiState.value.driverBaseUrl).trim()
        viewModelScope.launch {
            val dev = _uiState.value.device
            if (!dev.isYear2020OrNewer) {
                _uiState.update {
                    it.copy(driverStatus = "Bị khóa an toàn: Thiết bị trước 2020 (API ${dev.firstApiLevel} < 29).")
                }
                appendLog("SafetyGate: Thiết bị không đạt chuẩn >= 2020.")
                return@launch
            }
            _uiState.update {
                it.copy(
                    isBusy = true,
                    driverBaseUrl = urlToUse,
                    driverStatus = "Đang tải driver cho ${dev.manufacturer} (${dev.romRegion})..."
                )
            }
            when (val res = driverLoader.loadForDevice(dev, urlToUse)) {
                is DriverLoadResult.Success -> {
                    val src = if (res.driver.fromCache) "cache offline" else "GitHub"
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            driver = res.driver,
                            driverStatus = "Đã nạp driver: ${res.driver.brand} ($src)"
                        )
                    }
                    appendLog("Đã tải driver ${res.driver.id} từ $src.")
                }
                is DriverLoadResult.Error -> {
                    _uiState.update { it.copy(isBusy = false, driverStatus = res.message) }
                    appendLog("Lỗi Driver: ${res.message}")
                }
            }
        }
    }

    fun pairWirelessAdb(portText: String, code: String) {
        val port = portText.trim().toIntOrNull()
        val cleanCode = code.trim()
        if (port == null || port !in 1..65535 || cleanCode.length < 6) {
            appendLog("Vui lòng nhập đúng Port và Mã ghép đôi 6 số.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val res = adb.pairLocal(port, cleanCode)
            _uiState.update { it.copy(isBusy = false) }
            if (res.isSuccess && res.getOrDefault(false)) {
                appendLog("Ghép đôi thành công! Đang tự động kết nối...")
                connectWirelessAdb()
            } else {
                appendLog("Ghép đôi thất bại: ${res.exceptionOrNull()?.message ?: "Không xác nhận được"}")
            }
        }
    }

    fun connectWirelessAdb(portText: String = "") {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val port = portText.trim().toIntOrNull()
            val res = adb.connectLocal(port)
            val connected = res.getOrDefault(false) && adb.isSessionConnected
            val inventory = if (connected) engine.queryPackageInventory() else null
            _uiState.update {
                it.copy(
                    isBusy = false,
                    isAdbConnected = connected,
                    installedPackages = inventory?.allPackages ?: emptySet(),
                    enabledPackages = inventory?.enabledPackages ?: emptySet(),
                    disabledPackages = inventory?.disabledPackages ?: emptySet()
                )
            }
            appendLog(
                if (connected) {
                    "Đã kết nối Wireless ADB cục bộ (đọc ${inventory?.allPackages?.size ?: 0} gói)."
                } else {
                    "Kết nối ADB thất bại: ${res.exceptionOrNull()?.message ?: "Hãy bật Wireless Debugging"}"
                }
            )
        }
    }

    fun fixNotifications(extraPackages: List<String>) {
        runAction("Sửa trễ thông báo GMS & App") {
            val targets = buildList {
                if (_uiState.value.device.hasGms) add("com.google.android.gms")
                addAll(extraPackages)
            }
            engine.fixGmsNotifications(_uiState.value.device, _uiState.value.driver, targets)
        }
    }

    fun debloatItem(entry: BloatwareEntry) {
        runAction("Tắt an toàn ${entry.label}", refreshInventoryOnSuccess = true) {
            engine.disableBloatwareSafe(_uiState.value.device, _uiState.value.driver, entry)
        }
    }

    fun freezeItem(entry: BloatwareEntry) {
        runAction("Đóng băng ${entry.label}", refreshInventoryOnSuccess = true) {
            engine.suspendPackageSafe(_uiState.value.device, _uiState.value.driver, entry.pkg)
        }
    }

    fun applyPrivateDns(hostname: String) {
        runAction("Cấu hình Private DNS ($hostname)") {
            engine.setPrivateDns(_uiState.value.device, _uiState.value.driver, hostname)
        }
    }

    fun applyAnimationScale(scale: String) {
        runAction("Chỉnh hoạt ảnh ${scale}x") {
            engine.setAnimationScale(_uiState.value.device, _uiState.value.driver, scale)
        }
    }

    fun applyLocaleVi() {
        runAction("Ép Tiếng Việt (vi-VN)") {
            engine.forceLocaleVi(_uiState.value.device, _uiState.value.driver)
        }
    }

    fun runArtDexopt() {
        runAction("Tối ưu ART / Dexopt") {
            engine.runArtDexopt(_uiState.value.device, _uiState.value.driver)
        }
    }

    fun hideAdbForBanking() {
        runAction("Tắt ADB cho Ngân hàng / VNeID") {
            val res = engine.hideAdbForBanking(_uiState.value.device, _uiState.value.driver)
            if (res.isSuccess) {
                _uiState.update { it.copy(isAdbConnected = false) }
            }
            res
        }
    }

    fun rollback(entry: SnapshotEntry) {
        val shouldRefresh = entry.type == "package_disable" || entry.type == "package_suspend"
        runAction("Hoàn tác ${entry.target}", refreshInventoryOnSuccess = shouldRefresh) {
            engine.rollback(entry)
        }
    }

    private fun runAction(
        label: String,
        refreshInventoryOnSuccess: Boolean = false,
        block: suspend () -> ShellResult
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val res = block()
            val refreshedInventory = if (res.isSuccess && refreshInventoryOnSuccess && adb.isSessionConnected) {
                engine.queryPackageInventory()
            } else {
                null
            }
            val currentSnapshots = snapshotManager.loadAll()
            val frozen = currentSnapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
            _uiState.update { state ->
                state.copy(
                    isBusy = false,
                    snapshots = currentSnapshots,
                    frozenPackages = frozen,
                    installedPackages = refreshedInventory?.allPackages ?: state.installedPackages,
                    enabledPackages = refreshedInventory?.enabledPackages ?: state.enabledPackages,
                    disabledPackages = refreshedInventory?.disabledPackages ?: state.disabledPackages
                )
            }
            if (res.isSuccess) {
                appendLog("[OK] $label")
            } else {
                appendLog("[CHẶN/LỖI] $label: ${res.error.ifBlank { res.output }}")
            }
        }
    }

    private fun appendLog(msg: String) {
        _uiState.update { it.copy(logs = (listOf(msg) + it.logs).take(40)) }
    }

    private fun buildInitialState(
        device: DeviceInfo,
        isAdbConnected: Boolean,
        snapshots: List<SnapshotEntry>
    ): MainUiState {
        val frozen = snapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
        return MainUiState(
            device = device,
            isAdbConnected = isAdbConnected,
            snapshots = snapshots,
            frozenPackages = frozen
        )
    }
}
