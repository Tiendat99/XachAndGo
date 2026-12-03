package vn.droidtune.adb.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.droidtune.adb.BuildConfig
import vn.droidtune.adb.ui.AppLanguage
import vn.droidtune.adb.ui.AppStrings
import vn.droidtune.adb.ui.LogSeverity
import vn.droidtune.adb.ui.MainUiState
import vn.droidtune.adb.ui.MainViewModel
import vn.droidtune.adb.ui.ThemeMode
import vn.droidtune.adb.ui.UpdateUiState
import vn.droidtune.adb.ui.components.KitKatCard
import vn.droidtune.adb.ui.components.KitKatIcons
import vn.droidtune.adb.ui.components.KitKatSectionHeader
import vn.droidtune.adb.ui.components.SpecRow
import vn.droidtune.adb.ui.components.StatusPill
import vn.droidtune.adb.ui.theme.LocalKitKatColors
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsRestoreScreen(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    onOpenBugDialog: () -> Unit,
    onCopyLogs: () -> Unit,
    onShareLogs: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onInstallApk: (File) -> Unit,
    onOpenAppInfo: () -> Unit = {}
) {
    val ext = LocalKitKatColors.current
    var showAdvancedDiagnostics by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        // 1. 1-Tap Rollback Section
        item {
            KitKatSectionHeader(
                title = strings.sectionRollback,
                trailingText = if (state.snapshots.isNotEmpty()) "${state.snapshots.size}" else null
            )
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
            item {
                Button(
                    enabled = state.isAdbConnected && !state.isBusy,
                    onClick = { vm.rollbackAll() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn_rollback_all")
                ) {
                    Icon(KitKatIcons.HistoryRestore, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.btnRollbackAll(state.snapshots.size))
                }
            }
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
                                text = strings.friendlySnapshotTitle(snap.type, snap.target),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = strings.formatSnapshotPreviousValue(snap),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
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

        // 2. Language & Appearance
        item {
            Spacer(Modifier.height(2.dp))
            KitKatSectionHeader(title = "${strings.labelLanguageSetting} & ${strings.labelThemeSetting}")
        }
        item {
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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (ext.isDark) KitKatIcons.MoonDark else KitKatIcons.SunLight,
                            contentDescription = strings.toggleThemeDesc,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(strings.labelThemeSetting, style = MaterialTheme.typography.titleSmall)
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val label = when (mode) {
                                ThemeMode.SYSTEM -> strings.themeSystemLabel
                                ThemeMode.LIGHT -> strings.themeLightLabel
                                ThemeMode.DARK -> strings.themeDarkLabel
                            }
                            FilterChip(
                                selected = state.themeMode == mode,
                                onClick = { vm.setThemeMode(mode) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("theme_chip_${mode.name}")
                            )
                        }
                    }
                }
            }
        }

        // 3. Device Summary & App Update (with full Progress Bar!)
        item {
            KitKatSectionHeader(title = strings.sectionDeviceAndDriver)
        }
        item {
            KitKatCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.device.manufacturer} ${state.device.model}",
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
                SpecRow(strings.labelDriverProfile, state.driver?.brand ?: state.driverStatus)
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
            }
        }

        item {
            KitKatCard {
                Text(strings.sectionAppUpdate, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = strings.currentVersionLabel(BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                when (val upd = state.updateState) {
                    UpdateUiState.Checking -> {
                        Text(strings.updateChecking, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .testTag("settings_update_progress"),
                            color = ext.holoCyan
                        )
                    }
                    is UpdateUiState.UpToDate -> Text(strings.updateUpToDate(upd.latestVersion), style = MaterialTheme.typography.bodySmall, color = ext.successContent)
                    is UpdateUiState.Error -> Text(upd.message, style = MaterialTheme.typography.bodySmall, color = ext.errorContent)
                    is UpdateUiState.Available -> {
                        Text(strings.updateAvailableTitle(upd.release.versionTag), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        if (upd.release.releaseNotes.isNotBlank()) {
                            Text(
                                text = upd.release.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    is UpdateUiState.Downloading -> {
                        val pct = (upd.progress * 100).toInt().coerceIn(0, 100)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(strings.updateDownloading(pct), style = MaterialTheme.typography.bodySmall)
                            StatusPill(
                                text = "$pct%",
                                containerColor = ext.holoCyan,
                                contentColor = Color.White
                            )
                        }
                        LinearProgressIndicator(
                            progress = { upd.progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .testTag("settings_update_progress"),
                            color = ext.holoCyan
                        )
                    }
                    is UpdateUiState.ReadyToInstall -> {
                        if (!upd.signatureMatchesInstalled) {
                            Text(strings.updateSignatureConflictTitle, style = MaterialTheme.typography.titleSmall, color = ext.errorContent)
                            Text(strings.updateSignatureConflictDesc, style = MaterialTheme.typography.bodySmall, color = ext.errorContent)
                            strings.updateCertPairLabel(upd.installedCertSha256, upd.downloadedCertSha256)?.let { pairLabel ->
                                Text(pairLabel, style = MaterialTheme.typography.labelSmall, color = ext.errorContent)
                            }
                        } else {
                            Text(strings.updateReadyInstall, style = MaterialTheme.typography.bodySmall, color = ext.successContent)
                        }
                    }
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
                            if (!upd.signatureMatchesInstalled) {
                                val releaseUrl = upd.release.htmlUrl.ifBlank { upd.release.apkDownloadUrl }
                                Button(onClick = { onOpenBrowser(releaseUrl) }) {
                                    Text(strings.updateOpenBrowser)
                                }
                                OutlinedButton(onClick = onOpenAppInfo) {
                                    Text(strings.updateOpenAppInfo)
                                }
                            } else {
                                Button(onClick = { onInstallApk(upd.apkFile) }) {
                                    Text(strings.updateReadyInstall)
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }

        // 4. Advanced Diagnostics, Logs & GitHub Reporting (Collapsed by default so UI stays clean!)
        item {
            KitKatCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(strings.sectionAdvancedDiagTitle, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = strings.sectionAdvancedDiagDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = { showAdvancedDiagnostics = !showAdvancedDiagnostics },
                        modifier = Modifier.testTag("btn_toggle_advanced_diag")
                    ) {
                        Text(if (showAdvancedDiagnostics) strings.btnHideAdvanced else strings.btnShowAdvanced)
                    }
                }

                AnimatedVisibility(visible = showAdvancedDiagnostics) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HorizontalDivider(color = ext.cardBorder)
                        OutlinedTextField(
                            value = state.driverBaseUrl,
                            onValueChange = { vm.updateDriverBaseUrl(it) },
                            label = { Text(strings.labelDriverSourceUrl) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("driver_url_input")
                        )
                        OutlinedButton(
                            onClick = { vm.loadDriver(state.driverBaseUrl) },
                            enabled = !state.isBusy,
                            modifier = Modifier.testTag("btn_reload_driver")
                        ) {
                            Text(strings.btnReloadDriver)
                        }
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
                                    state.logEntries.take(25).forEach { entry ->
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
        }
    }
}
