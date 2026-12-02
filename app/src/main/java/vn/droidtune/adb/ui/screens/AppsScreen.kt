package vn.droidtune.adb.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.droidtune.adb.core.BloatwareEntry
import vn.droidtune.adb.core.PopularAppsCatalog
import vn.droidtune.adb.core.ProtectedPackages
import vn.droidtune.adb.ui.AppStrings
import vn.droidtune.adb.ui.MainUiState
import vn.droidtune.adb.ui.MainViewModel
import vn.droidtune.adb.ui.components.KitKatCard
import vn.droidtune.adb.ui.components.StatusPill
import vn.droidtune.adb.ui.theme.LocalKitKatColors

private enum class AppsTabFilter {
    RECOMMENDED,
    ALL_DRIVER,
    ALL_INSTALLED,
    DISABLED_FROZEN
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppsScreen(
    state: MainUiState,
    strings: AppStrings,
    vm: MainViewModel
) {
    val ext = LocalKitKatColors.current
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(AppsTabFilter.RECOMMENDED) }
    val driver = state.driver
    val q = query.trim().lowercase()
    val canMutate = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy

    val filteredBloat = remember(driver?.bloatware, q, filter, state.disabledPackages, state.frozenPackages) {
        driver?.bloatware.orEmpty().filter { item ->
            val matchesQuery = q.isEmpty() ||
                item.label.lowercase().contains(q) ||
                item.pkg.lowercase().contains(q) ||
                item.desc.lowercase().contains(q)
            val matchesFilter = when (filter) {
                AppsTabFilter.RECOMMENDED -> item.removal.equals("Recommended", ignoreCase = true)
                AppsTabFilter.ALL_DRIVER -> true
                AppsTabFilter.DISABLED_FROZEN -> item.pkg in state.disabledPackages || item.pkg in state.frozenPackages
                AppsTabFilter.ALL_INSTALLED -> false
            }
            matchesQuery && matchesFilter
        }
    }

