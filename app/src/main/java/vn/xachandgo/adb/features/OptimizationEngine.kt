package vn.xachandgo.adb.features

import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.RomRegion
import vn.xachandgo.adb.core.SafeActionType
import vn.xachandgo.adb.core.SafetyDecision
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus

data class PackageInventory(
    val allPackages: Set<String> = emptySet(),
    val enabledPackages: Set<String> = emptySet(),
    val disabledPackages: Set<String> = emptySet(),
    val thirdPartyPackages: Set<String> = emptySet()
)

data class DeviceDiagnostics(
    val batteryLevel: Int? = null,
    val batteryTempC: Double? = null,
    val freeStorageGb: Double? = null,
    val totalStorageGb: Double? = null,
    val freeRamMb: Long? = null,
    val totalRamMb: Long? = null,
    val currentDensity: Int? = null,
    val physicalDensity: Int? = null,
    val adbEnabled: Boolean = true,
    val devOptionsEnabled: Boolean = true
)

data class AppliedSystemInspection(
    val privateDnsMode: String = "",
    val privateDnsHost: String = "",
    val windowScale: String = "",
    val transitionScale: String = "",
    val animatorScale: String = "",
    val systemLocales: String = "",
    val minRefreshRate: String = "",
    val peakRefreshRate: String = "",
    val supportedRefreshRatesHz: List<Int> = emptyList(),
    val windowBlursDisabled: Boolean = false,
    val windowBlursSupported: Boolean = true,
    val ramExpandSizeMb: String = "",
    val ramExpandSupported: Boolean = false,
    val captivePortalMode: String = "",
    val aggressiveDoze: Boolean = false,
    val currentDensity: Int? = null,
    val physicalDensity: Int? = null,
    val whitelistedPackages: Set<String> = emptySet(),
    val adbEnabled: String = "",
    val devOptionsEnabled: String = "",
    val featureStatuses: Map<FeatureId, FeatureStatus> = emptyMap(),
    val tweakStatuses: Map<String, FeatureStatus> = emptyMap()
)

/**
 * Executes fail-closed, snapshot-backed optimizations over standalone Wireless ADB.
 */
