package vn.xachandgo.adb.ui

import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.PopularAppsCatalog
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.features.AuditRecommendation
import vn.xachandgo.adb.features.OptimizationEngine

/**
 * Pure batch step builders converting presets, Smart Audit recommendations, and snapshots
 * into executable [BatchStep] sequences.
 */
internal object OptimizationStepBuilders {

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
}
