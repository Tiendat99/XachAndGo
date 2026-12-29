package vn.xachandgo.adb.features

import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus

internal class DiagnosticsEngine(
    private val adb: AdbShellGateway
) {
    suspend fun readDeviceDiagnostics(
        knownInspection: AppliedSystemInspection? = null
    ): DeviceDiagnostics {
        if (!adb.isSessionConnected) return DeviceDiagnostics()
        val batteryRes = adb.exec("dumpsys battery")
        val batteryOut = if (batteryRes.isSuccess) batteryRes.output else ""
        val level = Regex("level:\\s*(\\d+)").find(batteryOut)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..100 }
        val tempTenths = Regex("temperature:\\s*(-?\\d+)").find(batteryOut)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val tempC = tempTenths?.div(10.0)

        val dfRes = adb.exec("df -Pk /data")
        val dfTokens = if (dfRes.isSuccess) {
            dfRes.output.lineSequence()
                .drop(1)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
        } else {
            emptyList()
        }
        val totalKb = dfTokens.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
        val availKb = dfTokens.getOrNull(3)?.toLongOrNull()?.takeIf { it >= 0L }
        val totalGb = totalKb?.let { it / (1024.0 * 1024.0) }
        val freeGb = availKb?.let { it / (1024.0 * 1024.0) }

        val memRes = adb.exec("cat /proc/meminfo")
        val memOut = if (memRes.isSuccess) memRes.output else ""
        val memTotalKb = Regex("MemTotal:\\s*(\\d+)").find(memOut)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
        val memAvailKb = Regex("MemAvailable:\\s*(\\d+)").find(memOut)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it >= 0L }

        val (physDpi, ovrDpi) = if (knownInspection?.physicalDensity != null || knownInspection?.currentDensity != null) {
            knownInspection.physicalDensity to knownInspection.currentDensity
        } else {
            val densityRes = adb.exec("wm density")
            if (densityRes.isSuccess) EngineShellHelpers.parseWmDensity(densityRes.output) else (null to null)
        }
        val adbOn = if (knownInspection != null && knownInspection.adbEnabled.isNotBlank()) {
            knownInspection.adbEnabled != "0"
        } else {
            EngineShellHelpers.execSettingOrNull(adb, "settings get global adb_enabled") != "0"
        }
        val devOn = if (knownInspection != null && knownInspection.devOptionsEnabled.isNotBlank()) {
            knownInspection.devOptionsEnabled != "0"
        } else {
            EngineShellHelpers.execSettingOrNull(adb, "settings get global development_settings_enabled") != "0"
        }

        return DeviceDiagnostics(
            batteryLevel = level,
            batteryTempC = tempC,
            freeStorageGb = freeGb,
            totalStorageGb = totalGb,
            freeRamMb = memAvailKb?.div(1024L),
            totalRamMb = memTotalKb?.div(1024L),
            currentDensity = ovrDpi ?: physDpi,
            physicalDensity = physDpi,
            adbEnabled = adbOn,
            devOptionsEnabled = devOn
        )
    }

    fun needsNotificationFix(device: DeviceInfo, driver: OemDriver?): Boolean {
        val gmsSupported = device.hasGms || (driver?.gmsCapable == true)
        if (!gmsSupported) return false
        return driver?.needsNotificationFix ?: (device.romRegion == RomRegion.CN)
    }

    suspend fun inspectAppliedFeatures(
        device: DeviceInfo,
        driver: OemDriver?,
        notificationTargets: List<String>,
        artAlreadyApplied: Boolean = false,
        bankingAlreadyApplied: Boolean = false,
        trimCachesAlreadyApplied: Boolean = false,
        fixedPerfAlreadyApplied: Boolean = false,
        onProgress: ((completed: Int, total: Int, stepLabel: String) -> Unit)? = null
    ): AppliedSystemInspection {
        if (!adb.isSessionConnected) {
            return AppliedSystemInspection(
                featureStatuses = buildOfflineStatuses(device, driver, artAlreadyApplied, bankingAlreadyApplied, trimCachesAlreadyApplied, fixedPerfAlreadyApplied),
                tweakStatuses = buildOfflineTweakStatuses(device, driver)
            )
        }

        val tweaks = driver?.tweaks.orEmpty()
        val totalInspectSteps = 4 + tweaks.count { device.sdkInt >= it.minSdk }
        var doneInspectSteps = 0

        val now = System.currentTimeMillis()
        onProgress?.invoke(doneInspectSteps, totalInspectSteps, "DNS & Animation")
        val dnsMode = EngineShellHelpers.execSettingOrNull(adb, "settings get global private_dns_mode").orEmpty()
        val dnsHost = EngineShellHelpers.execSettingOrNull(adb, "settings get global private_dns_specifier").orEmpty()
        val winScale = EngineShellHelpers.execSettingOrNull(adb, "settings get global window_animation_scale").orEmpty()
        val transScale = EngineShellHelpers.execSettingOrNull(adb, "settings get global transition_animation_scale").orEmpty()
        val animScale = EngineShellHelpers.execSettingOrNull(adb, "settings get global animator_duration_scale").orEmpty()
        doneInspectSteps++

        onProgress?.invoke(doneInspectSteps, totalInspectSteps, "Display & Locale")
        val locales = EngineShellHelpers.execSettingOrNull(adb, "settings get system system_locales").orEmpty()
        val minHz = EngineShellHelpers.execSettingOrNull(adb, "settings get system min_refresh_rate").orEmpty()
        val peakHz = EngineShellHelpers.execSettingOrNull(adb, "settings get system peak_refresh_rate").orEmpty()
        val blurDisabledVal = if (device.sdkInt >= 31) {
            EngineShellHelpers.execSettingOrNull(adb, "settings get global disable_window_blurs").orEmpty()
        } else ""
        val blurProp = if (device.sdkInt >= 31) {
            EngineShellHelpers.execSettingOrNull(adb, "getprop ro.surface_flinger.supports_background_blur").orEmpty()
        } else ""
        val windowBlursSupported = device.sdkInt >= 31 &&
            !blurProp.equals("0", ignoreCase = true) &&
            !blurProp.equals("false", ignoreCase = true)
        val displayRes = adb.exec("dumpsys display")
        val supportedHz = if (displayRes.isSuccess) {
            DeviceAuditScanner.parseSupportedRefreshRates(displayRes.output)
        } else {
            emptyList()
        }
        val densityRes = adb.exec("wm density")
        val (physDensity, ovrDensity) = if (densityRes.isSuccess) {
            EngineShellHelpers.parseWmDensity(densityRes.output)
        } else {
            null to null
        }
        doneInspectSteps++

        onProgress?.invoke(doneInspectSteps, totalInspectSteps, "Power & Network")
        val ramExpand = EngineShellHelpers.execSettingOrNull(adb, "settings get global ram_expand_size").orEmpty()
        val captivePortal = EngineShellHelpers.execSettingOrNull(adb, "settings get global captive_portal_mode").orEmpty()
        val dozeInactive = if (device.sdkInt >= 30) {
            EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle inactive_to").orEmpty()
        } else ""
        val adbEnabled = EngineShellHelpers.execSettingOrNull(adb, "settings get global adb_enabled").orEmpty()
        val adbWifiEnabled = EngineShellHelpers.execSettingOrNull(adb, "settings get global adb_wifi_enabled").orEmpty()
        val devEnabled = EngineShellHelpers.execSettingOrNull(adb, "settings get global development_settings_enabled").orEmpty()
        doneInspectSteps++

        onProgress?.invoke(doneInspectSteps, totalInspectSteps, "Notifications & Whitelist")
        val cleanTargets = notificationTargets.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val needsNotif = needsNotificationFix(device, driver)
        val shouldCheckWhitelist = needsNotif || device.hasGms || driver?.gmsCapable == true
        val whitelisted = if (shouldCheckWhitelist) {
            val whitelistRaw = adb.exec("dumpsys deviceidle whitelist")
            if (whitelistRaw.isSuccess) EngineShellHelpers.parseWhitelistPackages(whitelistRaw.output) else emptySet()
        } else {
            emptySet()
        }
        doneInspectSteps++

        val notifStatus = when {
            !device.hasGms && (driver == null || !driver.gmsCapable) -> FeatureStatus(
                phase = ApplyPhase.UNAVAILABLE,
                detail = "no_gms",
                verifiedFromDevice = true,
                updatedAtMs = now
            )
            !needsNotif -> FeatureStatus(
                phase = ApplyPhase.UNAVAILABLE,
                detail = "not_needed",
                verifiedFromDevice = true,
                updatedAtMs = now
            )
            cleanTargets.isNotEmpty() && cleanTargets.all { it in whitelisted } -> FeatureStatus(
                phase = ApplyPhase.APPLIED,
                detail = "${cleanTargets.size}/${cleanTargets.size}",
                verifiedFromDevice = true,
                updatedAtMs = now
            )
            else -> {
                val matched = cleanTargets.count { it in whitelisted }
                FeatureStatus(
                    phase = ApplyPhase.NOT_APPLIED,
                    detail = if (matched > 0) "$matched/${cleanTargets.size}" else "",
                    verifiedFromDevice = true,
                    updatedAtMs = now
                )
            }
        }

        val dnsStatus = if (dnsMode.equals("hostname", ignoreCase = true) && dnsHost.isNotBlank()) {
            FeatureStatus(
                phase = ApplyPhase.APPLIED,
                detail = dnsHost,
                verifiedFromDevice = true,
                updatedAtMs = now
            )
        } else {
            FeatureStatus(
                phase = ApplyPhase.NOT_APPLIED,
                detail = dnsMode,
                verifiedFromDevice = true,
                updatedAtMs = now
            )
        }

        val scaleNums = listOf(winScale, transScale, animScale).mapNotNull { it.toDoubleOrNull() }
        val formattedScale = scaleNums.firstOrNull()?.let { num ->
            val formatted = if (num % 1.0 == 0.0) "${num.toInt()}.0" else num.toBigDecimal().stripTrailingZeros().toPlainString()
            "${formatted}x"
        }.orEmpty()
        val animStatus = if (scaleNums.size == 3 && scaleNums.all { it <= 0.5 }) {
            FeatureStatus(
                phase = ApplyPhase.APPLIED,
                detail = formattedScale.ifBlank { "${winScale}x" },
                verifiedFromDevice = true,
                updatedAtMs = now
            )
        } else {
            FeatureStatus(
                phase = ApplyPhase.NOT_APPLIED,
                detail = formattedScale.ifBlank { if (winScale.isNotBlank()) "${winScale}x" else "" },
                verifiedFromDevice = true,
                updatedAtMs = now
            )
        }

        val localeStatus = when {
            EngineShellHelpers.VI_LOCALE_REGEX.containsMatchIn(locales) -> FeatureStatus(
                phase = ApplyPhase.APPLIED,
                detail = locales,
                verifiedFromDevice = true,
                updatedAtMs = now
            )
            driver == null || !driver.supportsLocaleForce -> FeatureStatus(
                phase = ApplyPhase.UNAVAILABLE,
                detail = locales,
                verifiedFromDevice = true,
                updatedAtMs = now
            )
            else -> FeatureStatus(
                phase = ApplyPhase.NOT_APPLIED,
                detail = locales,
                verifiedFromDevice = true,
                updatedAtMs = now
            )
        }

        val artStatus = if (artAlreadyApplied) {
            FeatureStatus(phase = ApplyPhase.APPLIED, verifiedFromDevice = false, updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, verifiedFromDevice = false, updatedAtMs = now)
        }

        val isBankingVerifiedApplied = adbEnabled == "0" && adbWifiEnabled != "1" && devEnabled != "1"
        val bankingStatus = if (isBankingVerifiedApplied || bankingAlreadyApplied) {
            FeatureStatus(phase = ApplyPhase.APPLIED, verifiedFromDevice = isBankingVerifiedApplied, updatedAtMs = now)
        } else {
            FeatureStatus(
                phase = ApplyPhase.NOT_APPLIED,
                verifiedFromDevice = adbEnabled.isNotBlank() || adbWifiEnabled.isNotBlank() || devEnabled.isNotBlank(),
                updatedAtMs = now
            )
        }

        val peakHzNum = peakHz.toDoubleOrNull()
        val maxSupportedHz = supportedHz.maxOrNull()
        val cleanHz = peakHzNum?.let { "${it.toInt()}Hz" }.orEmpty()
        val isRefreshApplied = peakHzNum != null && peakHzNum >= 90.0 && if (maxSupportedHz != null) {
            peakHzNum >= (maxSupportedHz - 1.0)
        } else {
            true
        }
        val refreshStatus = if (isRefreshApplied) {
            FeatureStatus(phase = ApplyPhase.APPLIED, detail = cleanHz, verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, detail = cleanHz, verifiedFromDevice = true, updatedAtMs = now)
        }

        val blursStatus = when {
            device.sdkInt < 31 -> FeatureStatus(phase = ApplyPhase.UNAVAILABLE, detail = "SDK 31+", verifiedFromDevice = true, updatedAtMs = now)
            blurDisabledVal == "1" -> FeatureStatus(phase = ApplyPhase.APPLIED, detail = "Tắt mờ", verifiedFromDevice = true, updatedAtMs = now)
            else -> FeatureStatus(phase = ApplyPhase.NOT_APPLIED, verifiedFromDevice = true, updatedAtMs = now)
        }

        val trimStatus = if (trimCachesAlreadyApplied) {
            FeatureStatus(phase = ApplyPhase.APPLIED, verifiedFromDevice = false, updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, verifiedFromDevice = false, updatedAtMs = now)
        }

        val dozeStatus = when {
            device.sdkInt < 30 -> FeatureStatus(phase = ApplyPhase.UNAVAILABLE, detail = "SDK 30+", verifiedFromDevice = true, updatedAtMs = now)
            dozeInactive == "300000" -> FeatureStatus(phase = ApplyPhase.APPLIED, detail = "5m Doze", verifiedFromDevice = true, updatedAtMs = now)
            else -> FeatureStatus(phase = ApplyPhase.NOT_APPLIED, verifiedFromDevice = true, updatedAtMs = now)
        }

        val fixedPerfStatus = when {
            device.sdkInt < 30 -> FeatureStatus(phase = ApplyPhase.UNAVAILABLE, detail = "SDK 30+", verifiedFromDevice = true, updatedAtMs = now)
            fixedPerfAlreadyApplied -> FeatureStatus(phase = ApplyPhase.APPLIED, verifiedFromDevice = false, updatedAtMs = now)
            else -> FeatureStatus(phase = ApplyPhase.NOT_APPLIED, verifiedFromDevice = false, updatedAtMs = now)
        }

        val densityStatus = if (ovrDensity != null) {
            FeatureStatus(phase = ApplyPhase.APPLIED, detail = "${ovrDensity}dpi", verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, detail = physDensity?.let { "${it}dpi" }.orEmpty(), verifiedFromDevice = true, updatedAtMs = now)
        }

        val ramPlusStatus = when {
            ramExpand.isBlank() -> FeatureStatus(phase = ApplyPhase.UNAVAILABLE, verifiedFromDevice = true, updatedAtMs = now)
            ramExpand == "0" -> FeatureStatus(phase = ApplyPhase.APPLIED, detail = "0 MB", verifiedFromDevice = true, updatedAtMs = now)
            else -> FeatureStatus(phase = ApplyPhase.NOT_APPLIED, detail = ramExpand, verifiedFromDevice = true, updatedAtMs = now)
        }

        val captiveStatus = if (captivePortal == "0") {
            FeatureStatus(phase = ApplyPhase.APPLIED, detail = "0", verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, detail = captivePortal, verifiedFromDevice = true, updatedAtMs = now)
        }

        val map = mapOf(
            FeatureId.NOTIFICATIONS to notifStatus,
            FeatureId.PRIVATE_DNS to dnsStatus,
            FeatureId.ANIMATION_SCALE to animStatus,
            FeatureId.FORCE_LOCALE_VI to localeStatus,
            FeatureId.ART_DEXOPT to artStatus,
            FeatureId.BANKING_HIDE_ADB to bankingStatus,
            FeatureId.REFRESH_RATE to refreshStatus,
            FeatureId.DISABLE_WINDOW_BLURS to blursStatus,
            FeatureId.TRIM_CACHES to trimStatus,
            FeatureId.AGGRESSIVE_DOZE to dozeStatus,
            FeatureId.FIXED_PERFORMANCE to fixedPerfStatus,
            FeatureId.DISPLAY_DENSITY to densityStatus,
            FeatureId.RAM_PLUS_OFF to ramPlusStatus,
            FeatureId.CAPTIVE_PORTAL_OFF to captiveStatus
        )

        val queriedSettings = mutableMapOf<Pair<String, String>, String>()
        val tweakStatuses = buildMap {
            tweaks.forEach { tweak ->
                if (device.sdkInt < tweak.minSdk) {
                    put(
                        tweak.id,
                        FeatureStatus(
                            phase = ApplyPhase.UNAVAILABLE,
                            detail = "SDK ${tweak.minSdk}+",
                            verifiedFromDevice = true,
                            updatedAtMs = now
                        )
                    )
                } else {
                    onProgress?.invoke(doneInspectSteps, totalInspectSteps, tweak.titleVi)
                    val allMatch = tweak.settings.isNotEmpty() && tweak.settings.all { setting ->
                        val key = setting.namespace.trim() to setting.key.trim()
                        if (!SafetyGate.isValidSettingKey(key.first, key.second)) return@all false
                        val live = queriedSettings.getOrPut(key) {
                            EngineShellHelpers.execSettingOrNull(adb, "settings get ${key.first} ${key.second}").orEmpty()
                        }
                        live.equals(setting.value.trim(), ignoreCase = true)
                    }
                    doneInspectSteps++
                    put(
                        tweak.id,
                        FeatureStatus(
                            phase = if (allMatch) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED,
                            detail = if (allMatch) "${tweak.settings.size}/${tweak.settings.size}" else "",
                            verifiedFromDevice = true,
                            updatedAtMs = now
                        )
                    )
                }
            }
        }

        return AppliedSystemInspection(
            privateDnsMode = dnsMode,
            privateDnsHost = dnsHost,
            windowScale = winScale,
            transitionScale = transScale,
            animatorScale = animScale,
            systemLocales = locales,
            minRefreshRate = minHz,
            peakRefreshRate = peakHz,
            supportedRefreshRatesHz = supportedHz,
            windowBlursDisabled = blurDisabledVal == "1",
            windowBlursSupported = windowBlursSupported,
            ramExpandSizeMb = ramExpand,
            ramExpandSupported = ramExpand.isNotBlank(),
            captivePortalMode = captivePortal,
            aggressiveDoze = dozeInactive == "300000",
            currentDensity = ovrDensity ?: physDensity,
            physicalDensity = physDensity,
            whitelistedPackages = whitelisted,
            adbEnabled = adbEnabled,
            devOptionsEnabled = devEnabled,
            featureStatuses = map,
            tweakStatuses = tweakStatuses
        )
    }

    fun buildOfflineStatuses(
        device: DeviceInfo,
        driver: OemDriver?,
        artAlreadyApplied: Boolean = false,
        bankingAlreadyApplied: Boolean = false,
        trimCachesAlreadyApplied: Boolean = false,
        fixedPerfAlreadyApplied: Boolean = false
    ): Map<FeatureId, FeatureStatus> = mapOf(
        FeatureId.NOTIFICATIONS to FeatureStatus(
            phase = if (needsNotificationFix(device, driver)) ApplyPhase.NOT_APPLIED else ApplyPhase.UNAVAILABLE
        ),
        FeatureId.PRIVATE_DNS to FeatureStatus(ApplyPhase.NOT_APPLIED),
        FeatureId.ANIMATION_SCALE to FeatureStatus(ApplyPhase.NOT_APPLIED),
        FeatureId.FORCE_LOCALE_VI to FeatureStatus(
            phase = if (driver?.supportsLocaleForce == true) ApplyPhase.NOT_APPLIED else ApplyPhase.UNAVAILABLE
        ),
        FeatureId.ART_DEXOPT to FeatureStatus(
            phase = if (artAlreadyApplied) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ),
        FeatureId.BANKING_HIDE_ADB to FeatureStatus(
            phase = if (bankingAlreadyApplied) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ),
        FeatureId.REFRESH_RATE to FeatureStatus(ApplyPhase.NOT_APPLIED),
        FeatureId.DISABLE_WINDOW_BLURS to FeatureStatus(
            phase = if (device.sdkInt >= 31) ApplyPhase.NOT_APPLIED else ApplyPhase.UNAVAILABLE
        ),
        FeatureId.TRIM_CACHES to FeatureStatus(
            phase = if (trimCachesAlreadyApplied) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED
        ),
        FeatureId.AGGRESSIVE_DOZE to FeatureStatus(
            phase = if (device.sdkInt >= 30) ApplyPhase.NOT_APPLIED else ApplyPhase.UNAVAILABLE
        ),
        FeatureId.FIXED_PERFORMANCE to FeatureStatus(
            phase = when {
                device.sdkInt < 30 -> ApplyPhase.UNAVAILABLE
                fixedPerfAlreadyApplied -> ApplyPhase.APPLIED
                else -> ApplyPhase.NOT_APPLIED
            }
        ),
        FeatureId.DISPLAY_DENSITY to FeatureStatus(ApplyPhase.NOT_APPLIED),
        FeatureId.RAM_PLUS_OFF to FeatureStatus(ApplyPhase.NOT_APPLIED),
        FeatureId.CAPTIVE_PORTAL_OFF to FeatureStatus(ApplyPhase.NOT_APPLIED)
    )

    fun buildOfflineTweakStatuses(
        device: DeviceInfo,
        driver: OemDriver?
    ): Map<String, FeatureStatus> = buildMap {
        driver?.tweaks.orEmpty().forEach { tweak ->
            put(
                tweak.id,
                FeatureStatus(
                    phase = if (device.sdkInt >= tweak.minSdk) ApplyPhase.NOT_APPLIED else ApplyPhase.UNAVAILABLE
                )
            )
        }
    }
}
