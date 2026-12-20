package vn.xachandgo.adb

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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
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
import vn.xachandgo.adb.ui.components.AppIcons
import vn.xachandgo.adb.ui.components.AppUpdateBanner
import vn.xachandgo.adb.ui.components.BrandStateBadge
import vn.xachandgo.adb.ui.components.BugReportDialog
import vn.xachandgo.adb.ui.components.ErrorAlertBanner
import vn.xachandgo.adb.ui.components.OperationProgressBanner
import vn.xachandgo.adb.ui.components.StatusPill
import vn.xachandgo.adb.ui.components.SuccessToastBanner
import vn.xachandgo.adb.ui.screens.AppsScreen
import vn.xachandgo.adb.ui.screens.HomeScreen
import vn.xachandgo.adb.ui.screens.SettingsRestoreScreen
import vn.xachandgo.adb.ui.screens.TweaksScreen
import vn.xachandgo.adb.ui.theme.LocalAppColors
import vn.xachandgo.adb.ui.theme.XachAndGoTheme
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels {
        ViewModelProvider.AndroidViewModelFactory.getInstance(application)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val state by viewModel.uiState.collectAsState()
            val isDark = when (state.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            XachAndGoTheme(darkTheme = isDark) {
                XachAndGoApp(
                    viewModel = viewModel,
                    isDarkTheme = isDark
                )
            }
        }
    }
}

