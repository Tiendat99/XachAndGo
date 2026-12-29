package vn.xachandgo.adb.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.PopularAppCategory
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SavedAppGroup
import vn.xachandgo.adb.core.SmartJunkCatalog
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.features.AppliedSystemInspection
import vn.xachandgo.adb.features.AuditRecommendation
import vn.xachandgo.adb.features.DeviceAuditReport
import vn.xachandgo.adb.features.DeviceAuditScanner
import vn.xachandgo.adb.features.DeviceCapabilities
import vn.xachandgo.adb.features.DeviceDiagnostics
import vn.xachandgo.adb.features.OptimizationEngine
import vn.xachandgo.adb.features.PackageInventory

internal data class BatchStep(
    val featureId: FeatureId? = null,
    val tweakId: String? = null,
    val touchesPackages: Boolean = false,
    val labelVi: String,
    val labelEn: String,
    val detail: String = "",
    val run: suspend () -> ShellResult
)

internal data class SyncedDeviceSnapshot(
    val inventory: PackageInventory?,
    val mergedNotifPackages: Set<String>,
    val inspection: AppliedSystemInspection?,
    val diagnostics: DeviceDiagnostics?,
    val snapshots: List<SnapshotEntry>,
    val frozenPackages: Set<String>,
    val restrictedPackages: Set<String>,
    val uninstalledUser0Packages: Set<String>,
    val capabilities: DeviceCapabilities,
    val unrestrictedHogs: Set<String>
)

internal class OptimizationSessionFlags(
    var artAppliedThisSession: Boolean = false,
    var bankingAppliedThisSession: Boolean = false,
    var trimCachesAppliedThisSession: Boolean = false,
    var fixedPerfAppliedThisSession: Boolean = false
)

/**
 * Pure state-mapping helpers for [MainUiState] snapshots, capabilities, and audit reports.
 */
internal object OptimizationStateMapper {

    fun extractSnapshotSets(snapshots: List<SnapshotEntry>): Triple<Set<String>, Set<String>, Set<String>> {
        val frozen = snapshots.filter { it.type == "package_suspend" }.map { it.target }.toSet()
        val restricted = snapshots.filter { it.type == "app_standby" }.map { it.target }.toSet()
        val uninstalledU0 = snapshots.filter { it.type == "package_uninstall_user0" }.map { it.target }.toSet()
        return Triple(frozen, restricted, uninstalledU0)
    }

