package vn.xachandgo.adb.ui

import android.content.Context
import android.content.SharedPreferences
import vn.xachandgo.adb.core.ConfigProfileManager
import vn.xachandgo.adb.core.SavedAppGroup

/**
 * Encapsulates SharedPreferences persistence for UI preferences, notification selections,
 * saved app groups, and banking safe-lock state.
 */
internal class AppPrefsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun readLanguage(): AppLanguage =
        if (prefs.getString(KEY_LANGUAGE, AppLanguage.VI.code) == AppLanguage.EN.code) {
            AppLanguage.EN
        } else AppLanguage.VI

    fun saveLanguage(language: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, language.code).apply()
    }

    fun readThemeMode(): ThemeMode =
        ThemeMode.fromCode(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.code))

    fun saveThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.code).apply()
    }

    fun readNotifPackages(): Set<String> =
        prefs.getStringSet(KEY_NOTIF_PACKAGES, null)?.toSet() ?: PresetStepBuilder.DEFAULT_NOTIF_PACKAGES

    fun saveNotifPackages(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_NOTIF_PACKAGES, packages).apply()
    }

    fun readExcludedNotifPackages(): Set<String> =
        prefs.getStringSet(KEY_NOTIF_EXCLUDED_PACKAGES, null)?.toSet() ?: emptySet()

    fun saveNotifSelection(selected: Set<String>, excluded: Set<String>?) {
        prefs.edit().apply {
            putStringSet(KEY_NOTIF_PACKAGES, selected)
            if (excluded != null) putStringSet(KEY_NOTIF_EXCLUDED_PACKAGES, excluded)
        }.apply()
    }

    fun readIncludeArt(): Boolean = prefs.getBoolean(KEY_INCLUDE_ART, false)

    fun saveIncludeArt(includeArt: Boolean) {
        prefs.edit().putBoolean(KEY_INCLUDE_ART, includeArt).apply()
    }

    fun saveIncludeArtAndNotif(includeArt: Boolean, selected: Set<String>, excluded: Set<String>?) {
        prefs.edit().apply {
            putBoolean(KEY_INCLUDE_ART, includeArt)
            putStringSet(KEY_NOTIF_PACKAGES, selected)
            if (excluded != null) putStringSet(KEY_NOTIF_EXCLUDED_PACKAGES, excluded)
        }.apply()
    }

    fun readBankingSafeLock(): Boolean = prefs.getBoolean(KEY_BANKING_SAFE_LOCK, false)

    fun saveBankingSafeLock(locked: Boolean) {
        prefs.edit().putBoolean(KEY_BANKING_SAFE_LOCK, locked).apply()
    }

    fun readSavedAppGroups(): List<SavedAppGroup> =
        ConfigProfileManager.decodeAppGroups(prefs.getString(KEY_SAVED_APP_GROUPS, null))

    fun saveAppGroups(groups: List<SavedAppGroup>) {
        prefs.edit().putString(KEY_SAVED_APP_GROUPS, ConfigProfileManager.encodeAppGroups(groups)).apply()
    }

    companion object {
        const val PREFS_NAME = "xach_and_go_prefs"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_NOTIF_PACKAGES = "selected_notif_packages"
        private const val KEY_NOTIF_EXCLUDED_PACKAGES = "excluded_notif_packages"
        private const val KEY_SAVED_APP_GROUPS = "saved_app_groups"
        private const val KEY_INCLUDE_ART = "include_art_in_one_tap"
        private const val KEY_BANKING_SAFE_LOCK = "banking_safe_lock"
    }
}
