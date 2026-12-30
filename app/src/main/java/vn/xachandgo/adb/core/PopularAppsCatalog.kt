package vn.xachandgo.adb.core

import java.util.Locale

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
        PopularAppEntry("jp.naver.line.android", "LINE", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.kakao.talk", "KakaoTalk", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.tencent.mm", "WeChat", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("org.thoughtcrime.securesms", "Signal", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("vn.com.vng.zalopay", "ZaloPay", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.VCB", "Vietcombank", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("vn.com.techcombank.bb.app", "Techcombank", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.mbmobile", "MB Bank", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.vnpay.bidv", "BIDV SmartBanking", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("mobile.acb.com.vn", "ACB ONE", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.tpb.mb.gprsandroid", "TPBank", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.vnpay.vpbankonline", "VPBank NEO", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("xyz.be.cake", "Cake", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.vietinbank.ipay", "VietinBank iPay", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.vnpay.Agribank3g", "Agribank Plus", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.sacombank.ewallet", "Sacombank Pay", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.vib.myvib2", "MyVIB", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.vnpay.hdbank", "HDBank", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("vn.shb.mbanking", "SHB Mobile", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("vn.com.msb.smartBanking", "MSB mBank", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.ocb.omni", "OCB OMNI", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("vn.com.seabank.mb1", "SeAMobile", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.vnpay.EximBankOmni", "Eximbank EDigi", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("vn.com.lpb.lienviet24h", "LPBank", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.airpay.vn", "ShopeePay", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.bplus.vtpay", "Viettel Money", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("vnptpay.vnptmedia.vnpt.com.vnptpay", "VNPT Money", PopularAppCategory.MESSAGING_NOTIFY),
        PopularAppEntry("com.shopee.vn", "Shopee", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.lazada.android", "Lazada", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("vn.tiki.app.tikiandroid", "Tiki", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.ss.android.ugc.trill", "TikTok", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.zhiliaoapp.musically", "TikTok Global", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.zhiliaoapp.musically.go", "TikTok Lite", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.einnovation.temu", "Temu", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.zzkko", "SHEIN", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.grabtaxi.passenger", "Grab", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.be.user", "be", PopularAppCategory.BACKGROUND_BATTERY_HOG),
        PopularAppEntry("com.gojek.app", "Gojek", PopularAppCategory.BACKGROUND_BATTERY_HOG)
    )

    private val LABEL_MAP: Map<String, String> = ENTRIES.associate { it.pkg to it.label }

    fun displayNameFor(pkg: String): String =
        LABEL_MAP[pkg.trim()] ?: pkg.trim().substringAfterLast('.')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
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

    /**
     * Automatically detects installed messaging, work, email, and important notification apps
     * on the connected phone so Notification Delay Fix can whitelist them without manual input.
     */
    fun autoDetectNotificationPackages(
        installedPackages: Set<String>,
        thirdPartyPackages: Set<String> = emptySet(),
        disabledPackages: Set<String> = emptySet()
    ): Set<String> {
        if (installedPackages.isEmpty()) return emptySet()
        val blocked = disabledPackages + ENTRIES
            .filter { it.category == PopularAppCategory.BACKGROUND_BATTERY_HOG }
            .map { it.pkg }
            .toSet()

        val catalogMatches = ENTRIES
            .asSequence()
            .filter { it.category == PopularAppCategory.MESSAGING_NOTIFY }
            .map { it.pkg }
            .filter { it in installedPackages && it !in blocked }
            .toSet()

        val heuristicMatches = thirdPartyPackages
            .asSequence()
            .filter { it in installedPackages && it !in blocked }
            .filter { pkg ->
                val lower = pkg.lowercase(Locale.ROOT)
                AUTO_DETECT_NOTIFY_TOKENS.any { token -> lower.contains(token) } ||
                    AUTO_DETECT_SPECIFIC_PATTERNS.any { pattern -> lower.contains(pattern) }
            }
            .toSet()

        return catalogMatches + heuristicMatches
    }

    private val AUTO_DETECT_NOTIFY_TOKENS = listOf(
        "zalo", "messenger", "telegram", "whatsapp", "viber", "discord",
        "outlook", "slack", "wechat", "tencent.mm", "kakao",
        "securesms", "line.android", "zalopay", "vnid",
        "vneid", "skype", "gmail", "techcombank", "mbmobile",
        "bidv", "vpbank", "tpb.mb", "acb.com",
        "vietcombank", "vietinbank", "agribank", "sacombank",
        "hdbank", "myvib", "viettelmoney", "seabank", "eximbank",
        "vnptpay"
    )

    // Tighter package-qualified patterns to avoid false positives like camera.zoom, signalmeter, cake recipes, etc.
    private val AUTO_DETECT_SPECIFIC_PATTERNS = listOf(
        "microsoft.teams",
        "us.zoom.",
        "mservice.momo",
        ".momotransfer",
        "be.cake",
        "signal.app",
        "org.thoughtcrime.securesms",
        "com.vcb",
        "shb.mbanking",
        "msb.smartbanking",
        "ocb.omni",
        "lpb.lienviet24h",
        "airpay.vn",
        "bplus.vtpay"
    )

    private val DEFAULT_MESSAGING_FALLBACK = setOf(
        "com.zing.zalo",
        "com.facebook.orca",
        "org.telegram.messenger",
        "com.google.android.gm"
    )
}
