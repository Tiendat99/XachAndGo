package vn.xachandgo.adb.features

import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.BloatwareEntry
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.OemDriver
import vn.xachandgo.adb.core.SafeActionType
import vn.xachandgo.adb.core.SafetyDecision
import vn.xachandgo.adb.core.SafetyGate
import vn.xachandgo.adb.core.SnapshotEntry
import vn.xachandgo.adb.core.SnapshotManager

internal class PackageEngine(
    private val adb: AdbShellGateway,
    private val snapshots: SnapshotManager
) {
    suspend fun queryPackageInventory(): PackageInventory {
        val allRes = adb.exec("pm list packages")
        if (!allRes.isSuccess) return PackageInventory()
        val all = EngineShellHelpers.parsePackageList(allRes)
        val enabled = EngineShellHelpers.parsePackageList(adb.exec("pm list packages -e"))
        val disabled = EngineShellHelpers.parsePackageList(adb.exec("pm list packages -d"))
        val thirdParty = EngineShellHelpers.parsePackageList(adb.exec("pm list packages -3"))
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
        val valid = candidates.map { it.trim() }.filter { SafetyGate.isValidPackageName(it) }.distinct()
        if (valid.isEmpty()) return emptySet()
        val unrestricted = linkedSetOf<String>()
        for (chunk in valid.chunked(20)) {
            val script = chunk.joinToString("; ") { pkg ->
                "echo \"__PKG__:$pkg=$(am get-standby-bucket $pkg 2>/dev/null)|$(cmd appops get $pkg RUN_ANY_IN_BACKGROUND 2>/dev/null | tr '\\n' ' ')\""
            }
            val res = adb.exec(script)
            if (!res.isSuccess || res.output.isBlank()) continue
            res.output.lineSequence().forEach { line ->
                val clean = line.trim()
                if (!clean.startsWith("__PKG__:")) return@forEach
                val body = clean.removePrefix("__PKG__:")
                val pkg = body.substringBefore("=").trim()
                val payload = body.substringAfter("=", "")
                val standbyPart = payload.substringBefore("|").trim().lowercase()
                val appOpsPart = payload.substringAfter("|", "").trim().lowercase()
                if (pkg.isNotBlank()) {
                    val bucketRestricted = Regex("\\b(restricted|rare|40|45)\\b").containsMatchIn(standbyPart)
                    val appOpsRestricted = Regex("\\b(ignore|deny)\\b").containsMatchIn(appOpsPart)
                    if (!bucketRestricted && !appOpsRestricted) {
                        unrestricted += pkg
                    }
                }
            }
        }
        return unrestricted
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
        val outputs = mutableListOf<String>()
        val succeededPackages = mutableListOf<String>()
        val failedPackages = mutableListOf<Pair<String, String>>()
        for (pkg in cleanPackages) {
            val pkgCmds = listOf(
                "dumpsys deviceidle whitelist +$pkg",
                "cmd appops set $pkg RUN_IN_BACKGROUND allow",
                "cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow",
                "cmd appops set $pkg WAKE_LOCK allow",
                "am set-standby-bucket $pkg active"
            )
            var pkgError: String? = null
            for (cmd in pkgCmds) {
                val res = EngineShellHelpers.normalizeShellFailure(adb.exec(cmd))
                if (res.output.isNotBlank()) outputs += res.output.trim()
                if (!res.isSuccess && pkgError == null) {
                    pkgError = res.error.ifBlank { "Lỗi lệnh: $cmd" }
                }
            }
            if (pkgError == null) {
                succeededPackages += pkg
            } else {
                failedPackages += pkg to pkgError
            }
        }
        val combinedOut = outputs.joinToString("\n")
        return if (failedPackages.isEmpty()) {
            ShellResult(0, combinedOut)
        } else {
            val detail = failedPackages.joinToString("; ") { "${it.first}: ${it.second}" }
            ShellResult(-1, combinedOut, "Đã áp dụng ${succeededPackages.size}/${cleanPackages.size} ứng dụng. Lỗi: $detail")
        }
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
        val disableRes = EngineShellHelpers.normalizeShellFailure(adb.exec("pm disable-user --user 0 $cleanPkg"))
        if (disableRes.isSuccess) {
            return disableRes
        }
        snapshots.remove(snapDisable)

        var lastError = disableRes
        // Fallback 1 (Issue #1 fix): Many OEM ROMs (OriginOS, ColorOS, MagicOS) throw SecurityException
        // on `pm disable-user` without root, while allowing reversible `pm uninstall -k --user 0`.
        if (EngineShellHelpers.isDisableOrFreezeDenied(disableRes)) {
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
            val uninstallRes = EngineShellHelpers.normalizeShellFailure(adb.exec("pm uninstall -k --user 0 $cleanPkg"))
            if (uninstallRes.isSuccess) {
                return uninstallRes
            }
            snapshots.remove(snapUninstall)
            lastError = uninstallRes

            // Fallback 2: If OEM hard-locks user-0 uninstall too, suspend the package non-destructively.
            val snapSuspend = SnapshotEntry(
                id = "suspend_$cleanPkg",
                type = "package_suspend",
                target = cleanPkg,
                previousValue = "unsuspended",
                timestamp = System.currentTimeMillis()
            )
            if (snapshots.record(snapSuspend)) {
                val suspendRes = EngineShellHelpers.normalizeShellFailure(adb.exec("pm suspend --user 0 $cleanPkg"))
                if (suspendRes.isSuccess) {
                    return suspendRes
                }
                snapshots.remove(snapSuspend)
                lastError = suspendRes
            }
        }
        return lastError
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
        val res = EngineShellHelpers.normalizeShellFailure(adb.exec("pm suspend --user 0 $cleanPkg"))
        if (!res.isSuccess) {
            snapshots.remove(snap)
        }
        return res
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
            val prevBucket = queryStandbyBucket(cleanPkg) ?: "active"
            val prevAppOp = queryRunAnyAppOpMode(cleanPkg) ?: "allow"
            val snap = SnapshotEntry(
                id = "standby_$cleanPkg",
                type = "app_standby",
                target = cleanPkg,
                previousValue = "$prevBucket|$prevAppOp",
                timestamp = System.currentTimeMillis()
            )
            if (!snapshots.record(snap)) {
                return ShellResult(-1, "", "Không thể lưu Snapshot hoàn tác.")
            }
            val res = EngineShellHelpers.normalizeShellFailure(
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
        val restoreRes = EngineShellHelpers.normalizeShellFailure(
            adb.execBatch(
                listOf(
                    "am set-standby-bucket $cleanPkg $bucket",
                    "cmd appops set $cleanPkg RUN_ANY_IN_BACKGROUND $appOpsMode"
                )
            )
        )
        if (restoreRes.isSuccess) {
            snapshots.remove(SnapshotEntry("standby_$cleanPkg", "app_standby", cleanPkg, "", 0L))
        }
        return restoreRes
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
        return EngineShellHelpers.normalizeShellFailure(adb.exec("cmd appops set $cleanPkg ACCESS_RESTRICTED_SETTINGS allow"))
    }

    private suspend fun queryStandbyBucket(pkg: String): String? {
        val res = adb.exec("am get-standby-bucket $pkg")
        if (!res.isSuccess) return null
        val raw = res.output.trim().lowercase()
        return when (raw) {
            "5", "10", "active" -> "active"
            "20", "working_set" -> "working_set"
            "30", "frequent" -> "frequent"
            "40", "rare" -> "rare"
            "45", "restricted" -> "restricted"
            else -> raw.takeIf { SafetyGate.isValidStandbyBucket(it) }
        }
    }

    private suspend fun queryRunAnyAppOpMode(pkg: String): String? {
        val res = adb.exec("cmd appops get $pkg RUN_ANY_IN_BACKGROUND")
        if (!res.isSuccess) return null
        val raw = res.output.lowercase()
        return when {
            raw.contains("ignore") -> "ignore"
            raw.contains("deny") -> "deny"
            raw.contains("allow") -> "allow"
            raw.contains("default") -> "default"
            else -> null
        }
    }
}
