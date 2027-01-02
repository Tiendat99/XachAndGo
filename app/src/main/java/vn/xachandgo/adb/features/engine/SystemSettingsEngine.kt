package vn.xachandgo.adb.features

import kotlinx.coroutines.withTimeoutOrNull
import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.DriverTweak
import vn.xachandgo.adb.core.DriverTweakSetting
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.SafeActionType
import vn.xachandgo.adb.core.SafetyDecision
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager

internal class SystemSettingsEngine(
    private val adb: AdbShellGateway,
    private val snapshots: SnapshotManager,
    private val dexoptTimeoutMs: Long
) {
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
        val prevMode = EngineShellHelpers.execSettingOrNull(adb, "settings get global private_dns_mode").orEmpty()
            .ifBlank { "opportunistic" }
        val prevHost = EngineShellHelpers.execSettingOrNull(adb, "settings get global private_dns_specifier").orEmpty()
        val snap = SnapshotEntry(
            id = "private_dns",
            type = "setting_global",
            target = "private_dns",
            previousValue = "$prevMode|$prevHost",
            timestamp = System.currentTimeMillis()
        )
        if (!snapshots.record(snap)) return ShellResult(-1, "", "Lưu Snapshot thất bại.")

        val res = if (cleanHost.isBlank()) {
            EngineShellHelpers.normalizeShellFailure(adb.exec("settings put global private_dns_mode opportunistic"))
        } else {
            EngineShellHelpers.normalizeShellFailure(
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
        val prevWin = EngineShellHelpers.execSettingOrNull(adb, "settings get global window_animation_scale").orEmpty().ifBlank { "1.0" }
        val prevTrans = EngineShellHelpers.execSettingOrNull(adb, "settings get global transition_animation_scale").orEmpty().ifBlank { prevWin }
        val prevAnim = EngineShellHelpers.execSettingOrNull(adb, "settings get global animator_duration_scale").orEmpty().ifBlank { prevWin }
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
        val res = EngineShellHelpers.normalizeShellFailure(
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
        val prev = EngineShellHelpers.execSettingOrNull(adb, "settings get system system_locales").orEmpty()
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
        val res = EngineShellHelpers.normalizeShellFailure(adb.exec("settings put system system_locales vi-VN"))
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
        val records = mutableListOf<String>()
        for (s in tweak.settings) {
            val ns = s.namespace.trim()
            val key = s.key.trim()
            val readRes = EngineShellHelpers.normalizeShellFailure(adb.exec("settings get $ns $key"))
            if (!readRes.isSuccess) {
                return readRes
            }
            val liveRead = EngineShellHelpers.normalizeSettingValue(readRes.output)
            val sanitized = liveRead.replace(";", ",").replace("|", "/")
            val safePrev = when {
                sanitized.isBlank() -> ""
                SafetyGate.isValidRollbackSettingValue(sanitized) -> sanitized
                else -> return ShellResult(
                    -1,
                    "",
                    "Giá trị hiện tại của $ns/$key không thể lưu an toàn để hoàn tác."
                )
            }
            records += "$ns|$key|$safePrev"
        }
        val previousEncoded = records.joinToString(";;")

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
        val res = EngineShellHelpers.normalizeShellFailure(adb.execBatch(cmds))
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
        return withTimeoutOrNull(dexoptTimeoutMs) {
            EngineShellHelpers.normalizeShellFailure(adb.exec("cmd package bg-dexopt-job"))
        } ?: ShellResult(-1, "", "Biên dịch ART quá thời gian chờ (${(dexoptTimeoutMs / 1000L).coerceAtLeast(1L)}s). Vui lòng thử lại sau.")
    }

    suspend fun hideAdbForBanking(device: DeviceInfo, driver: OemDriver?): ShellResult {
        when (val check = SafetyGate.evaluate(SafeActionType.BANKING_HIDE_ADB, device, driver, adb.isSessionConnected)) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        val devRes = EngineShellHelpers.normalizeShellFailure(
            adb.exec("settings put global development_settings_enabled 0")
        )
        if (!devRes.isSuccess) {
            return devRes
        }

        val adbRes = EngineShellHelpers.normalizeShellFailure(
            adb.exec("settings put global adb_enabled 0")
        )
        if (!adbRes.isSuccess) {
            // Turning off adb_enabled can immediately kill adbd before returning a response.
            if (!adb.isSessionConnected) {
                adb.disconnectSession()
                return ShellResult(0, "")
            }
            // Genuine failure while still connected: best-effort restore of Developer Options.
            adb.exec("settings put global development_settings_enabled 1")
            val detail = adbRes.error.ifBlank { adbRes.output }.ifBlank { "exit ${adbRes.exitCode}" }
            return ShellResult(
                adbRes.exitCode,
                adbRes.output,
                "Tắt adb_enabled thất bại (đã cố gắng khôi phục Tùy chọn nhà phát triển): $detail"
            )
        }

        val wifiRes = if (adb.isSessionConnected) {
            EngineShellHelpers.normalizeShellFailure(adb.exec("settings put global adb_wifi_enabled 0"))
        } else {
            // Turning off adb_enabled already tore down the active adbd session cleanly.
            ShellResult(0, "")
        }
        if (wifiRes.isSuccess) {
            adb.disconnectSession()
            return wifiRes
        }
        // Step 2 (adb_enabled 0) may have already stopped adbd cleanly right as step 3 ran.
        if (!adb.isSessionConnected) {
            adb.disconnectSession()
            return ShellResult(0, "")
        }
        val wifiDetail = wifiRes.error.ifBlank { wifiRes.output }.ifBlank { "exit ${wifiRes.exitCode}" }
        return ShellResult(
            wifiRes.exitCode,
            wifiRes.output,
            "Đã tắt Tùy chọn nhà phát triển & adb_enabled nhưng tắt adb_wifi_enabled thất bại: $wifiDetail"
        )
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
                DriverTweakSetting("global", "disable_window_blurs", targetVal)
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
                DriverTweakSetting("global", "ram_expand_size", clean)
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
                DriverTweakSetting("global", "captive_portal_mode", clean)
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

        val prevMin = EngineShellHelpers.execSettingOrNull(adb, "settings get system min_refresh_rate").orEmpty()
        val prevPeak = EngineShellHelpers.execSettingOrNull(adb, "settings get system peak_refresh_rate").orEmpty()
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

        val isMinReset = cleanMin.isEmpty() || cleanMin.equals("default", ignoreCase = true) || cleanMin == "0" || cleanMin == "0.0"
        val isPeakReset = cleanPeak.isEmpty() || cleanPeak.equals("default", ignoreCase = true) || cleanPeak == "0" || cleanPeak == "0.0"
        val cmds = buildList {
            add(if (isMinReset) "settings delete system min_refresh_rate" else "settings put system min_refresh_rate $cleanMin")
            add(if (isPeakReset) "settings delete system peak_refresh_rate" else "settings put system peak_refresh_rate $cleanPeak")
        }
        val res = EngineShellHelpers.normalizeShellFailure(adb.execBatch(cmds))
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
        val densityRes = adb.exec("wm density")
        if (!densityRes.isSuccess) {
            return ShellResult(-1, "", "Không đọc được mật độ hiển thị hiện tại (wm density) để lưu Snapshot hoàn tác.")
        }
        val (_, ovrDensity) = EngineShellHelpers.parseWmDensity(densityRes.output)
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
        val res = EngineShellHelpers.normalizeShellFailure(adb.exec(cmd))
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
            val powerRes = adb.exec("dumpsys power")
            val prevFixed = if (powerRes.isSuccess) {
                FIXED_PERF_REGEX
                    .find(powerRes.output)
                    ?.groupValues?.getOrNull(1)
                    ?.lowercase()
            } else {
                null
            } ?: "false"
            val snap = SnapshotEntry(
                id = "power_fixed_perf",
                type = "power_fixed_perf",
                target = "fixed_performance_mode",
                previousValue = prevFixed,
                timestamp = System.currentTimeMillis()
            )
            if (!snapshots.record(snap)) {
                return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác.")
            }
            val res = EngineShellHelpers.normalizeShellFailure(adb.exec("cmd power set-fixed-performance-mode-enabled true"))
            if (!res.isSuccess) snapshots.remove(snap)
            return res
        }
        val disableRes = EngineShellHelpers.normalizeShellFailure(adb.exec("cmd power set-fixed-performance-mode-enabled false"))
        if (disableRes.isSuccess) {
            snapshots.remove(
                SnapshotEntry("power_fixed_perf", "power_fixed_perf", "fixed_performance_mode", "", 0L)
            )
        }
        return disableRes
    }

    suspend fun trimAllAppCaches(device: DeviceInfo, driver: OemDriver?): ShellResult {
        when (val check = SafetyGate.evaluate(SafeActionType.TRIM_CACHES, device, driver, adb.isSessionConnected)) {
            is SafetyDecision.Blocked -> return ShellResult(-1, "", check.reason)
            SafetyDecision.Allowed -> Unit
        }
        return EngineShellHelpers.normalizeShellFailure(adb.exec("pm trim-caches 999999999999"))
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
            val prevLight = EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle light_after_inactive_to").orEmpty()
            val prevInactive = EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle inactive_to").orEmpty()
            val prevSensing = EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle sensing_to").orEmpty()
            val prevLocating = EngineShellHelpers.execSettingOrNull(adb, "cmd device_config get device_idle locating_to").orEmpty()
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
            val res = EngineShellHelpers.normalizeShellFailure(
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
        val saved = snapshots.loadAll().firstOrNull { it.id == "device_config_doze" && it.type == "device_config_doze" }
        val keys = listOf("light_after_inactive_to", "inactive_to", "sensing_to", "locating_to")
        val prevParts = saved?.previousValue?.split("|", limit = 4)
        val restoreCmds = keys.mapIndexed { idx, key ->
            val prev = prevParts?.getOrNull(idx)?.trim().orEmpty()
            if (prev.isNotBlank() && !prev.equals("null", ignoreCase = true) && SafetyGate.isValidDozeConfig(key, prev)) {
                "cmd device_config put device_idle $key $prev"
            } else {
                "cmd device_config delete device_idle $key"
            }
        }
        val deleteRes = EngineShellHelpers.execIndependentCommands(adb, restoreCmds)
        if (deleteRes.isSuccess) {
            snapshots.remove(SnapshotEntry("device_config_doze", "device_config_doze", "aggressive_doze", "", 0L))
        }
        return deleteRes
    }

    companion object {
        private val FIXED_PERF_REGEX = Regex("mFixedPerformanceModeEnabled\\s*=\\s*(true|false)", RegexOption.IGNORE_CASE)
    }
}
