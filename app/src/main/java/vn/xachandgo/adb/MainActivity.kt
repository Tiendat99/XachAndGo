package vn.xachandgo.adb

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import vn.xachandgo.adb.adb.WirelessPairingNotificationService
import vn.xachandgo.adb.core.DiagnosticReportBuilder
import vn.xachandgo.adb.ui.AdbConnectionPhase
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.ErrorSuggestedAction
import vn.xachandgo.adb.ui.MainTab
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.ThemeMode
import vn.xachandgo.adb.ui.UpdateUiState
import vn.xachandgo.adb.ui.components.AppUpdateBanner
import vn.xachandgo.adb.ui.components.BugReportDialog
import vn.xachandgo.adb.ui.components.ErrorAlertBanner
import vn.xachandgo.adb.ui.components.KitKatBrandStateBadge
import vn.xachandgo.adb.ui.components.KitKatIcons
import vn.xachandgo.adb.ui.components.OperationProgressBanner
import vn.xachandgo.adb.ui.components.StatusPill
import vn.xachandgo.adb.ui.components.SuccessToastBanner
import vn.xachandgo.adb.ui.screens.AppsScreen
import vn.xachandgo.adb.ui.screens.HomeScreen
import vn.xachandgo.adb.ui.screens.SettingsRestoreScreen
import vn.xachandgo.adb.ui.screens.TweaksScreen
import vn.xachandgo.adb.ui.theme.LocalKitKatColors
import vn.xachandgo.adb.ui.theme.XachAndGoTheme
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
                        SystemBarStyle.dark(android.graphics.Color.parseColor("#141916"))
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.parseColor("#FFFFFF"),
                            android.graphics.Color.parseColor("#E1E6E2")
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
    val systemDark = isSystemInDarkTheme()
    val isDarkTheme = when (state.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    XachAndGoTheme(darkTheme = isDarkTheme) {
        DroidTuneAppContent(
            vm = vm,
            state = state,
            notificationPermissionChecker = notificationPermissionChecker,
            onToggleNotificationPairing = onToggleNotificationPairing
        )
    }
}