    val filteredInstalled = remember(
        state.installedPackages,
        state.thirdPartyPackages,
        driver?.protectedPackages,
        q,
        filter
    ) {
        if (filter != AppsTabFilter.ALL_INSTALLED) return@remember emptyList<String>()
        val protected = ProtectedPackages.CORE_SYSTEM + driver?.protectedPackages.orEmpty()
        state.installedPackages
            .asSequence()
            .filter { it !in protected }
            .filter { pkg ->
                q.isEmpty() ||
                    pkg.lowercase().contains(q) ||
                    PopularAppsCatalog.displayNameFor(pkg).lowercase().contains(q)
            }
            .sortedWith(
                compareByDescending<String> { it in state.thirdPartyPackages }
                    .thenBy { PopularAppsCatalog.displayNameFor(it).lowercase() }
            )
            .take(120)
            .toList()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("apps_screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = {
                Text(
                    if (filter == AppsTabFilter.ALL_INSTALLED) strings.appsSearchAllHint else strings.debloatSearchHint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("debloat_search_input")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = filter == AppsTabFilter.RECOMMENDED,
                onClick = { filter = AppsTabFilter.RECOMMENDED },
                label = { Text(strings.filterRecommended) },
                modifier = Modifier.testTag("filter_chip_recommended")
            )
            FilterChip(
                selected = filter == AppsTabFilter.ALL_DRIVER,
                onClick = { filter = AppsTabFilter.ALL_DRIVER },
                label = { Text(strings.filterAll) },
                modifier = Modifier.testTag("filter_chip_all")
            )
            FilterChip(
                selected = filter == AppsTabFilter.ALL_INSTALLED,
                onClick = { filter = AppsTabFilter.ALL_INSTALLED },
                label = { Text(strings.appsFilterAllInstalled) },
                modifier = Modifier.testTag("filter_chip_installed")
            )
            FilterChip(
                selected = filter == AppsTabFilter.DISABLED_FROZEN,
                onClick = { filter = AppsTabFilter.DISABLED_FROZEN },
                label = { Text("${strings.filterDisabled} / ${strings.filterFrozen}") },
                modifier = Modifier.testTag("filter_chip_frozen")
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .testTag("settings_tweaks_list"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 20.dp)
        ) {
            if (driver != null && filter != AppsTabFilter.ALL_INSTALLED) {
                item {
                    val candidates = state.recommendedDebloatCandidatesCount
                    val totalRec = state.recommendedDebloatTotalCount
                    val doneRec = state.recommendedDebloatAppliedCount
                    val pctRec = state.debloatRecommendedPercent
                    KitKatCard(accentColor = if (pctRec >= 100 && totalRec > 0) ext.successContent else ext.holoCyan) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.debloatProgressLabel(pctRec, doneRec, totalRec),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(
                                text = "$pctRec%",
                                containerColor = if (pctRec >= 100 && totalRec > 0) ext.successContainer else MaterialTheme.colorScheme.primaryContainer,
                                contentColor = if (pctRec >= 100 && totalRec > 0) ext.successContent else ext.holoCyan
                            )
                        }
                        Button(
                            enabled = canMutate && candidates > 0,
                            onClick = { vm.debloatAllRecommended() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_debloat_all_recommended")
                        ) {
                            Text(strings.btnDebloatAllRecommended(candidates))
                        }
                    }
                }
            }

            if (filter == AppsTabFilter.ALL_INSTALLED) {
                if (filteredInstalled.isEmpty()) {
                    item {
                        KitKatCard {
                            Text(
                                text = if (!state.isAdbConnected) strings.optimizeNeedAdbHint else strings.debloatEmptyFilter,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                } else {
                    items(filteredInstalled, key = { it }) { pkg ->
                        val displayName = PopularAppsCatalog.displayNameFor(pkg)
                        val isThirdParty = pkg in state.thirdPartyPackages
                        val isFrozen = pkg in state.frozenPackages
                        val isRestricted = pkg in state.restrictedPackages
                        val isDisabled = pkg in state.disabledPackages
                        val isPrioritized = pkg in state.prioritizedPackages

                        KitKatCard(
                            accentColor = when {
                                isDisabled || isFrozen -> ext.successContent
                                isRestricted -> ext.holoCyan
                                else -> null
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                ) {
                                    Text(displayName, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = pkg,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusPill(
                                    text = if (isThirdParty) strings.badgeThirdPartyApp else strings.badgeSystemApp,
                                    containerColor = if (isThirdParty) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    contentColor = if (isThirdParty) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isDisabled) {
                                    OutlinedButton(
                                        enabled = canMutate,
                                        onClick = { vm.reEnablePackage(pkg) },
                                        modifier = Modifier.testTag("btn_enable_$pkg")
                                    ) {
                                        Text(strings.btnEnableBack)
                                    }
                                } else {
                                    OutlinedButton(
                                        enabled = canMutate,
                                        onClick = {
                                            if (isFrozen) {
                                                vm.unfreezePackage(pkg)
                                            } else {
                                                vm.freezeItem(BloatwareEntry(pkg, displayName, "Advanced", ""))
                                            }
                                        },
                                        modifier = Modifier.testTag("btn_freeze_$pkg")
                                    ) {
                                        Text(if (isFrozen) strings.btnUnfreezeApp else strings.btnFreezeApp)
                                    }
                                    OutlinedButton(
                                        enabled = canMutate,
                                        onClick = { vm.restrictAppBackground(pkg, !isRestricted) },
                                        modifier = Modifier.testTag("btn_restrict_$pkg")
                                    ) {
                                        Text(if (isRestricted) strings.btnUnrestrictBg else strings.btnRestrictBg)
                                    }
                                    if (state.device.hasGms || driver?.gmsCapable == true) {
                                        OutlinedButton(
                                            enabled = canMutate && !isPrioritized,
                                            onClick = { vm.prioritizeAppNotifications(pkg) },
                                            modifier = Modifier.testTag("btn_prioritize_$pkg")
                                        ) {
                                            Text(if (isPrioritized) strings.btnPrioritizedNotif else strings.btnPrioritizeNotif)
                                        }
                                    }
                                    if (state.device.sdkInt >= 33 && isThirdParty) {
                                        OutlinedButton(
                                            enabled = canMutate,
                                            onClick = { vm.grantRestrictedSettings(pkg) },
                                            modifier = Modifier.testTag("btn_restricted_perm_$pkg")
                                        ) {
                                            Text(strings.btnGrantRestricted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (driver == null) {
                item {
                    KitKatCard {
                        Text(strings.debloatNoDriver, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("debloat_no_driver"))
                    }
                }
            } else if (filteredBloat.isEmpty()) {
                item {
                    KitKatCard {
                        Text(strings.debloatEmptyFilter, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                itemsIndexed(filteredBloat, key = { idx, item -> "${idx}_${item.pkg}" }) { _, item ->
                    val isDisabled = item.pkg in state.disabledPackages
                    val isInstalled = state.installedPackages.isEmpty() || item.pkg in state.installedPackages
                    val isActive = isInstalled && !isDisabled
                    val isFrozen = item.pkg in state.frozenPackages
                    val isRecommended = item.removal.equals("Recommended", ignoreCase = true)

                    KitKatCard(accentColor = if (isDisabled || isFrozen) ext.successContent else null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(item.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = item.pkg,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusPill(
                                text = strings.tierLabel(item.removal),
                                containerColor = if (isRecommended) ext.successContainer else ext.warningContainer,
                                contentColor = if (isRecommended) ext.successContent else ext.warningContent
                            )
                        }
                        if (item.desc.isNotBlank()) {
                            Text(
                                text = item.desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isDisabled) {
                                OutlinedButton(
                                    enabled = canMutate,
                                    onClick = { vm.reEnablePackage(item.pkg) },
                                    modifier = Modifier.testTag("btn_enable_${item.pkg}")
                                ) {
                                    Text(strings.btnEnableBack)
                                }
                            } else {
                                Button(
                                    enabled = canMutate && isActive && isRecommended,
                                    onClick = { vm.debloatItem(item) },
                                    modifier = Modifier.testTag("btn_debloat_${item.pkg}")
                                ) {
                                    Text(
                                        when {
                                            !isRecommended -> strings.btnLockedTier
                                            !isInstalled -> strings.btnNotInstalledApp
                                            else -> strings.btnDisableApp
                                        }
                                    )
                                }
                                OutlinedButton(
                                    enabled = canMutate && isActive && !isFrozen,
                                    onClick = { vm.freezeItem(item) },
                                    modifier = Modifier.testTag("btn_freeze_${item.pkg}")
                                ) {
                                    Text(if (isFrozen) strings.btnFrozenApp else strings.btnFreezeApp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
