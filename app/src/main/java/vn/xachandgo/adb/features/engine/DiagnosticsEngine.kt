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
    private data class SettingsCache(
        val global: Map<String, String>?,
        val secure: Map<String, String>?,
        val system: Map<String, String>?
    ) {
        fun namespaceMap(ns: String): Map<String, String>? = when (ns) {
            "global" -> global
            "secure" -> secure
            "system" -> system
            else -> null
        }
    }

    private data class SystemSnapshot(
        val settingsCache: SettingsCache,
        val dnsMode: String,
        val dnsHost: String,
        val winScale: String,
        val transScale: String,
        val animScale: String,
        val locales: String,
        val minHz: String,
        val peakHz: String,
        val blurDisabledVal: String,
        val windowBlursSupported: Boolean,
        val supportedHz: List<Int>,
        val physDensity: Int?,
        val ovrDensity: Int?,
        val ramExpand: String,
        val captivePortal: String,
        val dozeLight: String,
        val dozeInactive: String,
        val dozeSensing: String,
        val dozeLocating: String,
        val fixedPerfEnabled: Boolean?,
        val adbEnabledRaw: String?,
        val adbWifiEnabledRaw: String?,
        val devEnabledRaw: String?,
        val whitelisted: Set<String>
    )

    suspend fun readDeviceDiagnostics(
        knownInspection: AppliedSystemInspection? = null
    ): DeviceDiagnostics {
        if (!adb.isSessionConnected) return DeviceDiagnostics()
        val batteryRes = adb.exec("dumpsys battery")
        val batteryOut = if (batteryRes.isSuccess) batteryRes.output else ""
        val level = BATTERY_LEVEL_REGEX.find(batteryOut)?.groupValues?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..100 }
        val tempTenths = BATTERY_TEMP_REGEX.find(batteryOut)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val tempC = tempTenths?.div(10.0)

        val dfRes = adb.exec("df -Pk /data")
        val dfTokens = if (dfRes.isSuccess) {
            dfRes.output.lineSequence()
                .drop(1)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .split(WHITESPACE_REGEX)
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
        val memTotalKb = MEM_TOTAL_REGEX.find(memOut)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
        val memAvailKb = MEM_AVAIL_REGEX.find(memOut)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it >= 0L }

        val (physDpi, ovrDpi) = if (knownInspection?.physicalDensity != null || knownInspection?.currentDensity != null) {
            knownInspection.physicalDensity to knownInspection.currentDensity
        } else {
            val densityRes = adb.exec("wm density")
            if (densityRes.isSuccess) EngineShellHelpers.parseWmDensity(densityRes.output) else (null to null)
        }
        val adbOn = if (knownInspection != null && knownInspection.adbEnabled.isNotBlank()) {
            knownInspection.adbEnabled != "0"
        } else {
            EngineShellHelpers.execSettingOrNull(adb, "settings get global adb_enabled")?.let { it != "0" } ?: true
        }
        val devOn = if (knownInspection != null && knownInspection.devOptionsEnabled.isNotBlank()) {
            knownInspection.devOptionsEnabled != "0"
        } else {
            EngineShellHelpers.execSettingOrNull(adb, "settings get global development_settings_enabled")?.let { it != "0" } ?: true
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
                featureStatuses = buildOfflineStatuses(
                    device,
                    driver,
                    artAlreadyApplied,
                    bankingAlreadyApplied,
                    trimCachesAlreadyApplied,
                    fixedPerfAlreadyApplied
                ),
                tweakStatuses = buildOfflineTweakStatuses(device, driver)
            )
        }

        val tweaks = driver?.tweaks.orEmpty()
        val totalInspectSteps = 4 + tweaks.count { device.sdkInt >= it.minSdk }
        val now = System.currentTimeMillis()
        val (snapshot, afterSnapshotSteps) = fetchSystemSnapshot(
            device = device,
            driver = driver,
            totalInspectSteps = totalInspectSteps,
            onProgress = onProgress
        )

        val featureStatuses = evaluateFeatureStatuses(
            device = device,
            driver = driver,
            notificationTargets = notificationTargets,
            snapshot = snapshot,
            now = now,
            artAlreadyApplied = artAlreadyApplied,
            bankingAlreadyApplied = bankingAlreadyApplied,
            trimCachesAlreadyApplied = trimCachesAlreadyApplied,
            fixedPerfAlreadyApplied = fixedPerfAlreadyApplied
        )
        val tweakStatuses = evaluateTweakStatuses(
            device = device,
            tweaks = tweaks,
            settingsCache = snapshot.settingsCache,
            now = now,
            startStep = afterSnapshotSteps,
            totalSteps = totalInspectSteps,
            onProgress = onProgress
        )
        val dozeApplied = isAggressiveDozeApplied(snapshot)

        return AppliedSystemInspection(
            privateDnsMode = snapshot.dnsMode,
            privateDnsHost = snapshot.dnsHost,
            windowScale = snapshot.winScale,
            transitionScale = snapshot.transScale,
            animatorScale = snapshot.animScale,
            systemLocales = snapshot.locales,
            minRefreshRate = snapshot.minHz,
            peakRefreshRate = snapshot.peakHz,
            supportedRefreshRatesHz = snapshot.supportedHz,
            windowBlursDisabled = snapshot.blurDisabledVal == "1",
            windowBlursSupported = snapshot.windowBlursSupported,
            ramExpandSizeMb = snapshot.ramExpand,
            ramExpandSupported = snapshot.ramExpand.isNotBlank(),
            captivePortalMode = snapshot.captivePortal,
            aggressiveDoze = dozeApplied,
            currentDensity = snapshot.ovrDensity ?: snapshot.physDensity,
            physicalDensity = snapshot.physDensity,
            whitelistedPackages = snapshot.whitelisted,
            adbEnabled = snapshot.adbEnabledRaw.orEmpty(),
            devOptionsEnabled = snapshot.devEnabledRaw.orEmpty(),
            featureStatuses = featureStatuses,
            tweakStatuses = tweakStatuses
        )
    }

    private suspend fun fetchSettingsNamespace(ns: String): Map<String, String>? {
        val res = adb.exec("settings list $ns")
        if (!res.isSuccess || res.output.isBlank()) return null
        val parsed = EngineShellHelpers.parseSettingsList(res.output)
        return parsed.takeIf { it.isNotEmpty() }
    }

    private suspend fun readSetting(cache: SettingsCache, ns: String, key: String): String? {
        val map = cache.namespaceMap(ns)
        if (map != null) {
            return map[key].orEmpty()
        }
        return EngineShellHelpers.execSettingOrNull(adb, "settings get $ns $key")
    }

    private suspend fun fetchSystemSnapshot(
        device: DeviceInfo,
        driver: OemDriver?,
        totalInspectSteps: Int,
        onProgress: ((completed: Int, total: Int, stepLabel: String) -> Unit)?
    ): Pair<SystemSnapshot, Int> {
        var done = 0
        onProgress?.invoke(done, totalInspectSteps, "DNS & Animation")
        // Batch all settings reads into 3 shell calls (falling back to settings get if unavailable).
        val cache = SettingsCache(
            global = fetchSettingsNamespace("global"),
            secure = fetchSettingsNamespace("secure"),
            system = fetchSettingsNamespace("system")
        )
        val dnsMode = readSetting(cache, "global", "private_dns_mode").orEmpty()
        val dnsHost = readSetting(cache, "global", "private_dns_specifier").orEmpty()
        val winScale = readSetting(cache, "global", "window_animation_scale").orEmpty()
        val transScale = readSetting(cache, "global", "transition_animation_scale").orEmpty()
        val animScale = readSetting(cache, "global", "animator_duration_scale").orEmpty()
        done++

        onProgress?.invoke(done, totalInspectSteps, "Display & Locale")
        val locales = readSetting(cache, "system", "system_locales").orEmpty()
        val minHz = readSetting(cache, "system", "min_refresh_rate").orEmpty()
        val peakHz = readSetting(cache, "system", "peak_refresh_rate").orEmpty()
        val blurDisabledVal = if (device.sdkInt >= 31) {
            readSetting(cache, "global", "disable_window_blurs").orEmpty()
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
        done++

        onProgress?.invoke(done, totalInspectSteps, "Power & Network")
        val ramExpand = readSetting(cache, "global", "ram_expand_size").orEmpty()
        val captivePortal = readSetting(cache, "global", "captive_portal_mode").orEmpty()
        val dozeLight = if (device.sdkInt >= 30) {
            EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle light_after_inactive_to").orEmpty()
        } else ""
        val dozeInactive = if (device.sdkInt >= 30) {
            EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle inactive_to").orEmpty()
        } else ""
        val dozeSensing = if (device.sdkInt >= 30) {
            EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle sensing_to").orEmpty()
        } else ""
        val dozeLocating = if (device.sdkInt >= 30) {
            EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle locating_to").orEmpty()
        } else ""
        val fixedPerfEnabled = if (device.sdkInt >= 30) {
            val powerRes = adb.exec("dumpsys power")
            if (powerRes.isSuccess) {
                FIXED_PERF_REGEX.find(powerRes.output)?.groupValues?.getOrNull(1)?.equals("true", ignoreCase = true)
            } else null
        } else null
        val adbEnabledRaw = readSetting(cache, "global", "adb_enabled")
        val adbWifiEnabledRaw = readSetting(cache, "global", "adb_wifi_enabled")
        val devEnabledRaw = readSetting(cache, "global", "development_settings_enabled")
        done++

        onProgress?.invoke(done, totalInspectSteps, "Notifications & Whitelist")
        val needsNotif = needsNotificationFix(device, driver)
        val shouldCheckWhitelist = needsNotif || device.hasGms || driver?.gmsCapable == true
        val whitelisted = if (shouldCheckWhitelist) {
            val whitelistRaw = adb.exec("dumpsys deviceidle whitelist")
            if (whitelistRaw.isSuccess) EngineShellHelpers.parseWhitelistPackages(whitelistRaw.output) else emptySet()
        } else {
            emptySet()
        }
        done++

        return SystemSnapshot(
            settingsCache = cache,
            dnsMode = dnsMode,
            dnsHost = dnsHost,
            winScale = winScale,
            transScale = transScale,
            animScale = animScale,
            locales = locales,
            minHz = minHz,
            peakHz = peakHz,
            blurDisabledVal = blurDisabledVal,
            windowBlursSupported = windowBlursSupported,
            supportedHz = supportedHz,
            physDensity = physDensity,
            ovrDensity = ovrDensity,
            ramExpand = ramExpand,
            captivePortal = captivePortal,
            dozeLight = dozeLight,
            dozeInactive = dozeInactive,
            dozeSensing = dozeSensing,
            dozeLocating = dozeLocating,
            fixedPerfEnabled = fixedPerfEnabled,
            adbEnabledRaw = adbEnabledRaw,
            adbWifiEnabledRaw = adbWifiEnabledRaw,
            devEnabledRaw = devEnabledRaw,
            whitelisted = whitelisted
        ) to done
    }

    private fun isAggressiveDozeApplied(snapshot: SystemSnapshot): Boolean =
        snapshot.dozeLight == "60000" &&
            snapshot.dozeInactive == "300000" &&
            snapshot.dozeSensing == "0" &&
            snapshot.dozeLocating == "0"

    private fun evaluateFeatureStatuses(
        device: DeviceInfo,
        driver: OemDriver?,
        notificationTargets: List<String>,
        snapshot: SystemSnapshot,
        now: Long,
        artAlreadyApplied: Boolean,
        bankingAlreadyApplied: Boolean,
        trimCachesAlreadyApplied: Boolean,
        fixedPerfAlreadyApplied: Boolean
    ): Map<FeatureId, FeatureStatus> {
        val cleanTargets = notificationTargets.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val needsNotif = needsNotificationFix(device, driver)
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
            cleanTargets.isNotEmpty() && cleanTargets.all { it in snapshot.whitelisted } -> FeatureStatus(
                phase = ApplyPhase.APPLIED,
                detail = "${cleanTargets.size}/${cleanTargets.size}",
                verifiedFromDevice = true,
                updatedAtMs = now
            )
            else -> {
                val matched = cleanTargets.count { it in snapshot.whitelisted }
                FeatureStatus(
                    phase = ApplyPhase.NOT_APPLIED,
                    detail = if (matched > 0) "$matched/${cleanTargets.size}" else "",
                    verifiedFromDevice = true,
                    updatedAtMs = now
                )
            }
        }

        val dnsStatus = if (snapshot.dnsMode.equals("hostname", ignoreCase = true) && snapshot.dnsHost.isNotBlank()) {
            FeatureStatus(ApplyPhase.APPLIED, detail = snapshot.dnsHost, verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(ApplyPhase.NOT_APPLIED, detail = snapshot.dnsMode, verifiedFromDevice = true, updatedAtMs = now)
        }

        val scaleNums = listOf(snapshot.winScale, snapshot.transScale, snapshot.animScale).mapNotNull { it.toDoubleOrNull() }
        val formattedScale = scaleNums.firstOrNull()?.let { num ->
            val formatted = if (num % 1.0 == 0.0) "${num.toInt()}.0" else num.toBigDecimal().stripTrailingZeros().toPlainString()
            "${formatted}x"
        }.orEmpty()
        val animStatus = if (scaleNums.size == 3 && scaleNums.all { it <= 0.5 }) {
            FeatureStatus(ApplyPhase.APPLIED, detail = formattedScale.ifBlank { "${snapshot.winScale}x" }, verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(ApplyPhase.NOT_APPLIED, detail = formattedScale.ifBlank { if (snapshot.winScale.isNotBlank()) "${snapshot.winScale}x" else "" }, verifiedFromDevice = true, updatedAtMs = now)
        }

        val localeStatus = when {
            EngineShellHelpers.VI_LOCALE_REGEX.containsMatchIn(snapshot.locales) -> FeatureStatus(
                phase = ApplyPhase.APPLIED, detail = snapshot.locales, verifiedFromDevice = true, updatedAtMs = now
            )
            driver == null || !driver.supportsLocaleForce -> FeatureStatus(
                phase = ApplyPhase.UNAVAILABLE, detail = snapshot.locales, verifiedFromDevice = true, updatedAtMs = now
            )
            else -> FeatureStatus(
                phase = ApplyPhase.NOT_APPLIED, detail = snapshot.locales, verifiedFromDevice = true, updatedAtMs = now
            )
        }

        val artStatus = FeatureStatus(
            phase = if (artAlreadyApplied) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED,
            verifiedFromDevice = false,
            updatedAtMs = now
        )

        val adbOff = snapshot.adbEnabledRaw == "0"
        val wifiOff = snapshot.adbWifiEnabledRaw == "0"
        val devOff = snapshot.devEnabledRaw == "0"
        val isBankingVerifiedApplied = adbOff && wifiOff && devOff
        val anyBankingReadSucceeded = snapshot.adbEnabledRaw != null || snapshot.adbWifiEnabledRaw != null || snapshot.devEnabledRaw != null
        val bankingStatus = if (isBankingVerifiedApplied || bankingAlreadyApplied) {
            FeatureStatus(phase = ApplyPhase.APPLIED, verifiedFromDevice = isBankingVerifiedApplied, updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, verifiedFromDevice = anyBankingReadSucceeded, updatedAtMs = now)
        }

        val peakHzNum = snapshot.peakHz.toDoubleOrNull()
        val maxSupportedHz = snapshot.supportedHz.maxOrNull()
        val cleanHz = peakHzNum?.let { "${it.toInt()}Hz" }.orEmpty()
        val isRefreshApplied = peakHzNum != null && peakHzNum >= 90.0 && if (maxSupportedHz != null) {
            peakHzNum >= (maxSupportedHz - 1.0)
        } else {
            true
        }
        val refreshStatus = FeatureStatus(
            phase = if (isRefreshApplied) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED,
            detail = cleanHz,
            verifiedFromDevice = if (maxSupportedHz == null && isRefreshApplied) false else true,
            updatedAtMs = now
        )

        val blursStatus = when {
            device.sdkInt < 31 -> FeatureStatus(ApplyPhase.UNAVAILABLE, detail = "SDK 31+", verifiedFromDevice = true, updatedAtMs = now)
            snapshot.blurDisabledVal == "1" -> FeatureStatus(ApplyPhase.APPLIED, detail = "Tắt mờ", verifiedFromDevice = true, updatedAtMs = now)
            else -> FeatureStatus(ApplyPhase.NOT_APPLIED, verifiedFromDevice = true, updatedAtMs = now)
        }

        val trimStatus = FeatureStatus(
            phase = if (trimCachesAlreadyApplied) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED,
            verifiedFromDevice = false,
            updatedAtMs = now
        )

        val dozeStatus = when {
            device.sdkInt < 30 -> FeatureStatus(ApplyPhase.UNAVAILABLE, detail = "SDK 30+", verifiedFromDevice = true, updatedAtMs = now)
            isAggressiveDozeApplied(snapshot) -> FeatureStatus(ApplyPhase.APPLIED, detail = "5m Doze", verifiedFromDevice = true, updatedAtMs = now)
            else -> FeatureStatus(ApplyPhase.NOT_APPLIED, verifiedFromDevice = true, updatedAtMs = now)
        }

        val fixedPerfStatus = when {
            device.sdkInt < 30 -> FeatureStatus(ApplyPhase.UNAVAILABLE, detail = "SDK 30+", verifiedFromDevice = true, updatedAtMs = now)
            snapshot.fixedPerfEnabled != null -> FeatureStatus(
                phase = if (snapshot.fixedPerfEnabled) ApplyPhase.APPLIED else ApplyPhase.NOT_APPLIED,
                verifiedFromDevice = true,
                updatedAtMs = now
            )
            fixedPerfAlreadyApplied -> FeatureStatus(ApplyPhase.APPLIED, verifiedFromDevice = false, updatedAtMs = now)
            else -> FeatureStatus(ApplyPhase.NOT_APPLIED, verifiedFromDevice = false, updatedAtMs = now)
        }

        val densityStatus = if (snapshot.ovrDensity != null) {
            FeatureStatus(ApplyPhase.APPLIED, detail = "${snapshot.ovrDensity}dpi", verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(ApplyPhase.NOT_APPLIED, detail = snapshot.physDensity?.let { "${it}dpi" }.orEmpty(), verifiedFromDevice = true, updatedAtMs = now)
        }

        val ramPlusStatus = when {
            snapshot.ramExpand.isBlank() -> FeatureStatus(ApplyPhase.UNAVAILABLE, verifiedFromDevice = true, updatedAtMs = now)
            snapshot.ramExpand == "0" -> FeatureStatus(ApplyPhase.APPLIED, detail = "0 MB", verifiedFromDevice = true, updatedAtMs = now)
            else -> FeatureStatus(ApplyPhase.NOT_APPLIED, detail = snapshot.ramExpand, verifiedFromDevice = true, updatedAtMs = now)
        }

        val captiveStatus = if (snapshot.captivePortal == "0") {
            FeatureStatus(ApplyPhase.APPLIED, detail = "0", verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(ApplyPhase.NOT_APPLIED, detail = snapshot.captivePortal, verifiedFromDevice = true, updatedAtMs = now)
        }

        return mapOf(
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
    }

    private suspend fun evaluateTweakStatuses(
        device: DeviceInfo,
        tweaks: List<vn.xachandgo.adb.core.DriverTweak>,
        settingsCache: SettingsCache,
        now: Long,
        startStep: Int,
        totalSteps: Int,
        onProgress: ((completed: Int, total: Int, stepLabel: String) -> Unit)?
    ): Map<String, FeatureStatus> {
        var done = startStep
        val fallbackCache = mutableMapOf<Pair<String, String>, String>()
        return buildMap {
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
                    onProgress?.invoke(done, totalSteps, tweak.titleVi)
                    val allMatch = tweak.settings.isNotEmpty() && tweak.settings.all { setting ->
                        val ns = setting.namespace.trim()
                        val key = setting.key.trim()
                        if (!SafetyGate.isValidSettingKey(ns, key)) return@all false
                        val pair = ns to key
                        val live = settingsCache.namespaceMap(ns)?.let { it[key].orEmpty() }
                            ?: fallbackCache.getOrPut(pair) {
                                EngineShellHelpers.execSettingOrNull(adb, "settings get $ns $key").orEmpty()
                            }
                        live.equals(setting.value.trim(), ignoreCase = true)
                    }
                    done++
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

    companion object {
        private val BATTERY_LEVEL_REGEX = Regex("level:\\s*(\\d+)")
        private val BATTERY_TEMP_REGEX = Regex("temperature:\\s*(-?\\d+)")
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val MEM_TOTAL_REGEX = Regex("MemTotal:\\s*(\\d+)")
        private val MEM_AVAIL_REGEX = Regex("MemAvailable:\\s*(\\d+)")
        private val FIXED_PERF_REGEX = Regex("mFixedPerformanceModeEnabled\\s*=\\s*(true|false)", RegexOption.IGNORE_CASE)
    }
}
