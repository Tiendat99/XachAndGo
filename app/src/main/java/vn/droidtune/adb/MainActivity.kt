package vn.droidtune.adb

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import vn.droidtune.adb.ui.MainUiState
import vn.droidtune.adb.ui.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                DroidTuneApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DroidTuneApp(vm: MainViewModel = viewModel()) {
    val state by vm.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Kết nối", "Tối ưu", "Dọn rác", "Hoàn tác")

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Xach & Go • ${if (state.isAdbConnected) "ADB Online" else "Chưa kết nối"}",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.testTag("topbar_title")
                    )
                }
            )
        },
        bottomBar = {
            if (!state.device.isTablet) {
                NavigationBar(modifier = Modifier.testTag("phone_nav_bar")) {
                    tabs.forEachIndexed { idx, label ->
                        NavigationBarItem(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            icon = { Text("${idx + 1}") },
                            label = { Text(label) },
                            modifier = Modifier.testTag("nav_tab_$idx")
                        )
                    }
                }
            }
        }
    ) { padding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.device.isTablet) {
                NavigationRail(modifier = Modifier.fillMaxHeight().testTag("tablet_nav_rail")) {
                    tabs.forEachIndexed { idx, label ->
                        NavigationRailItem(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            icon = { Text("${idx + 1}") },
                            label = { Text(label) },
                            modifier = Modifier.testTag("nav_tab_$idx")
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
            ) {
                if (state.isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                }
                when (selectedTab) {
                    0 -> ConnectTab(state, vm)
                    1 -> OptimizeTab(state, vm)
                    2 -> DebloatTab(state, vm)
                    3 -> RollbackTab(state, vm)
                }
            }
        }
    }
}

@Composable
private fun ConnectTab(state: MainUiState, vm: MainViewModel) {
    val ctx = LocalContext.current
    var pairPort by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var driverUrl by remember(state.driverBaseUrl) { mutableStateOf(state.driverBaseUrl) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Thông tin thiết bị", fontWeight = FontWeight.Bold)
                    Text("Máy: ${state.device.manufacturer} ${state.device.model} (${if (state.device.isTablet) "Tablet" else "Phone"})")
                    Text("ROM: ${state.device.romRegion} • SDK ${state.device.sdkInt} (first_api=${state.device.firstApiLevel})")
                    Text(
                        text = "Đời máy >= 2020: ${if (state.device.isYear2020OrNewer) "Đạt chuẩn" else "Không đạt (Khóa Apply)"}",
                        modifier = Modifier.testTag("device_year_status")
                    )
                    Text("GMS: ${if (state.device.hasGms) if (state.device.isGmsSystemApp) "Hệ thống" else "App người dùng" else "Không có GMS"}")
                    Text("Driver: ${state.driverStatus}", modifier = Modifier.testTag("driver_status_text"))
                    state.driver?.limitations?.forEach { lim ->
                        Text("• $lim", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(
                        value = driverUrl,
                        onValueChange = {
                            driverUrl = it
                            vm.updateDriverBaseUrl(it)
                        },
                        label = { Text("GitHub Driver Raw URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("driver_url_input")
                    )
                    OutlinedButton(
                        onClick = { vm.loadDriver(driverUrl) },
                        modifier = Modifier.testTag("btn_reload_driver")
                    ) {
                        Text("Kiểm tra & Tải lại Driver GitHub")
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Kết nối Wireless ADB (Không cần Shizuku)", fontWeight = FontWeight.Bold)
                    Text("1. Bật Tùy chọn nhà phát triển -> Gỡ lỗi không dây.\n2. Bấm Ghép đôi bằng mã, nhập Port & Mã 6 số vào đây:")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = pairPort,
                            onValueChange = { pairPort = it },
                            label = { Text("Port ghép đôi") },
                            modifier = Modifier.weight(1f).testTag("pair_port_input")
                        )
                        OutlinedTextField(
                            value = pairCode,
                            onValueChange = { pairCode = it },
                            label = { Text("Mã 6 số") },
                            modifier = Modifier.weight(1f).testTag("pair_code_input")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.pairWirelessAdb(pairPort, pairCode) },
                            modifier = Modifier.testTag("btn_pair_adb")
                        ) {
                            Text("Ghép đôi & Kết nối")
                        }
                        OutlinedButton(
                            onClick = { vm.connectWirelessAdb() },
                            modifier = Modifier.testTag("btn_reconnect_adb")
                        ) {
                            Text("Tự kết nối lại")
                        }
                    }
                    OutlinedButton(onClick = {
                        runCatching {
                            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                        }
                    }) {
                        Text("Mở Tùy chọn nhà phát triển")
                    }
                }
            }
        }
    }
}

