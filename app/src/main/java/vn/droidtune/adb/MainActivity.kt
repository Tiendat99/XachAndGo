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
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import vn.droidtune.adb.adb.WirelessPairingNotificationService
import vn.droidtune.adb.core.DiagnosticReportBuilder
import vn.droidtune.adb.core.DriverTweak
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
    notificationPermissionChecker: (Context) -> Boolean = { hasNotificationPermission(it) },
    onToggleNotificationPairing: ((Context, Boolean, AppLanguage) -> Unit)? = null
) {
    val state by vm.uiState.collectAsState()

    val body: @Composable () -> Unit = {
        DroidTuneAppContent(
            vm = vm,
            state = state,
            notificationPermissionChecker = notificationPermissionChecker,
            onToggleNotificationPairing = onToggleNotificationPairing
        )
    }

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
                    vm.syncConnectionState()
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

    var showSettings by rememberSaveable { mutableStateOf(false) }
    var settingsTab by rememberSaveable { mutableIntStateOf(0) }
    var showBugDialog by remember { mutableStateOf(false) }
    var localFeedback by remember { mutableStateOf<String?>(null) }
    var extraNotifPkgs by rememberSaveable { mutableStateOf("com.zing.zalo,com.facebook.orca") }
    var includeArtInOneTap by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = showSettings) {
        showSettings = false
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
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showSettings) {
                            IconButton(
                                onClick = { showSettings = false },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("btn_close_settings")
                            ) {
                                Icon(
                                    imageVector = KitKatIcons.ArrowBack,
                                    contentDescription = strings.btnCloseSettings,
                                    tint = ext.holoCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Text(
                                text = strings.settingsTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = ext.headerOnContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_title")
                            )
                        } else {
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
                                    size = 32.dp,
                                    modifier = Modifier.testTag("brand_state_badge")
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = strings.appTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = ext.headerOnContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.testTag("topbar_title")
                                    )
                                    val deviceName = state.device.model.ifBlank { state.device.manufacturer }
                                    Text(
                                        text = "$deviceName • ${strings.adbPhaseLabel(state.adbConnectionPhase)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = ext.holoCyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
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
                            modifier = Modifier.testTag("adb_status_pill")
                        )

                        if (!showSettings) {
                            IconButton(
                                onClick = { showSettings = true },
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(ext.headerControlBg)
                                    .testTag("btn_settings")
                            ) {
                                Icon(
                                    imageVector = KitKatIcons.SettingsGear,
                                    contentDescription = strings.btnOpenSettings,
                                    tint = ext.holoCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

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
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = if (state.device.isTablet) 700.dp else 560.dp)
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                state.operationProgress?.let { opProgress ->
                    OperationProgressBanner(progress = opProgress)
                }

                AppUpdateBanner(
                    updateState = state.updateState,
                    strings = strings,
                    onDownload = { vm.downloadUpdate(it) },
                    onInstall = { apkFile ->
                        if (!installDownloadedApk(ctx, apkFile)) {
                            localFeedback = strings.updateInstallPermissionNeeded
                        }
                    },
                    onOpenBrowser = { url -> openUrlInBrowser(ctx, url) },
                    onDismiss = { vm.dismissUpdateBanner() }
                )

                state.activeError?.let { errorInfo ->
                    ErrorAlertBanner(
                        error = errorInfo,
                        strings = strings,
                        onReportGithub = { showBugDialog = true },
                        onDismiss = { vm.clearError() }
                    )
                }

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
                    if (showSettings) {
                        SettingsScreen(
                            state = state,
                            strings = strings,
                            vm = vm,
                            selectedTab = settingsTab,
                            onSelectTab = { settingsTab = it },
                            extraNotifPkgs = extraNotifPkgs,
                            onExtraNotifPkgsChange = { extraNotifPkgs = it },
                            includeArtInOneTap = includeArtInOneTap,
                            onToggleIncludeArt = { includeArtInOneTap = !includeArtInOneTap },
                            onOpenBugDialog = { showBugDialog = true },
                            onCopyLogs = {
                                val report = DiagnosticReportBuilder.buildFullReport(state)
                                copyToClipboard(ctx, report)
                                localFeedback = strings.copiedLogsToast
                            },
                            onShareLogs = {
                                val report = DiagnosticReportBuilder.buildFullReport(state)
                                shareDiagnosticReport(ctx, report)
                            },
                            onOpenBrowser = { openUrlInBrowser(ctx, it) },
                            onInstallApk = { apk ->
                                if (!installDownloadedApk(ctx, apk)) {
                                    localFeedback = strings.updateInstallPermissionNeeded
                                }
                            }
                        )
                    } else {
                        MainFlowDashboard(
                            state = state,
                            strings = strings,
                            vm = vm,
                            extraNotifPkgs = extraNotifPkgs,
                            includeArtInOneTap = includeArtInOneTap,
                            notificationPermissionChecker = notificationPermissionChecker,
                            onToggleNotificationPairing = onToggleNotificationPairing,
                            onOpenSettingsTweaks = {
                                settingsTab = 0
                                showSettings = true
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MainFlowDashboard(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    extraNotifPkgs: String,
    includeArtInOneTap: Boolean,
    notificationPermissionChecker: (Context) -> Boolean,
    onToggleNotificationPairing: ((Context, Boolean, AppLanguage) -> Unit)?,
    onOpenSettingsTweaks: () -> Unit
) {
    val ctx = LocalContext.current
    val ext = LocalKitKatColors.current
    var pairPort by rememberSaveable { mutableStateOf("") }
    var pairCode by rememberSaveable { mutableStateOf("") }
    var userEditedPort by rememberSaveable { mutableStateOf(false) }
    var showManualPair by rememberSaveable { mutableStateOf(false) }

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

    val toggleNotifPairing: () -> Unit = {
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
        Unit
    }

    val appliedPercent = state.appliedPercent
    val appliedCount = state.appliedOptimizationCount
    val totalCount = state.totalOptimizationCount
    val canApplyGeneral = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy
    val remaining = (totalCount - appliedCount).coerceAtLeast(0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp)
            .testTag("main_dashboard"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Hero Optimization Percentage Card
        val heroAccent = if (appliedPercent >= 100 && totalCount > 0) ext.successContent else ext.holoCyan
        KitKatCard(
            accentColor = heroAccent,
            modifier = Modifier.testTag("optimize_summary_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = strings.optimizeSummaryTitle,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = strings.optimizePercentSummary(appliedPercent, appliedCount, totalCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (appliedPercent >= 100 && totalCount > 0) ext.successContainer else MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, heroAccent.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = "$appliedPercent%",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (appliedPercent >= 100 && totalCount > 0) ext.successContent else ext.holoCyan,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("optimize_percent_badge")
                    )
                }
            }

            LinearProgressIndicator(
                progress = { (appliedPercent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = heroAccent,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val driverLabel = when {
                    !state.device.isYear2020OrNewer -> strings.statusBlockedPre2020
                    state.driver != null -> "${state.driver.brand} • ${strings.romRegionLabel(state.device.romRegion)}"
                    else -> state.driverStatus
                }
                Text(
                    text = driverLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("driver_status_text")
                )
                if (!state.device.isYear2020OrNewer) {
                    Spacer(Modifier.width(8.dp))
                    StatusPill(
                        text = strings.labelYearFailed,
                        containerColor = ext.errorContainer,
                        contentColor = ext.errorContent,
                        modifier = Modifier.testTag("device_year_status")
                    )
                }
            }
        }

        // 2. Simple 3-Step Flow Card: Connect -> Optimize -> Close ADB
        KitKatCard(
            accentColor = if (state.isAdbConnected) ext.successContent else ext.holoCyan,
            modifier = Modifier.testTag("flow_card")
        ) {
            // STEP 1: Connect ADB
            StepHeaderRow(
                title = strings.stepConnectTitle,
                done = state.isAdbConnected
            )

            if (!state.isAdbConnected) {
                val discoveryText = when {
                    state.discoveredConnectPort != null -> strings.adbDetectedConnectPort(state.discoveredConnectPort)
                    state.discoveredPairingPort != null -> strings.adbDetectedPairingPort(state.discoveredPairingPort)
                    else -> strings.adbNeedPairHint
                }
                Text(
                    text = discoveryText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.discoveredConnectPort != null || state.discoveredPairingPort != null) {
                        ext.holoCyan
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                if (state.isNotificationPairingActive) {
                    StatusPill(
                        text = strings.quickPairNotifActiveBadge,
                        containerColor = ext.successContainer,
                        contentColor = ext.successContent,
                        dotColor = ext.successContent,
                        modifier = Modifier.testTag("notif_pair_active_badge")
                    )
                    Text(
                        text = strings.quickPairNotifDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (state.hasPairedPreviously || state.discoveredConnectPort != null) {
                    Button(
                        onClick = { vm.connectWirelessAdb() },
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                            .testTag("btn_reconnect_adb")
                    ) {
                        Text(strings.btnReconnectAdb, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = toggleNotifPairing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_quick_pair_notification")
                    ) {
                        Text(
                            text = if (state.isNotificationPairingActive) {
                                strings.btnStopQuickPairNotif
                            } else {
                                strings.btnQuickPairNotif
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Button(
                        onClick = toggleNotifPairing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                            .testTag("btn_quick_pair_notification")
                    ) {
                        Text(
                            text = if (state.isNotificationPairingActive) {
                                strings.btnStopQuickPairNotif
                            } else {
                                strings.btnQuickPairNotif
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { vm.connectWirelessAdb() },
                        enabled = !state.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_reconnect_adb")
                    ) {
                        Text(strings.btnReconnectAdb, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                TextButton(
                    onClick = { showManualPair = !showManualPair },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("btn_toggle_manual_pair")
                ) {
                    Text(
                        text = if (showManualPair) "▲ ${strings.btnHideManualPair}" else "▼ ${strings.btnToggleManualPair}",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                if (showManualPair) {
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { vm.pairWirelessAdb(pairPort, pairCode) },
                            enabled = !state.isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("btn_pair_adb")
                        ) {
                            Text(strings.btnPairAndConnect, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(strings.btnOpenDevOptions, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.adbReadySummary(state.installedPackages.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.successContent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { vm.refreshDeviceStatus() },
                        enabled = !state.isBusy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("btn_refresh_status")
                    ) {
                        Icon(
                            imageVector = KitKatIcons.RefreshIcon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(strings.btnRefreshStatus)
                    }
                }
            }

            HorizontalDivider(color = ext.cardBorder)

            // STEP 2: Optimize All (1 Tap)
            StepHeaderRow(
                title = strings.stepOptimizeTitle,
                done = appliedPercent >= 100 && totalCount > 0
            )

            if (!state.isAdbConnected) {
                Text(
                    text = strings.optimizeNeedAdbHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Button(
                enabled = canApplyGeneral,
                onClick = {
                    val list = extraNotifPkgs.split(",").map { it.trim() }.filter { it.isNotBlank() }
                    vm.applyAllRecommended(list, includeArt = includeArtInOneTap)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (appliedPercent >= 100 && totalCount > 0) {
                        ext.successContent
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("btn_apply_all")
            ) {
                Icon(
                    imageVector = if (appliedPercent >= 100 && totalCount > 0) KitKatIcons.CheckCircle else KitKatIcons.SpeedBolt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        appliedPercent >= 100 && totalCount > 0 -> strings.btnApplyAllDone
                        state.isAdbConnected && remaining > 0 -> strings.btnApplyAllRemaining(remaining)
                        else -> strings.btnApplyAllOneTap
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(color = ext.cardBorder)

            // STEP 3: Auto-Close ADB to Finish
            StepHeaderRow(
                title = strings.stepFinishTitle,
                done = state.bankingApplied && !state.isAdbConnected
            )

            if (state.bankingApplied && !state.isAdbConnected) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = ext.successContainer,
                    border = BorderStroke(1.dp, ext.successContent.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("finish_done_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = strings.finishDoneTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = ext.successContent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = strings.finishDoneDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.successContent
                        )
                    }
                }
            } else {
                val emphasizeFinish = state.isAdbConnected && appliedCount > 0
                if (emphasizeFinish) {
                    Button(
                        enabled = canApplyGeneral,
                        onClick = { vm.hideAdbForBanking() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.holoBlueDark,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                            .testTag("btn_hide_adb")
                    ) {
                        Icon(KitKatIcons.BankLock, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.btnAutoCloseAdb, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    OutlinedButton(
                        enabled = canApplyGeneral,
                        onClick = { vm.hideAdbForBanking() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_hide_adb")
                    ) {
                        Icon(KitKatIcons.BankLock, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(strings.btnAutoCloseAdb, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // 3. Compact Applicable Items Checklist (Only shows tweaks valid for this device!)
        KitKatCard(modifier = Modifier.testTag("applicable_checklist_card")) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.sectionApplicableChecklist,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onOpenSettingsTweaks,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier.testTag("btn_checklist_details")
                ) {
                    Text(strings.settingsTabTweaks)
                }
            }

            HorizontalDivider(color = ext.cardBorder)

            state.coreOptimizeFeatures.forEach { fid ->
                val status = state.featureStatuses[fid] ?: FeatureStatus()
                val title = when (fid) {
                    FeatureId.NOTIFICATIONS -> strings.featNotifTitle
                    FeatureId.PRIVATE_DNS -> strings.featDnsTitle
                    FeatureId.ANIMATION_SCALE -> strings.featAnimTitle
                    FeatureId.FORCE_LOCALE_VI -> strings.featLocaleTitle
                    FeatureId.ART_DEXOPT -> strings.featArtTitle
                    FeatureId.BANKING_HIDE_ADB -> strings.featBankingTitle
                }
                ChecklistRow(
                    title = title,
                    status = status,
                    strings = strings,
                    modifier = Modifier.testTag("checklist_feature_${fid.name}"),
                    badgeTag = "feature_status_${fid.name}"
                )
            }

            state.applicableTweaks.forEach { tweak ->
                val status = state.tweakStatuses[tweak.id] ?: FeatureStatus()
                val title = if (state.language == AppLanguage.VI) tweak.titleVi else tweak.titleEn
                ChecklistRow(
                    title = title,
                    status = status,
                    strings = strings,
                    modifier = Modifier.testTag("checklist_tweak_${tweak.id}"),
                    badgeTag = "tweak_status_${tweak.id}"
                )
            }

            if (state.hasDebloatMilestone) {
                val debloatStatus = FeatureStatus(
                    phase = if (state.isDebloatMilestoneDone) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED,
                    detail = "${state.recommendedDebloatAppliedCount}/${state.recommendedDebloatTotalCount}"
                )
                ChecklistRow(
                    title = strings.checklistDebloatTitle,
                    status = debloatStatus,
                    strings = strings,
                    modifier = Modifier.testTag("checklist_debloat"),
                    badgeTag = "debloat_milestone_badge"
                )
            }
        }
    }
}

@Composable
private fun StepHeaderRow(title: String, done: Boolean) {
    val ext = LocalKitKatColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(if (done) ext.successContent else ext.holoCyan)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = if (done) ext.successContent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ChecklistRow(
    title: String,
    status: FeatureStatus,
    strings: AppStrings,
    modifier: Modifier = Modifier,
    badgeTag: String? = null
) {
    val ext = LocalKitKatColors.current
    val dotColor = when (status.phase) {
        ApplyPhase.APPLIED -> ext.successContent
        ApplyPhase.APPLYING -> ext.holoCyan
        ApplyPhase.FAILED -> ext.errorContent
        else -> MaterialTheme.colorScheme.outline
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        FeatureStatusBadge(
            status = status,
            strings = strings,
            modifier = if (badgeTag != null) Modifier.testTag(badgeTag) else Modifier
        )
    }
}

@Composable
private fun SettingsScreen(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    extraNotifPkgs: String,
    onExtraNotifPkgsChange: (String) -> Unit,
    includeArtInOneTap: Boolean,
    onToggleIncludeArt: () -> Unit,
    onOpenBugDialog: () -> Unit,
    onCopyLogs: () -> Unit,
    onShareLogs: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onInstallApk: (File) -> Unit
) {
    val ext = LocalKitKatColors.current
    val tabs = listOf(
        strings.settingsTabTweaks,
        strings.settingsTabRollback,
        strings.settingsTabApp
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            tabs.forEachIndexed { index, label ->
                val selected = selectedTab == index
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (selected) ext.holoCyan else ext.cardBorder
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectTab(index) }
                        .testTag("settings_tab_$index")
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp)
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (selectedTab) {
                0 -> SettingsTweaksAndDebloatTab(
                    state = state,
                    strings = strings,
                    vm = vm,
                    extraNotifPkgs = extraNotifPkgs,
                    onExtraNotifPkgsChange = onExtraNotifPkgsChange,
                    includeArtInOneTap = includeArtInOneTap,
                    onToggleIncludeArt = onToggleIncludeArt
                )
                1 -> SettingsRollbackAndLogsTab(
                    state = state,
                    strings = strings,
                    vm = vm,
                    onOpenBugDialog = onOpenBugDialog,
                    onCopyLogs = onCopyLogs,
                    onShareLogs = onShareLogs
                )
                2 -> SettingsAppAndDeviceTab(
                    state = state,
                    strings = strings,
                    vm = vm,
                    onOpenBrowser = onOpenBrowser,
                    onInstallApk = onInstallApk
                )
            }
        }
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
private fun SettingsTweaksAndDebloatTab(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    extraNotifPkgs: String,
    onExtraNotifPkgsChange: (String) -> Unit,
    includeArtInOneTap: Boolean,
    onToggleIncludeArt: () -> Unit
) {
    val ctx = LocalContext.current
    val ext = LocalKitKatColors.current
    val canApplyGeneral = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy
    val showNotifFeature = state.featureStatuses[FeatureId.NOTIFICATIONS]?.phase != ApplyPhase.UNAVAILABLE
    val showLocaleFeature = state.driver?.supportsLocaleForce == true

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(DebloatFilter.ALL) }
    val driver = state.driver
    val filteredBloat = remember(driver?.bloatware, query, filter, state.disabledPackages, state.frozenPackages) {
        val q = query.trim().lowercase()
        driver?.bloatware.orEmpty().filter { item ->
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
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_tweaks_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            KitKatSectionHeader(title = strings.sectionCoreTweaks)
        }

        if (showNotifFeature) {
            item {
                val status = state.featureStatuses[FeatureId.NOTIFICATIONS] ?: FeatureStatus()
                KitKatCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.featNotifTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        FeatureStatusBadge(status = status, strings = strings)
                    }
                    Text(strings.featNotifDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = extraNotifPkgs,
                        onValueChange = onExtraNotifPkgsChange,
                        label = { Text(strings.featNotifInputLabel) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("notif_pkgs_input")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = canApplyGeneral,
                            onClick = {
                                val list = extraNotifPkgs.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                vm.fixNotifications(list)
                            },
                            modifier = Modifier.testTag("btn_fix_notifications")
                        ) {
                            Text(strings.btnApplyNotif)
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
        }

        // Private DNS
        item {
            val status = state.featureStatuses[FeatureId.PRIVATE_DNS] ?: FeatureStatus()
            KitKatCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.featDnsTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    FeatureStatusBadge(status = status, strings = strings)
                }
                Text(strings.featDnsDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

        // Animation Scale
        item {
            val status = state.featureStatuses[FeatureId.ANIMATION_SCALE] ?: FeatureStatus()
            KitKatCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.featAnimTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    FeatureStatusBadge(status = status, strings = strings)
                }
                Text(strings.featAnimDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

        if (showLocaleFeature) {
            item {
                val status = state.featureStatuses[FeatureId.FORCE_LOCALE_VI] ?: FeatureStatus()
                KitKatCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(strings.featLocaleTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        FeatureStatusBadge(status = status, strings = strings)
                    }
                    Text(strings.featLocaleDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        enabled = canApplyGeneral,
                        onClick = { vm.applyLocaleVi() },
                        modifier = Modifier.testTag("btn_force_locale")
                    ) {
                        Text(strings.btnApplyLocaleVi)
                    }
                }
            }
        }

        // ART Compilation (optional extra)
        item {
            val status = state.featureStatuses[FeatureId.ART_DEXOPT] ?: FeatureStatus()
            KitKatCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(strings.featArtTitle, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    FeatureStatusBadge(status = status, strings = strings)
                }
                Text(strings.featArtDesc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = canApplyGeneral,
                        onClick = { vm.runArtDexopt() },
                        modifier = Modifier.testTag("btn_art_dexopt")
                    ) {
                        Text(strings.btnRunArt)
                    }
                    FilterChip(
                        selected = includeArtInOneTap,
                        onClick = onToggleIncludeArt,
                        label = { Text(strings.includeArtToggleLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.testTag("chip_include_art")
                    )
                }
            }
        }

        if (state.applicableTweaks.isNotEmpty()) {
            item {
                KitKatSectionHeader(
                    title = strings.sectionDriverTweaks,
                    trailingText = "${state.tweaksAppliedCount}/${state.tweaksTotalCount}"
                )
            }
            items(state.applicableTweaks, key = { it.id }) { tweak: DriverTweak ->
                val status = state.tweakStatuses[tweak.id] ?: FeatureStatus()
                val title = if (state.language == AppLanguage.VI) tweak.titleVi else tweak.titleEn
                val desc = if (state.language == AppLanguage.VI) tweak.descVi else tweak.descEn
                KitKatCard(accentColor = if (status.phase == ApplyPhase.APPLIED) ext.successContent else null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        FeatureStatusBadge(status = status, strings = strings)
                    }
                    if (desc.isNotBlank()) {
                        Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(
                        enabled = canApplyGeneral && status.phase != ApplyPhase.APPLIED,
                        onClick = { vm.applyDriverTweak(tweak) },
                        modifier = Modifier.testTag("btn_tweak_${tweak.id}")
                    ) {
                        Text(if (status.phase == ApplyPhase.APPLIED) strings.badgeApplied else strings.btnApplySingle)
                    }
                }
            }
        }

        // Debloat & App Freezer
        item {
            KitKatSectionHeader(title = strings.sectionDebloatList)
        }

        if (driver == null) {
            item {
                KitKatCard {
                    Text(strings.debloatNoDriver, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("debloat_no_driver"))
                }
            }
        } else {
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
                    Button(
                        enabled = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy && candidates > 0,
                        onClick = { vm.debloatAllRecommended() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_debloat_all_recommended")
                    ) {
                        Text(strings.btnDebloatAllRecommended(candidates))
                    }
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

            if (filteredBloat.isEmpty()) {
                item {
                    KitKatCard {
                        Text(strings.debloatEmptyFilter, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                itemsIndexed(filteredBloat, key = { idx, item -> "${idx}_${item.pkg}" }) { _, item ->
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsRollbackAndLogsTab(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    onOpenBugDialog: () -> Unit,
    onCopyLogs: () -> Unit,
    onShareLogs: () -> Unit
) {
    val ext = LocalKitKatColors.current
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("rollback_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        item {
            KitKatSectionHeader(title = strings.sectionRollback)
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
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
                    Icon(KitKatIcons.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAppAndDeviceTab(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    onOpenBrowser: (String) -> Unit,
    onInstallApk: (File) -> Unit
) {
    val ext = LocalKitKatColors.current
    var driverUrl by remember(state.driverBaseUrl) { mutableStateOf(state.driverBaseUrl) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp)
            .testTag("settings_app_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Language & Appearance
        KitKatCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.labelLanguageSetting, style = MaterialTheme.typography.titleSmall)
                OutlinedButton(
                    onClick = {
                        val next = if (state.language == AppLanguage.VI) AppLanguage.EN else AppLanguage.VI
                        vm.setLanguage(next)
                    },
                    modifier = Modifier.testTag("btn_lang_toggle")
                ) {
                    Text(strings.switchLangLabel)
                }
            }
            HorizontalDivider(color = ext.cardBorder)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(strings.labelThemeSetting, style = MaterialTheme.typography.titleSmall)
                OutlinedButton(
                    onClick = { vm.toggleThemeMode(currentlyDark = ext.isDark) },
                    modifier = Modifier.testTag("btn_theme_toggle")
                ) {
                    Icon(
                        imageVector = if (ext.isDark) KitKatIcons.SunLight else KitKatIcons.MoonDark,
                        contentDescription = strings.toggleThemeDesc,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when (state.themeMode) {
                            ThemeMode.SYSTEM -> strings.themeSystemLabel
                            ThemeMode.LIGHT -> strings.themeLightLabel
                            ThemeMode.DARK -> strings.themeDarkLabel
                        }
                    )
                }
            }
        }

        // Device & Driver Info
        KitKatCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.sectionDeviceAndDriver,
                    style = MaterialTheme.typography.titleSmall,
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
            SpecRow(strings.labelDeviceModel, "${state.device.manufacturer} ${state.device.model} ($formLabel)")
            SpecRow(strings.labelAndroidSdk, "SDK ${state.device.sdkInt} (API ${state.device.firstApiLevel})")
            SpecRow(strings.labelRomRegion, strings.romRegionLabel(state.device.romRegion))
            SpecRow(strings.labelGmsStatus, strings.gmsLabel(state.device))
            SpecRow(
                strings.labelDriverProfile,
                state.driver?.brand ?: state.driverStatus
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
                        Text(strings.labelDriverNotes, style = MaterialTheme.typography.labelLarge)
                        state.driver.limitations.forEach { note ->
                            Text("• $note", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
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

        // App Updates
        KitKatCard {
            Text(strings.sectionAppUpdate, style = MaterialTheme.typography.titleSmall)
            Text(
                text = strings.currentVersionLabel(BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            when (val upd = state.updateState) {
                UpdateUiState.Checking -> Text(strings.updateChecking, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                is UpdateUiState.UpToDate -> Text(strings.updateUpToDate(upd.latestVersion), style = MaterialTheme.typography.bodySmall, color = ext.successContent)
                is UpdateUiState.Error -> Text(upd.message, style = MaterialTheme.typography.bodySmall, color = ext.errorContent)
                is UpdateUiState.Available -> Text(strings.updateAvailableTitle(upd.release.versionTag), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                is UpdateUiState.Downloading -> Text(strings.updateDownloading((upd.progress * 100).toInt().coerceIn(0, 100)), style = MaterialTheme.typography.bodySmall)
                is UpdateUiState.ReadyToInstall -> Text(strings.updateReadyInstall, style = MaterialTheme.typography.bodySmall, color = ext.successContent)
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
                    Icon(KitKatIcons.UpdateDownload, contentDescription = null, modifier = Modifier.size(16.dp))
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
