package vn.xachandgo.adb.ui.screens

import android.content.ComponentName
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.TweakCategoryFilter
import vn.xachandgo.adb.ui.components.FeatureStatusBadge
import vn.xachandgo.adb.ui.components.GmailGroupPosition
import vn.xachandgo.adb.ui.components.GmailGroupedRow
import vn.xachandgo.adb.ui.components.GmailPillActionButton
import vn.xachandgo.adb.ui.components.GmailSearchBar
import vn.xachandgo.adb.ui.components.GmailToggleSwitch
import vn.xachandgo.adb.ui.components.KitKatSectionHeader
import vn.xachandgo.adb.ui.components.gmailFilterChipColors
import vn.xachandgo.adb.ui.components.groupPositionFor
import vn.xachandgo.adb.ui.theme.LocalKitKatColors

private val BUILTIN_COVERED_TWEAK_IDS = setOf(
    "disable_window_blurs",
    "captive_portal_off",
    "ram_plus_off"
)

private enum class CoreTweakRowKind {
    DNS,
    ANIM,
    REFRESH,
    BLUR,
    DOZE,
    RAM_PLUS,
    FIXED_PERF,
    CAPTIVE,
    DENSITY,
    TRIM,
    ART,
    LOCALE,
    BANKING,
    NOTIF
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TweaksScreen(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel,
    selectedNotifPackages: Set<String>,
    onToggleNotifPackage: (String) -> Unit,
    customNotifInput: String,
    onCustomNotifInputChange: (String) -> Unit,
    includeArtInOneTap: Boolean,
    onToggleIncludeArt: () -> Unit
) {
    val ctx = LocalContext.current
    val ext = LocalKitKatColors.current
    val canApplyGeneral = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy
    val showNotifFeature = state.featureStatuses[FeatureId.NOTIFICATIONS]?.phase != ApplyPhase.UNAVAILABLE
    val showLocaleFeature = state.driver?.supportsLocaleForce == true

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(TweakCategoryFilter.ALL) }
    var showCustomNotifBox by rememberSaveable { mutableStateOf(false) }
    var showSaveNotifGroupBox by rememberSaveable { mutableStateOf(false) }
    var notifGroupName by rememberSaveable { mutableStateOf("") }
    var customDnsHost by rememberSaveable { mutableStateOf("") }
    var expandedRowKey by rememberSaveable { mutableStateOf<String?>(null) }

    val q = searchQuery.trim().lowercase()
    fun matches(category: TweakCategoryFilter, vararg keywords: String): Boolean {
        val catOk = selectedCategory == TweakCategoryFilter.ALL || selectedCategory == category
        if (!catOk) return false
        if (q.isEmpty()) return true
        return keywords.any { it.lowercase().contains(q) }
    }

    val filteredDriverTweaks = remember(state.applicableTweaks, selectedCategory, q, state.language) {
        state.applicableTweaks
            .filter { it.id !in BUILTIN_COVERED_TWEAK_IDS }
            .filter { tweak ->
                val mappedCat = when (tweak.category.lowercase()) {
                    "battery" -> TweakCategoryFilter.BATTERY_BACKGROUND
                    "performance", "display" -> TweakCategoryFilter.DISPLAY_SMOOTH
                    "privacy" -> TweakCategoryFilter.PRIVACY_NETWORK
                    else -> TweakCategoryFilter.BATTERY_BACKGROUND
                }
                val catOk = selectedCategory == TweakCategoryFilter.ALL || selectedCategory == mappedCat
                val title = if (state.language == AppLanguage.VI) tweak.titleVi else tweak.titleEn
                val desc = if (state.language == AppLanguage.VI) tweak.descVi else tweak.descEn
                catOk && (q.isEmpty() || title.lowercase().contains(q) || desc.lowercase().contains(q) || tweak.id.lowercase().contains(q))
            }
    }

