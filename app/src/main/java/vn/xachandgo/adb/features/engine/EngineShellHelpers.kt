package vn.xachandgo.adb.features

import vn.xachandgo.adb.adb.AdbShellGateway
import vn.xachandgo.adb.adb.ShellResult
import vn.xachandgo.adb.core.SafetyGate

internal object EngineShellHelpers {
    val VALID_PRIVATE_DNS_MODES = setOf("off", "opportunistic", "hostname")
    val VALID_APP_OPS_MODES = setOf("allow", "ignore", "deny", "default")
    val SAFE_LOCALE_LIST_REGEX = Regex(
        "^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*(,[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*)*$"
    )
    val VI_LOCALE_REGEX = Regex("^\\s*vi(?:[-_,]|$)", RegexOption.IGNORE_CASE)
    private val PHYS_DENSITY_REGEX = Regex("Physical density:\\s*(\\d+)")
    private val OVR_DENSITY_REGEX = Regex("Override density:\\s*(\\d+)")

    fun parseSettingsList(output: String): Map<String, String> = buildMap {
        output.lineSequence().forEach { line ->
            val eqIdx = line.indexOf('=')
            if (eqIdx > 0) {
                val key = line.substring(0, eqIdx).trim()
                val rawVal = line.substring(eqIdx + 1)
                if (key.isNotEmpty()) {
                    put(key, normalizeSettingValue(rawVal))
                }
            }
        }
    }

    suspend fun execSettingOrNull(adb: AdbShellGateway, command: String): String? {
        val res = adb.exec(command)
        return if (res.isSuccess) normalizeSettingValue(res.output) else null
    }

    suspend fun execIndependentCommands(adb: AdbShellGateway, commands: List<String>): ShellResult {
        if (commands.isEmpty()) return ShellResult(0, "")
        val outputs = mutableListOf<String>()
        val errors = mutableListOf<String>()
        for (cmd in commands) {
            val res = normalizeShellFailure(adb.exec(cmd))
            if (res.output.isNotBlank()) outputs += res.output.trim()
            if (!res.isSuccess) {
                errors += res.error.ifBlank { "Lỗi lệnh: $cmd" }
            }
        }
        val combinedOut = outputs.joinToString("\n")
        return if (errors.isEmpty()) {
            ShellResult(0, combinedOut)
        } else {
            ShellResult(-1, combinedOut, errors.joinToString("; "))
        }
    }

    fun parseWhitelistPackages(raw: String): Set<String> =
        raw.lineSequence()
            .flatMap { line -> line.split(',', ':').asSequence() }
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
            .toSet()

    fun parsePackageList(result: ShellResult): Set<String> {
        if (!result.isSuccess) return emptySet()
        return result.output.lineSequence()
            .map { it.trim().removePrefix("package:") }
            .filter { it.isNotBlank() }
            .toSet()
    }

    fun parseWmDensity(raw: String): Pair<Int?, Int?> {
        val phys = PHYS_DENSITY_REGEX.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val ovr = OVR_DENSITY_REGEX.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return phys to ovr
    }

    fun isDisableOrFreezeDenied(result: ShellResult): Boolean {
        val combined = "${result.error}\n${result.output}"
        return combined.contains("SecurityException", ignoreCase = true) ||
            combined.contains("Permission denial", ignoreCase = true) ||
            combined.contains("Cannot disable", ignoreCase = true) ||
            combined.contains("no root permission", ignoreCase = true) ||
            combined.contains("not allowed", ignoreCase = true) ||
            combined.contains("DELETE_FAILED", ignoreCase = true)
    }

    fun normalizeSettingValue(raw: String): String {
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

    fun normalizeShellFailure(result: ShellResult): ShellResult {
        val rawCombined = listOf(result.error, result.output)
            .filter { it.isNotBlank() }
            .joinToString("\n")
        val failureIndicators = listOf(
            "SecurityException",
            "Permission denial",
            "Cannot disable",
            "no root permission",
            "not allowed",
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
                        val remaining = trimmedError.lineSequence()
                            .filter { it.trim() != bestLine }
                            .joinToString("\n")
                        val promoted = if (remaining.isBlank()) bestLine else "$bestLine\n$remaining"
                        result.copy(error = promoted)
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