    fun buildCapabilities(
        device: DeviceInfo,
        inspection: AppliedSystemInspection?,
        diagnostics: DeviceDiagnostics?
    ): DeviceCapabilities {
        val supportedHz = inspection?.supportedRefreshRatesHz.orEmpty()
        val currentHz = inspection?.peakRefreshRate?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }
        return DeviceCapabilities(
            supportedRefreshRatesHz = supportedHz,
            maxRefreshRateHz = supportedHz.maxOrNull(),
            currentRefreshRateHz = currentHz,
            supportsWindowBlurs = inspection?.windowBlursSupported ?: (device.sdkInt >= 31),
            supportsRamExpand = inspection?.ramExpandSupported ?: false,
            supportsCachedFreezer = device.sdkInt >= 30,
            supportsPhantomProcToggle = device.sdkInt >= 31,
            supportsEnhancedCpu = device.manufacturer.contains("samsung", ignoreCase = true),
            supportsSpeedMode = device.manufacturer.contains("xiaomi", ignoreCase = true) ||
                device.brand.contains("redmi", ignoreCase = true) ||
                device.brand.contains("poco", ignoreCase = true),
            supportsAggressiveDoze = device.sdkInt >= 30,
            freeStorageGb = diagnostics?.freeStorageGb,
            totalStorageGb = diagnostics?.totalStorageGb
        )
    }

    fun resolveNotificationTargets(
        state: MainUiState,
        extraPackages: Collection<String> = emptyList()
    ): List<String> = buildList {
        if (state.device.hasGms) add("com.google.android.gms")
        val selected = extraPackages.ifEmpty { state.selectedNotifPackages }
        val customPkgs = state.customNotifInput.split(",")
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
        (selected + customPkgs)
            .asSequence()
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
            .filter { state.installedPackages.isEmpty() || it in state.installedPackages }
            .forEach(::add)
        if (state.installedPackages.isNotEmpty()) {
            PopularAppsCatalog.autoDetectNotificationPackages(
                installedPackages = state.installedPackages,
                thirdPartyPackages = state.thirdPartyPackages,
                disabledPackages = state.disabledPackages + state.uninstalledUser0Packages
            ).forEach(::add)
        }
    }.distinct()

    fun computeAuditReport(state: MainUiState): DeviceAuditReport? {
        if (!state.isAdbConnected && state.installedPackages.isEmpty()) return null
        val notifTargets = resolveNotificationTargets(state)
        return DeviceAuditScanner.buildReport(
            device = state.device,
            driver = state.driver,
            preset = state.selectedPreset,
            capabilities = state.deviceCapabilities,
            installedPackages = state.installedPackages,
            thirdPartyPackages = state.thirdPartyPackages,
            disabledPackages = state.disabledPackages,
            frozenPackages = state.frozenPackages,
            restrictedPackages = state.restrictedPackages,
            uninstalledUser0Packages = state.uninstalledUser0Packages,
            prioritizedPackages = state.prioritizedPackages,
            notificationTargets = notifTargets,
            unrestrictedHogPackages = state.unrestrictedHogPackages,
            featureStatuses = state.featureStatuses,
            tweakStatuses = state.tweakStatuses,
            includeArt = state.includeArtInOneTap
        )
    }

    fun buildInitialState(
        engine: OptimizationEngine,
        device: DeviceInfo,
        isAdbConnected: Boolean,
        hasPairedPreviously: Boolean,
        bankingApplied: Boolean,
        snapshots: List<SnapshotEntry>,
        language: AppLanguage,
        themeMode: ThemeMode,
        selectedNotifPackages: Set<String>,
        savedAppGroups: List<SavedAppGroup>,
        includeArtInOneTap: Boolean
    ): MainUiState {
        val (frozen, restricted, uninstalledU0) = extractSnapshotSets(snapshots)
        return MainUiState(
            language = language,
            themeMode = themeMode,
            device = device,
            isAdbConnected = isAdbConnected,
            adbConnectionPhase = if (isAdbConnected) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
            hasPairedPreviously = hasPairedPreviously,
            bankingApplied = bankingApplied,
            adbStatusMessage = ConnectionController.buildAdbStatusText(isAdbConnected, 0, language),
            driverStatus = if (language == AppLanguage.VI) "Đang kiểm tra thiết bị..." else "Checking device...",
            featureStatuses = engine.buildOfflineStatuses(device, null),
            snapshots = snapshots,
            frozenPackages = frozen,
            restrictedPackages = restricted,
            uninstalledUser0Packages = uninstalledU0,
            selectedNotifPackages = selectedNotifPackages,
            savedAppGroups = savedAppGroups,
            includeArtInOneTap = includeArtInOneTap
        )
    }

    fun clearLiveDeviceState(state: MainUiState): MainUiState = state.copy(
        installedPackages = emptySet(),
        disabledPackages = emptySet(),
        frozenPackages = emptySet(),
        uninstalledUser0Packages = emptySet(),
        thirdPartyPackages = emptySet(),
        restrictedPackages = emptySet(),
        prioritizedPackages = emptySet(),
        unrestrictedHogPackages = emptySet(),
        diagnostics = null,
        auditReport = null,
        featureStatuses = emptyMap(),
        discoveredPairingPort = null,
        discoveredConnectPort = null,
        activeRefreshRateMinHz = null,
        activeRefreshRatePeakHz = null
    )

    fun mergeAvailabilityWithExisting(
        engine: OptimizationEngine,
        flags: OptimizationSessionFlags,
        existing: Map<FeatureId, FeatureStatus>,
        device: DeviceInfo,
        driver: OemDriver
    ): Map<FeatureId, FeatureStatus> {
        val base = engine.buildOfflineStatuses(
            device,
            driver,
            flags.artAppliedThisSession,
            flags.bankingAppliedThisSession,
            flags.trimCachesAppliedThisSession,
            flags.fixedPerfAppliedThisSession
        )
        return base.mapValues { (id, defaultStatus) ->
            val old = existing[id]
            when {
                defaultStatus.phase == ApplyPhase.UNAVAILABLE -> defaultStatus
                old != null && old.phase != ApplyPhase.UNAVAILABLE -> old
                else -> defaultStatus
            }
        }
    }

    fun applySyncedState(
        engine: OptimizationEngine,
        flags: OptimizationSessionFlags,
        state: MainUiState,
        synced: SyncedDeviceSnapshot,
        preserveStepStatuses: List<BatchStep> = emptyList(),
        connectedNow: Boolean = state.isAdbConnected
    ): MainUiState {
        val inspection = synced.inspection
        val baseFeatures = (inspection?.featureStatuses ?: state.featureStatuses).toMutableMap()
        val baseTweaks = (inspection?.tweakStatuses ?: state.tweakStatuses).toMutableMap()

        preserveStepStatuses.forEach { step ->
            step.featureId?.let { fid ->
                val curEntry = state.featureStatuses[fid]
                val inspectedEntry = baseFeatures[fid]
                if (curEntry?.phase == ApplyPhase.FAILED ||
                    (inspection == null && curEntry?.phase == ApplyPhase.APPLIED) ||
                    (inspection != null && curEntry?.phase == ApplyPhase.APPLIED && inspectedEntry == null)
                ) {
                    baseFeatures[fid] = curEntry
                }
            }
            step.tweakId?.let { tid ->
                val curEntry = state.tweakStatuses[tid]
                val inspectedEntry = baseTweaks[tid]
                if (curEntry?.phase == ApplyPhase.FAILED ||
                    (inspection == null && curEntry?.phase == ApplyPhase.APPLIED) ||
                    (inspection != null && curEntry?.phase == ApplyPhase.APPLIED && inspectedEntry == null)
                ) {
                    baseTweaks[tid] = curEntry
                }
            }
        }

        val driver = state.driver
        val offlineMergedFeatures = if (inspection == null && driver != null && !connectedNow) {
            mergeAvailabilityWithExisting(engine, flags, baseFeatures, state.device, driver)
        } else baseFeatures

        val tweakStatuses = if (inspection != null) {
            baseTweaks
        } else if (state.tweakStatuses.isEmpty() && driver != null) {
            engine.buildOfflineTweakStatuses(state.device, driver)
        } else {
            baseTweaks
        }

        return state.copy(
            diagnostics = synced.diagnostics ?: state.diagnostics,
            deviceCapabilities = synced.capabilities,
            unrestrictedHogPackages = synced.unrestrictedHogs,
            snapshots = synced.snapshots,
            frozenPackages = synced.frozenPackages,
            restrictedPackages = synced.restrictedPackages,
            uninstalledUser0Packages = synced.uninstalledUser0Packages,
            selectedNotifPackages = synced.mergedNotifPackages,
            installedPackages = synced.inventory?.allPackages ?: state.installedPackages,
            disabledPackages = synced.inventory?.disabledPackages ?: state.disabledPackages,
            thirdPartyPackages = synced.inventory?.thirdPartyPackages ?: state.thirdPartyPackages,
            prioritizedPackages = inspection?.whitelistedPackages ?: state.prioritizedPackages,
            featureStatuses = offlineMergedFeatures,
            tweakStatuses = tweakStatuses,
            activeDnsHost = inspection?.privateDnsHost ?: state.activeDnsHost,
            activeAnimationScale = inspection?.windowScale ?: state.activeAnimationScale,
            activeRefreshRateLabel = inspection?.featureStatuses?.get(FeatureId.REFRESH_RATE)?.detail ?: state.activeRefreshRateLabel,
            activeRefreshRateMinHz = inspection?.minRefreshRate?.takeIf { it.isNotBlank() } ?: state.activeRefreshRateMinHz,
            activeRefreshRatePeakHz = inspection?.peakRefreshRate?.takeIf { it.isNotBlank() } ?: state.activeRefreshRatePeakHz
        )
    }

    fun buildPresetBatchSteps(
        engine: OptimizationEngine,
        state: MainUiState,
        preset: OptimizationPreset,
        notifTargets: List<String>,
        debloatTargets: List<BloatwareEntry>,
        includeArt: Boolean
    ): List<BatchStep> {
        val dev = state.device
        val driver = state.driver
        val hasUnwhitelistedNotif = notifTargets.any { it !in state.prioritizedPackages }
        val specs = PresetStepBuilder.pendingSpecsForPreset(
            state = state,
            preset = preset,
            includeArt = includeArt,
            includeNotifWhenUnwhitelisted = hasUnwhitelistedNotif,
            debloatPendingOverride = debloatTargets.isNotEmpty()
        )
        return buildList {
            specs.forEach { spec ->
                when (spec) {
                    is PresetStepBuilder.StepSpec.Feature -> when (spec.featureId) {
                        FeatureId.NOTIFICATIONS -> add(
                            BatchStep(
                                featureId = FeatureId.NOTIFICATIONS,
                                labelVi = "Chống trễ thông báo (${notifTargets.size} app)",
                                labelEn = "Notification delay fix (${notifTargets.size} apps)",
                                detail = if (state.language == AppLanguage.VI) "${notifTargets.size} ứng dụng" else "${notifTargets.size} apps",
                                run = { engine.fixGmsNotifications(dev, driver, notifTargets) }
                            )
                        )
                        FeatureId.PRIVATE_DNS -> add(
                            BatchStep(
                                featureId = FeatureId.PRIVATE_DNS,
                                labelVi = "Chặn quảng cáo DNS (AdGuard)",
                                labelEn = "AdGuard Private DNS",
                                detail = "dns.adguard-dns.com",
                                run = { engine.setPrivateDns(dev, driver, "dns.adguard-dns.com") }
                            )
                        )
                        FeatureId.ANIMATION_SCALE -> add(
                            BatchStep(
                                featureId = FeatureId.ANIMATION_SCALE,
                                labelVi = "Tăng tốc hiệu ứng 0.5x",
                                labelEn = "0.5x Animation speed",
                                detail = "0.5x",
                                run = { engine.setAnimationScale(dev, driver, "0.5") }
                            )
                        )
                        FeatureId.FORCE_LOCALE_VI -> add(
                            BatchStep(
                                featureId = FeatureId.FORCE_LOCALE_VI,
                                labelVi = "Bật Tiếng Việt hệ thống (vi-VN)",
                                labelEn = "Force Vietnamese locale (vi-VN)",
                                detail = "vi-VN",
                                run = { engine.forceLocaleVi(dev, driver) }
                            )
                        )
                        FeatureId.AGGRESSIVE_DOZE -> add(
                            BatchStep(
                                featureId = FeatureId.AGGRESSIVE_DOZE,
                                labelVi = "Bật ngủ sâu Doze nhanh",
                                labelEn = "Enable fast Doze sleep",
                                detail = "5m Doze",
                                run = { engine.setAggressiveDoze(dev, driver, true) }
                            )
                        )
                        FeatureId.REFRESH_RATE -> {
                            val smoothHz = state.deviceCapabilities.recommendedSmoothHz()
                            if (smoothHz != null) {
                                val hzStr = "$smoothHz.0"
                                add(
                                    BatchStep(
                                        featureId = FeatureId.REFRESH_RATE,
                                        labelVi = "Ưu tiên tần số quét mượt ${smoothHz}Hz",
                                        labelEn = "Prefer smooth ${smoothHz}Hz refresh rate",
                                        detail = "${smoothHz}Hz",
                                        run = { engine.setRefreshRate(dev, driver, hzStr, hzStr) }
                                    )
                                )
                            }
                        }
                        FeatureId.TRIM_CACHES -> add(
                            BatchStep(
                                featureId = FeatureId.TRIM_CACHES,
                                labelVi = "Dọn sạch bộ nhớ đệm ứng dụng",
                                labelEn = "Trim system app caches",
                                detail = if (state.language == AppLanguage.VI) "Hoàn tất" else "Done",
                                run = { engine.trimAllAppCaches(dev, driver) }
                            )
                        )
                        FeatureId.ART_DEXOPT -> add(
                            BatchStep(
                                featureId = FeatureId.ART_DEXOPT,
                                labelVi = "Biên dịch mượt ứng dụng (ART)",
                                labelEn = "ART app compilation",
                                detail = if (state.language == AppLanguage.VI) "Hoàn tất" else "Done",
                                run = { engine.runArtDexopt(dev, driver) }
                            )
                        )
                        FeatureId.CAPTIVE_PORTAL_OFF -> add(
                            BatchStep(
                                featureId = FeatureId.CAPTIVE_PORTAL_OFF,
                                labelVi = "Tắt kiểm tra cổng Wi-Fi",
                                labelEn = "Disable captive portal probe",
                                detail = "0",
                                run = { engine.setCaptivePortalMode(dev, driver, "0") }
                            )
                        )
                        else -> Unit
                    }
                    is PresetStepBuilder.StepSpec.Tweak -> {
                        val tweak = spec.tweak
                        add(
                            BatchStep(
                                tweakId = tweak.id,
                                labelVi = tweak.titleVi,
                                labelEn = tweak.titleEn,
                                detail = "${tweak.settings.size}/${tweak.settings.size}",
                                run = { engine.applyDriverTweak(dev, driver, tweak) }
                            )
                        )
                    }
                    PresetStepBuilder.StepSpec.DebloatMilestone -> {
                        debloatTargets.forEach { entry ->
                            add(
                                BatchStep(
                                    touchesPackages = true,
                                    labelVi = "Tắt ứng dụng rác: ${entry.label}",
                                    labelEn = "Disable bloatware: ${entry.label}",
                                    detail = entry.pkg,
                                    run = { engine.disableBloatwareSafe(dev, driver, entry) }
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    fun buildAuditBatchSteps(
        engine: OptimizationEngine,
        curState: MainUiState,
        todo: List<AuditRecommendation>,
        notifTargets: List<String>
    ): List<BatchStep> {
        val lang = curState.language
        val dev = curState.device
        val driver = curState.driver
        val smoothHz = curState.deviceCapabilities.recommendedSmoothHz()
        return todo.mapNotNull { rec ->
            if (rec.featureId == FeatureId.REFRESH_RATE && smoothHz == null) {
                return@mapNotNull null
            }
            val isPackageTouch = rec.junkEntry != null
            val detail = when {
                rec.featureId == FeatureId.NOTIFICATIONS ->
                    if (lang == AppLanguage.VI) "${notifTargets.size} ứng dụng" else "${notifTargets.size} apps"
                rec.featureId == FeatureId.PRIVATE_DNS -> "dns.adguard-dns.com"
                rec.featureId == FeatureId.ANIMATION_SCALE -> "0.5x"
                rec.featureId == FeatureId.FORCE_LOCALE_VI -> "vi-VN"
                rec.featureId == FeatureId.CAPTIVE_PORTAL_OFF -> "0"
                rec.featureId == FeatureId.REFRESH_RATE -> "${smoothHz}Hz"
                rec.tweakId != null -> {
                    val size = driver?.tweaks?.firstOrNull { it.id == rec.tweakId }?.settings?.size ?: 1
                    "$size/$size"
                }
                else -> ""
            }
            BatchStep(
                featureId = rec.featureId,
                tweakId = rec.tweakId,
                touchesPackages = isPackageTouch,
                labelVi = rec.titleVi,
                labelEn = rec.titleEn,
                detail = detail,
                run = {
                    when {
                        rec.featureId == FeatureId.NOTIFICATIONS ->
                            engine.fixGmsNotifications(dev, driver, notifTargets)
                        rec.featureId == FeatureId.PRIVATE_DNS ->
                            engine.setPrivateDns(dev, driver, "dns.adguard-dns.com")
                        rec.featureId == FeatureId.ANIMATION_SCALE ->
                            engine.setAnimationScale(dev, driver, "0.5")
                        rec.featureId == FeatureId.FORCE_LOCALE_VI ->
                            engine.forceLocaleVi(dev, driver)
                        rec.featureId == FeatureId.DISABLE_WINDOW_BLURS ->
                            engine.setWindowBlursDisabled(dev, driver, true)
                        rec.featureId == FeatureId.AGGRESSIVE_DOZE ->
                            engine.setAggressiveDoze(dev, driver, true)
                        rec.featureId == FeatureId.RAM_PLUS_OFF ->
                            engine.setRamExpandSize(dev, driver, "0")
                        rec.featureId == FeatureId.CAPTIVE_PORTAL_OFF ->
                            engine.setCaptivePortalMode(dev, driver, "0")
                        rec.featureId == FeatureId.REFRESH_RATE ->
                            engine.setRefreshRate(dev, driver, "$smoothHz.0", "$smoothHz.0")
                        rec.featureId == FeatureId.TRIM_CACHES || rec.isTrimCache ->
                            engine.trimAllAppCaches(dev, driver)
                        rec.featureId == FeatureId.ART_DEXOPT ->
                            engine.runArtDexopt(dev, driver)
                        rec.tweakId != null -> {
                            val tw = driver?.tweaks?.firstOrNull { it.id == rec.tweakId }
                            if (tw != null) engine.applyDriverTweak(dev, driver, tw)
                            else ShellResult(-1, "", "Missing tweak ${rec.tweakId}")
                        }
                        rec.junkEntry != null && rec.isBatteryHog ->
                            engine.setAppStandbyRestriction(dev, driver, rec.junkEntry.pkg, true)
                        rec.junkEntry != null && rec.isFreezeJunk ->
                            engine.suspendPackageSafe(dev, driver, rec.junkEntry.pkg)
                        rec.junkEntry != null ->
                            engine.disableBloatwareSafe(dev, driver, rec.junkEntry)
                        else -> ShellResult(0, "")
                    }
                }
            )
        }
    }

    fun collectBatchDebloatTargets(state: MainUiState): List<BloatwareEntry> {
        val driver = state.driver
        return if (state.installedPackages.isEmpty() && driver != null) {
            driver.bloatware.filter { entry ->
                entry.removal.equals("Recommended", ignoreCase = true) &&
                    entry.pkg !in state.disabledPackages &&
                    entry.pkg !in state.uninstalledUser0Packages &&
                    entry.pkg !in state.frozenPackages
            }
        } else {
            PresetStepBuilder.collectDebloatTargets(state)
        }
    }

    fun collectManagedAppSnapshots(state: MainUiState): List<SnapshotEntry> {
        val snapEntries = state.snapshots.filter { it.type in PresetStepBuilder.PACKAGE_SNAPSHOT_TYPES }.toMutableList()
        val covered = snapEntries.map { it.type to it.target }.toMutableSet()
        fun addMissing(type: String, idPrefix: String, previousValue: String, packages: Set<String>) {
            packages.forEach { pkg ->
                val key = type to pkg
                if (key !in covered) {
                    snapEntries += SnapshotEntry("${idPrefix}_$pkg", type, pkg, previousValue, 0L)
                    covered += key
                }
            }
        }
        addMissing("package_uninstall_user0", "uninstall_u0", "installed", state.uninstalledUser0Packages)
        addMissing("package_disable", "disable", "enabled", state.disabledPackages - state.uninstalledUser0Packages)
        addMissing("package_suspend", "suspend", "unsuspended", state.frozenPackages)
        addMissing("app_standby", "standby", "active", state.restrictedPackages)
        return snapEntries
    }

    fun buildRestoreManagedAppsSteps(
        engine: OptimizationEngine,
        snapEntries: List<SnapshotEntry>
    ): List<BatchStep> = snapEntries.map { entry ->
        val display = PopularAppsCatalog.displayNameFor(entry.target)
        BatchStep(
            touchesPackages = true,
            labelVi = display,
            labelEn = display,
            run = { engine.rollback(entry) }
        )
    }

    fun buildRollbackAllSteps(
        engine: OptimizationEngine,
        flags: OptimizationSessionFlags,
        targets: List<SnapshotEntry>
    ): List<BatchStep> = targets.map { snap ->
        val itemName = PopularAppsCatalog.displayNameFor(snap.target)
        BatchStep(
            touchesPackages = snap.type in PresetStepBuilder.PACKAGE_SNAPSHOT_TYPES,
            labelVi = itemName,
            labelEn = itemName,
            run = {
                val res = engine.rollback(snap)
                if (res.isSuccess && snap.type == "power_fixed_perf") {
                    flags.fixedPerfAppliedThisSession = false
                }
                res
            }
        )
    }

    fun resolveTrackedStatus(
        res: ShellResult,
        targetPhaseOnSuccess: ApplyPhase,
        inspectedEntry: FeatureStatus?,
        verificationRan: Boolean,
        featureId: FeatureId?,
        tweakId: String?,
        successDetail: String,
        errMsg: String,
        driver: OemDriver?,
        lang: AppLanguage
    ): FeatureStatus = if (res.isSuccess) {
        if (targetPhaseOnSuccess == ApplyPhase.NOT_APPLIED) {
            val resolvedPhase = if (inspectedEntry?.phase == ApplyPhase.UNAVAILABLE) {
                ApplyPhase.UNAVAILABLE
            } else ApplyPhase.NOT_APPLIED
            FeatureStatus(
                phase = resolvedPhase,
                detail = inspectedEntry?.detail?.takeIf { it.isNotBlank() } ?: successDetail,
                verifiedFromDevice = inspectedEntry?.verifiedFromDevice == true,
                updatedAtMs = System.currentTimeMillis()
            )
        } else {
            val confirmed = inspectedEntry?.phase == ApplyPhase.APPLIED
            val finalPhase = if (verificationRan && !confirmed && featureId != FeatureId.BANKING_HIDE_ADB) {
                inspectedEntry!!.phase
            } else {
                ApplyPhase.APPLIED
            }
            FeatureStatus(
                phase = finalPhase,
                detail = if (confirmed && !inspectedEntry?.detail.isNullOrBlank()) inspectedEntry!!.detail else successDetail,
                verifiedFromDevice = confirmed,
                updatedAtMs = System.currentTimeMillis()
            )
        }
    } else {
        val failDetail = if (tweakId != null) {
            UiErrorFormatter.enrichSecurityExceptionHint(errMsg, driver, lang)
        } else errMsg
        FeatureStatus(
            phase = ApplyPhase.FAILED,
            detail = failDetail,
            verifiedFromDevice = false,
            updatedAtMs = System.currentTimeMillis()
        )
    }
}

/**
 * Executes single-feature, package, and batch optimization operations with serialized locking,
 * throttled progress emission, and post-action verification.
 */
internal class OptimizationRunner(
    private val adb: AdbShellGateway,
    private val engine: OptimizationEngine,
    private val snapshotManager: SnapshotManager,
    private val operationMutex: Mutex,
    private val uiState: MutableStateFlow<MainUiState>,
    private val sessionFlags: OptimizationSessionFlags,
    private val requireReadyForMutation: (MainUiState, AppLanguage, String, Boolean) -> Boolean,
    private val syncAutoDetectedNotifPackages: (PackageInventory, MainUiState, Set<String>) -> Set<String>,
    private val appendLog: (LogSeverity, String) -> Unit
) {

    fun computeAuditReport(state: MainUiState): DeviceAuditReport? =
        OptimizationStateMapper.computeAuditReport(state)

    fun applySyncedState(
        state: MainUiState,
        synced: SyncedDeviceSnapshot,
        preserveStepStatuses: List<BatchStep> = emptyList(),
        connectedNow: Boolean = state.isAdbConnected
    ): MainUiState = OptimizationStateMapper.applySyncedState(
        engine = engine,
        flags = sessionFlags,
        state = state,
        synced = synced,
        preserveStepStatuses = preserveStepStatuses,
        connectedNow = connectedNow
    )

    suspend fun fetchSyncedState(
        driverOverride: OemDriver? = null,
        refreshInventory: Boolean = false,
        inspectFeatures: Boolean = true,
        readDiagnostics: Boolean = false,
        probeHogs: Boolean = false,
        explicitNotifTargets: List<String>? = null,
        onInspectProgress: ((Int, Int, String) -> Unit)? = null
    ): SyncedDeviceSnapshot {
        val cur = uiState.value
        val activeDriver = driverOverride ?: cur.driver
        val connected = adb.isSessionConnected
        val inventory = if (connected && refreshInventory) engine.queryPackageInventory() else null
        val allPkgs = inventory?.allPackages ?: cur.installedPackages
        val thirdPartyPkgs = inventory?.thirdPartyPackages ?: cur.thirdPartyPackages
        val disabledPkgs = inventory?.disabledPackages ?: cur.disabledPackages
        val currentSnapshots = withContext(Dispatchers.IO) { snapshotManager.loadAll() }
        val (frozen, restricted, uninstalledU0) = OptimizationStateMapper.extractSnapshotSets(currentSnapshots)

        val mergedNotifSelected = if (inventory != null) {
            syncAutoDetectedNotifPackages(inventory, cur, uninstalledU0)
        } else {
            cur.selectedNotifPackages
        }
        val notifTargets = explicitNotifTargets ?: OptimizationStateMapper.resolveNotificationTargets(
            cur.copy(
                selectedNotifPackages = mergedNotifSelected,
                installedPackages = allPkgs,
                thirdPartyPackages = thirdPartyPkgs,
                disabledPackages = disabledPkgs,
                uninstalledUser0Packages = uninstalledU0
            )
        )

        val inspection = if (connected && inspectFeatures) {
            engine.inspectAppliedFeatures(
                device = cur.device,
                driver = activeDriver,
                notificationTargets = notifTargets,
                artAlreadyApplied = sessionFlags.artAppliedThisSession,
                bankingAlreadyApplied = sessionFlags.bankingAppliedThisSession,
                trimCachesAlreadyApplied = sessionFlags.trimCachesAppliedThisSession,
                fixedPerfAlreadyApplied = sessionFlags.fixedPerfAppliedThisSession,
                onProgress = onInspectProgress
            )
        } else null

        val diagnostics = if (connected && readDiagnostics) {
            engine.readDeviceDiagnostics(knownInspection = inspection)
        } else null

        val caps = if (connected && (inspection != null || diagnostics != null)) {
            OptimizationStateMapper.buildCapabilities(cur.device, inspection, diagnostics)
        } else cur.deviceCapabilities

        val hogsUnrestricted = if (connected && probeHogs && allPkgs.isNotEmpty()) {
            probeUnrestrictedHogs(allPkgs)
        } else cur.unrestrictedHogPackages

        return SyncedDeviceSnapshot(
            inventory = inventory,
            mergedNotifPackages = mergedNotifSelected,
            inspection = inspection,
            diagnostics = diagnostics,
            snapshots = currentSnapshots,
            frozenPackages = frozen,
            restrictedPackages = restricted,
            uninstalledUser0Packages = uninstalledU0,
            capabilities = caps,
            unrestrictedHogs = hogsUnrestricted
        )
    }

    private suspend fun probeUnrestrictedHogs(installedPackages: Set<String>): Set<String> {
        if (!adb.isSessionConnected || installedPackages.isEmpty()) return emptySet()
        val candidates = PopularAppsCatalog.ENTRIES
            .filter { it.category == PopularAppCategory.BACKGROUND_BATTERY_HOG && it.pkg in installedPackages }
            .map { it.pkg }
        if (candidates.isEmpty()) return emptySet()
        return engine.probeUnrestrictedPackages(candidates)
    }

    suspend fun executeBatchSteps(
        steps: List<BatchStep>,
        lang: AppLanguage,
        driver: OemDriver?,
        progressTitle: String,
        source: String,
        logPrefix: String,
        inspectFeaturesAfter: Boolean = true,
        probeHogsAfter: Boolean = false,
        explicitNotifTargets: List<String>? = null,
        partialFailTitle: (succeeded: Int, total: Int) -> String,
        successBannerBuilder: (succeeded: Int, total: Int, state: MainUiState) -> String
    ) {
        val total = steps.size
        val totalWithVerify = total + 1
        val failures = mutableListOf<String>()
        var succeeded = 0
        var touchedPackages = false
        val featureResults = mutableMapOf<FeatureId, FeatureStatus>()
        val tweakResults = mutableMapOf<String, FeatureStatus>()
        var lastEmitMs = 0L

        uiState.update { state ->
            state.copy(
                isBusy = true,
                activeError = null,
                lastSuccessBanner = null,
                operationProgress = OperationProgress(
                    title = progressTitle,
                    currentStepLabel = steps.firstOrNull()?.let { "1/$total • ${if (lang == AppLanguage.VI) it.labelVi else it.labelEn}" }.orEmpty(),
                    completedSteps = 0,
                    totalSteps = totalWithVerify
                )
            )
        }

        steps.forEachIndexed { index, step ->
            if (step.touchesPackages) touchedPackages = true
            val stepLabel = if (lang == AppLanguage.VI) step.labelVi else step.labelEn
            val nowMs = System.currentTimeMillis()
            val shouldEmitStart = index == 0 || (nowMs - lastEmitMs) >= BATCH_PROGRESS_MIN_INTERVAL_MS
            if (shouldEmitStart) {
                lastEmitMs = nowMs
                uiState.update { state ->
                    val nextMap = if (step.featureId != null) {
                        state.featureStatuses.toMutableMap().apply {
                            putAll(featureResults)
                            this[step.featureId] = FeatureStatus(phase = ApplyPhase.APPLYING, updatedAtMs = nowMs)
                        }
                    } else state.featureStatuses
                    val nextTweakMap = if (step.tweakId != null) {
                        state.tweakStatuses.toMutableMap().apply {
                            putAll(tweakResults)
                            this[step.tweakId] = FeatureStatus(phase = ApplyPhase.APPLYING, updatedAtMs = nowMs)
                        }
                    } else state.tweakStatuses
                    state.copy(
                        featureStatuses = nextMap,
                        tweakStatuses = nextTweakMap,
                        operationProgress = OperationProgress(
                            title = progressTitle,
                            currentStepLabel = "${index + 1}/$total • $stepLabel",
                            completedSteps = index,
                            totalSteps = totalWithVerify
                        )
                    )
                }
            }

            val res = step.run()
            val fallbackErr = if (lang == AppLanguage.VI) "Lỗi thực thi lệnh ADB" else "ADB command failed"
            if (res.isSuccess) {
                succeeded++
                if (step.featureId == FeatureId.ART_DEXOPT) sessionFlags.artAppliedThisSession = true
                if (step.featureId == FeatureId.TRIM_CACHES) sessionFlags.trimCachesAppliedThisSession = true
                if (step.featureId == FeatureId.FIXED_PERFORMANCE) sessionFlags.fixedPerfAppliedThisSession = true
                appendLog(LogSeverity.SUCCESS, "[$logPrefix OK] $stepLabel")
            } else {
                val reason = UiErrorFormatter.enrichSecurityExceptionHint(
                    res.error.ifBlank { res.output.ifBlank { fallbackErr } },
                    driver,
                    lang
                )
                failures += "$stepLabel: $reason"
                appendLog(LogSeverity.ERROR, "[$logPrefix ERR] $stepLabel: $reason")
            }

            val doneMs = System.currentTimeMillis()
            val statusResult = if (res.isSuccess) {
                FeatureStatus(ApplyPhase.APPLIED, step.detail, verifiedFromDevice = false, updatedAtMs = doneMs)
            } else {
                FeatureStatus(ApplyPhase.FAILED, res.error.ifBlank { res.output.ifBlank { fallbackErr } }, verifiedFromDevice = false, updatedAtMs = doneMs)
            }
            if (step.featureId != null) featureResults[step.featureId] = statusResult
            if (step.tweakId != null) tweakResults[step.tweakId] = statusResult

            if (index == total - 1 || (doneMs - lastEmitMs) >= BATCH_PROGRESS_MIN_INTERVAL_MS) {
                lastEmitMs = doneMs
                uiState.update { state ->
                    state.copy(
                        featureStatuses = if (featureResults.isNotEmpty()) state.featureStatuses + featureResults else state.featureStatuses,
                        tweakStatuses = if (tweakResults.isNotEmpty()) state.tweakStatuses + tweakResults else state.tweakStatuses,
                        operationProgress = state.operationProgress?.copy(
                            completedSteps = index + 1,
                            currentStepLabel = "${index + 1}/$total • $stepLabel"
                        )
                    )
                }
            }
        }

        uiState.update { state ->
            state.copy(
                featureStatuses = if (featureResults.isNotEmpty()) state.featureStatuses + featureResults else state.featureStatuses,
                tweakStatuses = if (tweakResults.isNotEmpty()) state.tweakStatuses + tweakResults else state.tweakStatuses,
                operationProgress = state.operationProgress?.copy(
                    currentStepLabel = if (lang == AppLanguage.VI) "Đang xác minh lại trạng thái trên thiết bị..." else "Verifying device state...",
                    completedSteps = total
                )
            )
        }

        val connectedNow = adb.isSessionConnected
        val synced = fetchSyncedState(
            refreshInventory = connectedNow && touchedPackages,
            inspectFeatures = connectedNow && inspectFeaturesAfter,
            readDiagnostics = connectedNow && inspectFeaturesAfter,
            probeHogs = connectedNow && (probeHogsAfter || touchedPackages),
            explicitNotifTargets = explicitNotifTargets
        )

        val previewState = uiState.value.let { st ->
            applySyncedState(st, synced, preserveStepStatuses = steps, connectedNow = connectedNow)
                .copy(isAdbConnected = connectedNow)
        }
        val nextAudit = withContext(Dispatchers.Default) { computeAuditReport(previewState) }

        uiState.update { state ->
            val base = applySyncedState(state, synced, preserveStepStatuses = steps, connectedNow = connectedNow)
            val preBannerState = base.copy(
                isBusy = false,
                isAdbConnected = connectedNow,
                adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                operationProgress = null,
                auditReport = nextAudit,
                activeError = if (failures.isEmpty()) null else UiErrorFormatter.buildFriendlyError(
                    title = partialFailTitle(succeeded, total),
                    rawDetail = failures.joinToString("\n"),
                    driver = state.driver,
                    lang = lang,
                    source = source
                )
            )
            val banner = when {
                failures.isEmpty() -> successBannerBuilder(succeeded, total, preBannerState)
                succeeded > 0 -> if (lang == AppLanguage.VI) {
                    "Đã hoàn tất một phần: $succeeded/$total mục."
                } else {
                    "Partially applied: $succeeded/$total items."
                }
                else -> null
            }
            preBannerState.copy(lastSuccessBanner = banner)
        }
    }

    suspend fun runSingleTrackedAction(
        featureId: FeatureId?,
        tweakId: String?,
        label: String,
        successDetail: String,
        targetPhaseOnSuccess: ApplyPhase = ApplyPhase.APPLIED,
        source: String,
        explicitNotifTargets: List<String>? = null,
        requireYear2020: Boolean = true,
        onSuccessMark: (() -> Unit)? = null,
        block: suspend () -> ShellResult
    ) {
        operationMutex.withLock {
            val cur = uiState.value
            val lang = cur.language
            if (!requireReadyForMutation(cur, lang, source, requireYear2020)) return@withLock
            uiState.update { state ->
                val nextFeatures = if (featureId != null) {
                    state.featureStatuses.toMutableMap().apply {
                        this[featureId] = FeatureStatus(ApplyPhase.APPLYING, "", updatedAtMs = System.currentTimeMillis())
                    }
                } else state.featureStatuses
                val nextTweaks = if (tweakId != null) {
                    state.tweakStatuses.toMutableMap().apply {
                        this[tweakId] = FeatureStatus(ApplyPhase.APPLYING, "", updatedAtMs = System.currentTimeMillis())
                    }
                } else state.tweakStatuses
                state.copy(
                    isBusy = true,
                    operationProgress = OperationProgress(
                        title = label,
                        currentStepLabel = if (lang == AppLanguage.VI) "1/2 • Đang thực thi qua ADB..." else "1/2 • Executing via ADB...",
                        completedSteps = 0,
                        totalSteps = 2
                    ),
                    activeError = null,
                    lastSuccessBanner = null,
                    featureStatuses = nextFeatures,
                    tweakStatuses = nextTweaks
                )
            }

            val res = block()
            if (res.isSuccess) onSuccessMark?.invoke()

            uiState.update {
                it.copy(
                    operationProgress = it.operationProgress?.copy(
                        currentStepLabel = if (lang == AppLanguage.VI) "2/2 • Xác minh trạng thái..." else "2/2 • Verifying device state...",
                        completedSteps = 1
                    )
                )
            }

            val connectedNow = adb.isSessionConnected
            val synced = if (connectedNow) {
                fetchSyncedState(
                    refreshInventory = false,
                    inspectFeatures = true,
                    readDiagnostics = featureId != null,
                    explicitNotifTargets = explicitNotifTargets
                )
            } else {
                val snaps = withContext(Dispatchers.IO) { snapshotManager.loadAll() }
                val (frozen, restricted, uninstalledU0) = OptimizationStateMapper.extractSnapshotSets(snaps)
                SyncedDeviceSnapshot(
                    inventory = null,
                    mergedNotifPackages = uiState.value.selectedNotifPackages,
                    inspection = null,
                    diagnostics = null,
                    snapshots = snaps,
                    frozenPackages = frozen,
                    restrictedPackages = restricted,
                    uninstalledUser0Packages = uninstalledU0,
                    capabilities = uiState.value.deviceCapabilities,
                    unrestrictedHogs = uiState.value.unrestrictedHogPackages
                )
            }
            val fallbackErr = if (lang == AppLanguage.VI) "Lỗi thực thi lệnh ADB" else "ADB command failed"
            val errMsg = res.error.ifBlank { res.output.ifBlank { fallbackErr } }

            val auditPreview = uiState.value.let { st ->
                applySyncedState(st, synced, connectedNow = connectedNow).copy(isAdbConnected = connectedNow)
            }
            val nextAudit = if (connectedNow) {
                withContext(Dispatchers.Default) { computeAuditReport(auditPreview) }
            } else null

            uiState.update { state ->
                val base = applySyncedState(state, synced, connectedNow = connectedNow)
                val nextMap = base.featureStatuses.toMutableMap()
                val nextTweaks = base.tweakStatuses.toMutableMap()
                if (featureId != null) {
                    val inspected = nextMap[featureId]
                    nextMap[featureId] = OptimizationStateMapper.resolveTrackedStatus(
                        res = res,
                        targetPhaseOnSuccess = targetPhaseOnSuccess,
                        inspectedEntry = inspected,
                        verificationRan = synced.inspection != null && inspected != null,
                        featureId = featureId,
                        tweakId = null,
                        successDetail = successDetail,
                        errMsg = errMsg,
                        driver = state.driver,
                        lang = lang
                    )
                }
                if (tweakId != null) {
                    val inspected = nextTweaks[tweakId]
                    nextTweaks[tweakId] = OptimizationStateMapper.resolveTrackedStatus(
                        res = res,
                        targetPhaseOnSuccess = targetPhaseOnSuccess,
                        inspectedEntry = inspected,
                        verificationRan = synced.inspection != null && inspected != null,
                        featureId = null,
                        tweakId = tweakId,
                        successDetail = successDetail,
                        errMsg = errMsg,
                        driver = state.driver,
                        lang = lang
                    )
                }

                base.copy(
                    isBusy = false,
                    operationProgress = null,
                    isAdbConnected = connectedNow,
                    adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                    featureStatuses = nextMap,
                    tweakStatuses = nextTweaks,
                    auditReport = nextAudit,
                    activeError = if (res.isSuccess) null else UiErrorFormatter.buildFriendlyError(
                        title = if (state.language == AppLanguage.VI) "Không áp dụng được: $label" else "Failed: $label",
                        rawDetail = errMsg,
                        driver = state.driver,
                        lang = state.language,
                        source = source
                    ),
                    lastSuccessBanner = if (res.isSuccess) {
                        if (featureId == FeatureId.BANKING_HIDE_ADB) {
                            if (state.language == AppLanguage.VI) {
                                "Đã tắt ADB & Tùy chọn nhà phát triển. Nếu Ngân hàng / VNeID vẫn cảnh báo, hãy kiểm tra thêm Trợ năng, VPN, vị trí giả, bootloader hoặc root."
                            } else {
                                "ADB & Developer Options turned off. Banking / VNeID apps may also check Accessibility, VPN, Mock Location, bootloader, or root status."
                            }
                        } else {
                            if (state.language == AppLanguage.VI) "Đã áp dụng thành công: $label" else "Applied successfully: $label"
                        }
                    } else null
                )
            }
            appendLog(
                if (res.isSuccess) LogSeverity.SUCCESS else LogSeverity.ERROR,
                if (res.isSuccess) "[OK] $label" else "[ERR] $label: $errMsg"
            )
        }
    }

    suspend fun runPackageAction(
        label: String,
        refreshInventoryOnSuccess: Boolean = false,
        requireYear2020: Boolean = true,
        block: suspend () -> ShellResult
    ) {
        operationMutex.withLock {
            val cur = uiState.value
            val lang = cur.language
            if (!requireReadyForMutation(cur, lang, "PackageAction", requireYear2020)) return@withLock
            uiState.update {
                it.copy(
                    isBusy = true,
                    operationProgress = OperationProgress(
                        title = label,
                        currentStepLabel = if (lang == AppLanguage.VI) "1/2 • Đang áp dụng qua ADB..." else "1/2 • Applying via ADB...",
                        completedSteps = 0,
                        totalSteps = 2
                    ),
                    activeError = null,
                    lastSuccessBanner = null
                )
            }
            val res = block()
            uiState.update {
                it.copy(
                    operationProgress = it.operationProgress?.copy(
                        currentStepLabel = if (lang == AppLanguage.VI) "2/2 • Đồng bộ danh sách gói..." else "2/2 • Refreshing app state...",
                        completedSteps = 1
                    )
                )
            }

            val connectedNow = adb.isSessionConnected
            val synced = fetchSyncedState(
                refreshInventory = res.isSuccess && refreshInventoryOnSuccess && connectedNow,
                inspectFeatures = res.isSuccess && connectedNow,
                readDiagnostics = false,
                probeHogs = res.isSuccess && connectedNow && refreshInventoryOnSuccess
            )
            val fallbackErr = if (lang == AppLanguage.VI) "Không thể thực thi thao tác." else "Could not execute action."
            val errMsg = res.error.ifBlank { res.output.ifBlank { fallbackErr } }

            val previewState = uiState.value.let { st ->
                applySyncedState(st, synced, connectedNow = connectedNow).copy(isAdbConnected = connectedNow)
            }
            val nextAudit = if (connectedNow) {
                withContext(Dispatchers.Default) { computeAuditReport(previewState) }
            } else null

            uiState.update { state ->
                applySyncedState(state, synced, connectedNow = connectedNow).copy(
                    isBusy = false,
                    operationProgress = null,
                    isAdbConnected = connectedNow,
                    adbConnectionPhase = if (connectedNow) AdbConnectionPhase.CONNECTED else AdbConnectionPhase.DISCONNECTED,
                    auditReport = nextAudit,
                    activeError = if (res.isSuccess) null else UiErrorFormatter.buildFriendlyError(
                        title = if (state.language == AppLanguage.VI) "Thao tác thất bại: $label" else "Action failed: $label",
                        rawDetail = errMsg,
                        driver = state.driver,
                        lang = state.language,
                        source = "PackageAction"
                    ),
                    lastSuccessBanner = if (res.isSuccess) {
                        if (state.language == AppLanguage.VI) "Thành công: $label" else "Completed: $label"
                    } else null
                )
            }
            appendLog(
                if (res.isSuccess) LogSeverity.SUCCESS else LogSeverity.ERROR,
                if (res.isSuccess) "[OK] $label" else "[ERR] $label: $errMsg"
            )
        }
    }

    suspend fun applyPreset(
        preset: OptimizationPreset,
        extraNotifPackages: List<String>,
        includeArt: Boolean
    ) {
        operationMutex.withLock {
            val snapshotState = uiState.value
            val lang = snapshotState.language
            val driver = snapshotState.driver
            if (!requireReadyForMutation(snapshotState, lang, "ApplyAll", true)) return@withLock

            val notifTargets = OptimizationStateMapper.resolveNotificationTargets(snapshotState, extraNotifPackages)
            val debloatTargets = PresetStepBuilder.collectDebloatTargets(snapshotState)
            val steps = OptimizationStateMapper.buildPresetBatchSteps(
                engine, snapshotState, preset, notifTargets, debloatTargets, includeArt
            )

            if (steps.isEmpty()) {
                val msg = if (lang == AppLanguage.VI) {
                    "Tất cả mục tối ưu khả dụng đã đạt 100%!"
                } else {
                    "All available optimizations are already 100% applied!"
                }
                uiState.update { it.copy(lastSuccessBanner = msg, activeError = null) }
                return@withLock
            }

            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang tối ưu 1 chạm" else "1-Tap Optimizing",
                source = "ApplyAll",
                logPrefix = "1-Tap",
                explicitNotifTargets = notifTargets,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Một số mục chưa áp dụng được ($ok/$total)" else "Some optimizations failed ($ok/$total)"
                },
                successBannerBuilder = { ok, total, finalState ->
                    if (lang == AppLanguage.VI) {
                        "Đã áp dụng xong $ok/$total mục (${finalState.appliedPercent}%)!"
                    } else {
                        "Applied $ok/$total optimizations (${finalState.appliedPercent}%)!"
                    }
                }
            )
        }
    }

    suspend fun applyAuditRecommendations(extraNotifPackages: List<String>) {
        operationMutex.withLock {
            val curState = uiState.value
            val lang = curState.language
            if (!requireReadyForMutation(curState, lang, "ApplyAudit", true)) return@withLock

            val notifTargets = OptimizationStateMapper.resolveNotificationTargets(curState, extraNotifPackages)
            val todo = curState.effectiveSelectedRecommendations
            if (todo.isEmpty()) {
                val msg = if (lang == AppLanguage.VI) {
                    "Tất cả mục bạn chọn đã hoàn tất 100%!"
                } else {
                    "All selected optimizations are already applied!"
                }
                uiState.update { it.copy(lastSuccessBanner = msg, activeError = null) }
                return@withLock
            }

            val steps = OptimizationStateMapper.buildAuditBatchSteps(engine, curState, todo, notifTargets)
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = curState.driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang tối ưu theo đề xuất" else "Applying Smart Recommendations",
                source = "ApplyAudit",
                logPrefix = "SmartApply",
                explicitNotifTargets = notifTargets,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Một số mục chưa áp dụng được ($ok/$total)" else "Some items failed ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) "Đã tối ưu hoàn tất $ok/$total mục!" else "Applied $ok/$total recommended items!"
                }
            )
        }
    }

    suspend fun debloatAllRecommended() {
        operationMutex.withLock {
            val state = uiState.value
            val lang = state.language
            if (!requireReadyForMutation(state, lang, "DebloatAll", true)) return@withLock
            val driver = state.driver
            val targets = OptimizationStateMapper.collectBatchDebloatTargets(state)
            if (targets.isEmpty()) {
                val msg = if (state.installedPackages.isEmpty() && driver == null) {
                    if (lang == AppLanguage.VI) {
                        "Chưa có danh sách gói hoặc hồ sơ máy để quét ứng dụng rác. Hãy đồng bộ lại thiết bị."
                    } else {
                        "No package inventory or device profile available to scan bloatware. Please refresh device state."
                    }
                } else {
                    if (lang == AppLanguage.VI) {
                        "Tất cả ứng dụng rác Khuyên dùng đã được dọn!"
                    } else {
                        "All recommended bloatware apps are already cleaned!"
                    }
                }
                uiState.update { it.copy(lastSuccessBanner = msg) }
                return@withLock
            }

            val steps = targets.map { entry ->
                BatchStep(
                    touchesPackages = true,
                    labelVi = "${entry.label} (${entry.pkg})",
                    labelEn = "${entry.label} (${entry.pkg})",
                    run = { engine.disableBloatwareSafe(uiState.value.device, driver, entry) }
                )
            }
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang dọn ứng dụng rác" else "Cleaning Recommended Apps",
                source = "DebloatAll",
                logPrefix = "Debloat",
                inspectFeaturesAfter = false,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Dọn rác hoàn tất một phần ($ok/$total)" else "Partial clean completed ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) "Đã tắt an toàn $ok/$total ứng dụng rác!" else "Safely disabled $ok/$total recommended apps!"
                }
            )
        }
    }

    suspend fun restrictAllBatteryHogs() {
        operationMutex.withLock {
            val state = uiState.value
            val lang = state.language
            if (!requireReadyForMutation(state, lang, "RestrictHogs", true)) return@withLock
            val hogs = state.auditReport?.batteryHogs ?: SmartJunkCatalog.scanBatteryHogs(
                installedPackages = state.installedPackages,
                disabledPackages = state.disabledPackages,
                frozenPackages = state.frozenPackages,
                restrictedPackages = state.restrictedPackages,
                unrestrictedConfirmed = state.unrestrictedHogPackages
            )
            if (hogs.isEmpty()) return@withLock

            val steps = hogs.map { hog ->
                BatchStep(
                    labelVi = hog.label,
                    labelEn = hog.label,
                    run = { engine.setAppStandbyRestriction(state.device, state.driver, hog.pkg, true) }
                )
            }
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = state.driver,
                progressTitle = if (lang == AppLanguage.VI) "Hạn chế chạy nền" else "Restricting Background Hogs",
                source = "RestrictHogs",
                logPrefix = "Hạn chế nền",
                inspectFeaturesAfter = false,
                probeHogsAfter = true,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Hạn chế một phần ($ok/$total)" else "Partial restrict ($ok/$total)"
                },
                successBannerBuilder = { ok, _, _ ->
                    if (lang == AppLanguage.VI) "Đã hạn chế chạy nền $ok app tốn pin!" else "Restricted $ok background battery hogs!"
                }
            )
        }
    }

    suspend fun restoreAllManagedApps() {
        operationMutex.withLock {
            val state = uiState.value
            val lang = state.language
            if (!requireReadyForMutation(state, lang, "RestoreApps", false)) return@withLock

            val snapEntries = OptimizationStateMapper.collectManagedAppSnapshots(state)
            if (snapEntries.isEmpty()) return@withLock
            val steps = OptimizationStateMapper.buildRestoreManagedAppsSteps(engine, snapEntries)
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = state.driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang khôi phục ứng dụng" else "Restoring Managed Apps",
                source = "RestoreApps",
                logPrefix = "Khôi phục App",
                inspectFeaturesAfter = false,
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Khôi phục app một phần ($ok/$total)" else "Partial app restore ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) "Đã khôi phục nhanh $ok/$total ứng dụng!" else "Quickly restored $ok/$total apps!"
                }
            )
        }
    }

    suspend fun rollbackAll() {
        operationMutex.withLock {
            val state = uiState.value
            val lang = state.language
            val targets = state.snapshots.toList()
            if (targets.isEmpty()) return@withLock
            if (!requireReadyForMutation(state, lang, "RollbackAll", false)) return@withLock

            val steps = OptimizationStateMapper.buildRollbackAllSteps(engine, sessionFlags, targets)
            executeBatchSteps(
                steps = steps,
                lang = lang,
                driver = state.driver,
                progressTitle = if (lang == AppLanguage.VI) "Đang khôi phục tất cả" else "Restoring All Changes",
                source = "RollbackAll",
                logPrefix = "Khôi phục",
                partialFailTitle = { ok, total ->
                    if (lang == AppLanguage.VI) "Khôi phục hoàn tất một phần ($ok/$total)" else "Partial restore ($ok/$total)"
                },
                successBannerBuilder = { ok, total, _ ->
                    if (lang == AppLanguage.VI) "Đã khôi phục sạch sẽ $ok/$total thay đổi!" else "Restored $ok/$total changes!"
                }
            )
        }
    }

    companion object {
        private const val BATCH_PROGRESS_MIN_INTERVAL_MS = 100L
    }
}