private data class NavDestination(
    val tab: MainTab,
    val label: String,
    val icon: ImageVector
)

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

    var currentTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    var showBugDialog by remember { mutableStateOf(false) }
    var localFeedback by remember { mutableStateOf<String?>(null) }
    var pendingProfileExportJson by remember { mutableStateOf<String?>(null) }
    var pendingProfileImportCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }

    val saveProfileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingProfileExportJson
        pendingProfileExportJson = null
        if (uri != null && json != null) {
            runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                localFeedback = strings.profileSavedToast
            }
        }
    }

    val pickProfileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val cb = pendingProfileImportCallback
        pendingProfileImportCallback = null
        if (uri != null && cb != null) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()?.let { content ->
                cb(content)
            }
        }
    }
    val selectedNotifPkgs = state.selectedNotifPackages
    val customNotifInput = state.customNotifInput
    val includeArtInOneTap = state.includeArtInOneTap

    val startNotifPairingAction = {
        if (onToggleNotificationPairing != null) {
            onToggleNotificationPairing(ctx, true, state.language)
        } else {
            ContextCompat.startForegroundService(
                ctx,
                WirelessPairingNotificationService.startIntent(ctx, state.language)
            )
            openDeveloperSettingsSafely(ctx)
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
                runCatching {
                    ctx.startService(WirelessPairingNotificationService.stopIntent(ctx))
                }.onFailure {
                    vn.xachandgo.adb.adb.WirelessPairingBridge.setNotificationRunning(false)
                }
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

    // Auto-dismiss transient success toast so it never lingers on screen
    val activeSuccessMsg = localFeedback ?: state.lastSuccessBanner
    LaunchedEffect(activeSuccessMsg) {
        if (activeSuccessMsg != null) {
            delay(2800L)
            localFeedback = null
            vm.clearSuccessBanner()
        }
    }

    BackHandler(enabled = currentTab != MainTab.HOME) {
        currentTab = MainTab.HOME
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

    val navItems = remember(strings) {
        listOf(
            NavDestination(MainTab.HOME, strings.navHome, KitKatIcons.HomeTab),
            NavDestination(MainTab.TWEAKS, strings.navTweaks, KitKatIcons.TuneSliders),
            NavDestination(MainTab.APPS, strings.navApps, KitKatIcons.CleanApps),
            NavDestination(MainTab.SETTINGS, strings.navSettings, KitKatIcons.SettingsGear)
        )
    }

    val showTopProgress = state.isBusy ||
        state.isDriverLoading ||
        state.operationProgress != null ||
        state.updateState is UpdateUiState.Downloading

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = ext.headerContainer) {
                Column(modifier = Modifier.statusBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KitKatBrandStateBadge(
                            isConnected = state.isAdbConnected,
                            phase = state.adbConnectionPhase,
                            isBusy = showTopProgress,
                            appliedPercent = state.appliedPercent,
                            size = 34.dp,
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val (pillBg, pillFg, pillDot) = when {
                            state.isAdbConnected -> Triple(ext.successContainer, ext.successContent, ext.successContent)
                            state.adbConnectionPhase == AdbConnectionPhase.ERROR -> Triple(ext.errorContainer, ext.errorContent, ext.errorContent)
                            else -> Triple(ext.warningContainer, ext.warningContent, ext.warningContent)
                        }
                        StatusPill(
                            text = if (state.isAdbConnected) strings.topStatusConnected else strings.topStatusDisconnected,
                            containerColor = pillBg,
                            contentColor = pillFg,
                            dotColor = pillDot,
                            onClick = if (!state.isAdbConnected && !state.isBusy) {
                                {
                                    if (state.hasPairedPreviously || state.discoveredConnectPort != null) {
                                        vm.connectWirelessAdb()
                                    } else {
                                        currentTab = MainTab.HOME
                                    }
                                }
                            } else null,
                            modifier = Modifier.testTag("adb_status_pill")
                        )
                    }

                    HorizontalDivider(color = ext.cardBorder, thickness = 1.dp)
                    if (showTopProgress) {
                        val op = state.operationProgress
                        if (op != null && !op.isIndeterminate && op.totalSteps > 0) {
                            LinearProgressIndicator(
                                progress = { op.fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("global_top_progress"),
                                color = ext.holoCyan,
                                trackColor = ext.headerContainer
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("global_top_progress"),
                                color = ext.holoCyan,
                                trackColor = ext.headerContainer
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (!state.device.isTablet) {
                NavigationBar(
                    modifier = Modifier.testTag("phone_nav_bar"),
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    navItems.forEach { dest ->
                        NavigationBarItem(
                            selected = currentTab == dest.tab,
                            onClick = { currentTab = dest.tab },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            icon = {
                                Icon(
                                    imageVector = dest.icon,
                                    contentDescription = dest.label,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = dest.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("nav_tab_${dest.tab.name}")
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
                NavigationRail(
                    modifier = Modifier
                        .fillMaxHeight()
                        .testTag("tablet_nav_rail"),
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    navItems.forEach { dest ->
                        NavigationRailItem(
                            selected = currentTab == dest.tab,
                            onClick = { currentTab = dest.tab },
                            colors = NavigationRailItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            icon = {
                                Icon(
                                    imageVector = dest.icon,
                                    contentDescription = dest.label,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = dest.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            modifier = Modifier.testTag("nav_tab_${dest.tab.name}")
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = if (state.device.isTablet) 760.dp else 560.dp)
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Compact non-blocking status slot (progress OR compact 2-line error OR 1-line update)
                    AnimatedVisibility(
                        visible = state.operationProgress != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        state.operationProgress?.let { opProgress ->
                            OperationProgressBanner(progress = opProgress)
                        }
                    }

                    AnimatedVisibility(
                        visible = state.activeError != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        state.activeError?.let { errorInfo ->
                            ErrorAlertBanner(
                                error = errorInfo,
                                strings = strings,
                                onReportGithub = { showBugDialog = true },
                                onDismiss = { vm.clearError() },
                                onQuickFix = { action ->
                                    when (action) {
                                        ErrorSuggestedAction.OPEN_DEV_OPTIONS -> openDeveloperSettingsSafely(ctx)
                                        ErrorSuggestedAction.OPEN_PAIRING -> {
                                            currentTab = MainTab.HOME
                                            vm.clearError()
                                        }
                                        ErrorSuggestedAction.RELOAD_DRIVER -> vm.loadDriver()
                                        ErrorSuggestedAction.NONE -> Unit
                                    }
                                }
                            )
                        }
                    }

                    if (state.operationProgress == null && state.activeError == null) {
                        val keepUpdateFront = state.updateState is UpdateUiState.Downloading ||
                            state.updateState is UpdateUiState.ReadyToInstall
                        if (activeSuccessMsg != null && !keepUpdateFront) {
                            SuccessToastBanner(
                                message = activeSuccessMsg,
                                onDismiss = {
                                    localFeedback = null
                                    vm.clearSuccessBanner()
                                }
                            )
                        } else {
                            AppUpdateBanner(
                                updateState = state.updateState,
                                strings = strings,
                                onDownload = { vm.downloadUpdate(it) },
                                onInstall = { apkFile ->
                                    if (!installDownloadedApk(ctx, apkFile)) {
                                        localFeedback = strings.updateInstallPermissionNeeded
                                    }
                                },
                                onDismiss = { vm.dismissUpdateBanner() },
                                onOpenBrowser = { openUrlInBrowser(ctx, it) },
                                onOpenAppInfo = { openAppDetailsSettings(ctx) }
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (currentTab) {
                            MainTab.HOME -> {
                                val combinedNotifTargets = remember(selectedNotifPkgs, customNotifInput) {
                                    val custom = customNotifInput.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                    (selectedNotifPkgs + custom).toSet()
                                }
                                HomeScreen(
                                    state = state,
                                    strings = strings,
                                    vm = vm,
                                    selectedNotifPackages = combinedNotifTargets,
                                    includeArtInOneTap = includeArtInOneTap,
                                    onToggleNotificationPairing = toggleNotifPairing,
                                    onOpenTweaksTab = { currentTab = MainTab.TWEAKS }
                                )
                            }
                            MainTab.TWEAKS -> TweaksScreen(
                                state = state,
                                strings = strings,
                                vm = vm,
                                selectedNotifPackages = selectedNotifPkgs,
                                onToggleNotifPackage = { pkg -> vm.toggleNotifPackage(pkg) },
                                customNotifInput = customNotifInput,
                                onCustomNotifInputChange = { vm.setCustomNotifInput(it) },
                                includeArtInOneTap = includeArtInOneTap,
                                onToggleIncludeArt = { vm.toggleIncludeArtInOneTap() }
                            )
                            MainTab.APPS -> AppsScreen(
                                state = state,
                                strings = strings,
                                vm = vm
                            )
                            MainTab.SETTINGS -> SettingsRestoreScreen(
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
                                },
                                onOpenBrowser = { openUrlInBrowser(ctx, it) },
                                onInstallApk = { apk ->
                                    if (!installDownloadedApk(ctx, apk)) {
                                        localFeedback = strings.updateInstallPermissionNeeded
                                    }
                                },
                                onOpenAppInfo = { openAppDetailsSettings(ctx) },
                                onCopyProfileJson = { json ->
                                    copyToClipboard(ctx, json)
                                    localFeedback = strings.profileCopiedToast
                                },
                                onSaveProfileJson = { json ->
                                    pendingProfileExportJson = json
                                    val safeModel = state.device.model.replace(Regex("[^a-zA-Z0-9_-]+"), "_")
                                        .trim('_').ifBlank { "device" }
                                    saveProfileLauncher.launch("xach-and-go-$safeModel.json")
                                },
                                onShareProfileJson = { json ->
                                    shareProfileJson(ctx, json, state.device.model)
                                },
                                onPickProfileJson = { cb ->
                                    pendingProfileImportCallback = cb
                                    pickProfileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                }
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

private fun shareProfileJson(context: Context, json: String, model: String) {
    runCatching {
        val dir = File(context.applicationContext.cacheDir, "profiles").apply { mkdirs() }
        val safeModel = model.replace(Regex("[^a-zA-Z0-9_-]+"), "_").trim('_').ifBlank { "device" }
        val file = File(dir, "xach-and-go-$safeModel.json")
        file.writeText(json, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_SUBJECT, "Xach & Go Profile ($model)")
            putExtra(Intent.EXTRA_TEXT, json)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Xach & Go Profile"))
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

internal fun openDeveloperSettingsSafely(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

private fun openAppDetailsSettings(context: Context) {
    runCatching {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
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
