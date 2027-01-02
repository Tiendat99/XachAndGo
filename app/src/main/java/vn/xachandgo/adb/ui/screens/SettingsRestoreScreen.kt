package vn.xachandgo.adb.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import vn.xachandgo.adb.BuildConfig
import vn.xachandgo.adb.core.ConfigProfileManager
import vn.xachandgo.adb.core.ProfileParseResult
import vn.xachandgo.adb.core.SecurityPreflightInspector
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.ThemeMode
import vn.xachandgo.adb.ui.components.GroupedRow
import vn.xachandgo.adb.ui.components.GroupedSurface
import vn.xachandgo.adb.ui.components.MinimalSegmentedControl
import vn.xachandgo.adb.ui.components.PillActionButton
import vn.xachandgo.adb.ui.components.SectionHeader
import vn.xachandgo.adb.ui.components.SpecRow
import vn.xachandgo.adb.ui.components.groupPositionFor
import vn.xachandgo.adb.ui.theme.LocalAppColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsRestoreScreen(
    state: MainUiState,
    strings: AppStrings,
    viewModel: MainViewModel,
    importedProfileJsonDraft: String,
    onImportedProfileJsonDraftChange: (String) -> Unit,
    onPickProfileFile: () -> Unit,
    onCopyProfileJson: () -> Unit,
    onSaveProfileJson: () -> Unit,
    onShareProfileJson: () -> Unit,
    onCopyLogs: () -> Unit,
    onShareLogs: () -> Unit,
    onOpenBugDialog: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val ext = LocalAppColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isVi = strings.language == AppLanguage.VI
    var showProfileBackup by rememberSaveable { mutableStateOf(false) }
    var showAdvancedDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showLogsCopiedHint by remember { mutableStateOf(false) }
    var showProfileCopiedHint by remember { mutableStateOf(false) }
    var preflightReport by remember { mutableStateOf(SecurityPreflightInspector.inspect(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                preflightReport = SecurityPreflightInspector.inspect(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val canMutate = state.device.isYear2020OrNewer && state.isAdbConnected && !state.isBusy
    val expandedLabel = if (isVi) "Đang mở rộng" else "Expanded"
    val collapsedLabel = if (isVi) "Đang thu gọn" else "Collapsed"

    LaunchedEffect(showProfileCopiedHint) {
        if (showProfileCopiedHint) {
            delay(2500L)
            showProfileCopiedHint = false
        }
    }

    LaunchedEffect(showLogsCopiedHint) {
        if (showLogsCopiedHint) {
            delay(2500L)
            showLogsCopiedHint = false
        }
    }

    var parsedProfile by remember { mutableStateOf<ProfileParseResult?>(null) }

    LaunchedEffect(importedProfileJsonDraft, state.device, state.driver) {
        if (importedProfileJsonDraft.isBlank()) {
            parsedProfile = null
            return@LaunchedEffect
        }
        delay(150L)
        val draft = importedProfileJsonDraft
        val device = state.device
        val driver = state.driver
        parsedProfile = withContext(Dispatchers.Default) {
            ConfigProfileManager.parseAndValidate(draft, device, driver)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Rollback Center
        item(key = "rollback_header") {
            SectionHeader(
                title = strings.sectionRollback,
                trailingText = if (state.snapshots.isNotEmpty()) "${state.snapshots.size}" else null
            )
        }

        item(key = "rollback_card") {
            if (state.snapshots.isEmpty()) {
                GroupedSurface {
                    Text(
                        text = strings.rollbackEmpty,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(16.dp)
                            .testTag("rollback_empty")
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!state.isAdbConnected) {
                        Text(
                            text = strings.rollbackNeedAdbHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("rollback_need_adb_hint")
                        )
                    }
                    if (state.snapshots.size >= 2) {
                        PillActionButton(
                            text = strings.btnRollbackAll(state.snapshots.size),
                            enabled = canMutate,
                            highlighted = true,
                            onClick = { viewModel.rollbackAll() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_rollback_all")
                        )
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        state.snapshots.forEachIndexed { idx, snap ->
                            GroupedRow(position = groupPositionFor(idx, state.snapshots.size)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = strings.friendlySnapshotTitle(snap.type, snap.target),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = strings.formatSnapshotPreviousValue(snap),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    PillActionButton(
                                        text = strings.btnRollbackOneTap,
                                        enabled = canMutate,
                                        onClick = { viewModel.rollback(snap) },
                                        modifier = Modifier.testTag("btn_rollback_${snap.type}_${snap.target}")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Profile Backup & Restore (unified expandable card, offline JSON import allowed)
        item(key = "profile_backup_card") {
            ExpandableSectionCard(
                title = strings.sectionProfileBackupTitle,
                subtitle = strings.sectionProfileBackupDesc,
                expanded = showProfileBackup,
                onToggle = { showProfileBackup = !showProfileBackup },
                expandedStateLabel = expandedLabel,
                collapsedStateLabel = collapsedLabel,
                headerTestTag = "btn_toggle_profile_backup"
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PillActionButton(
                        text = strings.btnExportProfileCopy,
                        enabled = true,
                        onClick = {
                            onCopyProfileJson()
                            showProfileCopiedHint = true
                        }
                    )
                    PillActionButton(
                        text = strings.btnExportProfileSave,
                        enabled = true,
                        onClick = onSaveProfileJson
                    )
                    PillActionButton(
                        text = strings.btnExportProfileShare,
                        enabled = true,
                        onClick = onShareProfileJson
                    )
                }
                if (showProfileCopiedHint) {
                    Text(
                        text = strings.profileCopiedToast,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.successContent
                    )
                }
                // Offline JSON paste/preview & file pick are supported without ADB.
                OutlinedTextField(
                    value = importedProfileJsonDraft,
                    onValueChange = onImportedProfileJsonDraftChange,
                    enabled = !state.isBusy,
                    label = { Text(strings.btnImportProfileOpen) },
                    placeholder = { Text(strings.profileImportHint) },
                    minLines = 2,
                    maxLines = 5,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_import_input")
                )
                when (val parsed = parsedProfile) {
                    is ProfileParseResult.Valid -> {
                        Text(
                            text = strings.profilePreviewSummary(parsed.profile),
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.successContent,
                            modifier = Modifier.testTag("profile_import_preview")
                        )
                    }
                    is ProfileParseResult.Invalid -> {
                        Text(
                            text = parsed.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.errorContent,
                            modifier = Modifier.testTag("profile_import_error")
                        )
                    }
                    null -> Unit
                }
                if (!state.isAdbConnected) {
                    Text(
                        text = strings.profileApplyNeedAdbHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("profile_apply_need_adb_hint")
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PillActionButton(
                        text = strings.btnPickProfileFile,
                        enabled = !state.isBusy,
                        onClick = onPickProfileFile,
                        modifier = Modifier.testTag("btn_pick_profile_file")
                    )
                    PillActionButton(
                        text = strings.btnApplyImportedProfile,
                        enabled = canMutate && parsedProfile is ProfileParseResult.Valid,
                        highlighted = true,
                        onClick = { viewModel.importAndApplyProfile(importedProfileJsonDraft) },
                        modifier = Modifier.testTag("btn_apply_imported_profile")
                    )
                }
            }
        }

        // 3. Appearance & Language
        item(key = "appearance_language_section") {
            SectionHeader(title = "${strings.labelThemeSetting} & ${strings.labelLanguageSetting}")
        }

        item(key = "appearance_language_card") {
            GroupedSurface {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MinimalSegmentedControl(
                        options = listOf(
                            ThemeMode.SYSTEM to strings.themeSystemLabel,
                            ThemeMode.LIGHT to strings.themeLightLabel,
                            ThemeMode.DARK to strings.themeDarkLabel
                        ),
                        selected = state.themeMode,
                        onSelect = { viewModel.setThemeMode(it) },
                        itemTag = { "theme_chip_${it.name}" }
                    )
                    HorizontalDivider(color = ext.sectionDivider)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.labelLanguageSetting,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        PillActionButton(
                            text = strings.switchLangLabel,
                            enabled = true,
                            onClick = {
                                val next = if (state.language == AppLanguage.VI) AppLanguage.EN else AppLanguage.VI
                                viewModel.setLanguage(next)
                            },
                            modifier = Modifier.testTag("btn_lang_toggle")
                        )
                    }
                }
            }
        }

        // 4. Device Info, Driver & Updates
        item(key = "device_driver_header") {
            SectionHeader(title = strings.sectionDeviceAndDriver)
        }

        item(key = "device_driver_card") {
            GroupedSurface {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val formFactor = if (state.device.isTablet) {
                        strings.labelFormFactorTablet
                    } else {
                        strings.labelFormFactorPhone
                    }
                    SpecRow(
                        label = strings.labelDeviceModel,
                        value = "${state.device.manufacturer} ${state.device.model} ($formFactor)"
                    )
                    SpecRow(
                        label = strings.labelRomRegion,
                        value = strings.romRegionLabel(state.device.romRegion)
                    )
                    SpecRow(
                        label = strings.labelYearEligibility,
                        value = if (state.device.isYear2020OrNewer) strings.labelYearPassed else strings.labelYearFailed
                    )
                    SpecRow(
                        label = strings.labelGmsStatus,
                        value = strings.gmsLabel(state.device)
                    )
                    val limitations = state.driver?.limitations.orEmpty()
                    if (limitations.isNotEmpty()) {
                        Text(
                            text = "${strings.labelDriverNotes}: ${limitations.joinToString(" • ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider(color = ext.sectionDivider)

                    if (BuildConfig.SELF_UPDATE_ENABLED) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.currentVersionLabel(BuildConfig.VERSION_NAME),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            PillActionButton(
                                text = strings.updateCheckNow,
                                enabled = !state.isBusy,
                                onClick = { viewModel.checkForUpdates(userInitiated = true) },
                                modifier = Modifier.testTag("btn_check_updates")
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = strings.currentVersionLabel(BuildConfig.VERSION_NAME),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = strings.updateManagedExternallyNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("update_external_note")
                            )
                        }
                    }
                }
            }
        }

        // 5. Privacy & Risk Notice (T-14b)
        item(key = "privacy_notice_header") {
            SectionHeader(title = strings.sectionPrivacyNoticeTitle)
        }

        item(key = "privacy_notice_card") {
            GroupedSurface(modifier = Modifier.testTag("privacy_notice_card")) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "• ${strings.privacyKeyStorageNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• ${strings.privacyNoTelemetryNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• ${strings.privacyDnsNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• ${strings.privacyRiskRollbackNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = { onOpenUrl("https://github.com/${BuildConfig.GITHUB_REPO}/blob/main/PRIVACY.md") },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("btn_open_privacy_policy")
                    ) {
                        Text(
                            text = strings.btnOpenPrivacyPolicy,
                            style = MaterialTheme.typography.labelLarge,
                            color = ext.accentGreen
                        )
                    }
                }
            }
        }

        // 6. Banking / VNeID Pre-flight Check (Phase 4 read-only)
        item(key = "preflight_check_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    title = strings.sectionPreflightTitle,
                    modifier = Modifier.weight(1f)
                )
                PillActionButton(
                    text = strings.btnRefreshPreflight,
                    enabled = true,
                    onClick = { preflightReport = SecurityPreflightInspector.inspect(context) },
                    modifier = Modifier.testTag("btn_refresh_preflight")
                )
            }
        }

        item(key = "preflight_check_card") {
            GroupedSurface(modifier = Modifier.testTag("preflight_check_card")) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpecRow(
                        label = strings.preflightDevOptionsLabel,
                        value = if (preflightReport.devOptionsEnabled) strings.preflightStatusOn else strings.preflightStatusOff
                    )
                    SpecRow(
                        label = strings.preflightUsbAdbLabel,
                        value = if (preflightReport.adbEnabled) strings.preflightStatusOn else strings.preflightStatusOff
                    )
                    SpecRow(
                        label = strings.preflightWirelessAdbLabel,
                        value = when (preflightReport.wirelessAdbEnabled) {
                            true -> strings.preflightStatusOn
                            false -> strings.preflightStatusOff
                            null -> strings.preflightStatusUnknown
                        }
                    )
                    SpecRow(
                        label = strings.preflightVpnLabel,
                        value = if (preflightReport.vpnActive) strings.preflightVpnActive else strings.preflightVpnNone
                    )
                    SpecRow(
                        label = strings.preflightAccessibilityLabel,
                        value = strings.preflightAccessibilityValue(preflightReport.enabledAccessibilityServices)
                    )
                    SpecRow(
                        label = strings.preflightManualItemsLabel,
                        value = strings.preflightManualCheckValue
                    )
                    HorizontalDivider(color = ext.sectionDivider)
                    Text(
                        text = strings.preflightDisclaimer,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 7. Advanced Diagnostics (unified expandable card, collapsed by default)
        item(key = "advanced_diagnostics_card") {
            ExpandableSectionCard(
                title = strings.sectionAdvancedDiagTitle,
                subtitle = strings.sectionAdvancedDiagDesc,
                expanded = showAdvancedDiagnostics,
                onToggle = { showAdvancedDiagnostics = !showAdvancedDiagnostics },
                expandedStateLabel = expandedLabel,
                collapsedStateLabel = collapsedLabel,
                headerTestTag = "btn_toggle_advanced_diag"
            ) {
                SpecRow(
                    label = strings.labelAndroidSdk,
                    value = if (isVi) {
                        "API ${state.device.sdkInt} (gốc: API ${state.device.firstApiLevel})"
                    } else {
                        "API ${state.device.sdkInt} (first: API ${state.device.firstApiLevel})"
                    }
                )
                SpecRow(
                    label = strings.labelDriverProfile,
                    value = state.driver?.id ?: (if (isVi) "Chưa tải" else "Not loaded")
                )

                HorizontalDivider(color = ext.sectionDivider)

                OutlinedTextField(
                    value = state.driverBaseUrl,
                    onValueChange = { viewModel.updateDriverBaseUrl(it) },
                    label = { Text(strings.labelDriverSourceUrl) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("driver_url_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillActionButton(
                        text = strings.btnReloadDriver,
                        enabled = !state.isDriverLoading && !state.isBusy,
                        onClick = { viewModel.loadDriver() },
                        modifier = Modifier.testTag("btn_reload_driver")
                    )
                    TextButton(
                        onClick = { onOpenUrl("https://github.com/${BuildConfig.GITHUB_REPO}") }
                    ) {
                        Text("GitHub", color = ext.accentGreen)
                    }
                }

                Text(
                    text = strings.sectionLogsAndReport,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                    color = ext.terminalContainer,
                    border = BorderStroke(1.dp, ext.cardBorder)
                ) {
                    Text(
                        text = if (state.logs.isEmpty()) strings.logsEmpty else state.logs.joinToString("\n"),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = ext.terminalText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp)
                            .testTag("logs_terminal_scroll")
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PillActionButton(
                        text = strings.btnCopyLogs,
                        enabled = state.logs.isNotEmpty(),
                        onClick = {
                            onCopyLogs()
                            showLogsCopiedHint = true
                        },
                        modifier = Modifier.testTag("btn_copy_logs")
                    )
                    PillActionButton(
                        text = strings.btnShareLogs,
                        enabled = state.logs.isNotEmpty(),
                        onClick = onShareLogs,
                        modifier = Modifier.testTag("btn_share_logs")
                    )
                    PillActionButton(
                        text = strings.btnReportGithub,
                        enabled = true,
                        highlighted = true,
                        onClick = onOpenBugDialog,
                        modifier = Modifier.testTag("btn_report_github")
                    )
                }
                if (showLogsCopiedHint) {
                    Text(
                        text = strings.copiedLogsToast,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.successContent
                    )
                }
            }
        }
    }
}
