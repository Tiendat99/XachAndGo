package vn.xachandgo.adb.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.JunkCategory
import vn.xachandgo.adb.core.PopularAppCategory
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.ProtectedPackages
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.components.GmailAppAvatar
import vn.xachandgo.adb.ui.components.GmailGroupPosition
import vn.xachandgo.adb.ui.components.GmailGroupedRow
import vn.xachandgo.adb.ui.components.GmailPillActionButton
import vn.xachandgo.adb.ui.components.GmailSearchBar
import vn.xachandgo.adb.ui.components.StatusPill
import vn.xachandgo.adb.ui.components.gmailFilterChipColors
import vn.xachandgo.adb.ui.components.groupPositionFor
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
    var expandedPkg by rememberSaveable { mutableStateOf<String?>(null) }

    val driver = state.driver
    val q = query.trim().lowercase()
    val canMutate = state.isAdbConnected && state.device.isYear2020OrNewer && !state.isBusy

    val filteredBloat = remember(
        driver?.bloatware,
        state.auditReport?.detectedJunk,
        q,
        filter,
        state.installedPackages,
        state.disabledPackages,
        state.uninstalledUser0Packages,
        state.frozenPackages
    ) {
        val baseDriverEntries = driver?.bloatware.orEmpty()
        val extraUniversalEntries = if (filter == AppsTabFilter.RECOMMENDED && state.installedPackages.isNotEmpty()) {
            val driverPkgs = baseDriverEntries.map { it.pkg }.toSet()
            val detected = state.auditReport?.detectedJunk ?: SmartJunkCatalog.scanInstalledJunk(
                installedPackages = state.installedPackages,
                thirdPartyPackages = state.thirdPartyPackages,
                disabledPackages = state.disabledPackages,
                frozenPackages = state.frozenPackages,
                uninstalledUser0Packages = state.uninstalledUser0Packages,
                driver = driver
            )
            detected.filter { it.pkg !in driverPkgs }
                .map { junk ->
                    BloatwareEntry(
                        pkg = junk.pkg,
                        label = junk.label,
                        removal = if (junk.category == JunkCategory.SAFE_BLOAT) "Recommended" else "Advanced",
                        desc = if (state.language == AppLanguage.VI) junk.reasonVi else junk.reasonEn
                    )
                }
        } else {
            emptyList()
        }
        val combinedEntries = baseDriverEntries + extraUniversalEntries
        combinedEntries.filter { item ->
            val matchesQuery = q.isEmpty() ||
                item.label.lowercase().contains(q) ||
                item.pkg.lowercase().contains(q) ||
                item.desc.lowercase().contains(q)
            val matchesFilter = when (filter) {
                AppsTabFilter.RECOMMENDED -> item.removal.equals("Recommended", ignoreCase = true) ||
                    extraUniversalEntries.any { it.pkg == item.pkg }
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

    val detectedBatteryHogs = remember(
        state.auditReport?.batteryHogs,
        state.installedPackages,
        state.disabledPackages,
        state.frozenPackages,
        state.restrictedPackages,
        q,
        filter
    ) {
        if (filter != AppsTabFilter.RECOMMENDED || state.installedPackages.isEmpty()) return@remember emptyList()
        val rawHogs = state.auditReport?.batteryHogs ?: SmartJunkCatalog.scanBatteryHogs(
            installedPackages = state.installedPackages,
            disabledPackages = state.disabledPackages,
            frozenPackages = state.frozenPackages,
            restrictedPackages = state.restrictedPackages,
            unrestrictedConfirmed = state.unrestrictedHogPackages
        )
        rawHogs.filter { hog ->
            q.isEmpty() || hog.label.lowercase().contains(q) || hog.pkg.lowercase().contains(q)
        }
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
            listOf(
                AppsTabFilter.RECOMMENDED to "filter_chip_recommended",
                AppsTabFilter.ALL_DRIVER to "filter_chip_all",
                AppsTabFilter.ALL_INSTALLED to "filter_chip_installed",
                AppsTabFilter.DISABLED_FROZEN to "filter_chip_frozen"
            ).forEach { (tabFilter, tag) ->
                val selected = filter == tabFilter
                val labelText = when (tabFilter) {
                    AppsTabFilter.RECOMMENDED -> {
                        val recTotal = state.recommendedDebloatTotalCount
                        if (recTotal > 0) "${strings.filterRecommended} ($recTotal)" else strings.filterRecommended
                    }
                    AppsTabFilter.ALL_DRIVER -> strings.filterAll
                    AppsTabFilter.ALL_INSTALLED -> strings.appsFilterAllInstalled
                    AppsTabFilter.DISABLED_FROZEN -> {
                        val base = "${strings.filterDisabled} / ${strings.filterFrozen}"
                        if (managedCount > 0) "$base ($managedCount)" else base
                    }
                }
                FilterChip(
                    selected = selected,
                    onClick = { filter = tabFilter },
                    shape = CircleShape,
                    colors = gmailFilterChipColors(),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = ext.cardBorder,
                        selectedBorderColor = Color.Transparent
                    ),
                    label = { Text(labelText, maxLines = 1) },
                    modifier = Modifier.testTag(tag)
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .testTag("settings_tweaks_list"),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            // Quick Restore Banner (exact Gmail tonal green pill bar)
            if (filter == AppsTabFilter.DISABLED_FROZEN && managedCount > 0) {
                item {
                    Button(
                        enabled = canMutate,
                        onClick = { vm.restoreAllManagedApps() },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.successContainer,
                            contentColor = ext.successContent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .heightIn(min = 44.dp)
                            .testTag("btn_restore_all_apps")
                    ) {
                        Text(
                            text = strings.btnRestoreAllApps(managedCount),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // 1-Tap Recommended Debloat Banner
            if (driver != null && filter != AppsTabFilter.ALL_INSTALLED && filter != AppsTabFilter.DISABLED_FROZEN) {
                item {
                    val candidates = state.detectedUniversalSafeJunkCount
                    val pctRec = state.debloatRecommendedPercent
                    val totalRec = state.recommendedDebloatTotalCount
                    val doneRec = state.recommendedDebloatAppliedCount
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Button(
                            enabled = canMutate && candidates > 0,
                            onClick = { vm.debloatAllRecommended() },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ext.successContainer,
                                contentColor = ext.successContent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .testTag("btn_debloat_all_recommended")
                        ) {
                            Text(
                                text = strings.btnDebloatAllRecommended(candidates),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (totalRec > 0) {
                            Text(
                                text = strings.debloatProgressLabel(pctRec, doneRec, totalRec),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    }
                }
            }

            // Detected Background Battery Hogs Section (only in Recommended tab when found)
            if (filter == AppsTabFilter.RECOMMENDED && detectedBatteryHogs.isNotEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.appsSectionHogsTitle,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            GmailPillActionButton(
                                text = strings.btnRestrictAllHogs(detectedBatteryHogs.size),
                                enabled = canMutate,
                                highlighted = true,
                                onClick = { vm.restrictAllBatteryHogs() },
                                modifier = Modifier.testTag("btn_restrict_all_hogs")
                            )
                        }
                    }
                }
                itemsIndexed(detectedBatteryHogs, key = { _, hog -> "hog_${hog.pkg}" }) { index, hog ->
                    val hogReason = if (state.language == AppLanguage.VI) hog.reasonVi else hog.reasonEn
                    GmailGroupedRow(
                        position = groupPositionFor(index, detectedBatteryHogs.size)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GmailAppAvatar(label = hog.label)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = hog.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = hogReason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            GmailPillActionButton(
                                text = strings.btnRestrictBg,
                                enabled = canMutate,
                                onClick = { vm.restrictAppBackground(hog.pkg, true) },
                                modifier = Modifier.testTag("btn_restrict_hog_${hog.pkg}")
                            )
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = strings.appsSectionJunkTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
            }

            if (filter == AppsTabFilter.ALL_INSTALLED) {
                if (filteredInstalled.isEmpty()) {
                    item {
                        GmailGroupedRow(position = GmailGroupPosition.SINGLE) {
                            Text(
                                text = if (!state.isAdbConnected) strings.optimizeNeedAdbHint else strings.debloatEmptyFilter,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    itemsIndexed(filteredInstalled, key = { _, pkg -> "inst_$pkg" }) { index, pkg ->
                        val displayName = PopularAppsCatalog.displayNameFor(pkg)
                        val isThirdParty = pkg in state.thirdPartyPackages
                        val isFrozen = pkg in state.frozenPackages
                        val isRestricted = pkg in state.restrictedPackages
                        val isDisabled = pkg in state.disabledPackages
                        val isPrioritized = pkg in state.prioritizedPackages

                        GmailGroupedRow(
                            position = groupPositionFor(index, filteredInstalled.size)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                                        Text(
                                            text = displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = pkg,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isDisabled) {
                                        GmailPillActionButton(
                                            text = strings.btnEnableBack,
                                            enabled = canMutate,
                                            highlighted = true,
                                            onClick = { vm.reEnablePackage(pkg) },
                                            modifier = Modifier.testTag("btn_enable_$pkg")
                                        )
                                    } else {
                                        GmailPillActionButton(
                                            text = if (isFrozen) strings.btnUnfreezeApp else strings.btnFreezeApp,
                                            enabled = canMutate,
                                            highlighted = isFrozen,
                                            onClick = {
                                                if (isFrozen) vm.unfreezePackage(pkg)
                                                else vm.freezeItem(BloatwareEntry(pkg, displayName, "Advanced", ""))
                                            },
                                            modifier = Modifier.testTag("btn_freeze_$pkg")
                                        )
                                    }
                                }
                                if (!isDisabled) {
                                    FlowRow(
                                        modifier = Modifier.padding(start = 50.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        GmailPillActionButton(
                                            text = if (isRestricted) strings.btnUnrestrictBg else strings.btnRestrictBg,
                                            enabled = canMutate,
                                            highlighted = isRestricted,
                                            onClick = { vm.restrictAppBackground(pkg, !isRestricted) },
                                            modifier = Modifier.testTag("btn_restrict_$pkg")
                                        )
                                        if (state.device.hasGms || driver?.gmsCapable == true) {
                                            GmailPillActionButton(
                                                text = if (isPrioritized) strings.btnPrioritizedNotif else strings.btnPrioritizeNotif,
                                                enabled = canMutate && !isPrioritized,
                                                highlighted = isPrioritized,
                                                onClick = { vm.prioritizeAppNotifications(pkg) },
                                                modifier = Modifier.testTag("btn_prioritize_$pkg")
                                            )
                                        }
                                        if (state.device.sdkInt >= 33 && isThirdParty) {
                                            GmailPillActionButton(
                                                text = strings.btnGrantRestricted,
                                                enabled = canMutate,
                                                onClick = { vm.grantRestrictedSettings(pkg) },
                                                modifier = Modifier.testTag("btn_restricted_perm_$pkg")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (driver == null) {
                item {
                    GmailGroupedRow(position = GmailGroupPosition.SINGLE) {
                        Text(
                            text = strings.debloatNoDriver,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .padding(16.dp)
                                .testTag("debloat_no_driver")
                        )
                    }
                }
            } else if (filteredBloat.isEmpty() && extraManagedPackages.isEmpty()) {
                item {
                    GmailGroupedRow(position = GmailGroupPosition.SINGLE) {
                        Text(
                            text = strings.debloatEmptyFilter,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                val combinedCount = filteredBloat.size + extraManagedPackages.size
                itemsIndexed(filteredBloat, key = { idx, item -> "bloat_${idx}_${item.pkg}" }) { idx, item ->
                    val isDisabled = item.pkg in state.disabledPackages
                    val isUninstalledU0 = item.pkg in state.uninstalledUser0Packages
                    val isDisabledOrRemoved = isDisabled || isUninstalledU0
                    val isInstalled = state.installedPackages.isEmpty() ||
                        item.pkg in state.installedPackages ||
                        isUninstalledU0
                    val isActive = isInstalled && !isDisabledOrRemoved
                    val isFrozen = item.pkg in state.frozenPackages
                    val isRecommended = item.removal.equals("Recommended", ignoreCase = true)
                    val isExpanded = expandedPkg == item.pkg

                    GmailGroupedRow(
                        position = groupPositionFor(idx, combinedCount)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GmailAppAvatar(
                                    label = item.label,
                                    isHighlighted = isDisabledOrRemoved || isFrozen
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { expandedPkg = if (isExpanded) null else item.pkg }
                                        .padding(end = 4.dp)
                                ) {
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.desc.ifBlank { item.pkg },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isDisabledOrRemoved) {
                                        GmailPillActionButton(
                                            text = strings.btnEnableBack,
                                            enabled = canMutate,
                                            highlighted = true,
                                            onClick = { vm.reEnablePackage(item.pkg) },
                                            modifier = Modifier.testTag("btn_enable_${item.pkg}")
                                        )
                                    } else {
                                        GmailPillActionButton(
                                            text = when {
                                                !isRecommended -> strings.btnLockedTier
                                                !isInstalled -> strings.btnNotInstalledApp
                                                else -> strings.btnDisableApp
                                            },
                                            enabled = canMutate && isActive && isRecommended,
                                            onClick = { vm.debloatItem(item) },
                                            modifier = Modifier.testTag("btn_debloat_${item.pkg}")
                                        )
                                        GmailPillActionButton(
                                            text = if (isFrozen) strings.btnUnfreezeApp else strings.btnFreezeApp,
                                            enabled = canMutate && isActive,
                                            highlighted = isFrozen,
                                            onClick = {
                                                if (isFrozen) vm.unfreezePackage(item.pkg) else vm.freezeItem(item)
                                            },
                                            modifier = Modifier.testTag("btn_freeze_${item.pkg}")
                                        )
                                    }
                                }
                            }
                            AnimatedVisibility(visible = isExpanded) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 50.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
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
                                        Text(
                                            text = item.pkg,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                }
                            }
                        }
                    }
                }
                if (extraManagedPackages.isNotEmpty()) {
                    itemsIndexed(extraManagedPackages, key = { _, pkg -> "extra_$pkg" }) { extraIdx, pkg ->
                        val overallIdx = filteredBloat.size + extraIdx
                        val displayName = PopularAppsCatalog.displayNameFor(pkg)
                        val isDisabled = pkg in state.disabledPackages || pkg in state.uninstalledUser0Packages
                        val isFrozen = pkg in state.frozenPackages
                        val isRestricted = pkg in state.restrictedPackages

                        GmailGroupedRow(
                            position = groupPositionFor(overallIdx, combinedCount)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GmailAppAvatar(label = displayName, isHighlighted = true)
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 4.dp)
                                ) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = pkg,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isDisabled) {
                                        GmailPillActionButton(
                                            text = strings.btnEnableBack,
                                            enabled = canMutate,
                                            highlighted = true,
                                            onClick = { vm.reEnablePackage(pkg) },
                                            modifier = Modifier.testTag("btn_enable_$pkg")
                                        )
                                    }
                                    if (isFrozen) {
                                        GmailPillActionButton(
                                            text = strings.btnUnfreezeApp,
                                            enabled = canMutate,
                                            highlighted = true,
                                            onClick = { vm.unfreezePackage(pkg) },
                                            modifier = Modifier.testTag("btn_freeze_$pkg")
                                        )
                                    }
                                    if (isRestricted) {
                                        GmailPillActionButton(
                                            text = strings.btnUnrestrictBg,
                                            enabled = canMutate,
                                            highlighted = true,
                                            onClick = { vm.restrictAppBackground(pkg, false) },
                                            modifier = Modifier.testTag("btn_restrict_$pkg")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
                GmailGroupedRow(
                    position = GmailGroupPosition.SINGLE,
                    modifier = Modifier.testTag("app_context_groups_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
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
                                                GmailPillActionButton(
                                                    text = strings.btnApplyAppGroup,
                                                    enabled = !state.isBusy && (group.context == AppGroupContext.NOTIFY_KEEP_ALIVE || canMutate),
                                                    onClick = { vm.applyAppGroup(group) },
                                                    modifier = Modifier.testTag("btn_apply_app_group_${group.id}")
                                                )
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
                                        val selected = groupContext == ctxOption
                                        FilterChip(
                                            selected = selected,
                                            onClick = { groupContext = ctxOption },
                                            shape = CircleShape,
                                            colors = gmailFilterChipColors(),
                                            border = FilterChipDefaults.filterChipBorder(
                                                enabled = true,
                                                selected = selected,
                                                borderColor = ext.cardBorder,
                                                selectedBorderColor = Color.Transparent
                                            ),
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
                                            shape = CircleShape,
                                            colors = gmailFilterChipColors(),
                                            border = FilterChipDefaults.filterChipBorder(
                                                enabled = true,
                                                selected = picked,
                                                borderColor = ext.cardBorder,
                                                selectedBorderColor = Color.Transparent
                                            ),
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
                                    shape = CircleShape,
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
}
