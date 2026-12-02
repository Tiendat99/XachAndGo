package vn.droidtune.adb.core

enum class PopularAppCategory {
    MESSAGING_NOTIFY,
    BACKGROUND_BATTERY_HOG
}

data class PopularAppEntry(
    val pkg: String,
    val label: String,
    val category: PopularAppCategory
)

/**
 * Curated catalog of common Vietnam & global apps so users can pick friendly app chips
 * instead of typing raw Android package IDs.
 */
object PopularAppsCatalog {

    val ENTRIES: List<PopularAppEntry> = listOf(
        PopularAppEntry("com.zing.zalo", "Zalo", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.facebook.orca", "Messenger", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.facebook.katana", "Facebook", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("org.telegram.messenger", "Telegram", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("org.telegram.messenger.web", "Telegram Web", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.whatsapp", "WhatsApp", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.viber.voip", "Viber", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.google.android.gm", "Gmail", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.microsoft.office.outlook", "Outlook", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.microsoft.teams", "Teams", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.discord", "Discord", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.instagram.android", "Instagram", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.instagram.barcelona", "Threads", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.slack", "Slack", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.mservice.momotransfer", "MoMo", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.vnid", "VNeID", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.shopee.vn", "Shopee", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.lazada.android", "Lazada", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("vn.tiki.app.tikiandroid", "Tiki", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.ss.android.ugc.trill", "TikTok", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.zhiliaoapp.musically", "TikTok Global", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.grabtaxi.passenger", "Grab", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.be.user", "be", PopularAppCategory.BACKGROUND_BATTERY_HOG)
    )

    private val LABEL_MAP: Map<String, String> = ENTRIES.associate { it.pkg to it.label }

    fun displayNameFor(pkg: String): String =
        LABEL_MAP[pkg.trim()] ?: pkg.trim().substringAfterLast('.')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            .ifBlank { pkg }

    fun messagingAppsOnDevice(installedPackages: Set<String>): List<PopularAppEntry> {
        val messaging = ENTRIES.filter { it.category == PopularAppCategory.MESSAGING_NOTIFY }
        return if (installedPackages.isEmpty()) {
            messaging.filter { it.pkg in DEFAULT_MESSAGING_FALLBACK }
        } else {
            messaging.filter { it.pkg in installedPackages }
                .ifEmpty { messaging.filter { it.pkg in DEFAULT_MESSAGING_FALLBACK } }
        }
    }

    private val DEFAULT_MESSAGING_FALLBACK = setOf(
        "com.zing.zalo",
        "com.facebook.orca",
        "org.telegram.messenger",
        "com.google.android.gm"
    )
}
