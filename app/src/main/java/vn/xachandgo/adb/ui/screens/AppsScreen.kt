package vn.xachandgo.adb.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.SavedAppGroup
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.ui.AppLanguage
import vn.xachandgo.adb.ui.AppStrings
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.MainViewModel
import vn.xachandgo.adb.ui.components.AdbRequiredGate
import vn.xachandgo.adb.ui.components.AppAvatar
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
    var filterMode by rememberSaveable { mutableStateOf(AppsFilterMode.RECOMMENDED) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var expandedAppPkg by rememberSaveable { mutableStateOf<String?>(null) }
    var expandedDriverPkg by rememberSaveable { mutableStateOf<String?>(null) }
    var showAllJunk by rememberSaveable { mutableStateOf(false) }
    var showRestrictHogsConfirm by rememberSaveable { mutableStateOf(false) }
    var showDebloatAllConfirm by rememberSaveable { mutableStateOf(false) }
    var pendingDeleteGroup by remember { mutableStateOf<SavedAppGroup?>(null) }
    var showAppGroups by rememberSaveable { mutableStateOf(false) }
    var groupNameInput by rememberSaveable { mutableStateOf("") }
    var groupPkgsInput by rememberSaveable { mutableStateOf("") }
    var groupContext by rememberSaveable { mutableStateOf(AppGroupContext.NOTIFY_KEEP_ALIVE) }

    val canMutate = state.device.isYear2020OrNewer && !state.isBusy
    val q = searchQuery.trim().lowercase(java.util.Locale.ROOT)
    val expandedLabel = if (isVi) "Đang mở rộng" else "Expanded"
    val collapsedLabel = if (isVi) "Đang thu gọn" else "Collapsed"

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

    val allInstalledDriverEntries = remember(
        state.driver,
        state.installedPackages,
        state.disabledPackages,
        state.frozenPackages,
        state.uninstalledUser0Packages
    ) {
        state.driver?.bloatware.orEmpty().filter { entry ->
            state.installedPackages.isEmpty() ||
                entry.pkg in state.installedPackages ||
                entry.pkg in state.disabledPackages ||
                entry.pkg in state.frozenPackages ||
                entry.pkg in state.uninstalledUser0Packages
        }
    }

    val recommendedDriverCount = remember(allInstalledDriverEntries) {
        allInstalledDriverEntries.count { it.removal.equals("Recommended", ignoreCase = true) }
    }

    val driverBloatList = remember(
        allInstalledDriverEntries,
        q,
        filterMode
    ) {
        allInstalledDriverEntries.filter { entry ->
            val tierOk = when (filterMode) {
                AppsFilterMode.RECOMMENDED -> entry.removal.equals("Recommended", ignoreCase = true)
                AppsFilterMode.ALL_DRIVER -> true
                else -> false
            }
            val qOk = q.isEmpty() ||
                entry.label.lowercase().contains(q) ||
                entry.pkg.lowercase().contains(q) ||
                entry.desc.lowercase().contains(q)
            tierOk && qOk
        }
    }

    val allManagedSet = remember(
        state.disabledPackages,
        state.frozenPackages,
        state.uninstalledUser0Packages,
        state.restrictedPackages
    ) {
        (state.disabledPackages +
            state.frozenPackages +
            state.uninstalledUser0Packages +
            state.restrictedPackages).distinct()
    }

    // Filter BEFORE sorting, and compute displayName once per package.
    val managedPackages = remember(allManagedSet, q) {
        allManagedSet
            .map { pkg -> pkg to PopularAppsCatalog.displayNameFor(pkg) }
            .filter { (pkg, displayName) ->
                q.isEmpty() ||
                    pkg.lowercase().contains(q) ||
                    displayName.lowercase().contains(q)
            }
            .sortedBy { (_, displayName) -> displayName.lowercase() }
            .map { (pkg, _) -> pkg }
    }

    // Filter BEFORE sorting, and compute displayName once per package.
    val installedList = remember(state.installedPackages, state.thirdPartyPackages, q) {
        state.installedPackages
            .map { pkg -> pkg to PopularAppsCatalog.displayNameFor(pkg) }
            .filter { (pkg, displayName) ->
                q.isEmpty() ||
                    pkg.lowercase().contains(q) ||
                    displayName.lowercase().contains(q)
            }
            .sortedWith(
                compareBy<Pair<String, String>> { (pkg, _) -> pkg !in state.thirdPartyPackages }
                    .thenBy { (_, displayName) -> displayName.lowercase() }
            )
            .map { (pkg, _) -> pkg }
    }

    val restoreCandidateCount = remember(
        state.disabledPackages,
        state.frozenPackages,
        state.uninstalledUser0Packages
    ) {
        (state.disabledPackages + state.frozenPackages + state.uninstalledUser0Packages).distinct().size
    }

    val parsedGroupPkgs = remember(groupPkgsInput) {
        groupPkgsInput.split(",", ";", " ", "\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }
    val canSaveGroup = canMutate && groupNameInput.isNotBlank() && parsedGroupPkgs.isNotEmpty()

    if (showRestrictHogsConfirm) {
        AlertDialog(
            onDismissRequest = { showRestrictHogsConfirm = false },
            modifier = Modifier.testTag("confirm_restrict_hogs_dialog"),
            title = {
                Text(
                    text = if (isVi) {
                        "Hạn chế chạy nền ${detectedHogs.size} app?"
                    } else {
                        "Restrict background for ${detectedHogs.size} apps?"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 240.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (isVi) {
                            "Các ứng dụng sau sẽ bị giới hạn chạy nền (có thể mở lại bất cứ lúc nào):"
                        } else {
                            "These apps will be background-restricted (reversible at any time):"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    detectedHogs.forEach { hog ->
                        Column {
                            Text(
                                text = hog.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = hog.pkg,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRestrictHogsConfirm = false
                        viewModel.restrictAllBatteryHogs()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("btn_confirm_restrict_hogs")
                ) {
                    Text(if (isVi) "Xác nhận" else "Confirm")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestrictHogsConfirm = false }) {
                    Text(if (isVi) "Hủy" else "Cancel")
                }
            }
        )
    }

    if (showDebloatAllConfirm) {
        val debloatTargets = remember(state) {
            vn.xachandgo.adb.ui.OptimizationStateMapper.collectBatchDebloatTargets(state)
        }
        AlertDialog(
            onDismissRequest = { showDebloatAllConfirm = false },
            modifier = Modifier.testTag("confirm_debloat_all_dialog"),
            title = {
                Text(
                    text = if (isVi) {
                        "Tắt ${debloatTargets.size} ứng dụng rác khuyên dùng?"
                    } else {
                        "Disable ${debloatTargets.size} recommended bloat apps?"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = if (isVi) {
                            "Các ứng dụng sau sẽ được tắt/gỡ an toàn cho người dùng hiện tại (có thể khôi phục):"
                        } else {
                            "The following apps will be safely disabled/removed for the current user (reversible):"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    debloatTargets.forEach { entry ->
                        Text(
                            text = "• ${entry.label} (${entry.pkg})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDebloatAllConfirm = false
                        viewModel.debloatAllRecommended()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.testTag("btn_confirm_debloat_all")
                ) {
                    Text(if (isVi) "Xác nhận" else "Confirm")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDebloatAllConfirm = false }) {
                    Text(if (isVi) "Hủy" else "Cancel")
                }
            }
        )
    }

    pendingDeleteGroup?.let { groupToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteGroup = null },
            modifier = Modifier.testTag("confirm_delete_group_dialog"),
            title = {
                Text(
                    text = if (isVi) "Xóa nhóm \"${groupToDelete.name}\"?" else "Delete group \"${groupToDelete.name}\"?",
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Text(
                    text = if (isVi) {
                        "Nhóm này có ${groupToDelete.packages.size} ứng dụng. Thao tác chỉ xóa danh sách đã lưu."
                    } else {
                        "This group contains ${groupToDelete.packages.size} apps. This only removes the saved list."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteAppGroup(groupToDelete.id)
                        pendingDeleteGroup = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("btn_confirm_delete_group")
                ) {
                    Text(if (isVi) "Xóa" else "Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteGroup = null }) {
                    Text(if (isVi) "Hủy" else "Cancel")
                }
            }
        )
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
                clearTag = "btn_clear_apps_search",
                clearContentDescription = strings.clearSearchDesc
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item(key = "chip_recommended") {
                    FilterChip(
                        selected = filterMode == AppsFilterMode.RECOMMENDED,
                        onClick = { filterMode = AppsFilterMode.RECOMMENDED },
                        colors = appFilterChipColors(),
                        label = {
                            Text(
                                "${strings.filterRecommended} ($recommendedDriverCount)",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("filter_chip_recommended")
                    )
                }
                item(key = "chip_all_driver") {
                    FilterChip(
                        selected = filterMode == AppsFilterMode.ALL_DRIVER,
                        onClick = { filterMode = AppsFilterMode.ALL_DRIVER },
                        colors = appFilterChipColors(),
                        label = {
                            Text(
                                "${strings.filterAll} (${allInstalledDriverEntries.size})",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("filter_chip_all")
                    )
                }
                item(key = "chip_installed") {
                    FilterChip(
                        selected = filterMode == AppsFilterMode.ALL_INSTALLED,
                        onClick = { filterMode = AppsFilterMode.ALL_INSTALLED },
                        colors = appFilterChipColors(),
                        label = {
                            Text(
                                "${strings.appsFilterAllInstalled} (${state.installedPackages.size})",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("filter_chip_installed")
                    )
                }
                item(key = "chip_frozen") {
                    FilterChip(
                        selected = filterMode == AppsFilterMode.DISABLED_OR_FROZEN,
                        onClick = { filterMode = AppsFilterMode.DISABLED_OR_FROZEN },
                        colors = appFilterChipColors(),
                        label = {
                            Text(
                                "${strings.filterFrozen} (${allManagedSet.size})",
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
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
            if (filterMode == AppsFilterMode.RECOMMENDED && state.recommendedDebloatTotalCount > 0) {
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
                                    onClick = { showDebloatAllConfirm = true },
                                    modifier = Modifier.testTag("btn_debloat_all_rec")
                                )
                            }
                        }
                    }
                }
            }

            // Always reachable at the top of the list (never buried under hundreds of installed apps).
            item(key = "contextual_app_groups_card") {
                ExpandableSectionCard(
                    title = strings.sectionAppContextGroupsTitle,
                    subtitle = if (state.savedAppGroups.isNotEmpty()) {
                        "${state.savedAppGroups.size} • ${strings.sectionAppContextGroupsDesc}"
                    } else {
                        strings.sectionAppContextGroupsDesc
                    },
                    expanded = showAppGroups,
                    onToggle = { showAppGroups = !showAppGroups },
                    expandedStateLabel = expandedLabel,
                    collapsedStateLabel = collapsedLabel,
                    headerTestTag = "btn_toggle_app_groups"
                ) {
                    if (state.savedAppGroups.isEmpty()) {
                        Text(
                            text = strings.appGroupEmpty,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            state.savedAppGroups.forEachIndexed { idx, group ->
                                GroupedRow(
                                    position = groupPositionFor(idx, state.savedAppGroups.size),
                                    modifier = Modifier.testTag("app_group_${group.id}")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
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
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .clickable(
                                                    enabled = canMutate,
                                                    role = Role.Button,
                                                    onClick = { pendingDeleteGroup = group }
                                                )
                                                .testTag("btn_delete_app_group_${group.id}")
                                        ) {
                                            androidx.compose.material3.Icon(
                                                imageVector = vn.xachandgo.adb.ui.components.AppIcons.Delete,
                                                contentDescription = if (isVi) "Xóa nhóm ${group.name}" else "Delete group ${group.name}",
                                                tint = if (canMutate) ext.errorContent else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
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
                        keyboardOptions = KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Uri
                        ),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_group_pkgs_input")
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PillActionButton(
                            text = strings.btnSaveAppGroup,
                            enabled = canSaveGroup,
                            onClick = {
                                viewModel.saveAppGroup(groupNameInput, groupContext, parsedGroupPkgs)
                                groupNameInput = ""
                                groupPkgsInput = ""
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

            if (filterMode == AppsFilterMode.RECOMMENDED) {
                if (detectedJunk.isNotEmpty() && q.isEmpty()) {
                    item(key = "smart_junk_section") {
                        SectionHeader(
                            title = strings.appsSectionJunkTitle,
                            trailingText = "${detectedJunk.size}"
                        )
                    }
                    val visibleJunk = if (showAllJunk) detectedJunk else detectedJunk.take(6)
                    items(visibleJunk, key = { "junk_${it.pkg}" }) { junk ->
                        val localizedReason = if (isVi) junk.reasonVi else junk.reasonEn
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
                                        text = localizedReason,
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
                                            BloatwareEntry(junk.pkg, junk.label, "Recommended", localizedReason)
                                        )
                                    }
                                )
                            }
                        }
                    }
                    if (detectedJunk.size > 6) {
                        item(key = "smart_junk_show_all") {
                            TextButton(
                                onClick = { showAllJunk = !showAllJunk },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("btn_toggle_show_all_junk")
                            ) {
                                Text(
                                    text = if (showAllJunk) {
                                        if (isVi) "Thu gọn" else "Show less"
                                    } else {
                                        if (isVi) "Xem tất cả (${detectedJunk.size})" else "Show all (${detectedJunk.size})"
                                    },
                                    color = ext.accentGreen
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
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            PillActionButton(
                                text = strings.btnRestrictAllHogs(detectedHogs.size),
                                enabled = canMutate,
                                onClick = { showRestrictHogsConfirm = true },
                                modifier = Modifier.testTag("btn_restrict_all_hogs")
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
                        val isAllClean = q.isEmpty() && (
                            filterMode != AppsFilterMode.RECOMMENDED || detectedJunk.isEmpty()
                            )
                        GroupedSurface {
                            Text(
                                text = if (isAllClean) strings.appsEmptyClean else strings.debloatEmptyFilter,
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
                            expanded = expandedDriverPkg == entry.pkg,
                            onToggleExpand = {
                                expandedDriverPkg = if (expandedDriverPkg == entry.pkg) null else entry.pkg
                            },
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
                                text = strings.debloatEmptyFilter,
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
        }
    }
}

@Composable
private fun DriverBloatRow(
    entry: BloatwareEntry,
    state: MainUiState,
    strings: AppStrings,
    canMutate: Boolean,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    viewModel: MainViewModel
) {
    val ext = LocalAppColors.current
    val isVi = strings.language == AppLanguage.VI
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
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onToggleExpand)
                    .semantics {
                        stateDescription = if (expanded) {
                            if (isVi) "Đang mở rộng" else "Expanded"
                        } else {
                            if (isVi) "Đang thu gọn" else "Collapsed"
                        }
                    },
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
                    if (entry.desc.isNotBlank() && !expanded) {
                        Text(
                            text = entry.desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                ChevronIcon(
                    expanded = expanded,
                    size = 16.dp,
                    contentDescription = if (expanded) {
                        if (isVi) "Thu gọn chi tiết" else "Collapse details"
                    } else {
                        if (isVi) "Mở rộng chi tiết" else "Expand details"
                    }
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = entry.pkg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (entry.desc.isNotBlank()) {
                        Text(
                            text = entry.desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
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
                    // Keep expand clickable even while busy so users can inspect app actions.
                    .clickable(role = Role.Button, onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("app_row_$pkg"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                ChevronIcon(
                    expanded = expanded,
                    size = 16.dp,
                    contentDescription = if (expanded) {
                        if (isVi) "Thu gọn" else "Collapse"
                    } else {
                        if (isVi) "Mở rộng" else "Expand"
                    }
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = ext.sectionDivider)
                    if (isDisabled || isFrozen) {
                        Text(
                            text = if (isVi) {
                                "Bật lại hoặc rã đông ứng dụng trước khi chỉnh thông báo hoặc quyền."
                            } else {
                                "Re-enable or unfreeze this app before adjusting notifications or permissions."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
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