@Composable
private fun OptimizeTab(state: MainUiState, vm: MainViewModel) {
    val ctx = LocalContext.current
    var extraPkgs by remember { mutableStateOf("com.zing.zalo,com.facebook.orca") }
    val canApplyGeneral = state.isAdbConnected && state.device.isYear2020OrNewer
    val canFixGms = canApplyGeneral && (state.device.hasGms || state.driver?.gmsCapable == true)

    LazyColumn(
        modifier = Modifier.testTag("optimize_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sửa trễ thông báo GMS / Zalo / Messenger", fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = extraPkgs,
                        onValueChange = { extraPkgs = it },
                        label = { Text("Tên gói app (cách nhau dấu phẩy)") },
                        modifier = Modifier.fillMaxWidth().testTag("notif_pkgs_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = canFixGms,
                            onClick = {
                                val list = extraPkgs.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                vm.fixNotifications(list)
                            },
                            modifier = Modifier.testTag("btn_fix_notifications")
                        ) { Text("Whitelist Doze + AppOps") }

                        val comp = state.driver?.autostartComponent.orEmpty()
                        if (comp.isNotBlank()) {
                            OutlinedButton(onClick = {
                                runCatching {
                                    ctx.startActivity(Intent().setComponent(ComponentName.unflattenFromString(comp)))
                                }
                            }) { Text("Mở Autostart hãng") }
                        }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Chặn quảng cáo không tốn pin (Private DNS)", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = canApplyGeneral,
                            onClick = { vm.applyPrivateDns("dns.adguard-dns.com") },
                            modifier = Modifier.testTag("btn_dns_adguard")
                        ) {
                            Text("AdGuard DNS")
                        }
                        OutlinedButton(
                            enabled = canApplyGeneral,
                            onClick = { vm.applyPrivateDns("security.cloudflare-dns.com") },
                            modifier = Modifier.testTag("btn_dns_cloudflare")
                        ) {
                            Text("Cloudflare")
                        }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Hệ thống, Tiếng Việt & Ngân hàng", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = canApplyGeneral,
                            onClick = { vm.applyAnimationScale("0.5") },
                            modifier = Modifier.testTag("btn_anim_scale")
                        ) {
                            Text("Hoạt ảnh 0.5x")
                        }
                        OutlinedButton(
                            enabled = canApplyGeneral && state.driver?.supportsLocaleForce == true,
                            onClick = { vm.applyLocaleVi() },
                            modifier = Modifier.testTag("btn_force_locale")
                        ) { Text("Ép vi-VN") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = canApplyGeneral,
                            onClick = { vm.runArtDexopt() },
                            modifier = Modifier.testTag("btn_art_dexopt")
                        ) {
                            Text("ART Dexopt")
                        }
                        OutlinedButton(
                            enabled = canApplyGeneral,
                            onClick = { vm.hideAdbForBanking() },
                            modifier = Modifier.testTag("btn_hide_adb")
                        ) {
                            Text("Tắt ADB (Ngân hàng)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DebloatTab(state: MainUiState, vm: MainViewModel) {
    val driver = state.driver
    if (driver == null) {
        Text(
            text = "Chưa có Driver hợp lệ cho thiết bị. Hãy kiểm tra lại ở tab Kết nối.",
            modifier = Modifier.testTag("debloat_no_driver")
        )
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(driver.bloatware) { item ->
            val isDisabled = item.pkg in state.disabledPackages
            val isInstalled = state.installedPackages.isEmpty() || item.pkg in state.installedPackages
            val isActive = isInstalled && !isDisabled
            val isFrozen = item.pkg in state.frozenPackages
            val isRecommended = item.removal.equals("Recommended", ignoreCase = true)
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${item.label} (${item.removal})", fontWeight = FontWeight.SemiBold)
                        Text(item.pkg, style = MaterialTheme.typography.bodySmall)
                        Text(item.desc, style = MaterialTheme.typography.bodySmall)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(
                            enabled = state.isAdbConnected && state.device.isYear2020OrNewer && isActive && isRecommended,
                            onClick = { vm.debloatItem(item) },
                            modifier = Modifier.testTag("btn_debloat_${item.pkg}")
                        ) {
                            Text(
                                when {
                                    !isRecommended -> "Khóa"
                                    isDisabled -> "Đã tắt"
                                    !isInstalled -> "Chưa cài"
                                    else -> "Tắt"
                                }
                            )
                        }
                        OutlinedButton(
                            enabled = state.isAdbConnected && state.device.isYear2020OrNewer && isActive && !isFrozen,
                            onClick = { vm.freezeItem(item) },
                            modifier = Modifier.testTag("btn_freeze_${item.pkg}")
                        ) {
                            Text(if (isFrozen) "Đã đóng băng" else "Đóng băng")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RollbackTab(state: MainUiState, vm: MainViewModel) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Lịch sử Snapshot (Hoàn tác 1 chạm)", fontWeight = FontWeight.Bold) }
        if (state.snapshots.isEmpty()) {
            item { Text("Chưa có thay đổi nào cần hoàn tác.", modifier = Modifier.testTag("rollback_empty")) }
        } else {
            items(state.snapshots) { snap ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${snap.type}: ${snap.target}", fontWeight = FontWeight.SemiBold)
                            Text("Giá trị cũ: ${snap.previousValue}", style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(
                            enabled = state.isAdbConnected,
                            onClick = { vm.rollback(snap) },
                            modifier = Modifier.testTag("btn_rollback_${snap.target}")
                        ) { Text("Hoàn tác") }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Text("Nhật ký thực thi", fontWeight = FontWeight.Bold)
        }
        items(state.logs) { log ->
            Text(log, style = MaterialTheme.typography.bodySmall)
        }
    }
}
