package vn.xachandgo.adb.core

import org.json.JSONArray
import org.json.JSONObject
import vn.xachandgo.adb.BuildConfig
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.MainUiState
import vn.xachandgo.adb.ui.OptimizationPreset
import java.util.Locale

enum class AppGroupContext(val code: String) {
    NOTIFY_KEEP_ALIVE("notify_keep_alive"),
    BATTERY_RESTRICT("battery_restrict");

    companion object {
        fun fromCode(raw: String?): AppGroupContext = when (raw?.trim()?.lowercase(Locale.ROOT)) {
            BATTERY_RESTRICT.code -> BATTERY_RESTRICT
            else -> NOTIFY_KEEP_ALIVE
        }
    }
}

data class SavedAppGroup(
    val id: String,
    val name: String,
    val context: AppGroupContext,
    val packages: List<String>,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class ExportedConfigProfile(
    val schemaVersion: Int = ConfigProfileManager.SCHEMA_VERSION,
    val appVersion: String = BuildConfig.VERSION_NAME,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val profileName: String = "",
    val manufacturer: String = "",
    val model: String = "",
    val romRegion: String = "",
    val driverId: String = "",
    val selectedPreset: String = OptimizationPreset.RECOMMENDED.name,
    val includeArtInOneTap: Boolean = false,
    val privateDnsHost: String = "",
    val animationScale: String = "",
    val refreshRateMinHz: String = "",
    val refreshRatePeakHz: String = "",
    val disableWindowBlurs: Boolean? = null,
    val aggressiveDoze: Boolean? = null,
    val ramExpandSize: String = "",
    val captivePortalMode: String = "",
    val forceLocaleVi: Boolean = false,
    val appliedDriverTweakIds: List<String> = emptyList(),
    val notificationPackages: List<String> = emptyList(),
    val disabledPackages: List<String> = emptyList(),
    val frozenPackages: List<String> = emptyList(),
    val restrictedPackages: List<String> = emptyList(),
    val savedAppGroups: List<SavedAppGroup> = emptyList()
)

sealed interface ProfileParseResult {
    data class Valid(
        val profile: ExportedConfigProfile,
        val warnings: List<String> = emptyList()
    ) : ProfileParseResult

    data class Invalid(val reason: String) : ProfileParseResult
}

/**
 * Serializes and validates contextual app package lists and shareable JSON configuration profiles
 * with fail-closed SafetyGate checks.
 */
object ConfigProfileManager {
    const val SCHEMA_VERSION = 1
    const val MAX_PROFILE_BYTES = 256 * 1024 // 256 KB UTF-8
    private val TWEAK_ID_REGEX = Regex("^[a-z][a-z0-9_]{1,47}$")

    fun encodeAppGroups(groups: List<SavedAppGroup>): String =
        encodeAppGroupsJsonArray(groups).toString()

    private fun encodeAppGroupsJsonArray(groups: List<SavedAppGroup>): JSONArray {
        val arr = JSONArray()
        groups.forEach { group ->
            val validPkgs = group.packages.map { it.trim() }
                .filter { SafetyGate.isValidPackageName(it) }
                .distinct()
            if (group.name.isNotBlank() && validPkgs.isNotEmpty()) {
                arr.put(
                    JSONObject().apply {
                        put("id", group.id)
                        put("name", group.name.trim())
                        put("context", group.context.code)
                        put("packages", JSONArray(validPkgs))
                        put("updatedAtMs", group.updatedAtMs)
                    }
                )
            }
        }
        return arr
    }

    fun decodeAppGroups(raw: String?): List<SavedAppGroup> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    val context = AppGroupContext.fromCode(obj.optString("context"))
                    val pkgsArr = obj.optJSONArray("packages") ?: continue
                    val pkgs = buildList {
                        for (j in 0 until pkgsArr.length()) {
                            val pkg = pkgsArr.optString(j).trim()
                            if (SafetyGate.isValidPackageName(pkg)) add(pkg)
                        }
                    }.distinct()
                    if (id.isNotBlank() && name.isNotBlank() && pkgs.isNotEmpty()) {
                        add(
                            SavedAppGroup(
                                id = id,
                                name = name,
                                context = context,
                                packages = pkgs,
                                updatedAtMs = obj.optLong("updatedAtMs", 0L)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun exportFromState(state: MainUiState, profileName: String? = null): String {
        val cleanName = profileName?.trim()?.takeIf { it.isNotBlank() }
            ?: "${state.device.manufacturer} ${state.device.model}".trim().ifBlank { "XachAndGo Profile" }

        val dnsApplied = state.featureStatuses[FeatureId.PRIVATE_DNS]?.phase == ApplyPhase.APPLIED
        val animApplied = state.featureStatuses[FeatureId.ANIMATION_SCALE]?.phase == ApplyPhase.APPLIED
        val refreshApplied = state.featureStatuses[FeatureId.REFRESH_RATE]?.phase == ApplyPhase.APPLIED
        val blurApplied = state.featureStatuses[FeatureId.DISABLE_WINDOW_BLURS]?.phase == ApplyPhase.APPLIED
        val dozeApplied = state.featureStatuses[FeatureId.AGGRESSIVE_DOZE]?.phase == ApplyPhase.APPLIED
        val ramApplied = state.featureStatuses[FeatureId.RAM_PLUS_OFF]?.phase == ApplyPhase.APPLIED
        val captiveApplied = state.featureStatuses[FeatureId.CAPTIVE_PORTAL_OFF]?.phase == ApplyPhase.APPLIED
        val localeApplied = state.featureStatuses[FeatureId.FORCE_LOCALE_VI]?.phase == ApplyPhase.APPLIED

        val parsedRefreshHz = if (refreshApplied) {
            val numeric = Regex("(\\d+(?:\\.\\d+)?)").find(state.activeRefreshRateLabel)?.groupValues?.getOrNull(1)
            numeric?.let { if ('.' in it) it else "$it.0" }.orEmpty()
        } else {
            ""
        }

        val notifPackages = (state.selectedNotifPackages + state.prioritizedPackages)
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) }
            .distinct()
            .sorted()

        val disabledPkgs = (state.disabledPackages + state.uninstalledUser0Packages)
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) && it !in ProtectedPackages.ESSENTIAL_PROTECTED }
            .distinct()
            .sorted()

        val frozenPkgs = state.frozenPackages
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) && it !in ProtectedPackages.ESSENTIAL_PROTECTED }
            .distinct()
            .sorted()

        val restrictedPkgs = state.restrictedPackages
            .map { it.trim() }
            .filter { SafetyGate.isValidPackageName(it) && it !in ProtectedPackages.ESSENTIAL_PROTECTED }
            .distinct()
            .sorted()

        val appliedTweaks = state.applicableTweaks
            .filter { state.tweakStatuses[it.id]?.phase == ApplyPhase.APPLIED }
            .map { it.id }

        val profile = ExportedConfigProfile(
            schemaVersion = SCHEMA_VERSION,
            appVersion = BuildConfig.VERSION_NAME,
            exportedAtMs = System.currentTimeMillis(),
            profileName = cleanName,
            manufacturer = state.device.manufacturer,
            model = state.device.model,
            romRegion = state.device.romRegion.name,
            driverId = state.driver?.id.orEmpty(),
            selectedPreset = state.selectedPreset.name,
            includeArtInOneTap = state.includeArtInOneTap,
            privateDnsHost = if (dnsApplied && SafetyGate.isValidDnsHostname(state.activeDnsHost)) state.activeDnsHost.trim() else "",
            animationScale = if (animApplied && SafetyGate.isValidAnimationScale(state.activeAnimationScale)) state.activeAnimationScale.trim() else "",
            refreshRateMinHz = parsedRefreshHz,
            refreshRatePeakHz = parsedRefreshHz,
            disableWindowBlurs = if (blurApplied) true else null,
            aggressiveDoze = if (dozeApplied) true else null,
            ramExpandSize = if (ramApplied) "0" else "",
            captivePortalMode = if (captiveApplied) "0" else "",
            forceLocaleVi = localeApplied,
            appliedDriverTweakIds = appliedTweaks,
            notificationPackages = notifPackages,
            disabledPackages = disabledPkgs,
            frozenPackages = frozenPkgs,
            restrictedPackages = restrictedPkgs,
            savedAppGroups = state.savedAppGroups
        )

        return JSONObject().apply {
            put("schemaVersion", profile.schemaVersion)
            put("appVersion", profile.appVersion)
            put("exportedAtMs", profile.exportedAtMs)
            put("profileName", profile.profileName)
            put("manufacturer", profile.manufacturer)
            put("model", profile.model)
            put("romRegion", profile.romRegion)
            put("driverId", profile.driverId)
            put("selectedPreset", profile.selectedPreset)
            put("includeArtInOneTap", profile.includeArtInOneTap)
            put("privateDnsHost", profile.privateDnsHost)
            put("animationScale", profile.animationScale)
            put("refreshRateMinHz", profile.refreshRateMinHz)
            put("refreshRatePeakHz", profile.refreshRatePeakHz)
            if (profile.disableWindowBlurs != null) put("disableWindowBlurs", profile.disableWindowBlurs)
            if (profile.aggressiveDoze != null) put("aggressiveDoze", profile.aggressiveDoze)
            put("ramExpandSize", profile.ramExpandSize)
            put("captivePortalMode", profile.captivePortalMode)
            put("forceLocaleVi", profile.forceLocaleVi)
            put("appliedDriverTweakIds", JSONArray(profile.appliedDriverTweakIds))
            put("notificationPackages", JSONArray(profile.notificationPackages))
            put("disabledPackages", JSONArray(profile.disabledPackages))
            put("frozenPackages", JSONArray(profile.frozenPackages))
            put("restrictedPackages", JSONArray(profile.restrictedPackages))
            put("savedAppGroups", encodeAppGroupsJsonArray(profile.savedAppGroups))
        }.toString(2)
    }

    fun parseAndValidate(
        jsonText: String,
        targetDevice: DeviceInfo? = null,
        targetDriver: OemDriver? = null
    ): ProfileParseResult {
        if (jsonText.toByteArray(Charsets.UTF_8).size > MAX_PROFILE_BYTES) {
            return ProfileParseResult.Invalid(
                "Nội dung cấu hình vượt quá giới hạn an toàn (${MAX_PROFILE_BYTES / 1024} KB)."
            )
        }
        val trimmed = jsonText.trim()
        if (trimmed.isEmpty()) {
            return ProfileParseResult.Invalid("Nội dung cấu hình JSON đang trống.")
        }
        val obj = runCatching { JSONObject(trimmed) }.getOrElse {
            return ProfileParseResult.Invalid("JSON không hợp lệ: ${it.message ?: "lỗi cú pháp"}")
        }
        val schema = obj.optInt("schemaVersion", -1)
        if (schema != SCHEMA_VERSION) {
            return ProfileParseResult.Invalid("Phiên bản schema cấu hình không được hỗ trợ (schemaVersion=$schema).")
        }

        val warnings = mutableListOf<String>()
        val sourceDriverId = obj.optString("driverId").trim()
        val sourceRegion = obj.optString("romRegion").trim()
        if (targetDriver != null && sourceDriverId.isNotBlank() && !sourceDriverId.equals(targetDriver.id, ignoreCase = true)) {
            warnings += "Hồ sơ nguồn ($sourceDriverId) khác máy hiện tại (${targetDriver.id}); gói rác không khớp sẽ được bỏ qua an toàn."
        }
        if (targetDevice != null && sourceRegion.isNotBlank() && !sourceRegion.equals(targetDevice.romRegion.name, ignoreCase = true)) {
            warnings += "Vùng ROM nguồn ($sourceRegion) khác máy hiện tại (${targetDevice.romRegion.name})."
        }

        val rawPreset = obj.optString("selectedPreset", OptimizationPreset.RECOMMENDED.name).trim()
        val presetName = OptimizationPreset.entries.firstOrNull { it.name.equals(rawPreset, ignoreCase = true) }?.name
            ?: OptimizationPreset.RECOMMENDED.name

        val rawDns = obj.optString("privateDnsHost").trim()
        val safeDns = if (rawDns.isNotBlank()) {
            if (SafetyGate.isValidDnsHostname(rawDns)) rawDns else {
                warnings += "Bỏ qua DNS không hợp lệ: $rawDns"
                ""
            }
        } else ""

        val rawAnim = obj.optString("animationScale").trim()
        val safeAnim = if (rawAnim.isNotBlank()) {
            if (SafetyGate.isValidAnimationScale(rawAnim)) rawAnim else {
                warnings += "Bỏ qua tỉ lệ hiệu ứng không hợp lệ: $rawAnim"
                ""
            }
        } else ""

        val rawMinHz = obj.optString("refreshRateMinHz").trim()
        val rawPeakHz = obj.optString("refreshRatePeakHz").trim()
        val (safeMinHz, safePeakHz) = if (rawPeakHz.isNotBlank()) {
            val minCandidate = rawMinHz.ifBlank { rawPeakHz }
            if (SafetyGate.isValidRefreshRate(minCandidate) && SafetyGate.isValidRefreshRate(rawPeakHz)) {
                minCandidate to rawPeakHz
            } else {
                warnings += "Bỏ qua tần số quét không hợp lệ: $rawPeakHz"
                "" to ""
            }
        } else "" to ""

        val rawRam = obj.optString("ramExpandSize").trim()
        val safeRam = if (rawRam.isNotBlank()) {
            if (SafetyGate.isValidTweakSetting("global", "ram_expand_size", rawRam)) rawRam else {
                warnings += "Bỏ qua ram_expand_size không hợp lệ: $rawRam"
                ""
            }
        } else ""

        val rawCaptive = obj.optString("captivePortalMode").trim()
        val safeCaptive = if (rawCaptive.isNotBlank()) {
            if (SafetyGate.isValidTweakSetting("global", "captive_portal_mode", rawCaptive)) rawCaptive else {
                warnings += "Bỏ qua captive_portal_mode không hợp lệ: $rawCaptive"
                ""
            }
        } else ""

        val disableBlurs = if (obj.has("disableWindowBlurs") && !obj.isNull("disableWindowBlurs")) {
            obj.optBoolean("disableWindowBlurs")
        } else null

        val aggressiveDoze = if (obj.has("aggressiveDoze") && !obj.isNull("aggressiveDoze")) {
            obj.optBoolean("aggressiveDoze")
        } else null

        val tweakIds = readStringArray(obj.optJSONArray("appliedDriverTweakIds"))
            .filter { TWEAK_ID_REGEX.matches(it) }
            .distinct()

        val blockedPackages = ProtectedPackages.ESSENTIAL_PROTECTED + targetDriver?.protectedPackages.orEmpty()
        val notifPkgs = readValidPackageArray(
            arr = obj.optJSONArray("notificationPackages"),
            blockedPackages = emptySet()
        )
        val disabledPkgs = readValidPackageArray(
            arr = obj.optJSONArray("disabledPackages"),
            blockedPackages = blockedPackages,
            fieldLabel = "disabledPackages",
            warnings = warnings
        )
        val frozenPkgs = readValidPackageArray(
            arr = obj.optJSONArray("frozenPackages"),
            blockedPackages = blockedPackages,
            fieldLabel = "frozenPackages",
            warnings = warnings
        )
        val restrictedPkgs = readValidPackageArray(
            arr = obj.optJSONArray("restrictedPackages"),
            blockedPackages = blockedPackages,
            fieldLabel = "restrictedPackages",
            warnings = warnings
        )
        val savedGroups = decodeAppGroups(obj.optJSONArray("savedAppGroups")?.toString())

        val profile = ExportedConfigProfile(
            schemaVersion = SCHEMA_VERSION,
            appVersion = obj.optString("appVersion").trim(),
            exportedAtMs = obj.optLong("exportedAtMs", 0L),
            profileName = obj.optString("profileName").trim().ifBlank { "Imported Profile" },
            manufacturer = obj.optString("manufacturer").trim(),
            model = obj.optString("model").trim(),
            romRegion = sourceRegion,
            driverId = sourceDriverId,
            selectedPreset = presetName,
            includeArtInOneTap = obj.optBoolean("includeArtInOneTap", false),
            privateDnsHost = safeDns,
            animationScale = safeAnim,
            refreshRateMinHz = safeMinHz,
            refreshRatePeakHz = safePeakHz,
            disableWindowBlurs = disableBlurs,
            aggressiveDoze = aggressiveDoze,
            ramExpandSize = safeRam,
            captivePortalMode = safeCaptive,
            forceLocaleVi = obj.optBoolean("forceLocaleVi", false),
            appliedDriverTweakIds = tweakIds,
            notificationPackages = notifPkgs,
            disabledPackages = disabledPkgs,
            frozenPackages = frozenPkgs,
            restrictedPackages = restrictedPkgs,
            savedAppGroups = savedGroups
        )
        return ProfileParseResult.Valid(profile = profile, warnings = warnings)
    }

    private fun readStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotBlank()) add(item)
            }
        }
    }

    private fun readValidPackageArray(
        arr: JSONArray?,
        blockedPackages: Set<String>,
        fieldLabel: String? = null,
        warnings: MutableList<String>? = null
    ): List<String> {
        val raw = readStringArray(arr)
        val filteredProtected = mutableListOf<String>()
        val result = buildList {
            for (pkg in raw) {
                if (!SafetyGate.isValidPackageName(pkg)) continue
                if (pkg in blockedPackages) {
                    filteredProtected += pkg
                    continue
                }
                add(pkg)
            }
        }.distinct()
        if (filteredProtected.isNotEmpty() && fieldLabel != null && warnings != null) {
            warnings += "Đã lọc bỏ gói được bảo vệ khỏi $fieldLabel: ${filteredProtected.distinct().joinToString(", ")}"
        }
        return result
    }
}