    val showDnsCard = matches(TweakCategoryFilter.PRIVACY_NETWORK, strings.featDnsTitle, strings.featDnsDesc, "dns", "adguard", "cloudflare", "quad9", "quảng cáo")
    val showAnimCard = matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featAnimTitle, strings.featAnimDesc, "0.5x", "animation", "hiệu ứng", "mượt")
    val showRefreshCard = matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featRefreshTitle, strings.featRefreshDesc, "hz", "144hz", "120hz", "90hz", "60hz", "tần số quét", "refresh")
    val showBlurCard = state.device.sdkInt >= 31 &&
        (state.deviceCapabilities.supportsWindowBlurs || !state.isAdbConnected || state.showAllHardwareTweaks) &&
        matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featBlurTitle, strings.featBlurDesc, "blur", "mờ", "gpu")
    val showDensityCard = matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featDensityTitle, strings.featDensityDesc, "dpi", "density", "chữ")
    val showTrimCard = matches(TweakCategoryFilter.BATTERY_BACKGROUND, strings.featTrimCacheTitle, strings.featTrimCacheDesc, "cache", "bộ nhớ đệm", "dọn")
    val showDozeCard = state.device.sdkInt >= 30 && matches(TweakCategoryFilter.BATTERY_BACKGROUND, strings.featDozeTitle, strings.featDozeDesc, "doze", "pin", "ngủ sâu")
    val showRamPlusCard = (state.deviceCapabilities.supportsRamExpand || !state.isAdbConnected || state.showAllHardwareTweaks) &&
        matches(TweakCategoryFilter.BATTERY_BACKGROUND, strings.featRamPlusTitle, strings.featRamPlusDesc, "ram", "ảo", "swap")
    val showFixedPerfCard = state.device.sdkInt >= 30 && matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featFixedPerfTitle, strings.featFixedPerfDesc, "game", "hiệu năng", "cpu", "performance")
    val showArtCard = matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featArtTitle, strings.featArtDesc, "art", "biên dịch", "mượt")
    val showCaptiveCard = matches(TweakCategoryFilter.PRIVACY_NETWORK, strings.featCaptiveTitle, strings.featCaptiveDesc, "wifi", "captive", "cổng")
    val showNotifCard = showNotifFeature && matches(TweakCategoryFilter.NOTIFICATIONS, strings.featNotifTitle, strings.featNotifDesc, "zalo", "messenger", "gms", "thông báo", "notification")
    val showLocaleCard = showLocaleFeature && matches(TweakCategoryFilter.CN_BANKING, strings.featLocaleTitle, strings.featLocaleDesc, "tiếng việt", "locale", "vi-vn")
    val showBankingCard = matches(TweakCategoryFilter.CN_BANKING, strings.featBankingTitle, strings.featBankingDesc, "ngân hàng", "vneid", "adb", "bank")

    val visibleCoreRows = buildList {
        if (showNotifCard) add(CoreTweakRowKind.NOTIF)
        if (showDnsCard) add(CoreTweakRowKind.DNS)
        if (showAnimCard) add(CoreTweakRowKind.ANIM)
        if (showRefreshCard) add(CoreTweakRowKind.REFRESH)
        if (showBlurCard) add(CoreTweakRowKind.BLUR)
        if (showDozeCard) add(CoreTweakRowKind.DOZE)
        if (showRamPlusCard) add(CoreTweakRowKind.RAM_PLUS)
        if (showFixedPerfCard) add(CoreTweakRowKind.FIXED_PERF)
        if (showCaptiveCard) add(CoreTweakRowKind.CAPTIVE)
        if (showDensityCard) add(CoreTweakRowKind.DENSITY)
        if (showTrimCard) add(CoreTweakRowKind.TRIM)
        if (showArtCard) add(CoreTweakRowKind.ART)
        if (showLocaleCard) add(CoreTweakRowKind.LOCALE)
        if (showBankingCard) add(CoreTweakRowKind.BANKING)
    }
    val hasAnyVisibleCard = visibleCoreRows.isNotEmpty() || filteredDriverTweaks.isNotEmpty()

    val popularMessaging = remember(state.installedPackages) {
        PopularAppsCatalog.messagingAppsOnDevice(state.installedPackages)
    }
    val detectedNotifyCount = remember(state.installedPackages, state.thirdPartyPackages, state.disabledPackages) {
        PopularAppsCatalog.autoDetectNotificationPackages(
            installedPackages = state.installedPackages,
            thirdPartyPackages = state.thirdPartyPackages,
            disabledPackages = state.disabledPackages + state.uninstalledUser0Packages
        ).size
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("tweaks_screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GmailSearchBar(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            placeholder = strings.tweaksSearchHint,
            fieldTag = "tweaks_search_input",
            clearTag = "btn_clear_tweaks_search"
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TweakCategoryFilter.entries.forEach { cat ->
                val label = when (cat) {
                    TweakCategoryFilter.ALL -> strings.catAll
                    TweakCategoryFilter.NOTIFICATIONS -> strings.catNotif
                    TweakCategoryFilter.DISPLAY_SMOOTH -> strings.catDisplaySmooth
                    TweakCategoryFilter.BATTERY_BACKGROUND -> strings.catBatteryBg
                    TweakCategoryFilter.PRIVACY_NETWORK -> strings.catPrivacyNet
                    TweakCategoryFilter.CN_BANKING -> strings.catCnBanking
                }
                val selected = selectedCategory == cat
                FilterChip(
                    selected = selected,
                    onClick = { selectedCategory = cat },
                    shape = CircleShape,
                    colors = gmailFilterChipColors(),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = ext.cardBorder,
                        selectedBorderColor = Color.Transparent
                    ),
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.testTag("tweak_cat_${cat.name}")
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .testTag("tweaks_list"),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            if (!hasAnyVisibleCard) {
                item {
                    GmailGroupedRow(
                        position = GmailGroupPosition.SINGLE,
                        modifier = Modifier.testTag("tweaks_empty_state")
                    ) {
                        Text(
                            text = strings.tweaksEmptyFilter,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            itemsIndexed(visibleCoreRows, key = { _, kind -> "core_${kind.name}" }) { index, kind ->
                val pos = groupPositionFor(index, visibleCoreRows.size)
                val rowKey = "core_${kind.name}"
                val isExpanded = expandedRowKey == rowKey

                when (kind) {
                    CoreTweakRowKind.DNS -> {
                        val status = state.featureStatuses[FeatureId.PRIVATE_DNS] ?: FeatureStatus()
                        val activeHost = state.activeDnsHost.lowercase()
                        val checked = status.phase == ApplyPhase.APPLIED && activeHost.isNotBlank()
                        GmailTweakSwitchRow(
                            position = pos,
                            title = "${strings.featDnsTitle.substringBefore(" riêng").trim()} (AdGuard)",
                            subtitle = if (checked && state.activeDnsHost.isNotBlank()) state.activeDnsHost else null,
                            description = strings.featDnsDesc,
                            checked = checked,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onCheckedChange = { turnOn ->
                                vm.applyPrivateDns(if (turnOn) "dns.adguard-dns.com" else "")
                            },
                            switchTag = "btn_dns_adguard"
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CompactHzPill(
                                    text = strings.btnDnsCloudflare,
                                    selected = activeHost == "security.cloudflare-dns.com",
                                    enabled = canApplyGeneral,
                                    onClick = { vm.applyPrivateDns("security.cloudflare-dns.com") },
                                    modifier = Modifier.testTag("btn_dns_cloudflare")
                                )
                                CompactHzPill(
                                    text = strings.btnDnsQuad9,
                                    selected = activeHost == "dns.quad9.net",
                                    enabled = canApplyGeneral,
                                    onClick = { vm.applyPrivateDns("dns.quad9.net") },
                                    modifier = Modifier.testTag("btn_dns_quad9")
                                )
                                GmailPillActionButton(
                                    text = strings.btnDnsReset,
                                    enabled = canApplyGeneral,
                                    onClick = { vm.applyPrivateDns("") },
                                    modifier = Modifier.testTag("btn_dns_reset")
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customDnsHost,
                                    onValueChange = { customDnsHost = it },
                                    label = { Text(strings.dnsCustomHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("dns_custom_input")
                                )
                                GmailPillActionButton(
                                    text = strings.btnDnsApplyCustom,
                                    enabled = canApplyGeneral && customDnsHost.isNotBlank(),
                                    onClick = { vm.applyPrivateDns(customDnsHost) },
                                    modifier = Modifier.testTag("btn_dns_custom")
                                )
                            }
                        }
                    }

                    CoreTweakRowKind.ANIM -> {
                        val status = state.featureStatuses[FeatureId.ANIMATION_SCALE] ?: FeatureStatus()
                        val scaleVal = state.activeAnimationScale.toDoubleOrNull()
                        val checked = status.phase == ApplyPhase.APPLIED && (scaleVal == null || scaleVal <= 0.5)
                        GmailTweakSwitchRow(
                            position = pos,
                            title = "${strings.featAnimTitle} (0.5x)",
                            subtitle = if (checked && status.detail.isNotBlank()) status.detail else null,
                            description = strings.featAnimDesc,
                            checked = checked,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onCheckedChange = { turnOn ->
                                vm.applyAnimationScale(if (turnOn) "0.5" else "1.0")
                            },
                            switchTag = "btn_anim_scale"
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CompactHzPill(
                                    text = strings.featAnimInstant,
                                    selected = status.phase == ApplyPhase.APPLIED && scaleVal == 0.0,
                                    enabled = canApplyGeneral,
                                    onClick = { vm.applyAnimationScale("0.0") },
                                    modifier = Modifier.testTag("btn_anim_instant")
                                )
                                GmailPillActionButton(
                                    text = strings.btnAnimDefault,
                                    enabled = canApplyGeneral,
                                    onClick = { vm.applyAnimationScale("1.0") },
                                    modifier = Modifier.testTag("btn_anim_default")
                                )
                            }
                        }
                    }

                    CoreTweakRowKind.REFRESH -> {
                        val status = state.featureStatuses[FeatureId.REFRESH_RATE] ?: FeatureStatus()
                        val activeHz = state.activeRefreshRateLabel.lowercase()
                        GmailGroupedRow(position = pos) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = strings.featRefreshTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (status.phase == ApplyPhase.APPLIED && status.detail.isNotBlank()) {
                                        Text(
                                            text = status.detail,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ext.successContent,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (state.showAllHardwareTweaks || state.deviceCapabilities.supportsHzOption(60)) {
                                        CompactHzPill(
                                            text = strings.btnRefresh60,
                                            selected = activeHz.startsWith("60"),
                                            enabled = canApplyGeneral,
                                            onClick = { vm.applyRefreshRate("60.0", "60.0") },
                                            modifier = Modifier.testTag("btn_hz_60")
                                        )
                                    }
                                    if (state.showAllHardwareTweaks || state.deviceCapabilities.supportsHzOption(90)) {
                                        CompactHzPill(
                                            text = strings.btnRefresh90,
                                            selected = activeHz.startsWith("90"),
                                            enabled = canApplyGeneral,
                                            onClick = { vm.applyRefreshRate("90.0", "90.0") },
                                            modifier = Modifier.testTag("btn_hz_90")
                                        )
                                    }
                                    if (state.showAllHardwareTweaks || state.deviceCapabilities.supportsHzOption(120)) {
                                        CompactHzPill(
                                            text = strings.btnRefresh120,
                                            selected = activeHz.startsWith("120"),
                                            enabled = canApplyGeneral,
                                            onClick = { vm.applyRefreshRate("120.0", "120.0") },
                                            modifier = Modifier.testTag("btn_hz_120")
                                        )
                                    }
                                    if (state.showAllHardwareTweaks || state.deviceCapabilities.supportsHzOption(144)) {
                                        CompactHzPill(
                                            text = strings.btnRefresh144,
                                            selected = activeHz.startsWith("144"),
                                            enabled = canApplyGeneral,
                                            onClick = { vm.applyRefreshRate("144.0", "144.0") },
                                            modifier = Modifier.testTag("btn_hz_144")
                                        )
                                    }
                                    CompactHzPill(
                                        text = strings.btnRefreshDefault,
                                        selected = status.phase != ApplyPhase.APPLIED,
                                        enabled = canApplyGeneral,
                                        onClick = { vm.applyRefreshRate("default", "default") },
                                        modifier = Modifier.testTag("btn_hz_default")
                                    )
                                }
                            }
                        }
                    }

                    CoreTweakRowKind.BLUR -> {
                        val status = state.featureStatuses[FeatureId.DISABLE_WINDOW_BLURS] ?: FeatureStatus()
                        GmailTweakSwitchRow(
                            position = pos,
                            title = strings.featBlurTitle,
                            subtitle = null,
                            description = strings.featBlurDesc,
                            checked = status.phase == ApplyPhase.APPLIED,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onCheckedChange = { vm.applyWindowBlurs(it) },
                            switchTag = "btn_blur_disable"
                        ) {
                            GmailPillActionButton(
                                text = strings.btnBlurEnable,
                                enabled = canApplyGeneral,
                                onClick = { vm.applyWindowBlurs(false) },
                                modifier = Modifier.testTag("btn_blur_enable")
                            )
                        }
                    }

                    CoreTweakRowKind.DOZE -> {
                        val status = state.featureStatuses[FeatureId.AGGRESSIVE_DOZE] ?: FeatureStatus()
                        GmailTweakSwitchRow(
                            position = pos,
                            title = strings.featDozeTitle,
                            subtitle = null,
                            description = strings.featDozeDesc,
                            checked = status.phase == ApplyPhase.APPLIED,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onCheckedChange = { vm.applyAggressiveDoze(it) },
                            switchTag = "btn_doze_aggressive"
                        ) {
                            GmailPillActionButton(
                                text = strings.btnDozeDefault,
                                enabled = canApplyGeneral,
                                onClick = { vm.applyAggressiveDoze(false) },
                                modifier = Modifier.testTag("btn_doze_default")
                            )
                        }
                    }

                    CoreTweakRowKind.RAM_PLUS -> {
                        val status = state.featureStatuses[FeatureId.RAM_PLUS_OFF] ?: FeatureStatus()
                        GmailTweakSwitchRow(
                            position = pos,
                            title = strings.featRamPlusTitle,
                            subtitle = null,
                            description = strings.featRamPlusDesc,
                            checked = status.phase == ApplyPhase.APPLIED,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onCheckedChange = { turnOff ->
                                vm.applyRamExpandSize(if (turnOff) "0" else "4096")
                            },
                            switchTag = "btn_ram_plus_off"
                        ) {
                            GmailPillActionButton(
                                text = strings.btnRamPlusDefault,
                                enabled = canApplyGeneral,
                                onClick = { vm.applyRamExpandSize("4096") },
                                modifier = Modifier.testTag("btn_ram_plus_default")
                            )
                        }
                    }

                    CoreTweakRowKind.FIXED_PERF -> {
                        val status = state.featureStatuses[FeatureId.FIXED_PERFORMANCE] ?: FeatureStatus()
                        GmailTweakSwitchRow(
                            position = pos,
                            title = strings.featFixedPerfTitle,
                            subtitle = null,
                            description = strings.featFixedPerfDesc,
                            checked = status.phase == ApplyPhase.APPLIED,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onCheckedChange = { vm.applyFixedPerformance(it) },
                            switchTag = "btn_fixed_perf_on"
                        ) {
                            GmailPillActionButton(
                                text = strings.btnFixedPerfOff,
                                enabled = canApplyGeneral,
                                onClick = { vm.applyFixedPerformance(false) },
                                modifier = Modifier.testTag("btn_fixed_perf_off")
                            )
                        }
                    }

                    CoreTweakRowKind.CAPTIVE -> {
                        val status = state.featureStatuses[FeatureId.CAPTIVE_PORTAL_OFF] ?: FeatureStatus()
                        GmailTweakSwitchRow(
                            position = pos,
                            title = strings.featCaptiveTitle,
                            subtitle = null,
                            description = strings.featCaptiveDesc,
                            checked = status.phase == ApplyPhase.APPLIED,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onCheckedChange = { turnOff ->
                                vm.applyCaptivePortalMode(if (turnOff) "0" else "1")
                            },
                            switchTag = "btn_captive_off"
                        ) {
                            GmailPillActionButton(
                                text = strings.btnCaptiveDefault,
                                enabled = canApplyGeneral,
                                onClick = { vm.applyCaptivePortalMode("1") },
                                modifier = Modifier.testTag("btn_captive_default")
                            )
                        }
                    }

                    CoreTweakRowKind.DENSITY -> {
                        val status = state.featureStatuses[FeatureId.DISPLAY_DENSITY] ?: FeatureStatus()
                        val phys = state.diagnostics?.physicalDensity ?: 440
                        val compactDpi = (phys * 0.90).toInt().coerceIn(180, 600)
                        val largeDpi = (phys * 1.12).toInt().coerceIn(180, 640)
                        GmailGroupedRow(position = pos) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = strings.featDensityTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FeatureStatusBadge(status = status, strings = strings)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    GmailPillActionButton(
                                        text = strings.btnDensityCompact,
                                        enabled = canApplyGeneral,
                                        onClick = { vm.applyDisplayDensity(compactDpi.toString()) },
                                        modifier = Modifier.testTag("btn_density_compact")
                                    )
                                    GmailPillActionButton(
                                        text = strings.btnDensityLarge,
                                        enabled = canApplyGeneral,
                                        onClick = { vm.applyDisplayDensity(largeDpi.toString()) },
                                        modifier = Modifier.testTag("btn_density_large")
                                    )
                                    GmailPillActionButton(
                                        text = strings.btnDensityReset,
                                        enabled = canApplyGeneral,
                                        onClick = { vm.applyDisplayDensity("reset") },
                                        modifier = Modifier.testTag("btn_density_reset")
                                    )
                                }
                            }
                        }
                    }

                    CoreTweakRowKind.TRIM -> {
                        val status = state.featureStatuses[FeatureId.TRIM_CACHES] ?: FeatureStatus()
                        GmailTweakActionRow(
                            position = pos,
                            title = strings.featTrimCacheTitle,
                            description = strings.featTrimCacheDesc,
                            actionText = strings.btnTrimCacheNow,
                            highlighted = status.phase == ApplyPhase.APPLIED,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onActionClick = { vm.trimAppCaches() },
                            actionTag = "btn_trim_caches"
                        )
                    }

                    CoreTweakRowKind.ART -> {
                        val status = state.featureStatuses[FeatureId.ART_DEXOPT] ?: FeatureStatus()
                        GmailGroupedRow(
                            position = pos,
                            onClick = { expandedRowKey = if (isExpanded) null else rowKey }
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                        Text(
                                            text = strings.featArtTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                        if (isExpanded) {
                                            Text(
                                                text = strings.featArtDesc,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    GmailPillActionButton(
                                        text = strings.btnRunArt,
                                        enabled = canApplyGeneral,
                                        highlighted = status.phase == ApplyPhase.APPLIED,
                                        onClick = { vm.runArtDexopt() },
                                        modifier = Modifier.testTag("btn_art_dexopt")
                                    )
                                }
                                FilterChip(
                                    selected = includeArtInOneTap,
                                    onClick = onToggleIncludeArt,
                                    shape = CircleShape,
                                    colors = gmailFilterChipColors(),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = includeArtInOneTap,
                                        borderColor = ext.cardBorder,
                                        selectedBorderColor = Color.Transparent
                                    ),
                                    label = { Text(strings.includeArtToggleLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.testTag("chip_include_art")
                                )
                            }
                        }
                    }

                    CoreTweakRowKind.LOCALE -> {
                        val status = state.featureStatuses[FeatureId.FORCE_LOCALE_VI] ?: FeatureStatus()
                        GmailTweakActionRow(
                            position = pos,
                            title = strings.featLocaleTitle,
                            description = strings.featLocaleDesc,
                            actionText = strings.btnApplyLocaleVi,
                            highlighted = status.phase == ApplyPhase.APPLIED,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onActionClick = { vm.applyLocaleVi() },
                            actionTag = "btn_force_locale"
                        )
                    }

                    CoreTweakRowKind.BANKING -> {
                        val status = state.featureStatuses[FeatureId.BANKING_HIDE_ADB] ?: FeatureStatus()
                        GmailTweakActionRow(
                            position = pos,
                            title = strings.featBankingTitle,
                            description = strings.featBankingDesc,
                            actionText = strings.btnHideAdb,
                            highlighted = status.phase == ApplyPhase.APPLIED,
                            enabled = canApplyGeneral,
                            expanded = isExpanded,
                            onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                            onActionClick = { vm.hideAdbForBanking() },
                            actionTag = "btn_hide_adb_tweaks"
                        )
                    }

                    CoreTweakRowKind.NOTIF -> {
                        val status = state.featureStatuses[FeatureId.NOTIFICATIONS] ?: FeatureStatus()
                        val customList = customNotifInput.split(",").map { it.trim() }.filter { it.isNotBlank() }
                        val targetCount = (selectedNotifPackages + customList).distinct().size
                        GmailGroupedRow(position = pos) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = strings.featNotifTitle,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (status.phase == ApplyPhase.APPLIED) ext.successContent else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = strings.notifAutoDetectedLabel(detectedNotifyCount),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.holoCyan
                                        )
                                    }
                                    FeatureStatusBadge(status = status, strings = strings)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    popularMessaging.forEach { entry ->
                                        val selected = entry.pkg in selectedNotifPackages
                                        FilterChip(
                                            selected = selected,
                                            onClick = { onToggleNotifPackage(entry.pkg) },
                                            shape = CircleShape,
                                            colors = gmailFilterChipColors(),
                                            border = FilterChipDefaults.filterChipBorder(
                                                enabled = true,
                                                selected = selected,
                                                borderColor = ext.cardBorder,
                                                selectedBorderColor = Color.Transparent
                                            ),
                                            label = { Text(entry.label, maxLines = 1) },
                                            modifier = Modifier.testTag("notif_chip_${entry.pkg}")
                                        )
                                    }
                                }
                                val savedNotifGroups = state.savedAppGroups.filter { it.context == AppGroupContext.NOTIFY_KEEP_ALIVE }
                                if (savedNotifGroups.isNotEmpty()) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        savedNotifGroups.forEach { group ->
                                            GmailPillActionButton(
                                                text = "${group.name} (${group.packages.size})",
                                                enabled = !state.isBusy,
                                                onClick = { vm.applyAppGroup(group) },
                                                modifier = Modifier.testTag("btn_apply_notif_group_${group.id}")
                                            )
                                        }
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    TextButton(
                                        onClick = { showCustomNotifBox = !showCustomNotifBox },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("btn_toggle_custom_notif")
                                    ) {
                                        Text(strings.notifCustomToggle, style = MaterialTheme.typography.labelLarge)
                                    }
                                    TextButton(
                                        onClick = { showSaveNotifGroupBox = !showSaveNotifGroupBox },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("btn_toggle_save_notif_group")
                                    ) {
                                        Text(strings.btnSaveCurrentNotifGroup, style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                                AnimatedVisibility(visible = showCustomNotifBox) {
                                    OutlinedTextField(
                                        value = customNotifInput,
                                        onValueChange = onCustomNotifInputChange,
                                        label = { Text(strings.featNotifInputLabel) },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("notif_pkgs_input")
                                    )
                                }
                                AnimatedVisibility(visible = showSaveNotifGroupBox) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedTextField(
                                            value = notifGroupName,
                                            onValueChange = { notifGroupName = it },
                                            label = { Text(strings.appGroupNameHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("notif_group_name_input")
                                        )
                                        GmailPillActionButton(
                                            text = strings.btnSaveAppGroup,
                                            enabled = notifGroupName.isNotBlank(),
                                            onClick = {
                                                val targets = (selectedNotifPackages + customList).distinct()
                                                vm.saveAppGroup(notifGroupName, AppGroupContext.NOTIFY_KEEP_ALIVE, targets)
                                                notifGroupName = ""
                                                showSaveNotifGroupBox = false
                                            },
                                            modifier = Modifier.testTag("btn_save_notif_group")
                                        )
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        enabled = canApplyGeneral,
                                        shape = CircleShape,
                                        onClick = {
                                            val targets = (selectedNotifPackages + customList).distinct()
                                            vm.fixNotifications(targets)
                                        },
                                        modifier = Modifier.testTag("btn_fix_notifications")
                                    ) {
                                        Text(
                                            if (status.phase == ApplyPhase.APPLIED) {
                                                strings.btnReoptimizeNotif(targetCount)
                                            } else {
                                                strings.btnApplyNotif
                                            }
                                        )
                                    }
                                    val comp = state.driver?.autostartComponent.orEmpty()
                                    if (comp.isNotBlank()) {
                                        OutlinedButton(
                                            shape = CircleShape,
                                            onClick = {
                                                runCatching {
                                                    ctx.startActivity(Intent().setComponent(ComponentName.unflattenFromString(comp)))
                                                }.onFailure {
                                                    runCatching {
                                                        ctx.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                                    }.onFailure {
                                                        runCatching {
                                                            ctx.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                                                        }
                                                    }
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
                }
            }

            // OEM-Specific Driver Tweaks (grouped in one seamless white card block)
            if (filteredDriverTweaks.isNotEmpty()) {
                item {
                    Spacer(Modifier.height(12.dp))
                    KitKatSectionHeader(
                        title = strings.sectionDriverTweaks,
                        trailingText = "${state.tweaksAppliedCount}/${state.tweaksTotalCount}"
                    )
                    Spacer(Modifier.height(6.dp))
                }
                itemsIndexed(filteredDriverTweaks, key = { _, t -> "driver_${t.id}" }) { index, tweak: DriverTweak ->
                    val status = state.tweakStatuses[tweak.id] ?: FeatureStatus()
                    val title = if (state.language == AppLanguage.VI) tweak.titleVi else tweak.titleEn
                    val desc = if (state.language == AppLanguage.VI) tweak.descVi else tweak.descEn
                    val hasSnap = state.snapshots.any { it.type == "tweak_settings" && it.target == tweak.id }
                    val isApplied = status.phase == ApplyPhase.APPLIED
                    val rowKey = "driver_${tweak.id}"
                    val isExpanded = expandedRowKey == rowKey
                    val switchTag = if (isApplied && hasSnap) {
                        "btn_revert_tweak_${tweak.id}"
                    } else {
                        "btn_tweak_${tweak.id}"
                    }
                    GmailTweakSwitchRow(
                        position = groupPositionFor(index, filteredDriverTweaks.size),
                        title = title,
                        subtitle = null,
                        description = desc,
                        checked = isApplied,
                        enabled = canApplyGeneral && (!isApplied || hasSnap),
                        expanded = isExpanded,
                        onRowClick = { expandedRowKey = if (isExpanded) null else rowKey },
                        onCheckedChange = { wantOn ->
                            if (wantOn && !isApplied) {
                                vm.applyDriverTweak(tweak)
                            } else if (!wantOn && isApplied && hasSnap) {
                                vm.revertDriverTweak(tweak.id)
                            }
                        },
                        switchTag = switchTag
                    )
                }
            }

            if (state.isAdbConnected) {
                item {
                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        onClick = { vm.toggleShowAllHardwareTweaks() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("btn_toggle_hardware_tweaks")
                    ) {
                        Text(
                            text = if (state.showAllHardwareTweaks) {
                                strings.btnHideUnsupportedTweaks
                            } else {
                                strings.btnShowAllHardwareTweaks
                            },
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GmailTweakSwitchRow(
    position: GmailGroupPosition,
    title: String,
    subtitle: String?,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    expanded: Boolean,
    onRowClick: () -> Unit,
    onCheckedChange: (Boolean) -> Unit,
    switchTag: String,
    expandedContent: @Composable (() -> Unit)? = null
) {
    val ext = LocalKitKatColors.current
    GmailGroupedRow(position = position) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onRowClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.successContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                GmailToggleSwitch(
                    checked = checked,
                    enabled = enabled,
                    onCheckedChange = onCheckedChange,
                    modifier = Modifier.testTag(switchTag)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (description.isNotBlank()) {
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    expandedContent?.invoke()
                }
            }
        }
    }
}

@Composable
private fun GmailTweakActionRow(
    position: GmailGroupPosition,
    title: String,
    description: String,
    actionText: String,
    highlighted: Boolean,
    enabled: Boolean,
    expanded: Boolean,
    onRowClick: () -> Unit,
    onActionClick: () -> Unit,
    actionTag: String
) {
    GmailGroupedRow(position = position) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onRowClick)
                        .padding(end = 12.dp)
                )
                GmailPillActionButton(
                    text = actionText,
                    enabled = enabled,
                    highlighted = highlighted,
                    onClick = onActionClick,
                    modifier = Modifier.testTag(actionTag)
                )
            }
            AnimatedVisibility(visible = expanded && description.isNotBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CompactHzPill(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ext = LocalKitKatColors.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (selected) ext.successContainer else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) ext.successContent.copy(alpha = 0.35f) else ext.cardBorder
        ),
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) ext.successContent else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}
