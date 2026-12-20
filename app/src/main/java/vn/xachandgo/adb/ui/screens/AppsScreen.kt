package vn.xachandgo.adb.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.components.AdbRequiredGate
import vn.xachandgo.adb.ui.components.AppAvatar
import vn.xachandgo.adb.ui.components.GroupPosition
import vn.xachandgo.adb.ui.components.GroupedRow
import vn.xachandgo.adb.ui.components.GroupedSurface
import vn.xachandgo.adb.ui.components.MinimalSearchBar
import vn.xachandgo.adb.ui.components.PillActionButton
import vn.xachandgo.adb.ui.components.SectionHeader
import vn.xachandgo.adb.ui.components.StatusPill
import vn.xachandgo.adb.ui.components.appFilterChipColors
import vn.xachandgo.adb.ui.components.groupPositionFor
import vn.xachandgo.adb.ui.theme.LocalAppColors

private enum class AppsFilterMode {
    RECOMMENDED,
    ALL_DRIVER,
    ALL_INSTALLED,
    DISABLED_OR_FROZEN
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppsScreen(
    state: MainUiState,
    strings: AppStrings,
    viewModel: MainViewModel,
    onGoConnect: () -> Unit = {}
) {
    if (!state.isAdbConnected) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("apps_screen")
        ) {
            AdbRequiredGate(
                title = strings.adbGateTitle,
                description = if (!state.device.isYear2020OrNewer) {
                    strings.adbGatePre2020Desc
                } else {
                    strings.adbGateAppsDesc
                },
                buttonLabel = strings.btnGoConnectAdb,
                onGoConnect = onGoConnect,
                modifier = Modifier.testTag("apps_adb_gate")
            )
        }
        return
    }

    val ext = LocalAppColors.current
    val isVi = strings.language == AppLanguage.VI
    var filterMode by remember { mutableStateOf(AppsFilterMode.RECOMMENDED) }
    var searchQuery by remember { mutableStateOf("") }
    var expandedAppPkg by remember { mutableStateOf<String?>(null) }
    var showAppGroups by remember { mutableStateOf(false) }
    var groupNameInput by remember { mutableStateOf("") }
    var groupPkgsInput by remember { mutableStateOf("") }
    var groupContext by remember { mutableStateOf(AppGroupContext.NOTIFY_KEEP_ALIVE) }

    val canMutate = state.device.isYear2020OrNewer && state.isAdbConnected && !state.isBusy
    val q = searchQuery.trim().lowercase()

    val detectedJunk = remember(
        state.installedPackages,
        state.thirdPartyPackages,
        state.disabledPackages,
        state.frozenPackages,
        state.uninstalledUser0Packages,
        state.driver
    ) {
        SmartJunkCatalog.scanInstalledJunk(
            installedPackages = state.installedPackages,
            thirdPartyPackages = state.thirdPartyPackages,
            disabledPackages = state.disabledPackages,
            frozenPackages = state.frozenPackages,
            uninstalledUser0Packages = state.uninstalledUser0Packages,
            driver = state.driver
        )
    }

    val detectedHogs = remember(
        state.installedPackages,
        state.disabledPackages,
        state.frozenPackages,
        state.restrictedPackages,
        state.unrestrictedHogPackages
    ) {
        SmartJunkCatalog.scanBatteryHogs(
            installedPackages = state.installedPackages,
            disabledPackages = state.disabledPackages,
            frozenPackages = state.frozenPackages,
            restrictedPackages = state.restrictedPackages,
            unrestrictedConfirmed = state.unrestrictedHogPackages
        )
    }

    val driverBloatList = remember(state.driver, state.installedPackages, q, filterMode) {
        val raw = state.driver?.bloatware.orEmpty()
        raw.filter { entry ->
            val installedOk = state.installedPackages.isEmpty() ||
                entry.pkg in state.installedPackages ||
                entry.pkg in state.disabledPackages ||
                entry.pkg in state.frozenPackages ||
                entry.pkg in state.uninstalledUser0Packages
            val tierOk = when (filterMode) {
                AppsFilterMode.RECOMMENDED -> entry.removal.equals("Recommended", ignoreCase = true)
                AppsFilterMode.ALL_DRIVER -> true
                else -> false
            }
            val qOk = q.isEmpty() ||
                entry.label.lowercase().contains(q) ||
                entry.pkg.lowercase().contains(q) ||
                entry.desc.lowercase().contains(q)
            installedOk && tierOk && qOk
        }
    }

    val managedPackages = remember(
        state.disabledPackages,
        state.frozenPackages,
        state.uninstalledUser0Packages,
        state.restrictedPackages,
        q
    ) {
        (state.disabledPackages +
            state.frozenPackages +
            state.uninstalledUser0Packages +
            state.restrictedPackages)
            .distinct()
            .sortedBy { PopularAppsCatalog.displayNameFor(it).lowercase() }
            .filter { pkg ->
                q.isEmpty() ||
                    pkg.lowercase().contains(q) ||
                    PopularAppsCatalog.displayNameFor(pkg).lowercase().contains(q)
            }
    }

    val installedList = remember(state.installedPackages, state.thirdPartyPackages, q) {
        state.installedPackages
            .sortedWith(
                compareBy<String> { it !in state.thirdPartyPackages }
                    .thenBy { PopularAppsCatalog.displayNameFor(it).lowercase() }
            )
            .filter { pkg ->
                q.isEmpty() ||
                    pkg.lowercase().contains(q) ||
                    PopularAppsCatalog.displayNameFor(pkg).lowercase().contains(q)
            }
    }

    val restoreCandidateCount = remember(
        state.disabledPackages,
        state.frozenPackages,
        state.uninstalledUser0Packages
    ) {
        (state.disabledPackages + state.frozenPackages + state.uninstalledUser0Packages).distinct().size
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("apps_screen")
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
                placeholder = if (filterMode == AppsFilterMode.ALL_INSTALLED) {
                    strings.appsSearchAllHint
                } else {
                    strings.debloatSearchHint
                },
                fieldTag = "apps_search_input",
                clearTag = "btn_clear_apps_search"
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = filterMode == AppsFilterMode.RECOMMENDED,
                        onClick = { filterMode = AppsFilterMode.RECOMMENDED },
                        colors = appFilterChipColors(),
                        label = { Text(strings.filterRecommended, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.testTag("filter_chip_recommended")
                    )
                }
                item {
                    FilterChip(
                        selected = filterMode == AppsFilterMode.ALL_DRIVER,
                        onClick = { filterMode = AppsFilterMode.ALL_DRIVER },
                        colors = appFilterChipColors(),
                        label = { Text(strings.filterAll, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.testTag("filter_chip_all")
                    )
                }
                item {
                    FilterChip(
                        selected = filterMode == AppsFilterMode.ALL_INSTALLED,
                        onClick = { filterMode = AppsFilterMode.ALL_INSTALLED },
                        colors = appFilterChipColors(),
                        label = { Text(strings.appsFilterAllInstalled, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.testTag("filter_chip_installed")
                    )
                }
                item {
                    FilterChip(
                        selected = filterMode == AppsFilterMode.DISABLED_OR_FROZEN,
                        onClick = { filterMode = AppsFilterMode.DISABLED_OR_FROZEN },
                        colors = appFilterChipColors(),
                        label = { Text(strings.filterFrozen, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.testTag("filter_chip_frozen")
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("apps_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (filterMode == AppsFilterMode.RECOMMENDED) {
                if (state.recommendedDebloatTotalCount > 0) {
                    item(key = "debloat_progress") {
                        val done = state.recommendedDebloatAppliedCount
                        val total = state.recommendedDebloatTotalCount
                        val pct = if (total == 0) 0 else ((done * 100f) / total).toInt().coerceIn(0, 100)
                        GroupedSurface {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = strings.debloatProgressLabel(pct, done, total),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                )
                                if (state.recommendedDebloatCandidatesCount > 0) {
                                    PillActionButton(
                                        text = strings.btnDebloatAllRecommended(state.recommendedDebloatCandidatesCount),
                                        enabled = canMutate,
                                        onClick = { viewModel.debloatAllRecommended() },
                                        modifier = Modifier.testTag("btn_debloat_all_rec")
                                    )
                                }
                            }
                        }
                    }
                }

                if (detectedJunk.isNotEmpty() && q.isEmpty()) {
                    item(key = "smart_junk_section") {
                        SectionHeader(
                            title = strings.appsSectionJunkTitle,
                            trailingText = "${detectedJunk.size}"
                        )
                    }
                    items(detectedJunk.take(6), key = { "junk_${it.pkg}" }) { junk ->
                        GroupedSurface {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                AppAvatar(label = junk.label)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = junk.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (isVi) junk.reasonVi else junk.reasonEn,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                PillActionButton(
                                    text = strings.btnFreezeApp,
                                    enabled = canMutate,
                                    onClick = {
                                        viewModel.freezeItem(
                                            BloatwareEntry(junk.pkg, junk.label, "Recommended", junk.reasonEn)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                if (detectedHogs.isNotEmpty() && q.isEmpty()) {
                    item(key = "battery_hogs_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = strings.appsSectionHogsTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            PillActionButton(
                                text = strings.btnRestrictAllHogs(detectedHogs.size),
                                enabled = canMutate,
                                onClick = { viewModel.restrictAllBatteryHogs() }
                            )
                        }
                    }
                }
            }

            if (filterMode == AppsFilterMode.RECOMMENDED || filterMode == AppsFilterMode.ALL_DRIVER) {
                if (state.driver == null) {
                    item(key = "no_driver") {
                        GroupedSurface {
                            Text(
                                text = strings.debloatNoDriver,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else if (driverBloatList.isEmpty()) {
                    item(key = "empty_driver_filter") {
                        GroupedSurface {
                            Text(
                                text = if (state.isAdbConnected && q.isEmpty() && detectedJunk.isEmpty()) {
                                    strings.appsEmptyClean
                                } else {
                                    strings.debloatEmptyFilter
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(driverBloatList, key = { "drv_${it.pkg}" }) { entry ->
                        DriverBloatRow(
                            entry = entry,
                            state = state,
                            strings = strings,
                            canMutate = canMutate,
                            viewModel = viewModel
                        )
                    }
                }
            }

            if (filterMode == AppsFilterMode.DISABLED_OR_FROZEN) {
                if (restoreCandidateCount > 0) {
                    item(key = "restore_all_apps_btn") {
                        PillActionButton(
                            text = strings.btnRestoreAllApps(restoreCandidateCount),
                            enabled = canMutate,
                            highlighted = true,
                            onClick = { viewModel.restoreAllManagedApps() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("btn_restore_all_apps")
                        )
                    }
                }
                if (managedPackages.isEmpty()) {
                    item(key = "empty_managed") {
                        GroupedSurface {
                            Text(
                                text = strings.debloatEmptyFilter,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(managedPackages, key = { "managed_$it" }) { pkg ->
                        InstalledOrManagedAppRow(
                            pkg = pkg,
                            state = state,
                            strings = strings,
                            canMutate = canMutate,
                            expanded = expandedAppPkg == pkg,
                            onToggleExpand = {
                                expandedAppPkg = if (expandedAppPkg == pkg) null else pkg
                            },
                            viewModel = viewModel
                        )
                    }
                }
            }

            if (filterMode == AppsFilterMode.ALL_INSTALLED) {
                if (installedList.isEmpty()) {
                    item(key = "empty_installed") {
                        GroupedSurface {
                            Text(
                                text = if (state.isAdbConnected) strings.debloatEmptyFilter else strings.optimizeNeedAdbHint,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(installedList, key = { "installed_$it" }) { pkg ->
                        InstalledOrManagedAppRow(
                            pkg = pkg,
                            state = state,
                            strings = strings,
                            canMutate = canMutate,
                            expanded = expandedAppPkg == pkg,
                            onToggleExpand = {
                                expandedAppPkg = if (expandedAppPkg == pkg) null else pkg
                            },
                            viewModel = viewModel
                        )
                    }
                }
            }

            item(key = "contextual_app_groups_card") {
                GroupedSurface {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showAppGroups = !showAppGroups }
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .testTag("btn_toggle_app_groups"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = strings.sectionAppContextGroupsTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = strings.sectionAppContextGroupsDesc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = if (showAppGroups) "▲" else "▼",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        AnimatedVisibility(visible = showAppGroups) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                HorizontalDivider(color = ext.sectionDivider)

                                if (state.savedAppGroups.isEmpty()) {
                                    Text(
                                        text = strings.appGroupEmpty,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    state.savedAppGroups.forEachIndexed { idx, group ->
                                        GroupedRow(
                                            position = groupPositionFor(idx, state.savedAppGroups.size),
                                            modifier = Modifier.testTag("app_group_${group.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = group.name,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${strings.appGroupContextLabel(group.context)} • ${group.packages.size}",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                PillActionButton(
                                                    text = strings.btnApplyAppGroup,
                                                    enabled = canMutate,
                                                    onClick = { viewModel.applyAppGroup(group) }
                                                )
                                                TextButton(
                                                    enabled = canMutate,
                                                    onClick = { viewModel.deleteAppGroup(group.id) },
                                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Text("✕", color = ext.errorContent)
                                                }
                                            }
                                        }
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AppGroupContext.entries.forEach { ctx ->
                                        FilterChip(
                                            selected = groupContext == ctx,
                                            enabled = canMutate,
                                            onClick = { groupContext = ctx },
                                            colors = appFilterChipColors(),
                                            label = {
                                                Text(
                                                    strings.appGroupContextLabel(ctx),
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            }
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = groupNameInput,
                                    onValueChange = { groupNameInput = it },
                                    enabled = canMutate,
                                    label = { Text(strings.appGroupNameHint) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("app_group_name_input")
                                )

                                OutlinedTextField(
                                    value = groupPkgsInput,
                                    onValueChange = { groupPkgsInput = it },
                                    enabled = canMutate,
                                    label = { Text(strings.appGroupPkgsHint) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("app_group_pkgs_input")
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PillActionButton(
                                        text = strings.btnSaveAppGroup,
                                        enabled = canMutate,
                                        onClick = {
                                            val pkgs = groupPkgsInput.split(",", ";", " ", "\n")
                                                .map { it.trim() }
                                                .filter { it.isNotBlank() }
                                            viewModel.saveAppGroup(groupNameInput, groupContext, pkgs)
                                        },
                                        modifier = Modifier.testTag("btn_save_app_group")
                                    )
                                    if (state.selectedNotifPackages.isNotEmpty()) {
                                        PillActionButton(
                                            text = strings.btnSaveCurrentNotifGroup,
                                            enabled = canMutate,
                                            onClick = {
                                                groupPkgsInput = state.selectedNotifPackages.joinToString(", ")
                                            }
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

@Composable
private fun DriverBloatRow(
    entry: BloatwareEntry,
    state: MainUiState,
    strings: AppStrings,
    canMutate: Boolean,
    viewModel: MainViewModel
) {
    val ext = LocalAppColors.current
    val isDisabled = entry.pkg in state.disabledPackages
    val isUninstalled = entry.pkg in state.uninstalledUser0Packages
    val isFrozen = entry.pkg in state.frozenPackages
    val isInstalled = state.installedPackages.isEmpty() || entry.pkg in state.installedPackages
    val isRecommended = entry.removal.equals("Recommended", ignoreCase = true)
    val isUnsafe = entry.removal.equals("Unsafe", ignoreCase = true)

    GroupedSurface {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppAvatar(label = entry.label, isHighlighted = isDisabled || isFrozen || isUninstalled)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = entry.pkg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val badgeText = when {
                    isUninstalled -> strings.badgeUninstalledUser0
                    isDisabled -> strings.btnDisabledApp
                    isFrozen -> strings.btnFrozenApp
                    else -> strings.tierLabel(entry.removal)
                }
                StatusPill(
                    text = badgeText,
                    containerColor = if (isDisabled || isFrozen || isUninstalled) ext.successContainer else ext.neutralBadgeBg,
                    contentColor = if (isDisabled || isFrozen || isUninstalled) ext.successContent else ext.neutralBadgeText
                )
            }

            if (entry.desc.isNotBlank()) {
                Text(
                    text = entry.desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    isDisabled || isUninstalled -> {
                        PillActionButton(
                            text = strings.btnEnableBack,
                            enabled = canMutate,
                            highlighted = true,
                            onClick = { viewModel.reEnablePackage(entry.pkg) },
                            modifier = Modifier.testTag("btn_enable_${entry.pkg}")
                        )
                    }
                    isFrozen -> {
                        PillActionButton(
                            text = strings.btnUnfreezeApp,
                            enabled = canMutate,
                            highlighted = true,
                            onClick = { viewModel.unfreezePackage(entry.pkg) },
                            modifier = Modifier.testTag("btn_unfreeze_${entry.pkg}")
                        )
                    }
                    else -> {
                        PillActionButton(
                            text = if (isRecommended) strings.btnDisableApp else strings.btnLockedTier,
                            enabled = canMutate && isInstalled && isRecommended,
                            onClick = { viewModel.debloatItem(entry) },
                            modifier = Modifier.testTag("btn_debloat_${entry.pkg}")
                        )
                        PillActionButton(
                            text = strings.btnFreezeApp,
                            enabled = canMutate && isInstalled && !isUnsafe,
                            onClick = { viewModel.freezeItem(entry) },
                            modifier = Modifier.testTag("btn_freeze_${entry.pkg}")
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledOrManagedAppRow(
    pkg: String,
    state: MainUiState,
    strings: AppStrings,
    canMutate: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    viewModel: MainViewModel
) {
    val ext = LocalAppColors.current
    val isVi = strings.language == AppLanguage.VI
    val displayName = PopularAppsCatalog.displayNameFor(pkg)
    val isDisabled = pkg in state.disabledPackages || pkg in state.uninstalledUser0Packages
    val isFrozen = pkg in state.frozenPackages
    val isRestricted = pkg in state.restrictedPackages
    val isPrioritized = pkg in state.prioritizedPackages

    GroupedSurface {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = canMutate, onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("app_row_$pkg"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppAvatar(
                    label = displayName,
                    isHighlighted = isDisabled || isFrozen || isRestricted || isPrioritized
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = pkg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when {
                    isDisabled -> {
                        PillActionButton(
                            text = strings.btnEnableBack,
                            enabled = canMutate,
                            highlighted = true,
                            onClick = { viewModel.reEnablePackage(pkg) },
                            modifier = Modifier.testTag("btn_enable_$pkg")
                        )
                    }
                    isFrozen -> {
                        PillActionButton(
                            text = strings.btnUnfreezeApp,
                            enabled = canMutate,
                            highlighted = true,
                            onClick = { viewModel.unfreezePackage(pkg) },
                            modifier = Modifier.testTag("btn_unfreeze_$pkg")
                        )
                    }
                    isRestricted -> {
                        PillActionButton(
                            text = strings.btnUnrestrictBg,
                            enabled = canMutate,
                            highlighted = true,
                            onClick = { viewModel.restrictAppBackground(pkg, false) },
                            modifier = Modifier.testTag("btn_restrict_$pkg")
                        )
                    }
                    else -> {
                        PillActionButton(
                            text = strings.btnRestrictBg,
                            enabled = canMutate,
                            onClick = { viewModel.restrictAppBackground(pkg, true) },
                            modifier = Modifier.testTag("btn_restrict_$pkg")
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = ext.sectionDivider)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PillActionButton(
                            text = if (isPrioritized) {
                                if (isVi) "Đã ưu tiên" else "Prioritized"
                            } else {
                                strings.btnPrioritizeNotif
                            },
                            enabled = canMutate,
                            highlighted = isPrioritized,
                            onClick = { viewModel.prioritizeAppNotifications(pkg) },
                            modifier = Modifier.testTag("btn_prioritize_$pkg")
                        )
                        if (state.device.sdkInt >= 33) {
                            PillActionButton(
                                text = strings.btnGrantRestricted,
                                enabled = canMutate,
                                onClick = { viewModel.grantRestrictedSettings(pkg) },
                                modifier = Modifier.testTag("btn_grant_restricted_$pkg")
                            )
                        }
                        if (!isFrozen && !isDisabled) {
                            PillActionButton(
                                text = strings.btnFreezeApp,
                                enabled = canMutate,
                                onClick = {
                                    viewModel.freezeItem(BloatwareEntry(pkg, displayName, "Recommended", ""))
                                },
                                modifier = Modifier.testTag("btn_freeze_$pkg")
                            )
                        }
                    }
                }
            }
        }
    }
}