@Composable
fun XachAndGoApp(
    viewModel: MainViewModel,
    isTabletWidth: Boolean? = null,
    isDarkTheme: Boolean? = null,
    notificationPermissionChecker: (Context) -> Boolean = ::hasNotificationPermission,
    onToggleNotificationPairing: ((Context, Boolean, AppLanguage) -> Unit)? = null
) {
    val state by viewModel.uiState.collectAsState()
    val resolvedDark = isDarkTheme ?: when (state.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val resolvedTablet = isTabletWidth ?: (screenWidthDp >= 600 || state.device.isTablet)
    XachAndGoTheme(darkTheme = resolvedDark) {
        XachAndGoAppContent(
            viewModel = viewModel,
            state = state,
            isTabletLayout = resolvedTablet,
            isDarkTheme = resolvedDark,
            notificationPermissionChecker = notificationPermissionChecker,
            onToggleNotificationPairing = onToggleNotificationPairing
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun XachAndGoAppContent(
    viewModel: MainViewModel,
    state: MainUiState,
    isTabletLayout: Boolean,
    isDarkTheme: Boolean,
    notificationPermissionChecker: (Context) -> Boolean,
    onToggleNotificationPairing: ((Context, Boolean, AppLanguage) -> Unit)?
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val strings = remember(state.language) { AppStrings.of(state.language) }
    val ext = LocalAppColors.current

    var selectedTab by remember { mutableStateOf(MainTab.HOME) }
    var showBugDialog by remember { mutableStateOf(false) }
    var pendingSaveProfileJson by remember { mutableStateOf<String?>(null) }
    var importedProfileJsonDraft by remember { mutableStateOf("") }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.syncConnectionState()
                    viewModel.startPassiveDiscovery()
                }
                Lifecycle.Event.ON_PAUSE -> viewModel.stopPassiveDiscovery()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val saveProfileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingSaveProfileJson
        pendingSaveProfileJson = null
        if (uri != null && !json.isNullOrBlank()) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    val pickProfileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()?.takeIf { it.isNotBlank() }?.let { content ->
                importedProfileJsonDraft = content
            }
        }
    }

    fun startNotificationPairingFlow(openDevOptions: Boolean) {
        if (onToggleNotificationPairing != null) {
            onToggleNotificationPairing(context, true, state.language)
        } else {
            ContextCompat.startForegroundService(
                context,
                WirelessPairingNotificationService.startIntent(context, state.language)
            )
            if (openDevOptions) {
                openDeveloperSettingsSafely(context)
            }
        }
        viewModel.notifyNotificationPairingStarted()
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startNotificationPairingFlow(openDevOptions = true)
        } else {
            viewModel.reportNotificationPermissionNeeded()
        }
    }

    fun triggerQuickPairingWithPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationPermissionChecker(context)) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startNotificationPairingFlow(openDevOptions = true)
        }
    }

    fun stopQuickPairingNotification() {
        if (onToggleNotificationPairing != null) {
            onToggleNotificationPairing(context, false, state.language)
        } else {
            runCatching {
                context.startService(WirelessPairingNotificationService.stopIntent(context))
            }
        }
    }

    LaunchedEffect(state.lastSuccessBanner) {
        if (state.lastSuccessBanner != null) {
            delay(3600)
            viewModel.clearSuccessBanner()
        }
    }

    if (showBugDialog) {
        BugReportDialog(
            state = state,
            strings = strings,
            onDismiss = { showBugDialog = false },
            onSubmitToGithub = { _, fullReport, issueUrl ->
                copyToClipboard(context, fullReport)
                showBugDialog = false
                openUrlInBrowser(context, issueUrl)
            }
        )
    }

    val useNavRail = isTabletLayout
    val showTopHairlineProgress = state.operationProgress == null &&
        (state.isDriverLoading || state.updateState is UpdateUiState.Downloading)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            BrandStateBadge(
                                isConnected = state.isAdbConnected,
                                phase = state.adbConnectionPhase,
                                appliedPercent = state.appliedPercent,
                                size = 32.dp
                            )
                            Text(
                                text = strings.appTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .testTag("topbar_title")
                                    .semantics { heading() }
                            )
                        }
                    },
                    actions = {
                        val (pillBg, pillFg, dotColor) = when {
                            !state.device.isYear2020OrNewer -> Triple(
                                ext.errorContainer,
                                ext.errorContent,
                                ext.errorContent
                            )
                            state.isAdbConnected -> Triple(
                                ext.successContainer,
                                ext.successContent,
                                ext.successContent
                            )
                            state.adbConnectionPhase == AdbConnectionPhase.DISCOVERING ||
                                state.adbConnectionPhase == AdbConnectionPhase.CONNECTING ||
                                state.adbConnectionPhase == AdbConnectionPhase.PAIRING ||
                                state.adbConnectionPhase == AdbConnectionPhase.VERIFYING -> Triple(
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.onPrimaryContainer,
                                ext.accentGreen
                            )
                            else -> Triple(
                                ext.neutralBadgeBg,
                                ext.neutralBadgeText,
                                ext.neutralBadgeText
                            )
                        }
                        val statusLabel = when {
                            !state.device.isYear2020OrNewer -> strings.statusBlockedPre2020
                            state.isAdbConnected -> strings.topStatusConnected
                            else -> strings.topStatusDisconnected
                        }
                        StatusPill(
                            text = statusLabel,
                            containerColor = pillBg,
                            contentColor = pillFg,
                            dotColor = dotColor,
                            onClick = {
                                val canQuickReconnect = state.device.isYear2020OrNewer &&
                                    !state.isAdbConnected &&
                                    !state.isBusy &&
                                    (state.hasPairedPreviously || state.discoveredConnectPort != null)
                                if (canQuickReconnect) {
                                    viewModel.connectWirelessAdb()
                                } else {
                                    selectedTab = MainTab.HOME
                                }
                            },
                            modifier = Modifier
                                .padding(end = 4.dp)
                                .testTag("adb_status_pill")
                        )
                        IconButton(
                            onClick = { viewModel.toggleThemeMode(isDarkTheme) },
                            modifier = Modifier.testTag("btn_topbar_theme")
                        ) {
                            Icon(
                                imageVector = if (isDarkTheme) AppIcons.SunLight else AppIcons.MoonDark,
                                contentDescription = strings.toggleThemeDesc,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )
                HorizontalDivider(thickness = 1.dp, color = ext.cardBorder)
                if (showTopHairlineProgress) {
                    val downloadState = state.updateState as? UpdateUiState.Downloading
                    if (downloadState != null) {
                        LinearProgressIndicator(
                            progress = { downloadState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .testTag("global_top_progress"),
                            color = ext.accentGreen,
                            trackColor = ext.cardBorder
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.5.dp)
                                .testTag("global_top_progress"),
                            color = ext.accentGreen,
                            trackColor = ext.cardBorder
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (!useNavRail) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 1.dp, color = ext.cardBorder)
                    NavigationBar(
                        modifier = Modifier.testTag("phone_nav_bar"),
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectedTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab),
                                        contentDescription = tabLabel(tab, strings),
                                        modifier = Modifier.size(21.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = tabLabel(tab, strings),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ext.successContent,
                                    selectedTextColor = ext.successContent,
                                    indicatorColor = ext.successContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.name}")
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (useNavRail) {
                NavigationRail(
                    modifier = Modifier
                        .fillMaxHeight()
                        .testTag("tablet_nav_rail"),
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Spacer(Modifier.height(10.dp))
                    MainTab.entries.forEach { tab ->
                        val selected = selectedTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { selectedTab = tab },
                            icon = {
                                Icon(
                                    imageVector = tabIcon(tab),
                                    contentDescription = tabLabel(tab, strings),
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = tabLabel(tab, strings),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = ext.successContent,
                                selectedTextColor = ext.successContent,
                                indicatorColor = ext.successContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag("nav_tab_${tab.name}")
                        )
                    }
                }
                HorizontalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .width(1.dp),
                    color = ext.cardBorder
                )
            }

            Column(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(visible = state.operationProgress != null) {
                    state.operationProgress?.let { progress ->
                        OperationProgressBanner(
                            progress = progress,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }

                AnimatedVisibility(visible = state.activeError != null) {
                    state.activeError?.let { error ->
                        ErrorAlertBanner(
                            error = error,
                            strings = strings,
                            onReportGithub = { showBugDialog = true },
                            onDismiss = { viewModel.clearError() },
                            onQuickFix = { action ->
                                when (action) {
                                    ErrorSuggestedAction.OPEN_DEV_OPTIONS -> openDeveloperSettingsSafely(context)
                                    ErrorSuggestedAction.OPEN_PAIRING -> {
                                        selectedTab = MainTab.HOME
                                        viewModel.clearError()
                                    }
                                    ErrorSuggestedAction.RELOAD_DRIVER -> viewModel.loadDriver()
                                    ErrorSuggestedAction.NONE -> Unit
                                }
                            },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }

                AnimatedVisibility(visible = state.lastSuccessBanner != null) {
                    state.lastSuccessBanner?.let { msg ->
                        SuccessToastBanner(
                            message = msg,
                            onDismiss = { viewModel.clearSuccessBanner() },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                    }
                }

                AnimatedVisibility(visible = state.updateState !is UpdateUiState.Idle) {
                    AppUpdateBanner(
                        updateState = state.updateState,
                        strings = strings,
                        onDownload = { viewModel.downloadUpdate(it) },
                        onInstall = { apkFile -> installDownloadedApk(context, apkFile) },
                        onOpenBrowser = { url -> openUrlInBrowser(context, url) },
                        onOpenAppInfo = { openAppDetailsSettings(context) },
                        onDismiss = { viewModel.dismissUpdateBanner() },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (selectedTab) {
                        MainTab.HOME -> HomeScreen(
                            state = state,
                            strings = strings,
                            viewModel = viewModel,
                            isTabletWidth = useNavRail,
                            onStartNotificationPairing = { triggerQuickPairingWithPermission() },
                            onStopNotificationPairing = { stopQuickPairingNotification() },
                            onOpenDeveloperSettings = { openDeveloperSettingsSafely(context) },
                            onOpenAboutPhoneSettings = { openAboutPhoneSettingsSafely(context) }
                        )
                        MainTab.TWEAKS -> TweaksScreen(
                            state = state,
                            strings = strings,
                            viewModel = viewModel,
                            onOpenAutostartSettings = { component ->
                                openComponentOrBatterySettingsSafely(context, component)
                            },
                            onGoConnect = { selectedTab = MainTab.HOME }
                        )
                        MainTab.APPS -> AppsScreen(
                            state = state,
                            strings = strings,
                            viewModel = viewModel,
                            onGoConnect = { selectedTab = MainTab.HOME }
                        )
                        MainTab.SETTINGS -> SettingsRestoreScreen(
                            state = state,
                            strings = strings,
                            viewModel = viewModel,
                            importedProfileJsonDraft = importedProfileJsonDraft,
                            onImportedProfileJsonDraftChange = { importedProfileJsonDraft = it },
                            onPickProfileFile = {
                                pickProfileLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                            onCopyProfileJson = {
                                val json = viewModel.exportConfigProfileJson()
                                copyToClipboard(context, json)
                            },
                            onSaveProfileJson = {
                                val json = viewModel.exportConfigProfileJson()
                                pendingSaveProfileJson = json
                                val safeModel = state.device.model.ifBlank { "device" }
                                    .replace(Regex("[^A-Za-z0-9_-]"), "_")
                                saveProfileLauncher.launch("xachandgo_profile_${safeModel}.json")
                            },
                            onShareProfileJson = {
                                val json = viewModel.exportConfigProfileJson()
                                shareProfileJson(context, json, state.device.model)
                            },
                            onCopyLogs = {
                                copyToClipboard(context, DiagnosticReportBuilder.buildFullReport(state, ""))
                            },
                            onShareLogs = {
                                shareDiagnosticReport(context, DiagnosticReportBuilder.buildFullReport(state, ""))
                            },
                            onOpenBugDialog = { showBugDialog = true },
                            onOpenUrl = { url -> openUrlInBrowser(context, url) }
                        )
                    }
                }
            }
        }
    }
}

private fun tabIcon(tab: MainTab) = when (tab) {
    MainTab.HOME -> AppIcons.HomeTab
    MainTab.TWEAKS -> AppIcons.TuneSliders
    MainTab.APPS -> AppIcons.CleanApps
    MainTab.SETTINGS -> AppIcons.SettingsGear
}

private fun tabLabel(tab: MainTab, strings: AppStrings): String = when (tab) {
    MainTab.HOME -> strings.navHome
    MainTab.TWEAKS -> strings.navTweaks
    MainTab.APPS -> strings.navApps
    MainTab.SETTINGS -> strings.navSettings
}

private fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Xach & Go", text))
}

private fun openUrlInBrowser(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

private fun shareProfileJson(context: Context, json: String, model: String) {
    val safeName = model.ifBlank { "device" }.replace(Regex("[^A-Za-z0-9_-]"), "_")
    val dir = File(context.cacheDir, "shared_profiles").apply { mkdirs() }
    val outFile = File(dir, "xachandgo_profile_${safeName}.json")
    runCatching {
        FileOutputStream(outFile).use { it.write(json.toByteArray(Charsets.UTF_8)) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Xach & Go Profile - $model")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share JSON Profile"))
    }.onFailure {
        copyToClipboard(context, json)
    }
}

private fun shareDiagnosticReport(context: Context, report: String) {
    val dir = File(context.cacheDir, "shared_logs").apply { mkdirs() }
    val outFile = File(dir, "xachandgo_diagnostic_${System.currentTimeMillis()}.txt")
    runCatching {
        FileOutputStream(outFile).use { it.write(report.toByteArray(Charsets.UTF_8)) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Xach & Go Diagnostic Report")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share Log"))
    }.onFailure {
        val textIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, report.take(8000))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(Intent.createChooser(textIntent, "Share Log")) }
    }
}

internal fun openDeveloperSettingsSafely(context: Context) {
    val intents = listOf(
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    intents.firstOrNull { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    }
}

internal fun openAboutPhoneSettingsSafely(context: Context) {
    val intents = listOf(
        Intent(Settings.ACTION_DEVICE_INFO_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    intents.firstOrNull { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    }
}

internal fun openComponentOrBatterySettingsSafely(context: Context, component: String?) {
    val flattened = component?.trim().orEmpty()
    if (flattened.isNotBlank()) {
        val cn = ComponentName.unflattenFromString(flattened)
        if (cn != null) {
            val ok = runCatching {
                context.startActivity(Intent().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (ok) return
        }
    }
    val fallbacks = listOf(
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    fallbacks.firstOrNull { intent ->
        runCatching { context.startActivity(intent) }.isSuccess
    }
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private fun installDownloadedApk(context: Context, apkFile: File): Boolean {
    if (!apkFile.exists()) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
        runCatching {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
        }
        return false
    }
    return runCatching {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
    }.isSuccess
}
