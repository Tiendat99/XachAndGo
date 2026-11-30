package vn.droidtune.adb

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import vn.droidtune.adb.adb.FloatingPairingService
import vn.droidtune.adb.adb.WirelessPairingNotificationService
import vn.droidtune.adb.core.DiagnosticReportBuilder
import vn.droidtune.adb.ui.AdbConnectionPhase
import vn.droidtune.adb.ui.AppLanguage
import vn.droidtune.adb.ui.AppStrings
import vn.droidtune.adb.ui.ApplyPhase
import vn.droidtune.adb.ui.FeatureId
import vn.droidtune.adb.ui.FeatureStatus
import vn.droidtune.adb.ui.LogSeverity
import vn.droidtune.adb.ui.MainUiState
import vn.droidtune.adb.ui.MainViewModel
import vn.droidtune.adb.ui.ThemeMode
import vn.droidtune.adb.ui.UpdateUiState
import vn.droidtune.adb.ui.components.AppUpdateBanner
import vn.droidtune.adb.ui.components.BugReportDialog
import vn.droidtune.adb.ui.components.ErrorAlertBanner
import vn.droidtune.adb.ui.components.FeatureIconBox
import vn.droidtune.adb.ui.components.FeatureStatusBadge
import vn.droidtune.adb.ui.components.KitKatBrandStateBadge
import vn.droidtune.adb.ui.components.KitKatCard
import vn.droidtune.adb.ui.components.KitKatIcons
import vn.droidtune.adb.ui.components.KitKatSectionHeader
import vn.droidtune.adb.ui.components.OperationProgressBanner
import vn.droidtune.adb.ui.components.SpecRow
import vn.droidtune.adb.ui.components.StatusPill
import vn.droidtune.adb.ui.components.SuccessToastBanner
import vn.droidtune.adb.ui.theme.LocalKitKatColors
import vn.droidtune.adb.ui.theme.XachAndGoTheme
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val vm: MainViewModel = viewModel()
            val state by vm.uiState.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (state.themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            DisposableEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.parseColor("#11161D"))
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.parseColor("#F6F9FC"),
                            android.graphics.Color.parseColor("#CBD7E4")
                        )
                    }
                )
                onDispose {}
            }

            XachAndGoTheme(darkTheme = isDarkTheme) {
                DroidTuneApp(vm = vm)
            }
        }
    }
}

@Composable
fun DroidTuneApp(
    vm: MainViewModel = viewModel(),
    overlayPermissionChecker: (Context) -> Boolean = { Settings.canDrawOverlays(it) },
    onToggleFloatingBubble: ((Context, Boolean, AppLanguage) -> Unit)? = null,
    notificationPermissionChecker: (Context) -> Boolean = { hasNotificationPermission(it) },
    onToggleNotificationPairing: ((Context, Boolean, AppLanguage) -> Unit)? = null
) {
    val state by vm.uiState.collectAsState()

    val body: @Composable () -> Unit = {
        DroidTuneAppContent(
            vm = vm,
            state = state,
            overlayPermissionChecker = overlayPermissionChecker,
            onToggleFloatingBubble = onToggleFloatingBubble,
            notificationPermissionChecker = notificationPermissionChecker,
            onToggleNotificationPairing = onToggleNotificationPairing
        )
    }

    // Allows theme toggling both from MainActivity and standalone Compose test harnesses.
    if (state.themeMode == ThemeMode.SYSTEM) {
        body()
    } else {
        XachAndGoTheme(darkTheme = state.themeMode == ThemeMode.DARK) {
            body()
        }
    }
}

