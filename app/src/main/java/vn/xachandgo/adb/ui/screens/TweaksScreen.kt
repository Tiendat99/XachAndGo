package vn.xachandgo.adb.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.PopularAppCategory
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.features.DeviceAuditScanner
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.TweakCategoryFilter
import vn.xachandgo.adb.ui.components.AdbRequiredGate
import vn.xachandgo.adb.ui.components.FeatureStatusBadge
import vn.xachandgo.adb.ui.components.GroupedSurface
import vn.xachandgo.adb.ui.components.MinimalSearchBar
import vn.xachandgo.adb.ui.components.PillActionButton
import vn.xachandgo.adb.ui.components.SectionHeader
import vn.xachandgo.adb.ui.components.StatusPill
import vn.xachandgo.adb.ui.components.appFilterChipColors
import vn.xachandgo.adb.ui.theme.LocalAppColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TweaksScreen(
    state: MainUiState,
    strings: AppStrings,
    viewModel: MainViewModel,
    onOpenAutostartSettings: (String?) -> Unit,
    onGoConnect: () -> Unit = {}
) {
    if (!state.isAdbConnected) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("tweaks_screen")
        ) {
            AdbRequiredGate(
                title = strings.adbGateTitle,
                description = if (!state.device.isYear2020OrNewer) {
                    strings.adbGatePre2020Desc
                } else {
                    strings.adbGateTweaksDesc
                },
                buttonLabel = strings.btnGoConnectAdb,
                onGoConnect = onGoConnect,
                modifier = Modifier.testTag("tweaks_adb_gate")
            )
        }
        return
    }

    val ext = LocalAppColors.current
    val isVi = strings.language == AppLanguage.VI
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(TweakCategoryFilter.ALL) }
    var showCustomNotifInput by remember { mutableStateOf(false) }
    var showCustomDnsInput by remember { mutableStateOf(false) }
    var customDnsInput by remember { mutableStateOf("") }

    val canMutate = state.device.isYear2020OrNewer && state.isAdbConnected && !state.isBusy
    val showNotifFeature = state.driver?.needsNotificationFix ?: (state.device.romRegion == RomRegion.CN)
    val showLocaleFeature = state.driver?.supportsLocaleForce == true
    val showCaptivePortalFeature = state.device.romRegion == RomRegion.CN || state.showAllHardwareTweaks

    val effectiveCategory = if (!showNotifFeature && selectedCategory == TweakCategoryFilter.NOTIFICATIONS) {
        TweakCategoryFilter.ALL
    } else {
        selectedCategory
    }

    val supportedHz = state.deviceCapabilities.supportedRefreshRatesHz
    val supportsRefreshControl = supportedHz.isEmpty() ||
        supportedHz.any { it > 60 } ||
        state.showAllHardwareTweaks
    val supportsBlurControl = state.deviceCapabilities.supportsWindowBlurs || state.showAllHardwareTweaks
    val supportsDozeControl = state.deviceCapabilities.supportsAggressiveDoze || state.showAllHardwareTweaks
    val supportsRamPlusControl = state.deviceCapabilities.supportsRamExpand || state.showAllHardwareTweaks

    val hiddenUnsupportedCount = listOf(
        !supportsRefreshControl,
        !supportsBlurControl,
        !supportsDozeControl,
        !supportsRamPlusControl,
        state.device.romRegion != RomRegion.CN && !showCaptivePortalFeature
    ).count { it }

    val q = searchQuery.trim().lowercase()

    fun matchesFilter(category: TweakCategoryFilter, vararg keywords: String): Boolean {
        val catOk = effectiveCategory == TweakCategoryFilter.ALL || effectiveCategory == category
        if (!catOk) return false
        if (q.isEmpty()) return true
        return keywords.any { it.lowercase().contains(q) }
    }

    val showNotifCard = showNotifFeature && matchesFilter(
        TweakCategoryFilter.NOTIFICATIONS,
        strings.featNotifTitle, strings.featNotifDesc, "zalo", "messenger", "gms", "fcm", "thong bao"
    )
    val showDnsCard = matchesFilter(
        TweakCategoryFilter.PRIVACY_NETWORK,
        strings.featDnsTitle, strings.featDnsDesc, "dns", "adguard", "cloudflare", "quad9", "adblock"
    )
    val showAnimCard = matchesFilter(
        TweakCategoryFilter.DISPLAY_SMOOTH,
        strings.featAnimTitle, strings.featAnimDesc, "animation", "0.5x", "hieu ung", "muot"
    )
    val showRefreshCard = supportsRefreshControl && matchesFilter(
        TweakCategoryFilter.DISPLAY_SMOOTH,
        strings.featRefreshTitle, strings.featRefreshDesc, "hz", "120", "90", "144", "60", "refresh", "tan so"
    )
    val showBlurCard = supportsBlurControl && matchesFilter(
        TweakCategoryFilter.DISPLAY_SMOOTH,
        strings.featBlurTitle, strings.featBlurDesc, "blur", "lam mo", "gpu"
    )
    val showDensityCard = matchesFilter(
        TweakCategoryFilter.DISPLAY_SMOOTH,
        strings.featDensityTitle, strings.featDensityDesc, "dpi", "density", "ti le", "man hinh"
    )
    val showTrimCacheCard = matchesFilter(
        TweakCategoryFilter.BATTERY_BACKGROUND,
        strings.featTrimCacheTitle, strings.featTrimCacheDesc, "cache", "bo nho dem", "rac", "trim"
    )
    val showDozeCard = supportsDozeControl && matchesFilter(
        TweakCategoryFilter.BATTERY_BACKGROUND,
        strings.featDozeTitle, strings.featDozeDesc, "doze", "ngu sau", "pin", "battery"
    )
    val showFixedPerfCard = matchesFilter(
        TweakCategoryFilter.BATTERY_BACKGROUND,
        strings.featFixedPerfTitle, strings.featFixedPerfDesc, "game", "hieu nang", "performance"
    )
    val showRamPlusCard = supportsRamPlusControl && matchesFilter(
        TweakCategoryFilter.BATTERY_BACKGROUND,
        strings.featRamPlusTitle, strings.featRamPlusDesc, "ram", "ram plus", "swap"
    )
    val showCaptiveCard = showCaptivePortalFeature && matchesFilter(
        TweakCategoryFilter.PRIVACY_NETWORK,
        strings.featCaptiveTitle, strings.featCaptiveDesc, "wifi", "captive", "cham than"
    )
    val showLocaleCard = showLocaleFeature && matchesFilter(
        TweakCategoryFilter.CN_BANKING,
        strings.featLocaleTitle, strings.featLocaleDesc, "tieng viet", "locale", "vi-vn"
    )
    val showArtCard = matchesFilter(
        TweakCategoryFilter.CN_BANKING,
        strings.featArtTitle, strings.featArtDesc, "art", "dexopt", "bien dich", "muot"
    )

    val filteredDriverTweaks: List<DriverTweak> = remember(
        state.driver,
        state.device.sdkInt,
        effectiveCategory,
        q
    ) {
        state.applicableTweaks
            .filterNot { it.id in DeviceAuditScanner.BUILTIN_COVERED_TWEAK_IDS }
            .filter { tweak ->
                val mappedCat = mapDriverTweakCategory(tweak.category)
                val catOk = effectiveCategory == TweakCategoryFilter.ALL || effectiveCategory == mappedCat
                val qOk = q.isEmpty() ||
                    tweak.titleVi.lowercase().contains(q) ||
                    tweak.titleEn.lowercase().contains(q) ||
                    tweak.descVi.lowercase().contains(q) ||
                    tweak.descEn.lowercase().contains(q) ||
                    tweak.id.lowercase().contains(q)
                catOk && qOk
            }
    }

    val hasAnyVisibleTweak = showNotifCard || showDnsCard || showAnimCard || showRefreshCard ||
        showBlurCard || showDensityCard || showTrimCacheCard || showDozeCard || showFixedPerfCard ||
        showRamPlusCard || showCaptiveCard || showLocaleCard || showArtCard || filteredDriverTweaks.isNotEmpty()

    val visibleCategories = remember(showNotifFeature) {
        TweakCategoryFilter.entries.filter { it != TweakCategoryFilter.NOTIFICATIONS || showNotifFeature }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("tweaks_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MinimalSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = strings.tweaksSearchHint,
                fieldTag = "tweaks_search_input",
                clearTag = "btn_clear_tweaks_search"
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(visibleCategories) { cat ->
                    FilterChip(
                        selected = effectiveCategory == cat,
                        onClick = { selectedCategory = cat },
                        colors = appFilterChipColors(),
                        label = { Text(categoryLabel(cat, strings), style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.testTag("tweak_cat_${cat.name}")
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("tweaks_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!hasAnyVisibleTweak) {
                item {
                    GroupedSurface(modifier = Modifier.testTag("tweaks_empty_state")) {
                        Text(
                            text = strings.tweaksEmptyFilter,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            if (showNotifCard) {
                item(key = "feat_notif") {
                    NotificationTweakCard(
                        state = state,
                        strings = strings,
                        canMutate = canMutate,
                        showCustomInput = showCustomNotifInput,
                        onToggleCustomInput = { showCustomNotifInput = !showCustomNotifInput },
                        viewModel = viewModel,
                        onOpenAutostart = { onOpenAutostartSettings(state.driver?.autostartComponent) }
                    )
                }
            }

            if (showDnsCard) {
                item(key = "feat_dns") {
                    val status = state.featureStatuses[FeatureId.PRIVATE_DNS] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featDnsTitle,
                        description = strings.featDnsDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PillActionButton(
                                text = strings.btnDnsAdguard,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED && status.detail.contains("adguard", true),
                                onClick = { viewModel.applyPrivateDns("dns.adguard-dns.com") },
                                modifier = Modifier.testTag("btn_dns_adguard")
                            )
                            PillActionButton(
                                text = strings.btnDnsCloudflare,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED && status.detail.contains("cloudflare", true),
                                onClick = { viewModel.applyPrivateDns("one.one.one.one") },
                                modifier = Modifier.testTag("btn_dns_cloudflare")
                            )
                            PillActionButton(
                                text = strings.btnDnsQuad9,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED && status.detail.contains("quad9", true),
                                onClick = { viewModel.applyPrivateDns("dns.quad9.net") },
                                modifier = Modifier.testTag("btn_dns_quad9")
                            )
                            PillActionButton(
                                text = strings.btnDnsReset,
                                enabled = canMutate,
                                onClick = { viewModel.applyPrivateDns("") },
                                modifier = Modifier.testTag("btn_dns_reset")
                            )
                        }
                        TextButton(
                            enabled = canMutate,
                            onClick = { showCustomDnsInput = !showCustomDnsInput },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("btn_toggle_custom_dns")
                        ) {
                            Text(
                                text = if (showCustomDnsInput) strings.dnsCustomHide else strings.dnsCustomToggle,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        AnimatedVisibility(visible = showCustomDnsInput) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = customDnsInput,
                                    onValueChange = { customDnsInput = it },
                                    enabled = canMutate,
                                    placeholder = { Text(strings.dnsCustomHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                PillActionButton(
                                    text = strings.btnDnsApplyCustom,
                                    enabled = canMutate && customDnsInput.isNotBlank(),
                                    onClick = { viewModel.applyPrivateDns(customDnsInput.trim()) }
                                )
                            }
                        }
                    }
                }
            }

            if (showAnimCard) {
                item(key = "feat_anim") {
                    val status = state.featureStatuses[FeatureId.ANIMATION_SCALE] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featAnimTitle,
                        description = strings.featAnimDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PillActionButton(
                                text = strings.featAnimInstant,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED && status.detail.startsWith("0"),
                                onClick = { viewModel.applyAnimationScale("0") }
                            )
                            PillActionButton(
                                text = strings.btnAnimFast,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED && status.detail.contains("0.5"),
                                onClick = { viewModel.applyAnimationScale("0.5") }
                            )
                            PillActionButton(
                                text = strings.btnAnimDefault,
                                enabled = canMutate,
                                onClick = { viewModel.applyAnimationScale("1") }
                            )
                        }
                    }
                }
            }

            if (showRefreshCard) {
                item(key = "feat_refresh") {
                    val status = state.featureStatuses[FeatureId.REFRESH_RATE] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featRefreshTitle,
                        description = strings.featRefreshDesc,
                        status = status,
                        strings = strings
                    ) {
                        val rates = if (supportedHz.isNotEmpty() && !state.showAllHardwareTweaks) {
                            supportedHz
                        } else {
                            listOf(60, 90, 120, 144)
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (60 in rates) {
                                PillActionButton(
                                    text = strings.btnRefresh60,
                                    enabled = canMutate,
                                    highlighted = status.detail.startsWith("60"),
                                    onClick = { viewModel.applyRefreshRate("60", "60") },
                                    modifier = Modifier.testTag("btn_hz_60")
                                )
                            }
                            if (90 in rates) {
                                PillActionButton(
                                    text = strings.btnRefresh90,
                                    enabled = canMutate,
                                    highlighted = status.detail.startsWith("90"),
                                    onClick = { viewModel.applyRefreshRate("90", "90") },
                                    modifier = Modifier.testTag("btn_hz_90")
                                )
                            }
                            if (120 in rates) {
                                PillActionButton(
                                    text = strings.btnRefresh120,
                                    enabled = canMutate,
                                    highlighted = status.detail.startsWith("120"),
                                    onClick = { viewModel.applyRefreshRate("120", "120") },
                                    modifier = Modifier.testTag("btn_hz_120")
                                )
                            }
                            if (144 in rates) {
                                PillActionButton(
                                    text = strings.btnRefresh144,
                                    enabled = canMutate,
                                    highlighted = status.detail.startsWith("144"),
                                    onClick = { viewModel.applyRefreshRate("144", "144") },
                                    modifier = Modifier.testTag("btn_hz_144")
                                )
                            }
                            PillActionButton(
                                text = strings.btnRefreshDefault,
                                enabled = canMutate,
                                onClick = { viewModel.applyRefreshRate("", "") }
                            )
                        }
                    }
                }
            }

            if (showBlurCard) {
                item(key = "feat_blur") {
                    val status = state.featureStatuses[FeatureId.DISABLE_WINDOW_BLURS] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featBlurTitle,
                        description = strings.featBlurDesc,
                        status = status,
                        strings = strings
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillActionButton(
                                text = strings.btnBlurDisable,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED,
                                onClick = { viewModel.applyWindowBlurs(true) },
                                modifier = Modifier.testTag("btn_blur_disable")
                            )
                            PillActionButton(
                                text = strings.btnBlurEnable,
                                enabled = canMutate,
                                onClick = { viewModel.applyWindowBlurs(false) }
                            )
                        }
                    }
                }
            }

            if (showDensityCard) {
                item(key = "feat_density") {
                    val status = state.featureStatuses[FeatureId.DISPLAY_DENSITY] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featDensityTitle,
                        description = strings.featDensityDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PillActionButton(
                                text = strings.btnDensityCompact,
                                enabled = canMutate,
                                onClick = { viewModel.applyDisplayDensity("compact") }
                            )
                            PillActionButton(
                                text = strings.btnDensityLarge,
                                enabled = canMutate,
                                onClick = { viewModel.applyDisplayDensity("large") }
                            )
                            PillActionButton(
                                text = strings.btnDensityReset,
                                enabled = canMutate,
                                onClick = { viewModel.applyDisplayDensity("reset") }
                            )
                        }
                    }
                }
            }

            if (showTrimCacheCard) {
                item(key = "feat_trim_caches") {
                    val status = state.featureStatuses[FeatureId.TRIM_CACHES] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featTrimCacheTitle,
                        description = strings.featTrimCacheDesc,
                        status = status,
                        strings = strings
                    ) {
                        PillActionButton(
                            text = strings.btnTrimCacheNow,
                            enabled = canMutate,
                            highlighted = status.phase == ApplyPhase.APPLIED,
                            onClick = { viewModel.trimAppCaches() },
                            modifier = Modifier.testTag("btn_trim_caches")
                        )
                    }
                }
            }

            if (showDozeCard) {
                item(key = "feat_doze") {
                    val status = state.featureStatuses[FeatureId.AGGRESSIVE_DOZE] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featDozeTitle,
                        description = strings.featDozeDesc,
                        status = status,
                        strings = strings
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillActionButton(
                                text = strings.btnDozeAggressive,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED,
                                onClick = { viewModel.applyAggressiveDoze(true) }
                            )
                            PillActionButton(
                                text = strings.btnDozeDefault,
                                enabled = canMutate,
                                onClick = { viewModel.applyAggressiveDoze(false) }
                            )
                        }
                    }
                }
            }

            if (showFixedPerfCard) {
                item(key = "feat_fixed_perf") {
                    val status = state.featureStatuses[FeatureId.FIXED_PERFORMANCE] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featFixedPerfTitle,
                        description = strings.featFixedPerfDesc,
                        status = status,
                        strings = strings
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillActionButton(
                                text = strings.btnFixedPerfOn,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED,
                                onClick = { viewModel.applyFixedPerformance(true) }
                            )
                            PillActionButton(
                                text = strings.btnFixedPerfOff,
                                enabled = canMutate,
                                onClick = { viewModel.applyFixedPerformance(false) }
                            )
                        }
                    }
                }
            }

            if (showRamPlusCard) {
                item(key = "feat_ram_plus") {
                    val status = state.featureStatuses[FeatureId.RAM_PLUS_OFF] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featRamPlusTitle,
                        description = strings.featRamPlusDesc,
                        status = status,
                        strings = strings
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillActionButton(
                                text = strings.btnRamPlusOff,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED,
                                onClick = { viewModel.applyRamExpandSize("0") }
                            )
                            PillActionButton(
                                text = strings.btnRamPlusDefault,
                                enabled = canMutate,
                                onClick = { viewModel.applyRamExpandSize("4096") }
                            )
                        }
                    }
                }
            }

            if (showCaptiveCard) {
                item(key = "feat_captive") {
                    val status = state.featureStatuses[FeatureId.CAPTIVE_PORTAL_OFF] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featCaptiveTitle,
                        description = strings.featCaptiveDesc,
                        status = status,
                        strings = strings
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillActionButton(
                                text = strings.btnCaptiveOff,
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED,
                                onClick = { viewModel.applyCaptivePortalMode("0") }
                            )
                            PillActionButton(
                                text = strings.btnCaptiveDefault,
                                enabled = canMutate,
                                onClick = { viewModel.applyCaptivePortalMode("1") }
                            )
                        }
                    }
                }
            }

            if (showLocaleCard) {
                item(key = "feat_locale") {
                    val status = state.featureStatuses[FeatureId.FORCE_LOCALE_VI] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featLocaleTitle,
                        description = strings.featLocaleDesc,
                        status = status,
                        strings = strings
                    ) {
                        PillActionButton(
                            text = strings.btnApplyLocaleVi,
                            enabled = canMutate,
                            highlighted = status.phase == ApplyPhase.APPLIED,
                            onClick = { viewModel.applyLocaleVi() },
                            modifier = Modifier.testTag("btn_force_locale")
                        )
                    }
                }
            }

            if (showArtCard) {
                item(key = "feat_art") {
                    val status = state.featureStatuses[FeatureId.ART_DEXOPT] ?: FeatureStatus()
                    TweakCardFrame(
                        title = strings.featArtTitle,
                        description = strings.featArtDesc,
                        status = status,
                        strings = strings
                    ) {
                        PillActionButton(
                            text = strings.btnRunArt,
                            enabled = canMutate,
                            highlighted = status.phase == ApplyPhase.APPLIED,
                            onClick = { viewModel.runArtDexopt() }
                        )
                    }
                }
            }

            if (filteredDriverTweaks.isNotEmpty()) {
                item(key = "header_driver_tweaks") {
                    SectionHeader(
                        title = strings.sectionDriverTweaks,
                        trailingText = state.driver?.brand
                    )
                }
                items(filteredDriverTweaks, key = { "driver_tweak_${it.id}" }) { tweak ->
                    val status = state.tweakStatuses[tweak.id] ?: FeatureStatus()
                    val canRevert = state.snapshots.any { it.type == "tweak_settings" && it.target == tweak.id }
                    TweakCardFrame(
                        title = if (isVi) tweak.titleVi else tweak.titleEn,
                        description = if (isVi) tweak.descVi else tweak.descEn,
                        status = status,
                        strings = strings
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillActionButton(
                                text = if (status.phase == ApplyPhase.APPLIED) strings.badgeApplied else {
                                    if (isVi) "Áp dụng" else "Apply"
                                },
                                enabled = canMutate,
                                highlighted = status.phase == ApplyPhase.APPLIED,
                                onClick = { viewModel.applyDriverTweak(tweak) },
                                modifier = Modifier.testTag("btn_tweak_${tweak.id}")
                            )
                            if (canRevert) {
                                PillActionButton(
                                    text = strings.btnRevertTweak,
                                    enabled = canMutate,
                                    onClick = { viewModel.revertDriverTweak(tweak.id) },
                                    modifier = Modifier.testTag("btn_revert_tweak_${tweak.id}")
                                )
                            }
                        }
                    }
                }
            }

            if (hiddenUnsupportedCount > 0 || state.showAllHardwareTweaks) {
                item(key = "hardware_visibility_toggle") {
                    TextButton(
                        onClick = { viewModel.toggleShowAllHardwareTweaks() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (state.showAllHardwareTweaks) {
                                strings.btnHideUnsupportedTweaks
                            } else {
                                strings.btnShowAllHardwareTweaks
                            },
                            color = ext.accentGreen
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotificationTweakCard(
    state: MainUiState,
    strings: AppStrings,
    canMutate: Boolean,
    showCustomInput: Boolean,
    onToggleCustomInput: () -> Unit,
    viewModel: MainViewModel,
    onOpenAutostart: () -> Unit
) {
    val ext = LocalAppColors.current
    val isVi = strings.language == AppLanguage.VI
    val status = state.featureStatuses[FeatureId.NOTIFICATIONS] ?: FeatureStatus()

    val candidatePackages = remember(state.installedPackages, state.selectedNotifPackages) {
        val detected = if (state.installedPackages.isNotEmpty()) {
            PopularAppsCatalog.ENTRIES
                .filter { it.category == PopularAppCategory.MESSAGING_NOTIFY && it.pkg in state.installedPackages }
                .map { it.pkg }
        } else {
            listOf("com.zing.zalo", "com.facebook.orca")
        }
        (detected + state.selectedNotifPackages).distinct()
    }

    TweakCardFrame(
        title = strings.featNotifTitle,
        description = strings.featNotifDesc,
        status = status,
        strings = strings
    ) {
        if (state.installedPackages.isNotEmpty()) {
            StatusPill(
                text = strings.notifAutoDetectedLabel(candidatePackages.size),
                containerColor = ext.neutralBadgeBg,
                contentColor = ext.neutralBadgeText
            )
        }
        Text(
            text = strings.notifPickerHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            candidatePackages.forEach { pkg ->
                val selected = pkg in state.selectedNotifPackages
                FilterChip(
                    selected = selected,
                    enabled = canMutate,
                    onClick = { viewModel.toggleNotifPackage(pkg) },
                    colors = appFilterChipColors(),
                    label = {
                        Text(
                            text = PopularAppsCatalog.displayNameFor(pkg),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    modifier = Modifier.testTag("notif_chip_$pkg")
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                enabled = canMutate,
                onClick = onToggleCustomInput,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(strings.notifCustomToggle, style = MaterialTheme.typography.labelMedium)
            }
        }
        AnimatedVisibility(visible = showCustomInput) {
            OutlinedTextField(
                value = state.customNotifInput,
                onValueChange = { viewModel.setCustomNotifInput(it) },
                enabled = canMutate,
                label = { Text(strings.featNotifInputLabel) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PillActionButton(
                text = if (status.phase == ApplyPhase.APPLIED) {
                    strings.btnReoptimizeNotif(state.selectedNotifPackages.size)
                } else {
                    strings.btnApplyNotif
                },
                enabled = canMutate,
                highlighted = status.phase == ApplyPhase.APPLIED,
                onClick = { viewModel.fixNotifications(state.selectedNotifPackages.toList()) },
                modifier = Modifier.testTag("btn_fix_notifications")
            )
            OutlinedButton(
                onClick = onOpenAutostart,
                border = BorderStroke(1.dp, ext.cardBorder),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("btn_open_autostart")
            ) {
                Text(
                    text = strings.btnOpenAutostart.ifBlank { if (isVi) "Mở Tự khởi chạy" else "Autostart" },
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun TweakCardFrame(
    title: String,
    description: String,
    status: FeatureStatus,
    strings: AppStrings,
    actions: @Composable () -> Unit
) {
    GroupedSurface {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                FeatureStatusBadge(status = status, strings = strings)
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            actions()
        }
    }
}

private fun categoryLabel(filter: TweakCategoryFilter, strings: AppStrings): String = when (filter) {
    TweakCategoryFilter.ALL -> strings.catAll
    TweakCategoryFilter.NOTIFICATIONS -> strings.catNotif
    TweakCategoryFilter.DISPLAY_SMOOTH -> strings.catDisplaySmooth
    TweakCategoryFilter.BATTERY_BACKGROUND -> strings.catBatteryBg
    TweakCategoryFilter.PRIVACY_NETWORK -> strings.catPrivacyNet
    TweakCategoryFilter.CN_BANKING -> strings.catCnBanking
}

private fun mapDriverTweakCategory(category: String): TweakCategoryFilter = when (category.lowercase()) {
    "notifications", "notification" -> TweakCategoryFilter.NOTIFICATIONS
    "display", "performance", "smooth" -> TweakCategoryFilter.DISPLAY_SMOOTH
    "battery", "background" -> TweakCategoryFilter.BATTERY_BACKGROUND
    "privacy", "network", "dns" -> TweakCategoryFilter.PRIVACY_NETWORK
    else -> TweakCategoryFilter.CN_BANKING
}