class OptimizationEngine(
    private val adb: AdbShellGateway,
    private val snapshots: SnapshotManager
) {
    suspend fun queryInstalledPackages(): Set<String> = parsePackageList(adb.exec("pm list packages"))

    suspend fun queryPackageInventory(): PackageInventory {
        val allRes = adb.exec("pm list packages")
        if (!allRes.isSuccess) return PackageInventory()
        val all = parsePackageList(allRes)
        val enabled = parsePackageList(adb.exec("pm list packages -e"))
        val disabled = parsePackageList(adb.exec("pm list packages -d"))
        val thirdParty = parsePackageList(adb.exec("pm list packages -3"))
        return PackageInventory(
            allPackages = all,
            enabledPackages = enabled,
            disabledPackages = disabled,
            thirdPartyPackages = thirdParty
        )
    }

    /**
     * Queries standby buckets / appops for candidate battery-hog packages in one fast batched call
     * so the scanner only flags apps that are genuinely unrestricted on the device.
     */
    suspend fun probeUnrestrictedPackages(candidates: List<String>): Set<String> {
        if (!adb.isSessionConnected || candidates.isEmpty()) return emptySet()
        val valid = candidates.map { it.trim() }.filter { SafetyGate.isValidPackageName(it) }.distinct().take(20)
        if (valid.isEmpty()) return emptySet()
        val script = valid.joinToString("; ") { pkg ->
            "echo \"__PKG__:$pkg=$(am get-standby-bucket $pkg 2>/dev/null)|$(cmd appops get $pkg RUN_ANY_IN_BACKGROUND 2>/dev/null | tr '\\n' ' ')\""
        }
        val res = adb.exec(script)
        if (!res.isSuccess || res.output.isBlank()) return valid.toSet()
        val unrestricted = linkedSetOf<String>()
        var parsedAny = false
        res.output.lineSequence().forEach { line ->
            val clean = line.trim()
            if (!clean.startsWith("__PKG__:")) return@forEach
            val body = clean.removePrefix("__PKG__:")
            val pkg = body.substringBefore("=").trim()
            val payload = body.substringAfter("=", "")
            val standbyPart = payload.substringBefore("|").trim().lowercase()
            val appOpsPart = payload.substringAfter("|", "").trim().lowercase()
            if (pkg.isNotBlank()) {
                parsedAny = true
                val bucketRestricted = Regex("\\b(restricted|rare|40|45)\\b").containsMatchIn(standbyPart)
                val appOpsRestricted = Regex("\\b(ignore|deny)\\b").containsMatchIn(appOpsPart)
                if (!bucketRestricted && !appOpsRestricted) {
                    unrestricted += pkg
                }
            }
        }
        return if (parsedAny) unrestricted else valid.toSet()
    }

    suspend fun readDeviceDiagnostics(
        knownInspection: AppliedSystemInspection? = null
    ): DeviceDiagnostics {
        if (!adb.isSessionConnected) return DeviceDiagnostics()
        val batteryOut = adb.exec("dumpsys battery").output
        val level = Regex("level:\\s*(\\d+)").find(batteryOut)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val tempTenths = Regex("temperature:\\s*(\\d+)").find(batteryOut)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val tempC = tempTenths?.div(10.0)

        val dfOut = adb.exec("df -k /data").output
        val dfTokens = dfOut.lineSequence()
            .drop(1)
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            ?.split(Regex("\\s+"))
            .orEmpty()
        val totalKb = dfTokens.getOrNull(1)?.toLongOrNull()
        val availKb = dfTokens.getOrNull(3)?.toLongOrNull()
        val totalGb = totalKb?.let { it / (1024.0 * 1024.0) }
        val freeGb = availKb?.let { it / (1024.0 * 1024.0) }

        val memOut = adb.exec("cat /proc/meminfo").output
        val memTotalKb = Regex("MemTotal:\\s*(\\d+)").find(memOut)?.groupValues?.getOrNull(1)?.toLongOrNull()
        val memAvailKb = Regex("MemAvailable:\\s*(\\d+)").find(memOut)?.groupValues?.getOrNull(1)?.toLongOrNull()

        val (physDpi, ovrDpi) = if (knownInspection?.physicalDensity != null || knownInspection?.currentDensity != null) {
            knownInspection.physicalDensity to knownInspection.currentDensity
        } else {
            parseWmDensity(adb.exec("wm density").output)
        }
        val adbOn = if (knownInspection != null && knownInspection.adbEnabled.isNotBlank()) {
            knownInspection.adbEnabled != "0"
        } else {
            normalizeSettingValue(adb.exec("settings get global adb_enabled").output) != "0"
        }
        val devOn = if (knownInspection != null && knownInspection.devOptionsEnabled.isNotBlank()) {
            knownInspection.devOptionsEnabled != "0"
        } else {
            normalizeSettingValue(adb.exec("settings get global development_settings_enabled").output) != "0"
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
        val dnsMode = normalizeSettingValue(adb.exec("settings get global private_dns_mode").output)
        val dnsHost = normalizeSettingValue(adb.exec("settings get global private_dns_specifier").output)
        val winScale = normalizeSettingValue(adb.exec("settings get global window_animation_scale").output)
        val transScale = normalizeSettingValue(adb.exec("settings get global transition_animation_scale").output)
        val animScale = normalizeSettingValue(adb.exec("settings get global animator_duration_scale").output)
        doneInspectSteps++

        onProgress?.invoke(doneInspectSteps, totalInspectSteps, "Display & Locale")
        val locales = normalizeSettingValue(adb.exec("settings get system system_locales").output)
        val minHz = normalizeSettingValue(adb.exec("settings get system min_refresh_rate").output)
        val peakHz = normalizeSettingValue(adb.exec("settings get system peak_refresh_rate").output)
        val blurDisabledVal = if (device.sdkInt >= 31) {
            normalizeSettingValue(adb.exec("settings get global disable_window_blurs").output)
        } else ""
        val blurProp = if (device.sdkInt >= 31) {
            normalizeSettingValue(adb.exec("getprop ro.surface_flinger.supports_background_blur").output)
        } else ""
        val windowBlursSupported = device.sdkInt >= 31 &&
            !blurProp.equals("0", ignoreCase = true) &&
            !blurProp.equals("false", ignoreCase = true)
        val supportedHz = DeviceAuditScanner.parseSupportedRefreshRates(adb.exec("dumpsys display").output)
        val (physDensity, ovrDensity) = parseWmDensity(adb.exec("wm density").output)
        doneInspectSteps++

        onProgress?.invoke(doneInspectSteps, totalInspectSteps, "Power & Network")
        val ramExpand = normalizeSettingValue(adb.exec("settings get global ram_expand_size").output)
        val captivePortal = normalizeSettingValue(adb.exec("settings get global captive_portal_mode").output)
        val dozeInactive = if (device.sdkInt >= 30) {
            normalizeSettingValue(adb.exec("cmd device_config get device_idle inactive_to").output)
        } else ""
        val adbEnabled = normalizeSettingValue(adb.exec("settings get global adb_enabled").output)
        val devEnabled = normalizeSettingValue(adb.exec("settings get global development_settings_enabled").output)
        doneInspectSteps++

        onProgress?.invoke(doneInspectSteps, totalInspectSteps, "Notifications & Whitelist")
        val cleanTargets = notificationTargets.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val needsNotif = needsNotificationFix(device, driver)
        val shouldCheckWhitelist = needsNotif || device.hasGms || driver?.gmsCapable == true
        val whitelisted = if (shouldCheckWhitelist) {
            val whitelistRaw = adb.exec("dumpsys deviceidle whitelist")
            if (whitelistRaw.isSuccess) parseWhitelistPackages(whitelistRaw.output) else emptySet()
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
            locales.contains("vi", ignoreCase = true) -> FeatureStatus(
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

        val bankingStatus = if (adbEnabled == "0" || bankingAlreadyApplied) {
            FeatureStatus(phase = ApplyPhase.APPLIED, verifiedFromDevice = adbEnabled == "0", updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, verifiedFromDevice = adbEnabled.isNotBlank(), updatedAtMs = now)
        }

        val refreshStatus = if (peakHz.isNotBlank() && peakHz != "0" && peakHz != "0.0") {
            val cleanHz = peakHz.substringBefore(".") + "Hz"
            FeatureStatus(phase = ApplyPhase.APPLIED, detail = cleanHz, verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, verifiedFromDevice = true, updatedAtMs = now)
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

        val ramPlusStatus = if (ramExpand == "0") {
            FeatureStatus(phase = ApplyPhase.APPLIED, detail = "0 MB", verifiedFromDevice = true, updatedAtMs = now)
        } else {
            FeatureStatus(phase = ApplyPhase.NOT_APPLIED, detail = ramExpand, verifiedFromDevice = true, updatedAtMs = now)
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
                            normalizeSettingValue(adb.exec("settings get ${key.first} ${key.second}").output)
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

    suspend fun fixGmsNotifications(
        device: DeviceInfo,
        driver: OemDriver?,
        packages: List<String>
    ): ShellResult {
        val cleanPackages = packages.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (cleanPackages.isEmpty()) {
            return ShellResult(-1, "", "Danh sách gói app trống.")
        }
        for (pkg in cleanPackages) {
            when (val check = SafetyGate.evaluate(
                SafeActionType.FIX_GMS_NOTIFICATION,
                device,
                driver,
                adb.isSessionConnected,
                targetPackage = pkg
            )) {
                is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
                SafetyDecision.Allowed -> Unit
            }
        }
        val cmds = cleanPackages.flatMap { pkg ->
            listOf(
                "dumpsys deviceidle whitelist +$pkg",
                "cmd appops set $pkg RUN_IN_BACKGROUND allow",
                "cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow",
                "cmd appops set $pkg WAKE_LOCK allow",
                "am set-standby-bucket $pkg active"
            )
        }
        return normalizeShellFailure(adb.execBatch(cmds))
    }

    suspend fun disableBloatwareSafe(
        device: DeviceInfo,
        driver: OemDriver?,
        entry: BloatwareEntry
    ): ShellResult {
        when (val check = SafetyGate.evaluate(
            SafeActionType.DEBLOAT_PACKAGE,
            device,
            driver,
            adb.isSessionConnected,
            targetPackage = entry.pkg,
            removalTier = entry.removal
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }

        val cleanPkg = entry.pkg.trim()
        val snapDisable = SnapshotEntry(
            id = "disable_$cleanPkg",
            type = "package_disable",
            target = cleanPkg,
            previousValue = "enabled",
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snapDisable)) {
            return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác. Đã hủy thao tác để đảm bảo an toàn.")
        }
        val disableRes = normalizeShellFailure(adb.exec("pm disable-user --user 0 $cleanPkg"))
        if (disableRes.isSuccess) {
            return disableRes
        }
        snapshots.remove(snapDisable)

        // Fallback 1 (Issue #1 fix): Many OEM ROMs (OriginOS, ColorOS, MagicOS) throw SecurityException
        // on `pm disable-user` without root, while allowing reversible `pm uninstall -k --user 0`.
        if (isDisableOrFreezeDenied(disableRes)) {
            val snapUninstall = SnapshotEntry(
                id = "uninstall_u0_$cleanPkg",
                type = "package_uninstall_user0",
                target = cleanPkg,
                previousValue = "installed",
                timestamp = System.currentTimeMillis()
            )
            if (!snapshots.record(snapUninstall)) {
                return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác. Đã hủy thao tác để đảm bảo an toàn.")
            }
            val uninstallRes = normalizeShellFailure(adb.exec("pm uninstall -k --user 0 $cleanPkg"))
            if (uninstallRes.isSuccess) {
                return uninstallRes
            }
            snapshots.remove(snapUninstall)

            // Fallback 2: If OEM hard-locks user-0 uninstall too, suspend the package non-destructively.
            val snapSuspend = SnapshotEntry(
                id = "suspend_$cleanPkg",
                type = "package_suspend",
                target = cleanPkg,
                previousValue = "unsuspended",
                timestamp = System.currentTimeMillis()
            )
            if (snapshots.record(snapSuspend)) {
                val suspendRes = normalizeShellFailure(adb.exec("pm suspend --user 0 $cleanPkg"))
                if (suspendRes.isSuccess) {
                    return suspendRes
                }
                snapshots.remove(snapSuspend)
            }
        }
        return disableRes
    }

    /**
     * AppFreezer: suspends a package (keeps app installed/data intact, blocks background wakeups).
     */
    suspend fun suspendPackageSafe(
        device: DeviceInfo,
        driver: OemDriver?,
        pkg: String
    ): ShellResult {
        when (val check = SafetyGate.evaluate(
            SafeActionType.FREEZE_SUSPEND,
            device,
            driver,
            adb.isSessionConnected,
            targetPackage = pkg
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }

        val cleanPkg = pkg.trim()
        val snap = SnapshotEntry(
            id = "suspend_$cleanPkg",
            type = "package_suspend",
            target = cleanPkg,
            previousValue = "unsuspended",
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) {
            return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác. Đã hủy đóng băng để đảm bảo an toàn.")
        }
        val res = normalizeShellFailure(adb.exec("pm suspend --user 0 $cleanPkg"))
        if (!res.isSuccess) {
            snapshots.remove(snap)
        }
        return res
    }

    suspend fun setPrivateDns(device: DeviceInfo, driver: OemDriver?, hostname: String): ShellResult {
        val cleanHost = hostname.trim()
        when (val check = SafetyGate.evaluate(
            SafeActionType.PRIVATE_DNS,
            device,
            driver,
            adb.isSessionConnected,
            targetValue = cleanHost
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        val prevMode = normalizeSettingValue(adb.exec("settings get global private_dns_mode").output)
            .ifBlank { "opportunistic" }
        val prevHost = normalizeSettingValue(adb.exec("settings get global private_dns_specifier").output)
        val snap = SnapshotEntry(
            id = "private_dns",
            type = "setting_global",
            target = "private_dns",
            previousValue = "$prevMode|$prevHost",
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) return ShellResult(-1, "", "Lưu Snapshot thất bại.")

        val res = if (cleanHost.isBlank()) {
            normalizeShellFailure(adb.exec("settings put global private_dns_mode opportunistic"))
        } else {
            normalizeShellFailure(
                adb.execBatch(
                    listOf(
                        "settings put global private_dns_mode hostname",
                        "settings put global private_dns_specifier $cleanHost"
                    )
                )
            )
        }
        if (!res.isSuccess) {
            snapshots.remove(snap)
        }
        return res
    }

    suspend fun setAnimationScale(device: DeviceInfo, driver: OemDriver?, scale: String): ShellResult {
        val cleanScale = scale.trim()
        when (val check = SafetyGate.evaluate(
            SafeActionType.ANIMATION_SCALE,
            device,
            driver,
            adb.isSessionConnected,
            targetValue = cleanScale
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        val prevWin = normalizeSettingValue(adb.exec("settings get global window_animation_scale").output).ifBlank { "1.0" }
        val prevTrans = normalizeSettingValue(adb.exec("settings get global transition_animation_scale").output).ifBlank { prevWin }
        val prevAnim = normalizeSettingValue(adb.exec("settings get global animator_duration_scale").output).ifBlank { prevWin }
        val snap = SnapshotEntry(
            id = "anim_scale",
            type = "setting_global",
            target = "animation_scale",
            previousValue = "$prevWin|$prevTrans|$prevAnim",
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) {
            return ShellResult(-1, "", "Lưu Snapshot thất bại.")
        }
        val res = normalizeShellFailure(
            adb.execBatch(
                listOf(
                    "settings put global window_animation_scale $cleanScale",
                    "settings put global transition_animation_scale $cleanScale",
                    "settings put global animator_duration_scale $cleanScale"
                )
            )
        )
        if (!res.isSuccess) {
            snapshots.remove(snap)
        }
        return res
    }

    suspend fun forceLocaleVi(device: DeviceInfo, driver: OemDriver?): ShellResult {
        when (val check = SafetyGate.evaluate(SafeActionType.FORCE_LOCALE_VI, device, driver, adb.isSessionConnected)) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        val prev = normalizeSettingValue(adb.exec("settings get system system_locales").output)
        val snap = SnapshotEntry(
            id = "locale_vi",
            type = "setting_system",
            target = "system_locales",
            previousValue = prev,
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) {
            return ShellResult(-1, "", "Lưu Snapshot thất bại.")
        }
        val res = normalizeShellFailure(adb.exec("settings put system system_locales vi-VN"))
        if (!res.isSuccess) {
            snapshots.remove(snap)
        }
        return res
    }

    suspend fun applyDriverTweak(
        device: DeviceInfo,
        driver: OemDriver?,
        tweak: DriverTweak
    ): ShellResult {
        when (val check = SafetyGate.evaluate(
            action = SafeActionType.APPLY_DRIVER_TWEAK,
            device = device,
            driver = driver,
            isAdbConnected = adb.isSessionConnected,
            tweak = tweak
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        return persistAndRunTweakSettings(tweak)
    }

    private suspend fun persistAndRunTweakSettings(tweak: DriverTweak): ShellResult {
        val previousEncoded = tweak.settings.map { s ->
            val ns = s.namespace.trim()
            val key = s.key.trim()
            val rawPrev = normalizeSettingValue(adb.exec("settings get $ns $key").output)
                .replace(";", ",")
                .replace("|", "/")
            val safePrev = if (rawPrev.isNotBlank() && SafetyGate.isValidRollbackSettingValue(rawPrev)) rawPrev else ""
            "$ns|$key|$safePrev"
        }.joinToString(";;")

        val snap = SnapshotEntry(
            id = "tweak_${tweak.id}",
            type = "tweak_settings",
            target = tweak.id,
            previousValue = previousEncoded,
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) {
            return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác. Đã hủy thao tác để đảm bảo an toàn.")
        }

        val cmds = tweak.settings.map { s ->
            "settings put ${s.namespace.trim()} ${s.key.trim()} ${s.value.trim()}"
        }
        val res = normalizeShellFailure(adb.execBatch(cmds))
        if (!res.isSuccess) {
            snapshots.remove(snap)
        }
        return res
    }

    suspend fun runArtDexopt(device: DeviceInfo, driver: OemDriver?): ShellResult {
        when (val check = SafetyGate.evaluate(SafeActionType.ART_DEXOPT, device, driver, adb.isSessionConnected)) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        return normalizeShellFailure(adb.exec("cmd package bg-dexopt-job"))
    }

    suspend fun hideAdbForBanking(device: DeviceInfo, driver: OemDriver?): ShellResult {
        when (val check = SafetyGate.evaluate(SafeActionType.BANKING_HIDE_ADB, device, driver, adb.isSessionConnected)) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        val res = normalizeShellFailure(
            adb.execBatch(
                listOf(
                    "settings put global development_settings_enabled 0",
                    "settings put global adb_enabled 0"
                )
            )
        )
        if (res.isSuccess) {
            adb.disconnectSession()
        }
        return res
    }

    suspend fun setWindowBlursDisabled(device: DeviceInfo, driver: OemDriver?, disable: Boolean): ShellResult {
        val targetVal = if (disable) "1" else "0"
        val tweak = DriverTweak(
            id = "disable_window_blurs",
            category = "display",
            titleVi = "Tắt làm mờ cửa sổ GPU",
            titleEn = "Disable GPU Window Blurs",
            descVi = "",
            descEn = "",
            minSdk = 31,
            settings = listOf(
                vn.xachandgo.adb.core.DriverTweakSetting("global", "disable_window_blurs", targetVal)
            )
        )
        return applySystemSettingTweak(device, driver, tweak)
    }

    suspend fun setRamExpandSize(device: DeviceInfo, driver: OemDriver?, sizeMb: String): ShellResult {
        val clean = sizeMb.trim()
        val tweak = DriverTweak(
            id = "ram_plus_off",
            category = "battery",
            titleVi = "Điều chỉnh RAM ảo",
            titleEn = "Virtual RAM",
            descVi = "",
            descEn = "",
            minSdk = 29,
            settings = listOf(
                vn.xachandgo.adb.core.DriverTweakSetting("global", "ram_expand_size", clean)
            )
        )
        return applySystemSettingTweak(device, driver, tweak)
    }

    suspend fun setCaptivePortalMode(device: DeviceInfo, driver: OemDriver?, mode: String): ShellResult {
        val clean = mode.trim()
        val tweak = DriverTweak(
            id = "captive_portal_off",
            category = "system",
            titleVi = "Kiểm tra cổng Wi-Fi",
            titleEn = "Captive Portal",
            descVi = "",
            descEn = "",
            minSdk = 29,
            settings = listOf(
                vn.xachandgo.adb.core.DriverTweakSetting("global", "captive_portal_mode", clean)
            )
        )
        return applySystemSettingTweak(device, driver, tweak)
    }

    private suspend fun applySystemSettingTweak(
        device: DeviceInfo,
        driver: OemDriver?,
        tweak: DriverTweak
    ): ShellResult {
        when (val check = SafetyGate.evaluate(
            action = SafeActionType.SYSTEM_SETTING_TWEAK,
            device = device,
            driver = driver,
            isAdbConnected = adb.isSessionConnected,
            tweak = tweak
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        return persistAndRunTweakSettings(tweak)
    }

    suspend fun setRefreshRate(device: DeviceInfo, driver: OemDriver?, minHz: String, peakHz: String): ShellResult {
        val cleanMin = minHz.trim()
        val cleanPeak = peakHz.trim()
        when (val check = SafetyGate.evaluate(
            SafeActionType.REFRESH_RATE,
            device,
            driver,
            adb.isSessionConnected,
            targetValue = "$cleanMin|$cleanPeak"
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }

        val prevMin = normalizeSettingValue(adb.exec("settings get system min_refresh_rate").output)
        val prevPeak = normalizeSettingValue(adb.exec("settings get system peak_refresh_rate").output)
        val snap = SnapshotEntry(
            id = "refresh_rate",
            type = "setting_refresh_rate",
            target = "refresh_rate",
            previousValue = "$prevMin|$prevPeak",
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) {
            return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác.")
        }

        val isReset = cleanMin.isEmpty() ||
            cleanMin.equals("default", ignoreCase = true) ||
            cleanPeak.equals("default", ignoreCase = true) ||
            cleanMin == "0" ||
            cleanMin == "0.0" ||
            cleanPeak == "0" ||
            cleanPeak == "0.0"
        val cmds = if (isReset) {
            listOf(
                "settings delete system min_refresh_rate",
                "settings delete system peak_refresh_rate"
            )
        } else {
            listOf(
                "settings put system min_refresh_rate $cleanMin",
                "settings put system peak_refresh_rate $cleanPeak"
            )
        }
        val res = normalizeShellFailure(adb.execBatch(cmds))
        if (!res.isSuccess) snapshots.remove(snap)
        return res
    }

    suspend fun setDisplayDensity(device: DeviceInfo, driver: OemDriver?, density: String): ShellResult {
        val clean = density.trim().lowercase()
        when (val check = SafetyGate.evaluate(
            SafeActionType.DISPLAY_DENSITY,
            device,
            driver,
            adb.isSessionConnected,
            targetValue = clean
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        val (_, ovrDensity) = parseWmDensity(adb.exec("wm density").output)
        val snap = SnapshotEntry(
            id = "wm_density",
            type = "wm_density",
            target = "display_density",
            previousValue = ovrDensity?.toString() ?: "reset",
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) {
            return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác.")
        }
        val cmd = if (clean == "reset") "wm density reset" else "wm density $clean"
        val res = normalizeShellFailure(adb.exec(cmd))
        if (!res.isSuccess) snapshots.remove(snap)
        return res
    }

    suspend fun setFixedPerformanceMode(device: DeviceInfo, driver: OemDriver?, enabled: Boolean): ShellResult {
        val v = if (enabled) "true" else "false"
        when (val check = SafetyGate.evaluate(
            SafeActionType.FIXED_PERFORMANCE_MODE,
            device,
            driver,
            adb.isSessionConnected,
            targetValue = v
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        if (enabled) {
            val snap = SnapshotEntry(
                id = "power_fixed_perf",
                type = "power_fixed_perf",
                target = "fixed_performance_mode",
                previousValue = "false",
                timestamp = System.currentTimeMillis()
            )
            if (!snapshots.record(snap)) {
                return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác.")
            }
            val res = normalizeShellFailure(adb.exec("cmd power set-fixed-performance-mode-enabled true"))
            if (!res.isSuccess) snapshots.remove(snap)
            return res
        }
        return normalizeShellFailure(adb.exec("cmd power set-fixed-performance-mode-enabled false"))
    }

    suspend fun trimAllAppCaches(device: DeviceInfo, driver: OemDriver?): ShellResult {
        when (val check = SafetyGate.evaluate(SafeActionType.TRIM_CACHES, device, driver, adb.isSessionConnected)) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        return normalizeShellFailure(adb.exec("pm trim-caches 999999999999"))
    }

    suspend fun setAppStandbyRestriction(
        device: DeviceInfo,
        driver: OemDriver?,
        pkg: String,
        restricted: Boolean
    ): ShellResult {
        val cleanPkg = pkg.trim()
        val bucket = if (restricted) "restricted" else "active"
        when (val check = SafetyGate.evaluate(
            SafeActionType.APP_STANDBY_BUCKET,
            device,
            driver,
            adb.isSessionConnected,
            targetPackage = cleanPkg,
            targetValue = bucket
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        val appOpsMode = if (restricted) "ignore" else "allow"
        if (restricted) {
            val snap = SnapshotEntry(
                id = "standby_$cleanPkg",
                type = "app_standby",
                target = cleanPkg,
                previousValue = "active",
                timestamp = System.currentTimeMillis()
            )
            if (!snapshots.record(snap)) {
                return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác.")
            }
            val res = normalizeShellFailure(
                adb.execBatch(
                    listOf(
                        "am set-standby-bucket $cleanPkg restricted",
                        "cmd appops set $cleanPkg RUN_ANY_IN_BACKGROUND ignore"
                    )
                )
            )
            if (!res.isSuccess) snapshots.remove(snap)
            return res
        }
        return normalizeShellFailure(
            adb.execBatch(
                listOf(
                    "am set-standby-bucket $cleanPkg $bucket",
                    "cmd appops set $cleanPkg RUN_ANY_IN_BACKGROUND $appOpsMode"
                )
            )
        )
    }

    suspend fun setAggressiveDoze(device: DeviceInfo, driver: OemDriver?, enable: Boolean): ShellResult {
        val mode = if (enable) "aggressive" else "default"
        when (val check = SafetyGate.evaluate(
            SafeActionType.DEVICE_CONFIG_DOZE,
            device,
            driver,
            adb.isSessionConnected,
            targetValue = mode
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        if (enable) {
            val prevLight = normalizeSettingValue(adb.exec("cmd device_config get device_idle light_after_inactive_to").output)
            val prevInactive = normalizeSettingValue(adb.exec("cmd device_config get device_idle inactive_to").output)
            val prevSensing = normalizeSettingValue(adb.exec("cmd device_config get device_idle sensing_to").output)
            val prevLocating = normalizeSettingValue(adb.exec("cmd device_config get device_idle locating_to").output)
            val snap = SnapshotEntry(
                id = "device_config_doze",
                type = "device_config_doze",
                target = "aggressive_doze",
                previousValue = "$prevLight|$prevInactive|$prevSensing|$prevLocating",
                timestamp = System.currentTimeMillis()
            )
            if (!snapshots.record(snap)) {
                return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác.")
            }
            val res = normalizeShellFailure(
                adb.execBatch(
                    listOf(
                        "cmd device_config put device_idle light_after_inactive_to 60000",
                        "cmd device_config put device_idle inactive_to 300000",
                        "cmd device_config put device_idle sensing_to 0",
                        "cmd device_config put device_idle locating_to 0"
                    )
                )
            )
            if (!res.isSuccess) snapshots.remove(snap)
            return res
        }
        return normalizeShellFailure(
            adb.execBatch(
                listOf(
                    "cmd device_config delete device_idle light_after_inactive_to",
                    "cmd device_config delete device_idle inactive_to",
                    "cmd device_config delete device_idle sensing_to",
                    "cmd device_config delete device_idle locating_to"
                )
            )
        )
    }

    suspend fun grantRestrictedSettings(device: DeviceInfo, driver: OemDriver?, pkg: String): ShellResult {
        val cleanPkg = pkg.trim()
        when (val check = SafetyGate.evaluate(
            SafeActionType.GRANT_RESTRICTED_SETTINGS,
            device,
            driver,
            adb.isSessionConnected,
            targetPackage = cleanPkg
        )) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        return normalizeShellFailure(adb.exec("cmd appops set $cleanPkg ACCESS_RESTRICTED_SETTINGS allow"))
    }

    suspend fun rollback(entry: SnapshotEntry): ShellResult {
        if (!adb.isSessionConnected) {
            return ShellResult(-1, "", "Chưa kết nối Wireless ADB.")
        }
        val result = when (entry.type) {
            "package_disable" -> {
                if (!SafetyGate.isValidPackageName(entry.target)) {
                    ShellResult(-1, "", "Tên gói hoàn tác không hợp lệ.")
                } else {
                    normalizeShellFailure(adb.exec("pm enable ${entry.target}"))
                }
            }
            "package_uninstall_user0" -> {
                if (!SafetyGate.isValidPackageName(entry.target)) {
                    ShellResult(-1, "", "Tên gói hoàn tác không hợp lệ.")
                } else {
                    val primary = normalizeShellFailure(adb.exec("cmd package install-existing ${entry.target}"))
                    if (primary.isSuccess) primary else normalizeShellFailure(adb.exec("pm install-existing ${entry.target}"))
                }
            }
            "package_suspend" -> {
                if (!SafetyGate.isValidPackageName(entry.target)) {
                    ShellResult(-1, "", "Tên gói hoàn tác không hợp lệ.")
                } else {
                    normalizeShellFailure(adb.exec("pm unsuspend --user 0 ${entry.target}"))
                }
            }
            "setting_global" -> when (entry.target) {
                "private_dns" -> {
                    val parts = entry.previousValue.split("|", limit = 2)
                    val mode = parts.getOrNull(0)?.takeIf { it != "null" && it.isNotBlank() } ?: "opportunistic"
                    val host = parts.getOrNull(1)?.takeIf { it != "null" }.orEmpty()
                    if (mode == "hostname" && host.isNotBlank()) {
                        normalizeShellFailure(
                            adb.execBatch(
                                listOf(
                                    "settings put global private_dns_mode hostname",
                                    "settings put global private_dns_specifier $host"
                                )
                            )
                        )
                    } else {
                        normalizeShellFailure(adb.exec("settings put global private_dns_mode $mode"))
                    }
                }
                "animation_scale" -> {
                    val parts = entry.previousValue.split("|")
                    val win = parts.getOrNull(0)?.takeIf { it != "null" && it.isNotBlank() } ?: "1.0"
                    val trans = parts.getOrNull(1)?.takeIf { it != "null" && it.isNotBlank() } ?: win
                    val anim = parts.getOrNull(2)?.takeIf { it != "null" && it.isNotBlank() } ?: win
                    normalizeShellFailure(
                        adb.execBatch(
                            listOf(
                                "settings put global window_animation_scale $win",
                                "settings put global transition_animation_scale $trans",
                                "settings put global animator_duration_scale $anim"
                            )
                        )
                    )
                }
                else -> ShellResult(-1, "", "Loại snapshot không hỗ trợ")
            }
            "setting_system" -> {
                if (entry.previousValue.isBlank() || entry.previousValue == "null") {
                    normalizeShellFailure(adb.exec("settings delete system ${entry.target}"))
                } else {
                    normalizeShellFailure(adb.exec("settings put system ${entry.target} ${entry.previousValue}"))
                }
            }
            "tweak_settings" -> {
                val records = entry.previousValue.split(";;").filter { it.isNotBlank() }
                val cmds = mutableListOf<String>()
                for (rec in records) {
                    val parts = rec.split("|", limit = 3)
                    val ns = parts.getOrNull(0)?.trim().orEmpty()
                    val key = parts.getOrNull(1)?.trim().orEmpty()
                    val prev = parts.getOrNull(2)?.trim().orEmpty()
                    if (!SafetyGate.isValidSettingKey(ns, key)) {
                        return ShellResult(-1, "", "Khóa cài đặt hoàn tác không hợp lệ ($ns/$key).")
                    }
                    if (prev.isBlank() || prev == "null") {
                        cmds += "settings delete $ns $key"
                    } else if (!SafetyGate.isValidRollbackSettingValue(prev)) {
                        return ShellResult(-1, "", "Giá trị hoàn tác không hợp lệ ($prev).")
                    } else {
                        cmds += "settings put $ns $key $prev"
                    }
                }
                if (cmds.isEmpty()) {
                    ShellResult(-1, "", "Không có thông số hoàn tác.")
                } else {
                    normalizeShellFailure(adb.execBatch(cmds))
                }
            }
            "setting_refresh_rate" -> {
                val parts = entry.previousValue.split("|", limit = 2)
                val prevMin = parts.getOrNull(0)?.trim().orEmpty()
                val prevPeak = parts.getOrNull(1)?.trim().orEmpty()
                val cmds = mutableListOf<String>()
                if (prevMin.isBlank() || prevMin == "null") {
                    cmds += "settings delete system min_refresh_rate"
                } else if (SafetyGate.isValidRefreshRate(prevMin)) {
                    cmds += "settings put system min_refresh_rate $prevMin"
                }
                if (prevPeak.isBlank() || prevPeak == "null") {
                    cmds += "settings delete system peak_refresh_rate"
                } else if (SafetyGate.isValidRefreshRate(prevPeak)) {
                    cmds += "settings put system peak_refresh_rate $prevPeak"
                }
                if (cmds.isEmpty()) ShellResult(0, "") else normalizeShellFailure(adb.execBatch(cmds))
            }
            "wm_density" -> {
                val prev = entry.previousValue.trim()
                if (!SafetyGate.isValidDisplayDensity(prev)) {
                    ShellResult(-1, "", "Giá trị DPI hoàn tác không hợp lệ.")
                } else if (prev.equals("reset", ignoreCase = true) || prev.isBlank()) {
                    normalizeShellFailure(adb.exec("wm density reset"))
                } else {
                    normalizeShellFailure(adb.exec("wm density $prev"))
                }
            }
            "power_fixed_perf" -> {
                normalizeShellFailure(adb.exec("cmd power set-fixed-performance-mode-enabled false"))
            }
            "app_standby" -> {
                if (!SafetyGate.isValidPackageName(entry.target)) {
                    ShellResult(-1, "", "Tên gói hoàn tác không hợp lệ.")
                } else {
                    normalizeShellFailure(
                        adb.execBatch(
                            listOf(
                                "am set-standby-bucket ${entry.target} active",
                                "cmd appops set ${entry.target} RUN_ANY_IN_BACKGROUND allow"
                            )
                        )
                    )
                }
            }
            "device_config_doze" -> {
                val keys = listOf("light_after_inactive_to", "inactive_to", "sensing_to", "locating_to")
                val prevParts = entry.previousValue.split("|", limit = 4)
                val cmds = keys.mapIndexed { idx, key ->
                    val prev = prevParts.getOrNull(idx)?.trim().orEmpty()
                    if (prev.isNotBlank() && prev != "null" && SafetyGate.isValidDozeConfig(key, prev)) {
                        "cmd device_config put device_idle $key $prev"
                    } else {
                        "cmd device_config delete device_idle $key"
                    }
                }
                normalizeShellFailure(adb.execBatch(cmds))
            }
            else -> ShellResult(-1, "", "Loại snapshot không hỗ trợ")
        }
        if (result.isSuccess) {
            snapshots.remove(entry)
        }
        return result
    }

    private fun parseWhitelistPackages(raw: String): Set<String> =
        raw.lineSequence()
            .flatMap { line -> line.split(',', ':').asSequence() }
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
            .toSet()

    private fun parsePackageList(result: ShellResult): Set<String> {
        if (!result.isSuccess) return emptySet()
        return result.output.lineSequence()
            .map { it.trim().removePrefix("package:") }
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun parseWmDensity(raw: String): Pair<Int?, Int?> {
        val phys = Regex("Physical density:\\s*(\\d+)").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val ovr = Regex("Override density:\\s*(\\d+)").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return phys to ovr
    }

    private fun isDisableOrFreezeDenied(result: ShellResult): Boolean {
        val combined = "${result.error}\n${result.output}"
        return combined.contains("SecurityException", ignoreCase = true) ||
            combined.contains("Permission denial", ignoreCase = true) ||
            combined.contains("Cannot disable", ignoreCase = true) ||
            combined.contains("no root permission", ignoreCase = true) ||
            combined.contains("not allowed", ignoreCase = true) ||
            combined.contains("DELETE_FAILED", ignoreCase = true)
    }

    private fun normalizeSettingValue(raw: String): String {
        val trimmed = raw.trim()
        return if (
            trimmed.equals("null", ignoreCase = true) ||
            trimmed.equals("Setting not found", ignoreCase = true)
        ) {
            ""
        } else {
            trimmed
        }
    }

    private fun normalizeShellFailure(result: ShellResult): ShellResult {
        val rawCombined = listOf(result.error, result.output)
            .filter { it.isNotBlank() }
            .joinToString("\n")
        val failureIndicators = listOf(
            "SecurityException",
            "Permission denial",
            "Cannot disable",
            "no root permission",
            "Failure [",
            "Unknown package",
            "No such package",
            "No UID for",
            "Operation not permitted",
            "Unknown command",
            "Exception occurred"
        )
        val matched = failureIndicators.firstOrNull { rawCombined.contains(it, ignoreCase = true) }
        if (!result.isSuccess) {
            val bestLine = extractBestErrorLine(rawCombined)
            return when {
                bestLine == null -> result
                result.error.isBlank() -> result.copy(error = bestLine)
                else -> {
                    val trimmedError = result.error.trim()
                    val firstErrorLine = trimmedError.lineSequence()
                        .map { it.trim() }
                        .firstOrNull { it.isNotBlank() }
                        .orEmpty()
                    if (firstErrorLine == bestLine) {
                        result
                    } else if (
                        trimmedError.startsWith("Exception occurred", ignoreCase = true) ||
                        firstErrorLine.endsWith(":") ||
                        trimmedError.lines().size > 1
                    ) {
                        result.copy(error = "$bestLine\n$trimmedError")
                    } else {
                        result
                    }
                }
            }
        }
        return if (matched != null) {
            val bestLine = extractBestErrorLine(result.output) ?: matched
            ShellResult(-1, result.output, bestLine)
        } else {
            result
        }
    }

    private fun extractBestErrorLine(raw: String): String? {
        val nonBlank = raw.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        if (nonBlank.isEmpty()) return null
        val priorityTokens = listOf(
            "SecurityException",
            "Permission denial",
            "Cannot disable",
            "Failure [",
            "Unknown package",
            "No such package",
            "No UID for",
            "Operation not permitted",
            "DELETE_FAILED",
            "Unknown command",
            "Error:"
        )
        fun hasMeaningfulContent(line: String): Boolean =
            !line.endsWith(":") && !line.startsWith("at ", ignoreCase = false)

        return nonBlank.firstOrNull { line ->
            hasMeaningfulContent(line) && priorityTokens.any { token -> line.contains(token, ignoreCase = true) }
        } ?: nonBlank.firstOrNull { line ->
            !line.startsWith("Exception occurred", ignoreCase = true) && hasMeaningfulContent(line)
        } ?: nonBlank.firstOrNull { !it.startsWith("Exception occurred", ignoreCase = true) } ?: nonBlank.first()
    }
}
