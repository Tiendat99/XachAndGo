package vn.xachandgo.adb.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.ConfigProfileManager
import vn.xachandgo.adb.core.ExportedConfigProfile
import vn.xachandgo.adb.core.ProfileParseResult
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SavedAppGroup
import vn.xachandgo.adb.features.OptimizationEngine

/**
 * Handles contextual app list validation/persistence and JSON profile export/import planning.
 */
internal class ProfileController(
    private val engine: OptimizationEngine,
    private val operationMutex: Mutex,
    private val uiState: MutableStateFlow<MainUiState>,
    private val optimizationRunner: OptimizationRunner,
    private val requireReadyForMutation: (MainUiState, AppLanguage, String, Boolean) -> Boolean,
    private val readExcludedNotifPackages: () -> Set<String>,
    private val persistNotifSelection: (Set<String>, Set<String>?) -> Unit,
    private val persistIncludeArtAndNotif: (Boolean, Set<String>, Set<String>?) -> Unit,
    private val persistSavedAppGroups: (List<SavedAppGroup>) -> Unit,
    private val updateStateAndAudit: ((MainUiState) -> MainUiState) -> Unit,
    private val appendLog: (LogSeverity, String) -> Unit
) {

    fun saveAppGroup(name: String, context: AppGroupContext, packages: List<String>) {
        val lang = uiState.value.language
        when (val res = validateAndUpsertAppGroup(name, context, packages, uiState.value.savedAppGroups, lang)) {
            is AppGroupUpsertResult.Invalid -> {
                uiState.update { it.copy(activeError = res.error) }
            }
            is AppGroupUpsertResult.Saved -> {
                persistSavedAppGroups(res.updatedList)
                uiState.update {
                    it.copy(
                        savedAppGroups = res.updatedList,
                        activeError = null,
                        lastSuccessBanner = res.banner
                    )
                }
                appendLog(LogSeverity.SUCCESS, res.logMessage)
            }
        }
    }

    fun deleteAppGroup(groupId: String) {
        val updated = uiState.value.savedAppGroups.filterNot { it.id == groupId }
        persistSavedAppGroups(updated)
        uiState.update { it.copy(savedAppGroups = updated) }
    }

    suspend fun applyBatteryRestrictGroup(group: SavedAppGroup, validPkgs: List<String>, lang: AppLanguage) {
        operationMutex.withLock {
            val state = uiState.value
            if (!requireReadyForMutation(state, lang, "AppGroups", false)) return@withLock
            val targets = filterInstalledTargets(validPkgs, state.installedPackages)
            if (targets.isEmpty()) {
                uiState.update {
                    it.copy(
                        lastSuccessBanner = if (lang == AppLanguage.VI) {
                            "Không có gói nào trong nhóm \"${group.name}\" đang cài trên máy."
                        } else {
                            "None of the packages in \"${group.name}\" are installed."
                        }
                    )
                }
                return@withLock
            }
            val steps = buildAppGroupRestrictSteps(targets, state, engine)
            optimizationRunner.executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = state.driver,
                progressTitle = if (lang == AppLanguage.VI) "Áp dụng nhóm: ${group.name}" else "Applying list: ${group.name}",
                source = "AppGroups",
                logPrefix = "AppGroup",
                inspectFeaturesAfter = false,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Hạn chế một phần ($ok/$total)" else "Partial restrict ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) {
                        "Đã hạn chế chạy nền $ok/$total app từ \"${group.name}\"."
                    } else {
                        "Restricted $ok/$total apps from \"${group.name}\"."
                    }
                }
            )
        }
    }

    fun mergeNotifPackagesForGroup(validPkgs: List<String>) {
        val mergedNotif = (uiState.value.selectedNotifPackages + validPkgs).toSet()
        val updatedExcluded = readExcludedNotifPackages() - validPkgs.toSet()
        persistNotifSelection(mergedNotif, updatedExcluded)
        updateStateAndAudit { it.copy(selectedNotifPackages = mergedNotif) }
    }

    fun exportConfigProfileJson(profileName: String? = null): String {
        val json = ConfigProfileManager.exportFromState(uiState.value, profileName)
        appendLog(LogSeverity.INFO, "Đã xuất cấu hình JSON (${json.length} bytes).")
        return json
    }

    fun rejectIfOversized(jsonText: String, lang: AppLanguage): Boolean {
        if (isProfileSizeValid(jsonText)) return false
        val (err, msg) = oversizedProfileError(lang)
        uiState.update { it.copy(activeError = err) }
        appendLog(LogSeverity.ERROR, "[Import JSON] $msg")
        return true
    }

    suspend fun importAndApplyProfile(jsonText: String, applyToDevice: Boolean) {
        operationMutex.withLock {
            val state = uiState.value
            val activeLang = state.language
            if (applyToDevice && !requireReadyForMutation(state, activeLang, "ConfigProfile", true)) return@withLock
            val parsed = withContext(Dispatchers.Default) {
                ConfigProfileManager.parseAndValidate(jsonText, state.device, state.driver)
            }
            when (parsed) {
                is ProfileParseResult.Invalid -> {
                    uiState.update {
                        it.copy(
                            activeError = AppErrorInfo(
                                title = if (activeLang == AppLanguage.VI) "Cấu hình JSON không hợp lệ" else "Invalid JSON Profile",
                                message = parsed.reason,
                                source = "ConfigProfile"
                            )
                        )
                    }
                    appendLog(LogSeverity.ERROR, "[Import JSON] ${parsed.reason}")
                }
                is ProfileParseResult.Valid -> applyValidProfile(parsed, state, activeLang, applyToDevice)
            }
        }
    }

    private suspend fun applyValidProfile(
        parsed: ProfileParseResult.Valid,
        state: MainUiState,
        activeLang: AppLanguage,
        applyToDevice: Boolean
    ) {
        val profile = parsed.profile
        val warnings = parsed.warnings
        if (warnings.isNotEmpty()) {
            warnings.forEach { w -> appendLog(LogSeverity.WARNING, "[Import JSON] $w") }
        }
        val preset = OptimizationPreset.entries.firstOrNull {
            it.name.equals(profile.selectedPreset, ignoreCase = true)
        } ?: state.selectedPreset
        val nextNotif = if (profile.notificationPackages.isNotEmpty()) {
            profile.notificationPackages.toSet()
        } else state.selectedNotifPackages
        val updatedExcluded = if (profile.notificationPackages.isNotEmpty()) {
            readExcludedNotifPackages() - profile.notificationPackages.toSet()
        } else null
        val mergedGroups = mergeImportedGroups(profile.savedAppGroups, state.savedAppGroups)

        persistIncludeArtAndNotif(profile.includeArtInOneTap, nextNotif, updatedExcluded)
        persistSavedAppGroups(mergedGroups)

        val warningSuffix = if (warnings.isNotEmpty()) {
            if (activeLang == AppLanguage.VI) " (${warnings.size} lưu ý)" else " (${warnings.size} warnings)"
        } else ""

        updateStateAndAudit {
            it.copy(
                selectedPreset = preset,
                includeArtInOneTap = profile.includeArtInOneTap,
                selectedNotifPackages = nextNotif,
                savedAppGroups = mergedGroups,
                activeError = null
            )
        }

        if (!applyToDevice || !state.isAdbConnected) {
            uiState.update {
                it.copy(
                    lastSuccessBanner = if (activeLang == AppLanguage.VI) {
                        "Đã nhập preset & nhóm app từ \"${profile.profileName}\"$warningSuffix."
                    } else {
                        "Imported presets & app lists from \"${profile.profileName}\"$warningSuffix."
                    }
                )
            }
            return
        }

        val cur = uiState.value
        val steps = buildProfileBatchSteps(profile, cur, engine)
        if (steps.isEmpty()) {
            uiState.update {
                it.copy(
                    lastSuccessBanner = if (activeLang == AppLanguage.VI) {
                        "Đã nhập preset & nhóm app từ \"${profile.profileName}\"$warningSuffix (không có mục nào cần thay đổi trên máy)."
                    } else {
                        "Imported presets & app lists from \"${profile.profileName}\"$warningSuffix (no device settings needed changes)."
                    }
                )
            }
            return
        }
        optimizationRunner.executeBatchSteps(
            steps = steps,
            lang = activeLang,
            driver = cur.driver,
            progressTitle = if (activeLang == AppLanguage.VI) "Áp dụng cấu hình: ${profile.profileName}" else "Applying profile: ${profile.profileName}",
            source = "ConfigProfile",
            logPrefix = "Import JSON",
            partialFailTitle = { ok, total ->
                if (activeLang == AppLanguage.VI) "Áp dụng cấu hình một phần ($ok/$total)" else "Partial profile apply ($ok/$total)"
            },
            successBannerBuilder = { ok, total, _ ->
                if (activeLang == AppLanguage.VI) {
                    "Đã áp dụng cấu hình \"${profile.profileName}\" ($ok/$total mục)$warningSuffix!"
                } else {
                    "Applied profile \"${profile.profileName}\" ($ok/$total items)$warningSuffix!"
                }
            }
        )
    }

    sealed interface AppGroupUpsertResult {
        data class Invalid(val error: AppErrorInfo) : AppGroupUpsertResult
        data class Saved(
            val group: SavedAppGroup,
            val updatedList: List<SavedAppGroup>,
            val banner: String,
            val logMessage: String
        ) : AppGroupUpsertResult
    }

    companion object {
        const val MAX_PROFILE_JSON_BYTES = 256 * 1024
        private const val MAX_SAVED_APP_GROUPS = 24

        fun isProfileSizeValid(jsonText: String): Boolean =
            jsonText.length <= MAX_PROFILE_JSON_BYTES &&
                jsonText.toByteArray(Charsets.UTF_8).size <= MAX_PROFILE_JSON_BYTES

        fun oversizedProfileError(lang: AppLanguage): Pair<AppErrorInfo, String> {
            val msg = if (lang == AppLanguage.VI) {
                "Tệp cấu hình JSON quá lớn (tối đa 256 KB)."
            } else {
                "JSON profile file is too large (max 256 KB)."
            }
            val err = AppErrorInfo(
                title = if (lang == AppLanguage.VI) "Cấu hình JSON không hợp lệ" else "Invalid JSON Profile",
                message = msg,
                source = "ConfigProfile"
            )
            return err to msg
        }

        fun validateAndUpsertAppGroup(
            name: String,
            context: AppGroupContext,
            packages: List<String>,
            existing: List<SavedAppGroup>,
            lang: AppLanguage
        ): AppGroupUpsertResult {
            val cleanName = name.trim()
            val validPkgs = packages.map { it.trim() }.filter { SafetyGate.isValidPackageName(it) }.distinct()
            if (cleanName.isEmpty() || validPkgs.isEmpty()) {
                return AppGroupUpsertResult.Invalid(
                    AppErrorInfo(
                        title = if (lang == AppLanguage.VI) "Danh sách chưa hợp lệ" else "Invalid App List",
                        message = if (lang == AppLanguage.VI) {
                            "Nhập tên nhóm và ít nhất 1 mã gói hợp lệ (vd: com.zing.zalo)."
                        } else {
                            "Provide a list name and at least 1 valid package ID."
                        },
                        source = "AppGroups"
                    )
                )
            }
            val matched = existing.firstOrNull { it.name.equals(cleanName, ignoreCase = true) && it.context == context }
            val group = SavedAppGroup(
                id = matched?.id ?: "grp_${System.currentTimeMillis()}_${existing.size}",
                name = cleanName,
                context = context,
                packages = validPkgs,
                updatedAtMs = System.currentTimeMillis()
            )
            val updated = (listOf(group) + existing.filterNot { it.id == group.id }).take(MAX_SAVED_APP_GROUPS)
            val banner = if (lang == AppLanguage.VI) {
                "Đã lưu danh sách \"$cleanName\" (${validPkgs.size} app)."
            } else {
                "Saved list \"$cleanName\" (${validPkgs.size} apps)."
            }
            return AppGroupUpsertResult.Saved(
                group = group,
                updatedList = updated,
                banner = banner,
                logMessage = "[AppGroup] Lưu \"$cleanName\" (${validPkgs.size} gói)."
            )
        }

        fun filterInstalledTargets(validPkgs: List<String>, installedPackages: Set<String>): List<String> =
            if (installedPackages.isNotEmpty()) validPkgs.filter { it in installedPackages } else validPkgs

        fun mergeImportedGroups(
            imported: List<SavedAppGroup>,
            existing: List<SavedAppGroup>
        ): List<SavedAppGroup> = buildList {
            addAll(imported)
            existing.forEach { current ->
                if (none { it.id == current.id || (it.name.equals(current.name, true) && it.context == current.context) }) {
                    add(current)
                }
            }
        }.take(MAX_SAVED_APP_GROUPS)

        fun buildAppGroupRestrictSteps(
            targets: List<String>,
            state: MainUiState,
            engine: OptimizationEngine
        ): List<BatchStep> = targets.map { pkg ->
            BatchStep(
                labelVi = pkg,
                labelEn = pkg,
                run = { engine.setAppStandbyRestriction(state.device, state.driver, pkg, true) }
            )
        }

        fun buildProfileBatchSteps(
            profile: ExportedConfigProfile,
            cur: MainUiState,
            engine: OptimizationEngine
        ): List<BatchStep> {
            val dev = cur.device
            val drv = cur.driver
            return buildList {
                if (profile.privateDnsHost.isNotBlank()) {
                    add(BatchStep(labelVi = "Private DNS (${profile.privateDnsHost})", labelEn = "Private DNS (${profile.privateDnsHost})") {
                        engine.setPrivateDns(dev, drv, profile.privateDnsHost)
                    })
                }
                if (profile.animationScale.isNotBlank()) {
                    add(BatchStep(labelVi = "Animation (${profile.animationScale}x)", labelEn = "Animation (${profile.animationScale}x)") {
                        engine.setAnimationScale(dev, drv, profile.animationScale)
                    })
                }
                if (profile.refreshRatePeakHz.isNotBlank()) {
                    add(BatchStep(labelVi = "Refresh Rate (${profile.refreshRatePeakHz}Hz)", labelEn = "Refresh Rate (${profile.refreshRatePeakHz}Hz)") {
                        engine.setRefreshRate(dev, drv, profile.refreshRateMinHz, profile.refreshRatePeakHz)
                    })
                }
                profile.disableWindowBlurs?.let { disableBlur ->
                    if (dev.sdkInt >= 31) {
                        add(BatchStep(labelVi = "Window Blurs", labelEn = "Window Blurs") {
                            engine.setWindowBlursDisabled(dev, drv, disableBlur)
                        })
                    }
                }
                profile.aggressiveDoze?.let { doze ->
                    if (dev.sdkInt >= 30) {
                        add(BatchStep(labelVi = "Aggressive Doze", labelEn = "Aggressive Doze") {
                            engine.setAggressiveDoze(dev, drv, doze)
                        })
                    }
                }
                if (profile.ramExpandSize.isNotBlank()) {
                    add(BatchStep(labelVi = "RAM Plus (${profile.ramExpandSize})", labelEn = "RAM Plus (${profile.ramExpandSize})") {
                        engine.setRamExpandSize(dev, drv, profile.ramExpandSize)
                    })
                }
                if (profile.captivePortalMode.isNotBlank()) {
                    add(BatchStep(labelVi = "Captive Portal (${profile.captivePortalMode})", labelEn = "Captive Portal (${profile.captivePortalMode})") {
                        engine.setCaptivePortalMode(dev, drv, profile.captivePortalMode)
                    })
                }
                if (profile.forceLocaleVi && drv?.supportsLocaleForce == true) {
                    add(BatchStep(labelVi = "Locale vi-VN", labelEn = "Locale vi-VN") {
                        engine.forceLocaleVi(dev, drv)
                    })
                }
                if (drv != null) {
                    val tweakById = drv.tweaks.associateBy { it.id }
                    profile.appliedDriverTweakIds.forEach { tid ->
                        val tw = tweakById[tid]
                        if (tw != null && dev.sdkInt >= tw.minSdk) {
                            add(BatchStep(labelVi = "Tweak ${tw.id}", labelEn = "Tweak ${tw.id}") {
                                engine.applyDriverTweak(dev, drv, tw)
                            })
                        }
                    }
                }
                if (profile.notificationPackages.isNotEmpty() && engine.needsNotificationFix(dev, drv)) {
                    add(BatchStep(labelVi = "Notification Fix", labelEn = "Notification Fix") {
                        engine.fixGmsNotifications(dev, drv, profile.notificationPackages)
                    })
                }
                if (drv != null) {
                    val recBloatMap = drv.bloatware
                        .filter { it.removal.equals("Recommended", ignoreCase = true) }
                        .associateBy { it.pkg }
                    profile.disabledPackages.forEach { pkg ->
                        val entry = recBloatMap[pkg]
                        if (entry != null && (cur.installedPackages.isEmpty() || pkg in cur.installedPackages)) {
                            add(BatchStep(touchesPackages = true, labelVi = "Disable $pkg", labelEn = "Disable $pkg") {
                                engine.disableBloatwareSafe(dev, drv, entry)
                            })
                        }
                    }
                    profile.frozenPackages.forEach { pkg ->
                        if (cur.installedPackages.isEmpty() || pkg in cur.installedPackages) {
                            add(BatchStep(touchesPackages = true, labelVi = "Freeze $pkg", labelEn = "Freeze $pkg") {
                                engine.suspendPackageSafe(dev, drv, pkg)
                            })
                        }
                    }
                    profile.restrictedPackages.forEach { pkg ->
                        if (cur.installedPackages.isEmpty() || pkg in cur.installedPackages) {
                            add(BatchStep(touchesPackages = true, labelVi = "Restrict $pkg", labelEn = "Restrict $pkg") {
                                engine.setAppStandbyRestriction(dev, drv, pkg, true)
                            })
                        }
                    }
                }
            }
        }
    }
}