@Composable
private fun DroidTuneAppContent(
    vm: MainViewModel,
    state: MainUiState,
    overlayPermissionChecker: (Context) -> Boolean,
    onToggleFloatingBubble: ((Context, Boolean, AppLanguage) -> Unit)?,
    notificationPermissionChecker: (Context) -> Boolean,
    onToggleNotificationPairing: ((Context, Boolean, AppLanguage) -> Unit)?
) {
    val strings = remember(state.language) { AppStrings.of(state.language) }
    val ext = LocalKitKatColors.current
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    vm.syncBubbleAndConnectionState()
                    vm.startPassiveDiscovery()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    vm.stopPassiveDiscovery()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showBugDialog by remember { mutableStateOf(false) }
    var localFeedback by remember { mutableStateOf<String?>(null) }

    val navItems = remember(strings) {
        listOf(
            strings.tabConnect to KitKatIcons.LinkPlug,
            strings.tabOptimize to KitKatIcons.SpeedBolt,
            strings.tabDebloat to KitKatIcons.CleanApps,
            strings.tabRollback to KitKatIcons.HistoryRestore
        )
    }

    if (showBugDialog) {
        BugReportDialog(
            state = state,
            strings = strings,
            onDismiss = { showBugDialog = false },
            onSubmitToGithub = { _, fullReport, issueUrl ->
                copyToClipboard(ctx, fullReport)
                localFeedback = strings.copiedLogsToast
                showBugDialog = false
                openUrlInBrowser(ctx, issueUrl)
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = ext.headerContainer) {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            KitKatBrandStateBadge(
                                isConnected = state.isAdbConnected,
                                phase = state.adbConnectionPhase,
                                isBusy = state.isBusy || state.operationProgress != null,
                                appliedPercent = state.appliedPercent,
                                size = 34.dp,
                                modifier = Modifier.testTag("brand_state_badge")
                            )
                            Column {
                                Text(
                                    text = strings.appTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ext.headerOnContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("topbar_title")
                                )
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME} • ${strings.adbPhaseLabel(state.adbConnectionPhase)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = ext.holoCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        val pillBg = when {
                            state.isAdbConnected -> if (ext.isDark) Color(0xFF14532D) else Color(0xFF15803D)
                            state.adbConnectionPhase == AdbConnectionPhase.ERROR -> if (ext.isDark) Color(0xFF4C1419) else Color(0xFFB91C1C)
                            else -> if (ext.isDark) Color(0xFF3F2B0D) else Color(0xFFB45309)
                        }
                        val pillDot = when {
                            state.isAdbConnected -> Color(0xFF4ADE80)
                            state.adbConnectionPhase == AdbConnectionPhase.ERROR -> Color(0xFFFCA5A5)
                            else -> Color(0xFFFDE047)
                        }
                        val pillText = if (state.isAdbConnected) strings.topStatusConnected else strings.topStatusDisconnected
                        StatusPill(
                            text = pillText,
                            containerColor = pillBg,
                            contentColor = Color.White,
                            dotColor = pillDot,
                            modifier = Modifier
                                .clickable { selectedTab = 0 }
                                .testTag("adb_status_pill")
                        )

                        if (state.isAdbConnected) {
                            StatusPill(
                                text = "${state.appliedPercent}%",
                                containerColor = ext.headerControlBg,
                                contentColor = if (state.appliedPercent >= 100) ext.successContent else ext.holoCyan,
                                modifier = Modifier
                                    .clickable { selectedTab = 1 }
                                    .testTag("topbar_percent_pill")
                            )
                        }

                        IconButton(
                            onClick = { vm.toggleThemeMode(currentlyDark = ext.isDark) },
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(ext.headerControlBg)
                                .testTag("btn_theme_toggle")
                        ) {
                            Icon(
                                imageVector = if (ext.isDark) KitKatIcons.SunLight else KitKatIcons.MoonDark,
                                contentDescription = strings.toggleThemeDesc,
                                tint = ext.holoCyan,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = ext.headerControlBg,
                            modifier = Modifier
                                .clickable {
                                    val next = if (state.language == AppLanguage.VI) AppLanguage.EN else AppLanguage.VI
                                    vm.setLanguage(next)
                                }
                                .testTag("btn_lang_toggle")
                        ) {
                            Text(
                                text = strings.switchLangLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.holoCyan,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }

                        IconButton(
                            onClick = { showBugDialog = true },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("btn_topbar_bug_report")
                        ) {
                            Icon(
                                imageVector = KitKatIcons.BugReport,
                                contentDescription = strings.errorSendGithub,
                                tint = ext.headerOnContainer,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    // Signature Android 4.4 KitKat Holo Cyan 2dp bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(ext.holoCyan)
                    )
                    if (state.isBusy && state.operationProgress == null) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = ext.holoCyan,
                            trackColor = ext.headerContainer
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (!state.device.isTablet) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(ext.cardBorder)
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("phone_nav_bar")
                    ) {
                        navItems.forEachIndexed { idx, (label, icon) ->
                            NavigationBarItem(
                                selected = selectedTab == idx,
                                onClick = { selectedTab = idx },
                                icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp)) },
                                label = {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("nav_tab_$idx")
                            )
                        }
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
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxHeight()
                        .testTag("tablet_nav_rail")
                ) {
                    Spacer(Modifier.height(8.dp))
                    navItems.forEachIndexed { idx, (label, icon) ->
                        NavigationRailItem(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            icon = { Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp)) },
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("nav_tab_$idx")
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Global KitKat Loading & Percentage Banner
                state.operationProgress?.let { opProgress ->
                    OperationProgressBanner(progress = opProgress)
                }

                // Global Update Banner
                AppUpdateBanner(
                    updateState = state.updateState,
                    strings = strings,
                    onDownload = { vm.downloadUpdate(it) },
                    onInstall = { apkFile ->
                        val installed = installDownloadedApk(ctx, apkFile)
                        if (!installed) {
                            localFeedback = strings.updateInstallPermissionNeeded
                        }
                    },
                    onOpenBrowser = { url -> openUrlInBrowser(ctx, url) },
                    onDismiss = { vm.dismissUpdateBanner() }
                )

                // Global Error Banner
                state.activeError?.let { errorInfo ->
                    ErrorAlertBanner(
                        error = errorInfo,
                        strings = strings,
                        onReportGithub = { showBugDialog = true },
                        onDismiss = { vm.clearError() }
                    )
                }

                // Global Success / Toast Banner
                val successMsg = localFeedback ?: state.lastSuccessBanner
                if (successMsg != null) {
                    SuccessToastBanner(
                        message = successMsg,
                        onDismiss = {
                            localFeedback = null
                            vm.clearSuccessBanner()
                        }
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab) {
                        0 -> ConnectTab(
                            state = state,
                            strings = strings,
                            vm = vm,
                            overlayPermissionChecker = overlayPermissionChecker,
                            onToggleFloatingBubble = onToggleFloatingBubble,
                            notificationPermissionChecker = notificationPermissionChecker,
                            onToggleNotificationPairing = onToggleNotificationPairing,
                            onGoToOptimize = { selectedTab = 1 },
                            onOpenBrowser = { openUrlInBrowser(ctx, it) },
                            onInstallApk = { apk ->
                                if (!installDownloadedApk(ctx, apk)) {
                                    localFeedback = strings.updateInstallPermissionNeeded
                                }
                            }
                        )
                        1 -> OptimizeTab(
                            state = state,
                            strings = strings,
                            vm = vm,
                            onGoToConnect = { selectedTab = 0 }
                        )
                        2 -> DebloatTab(state = state, strings = strings, vm = vm)
                        3 -> RollbackTab(
                            state = state,
                            strings = strings,
                            vm = vm,
                            onOpenBugDialog = { showBugDialog = true },
                            onCopyLogs = {
                                val report = DiagnosticReportBuilder.buildFullReport(state)
                                copyToClipboard(ctx, report)
                                localFeedback = strings.copiedLogsToast
                            },
                            onShareLogs = {
                                val report = DiagnosticReportBuilder.buildFullReport(state)
                                shareDiagnosticReport(ctx, report)
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectTab(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    overlayPermissionChecker: (Context) -> Boolean,
    onToggleFloatingBubble: ((Context, Boolean, AppLanguage) -> Unit)?,
    notificationPermissionChecker: (Context) -> Boolean,
    onToggleNotificationPairing: ((Context, Boolean, AppLanguage) -> Unit)?,
    onGoToOptimize: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onInstallApk: (File) -> Unit
) {
    val ctx = LocalContext.current
    val ext = LocalKitKatColors.current
    var pairPort by rememberSaveable { mutableStateOf("") }
    var pairCode by rememberSaveable { mutableStateOf("") }
    var userEditedPort by rememberSaveable { mutableStateOf(false) }
    var driverUrl by remember(state.driverBaseUrl) { mutableStateOf(state.driverBaseUrl) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }

    // Auto-fill mDNS-discovered pairing port unless the user typed one manually
    LaunchedEffect(state.discoveredPairingPort) {
        val detected = state.discoveredPairingPort
        if (detected != null && !userEditedPort && pairPort.isBlank()) {
            pairPort = detected.toString()
        }
    }

    val startNotifPairingAction = {
        if (onToggleNotificationPairing != null) {
            onToggleNotificationPairing(ctx, true, state.language)
        } else {
            ContextCompat.startForegroundService(
                ctx,
                WirelessPairingNotificationService.startIntent(ctx, state.language)
            )
            runCatching {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
            }
        }
        vm.notifyNotificationPairingStarted()
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startNotifPairingAction()
        } else {
            vm.reportNotificationPermissionNeeded()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp)
            .testTag("connect_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Card 1: Wireless ADB Hub
        run {
            val accent = when {
                state.isAdbConnected -> ext.successContent
                state.adbConnectionPhase == AdbConnectionPhase.ERROR -> ext.errorContent
                else -> ext.holoCyan
            }
            KitKatCard(accentColor = accent) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.size(38.dp),
                        shape = MaterialTheme.shapes.small,
                        color = if (state.isAdbConnected) ext.successContainer else MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isAdbConnected) KitKatIcons.CheckCircle else KitKatIcons.WifiAdb,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.sectionWirelessAdb,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (state.isAdbConnected) {
                                strings.adbReadySummary(state.installedPackages.size)
                            } else {
                                strings.adbNeedPairHint
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        text = if (state.isAdbConnected) strings.statusConnected else strings.statusDisconnected,
                        containerColor = if (state.isAdbConnected) ext.successContainer else ext.warningContainer,
                        contentColor = if (state.isAdbConnected) ext.successContent else ext.warningContent,
                        dotColor = if (state.isAdbConnected) ext.successContent else ext.warningContent
                    )
                }

                if (!state.isAdbConnected) {
                    // Live mDNS auto-discovery status banner
                    val discoveryText = when {
                        state.discoveredConnectPort != null -> strings.adbDetectedConnectPort(state.discoveredConnectPort)
                        state.discoveredPairingPort != null -> strings.adbDetectedPairingPort(state.discoveredPairingPort)
                        else -> strings.adbScanningServices
                    }
                    val discoveryDetected = state.discoveredConnectPort != null || state.discoveredPairingPort != null
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (discoveryDetected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = if (discoveryDetected) BorderStroke(1.dp, ext.holoCyan.copy(alpha = 0.65f)) else null
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = KitKatIcons.WifiAdb,
                                contentDescription = null,
                                tint = if (discoveryDetected) ext.holoCyan else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = discoveryText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (discoveryDetected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (discoveryDetected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Primary Shizuku-style Notification Quick Pair (No Overlay permission needed!)
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, ext.holoCyan.copy(alpha = 0.65f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = strings.quickPairNotifDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            if (state.isNotificationPairingActive) {
                                StatusPill(
                                    text = strings.quickPairNotifActiveBadge,
                                    containerColor = ext.successContainer,
                                    contentColor = ext.successContent,
                                    dotColor = ext.successContent,
                                    modifier = Modifier.testTag("notif_pair_active_badge")
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (state.hasPairedPreviously || state.discoveredConnectPort != null) {
                                    Button(
                                        onClick = { vm.connectWirelessAdb() },
                                        enabled = !state.isBusy,
                                        modifier = Modifier.testTag("btn_reconnect_adb")
                                    ) {
                                        Text(strings.btnReconnectAdb)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (state.isNotificationPairingActive) {
                                                if (onToggleNotificationPairing != null) {
                                                    onToggleNotificationPairing(ctx, false, state.language)
                                                } else {
                                                    ctx.startService(WirelessPairingNotificationService.stopIntent(ctx))
                                                }
                                            } else if (!notificationPermissionChecker(ctx) &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                            ) {
                                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                startNotifPairingAction()
                                            }
                                        },
                                        modifier = Modifier.testTag("btn_quick_pair_notification")
                                    ) {
                                        Text(
                                            if (state.isNotificationPairingActive) {
                                                strings.btnStopQuickPairNotif
                                            } else {
                                                strings.btnQuickPairNotif
                                            }
                                        )
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            if (state.isNotificationPairingActive) {
                                                if (onToggleNotificationPairing != null) {
                                                    onToggleNotificationPairing(ctx, false, state.language)
                                                } else {
                                                    ctx.startService(WirelessPairingNotificationService.stopIntent(ctx))
                                                }
                                            } else if (!notificationPermissionChecker(ctx) &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                            ) {
                                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                startNotifPairingAction()
                                            }
                                        },
                                        modifier = Modifier.testTag("btn_quick_pair_notification")
                                    ) {
                                        Text(
                                            if (state.isNotificationPairingActive) {
                                                strings.btnStopQuickPairNotif
                                            } else {
                                                strings.btnQuickPairNotif
                                            }
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { vm.connectWirelessAdb() },
                                        enabled = !state.isBusy,
                                        modifier = Modifier.testTag("btn_reconnect_adb")
                                    ) {
                                        Text(strings.btnReconnectAdb)
                                    }
                                }
                            }
                        }
                    }

                    // Alternative Methods: Floating Bubble (MIUI/HyperOS) & Manual Split-Screen Input
                    KitKatSectionHeader(title = strings.labelAltMethodsToggle)

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = strings.bubbleHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (state.isFloatingBubbleActive) {
                                        if (onToggleFloatingBubble != null) {
                                            onToggleFloatingBubble(ctx, false, state.language)
                                        } else {
                                            ctx.startService(FloatingPairingService.stopIntent(ctx))
                                        }
                                    } else if (!overlayPermissionChecker(ctx)) {
                                        vm.reportOverlayPermissionNeeded()
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:${ctx.packageName}")
                                                )
                                            )
                                        }
                                    } else {
                                        if (onToggleFloatingBubble != null) {
                                            onToggleFloatingBubble(ctx, true, state.language)
                                        } else {
                                            ContextCompat.startForegroundService(
                                                ctx,
                                                FloatingPairingService.startIntent(
                                                    context = ctx,
                                                    language = state.language,
                                                    startExpanded = false
                                                )
                                            )
                                            runCatching {
                                                ctx.startActivity(
                                                    Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                                )
                                            }
                                        }
                                        vm.notifyFloatingBubbleStarted()
                                    }
                                },
                                modifier = Modifier.testTag("btn_floating_bubble")
                            ) {
                                Text(
                                    if (state.isFloatingBubbleActive) {
                                        strings.btnStopBubble
                                    } else {
                                        strings.btnStartBubbleAndSettings
                                    }
                                )
                            }
                            if (state.isFloatingBubbleActive) {
                                StatusPill(
                                    text = strings.bubbleActiveBadge,
                                    containerColor = ext.successContainer,
                                    contentColor = ext.successContent,
                                    dotColor = ext.successContent,
                                    modifier = Modifier.testTag("bubble_active_badge")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = pairPort,
                                onValueChange = {
                                    userEditedPort = true
                                    pairPort = it.filter { ch -> ch.isDigit() || ch == ':' || ch == '.' }.take(24)
                                },
                                label = { Text(strings.labelPairPort, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pair_port_input")
                            )
                            OutlinedTextField(
                                value = pairCode,
                                onValueChange = { pairCode = it.filter { ch -> ch.isDigit() }.take(6) },
                                label = { Text(strings.labelPairCode, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pair_code_input")
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { vm.pairWirelessAdb(pairPort, pairCode) },
                                enabled = !state.isBusy,
                                modifier = Modifier.testTag("btn_pair_adb")
                            ) {
                                Text(strings.btnPairAndConnect)
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                                    }
                                }
                            ) {
                                Text(strings.btnOpenDevOptions)
                            }
                        }
                    }
                } else {
                    // Connected quick summary + 1-tap jump to Optimize
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ext.successContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, ext.successContent.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.optimizePercentSummary(
                                    state.appliedPercent,
                                    state.coreAppliedCount,
                                    state.coreTotalCount
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ext.successContent,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onGoToOptimize) {
                                Text(strings.tabOptimize)
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { vm.refreshDeviceStatus() },
                            enabled = !state.isBusy,
                            modifier = Modifier.testTag("btn_refresh_status")
                        ) {
                            Icon(
                                imageVector = KitKatIcons.RefreshIcon,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(strings.btnRefreshStatus)
                        }
                        OutlinedButton(
                            onClick = { vm.connectWirelessAdb() },
                            enabled = !state.isBusy,
                            modifier = Modifier.testTag("btn_reconnect_adb")
                        ) {
                            Text(strings.btnReconnectAdb)
                        }
                    }
                }
            }
        }

        // Card 2: Device & Driver Profile
        run {
            KitKatCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.sectionDeviceAndDriver,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        text = if (state.device.isYear2020OrNewer) strings.labelYearPassed else strings.labelYearFailed,
                        containerColor = if (state.device.isYear2020OrNewer) ext.successContainer else ext.errorContainer,
                        contentColor = if (state.device.isYear2020OrNewer) ext.successContent else ext.errorContent,
                        modifier = Modifier.testTag("device_year_status")
                    )
                }

                HorizontalDivider(color = ext.cardBorder)

                val formLabel = if (state.device.isTablet) strings.labelFormFactorTablet else strings.labelFormFactorPhone
                SpecRow(
                    label = strings.labelDeviceModel,
                    value = "${state.device.manufacturer} ${state.device.model} ($formLabel)"
                )
                SpecRow(
                    label = strings.labelAndroidSdk,
                    value = "SDK ${state.device.sdkInt} (API ${state.device.firstApiLevel})"
                )
                SpecRow(
                    label = strings.labelRomRegion,
                    value = strings.romRegionLabel(state.device.romRegion)
                )
                SpecRow(
                    label = strings.labelGmsStatus,
                    value = strings.gmsLabel(state.device)
                )

                val driverDisplay = when {
                    !state.device.isYear2020OrNewer -> strings.statusBlockedPre2020
                    state.driver != null -> {
                        val src = if (state.driver.fromCache) {
                            if (strings.language == AppLanguage.VI) "bộ nhớ đệm" else "cached"
                        } else {
                            "GitHub"
                        }
                        "${state.driver.brand} ($src)"
                    }
                    else -> state.driverStatus
                }
                SpecRow(
                    label = strings.labelDriverProfile,
                    value = driverDisplay,
                    modifier = Modifier.testTag("driver_status_text")
                )

                if (state.driver != null && state.driver.limitations.isNotEmpty()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = strings.labelDriverNotes,
                                style = MaterialTheme.typography.labelLarge
                            )
                            state.driver.limitations.forEach { note ->
                                Text("• $note", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                TextButton(
                    onClick = { showAdvanced = !showAdvanced },
                    modifier = Modifier.testTag("btn_advanced_config")
                ) {
                    Text(if (showAdvanced) "▲ ${strings.labelAdvancedConfig}" else "▼ ${strings.labelAdvancedConfig}")
                }

                if (showAdvanced) {
                    OutlinedTextField(
                        value = driverUrl,
                        onValueChange = {
                            driverUrl = it
                            vm.updateDriverBaseUrl(it)
                        },
                        label = { Text(strings.labelDriverSourceUrl) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("driver_url_input")
                    )
                    OutlinedButton(
                        onClick = { vm.loadDriver(driverUrl) },
                        modifier = Modifier.testTag("btn_reload_driver")
                    ) {
                        Text(strings.btnReloadDriver)
                    }
                }
            }
        }

        // Card 3: App Self-Update via GitHub Releases
        run {
            KitKatCard {
                Text(strings.sectionAppUpdate, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = strings.currentVersionLabel(BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when (val upd = state.updateState) {
                    UpdateUiState.Checking -> Text(
                        text = strings.updateChecking,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    is UpdateUiState.UpToDate -> Text(
                        text = strings.updateUpToDate(upd.latestVersion),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.successContent
                    )
                    is UpdateUiState.Error -> Text(
                        text = upd.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.errorContent
                    )
                    is UpdateUiState.Available -> Text(
                        text = strings.updateAvailableTitle(upd.release.versionTag),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                    is UpdateUiState.Downloading -> {
                        val pct = (upd.progress * 100).toInt().coerceIn(0, 100)
                        Text(strings.updateDownloading(pct), style = MaterialTheme.typography.bodySmall)
                    }
                    is UpdateUiState.ReadyToInstall -> Text(
                        text = strings.updateReadyInstall,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.successContent
                    )
                    UpdateUiState.Idle -> Unit
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { vm.checkForUpdates(userInitiated = true) },
                        enabled = state.updateState !is UpdateUiState.Checking && state.updateState !is UpdateUiState.Downloading,
                        modifier = Modifier.testTag("btn_update_check")
                    ) {
                        Icon(
                            imageVector = KitKatIcons.UpdateDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(strings.updateCheckNow)
                    }

                    when (val upd = state.updateState) {
                        is UpdateUiState.Available -> {
                            Button(onClick = { vm.downloadUpdate(upd.release) }) {
                                Text(strings.updateDownloadInstall)
                            }
                            if (upd.release.htmlUrl.isNotBlank()) {
                                OutlinedButton(onClick = { onOpenBrowser(upd.release.htmlUrl) }) {
                                    Text(strings.updateOpenBrowser)
                                }
                            }
                        }
                        is UpdateUiState.ReadyToInstall -> {
                            Button(onClick = { onInstallApk(upd.apkFile) }) {
                                Text(strings.updateReadyInstall)
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptimizeTab(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    onGoToConnect: () -> Unit
) {
    val ctx = LocalContext.current
    val ext = LocalKitKatColors.current
    var extraPkgs by rememberSaveable { mutableStateOf("com.zing.zalo,com.facebook.orca") }
    var showNotifEditor by rememberSaveable { mutableStateOf(false) }
    var includeArtInOneTap by rememberSaveable { mutableStateOf(false) }

    val canApplyGeneral = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy
    val canFixGms = canApplyGeneral && (state.device.hasGms || state.driver?.gmsCapable == true)

    val appliedPercent = state.appliedPercent
    val appliedCore = state.coreAppliedCount
    val totalCore = state.coreTotalCount

    LazyColumn(
        modifier = Modifier.testTag("optimize_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        // 1-Tap Hero Summary + Percentage Card
        item {
            val heroAccent = if (appliedPercent >= 100) ext.successContent else ext.holoCyan
            KitKatCard(
                accentColor = heroAccent,
                modifier = Modifier.testTag("optimize_summary_card")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(strings.optimizeSummaryTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = strings.optimizePercentSummary(appliedPercent, appliedCore, totalCore),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (appliedPercent >= 100) ext.successContainer else MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, heroAccent.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "$appliedPercent%",
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 18.sp
                            ),
                            color = if (appliedPercent >= 100) ext.successContent else ext.holoCyan,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("optimize_percent_badge")
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { (appliedPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = heroAccent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )

                if (!state.isAdbConnected) {
                    Text(
                        text = strings.optimizeNeedAdbHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.warningContent
                    )
                    OutlinedButton(onClick = onGoToConnect) {
                        Text(strings.tabConnect)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            enabled = canApplyGeneral,
                            onClick = {
                                val list = extraPkgs.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                vm.applyAllRecommended(list, includeArt = includeArtInOneTap)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (appliedPercent >= 100) ext.successContent else MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_apply_all")
                        ) {
                            Icon(
                                imageVector = if (appliedPercent >= 100) KitKatIcons.CheckCircle else KitKatIcons.SpeedBolt,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (appliedPercent >= 100) strings.btnApplyAllDone else strings.btnApplyAllOneTap,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        FilterChip(
                            selected = includeArtInOneTap,
                            onClick = { includeArtInOneTap = !includeArtInOneTap },
                            enabled = canApplyGeneral,
                            label = { Text("+ART", maxLines = 1) },
                            modifier = Modifier.testTag("chip_include_art")
                        )
                    }
                }
            }
        }

        item {
            KitKatSectionHeader(
                title = strings.sectionCoreTweaks,
                trailingText = "$appliedCore/$totalCore"
            )
        }

        // 1. Notifications
        item {
            val status = state.featureStatuses[FeatureId.NOTIFICATIONS] ?: FeatureStatus()
            FeatureCardShell(
                title = strings.featNotifTitle,
                description = strings.featNotifDesc,
                icon = KitKatIcons.BellNotif,
                status = status,
                featureId = FeatureId.NOTIFICATIONS,
                strings = strings
            ) {
                if (showNotifEditor) {
                    OutlinedTextField(
                        value = extraPkgs,
                        onValueChange = { extraPkgs = it },
                        label = { Text(strings.featNotifInputLabel) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("notif_pkgs_input")
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = canFixGms,
                        onClick = {
                            val list = extraPkgs.split(",").map { it.trim() }.filter { it.isNotBlank() }
                            vm.fixNotifications(list)
                        },
                        modifier = Modifier.testTag("btn_fix_notifications")
                    ) {
                        Text(strings.btnApplyNotif)
                    }

                    TextButton(onClick = { showNotifEditor = !showNotifEditor }) {
                        Text(strings.btnCustomizeNotifPkgs)
                    }

                    val comp = state.driver?.autostartComponent.orEmpty()
                    if (comp.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    ctx.startActivity(Intent().setComponent(ComponentName.unflattenFromString(comp)))
                                }
                            }
                        ) {
                            Text(strings.btnOpenAutostart)
                        }
                    }
                }
            }
        }

        // 2. Private DNS
        item {
            val status = state.featureStatuses[FeatureId.PRIVATE_DNS] ?: FeatureStatus()
            FeatureCardShell(
                title = strings.featDnsTitle,
                description = strings.featDnsDesc,
                icon = KitKatIcons.ShieldDns,
                status = status,
                featureId = FeatureId.PRIVATE_DNS,
                strings = strings
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = canApplyGeneral,
                        onClick = { vm.applyPrivateDns("dns.adguard-dns.com") },
                        modifier = Modifier.testTag("btn_dns_adguard")
                    ) {
                        Text(strings.btnDnsAdguard)
                    }
                    OutlinedButton(
                        enabled = canApplyGeneral,
                        onClick = { vm.applyPrivateDns("security.cloudflare-dns.com") },
                        modifier = Modifier.testTag("btn_dns_cloudflare")
                    ) {
                        Text(strings.btnDnsCloudflare)
                    }
                    TextButton(
                        enabled = canApplyGeneral,
                        onClick = { vm.applyPrivateDns("") },
                        modifier = Modifier.testTag("btn_dns_reset")
                    ) {
                        Text(strings.btnDnsReset)
                    }
                }
            }
        }

        // 3. Animation Scale
        item {
            val status = state.featureStatuses[FeatureId.ANIMATION_SCALE] ?: FeatureStatus()
            FeatureCardShell(
                title = strings.featAnimTitle,
                description = strings.featAnimDesc,
                icon = KitKatIcons.SpeedBolt,
                status = status,
                featureId = FeatureId.ANIMATION_SCALE,
                strings = strings
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = canApplyGeneral,
                        onClick = { vm.applyAnimationScale("0.5") },
                        modifier = Modifier.testTag("btn_anim_scale")
                    ) {
                        Text(strings.btnAnimFast)
                    }
                    OutlinedButton(
                        enabled = canApplyGeneral,
                        onClick = { vm.applyAnimationScale("1.0") },
                        modifier = Modifier.testTag("btn_anim_default")
                    ) {
                        Text(strings.btnAnimDefault)
                    }
                }
            }
        }

        // 4. Force Vietnamese Locale
        item {
            val status = state.featureStatuses[FeatureId.FORCE_LOCALE_VI] ?: FeatureStatus()
            FeatureCardShell(
                title = strings.featLocaleTitle,
                description = strings.featLocaleDesc,
                icon = KitKatIcons.GlobeLocale,
                status = status,
                featureId = FeatureId.FORCE_LOCALE_VI,
                strings = strings
            ) {
                Button(
                    enabled = canApplyGeneral && state.driver?.supportsLocaleForce == true,
                    onClick = { vm.applyLocaleVi() },
                    modifier = Modifier.testTag("btn_force_locale")
                ) {
                    Text(strings.btnApplyLocaleVi)
                }
            }
        }

        item {
            KitKatSectionHeader(title = strings.sectionExtraTools)
        }

        // 5. ART Dexopt
        item {
            val status = state.featureStatuses[FeatureId.ART_DEXOPT] ?: FeatureStatus()
            FeatureCardShell(
                title = strings.featArtTitle,
                description = strings.featArtDesc,
                icon = KitKatIcons.CpuChip,
                status = status,
                featureId = FeatureId.ART_DEXOPT,
                strings = strings
            ) {
                OutlinedButton(
                    enabled = canApplyGeneral,
                    onClick = { vm.runArtDexopt() },
                    modifier = Modifier.testTag("btn_art_dexopt")
                ) {
                    Text(strings.btnRunArt)
                }
            }
        }

        // 6. Hide ADB for Banking
        item {
            val status = state.featureStatuses[FeatureId.BANKING_HIDE_ADB] ?: FeatureStatus()
            FeatureCardShell(
                title = strings.featBankingTitle,
                description = strings.featBankingDesc,
                icon = KitKatIcons.BankLock,
                status = status,
                featureId = FeatureId.BANKING_HIDE_ADB,
                strings = strings
            ) {
                OutlinedButton(
                    enabled = canApplyGeneral,
                    onClick = { vm.hideAdbForBanking() },
                    modifier = Modifier.testTag("btn_hide_adb")
                ) {
                    Text(strings.btnHideAdb)
                }
            }
        }
    }
}

@Composable
private fun FeatureCardShell(
    title: String,
    description: String,
    icon: ImageVector,
    status: FeatureStatus,
    featureId: FeatureId,
    strings: AppStrings,
    content: @Composable () -> Unit
) {
    val ext = LocalKitKatColors.current
    val accent = when (status.phase) {
        ApplyPhase.APPLIED -> ext.successContent
        ApplyPhase.APPLYING -> ext.holoCyan
        ApplyPhase.FAILED -> ext.errorContent
        else -> null
    }
    KitKatCard(accentColor = accent) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            FeatureIconBox(
                icon = icon,
                phase = status.phase
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall
                )
                FeatureStatusBadge(
                    status = status,
                    strings = strings,
                    modifier = Modifier.testTag("feature_status_${featureId.name}")
                )
            }
        }
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (status.phase == ApplyPhase.FAILED && status.detail.isNotBlank()) {
            Text(
                text = status.detail,
                style = MaterialTheme.typography.bodySmall,
                color = ext.errorContent
            )
        }
        content()
    }
}

private enum class DebloatFilter {
    ALL,
    RECOMMENDED,
    DISABLED,
    FROZEN
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DebloatTab(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel
) {
    val ext = LocalKitKatColors.current
    val driver = state.driver
    if (driver == null) {
        KitKatCard {
            Text(
                text = strings.debloatNoDriver,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("debloat_no_driver")
            )
        }
        return
    }

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(DebloatFilter.ALL) }

    val filtered = remember(driver.bloatware, query, filter, state.disabledPackages, state.frozenPackages) {
        val q = query.trim().lowercase()
        driver.bloatware.filter { item ->
            val matchesQuery = q.isEmpty() ||
                item.label.lowercase().contains(q) ||
                item.pkg.lowercase().contains(q) ||
                item.desc.lowercase().contains(q)
            val matchesFilter = when (filter) {
                DebloatFilter.ALL -> true
                DebloatFilter.RECOMMENDED -> item.removal.equals("Recommended", ignoreCase = true)
                DebloatFilter.DISABLED -> item.pkg in state.disabledPackages
                DebloatFilter.FROZEN -> item.pkg in state.frozenPackages
            }
            matchesQuery && matchesFilter
        }
    }

    LazyColumn(
        modifier = Modifier.testTag("debloat_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            val candidates = state.recommendedDebloatCandidatesCount
            val totalRec = state.recommendedDebloatTotalCount
            val doneRec = state.recommendedDebloatAppliedCount
            val pctRec = state.debloatRecommendedPercent
            KitKatCard(accentColor = if (pctRec >= 100 && totalRec > 0) ext.successContent else ext.holoCyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.debloatProgressLabel(pctRec, doneRec, totalRec),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        text = "$pctRec%",
                        containerColor = if (pctRec >= 100 && totalRec > 0) ext.successContainer else MaterialTheme.colorScheme.primaryContainer,
                        contentColor = if (pctRec >= 100 && totalRec > 0) ext.successContent else ext.holoCyan
                    )
                }
                LinearProgressIndicator(
                    progress = { (pctRec / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = if (pctRec >= 100 && totalRec > 0) ext.successContent else ext.holoCyan
                )
                Button(
                    enabled = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy && candidates > 0,
                    onClick = { vm.debloatAllRecommended() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn_debloat_all_recommended")
                ) {
                    Text(strings.btnDebloatAllRecommended(candidates))
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(strings.debloatSearchHint) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("debloat_search_input")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = filter == DebloatFilter.ALL,
                        onClick = { filter = DebloatFilter.ALL },
                        label = { Text(strings.filterAll) },
                        modifier = Modifier.testTag("filter_chip_all")
                    )
                    FilterChip(
                        selected = filter == DebloatFilter.RECOMMENDED,
                        onClick = { filter = DebloatFilter.RECOMMENDED },
                        label = { Text(strings.filterRecommended) },
                        modifier = Modifier.testTag("filter_chip_recommended")
                    )
                    FilterChip(
                        selected = filter == DebloatFilter.DISABLED,
                        onClick = { filter = DebloatFilter.DISABLED },
                        label = { Text(strings.filterDisabled) },
                        modifier = Modifier.testTag("filter_chip_disabled")
                    )
                    FilterChip(
                        selected = filter == DebloatFilter.FROZEN,
                        onClick = { filter = DebloatFilter.FROZEN },
                        label = { Text(strings.filterFrozen) },
                        modifier = Modifier.testTag("filter_chip_frozen")
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                KitKatCard {
                    Text(strings.debloatEmptyFilter, style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            itemsIndexed(filtered, key = { idx, item -> "${idx}_${item.pkg}" }) { _, item ->
                val isDisabled = item.pkg in state.disabledPackages
                val isInstalled = state.installedPackages.isEmpty() || item.pkg in state.installedPackages
                val isActive = isInstalled && !isDisabled
                val isFrozen = item.pkg in state.frozenPackages
                val isRecommended = item.removal.equals("Recommended", ignoreCase = true)

                KitKatCard(accentColor = if (isDisabled) ext.successContent else null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        StatusPill(
                            text = strings.tierLabel(item.removal),
                            containerColor = if (isRecommended) ext.successContainer else ext.warningContainer,
                            contentColor = if (isRecommended) ext.successContent else ext.warningContent
                        )
                    }

                    Text(
                        text = item.pkg,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (item.desc.isNotBlank()) {
                        Text(
                            text = item.desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy && isActive && isRecommended,
                            onClick = { vm.debloatItem(item) },
                            modifier = Modifier.testTag("btn_debloat_${item.pkg}")
                        ) {
                            Text(
                                when {
                                    !isRecommended -> strings.btnLockedTier
                                    isDisabled -> strings.btnDisabledApp
                                    !isInstalled -> strings.btnNotInstalledApp
                                    else -> strings.btnDisableApp
                                }
                            )
                        }
                        OutlinedButton(
                            enabled = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy && isActive && !isFrozen,
                            onClick = { vm.freezeItem(item) },
                            modifier = Modifier.testTag("btn_freeze_${item.pkg}")
                        ) {
                            Text(if (isFrozen) strings.btnFrozenApp else strings.btnFreezeApp)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RollbackTab(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    onOpenBugDialog: () -> Unit,
    onCopyLogs: () -> Unit,
    onShareLogs: () -> Unit
) {
    val ext = LocalKitKatColors.current
    LazyColumn(
        modifier = Modifier.testTag("rollback_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            Text(strings.sectionRollback, style = MaterialTheme.typography.titleMedium)
        }

        if (state.snapshots.isEmpty()) {
            item {
                KitKatCard {
                    Text(
                        text = strings.rollbackEmpty,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("rollback_empty")
                    )
                }
            }
        } else {
            items(state.snapshots, key = { "${it.type}_${it.target}" }) { snap ->
                KitKatCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            StatusPill(
                                text = strings.snapshotTypeLabel(snap.type),
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = snap.target,
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace)
                            )
                            Text(
                                text = strings.rollbackOldValue(snap.previousValue),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            enabled = state.isAdbConnected && !state.isBusy,
                            onClick = { vm.rollback(snap) },
                            modifier = Modifier.testTag("btn_rollback_${snap.target}")
                        ) {
                            Text(strings.btnRollbackOneTap)
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            KitKatSectionHeader(title = strings.sectionLogsAndReport)
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenBugDialog,
                    modifier = Modifier.testTag("btn_report_github")
                ) {
                    Icon(
                        imageVector = KitKatIcons.BugReport,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(strings.btnReportGithub)
                }
                OutlinedButton(
                    onClick = onCopyLogs,
                    modifier = Modifier.testTag("btn_copy_logs")
                ) {
                    Text(strings.btnCopyLogs)
                }
                OutlinedButton(
                    onClick = onShareLogs,
                    modifier = Modifier.testTag("btn_share_logs")
                ) {
                    Text(strings.btnShareLogs)
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = ext.terminalContainer,
                border = BorderStroke(1.dp, ext.cardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(ext.holoCyan.copy(alpha = 0.7f))
                    )
                    if (state.logEntries.isEmpty() && state.logs.isEmpty()) {
                        Text(
                            text = strings.logsEmpty,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = ext.terminalText.copy(alpha = 0.7f)
                        )
                    } else {
                        state.logEntries.forEach { entry ->
                            val lineColor = when (entry.severity) {
                                LogSeverity.SUCCESS -> Color(0xFF4ADE80)
                                LogSeverity.ERROR -> Color(0xFFF87171)
                                LogSeverity.WARNING -> Color(0xFFFBBF24)
                                LogSeverity.INFO -> ext.holoCyan
                            }
                            Text(
                                text = entry.formattedLine(),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = lineColor
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun copyToClipboard(context: Context, text: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Xach & Go Diagnostic Log", text))
    }
}

private fun openUrlInBrowser(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

private fun shareDiagnosticReport(context: Context, report: String) {
    runCatching {
        val file = DiagnosticReportBuilder.writeReportFile(context, report)
        val intent = if (file != null) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Xach & Go Diagnostic Log")
                putExtra(Intent.EXTRA_TEXT, report)
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Xach & Go Diagnostic Log")
                putExtra(Intent.EXTRA_TEXT, report)
            }
        }
        context.startActivity(Intent.createChooser(intent, "Xach & Go"))
    }
}

private fun installDownloadedApk(context: Context, apkFile: File): Boolean {
    if (!apkFile.exists()) return false
    if (!context.packageManager.canRequestPackageInstalls()) {
        runCatching {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
        }
        return false
    }
    return runCatching {
        val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        true
    }.getOrDefault(false)
}
