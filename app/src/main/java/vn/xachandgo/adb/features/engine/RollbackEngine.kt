package vn.xachandgo.adb.features

import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager

internal class RollbackEngine(
    private val adb: AdbShellGateway,
    private val snapshots: SnapshotManager
) {
    suspend fun rollback(entry: SnapshotEntry): ShellResult {
        if (!adb.isSessionConnected) {
            return ShellResult(-1, "", "Chưa kết nối Wireless ADB.")
        }
        val result = when (entry.type) {
            "package_disable" -> {
                if (!SafetyGate.isValidPackageName(entry.target)) {
                    ShellResult(-1, "", "Tên gói hoàn tác không hợp lệ.")
                } else {
                    EngineShellHelpers.normalizeShellFailure(adb.exec("pm enable --user 0 ${entry.target}"))
                }
            }
            "package_uninstall_user0" -> {
                if (!SafetyGate.isValidPackageName(entry.target)) {
                    ShellResult(-1, "", "Tên gói hoàn tác không hợp lệ.")
                } else {
                    val primary = EngineShellHelpers.normalizeShellFailure(
                        adb.exec("cmd package install-existing --user 0 ${entry.target}")
                    )
                    if (primary.isSuccess) {
                        primary
                    } else {
                        EngineShellHelpers.normalizeShellFailure(
                            adb.exec("pm install-existing --user 0 ${entry.target}")
                        )
                    }
                }
            }
            "package_suspend" -> {
                if (!SafetyGate.isValidPackageName(entry.target)) {
                    ShellResult(-1, "", "Tên gói hoàn tác không hợp lệ.")
                } else {
                    EngineShellHelpers.normalizeShellFailure(adb.exec("pm unsuspend --user 0 ${entry.target}"))
                }
            }
            "setting_global" -> when (entry.target) {
                "private_dns" -> {
                    val parts = entry.previousValue.split("|", limit = 2)
                    val rawMode = parts.getOrNull(0)?.trim().orEmpty()
                    val mode = if (rawMode.isBlank() || rawMode.equals("null", ignoreCase = true)) {
                        "opportunistic"
                    } else {
                        rawMode.lowercase()
                    }
                    val host = parts.getOrNull(1)?.trim()?.takeIf { !it.equals("null", ignoreCase = true) }.orEmpty()
                    when {
                        mode !in EngineShellHelpers.VALID_PRIVATE_DNS_MODES -> {
                            ShellResult(-1, "", "Chế độ DNS riêng tư hoàn tác không hợp lệ ($mode).")
                        }
                        mode == "hostname" -> {
                            if (host.isBlank()) {
                                ShellResult(-1, "", "Thiếu tên miền DNS riêng tư để hoàn tác chế độ hostname.")
                            } else if (!SafetyGate.isValidDnsHostname(host)) {
                                ShellResult(-1, "", "Tên miền DNS riêng tư hoàn tác không hợp lệ ($host).")
                            } else {
                                EngineShellHelpers.normalizeShellFailure(
                                    adb.execBatch(
                                        listOf(
                                            "settings put global private_dns_mode hostname",
                                            "settings put global private_dns_specifier $host"
                                        )
                                    )
                                )
                            }
                        }
                        else -> {
                            val modeRes = EngineShellHelpers.normalizeShellFailure(
                                adb.exec("settings put global private_dns_mode $mode")
                            )
                            if (modeRes.isSuccess) {
                                adb.exec("settings delete global private_dns_specifier")
                            }
                            modeRes
                        }
                    }
                }
                "animation_scale" -> {
                    val parts = entry.previousValue.split("|")
                    val win = parts.getOrNull(0)?.trim()?.takeIf { !it.equals("null", ignoreCase = true) && it.isNotBlank() } ?: "1.0"
                    val trans = parts.getOrNull(1)?.trim()?.takeIf { !it.equals("null", ignoreCase = true) && it.isNotBlank() } ?: win
                    val anim = parts.getOrNull(2)?.trim()?.takeIf { !it.equals("null", ignoreCase = true) && it.isNotBlank() } ?: win
                    if (!SafetyGate.isValidAnimationScale(win) ||
                        !SafetyGate.isValidAnimationScale(trans) ||
                        !SafetyGate.isValidAnimationScale(anim)
                    ) {
                        ShellResult(-1, "", "Giá trị tỉ lệ hiệu ứng hoàn tác không hợp lệ.")
                    } else {
                        EngineShellHelpers.normalizeShellFailure(
                            adb.execBatch(
                                listOf(
                                    "settings put global window_animation_scale $win",
                                    "settings put global transition_animation_scale $trans",
                                    "settings put global animator_duration_scale $anim"
                                )
                            )
                        )
                    }
                }
                else -> ShellResult(-1, "", "Loại snapshot không hỗ trợ")
            }
            "setting_system" -> {
                val key = entry.target.trim()
                val prev = entry.previousValue.trim()
                val isAllowedKey = key == "system_locales" || SafetyGate.isValidSettingKey("system", key)
                if (!isAllowedKey) {
                    ShellResult(-1, "", "Khóa cài đặt hệ thống hoàn tác không hợp lệ ($key).")
                } else if (prev.isBlank() || prev.equals("null", ignoreCase = true)) {
                    EngineShellHelpers.normalizeShellFailure(adb.exec("settings delete system $key"))
                } else {
                    val validVal = if (key == "system_locales") {
                        EngineShellHelpers.SAFE_LOCALE_LIST_REGEX.matches(prev)
                    } else {
                        SafetyGate.isValidRollbackSettingValue(prev)
                    }
                    if (!validVal) {
                        ShellResult(-1, "", "Giá trị cài đặt hệ thống hoàn tác không hợp lệ ($prev).")
                    } else {
                        EngineShellHelpers.normalizeShellFailure(adb.exec("settings put system $key $prev"))
                    }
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
                    EngineShellHelpers.normalizeShellFailure(adb.execBatch(cmds))
                }
            }
            "setting_refresh_rate" -> {
                val parts = entry.previousValue.split("|", limit = 2)
                val prevMin = parts.getOrNull(0)?.trim().orEmpty()
                val prevPeak = parts.getOrNull(1)?.trim().orEmpty()
                val cmds = mutableListOf<String>()
                if (prevMin.isBlank() || prevMin.equals("null", ignoreCase = true)) {
                    cmds += "settings delete system min_refresh_rate"
                } else if (SafetyGate.isValidRefreshRate(prevMin)) {
                    cmds += "settings put system min_refresh_rate $prevMin"
                } else {
                    return ShellResult(-1, "", "Giá trị min_refresh_rate hoàn tác không hợp lệ ($prevMin).")
                }
                if (prevPeak.isBlank() || prevPeak.equals("null", ignoreCase = true)) {
                    cmds += "settings delete system peak_refresh_rate"
                } else if (SafetyGate.isValidRefreshRate(prevPeak)) {
                    cmds += "settings put system peak_refresh_rate $prevPeak"
                } else {
                    return ShellResult(-1, "", "Giá trị peak_refresh_rate hoàn tác không hợp lệ ($prevPeak).")
                }
                EngineShellHelpers.normalizeShellFailure(adb.execBatch(cmds))
            }
            "wm_density" -> {
                val prev = entry.previousValue.trim()
                if (!SafetyGate.isValidDisplayDensity(prev)) {
                    ShellResult(-1, "", "Giá trị DPI hoàn tác không hợp lệ.")
                } else if (prev.equals("reset", ignoreCase = true) || prev.isBlank()) {
                    EngineShellHelpers.normalizeShellFailure(adb.exec("wm density reset"))
                } else {
                    EngineShellHelpers.normalizeShellFailure(adb.exec("wm density $prev"))
                }
            }
            "power_fixed_perf" -> {
                val restoreVal = if (entry.previousValue.equals("true", ignoreCase = true)) "true" else "false"
                EngineShellHelpers.normalizeShellFailure(adb.exec("cmd power set-fixed-performance-mode-enabled $restoreVal"))
            }
            "app_standby" -> {
                if (!SafetyGate.isValidPackageName(entry.target)) {
                    ShellResult(-1, "", "Tên gói hoàn tác không hợp lệ.")
                } else {
                    val parts = entry.previousValue.split("|", limit = 2)
                    val prevBucket = parts.getOrNull(0)?.trim()?.lowercase()
                        ?.takeIf { SafetyGate.isValidStandbyBucket(it) } ?: "active"
                    val prevAppOp = parts.getOrNull(1)?.trim()?.lowercase()
                        ?.takeIf { it in EngineShellHelpers.VALID_APP_OPS_MODES } ?: "allow"
                    EngineShellHelpers.normalizeShellFailure(
                        adb.execBatch(
                            listOf(
                                "am set-standby-bucket ${entry.target} $prevBucket",
                                "cmd appops set ${entry.target} RUN_ANY_IN_BACKGROUND $prevAppOp"
                            )
                        )
                    )
                }
            }
            "device_config_doze" -> {
                val keys = listOf("light_after_inactive_to", "inactive_to", "sensing_to", "locating_to")
                val prevParts = entry.previousValue.split("|", limit = 4)
                val cmds = mutableListOf<String>()
                keys.forEachIndexed { idx, key ->
                    val prev = prevParts.getOrNull(idx)?.trim().orEmpty()
                    when {
                        prev.isBlank() || prev.equals("null", ignoreCase = true) ->
                            cmds += "cmd device_config delete device_idle $key"
                        SafetyGate.isValidDozeConfig(key, prev) ->
                            cmds += "cmd device_config put device_idle $key $prev"
                        else ->
                            return ShellResult(-1, "", "Giá trị Doze hoàn tác không hợp lệ ($key=$prev).")
                    }
                }
                EngineShellHelpers.execIndependentCommands(adb, cmds)
            }
            else -> ShellResult(-1, "", "Loại snapshot không hỗ trợ")
        }
        if (result.isSuccess) {
            snapshots.remove(entry)
        }
        return result
    }
}
