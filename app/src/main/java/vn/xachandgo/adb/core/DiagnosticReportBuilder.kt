package vn.xachandgo.adb.core

import android.content.Context
import android.net.Uri
import vn.xachandgo.adb.BuildConfig
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.MainUiState
import java.io.File

/**
 * Builds sanitized diagnostic reports and pre-filled GitHub Issue URLs
 * targeting .github/ISSUE_TEMPLATE/bug_report.yml on Tiendat99/XachAndGo.
 */
object DiagnosticReportBuilder {

    private val PAIR_COMMAND_REGEX = Regex("(PAIR:\\d+:)(\\d+)")
    private val ADB_PAIR_CMD_REGEX = Regex("(?i)(adb\\s+pair\\s+\\S+:\\d+\\s+)(\\d{3}[\\s-]?\\d{3})\\b")
    private val CODE_DIGIT_REGEX = Regex(
        "(?i)\\b(code|passcode|pin|otp|mã\\s*(?:ghép\\s*đôi|xác\\s*(?:thực|nhận))?|pairing)(\\s*[:=]?\\s*)(?:\\d{6}|\\d{3}[\\s-]\\d{3})\\b"
    )
    private val PAIRING_CONTEXT_CODE_REGEX = Regex(
        "(?i)(?<![\\p{L}\\d_])(pair(?:ing)?|ghép\\s*(?:đôi|nối))([^\\n\\r]{0,32}?)(?<![\\p{L}\\d_])(?:\\d{6}|\\d{3}[\\s-]\\d{3})(?![\\p{L}\\d_])"
    )
    private val LOCAL_IP_PORT_REGEX = Regex(
        "\\b(?:localhost|192\\.168\\.\\d{1,3}\\.\\d{1,3}|10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|172\\.(?:1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3}|127\\.0\\.0\\.1)(?::\\d{1,5})?\\b",
        RegexOption.IGNORE_CASE
    )
    private const val IPV4_OCTET = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)"
    private val PUBLIC_IPV4_PORT_REGEX = Regex(
        "(?<![\\d.])(?:$IPV4_OCTET\\.){3}$IPV4_OCTET(?::\\d{1,5})?(?![\\d.])"
    )
    private val VERSION_LABEL_PREFIX_REGEX = Regex(
        "(?i)(?:\\bv|(?:^|[^\\p{L}\\d_])(?:version|ver|build|code|release)[\\s:=]+)$"
    )
    private const val IPV6_CORE =
        "(?:" +
            "(?:[0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}" +
            "|(?:[0-9a-fA-F]{1,4}:){1,6}:[0-9a-fA-F]{1,4}(?::[0-9a-fA-F]{1,4}){0,5}" +
            "|(?:[0-9a-fA-F]{1,4}:){1,7}:" +
            "|::[fF]{4}:(?:$IPV4_OCTET\\.){3}$IPV4_OCTET" +
            "|::(?:[0-9a-fA-F]{1,4}:){0,6}[0-9a-fA-F]{1,4}" +
        ")(?:%[A-Za-z0-9_.-]+)?"
    private val BRACKETED_IPV6_REGEX = Regex("\\[$IPV6_CORE\\](?::\\d{1,5})?")
    private val IPV6_REGEX = Regex("(?<![A-Za-z0-9_:])$IPV6_CORE(?![A-Za-z0-9_])")
    private val MDNS_SERIAL_REGEX = Regex("\\badb-[A-Za-z0-9._-]+(?:\\._adb-tls-(?:pairing|connect)\\._tcp)?")
    private val SENSITIVE_APP_PACKAGES = listOf(
        "vnptpay.vnptmedia.vnpt.com.vnptpay",
        "com.google.android.apps.authenticator2",
        "vn.com.techcombank.bb.app",
        "com.mservice.momotransfer",
        "vn.com.msb.smartBanking",
        "com.vnpay.vpbankonline",
        "com.vnpay.EximBankOmni",
        "com.tpb.mb.gprsandroid",
        "vn.com.lpb.lienviet24h",
        "com.sacombank.ewallet",
        "com.vnpay.Agribank3g",
        "com.vietinbank.ipay",
        "vn.com.seabank.mb1",
        "vn.com.vng.zalopay",
        "mobile.acb.com.vn",
        "com.vnpay.hdbank",
        "vn.shb.mbanking",
        "com.authy.authy",
        "com.vib.myvib2",
        "com.vnpay.bidv",
        "com.bplus.vtpay",
        "com.airpay.vn",
        "com.mbmobile",
        "com.ocb.omni",
        "xyz.be.cake",
        "com.vnid",
        "com.VCB"
    ).sortedByDescending { it.length }
    private val SENSITIVE_PACKAGE_REGEX = Regex(
        "(?i)(?<![A-Za-z0-9_.])(?:" + SENSITIVE_APP_PACKAGES.joinToString("|") { Regex.escape(it) } + ")(?![A-Za-z0-9_]|\\.[A-Za-z0-9_])"
    )
    private const val MAX_URL_LOG_CHARS = 2600
    private const val MAX_GITHUB_URL_LENGTH = 7500
    private const val TRUNCATION_NOTICE = "\n... [truncated; full report copied to clipboard]"

    fun sanitizeText(raw: String): String {
        var cleaned = PAIR_COMMAND_REGEX.replace(raw, "$1***")
        cleaned = ADB_PAIR_CMD_REGEX.replace(cleaned, "$1***")
        cleaned = CODE_DIGIT_REGEX.replace(cleaned) { match ->
            val label = match.groupValues[1]
            val separator = match.groupValues[2].ifEmpty { " " }
            "$label$separator***"
        }
        cleaned = PAIRING_CONTEXT_CODE_REGEX.replace(cleaned) { match ->
            val label = match.groupValues[1]
            val between = match.groupValues[2]
            "$label$between***"
        }
        cleaned = MDNS_SERIAL_REGEX.replace(cleaned, "adb-***")
        cleaned = SENSITIVE_PACKAGE_REGEX.replace(cleaned, "<sensitive-app>")
        cleaned = LOCAL_IP_PORT_REGEX.replace(cleaned, "<local-ip>")
        cleaned = BRACKETED_IPV6_REGEX.replace(cleaned, "<ipv6>")
        cleaned = IPV6_REGEX.replace(cleaned, "<ipv6>")
        cleaned = PUBLIC_IPV4_PORT_REGEX.replace(cleaned) { match ->
            val before = cleaned.substring(maxOf(0, match.range.first - 20), match.range.first)
            if (!match.value.contains(':') && VERSION_LABEL_PREFIX_REGEX.containsMatchIn(before)) {
                match.value
            } else {
                "<ip>"
            }
        }
        return cleaned
    }

    fun buildFullReport(state: MainUiState, userNote: String = ""): String = buildString {
        appendLine("=== Xach & Go Diagnostic Report ===")
        appendLine("App Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
        appendLine(
            "Device: ${state.device.manufacturer} / ${state.device.brand} / ${state.device.model} " +
                "(${if (state.device.isTablet) "Tablet" else "Phone"})"
        )
        appendLine(
            "Android: SDK ${state.device.sdkInt}, first_api_level=${state.device.firstApiLevel}, " +
                "2020+=${state.device.isYear2020OrNewer}, ROM=${state.device.romRegion}"
        )
        appendLine("GMS: hasGms=${state.device.hasGms}, isSystemApp=${state.device.isGmsSystemApp}")
        appendLine(
            "Driver: id=${state.driver?.id ?: "none"}, fromCache=${state.driver?.fromCache ?: false}, " +
                "status=${sanitizeText(state.driverStatus)}"
        )
        appendLine("ADB Connected: ${state.isAdbConnected} (${sanitizeText(state.adbStatusMessage)})")
        state.activeError?.let { err ->
            appendLine("Active Error: [${err.source}] ${sanitizeText(err.title)} -> ${sanitizeText(err.message)}")
        }
        if (userNote.isNotBlank()) {
            appendLine("User Description: ${sanitizeText(userNote.trim())}")
        }
        appendLine()
        appendLine("--- Feature Statuses ---")
        FeatureId.entries.forEach { fid ->
            val st = state.featureStatuses[fid]
            appendLine("${fid.name}: ${st?.phase?.name ?: "NOT_APPLIED"} (${sanitizeText(st?.detail.orEmpty())})")
        }
        state.driver?.tweaks?.forEach { tw ->
            val st = state.tweakStatuses[tw.id]
            appendLine("TWEAK:${tw.id}: ${st?.phase?.name ?: "NOT_APPLIED"} (${sanitizeText(st?.detail.orEmpty())})")
        }
        appendLine(
            "Packages: installed=${state.installedPackages.size}, disabled=${state.disabledPackages.size}, " +
                "uninstalledU0=${state.uninstalledUser0Packages.size}, frozen=${state.frozenPackages.size}, " +
                "restricted=${state.restrictedPackages.size}"
        )
        appendLine("Snapshots: ${state.snapshots.size}")
        appendLine()
        appendLine("--- Execution Logs (newest first) ---")
        if (state.logEntries.isEmpty() && state.logs.isEmpty()) {
            appendLine("(no logs)")
        } else if (state.logEntries.isNotEmpty()) {
            state.logEntries.forEach { entry ->
                appendLine(sanitizeText(entry.formattedLine()))
            }
        } else {
            state.logs.forEach { line ->
                appendLine(sanitizeText(line))
            }
        }
    }.trimEnd()

    fun buildGitHubIssueUrl(
        state: MainUiState,
        userNote: String = "",
        stepsToReproduce: String = "",
        githubRepo: String = BuildConfig.GITHUB_REPO
    ): String {
        val candidateRepo = githubRepo.trim().trim('/')
        val cleanRepo = if (GitHubUpdateChecker.isValidGithubRepo(candidateRepo)) {
            candidateRepo
        } else {
            "Tiendat99/XachAndGo"
        }
        val errorTitle = state.activeError?.title?.takeIf { it.isNotBlank() }
            ?: "Báo lỗi trên ${state.device.manufacturer} ${state.device.model}".trim()
        val title = "[Bug]: ${sanitizeText(errorTitle).take(90)}"

        val description = buildString {
            if (userNote.isNotBlank()) {
                appendLine(sanitizeText(userNote.trim()))
            }
            state.activeError?.let { err ->
                if (isNotEmpty()) appendLine()
                appendLine("Error: ${sanitizeText(err.title)}")
                appendLine("Detail: ${sanitizeText(err.message)}")
            }
            if (isEmpty()) {
                append("Issue encountered while using Xach & Go.")
            }
        }.trim()

        val steps = sanitizeText(stepsToReproduce.trim()).ifBlank {
            "1. Open Xach & Go on ${state.device.model}\n2. Connect Wireless ADB (${if (state.isAdbConnected) "Connected" else "Disconnected"})\n3. Observe error / execution log"
        }

        val deviceSummary = "${state.device.manufacturer} ${state.device.model} " +
            "(ROM ${state.device.romRegion}, Android SDK ${state.device.sdkInt}, " +
            "first_api_level=${state.device.firstApiLevel}, app v${BuildConfig.VERSION_NAME})"
        val driverSummary = state.driver?.let { "${it.id} (${if (it.fromCache) "cache" else "remote"})" }
            ?: "none (${sanitizeText(state.driverStatus).take(60)})"

        val basePrefix = "https://github.com/$cleanRepo/issues/new?"
        val fullReport = buildFullReport(state, userNote)

        fun composeUrl(logsText: String): String {
            val params = listOf(
                "template" to "bug_report.yml",
                "title" to title,
                "description" to description,
                "steps" to steps,
                "device" to deviceSummary,
                "driver" to driverSummary,
                "logs" to logsText
            ).joinToString("&") { (key, value) ->
                "${Uri.encode(key)}=${Uri.encode(value)}"
            }
            return basePrefix + params
        }

        val initialLogs = if (fullReport.length > MAX_URL_LOG_CHARS) {
            fullReport.take(MAX_URL_LOG_CHARS) + TRUNCATION_NOTICE
        } else {
            fullReport
        }
        var url = composeUrl(initialLogs)
        if (url.length <= MAX_GITHUB_URL_LENGTH) return url

        // Binary-search largest log prefix that fits inside MAX_GITHUB_URL_LENGTH after URL encoding.
        var low = 0
        var high = minOf(fullReport.length, MAX_URL_LOG_CHARS)
        var best = composeUrl(TRUNCATION_NOTICE.trimStart())
        while (low <= high) {
            val mid = (low + high) ushr 1
            val candidate = composeUrl(fullReport.take(mid) + TRUNCATION_NOTICE)
            if (candidate.length <= MAX_GITHUB_URL_LENGTH) {
                best = candidate
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        url = best
        return if (url.length <= MAX_GITHUB_URL_LENGTH) url else url.take(MAX_GITHUB_URL_LENGTH)
    }

    fun writeReportFile(context: Context, report: String): File? = runCatching {
        val dir = File(context.applicationContext.cacheDir, "logs").apply { mkdirs() }
        val file = File(dir, "xach-and-go-diagnostic.txt")
        file.writeText(report, Charsets.UTF_8)
        file
    }.getOrNull()
}
