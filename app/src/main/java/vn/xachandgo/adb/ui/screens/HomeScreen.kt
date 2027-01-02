package vn.xachandgo.adb.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.features.AuditBucket
import vn.xachandgo.adb.ui.AdbConnectionPhase
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.OptimizationPreset
import vn.xachandgo.adb.ui.components.AppIcons
import vn.xachandgo.adb.ui.components.GroupedSurface
import vn.xachandgo.adb.ui.components.MinimalScoreRing
import vn.xachandgo.adb.ui.components.MinimalSegmentedControl
import vn.xachandgo.adb.ui.components.MinimalToggleSwitch
import vn.xachandgo.adb.ui.components.PillActionButton
import vn.xachandgo.adb.ui.components.StatusPill
import vn.xachandgo.adb.ui.theme.LocalAppColors

@Composable
fun HomeScreen(
    state: MainUiState,
    strings: AppStrings,
    viewModel: MainViewModel,
    isTabletWidth: Boolean,
    onStartNotificationPairing: () -> Unit,
    onStopNotificationPairing: () -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onOpenAboutPhoneSettings: () -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("home_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = if (isTabletWidth) Alignment.CenterHorizontally else Alignment.Start
    ) {
        val contentWidthModifier = Modifier
            .fillMaxWidth()
            .let { if (isTabletWidth) it.widthIn(max = 680.dp) else it }

        if (!state.device.isYear2020OrNewer) {
            Pre2020SafetyBanner(
                strings = strings,
                modifier = contentWidthModifier
            )
        }

        if (!state.isAdbConnected) {
            // Ultra-minimal offline Home: ONLY connection card (and finish banner after banking close)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .let { if (isTabletWidth) it.widthIn(max = 560.dp) else it },
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (state.bankingApplied) {
                    SafeFinishBankingCard(
                        state = state,
                        strings = strings,
                        onHideAdb = { viewModel.hideAdbForBanking() }
                    )
                }
                ConnectionHeroCard(
                    state = state,
                    strings = strings,
                    viewModel = viewModel,
                    onStartNotificationPairing = onStartNotificationPairing,
                    onStopNotificationPairing = onStopNotificationPairing,
                    onOpenDeveloperSettings = onOpenDeveloperSettings,
                    onOpenAboutPhoneSettings = onOpenAboutPhoneSettings
                )
            }
        } else {
            Column(
                modifier = contentWidthModifier,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OptimizationSummaryCard(
                    state = state,
                    strings = strings,
                    viewModel = viewModel
                )
                SafeFinishBankingCard(
                    state = state,
                    strings = strings,
                    onHideAdb = { viewModel.hideAdbForBanking() }
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Pre2020SafetyBanner(
    strings: AppStrings,
    modifier: Modifier = Modifier
) {
    val ext = LocalAppColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("device_year_status"),
        shape = MaterialTheme.shapes.medium,
        color = ext.errorContainer,
        border = BorderStroke(1.dp, ext.errorContent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = AppIcons.ErrorTriangle,
                contentDescription = null,
                tint = ext.errorContent,
                modifier = Modifier.size(18.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = strings.statusBlockedPre2020,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ext.errorContent
                )
                Text(
                    text = strings.labelYearFailed,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.errorContent
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionHeroCard(
    state: MainUiState,
    strings: AppStrings,
    viewModel: MainViewModel,
    onStartNotificationPairing: () -> Unit,
    onStopNotificationPairing: () -> Unit,
    onOpenDeveloperSettings: () -> Unit,
    onOpenAboutPhoneSettings: () -> Unit
) {
    val ext = LocalAppColors.current
    var showManualPair by rememberSaveable { mutableStateOf(false) }
    var pairPortInput by rememberSaveable { mutableStateOf(state.discoveredPairingPort?.toString().orEmpty()) }
    var userEditedPort by rememberSaveable { mutableStateOf(false) }
    var pairCodeInput by remember { mutableStateOf("") }

    // Only auto-fill mDNS discovered port if the user hasn't manually edited the field.
    LaunchedEffect(state.discoveredPairingPort) {
        val discovered = state.discoveredPairingPort
        if (!userEditedPort && pairPortInput.isEmpty() && discovered != null) {
            pairPortInput = discovered.toString()
        }
    }

    val parsedPort = pairPortInput.toIntOrNull()
    val isPairInputValid = parsedPort != null &&
        parsedPort in 1..65535 &&
        pairCodeInput.length == 6 &&
        pairCodeInput.all { it.isDigit() }

    val canMutate = state.device.isYear2020OrNewer
    val devDisabled = !state.adbSetupReadiness.devOptionsEnabled
    val titleText = if (devDisabled) strings.connectUnlockDevTitle else strings.connectEnableWifiAdbTitle
    val descText = when {
        state.discoveredConnectPort != null -> strings.adbDetectedConnectPort(state.discoveredConnectPort)
        state.discoveredPairingPort != null -> strings.adbDetectedPairingPort(state.discoveredPairingPort)
        state.hasPairedPreviously -> strings.connectReadyDesc
        else -> strings.connectFirstTimeDesc
    }

    GroupedSurface {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                if (state.isNotificationPairingActive) {
                    StatusPill(
                        text = strings.quickPairNotifActiveBadge,
                        containerColor = ext.successContainer,
                        contentColor = ext.successContent,
                        dotColor = ext.successContent,
                        modifier = Modifier.testTag("notif_pair_active_badge")
                    )
                } else {
                    val (badgeBg, badgeFg, dotColor) = when (state.adbConnectionPhase) {
                        AdbConnectionPhase.PAIRING_REQUIRED,
                        AdbConnectionPhase.ERROR -> Triple(ext.warningContainer, ext.warningContent, ext.warningContent)
                        AdbConnectionPhase.DISCOVERING,
                        AdbConnectionPhase.PAIRING,
                        AdbConnectionPhase.CONNECTING,
                        AdbConnectionPhase.VERIFYING -> Triple(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer,
                            ext.accentGreen
                        )
                        else -> Triple(ext.neutralBadgeBg, ext.neutralBadgeText, ext.neutralBadgeText)
                    }
                    StatusPill(
                        text = strings.adbPhaseLabel(state.adbConnectionPhase),
                        containerColor = badgeBg,
                        contentColor = badgeFg,
                        dotColor = dotColor
                    )
                }
            }

            Text(
                text = descText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Primary action: direct reconnect when paired/port known, otherwise 1-tap notification pairing
            val preferDirectConnect = state.hasPairedPreviously || state.discoveredConnectPort != null
            Button(
                enabled = canMutate && !state.isBusy,
                onClick = {
                    if (preferDirectConnect) {
                        viewModel.connectWirelessAdb()
                    } else if (state.isNotificationPairingActive) {
                        onStopNotificationPairing()
                    } else {
                        onStartNotificationPairing()
                    }
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(if (preferDirectConnect) "btn_connect_adb_hero" else "btn_quick_pair_notification")
            ) {
                Text(
                    text = when {
                        preferDirectConnect -> strings.btnReconnectAdb
                        state.isNotificationPairingActive -> strings.btnStopQuickPairNotif
                        else -> strings.btnQuickPairNotif
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }

            // Secondary row: at most ONE contextual settings link + notification pair trigger if direct connect was primary
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = if (devDisabled) onOpenAboutPhoneSettings else onOpenDeveloperSettings,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, ext.cardBorder),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.testTag(if (devDisabled) "btn_open_about_phone" else "btn_open_dev_options")
                ) {
                    Text(
                        text = if (devDisabled) strings.btnOpenAboutPhone else strings.btnOpenDevOptions,
                        style = MaterialTheme.typography.labelMedium
                    )
                }

                if (preferDirectConnect) {
                    OutlinedButton(
                        enabled = canMutate && !state.isBusy,
                        onClick = {
                            if (state.isNotificationPairingActive) onStopNotificationPairing() else onStartNotificationPairing()
                        },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, ext.cardBorder),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("btn_quick_pair_notification")
                    ) {
                        Text(
                            text = if (state.isNotificationPairingActive) strings.btnStopQuickPairNotif else strings.btnQuickPairNotif,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                TextButton(
                    enabled = canMutate && !state.isBusy,
                    onClick = { showManualPair = !showManualPair },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("btn_toggle_manual_pair")
                ) {
                    Text(
                        text = if (showManualPair) strings.btnHideManualPair else strings.btnToggleManualPair,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            AnimatedVisibility(visible = showManualPair) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = ext.sectionDivider)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = pairPortInput,
                            onValueChange = { raw ->
                                userEditedPort = true
                                pairPortInput = raw.filter { it.isDigit() }.take(5)
                            },
                            enabled = canMutate && !state.isBusy,
                            label = { Text(strings.labelPairPort) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pair_port_input")
                        )
                        OutlinedTextField(
                            value = pairCodeInput,
                            onValueChange = { raw -> pairCodeInput = raw.filter { it.isDigit() }.take(6) },
                            enabled = canMutate && !state.isBusy,
                            label = { Text(strings.labelPairCode) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pair_code_input")
                        )
                    }
                    Button(
                        enabled = canMutate && !state.isBusy && isPairInputValid,
                        onClick = { viewModel.pairWirelessAdb(pairPortInput, pairCodeInput) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_pair_adb")
                    ) {
                        Text(strings.btnPairAndConnect, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptimizationSummaryCard(
    state: MainUiState,
    strings: AppStrings,
    viewModel: MainViewModel
) {
    val ext = LocalAppColors.current
    val isVi = strings.language == AppLanguage.VI
    var showAuditDetails by rememberSaveable { mutableStateOf(false) }
    var showAppliedAuditItems by rememberSaveable { mutableStateOf(false) }

    val audit = state.auditReport
    val selectedRecs = state.effectiveSelectedRecommendations
    val pendingPresetCount = state.pendingCountForPreset(state.selectedPreset, state.includeArtInOneTap)
    val effectivePending = if (audit != null) selectedRecs.size else pendingPresetCount
    val canApply = state.device.isYear2020OrNewer && !state.isBusy && effectivePending > 0

    GroupedSurface(modifier = Modifier.testTag("optimize_summary_card")) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MinimalScoreRing(
                    percent = state.appliedPercent,
                    size = 64.dp,
                    badgeTag = "optimize_percent_badge"
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = strings.optimizeSummaryTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.optimizePercentSummary(
                            state.appliedPercent,
                            state.appliedOptimizationCount,
                            state.totalOptimizationCount
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val summaryLine = audit?.summaryLine(state.language)
                    if (!summaryLine.isNullOrBlank()) {
                        Text(
                            text = summaryLine,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("optimize_audit_summary_line")
                        )
                    }
                    Text(
                        text = strings.optimizeActionableCounts(
                            pending = effectivePending,
                            snapshots = state.snapshots.size
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("optimize_actionable_counts")
                    )
                }
                // Minimum 48x48dp touch target wrapping crisp 36dp visual button.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(
                            enabled = !state.isBusy,
                            role = Role.Button,
                            onClick = { viewModel.refreshDeviceStatus() }
                        )
                        .testTag("btn_refresh_status")
                ) {
                    Surface(
                        shape = CircleShape,
                        color = ext.neutralBadgeBg,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = AppIcons.RefreshIcon,
                                contentDescription = strings.btnRefreshStatus,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            val diag = state.diagnostics
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("diagnostics_chips_row"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (diag?.batteryLevel != null) {
                    StatusPill(
                        text = strings.healthBatteryLabel(diag.batteryLevel, diag.batteryTempC),
                        containerColor = ext.neutralBadgeBg,
                        contentColor = ext.neutralBadgeText
                    )
                }
                if (diag?.freeStorageGb != null) {
                    StatusPill(
                        text = strings.healthStorageLabel(diag.freeStorageGb),
                        containerColor = ext.neutralBadgeBg,
                        contentColor = ext.neutralBadgeText
                    )
                }
                if (diag?.freeRamMb != null) {
                    StatusPill(
                        text = strings.healthRamLabel(diag.freeRamMb),
                        containerColor = ext.neutralBadgeBg,
                        contentColor = ext.neutralBadgeText
                    )
                }
                if (diag == null) {
                    StatusPill(
                        text = strings.adbReadySummary(state.installedPackages.size),
                        containerColor = ext.neutralBadgeBg,
                        contentColor = ext.neutralBadgeText
                    )
                }
            }

            MinimalSegmentedControl(
                options = listOf(
                    OptimizationPreset.RECOMMENDED to if (isVi) "Chuẩn" else "Balanced",
                    OptimizationPreset.BATTERY to if (isVi) "Pin" else "Battery",
                    OptimizationPreset.SMOOTH to if (isVi) "Mượt" else "Smooth"
                ),
                selected = state.selectedPreset,
                enabled = state.device.isYear2020OrNewer && !state.isBusy,
                onSelect = { viewModel.setPreset(it) },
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

            if (audit != null) {
                val pendingItems = audit.recommendations.filter { !it.isApplied }
                val appliedItems = audit.recommendations.filter { it.isApplied }
                val pendingCount = pendingItems.size
                val junkPending = pendingItems.count { it.bucket == AuditBucket.JUNK_AND_BACKGROUND }
                val perfPending = pendingItems.count { it.bucket == AuditBucket.PERFORMANCE_AND_BATTERY }
                val notifPending = pendingItems.count { it.bucket == AuditBucket.NOTIFICATIONS_AND_LOCALE }

                // Flat divider-separated accordion (no redundant card-inside-card border).
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = ext.sectionDivider)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { showAuditDetails = !showAuditDetails }
                            .semantics {
                                stateDescription = if (showAuditDetails) {
                                    if (isVi) "Đang mở rộng" else "Expanded"
                                } else {
                                    if (isVi) "Đang thu gọn" else "Collapsed"
                                }
                            }
                            .padding(vertical = 10.dp)
                            .testTag("btn_toggle_home_audit"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = if (pendingCount == 0) strings.auditAllCleanTitle else strings.auditTitleReady,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isVi) {
                                    "Đã chọn ${selectedRecs.size}/$pendingCount đề xuất • Chạm để tùy chỉnh"
                                } else {
                                    "${selectedRecs.size}/$pendingCount recommendations selected • Tap to customize"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        ChevronIcon(
                            expanded = showAuditDetails,
                            contentDescription = null
                        )
                    }

                    AnimatedVisibility(visible = showAuditDetails) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (junkPending > 0 || perfPending > 0 || notifPending > 0) {
                                FlowRow(
                                    modifier = Modifier.padding(bottom = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (junkPending > 0) {
                                        StatusPill(
                                            text = "${strings.auditBucketJunk}: $junkPending",
                                            containerColor = ext.neutralBadgeBg,
                                            contentColor = ext.neutralBadgeText
                                        )
                                    }
                                    if (perfPending > 0) {
                                        StatusPill(
                                            text = "${strings.auditBucketPerf}: $perfPending",
                                            containerColor = ext.neutralBadgeBg,
                                            contentColor = ext.neutralBadgeText
                                        )
                                    }
                                    if (notifPending > 0) {
                                        StatusPill(
                                            text = "${strings.auditBucketNotif}: $notifPending",
                                            containerColor = ext.neutralBadgeBg,
                                            contentColor = ext.neutralBadgeText
                                        )
                                    }
                                }
                            }

                            pendingItems.forEach { rec ->
                                val isSelected = state.isRecommendationSelected(rec)
                                HorizontalDivider(color = ext.sectionDivider)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .toggleable(
                                            value = isSelected,
                                            enabled = !state.isBusy,
                                            role = Role.Checkbox,
                                            onValueChange = { viewModel.toggleRecommendationSelection(rec) }
                                        )
                                        .padding(vertical = 8.dp)
                                        .testTag("audit_item_${rec.id}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        enabled = !state.isBusy,
                                        onCheckedChange = null
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isVi) rec.titleVi else rec.titleEn,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isVi) rec.impactVi else rec.impactEn,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (rec.featureId == FeatureId.PRIVATE_DNS) {
                                            Text(
                                                text = strings.dnsThirdPartyNotice,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .testTag("dns_third_party_notice")
                                            )
                                        }
                                    }
                                }
                            }

                            if (appliedItems.isNotEmpty()) {
                                HorizontalDivider(color = ext.sectionDivider)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable(role = Role.Button) { showAppliedAuditItems = !showAppliedAuditItems }
                                        .semantics {
                                            stateDescription = if (showAppliedAuditItems) {
                                                if (isVi) "Đang mở rộng" else "Expanded"
                                            } else {
                                                if (isVi) "Đang thu gọn" else "Collapsed"
                                            }
                                        }
                                        .padding(vertical = 8.dp)
                                        .testTag("btn_toggle_audit_done"),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isVi) {
                                            "Đã xong (${appliedItems.size})"
                                        } else {
                                            "Done (${appliedItems.size})"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.successContent,
                                        fontWeight = FontWeight.Medium
                                    )
                                    ChevronIcon(
                                        expanded = showAppliedAuditItems,
                                        size = 16.dp,
                                        tint = ext.successContent,
                                        contentDescription = null
                                    )
                                }

                                AnimatedVisibility(visible = showAppliedAuditItems) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        appliedItems.forEach { rec ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 6.dp)
                                                    .testTag("audit_item_${rec.id}"),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = AppIcons.CheckCircle,
                                                    contentDescription = null,
                                                    tint = ext.successContent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (isVi) rec.titleVi else rec.titleEn,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = ext.sectionDivider)
                }
            }

            // Surfaced directly above CTA so users immediately see why the Apply count changes.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = state.includeArtInOneTap,
                        enabled = !state.isBusy,
                        role = Role.Switch,
                        onValueChange = { viewModel.toggleIncludeArtInOneTap() }
                    )
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.includeArtToggleLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp)
                )
                MinimalToggleSwitch(
                    checked = state.includeArtInOneTap,
                    enabled = !state.isBusy,
                    onCheckedChange = null,
                    modifier = Modifier.testTag("toggle_include_art")
                )
            }

            val applyLabel = when {
                effectivePending == 0 -> strings.btnApplyAllDone
                else -> strings.btnApplySelectedAudit(effectivePending)
            }
            Button(
                enabled = canApply,
                onClick = {
                    if (audit != null) {
                        viewModel.applyAuditRecommendations(state.selectedNotifPackages.toList())
                    } else {
                        viewModel.applyPreset(
                            preset = state.selectedPreset,
                            extraNotifPackages = state.selectedNotifPackages.toList(),
                            includeArt = state.includeArtInOneTap
                        )
                    }
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("btn_apply_all")
            ) {
                Text(
                    text = applyLabel,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun SafeFinishBankingCard(
    state: MainUiState,
    strings: AppStrings,
    onHideAdb: () -> Unit
) {
    val ext = LocalAppColors.current
    if (state.bankingApplied) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("finish_done_banner"),
            shape = MaterialTheme.shapes.medium,
            color = ext.successContainer,
            border = BorderStroke(1.dp, ext.successContent.copy(alpha = 0.4f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = AppIcons.CheckCircle,
                    contentDescription = null,
                    tint = ext.successContent,
                    modifier = Modifier.size(18.dp)
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = strings.finishDoneTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ext.successContent
                    )
                    Text(
                        text = strings.finishDoneDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.successContent
                    )
                }
            }
        }
    } else {
        GroupedSurface {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = strings.stepFinishTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.featBankingDesc,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                PillActionButton(
                    text = strings.btnHideAdb,
                    enabled = state.device.isYear2020OrNewer && state.isAdbConnected && !state.isBusy,
                    onClick = onHideAdb,
                    modifier = Modifier.testTag("btn_hide_adb")
                )
            }
        }
    }
}
