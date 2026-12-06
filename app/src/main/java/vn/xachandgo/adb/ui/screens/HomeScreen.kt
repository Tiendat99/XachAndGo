package vn.xachandgo.adb.ui.screens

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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.features.AuditBucket
import vn.xachandgo.adb.features.AuditRecommendation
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
import vn.xachandgo.adb.ui.components.KitKatIcons
import vn.xachandgo.adb.ui.components.MinimalScoreRing
import vn.xachandgo.adb.ui.components.MinimalSegmentedControl
import vn.xachandgo.adb.ui.components.StatusPill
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
    var expandedBucket by rememberSaveable { mutableStateOf<AuditBucket?>(AuditBucket.JUNK_AND_BACKGROUND) }

    // Always sync live mDNS pairing port unless user explicitly typed a custom port
    LaunchedEffect(state.discoveredPairingPort) {
        val detected = state.discoveredPairingPort
        if (detected != null && !userEditedPort) {
            pairPort = detected.toString()
        }
    }

    val appliedPercent = state.appliedPercent
    val totalCount = state.totalOptimizationCount
    val canApplyGeneral = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy
    val presetRemaining = state.pendingCountForPreset(state.selectedPreset, includeArtInOneTap)
    val audit = state.auditReport
    val selectedAuditItems = state.effectiveSelectedRecommendations

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
            .testTag("home_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!state.isAdbConnected) {
            // Calm, single-focus Minimalist Connection Experience
            GmailGroupedSurface(
                modifier = Modifier.testTag("flow_card")
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${state.device.manufacturer} ${state.device.model}".trim(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val driverSubtitle = when {
                                !state.device.isYear2020OrNewer -> strings.statusBlockedPre2020
                                state.driver != null -> "${state.driver.brand} · ${strings.romRegionLabel(state.device.romRegion)}"
                                else -> state.driverStatus
                            }
                            Text(
                                text = driverSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("driver_status_text")
                            )
                        }
                        if (!state.device.isYear2020OrNewer) {
                            StatusPill(
                                text = strings.labelYearFailed,
                                containerColor = ext.errorContainer,
                                contentColor = ext.errorContent,
                                modifier = Modifier.testTag("device_year_status")
                            )
                        } else if (state.driverError) {
                            TextButton(
                                onClick = { vm.loadDriver() },
                                enabled = !state.isBusy,
                                modifier = Modifier.testTag("btn_home_retry_driver")
                            ) {
                                Text(strings.btnRetryProfile, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    HorizontalDivider(color = ext.cardBorder)

                    val readiness = state.adbSetupReadiness
                    val hasPaired = state.hasPairedPreviously || state.discoveredConnectPort != null
                    val discoveryLive = when {
                        state.discoveredConnectPort != null -> strings.adbDetectedConnectPort(state.discoveredConnectPort)
                        state.discoveredPairingPort != null -> strings.adbDetectedPairingPort(state.discoveredPairingPort)
                        hasPaired -> strings.connectReadyDesc
                        else -> strings.connectFirstTimeDesc
                    }

                    Text(
                        text = if (!readiness.devOptionsEnabled && !hasPaired) {
                            strings.connectUnlockDevTitle
                        } else {
                            strings.connectEnableWifiAdbTitle
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = discoveryLive,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.discoveredConnectPort != null || state.discoveredPairingPort != null) {
                            ext.successContent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )

                    // Context-aware 1-line OEM guidance
                    val brandTip = if (state.language == AppLanguage.VI) readiness.brandHintVi else readiness.brandHintEn
                    if (brandTip.isNotBlank()) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = brandTip,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (!readiness.devOptionsEnabled) {
                                    TextButton(
                                        onClick = { vn.xachandgo.adb.openAboutPhoneSettingsSafely(ctx) },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("btn_open_about_phone")
                                    ) {
                                        Text(strings.btnOpenAboutPhone, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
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

                    if (hasPaired) {
                        Button(
                            onClick = { vm.connectWirelessAdb() },
                            enabled = !state.isBusy,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("btn_reconnect_adb")
                        ) {
                            Text(strings.btnReconnectAdb, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onToggleNotificationPairing,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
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
                                .heightIn(min = 50.dp)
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
                                .heightIn(min = 44.dp)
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
                                text = if (showManualPair) strings.btnHideManualPair else strings.btnToggleManualPair,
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
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_pair_adb")
                                ) {
                                    Text(strings.btnPairAndConnect, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = { vn.xachandgo.adb.openDeveloperSettingsSafely(ctx) },
                                    shape = CircleShape,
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

            if (state.bankingApplied) {
                MinimalBankingDoneCard(strings = strings)
            }
        } else {
            // Connected Minimalist Optimization & Smart Audit Experience
            // 1. Hero Health & Score Ring
            GmailGroupedSurface(
                modifier = Modifier.testTag("optimize_summary_card")
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        MinimalScoreRing(
                            percent = appliedPercent,
                            size = 68.dp,
                            badgeTag = "optimize_percent_badge"
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = if (appliedPercent >= 100 && totalCount > 0) {
                                    strings.auditAllCleanTitle
                                } else {
                                    strings.auditTitleReady
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = audit?.summaryLine(state.language)
                                    ?: strings.optimizePercentSummary(appliedPercent, state.appliedOptimizationCount, totalCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { vm.refreshDeviceStatus() },
                            enabled = !state.isBusy,
                            modifier = Modifier.testTag("btn_refresh_status")
                        ) {
                            Icon(
                                imageVector = KitKatIcons.RefreshIcon,
                                contentDescription = strings.btnRefreshStatus,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Minimal single-row vitals typography (no pill soup)
                    state.diagnostics?.let { diag ->
                        val vitals = buildList {
                            diag.batteryLevel?.let { add(strings.healthBatteryLabel(it, diag.batteryTempC)) }
                            diag.freeStorageGb?.let { add(strings.healthStorageLabel(it)) }
                            diag.freeRamMb?.let { add(strings.healthRamLabel(it)) }
                            if (state.activeDnsHost.isNotBlank()) add(state.activeDnsHost)
                            if (state.activeRefreshRateLabel.isNotBlank()) add(state.activeRefreshRateLabel)
                        }
                        if (vitals.isNotEmpty()) {
                            Text(
                                text = vitals.joinToString("  ·  "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("diagnostics_chips_row")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val driverLabel = when {
                            !state.device.isYear2020OrNewer -> strings.statusBlockedPre2020
                            state.driver != null -> "${state.driver.brand} · ${strings.romRegionLabel(state.device.romRegion)}"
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
                            TextButton(
                                onClick = { vm.loadDriver() },
                                enabled = !state.isBusy,
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("btn_home_retry_driver")
                            ) {
                                Text(strings.btnRetryProfile, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            // 2. Preset & Smart Audit Card
            val presetOptions = remember(strings) {
                listOf(
                    OptimizationPreset.RECOMMENDED to strings.presetRecommendedTitle.substringBefore(" ("),
                    OptimizationPreset.BATTERY to strings.presetBatteryTitle,
                    OptimizationPreset.SMOOTH to strings.presetSmoothTitle
                )
            }
            GmailGroupedSurface(
                modifier = Modifier.testTag("flow_card")
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MinimalSegmentedControl(
                        options = presetOptions,
                        selected = state.selectedPreset,
                        onSelect = { vm.setPreset(it) },
                        itemTag = { "preset_chip_${it.name}" }
                    )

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

                    // Smart Detected Buckets (Interactive Minimalist Accordion)
                    if (audit != null && audit.recommendations.isNotEmpty()) {
                        val grouped = remember(audit.recommendations) {
                            AuditBucket.entries.mapNotNull { bucket ->
                                val items = audit.recommendations.filter { it.bucket == bucket }
                                if (items.isEmpty()) null else bucket to items
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
                                .padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            grouped.forEachIndexed { bIdx, (bucket, items) ->
                                val bucketTitle = when (bucket) {
                                    AuditBucket.JUNK_AND_BACKGROUND -> strings.auditBucketJunk
                                    AuditBucket.PERFORMANCE_AND_BATTERY -> strings.auditBucketPerf
                                    AuditBucket.NOTIFICATIONS_AND_LOCALE -> strings.auditBucketNotif
                                }
                                val pendingInBucket = items.count { !it.isApplied }
                                val selectedInBucket = items.count { !it.isApplied && state.isRecommendationSelected(it) }
                                val isOpen = expandedBucket == bucket

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { expandedBucket = if (isOpen) null else bucket }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = bucketTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = if (pendingInBucket == 0) "✓" else "$selectedInBucket/$pendingInBucket",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (pendingInBucket == 0) ext.successContent else ext.holoCyan,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                AnimatedVisibility(visible = isOpen) {
                                    Column(
                                        modifier = Modifier.padding(start = 6.dp, end = 10.dp, bottom = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        items.forEach { rec ->
                                            val checked = state.isRecommendationSelected(rec)
                                            val title = if (state.language == AppLanguage.VI) rec.titleVi else rec.titleEn
                                            val impact = if (state.language == AppLanguage.VI) rec.impactVi else rec.impactEn
                                            AuditCheckRow(
                                                title = title,
                                                impact = impact,
                                                isApplied = rec.isApplied,
                                                checked = checked,
                                                onToggle = { vm.toggleRecommendationSelection(rec) }
                                            )
                                        }
                                    }
                                }

                                if (bIdx < grouped.lastIndex) {
                                    HorizontalDivider(
                                        color = ext.cardBorder.copy(alpha = 0.7f),
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                }
                            }
                        }
                    }

                    val hasCustomSelection = state.deselectedRecommendationIds.isNotEmpty() ||
                        state.customSelectedRecommendationIds.isNotEmpty()
                    val ctaCount = if (hasCustomSelection) selectedAuditItems.size else presetRemaining
                    val isAllDone = presetRemaining == 0 && totalCount > 0 && !hasCustomSelection

                    Button(
                        enabled = canApplyGeneral,
                        onClick = {
                            if (hasCustomSelection) {
                                vm.applyAuditRecommendations(selectedNotifPackages.toList())
                            } else {
                                vm.applyPreset(
                                    preset = state.selectedPreset,
                                    extraNotifPackages = selectedNotifPackages.toList(),
                                    includeArt = includeArtInOneTap
                                )
                            }
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isAllDone) ext.successContent else MaterialTheme.colorScheme.primary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("btn_apply_all")
                    ) {
                        Icon(
                            imageVector = if (isAllDone) KitKatIcons.CheckCircle else KitKatIcons.SpeedBolt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when {
                                isAllDone -> strings.btnApplyAllDone
                                hasCustomSelection -> strings.btnApplySelectedAudit(ctaCount)
                                presetRemaining > 0 -> strings.btnApplyAllRemaining(presetRemaining)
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
                                text = if (showChecklistPreview) strings.btnHidePresetItems else strings.btnPreviewPresetItems(totalCount),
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

            // 3. Minimalist Safe Finish for Banking / VNeID
            GmailGroupedSurface {
                if (state.bankingApplied && !state.isAdbConnected) {
                    MinimalBankingDoneCard(strings = strings)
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
                            .padding(horizontal = 18.dp, vertical = 14.dp),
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
                            color = if (state.isAdbConnected && state.appliedOptimizationCount > 0 && canApplyGeneral) {
                                ext.successContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                            }
                        ) {
                            Text(
                                text = "›",
                                style = MaterialTheme.typography.titleLarge,
                                color = if (canApplyGeneral) {
                                    if (state.isAdbConnected && state.appliedOptimizationCount > 0) ext.successContent else MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalBankingDoneCard(strings: AppStrings) {
    val ext = LocalKitKatColors.current
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = ext.successContainer,
        border = BorderStroke(1.dp, ext.successContent.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("finish_done_banner")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = strings.finishDoneTitle,
                style = MaterialTheme.typography.titleSmall,
                color = ext.successContent,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = strings.finishDoneDesc,
                style = MaterialTheme.typography.bodySmall,
                color = ext.successContent
            )
        }
    }
}

@Composable
private fun AuditCheckRow(
    title: String,
    impact: String,
    isApplied: Boolean,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val ext = LocalKitKatColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = !isApplied, onClick = onToggle)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = isApplied || checked,
            onCheckedChange = { if (!isApplied) onToggle() },
            enabled = !isApplied,
            colors = CheckboxDefaults.colors(
                checkedColor = ext.holoCyan,
                disabledCheckedColor = ext.successContent.copy(alpha = 0.7f)
            )
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = if (isApplied) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (impact.isNotBlank()) {
                Text(
                    text = impact,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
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
