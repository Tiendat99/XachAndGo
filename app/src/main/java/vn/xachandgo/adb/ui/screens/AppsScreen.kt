package vn.xachandgo.adb.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.PopularAppCategory
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.ProtectedPackages
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.components.GmailAppAvatar
import vn.xachandgo.adb.ui.components.GmailSearchBar
import vn.xachandgo.adb.ui.components.KitKatCard
import vn.xachandgo.adb.ui.components.StatusPill
import vn.xachandgo.adb.ui.theme.LocalKitKatColors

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
    var showAppGroups by rememberSaveable { mutableStateOf(false) }
    var groupNameInput by rememberSaveable { mutableStateOf("") }
    var groupPkgsInput by rememberSaveable { mutableStateOf("") }
    var groupContext by rememberSaveable { mutableStateOf(AppGroupContext.NOTIFY_KEEP_ALIVE) }
    val driver = state.driver
    val q = query.trim().lowercase()
    val canMutate = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy

    val filteredBloat = remember(
        driver?.bloatware,
        q,
        filter,
        state.installedPackages,
        state.disabledPackages,
        state.uninstalledUser0Packages,
        state.frozenPackages
    ) {
        driver?.bloatware.orEmpty().filter { item ->
            val matchesQuery = q.isEmpty() ||
                item.label.lowercase().contains(q) ||
                item.pkg.lowercase().contains(q) ||
                item.desc.lowercase().contains(q)
            val matchesFilter = when (filter) {
                AppsTabFilter.RECOMMENDED -> item.removal.equals("Recommended", ignoreCase = true)
                AppsTabFilter.ALL_DRIVER -> true
                AppsTabFilter.DISABLED_FROZEN ->
                    item.pkg in state.disabledPackages ||
                        item.pkg in state.uninstalledUser0Packages ||
                        item.pkg in state.frozenPackages
                AppsTabFilter.ALL_INSTALLED -> false
            }
            matchesQuery && matchesFilter
        }.sortedWith(
            compareBy<BloatwareEntry> { item ->
                val isRemoved = item.pkg in state.disabledPackages ||
                    item.pkg in state.uninstalledUser0Packages ||
                    item.pkg in state.frozenPackages
                val isInstalled = state.installedPackages.isEmpty() ||
                    item.pkg in state.installedPackages ||
                    item.pkg in state.uninstalledUser0Packages
                when {
                    isInstalled && !isRemoved -> 0
                    isRemoved -> 1
                    else -> 2
                }
            }.thenByDescending { it.removal.equals("Recommended", ignoreCase = true) }
        )
    }

    val extraManagedPackages = remember(
        driver?.bloatware,
        state.disabledPackages,
        state.uninstalledUser0Packages,
        state.frozenPackages,
        state.restrictedPackages,
        q,
        filter
    ) {
        if (filter != AppsTabFilter.DISABLED_FROZEN) return@remember emptyList<String>()
        val driverPkgs = driver?.bloatware.orEmpty().map { it.pkg }.toSet()
        (state.disabledPackages + state.uninstalledUser0Packages + state.frozenPackages + state.restrictedPackages)
            .asSequence()
            .filter { it !in driverPkgs }
            .filter { pkg ->
                q.isEmpty() ||
                    pkg.lowercase().contains(q) ||
                    PopularAppsCatalog.displayNameFor(pkg).lowercase().contains(q)
            }
            .sortedBy { PopularAppsCatalog.displayNameFor(it).lowercase() }
            .toList()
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
        GmailSearchBar(
            query = query,
            onQueryChange = { query = it },
            placeholder = if (filter == AppsTabFilter.ALL_INSTALLED) strings.appsSearchAllHint else strings.debloatSearchHint,
            fieldTag = "debloat_search_input",
            clearTag = "btn_clear_apps_search"
        )

        val managedCount = (state.disabledPackages + state.uninstalledUser0Packages + state.frozenPackages + state.restrictedPackages).size
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = filter == AppsTabFilter.RECOMMENDED,
                onClick = { filter = AppsTabFilter.RECOMMENDED },
                label = {
                    val recTotal = state.recommendedDebloatTotalCount
                    Text(if (recTotal > 0) "${strings.filterRecommended} ($recTotal)" else strings.filterRecommended)
                },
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
                label = {
                    val base = "${strings.filterDisabled} / ${strings.filterFrozen}"
                    Text(if (managedCount > 0) "$base ($managedCount)" else base)
                },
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
            if (filter == AppsTabFilter.DISABLED_FROZEN && managedCount > 0) {
                item {
                    KitKatCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${strings.filterDisabled} / ${strings.filterFrozen} ($managedCount)",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(
                                text = "$managedCount",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Button(
                            enabled = canMutate,
                            onClick = { vm.restoreAllManagedApps() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_restore_all_apps")
                        ) {
                            Text(strings.btnRestoreAllApps(managedCount))
                        }
                    }
                }
            }

            if (driver != null && filter != AppsTabFilter.ALL_INSTALLED && filter != AppsTabFilter.DISABLED_FROZEN) {
                item {
                    val candidates = state.recommendedDebloatCandidatesCount
                    val totalRec = state.recommendedDebloatTotalCount
                    val doneRec = state.recommendedDebloatAppliedCount
                    val pctRec = state.debloatRecommendedPercent
                    KitKatCard(accentColor = if (pctRec >= 100 && totalRec > 0) ext.successContent else null) {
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
                                contentColor = if (pctRec >= 100 && totalRec > 0) ext.successContent else MaterialTheme.colorScheme.onPrimaryContainer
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
                                isRestricted -> MaterialTheme.colorScheme.primary
                                else -> null
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GmailAppAvatar(
                                    label = displayName,
                                    isHighlighted = isDisabled || isFrozen || isPrioritized
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 4.dp)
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
            } else if (filteredBloat.isEmpty() && extraManagedPackages.isEmpty()) {
                item {
                    KitKatCard {
                        Text(strings.debloatEmptyFilter, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } else {
                itemsIndexed(filteredBloat, key = { idx, item -> "${idx}_${item.pkg}" }) { _, item ->
                    val isDisabled = item.pkg in state.disabledPackages
                    val isUninstalledU0 = item.pkg in state.uninstalledUser0Packages
                    val isDisabledOrRemoved = isDisabled || isUninstalledU0
                    val isInstalled = state.installedPackages.isEmpty() ||
                        item.pkg in state.installedPackages ||
                        isUninstalledU0
                    val isActive = isInstalled && !isDisabledOrRemoved
                    val isFrozen = item.pkg in state.frozenPackages
                    val isRecommended = item.removal.equals("Recommended", ignoreCase = true)

                    KitKatCard(accentColor = if (isDisabledOrRemoved || isFrozen) ext.successContent else null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GmailAppAvatar(
                                label = item.label,
                                isHighlighted = isDisabledOrRemoved || isFrozen
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 4.dp)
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
                                text = when {
                                    isUninstalledU0 -> strings.badgeUninstalledUser0
                                    isDisabled -> strings.btnDisabledApp
                                    isFrozen -> strings.btnFrozenApp
                                    else -> strings.tierLabel(item.removal)
                                },
                                containerColor = if (isDisabledOrRemoved || isFrozen || isRecommended) ext.successContainer else ext.warningContainer,
                                contentColor = if (isDisabledOrRemoved || isFrozen || isRecommended) ext.successContent else ext.warningContent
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
                            if (isDisabledOrRemoved) {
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
                                    enabled = canMutate && isActive,
                                    onClick = {
                                        if (isFrozen) {
                                            vm.unfreezePackage(item.pkg)
                                        } else {
                                            vm.freezeItem(item)
                                        }
                                    },
                                    modifier = Modifier.testTag("btn_freeze_${item.pkg}")
                                ) {
                                    Text(if (isFrozen) strings.btnUnfreezeApp else strings.btnFreezeApp)
                                }
                            }
                        }
                    }
                }
                if (extraManagedPackages.isNotEmpty()) {
                    items(extraManagedPackages, key = { "extra_$it" }) { pkg ->
                        val displayName = PopularAppsCatalog.displayNameFor(pkg)
                        val isDisabled = pkg in state.disabledPackages || pkg in state.uninstalledUser0Packages
                        val isFrozen = pkg in state.frozenPackages
                        val isRestricted = pkg in state.restrictedPackages
                        KitKatCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GmailAppAvatar(label = displayName, isHighlighted = true)
                                Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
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
                                    text = when {
                                        isFrozen -> strings.btnFrozenApp
                                        isRestricted -> strings.badgeRestrictedApp
                                        else -> strings.btnDisabledApp
                                    },
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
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
                                }
                                if (isFrozen) {
                                    OutlinedButton(
                                        enabled = canMutate,
                                        onClick = { vm.unfreezePackage(pkg) },
                                        modifier = Modifier.testTag("btn_freeze_$pkg")
                                    ) {
                                        Text(strings.btnUnfreezeApp)
                                    }
                                }
                                if (isRestricted) {
                                    OutlinedButton(
                                        enabled = canMutate,
                                        onClick = { vm.restrictAppBackground(pkg, false) },
                                        modifier = Modifier.testTag("btn_restrict_$pkg")
                                    ) {
                                        Text(strings.btnUnrestrictBg)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                KitKatCard(modifier = Modifier.testTag("app_context_groups_card")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(strings.sectionAppContextGroupsTitle, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = strings.sectionAppContextGroupsDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { showAppGroups = !showAppGroups },
                            modifier = Modifier.testTag("btn_toggle_app_groups")
                        ) {
                            Text(
                                if (showAppGroups) strings.btnHideAdvanced
                                else "${strings.btnShowAdvanced} (${state.savedAppGroups.size})"
                            )
                        }
                    }
                    AnimatedVisibility(visible = showAppGroups) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HorizontalDivider(color = ext.cardBorder)
                            if (state.savedAppGroups.isEmpty()) {
                                Text(
                                    text = strings.appGroupEmpty,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                state.savedAppGroups.forEach { group ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                text = "${group.name} (${group.packages.size})",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Text(
                                                text = "${strings.appGroupContextLabel(group.context)} • ${group.packages.joinToString(", ")}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            OutlinedButton(
                                                enabled = !state.isBusy && (group.context == AppGroupContext.NOTIFY_KEEP_ALIVE || canMutate),
                                                onClick = { vm.applyAppGroup(group) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.testTag("btn_apply_app_group_${group.id}")
                                            ) {
                                                Text(strings.btnApplyAppGroup)
                                            }
                                            TextButton(
                                                onClick = { vm.deleteAppGroup(group.id) },
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                                modifier = Modifier.testTag("btn_delete_app_group_${group.id}")
                                            ) {
                                                Text("✕")
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = ext.cardBorder)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                AppGroupContext.entries.forEach { ctxOption ->
                                    FilterChip(
                                        selected = groupContext == ctxOption,
                                        onClick = { groupContext = ctxOption },
                                        label = { Text(strings.appGroupContextLabel(ctxOption)) },
                                        modifier = Modifier.testTag("app_group_ctx_${ctxOption.name}")
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = groupNameInput,
                                onValueChange = { groupNameInput = it },
                                label = { Text(strings.appGroupNameHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("app_group_name_input")
                            )
                            val catalogChips = remember(groupContext) {
                                val targetCat = if (groupContext == AppGroupContext.NOTIFY_KEEP_ALIVE) {
                                    PopularAppCategory.MESSAGING_NOTIFY
                                } else {
                                    PopularAppCategory.BACKGROUND_BATTERY_HOG
                                }
                                PopularAppsCatalog.ENTRIES.filter { it.category == targetCat }.take(8)
                            }
                            val currentGroupSet = remember(groupPkgsInput) {
                                groupPkgsInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                catalogChips.forEach { entry ->
                                    val picked = entry.pkg in currentGroupSet
                                    FilterChip(
                                        selected = picked,
                                        onClick = {
                                            val updated = if (picked) currentGroupSet - entry.pkg else currentGroupSet + entry.pkg
                                            groupPkgsInput = updated.joinToString(", ")
                                        },
                                        label = { Text(entry.label, maxLines = 1) },
                                        modifier = Modifier.testTag("app_group_chip_${entry.pkg}")
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = groupPkgsInput,
                                onValueChange = { groupPkgsInput = it },
                                label = { Text(strings.appGroupPkgsHint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("app_group_pkgs_input")
                            )
                            Button(
                                enabled = groupNameInput.isNotBlank() && groupPkgsInput.isNotBlank(),
                                onClick = {
                                    val pkgs = groupPkgsInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                    vm.saveAppGroup(groupNameInput, groupContext, pkgs)
                                    groupNameInput = ""
                                    groupPkgsInput = ""
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("btn_save_app_group")
                            ) {
                                Text(strings.btnSaveAppGroup)
                            }
                        }
                    }
                }
            }
        }
    }
}
