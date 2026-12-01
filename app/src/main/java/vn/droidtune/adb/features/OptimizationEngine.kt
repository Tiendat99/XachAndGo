package vn.droidtune.adb.features

import vn.droidtune.adb.adb.AdbShellGateway
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.core.BloatwareEntry
import vn.droidtune.adb.core.DeviceInfo
import vn.droidtune.adb.core.DriverTweak
import vn.droidtune.adb.core.OemDriver
import vn.droidtune.adb.core.RomRegion
import vn.droidtune.adb.core.SafeActionType
import vn.droidtune.adb.core.SafetyDecision
import vn.droidtune.adb.core.SafetyGate
import vn.droidtune.adb.core.SnapshotEntry
import vn.droidtune.adb.core.SnapshotManager
import vn.droidtune.adb.ui.ApplyPhase
import vn.droidtune.adb.ui.FeatureId
import vn.droidtune.adb.ui.FeatureStatus

data class PackageInventory(
    val allPackages: Set<String> = emptySet(),
    val enabledPackages: Set<String> = emptySet(),
    val disabledPackages: Set<String> = emptySet()
)

data class AppliedSystemInspection(
    val privateDnsMode: String = "",
    val privateDnsHost: String = "",
    val windowScale: String = "",
    val transitionScale: String = "",
    val animatorScale: String = "",
    val systemLocales: String = "",
    val whitelistedPackages: Set<String> = emptySet(),
    val adbEnabled: String = "",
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
        return PackageInventory(
            allPackages = all,
            enabledPackages = enabled,
            disabledPackages = disabled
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
        bankingAlreadyApplied: Boolean = false
    ): AppliedSystemInspection {
        if (!adb.isSessionConnected) {
            return AppliedSystemInspection(
                featureStatuses = buildOfflineStatuses(device, driver, artAlreadyApplied, bankingAlreadyApplied),
                tweakStatuses = buildOfflineTweakStatuses(device, driver)
            )
        }

        val now = System.currentTimeMillis()
        val dnsMode = normalizeSettingValue(adb.exec("settings get global private_dns_mode").output)
        val dnsHost = normalizeSettingValue(adb.exec("settings get global private_dns_specifier").output)
        val winScale = normalizeSettingValue(adb.exec("settings get global window_animation_scale").output)
        val transScale = normalizeSettingValue(adb.exec("settings get global transition_animation_scale").output)
        val animScale = normalizeSettingValue(adb.exec("settings get global animator_duration_scale").output)
        val locales = normalizeSettingValue(adb.exec("settings get system system_locales").output)
        val adbEnabled = normalizeSettingValue(adb.exec("settings get global adb_enabled").output)

        val cleanTargets = notificationTargets.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val needsNotif = needsNotificationFix(device, driver)
        val whitelisted = if (needsNotif) {
            val whitelistRaw = adb.exec("dumpsys deviceidle whitelist")
            if (whitelistRaw.isSuccess) parseWhitelistPackages(whitelistRaw.output) else emptySet()
        } else {
            emptySet()
        }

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
        val animStatus = if (scaleNums.size == 3 && scaleNums.all { it <= 0.5 }) {
            FeatureStatus(
                phase = ApplyPhase.APPLIED,
                detail = "${winScale}x",
                verifiedFromDevice = true,
                updatedAtMs = now
            )
        } else {
            FeatureStatus(
                phase = ApplyPhase.NOT_APPLIED,
                detail = if (winScale.isNotBlank()) "${winScale}x" else "",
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

        val map = mapOf(
            FeatureId.NOTIFICATIONS to notifStatus,
            FeatureId.PRIVATE_DNS to dnsStatus,
            FeatureId.ANIMATION_SCALE to animStatus,
            FeatureId.FORCE_LOCALE_VI to localeStatus,
            FeatureId.ART_DEXOPT to artStatus,
            FeatureId.BANKING_HIDE_ADB to bankingStatus
        )

        val queriedSettings = mutableMapOf<Pair<String, String>, String>()
        val tweakStatuses = buildMap {
            driver?.tweaks.orEmpty().forEach { tweak ->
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
                    val allMatch = tweak.settings.isNotEmpty() && tweak.settings.all { setting ->
                        val key = setting.namespace.trim() to setting.key.trim()
                        if (!SafetyGate.isValidSettingKey(key.first, key.second)) return@all false
                        val live = queriedSettings.getOrPut(key) {
                            normalizeSettingValue(adb.exec("settings get ${key.first} ${key.second}").output)
                        }
                        live.equals(setting.value.trim(), ignoreCase = true)
                    }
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
            whitelistedPackages = whitelisted,
            adbEnabled = adbEnabled,
            featureStatuses = map,
            tweakStatuses = tweakStatuses
        )
    }

    fun buildOfflineStatuses(
        device: DeviceInfo,
        driver: OemDriver?,
        artAlreadyApplied: Boolean = false,
        bankingAlreadyApplied: Boolean = false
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
        )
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
                "cmd appops set $pkg WAKE_LOCK allow"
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

        val snap = SnapshotEntry(
            id = "disable_${entry.pkg}",
            type = "package_disable",
            target = entry.pkg,
            previousValue = "enabled",
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) {
            return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác. Đã hủy thao tác để đảm bảo an toàn.")
        }
        val res = normalizeShellFailure(adb.exec("pm disable-user --user 0 ${entry.pkg}"))
        if (!res.isSuccess) {
            snapshots.remove(snap)
        }
        return res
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

        val previousEncoded = tweak.settings.map { s ->
            val ns = s.namespace.trim()
            val key = s.key.trim()
            val prev = normalizeSettingValue(adb.exec("settings get $ns $key").output)
                .replace(";", ",")
                .replace("|", "/")
            "$ns|$key|$prev"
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
                    "settings put global adb_enabled 0",
                    "settings put global development_settings_enabled 0"
                )
            )
        )
        if (res.isSuccess) {
            adb.disconnectSession()
        }
        return res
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

    private fun normalizeSettingValue(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.equals("null", ignoreCase = true)) "" else trimmed
    }

    private fun normalizeShellFailure(result: ShellResult): ShellResult {
        if (!result.isSuccess) return result
        val text = result.output
        val failureIndicators = listOf(
            "SecurityException",
            "Permission denial",
            "Exception occurred",
            "Unknown package",
            "Failure ["
        )
        val matched = failureIndicators.firstOrNull { text.contains(it, ignoreCase = false) }
        return if (matched != null) {
            ShellResult(-1, text, text.lineSequence().firstOrNull { it.isNotBlank() } ?: matched)
        } else {
            result
        }
    }
}
