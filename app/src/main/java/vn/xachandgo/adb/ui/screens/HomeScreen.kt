package vn.xachandgo.adb.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.OptimizationPreset
import vn.xachandgo.adb.ui.components.FeatureStatusBadge
import vn.xachandgo.adb.ui.components.GmailGroupedSurface
import vn.xachandgo.adb.ui.components.KitKatCard
import vn.xachandgo.adb.ui.components.KitKatIcons
import vn.xachandgo.adb.ui.components.StatusPill
import vn.xachandgo.adb.ui.components.gmailFilterChipColors
import vn.xachandgo.adb.ui.theme.LocalKitKatColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    selectedNotifPackages: Set<String>,
    includeArtInOneTap: Boolean,
    onToggleNotificationPairing: () -> Unit,
    onOpenTweaksTab: () -> Unit
) {
    val ctx = LocalContext.current
    val ext = LocalKitKatColors.current
    var pairPort by rememberSaveable { mutableStateOf("") }
    var pairCode by rememberSaveable { mutableStateOf("") }
    var userEditedPort by rememberSaveable { mutableStateOf(false) }
    var showManualPair by rememberSaveable { mutableStateOf(false) }
    var showChecklistPreview by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.discoveredPairingPort) {
        val detected = state.discoveredPairingPort
        if (detected != null && !userEditedPort && pairPort.isBlank()) {
            pairPort = detected.toString()
        }
    }

    val appliedPercent = state.appliedPercent
    val appliedCount = state.appliedOptimizationCount
    val totalCount = state.totalOptimizationCount
    val canApplyGeneral = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy
    val presetRemaining = state.pendingCountForPreset(state.selectedPreset, includeArtInOneTap)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
            .testTag("home_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Friendly Hero Summary + Live Device Health Chips (Gmail-density Google Green card)
        val progressAccent = if (appliedPercent >= 100 && totalCount > 0) ext.successContent else ext.holoCyan
        GmailGroupedSurface(
            modifier = Modifier.testTag("optimize_summary_card")
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$appliedPercent%",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("optimize_percent_badge")
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = strings.optimizeSummaryTitle,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "$appliedCount/$totalCount",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                        color = ext.successContent
                    )
                }

                LinearProgressIndicator(
                    progress = { (appliedPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape),
                    color = progressAccent,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )

                if (state.isAdbConnected && state.diagnostics != null) {
                    val diag = state.diagnostics
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("diagnostics_chips_row"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        diag.batteryLevel?.let { lvl ->
                            val isWarm = diag.batteryTempC != null && diag.batteryTempC >= 40.0
                            HomeMetricTile(
                                text = strings.healthBatteryLabel(lvl, diag.batteryTempC),
                                containerColor = if (isWarm) ext.warningContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                contentColor = if (isWarm) ext.warningContent else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        diag.freeStorageGb?.let { freeGb ->
                            HomeMetricTile(
                                text = strings.healthStorageLabel(freeGb),
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        diag.freeRamMb?.let { freeMb ->
                            HomeMetricTile(
                                text = strings.healthRamLabel(freeMb),
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        HomeMetricTile(
                            text = state.activeDnsHost.ifBlank { strings.healthDnsDefault },
                            containerColor = if (state.activeDnsHost.isNotBlank()) ext.successContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                            contentColor = if (state.activeDnsHost.isNotBlank()) ext.successContent else MaterialTheme.colorScheme.onSurface
                        )
                        if (state.activeRefreshRateLabel.isNotBlank()) {
                            HomeMetricTile(
                                text = state.activeRefreshRateLabel,
                                containerColor = ext.successContainer,
                                contentColor = ext.successContent
                            )
                        }
                        if (state.activeDensityLabel.isNotBlank()) {
                            HomeMetricTile(
                                text = state.activeDensityLabel,
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                contentColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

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
                    } else if (state.driverError) {
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            onClick = { vm.loadDriver() },
                            enabled = !state.isBusy,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("btn_home_retry_driver")
                        ) {
                            Text(strings.btnRetryProfile, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        // 2 & 3. Unified Step 1 + Step 2 White Card (Gmail-grouped layout)
        val isSelectedPresetDone = presetRemaining == 0 && totalCount > 0
        GmailGroupedSurface {
            // Step 1: Connect ADB
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .testTag("flow_card"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.isAdbConnected) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = strings.stepConnectTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.successContent,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = strings.adbReadySummary(state.installedPackages.size),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                onClick = { vm.refreshDeviceStatus() },
                                enabled = !state.isBusy,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("btn_refresh_status")
                            ) {
                                Icon(
                                    imageVector = KitKatIcons.RefreshIcon,
                                    contentDescription = strings.btnRefreshStatus,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(strings.btnRefreshStatus, style = MaterialTheme.typography.labelMedium)
                            }
                            Icon(
                                imageVector = KitKatIcons.CheckCircle,
                                contentDescription = null,
                                tint = ext.holoCyan,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                } else {
                    StepHeaderRow(
                        title = strings.stepConnectTitle,
                        done = false
                    )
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

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(strings.homeConnectGuideTitle, style = MaterialTheme.typography.labelLarge)
                            Text(strings.homeConnectStep1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(strings.homeConnectStep2, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(strings.homeConnectStep3, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    if (state.isNotificationPairingActive) {
                        StatusPill(
                            text = strings.quickPairNotifActiveBadge,
                            containerColor = ext.successContainer,
                            contentColor = ext.successContent,
                            dotColor = ext.successContent,
                            modifier = Modifier.testTag("notif_pair_active_badge")
                        )
                    }

                    if (state.hasPairedPreviously || state.discoveredConnectPort != null) {
                        Button(
                            onClick = { vm.connectWirelessAdb() },
                            enabled = !state.isBusy,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 46.dp)
                                .testTag("btn_reconnect_adb")
                        ) {
                            Text(strings.btnReconnectAdb, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onToggleNotificationPairing,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_quick_pair_notification")
                        ) {
                            Text(
                                text = if (state.isNotificationPairingActive) strings.btnStopQuickPairNotif else strings.btnQuickPairNotif,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Button(
                            onClick = onToggleNotificationPairing,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 46.dp)
                                .testTag("btn_quick_pair_notification")
                        ) {
                            Text(
                                text = if (state.isNotificationPairingActive) strings.btnStopQuickPairNotif else strings.btnQuickPairNotif,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { vm.connectWirelessAdb() },
                            enabled = !state.isBusy,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_reconnect_adb")
                        ) {
                            Text(strings.btnReconnectAdb, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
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
                        TextButton(
                            onClick = { vn.xachandgo.adb.openDeveloperSettingsSafely(ctx) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("btn_open_dev_options_quick")
                        ) {
                            Text(strings.btnOpenDevOptions, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    AnimatedVisibility(visible = showManualPair) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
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
                                    onClick = { vn.xachandgo.adb.openDeveloperSettingsSafely(ctx) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_open_dev_options")
                                ) {
                                    Text(strings.btnOpenDevOptions, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(
                color = ext.cardBorder,
                thickness = 1.dp,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            // Step 2: Preset Selection & 1-Tap Optimize
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StepHeaderRow(
                    title = strings.stepOptimizeTitle,
                    done = isSelectedPresetDone
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OptimizationPreset.entries.forEach { preset ->
                        val label = when (preset) {
                            OptimizationPreset.RECOMMENDED -> strings.presetRecommendedTitle
                            OptimizationPreset.BATTERY -> strings.presetBatteryTitle
                            OptimizationPreset.SMOOTH -> strings.presetSmoothTitle
                        }
                        FilterChip(
                            selected = state.selectedPreset == preset,
                            onClick = { vm.setPreset(preset) },
                            shape = CircleShape,
                            colors = gmailFilterChipColors(),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = state.selectedPreset == preset,
                                borderColor = ext.cardBorder,
                                selectedBorderColor = Color.Transparent
                            ),
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("preset_chip_${preset.name}")
                        )
                    }
                }

                val presetDesc = when (state.selectedPreset) {
                    OptimizationPreset.RECOMMENDED -> strings.presetRecommendedDesc
                    OptimizationPreset.BATTERY -> strings.presetBatteryDesc
                    OptimizationPreset.SMOOTH -> strings.presetSmoothDesc
                }
                Text(
                    text = presetDesc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        vm.applyPreset(
                            preset = state.selectedPreset,
                            extraNotifPackages = selectedNotifPackages.toList(),
                            includeArt = includeArtInOneTap
                        )
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (presetRemaining == 0 && totalCount > 0) {
                            ext.successContent
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("btn_apply_all")
                ) {
                    Icon(
                        imageVector = if (presetRemaining == 0 && totalCount > 0) KitKatIcons.CheckCircle else KitKatIcons.SpeedBolt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = when {
                            presetRemaining == 0 && totalCount > 0 -> strings.btnApplyAllDone
                            state.isAdbConnected && presetRemaining > 0 -> strings.btnApplyAllRemaining(presetRemaining)
                            else -> strings.btnApplyAllOneTap
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (state.isBusy) {
                    LinearProgressIndicator(
                        progress = { state.operationProgress?.fraction ?: 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(CircleShape),
                        color = ext.holoCyan
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { showChecklistPreview = !showChecklistPreview },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("btn_toggle_home_checklist")
                    ) {
                        Text(
                            text = if (showChecklistPreview) {
                                "▲ ${strings.btnHidePresetItems}"
                            } else {
                                "▼ ${strings.btnPreviewPresetItems(totalCount)}"
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    TextButton(
                        onClick = onOpenTweaksTab,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("btn_checklist_details")
                    ) {
                        Text(strings.navTweaks)
                    }
                }

                AnimatedVisibility(visible = showChecklistPreview) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("applicable_checklist_card"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HorizontalDivider(color = ext.cardBorder)
                        state.coreOptimizeFeatures.forEach { fid ->
                            val status = state.featureStatuses[fid] ?: FeatureStatus()
                            val title = when (fid) {
                                FeatureId.NOTIFICATIONS -> strings.featNotifTitle
                                FeatureId.PRIVATE_DNS -> strings.featDnsTitle
                                FeatureId.ANIMATION_SCALE -> strings.featAnimTitle
                                FeatureId.FORCE_LOCALE_VI -> strings.featLocaleTitle
                                else -> fid.name
                            }
                            ChecklistRow(
                                title = title,
                                status = status,
                                strings = strings,
                                modifier = Modifier.testTag("checklist_feature_${fid.name}"),
                                badgeTag = "feature_status_${fid.name}"
                            )
                        }
                        state.recommendedTweaks.forEach { tweak ->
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
        }

        // 4. Step 3: Safe Finish for Banking / VNeID (compact clickable Google-style card)
        GmailGroupedSurface {
            if (state.bankingApplied && !state.isAdbConnected) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = ext.successContainer,
                    border = BorderStroke(1.dp, ext.successContent.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("btn_hide_adb")
                        .clickable(
                            enabled = canApplyGeneral,
                            role = Role.Button,
                            onClick = { vm.hideAdbForBanking() }
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = strings.stepFinishTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (canApplyGeneral) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                            }
                        )
                        Text(
                            text = strings.btnAutoCloseAdb,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (state.isAdbConnected && appliedCount > 0 && canApplyGeneral) {
                            ext.successContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        }
                    ) {
                        Text(
                            text = "›",
                            style = MaterialTheme.typography.titleLarge,
                            color = if (canApplyGeneral) {
                                if (state.isAdbConnected && appliedCount > 0) ext.successContent else MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            },
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeMetricTile(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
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
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
        if (status.phase == ApplyPhase.FAILED && status.detail.isNotBlank()) {
            Text(
                text = status.detail.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = ext.errorContent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp)
            )
        }
    }
}
