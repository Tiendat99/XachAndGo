package vn.droidtune.adb.ui.screens

import android.content.ComponentName
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.droidtune.adb.core.DriverTweak
import vn.droidtune.adb.core.PopularAppsCatalog
import vn.droidtune.adb.ui.AppLanguage
import vn.droidtune.adb.ui.AppStrings
import vn.droidtune.adb.ui.ApplyPhase
import vn.droidtune.adb.ui.FeatureId
import vn.droidtune.adb.ui.FeatureStatus
import vn.droidtune.adb.ui.MainUiState
import vn.droidtune.adb.ui.MainViewModel
import vn.droidtune.adb.ui.TweakCategoryFilter
import vn.droidtune.adb.ui.components.FeatureStatusBadge
import vn.droidtune.adb.ui.components.KitKatCard
import vn.droidtune.adb.ui.components.KitKatSectionHeader
import vn.droidtune.adb.ui.theme.LocalKitKatColors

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
    var customDnsHost by rememberSaveable { mutableStateOf("") }

    val q = searchQuery.trim().lowercase()
    fun matches(category: TweakCategoryFilter, vararg keywords: String): Boolean {
        val catOk = selectedCategory == TweakCategoryFilter.ALL || selectedCategory == category
        if (!catOk) return false
        if (q.isEmpty()) return true
        return keywords.any { it.lowercase().contains(q) }
    }

    val filteredDriverTweaks = remember(state.applicableTweaks, selectedCategory, q, state.language) {
        state.applicableTweaks.filter { tweak ->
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

    val popularMessaging = remember(state.installedPackages) {
        PopularAppsCatalog.messagingAppsOnDevice(state.installedPackages)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("tweaks_screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text(strings.tweaksSearchHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tweaks_search_input")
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
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.testTag("tweak_cat_${cat.name}")
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .testTag("tweaks_list"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            // 1. Notifications (only when supported on this ROM)
            if (showNotifFeature && matches(TweakCategoryFilter.NOTIFICATIONS, strings.featNotifTitle, strings.featNotifDesc, "zalo", "messenger", "gms", "thông báo", "notification")) {
                item {
                    val status = state.featureStatuses[FeatureId.NOTIFICATIONS] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featNotifTitle,
                        description = strings.featNotifDesc,
                        status = status,
                        strings = strings
                    ) {
                        Text(
                            text = strings.notifPickerHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            popularMessaging.forEach { entry ->
                                val selected = entry.pkg in selectedNotifPackages
                                FilterChip(
                                    selected = selected,
                                    onClick = { onToggleNotifPackage(entry.pkg) },
                                    label = { Text(entry.label, maxLines = 1) },
                                    modifier = Modifier.testTag("notif_chip_${entry.pkg}")
                                )
                            }
                        }
                        TextButton(
                            onClick = { showCustomNotifBox = !showCustomNotifBox },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.testTag("btn_toggle_custom_notif")
                        ) {
                            Text(strings.notifCustomToggle, style = MaterialTheme.typography.labelLarge)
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
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                enabled = canApplyGeneral,
                                onClick = {
                                    val custom = customNotifInput.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                    val targets = (selectedNotifPackages + custom).distinct()
                                    vm.fixNotifications(targets)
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

            // 2. Private DNS
            if (matches(TweakCategoryFilter.PRIVACY_NETWORK, strings.featDnsTitle, strings.featDnsDesc, "dns", "adguard", "cloudflare", "quad9", "quảng cáo")) {
                item {
                    val status = state.featureStatuses[FeatureId.PRIVATE_DNS] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featDnsTitle,
                        description = strings.featDnsDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyPrivateDns("dns.quad9.net") },
                                modifier = Modifier.testTag("btn_dns_quad9")
                            ) {
                                Text(strings.btnDnsQuad9)
                            }
                            TextButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyPrivateDns("") },
                                modifier = Modifier.testTag("btn_dns_reset")
                            ) {
                                Text(strings.btnDnsReset)
                            }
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
                            OutlinedButton(
                                enabled = canApplyGeneral && customDnsHost.isNotBlank(),
                                onClick = { vm.applyPrivateDns(customDnsHost) },
                                modifier = Modifier.testTag("btn_dns_custom")
                            ) {
                                Text(strings.btnDnsApplyCustom)
                            }
                        }
                    }
                }
            }

            // 3. Animation Scale
            if (matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featAnimTitle, strings.featAnimDesc, "0.5x", "animation", "hiệu ứng", "mượt")) {
                item {
                    val status = state.featureStatuses[FeatureId.ANIMATION_SCALE] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featAnimTitle,
                        description = strings.featAnimDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                onClick = { vm.applyAnimationScale("0.0") },
                                modifier = Modifier.testTag("btn_anim_instant")
                            ) {
                                Text(strings.featAnimInstant)
                            }
                            TextButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyAnimationScale("1.0") },
                                modifier = Modifier.testTag("btn_anim_default")
                            ) {
                                Text(strings.btnAnimDefault)
                            }
                        }
                    }
                }
            }

            // 4. Display Refresh Rate
            if (matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featRefreshTitle, strings.featRefreshDesc, "hz", "120hz", "90hz", "60hz", "tần số quét", "refresh")) {
                item {
                    val status = state.featureStatuses[FeatureId.REFRESH_RATE] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featRefreshTitle,
                        description = strings.featRefreshDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyRefreshRate("120.0", "120.0") },
                                modifier = Modifier.testTag("btn_hz_120")
                            ) {
                                Text(strings.btnRefresh120)
                            }
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyRefreshRate("90.0", "90.0") },
                                modifier = Modifier.testTag("btn_hz_90")
                            ) {
                                Text(strings.btnRefresh90)
                            }
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyRefreshRate("60.0", "60.0") },
                                modifier = Modifier.testTag("btn_hz_60")
                            ) {
                                Text(strings.btnRefresh60)
                            }
                            TextButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyRefreshRate("default", "default") },
                                modifier = Modifier.testTag("btn_hz_default")
                            ) {
                                Text(strings.btnRefreshDefault)
                            }
                        }
                    }
                }
            }

            // 5. Window Blurs (Android 12+)
            if (state.device.sdkInt >= 31 && matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featBlurTitle, strings.featBlurDesc, "blur", "mờ", "gpu")) {
                item {
                    val status = state.featureStatuses[FeatureId.DISABLE_WINDOW_BLURS] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featBlurTitle,
                        description = strings.featBlurDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyWindowBlurs(true) },
                                modifier = Modifier.testTag("btn_blur_disable")
                            ) {
                                Text(strings.btnBlurDisable)
                            }
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyWindowBlurs(false) },
                                modifier = Modifier.testTag("btn_blur_enable")
                            ) {
                                Text(strings.btnBlurEnable)
                            }
                        }
                    }
                }
            }

            // 6. Display Density (DPI)
            if (matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featDensityTitle, strings.featDensityDesc, "dpi", "density", "chữ")) {
                item {
                    val status = state.featureStatuses[FeatureId.DISPLAY_DENSITY] ?: FeatureStatus()
                    val phys = state.diagnostics?.physicalDensity ?: 440
                    val compactDpi = (phys * 0.90).toInt().coerceIn(180, 600)
                    val largeDpi = (phys * 1.12).toInt().coerceIn(180, 640)
                    TweakCard(
                        title = strings.featDensityTitle,
                        description = strings.featDensityDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyDisplayDensity(compactDpi.toString()) },
                                modifier = Modifier.testTag("btn_density_compact")
                            ) {
                                Text(strings.btnDensityCompact)
                            }
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyDisplayDensity(largeDpi.toString()) },
                                modifier = Modifier.testTag("btn_density_large")
                            ) {
                                Text(strings.btnDensityLarge)
                            }
                            TextButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyDisplayDensity("reset") },
                                modifier = Modifier.testTag("btn_density_reset")
                            ) {
                                Text(strings.btnDensityReset)
                            }
                        }
                    }
                }
            }

            // 7. Trim App Caches
            if (matches(TweakCategoryFilter.BATTERY_BACKGROUND, strings.featTrimCacheTitle, strings.featTrimCacheDesc, "cache", "bộ nhớ đệm", "dọn")) {
                item {
                    val status = state.featureStatuses[FeatureId.TRIM_CACHES] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featTrimCacheTitle,
                        description = strings.featTrimCacheDesc,
                        status = status,
                        strings = strings
                    ) {
                        Button(
                            enabled = canApplyGeneral,
                            onClick = { vm.trimAppCaches() },
                            modifier = Modifier.testTag("btn_trim_caches")
                        ) {
                            Text(strings.btnTrimCacheNow)
                        }
                    }
                }
            }

            // 8. Aggressive Doze (Android 11+)
            if (state.device.sdkInt >= 30 && matches(TweakCategoryFilter.BATTERY_BACKGROUND, strings.featDozeTitle, strings.featDozeDesc, "doze", "pin", "ngủ sâu")) {
                item {
                    val status = state.featureStatuses[FeatureId.AGGRESSIVE_DOZE] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featDozeTitle,
                        description = strings.featDozeDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Button(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyAggressiveDoze(true) },
                                modifier = Modifier.testTag("btn_doze_aggressive")
                            ) {
                                Text(strings.btnDozeAggressive)
                            }
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyAggressiveDoze(false) },
                                modifier = Modifier.testTag("btn_doze_default")
                            ) {
                                Text(strings.btnDozeDefault)
                            }
                        }
                    }
                }
            }

            // 9. Virtual RAM / RAM Plus
            if (matches(TweakCategoryFilter.BATTERY_BACKGROUND, strings.featRamPlusTitle, strings.featRamPlusDesc, "ram", "ảo", "swap")) {
                item {
                    val status = state.featureStatuses[FeatureId.RAM_PLUS_OFF] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featRamPlusTitle,
                        description = strings.featRamPlusDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyRamExpandSize("0") },
                                modifier = Modifier.testTag("btn_ram_plus_off")
                            ) {
                                Text(strings.btnRamPlusOff)
                            }
                            TextButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyRamExpandSize("4096") },
                                modifier = Modifier.testTag("btn_ram_plus_default")
                            ) {
                                Text(strings.btnRamPlusDefault)
                            }
                        }
                    }
                }
            }

            // 10. Fixed Performance Mode (Gaming, Android 11+)
            if (state.device.sdkInt >= 30 && matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featFixedPerfTitle, strings.featFixedPerfDesc, "game", "hiệu năng", "cpu", "performance")) {
                item {
                    val status = state.featureStatuses[FeatureId.FIXED_PERFORMANCE] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featFixedPerfTitle,
                        description = strings.featFixedPerfDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyFixedPerformance(true) },
                                modifier = Modifier.testTag("btn_fixed_perf_on")
                            ) {
                                Text(strings.btnFixedPerfOn)
                            }
                            TextButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyFixedPerformance(false) },
                                modifier = Modifier.testTag("btn_fixed_perf_off")
                            ) {
                                Text(strings.btnFixedPerfOff)
                            }
                        }
                    }
                }
            }

            // 11. ART App Compilation
            if (matches(TweakCategoryFilter.DISPLAY_SMOOTH, strings.featArtTitle, strings.featArtDesc, "art", "biên dịch", "mượt")) {
                item {
                    val status = state.featureStatuses[FeatureId.ART_DEXOPT] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featArtTitle,
                        description = strings.featArtDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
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
            }

            // 12. Captive Portal Probe
            if (matches(TweakCategoryFilter.PRIVACY_NETWORK, strings.featCaptiveTitle, strings.featCaptiveDesc, "wifi", "captive", "cổng")) {
                item {
                    val status = state.featureStatuses[FeatureId.CAPTIVE_PORTAL_OFF] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featCaptiveTitle,
                        description = strings.featCaptiveDesc,
                        status = status,
                        strings = strings
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyCaptivePortalMode("0") },
                                modifier = Modifier.testTag("btn_captive_off")
                            ) {
                                Text(strings.btnCaptiveOff)
                            }
                            TextButton(
                                enabled = canApplyGeneral,
                                onClick = { vm.applyCaptivePortalMode("1") },
                                modifier = Modifier.testTag("btn_captive_default")
                            ) {
                                Text(strings.btnCaptiveDefault)
                            }
                        }
                    }
                }
            }

            // 13. CN Locale Force & Banking Hide ADB
            if (showLocaleFeature && matches(TweakCategoryFilter.CN_BANKING, strings.featLocaleTitle, strings.featLocaleDesc, "tiếng việt", "locale", "vi-vn")) {
                item {
                    val status = state.featureStatuses[FeatureId.FORCE_LOCALE_VI] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featLocaleTitle,
                        description = strings.featLocaleDesc,
                        status = status,
                        strings = strings
                    ) {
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

            if (matches(TweakCategoryFilter.CN_BANKING, strings.featBankingTitle, strings.featBankingDesc, "ngân hàng", "vneid", "adb", "bank")) {
                item {
                    val status = state.featureStatuses[FeatureId.BANKING_HIDE_ADB] ?: FeatureStatus()
                    TweakCard(
                        title = strings.featBankingTitle,
                        description = strings.featBankingDesc,
                        status = status,
                        strings = strings
                    ) {
                        Button(
                            enabled = canApplyGeneral,
                            onClick = { vm.hideAdbForBanking() },
                            modifier = Modifier.testTag("btn_hide_adb_tweaks")
                        ) {
                            Text(strings.btnHideAdb)
                        }
                    }
                }
            }

            // 14. OEM-Specific Driver Tweaks
            if (filteredDriverTweaks.isNotEmpty()) {
                item {
                    KitKatSectionHeader(
                        title = strings.sectionDriverTweaks,
                        trailingText = "${state.tweaksAppliedCount}/${state.tweaksTotalCount}"
                    )
                }
                items(filteredDriverTweaks, key = { it.id }) { tweak: DriverTweak ->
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
        }
    }
}

@Composable
private fun TweakCard(
    title: String,
    description: String,
    status: FeatureStatus,
    strings: AppStrings,
    actions: @Composable ColumnScope.() -> Unit
) {
    val ext = LocalKitKatColors.current
    KitKatCard(accentColor = if (status.phase == ApplyPhase.APPLIED) ext.successContent else null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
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
