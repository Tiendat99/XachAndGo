package vn.xachandgo.adb.core

enum class JunkCategory {
    SAFE_BLOAT,
    HEURISTIC_AD_TELEMETRY,
    BATTERY_HOG
}

enum class JunkRecommendedAction {
    DISABLE_SAFE,
    FREEZE_SAFE,
    RESTRICT_BACKGROUND
}

data class DetectedJunkApp(
    val pkg: String,
    val label: String,
    val reasonVi: String,
    val reasonEn: String,
    val category: JunkCategory,
    val recommendedAction: JunkRecommendedAction,
    val fromDriver: Boolean = false
)

/**
 * Curated cross-OEM safe bloatware & heuristic junk detector aligned with UAD-NG safety tiers.
 * Strictly excludes core Android components, launchers, IMEs, Play Store/GMS, and banking/ID apps.
 */
object SmartJunkCatalog {

    val ESSENTIAL_PROTECTED_PACKAGES: Set<String> = ProtectedPackages.CORE_SYSTEM + setOf(
        "com.google.android.webview",
        "com.android.webview",
        "com.android.chrome",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.sohu.inputmethod.sogou.xiaomi",
        "com.baidu.input_mi",
        "com.iflytek.inputmethod.miui",
        "com.sec.android.app.launcher",
        "com.miui.home",
        "com.oppo.launcher",
        "com.android.launcher",
        "com.bbk.launcher2",
        "com.zui.launcher",
        "com.hihonor.android.launcher",
        "com.huawei.android.launcher",
        "com.google.android.apps.nexuslauncher",
        "com.transsion.XOSLauncher",
        "com.transsion.hilauncher",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.camera",
        "com.sec.android.app.camera",
        "com.google.android.GoogleCamera",
        "com.miui.securitycenter",
        "com.coloros.safecenter",
        "com.oplus.battery",
        "com.iqoo.secure",
        "com.samsung.android.lool",
        "com.samsung.android.knox.containercore",
        "com.zui.safecenter",
        "com.hihonor.systemmanager",
        "com.huawei.systemmanager",
        "com.google.android.marvin.talkback",
        "com.vnid",
        "vn.xachandgo.adb"
    )

    val VERIFIED_SAFE_BLOAT: List<BloatwareEntry> = listOf(
        // Cross-OEM Partner / Preload / Ad Installers
        BloatwareEntry("com.facebook.services", "Meta Services", "Recommended", "Dịch vụ chạy nền của Facebook/Meta"),
        BloatwareEntry("com.facebook.system", "Meta App Installer", "Recommended", "Trình cài đặt ngầm ứng dụng Meta"),
        BloatwareEntry("com.facebook.appmanager", "Meta App Manager", "Recommended", "Trình tự cập nhật ngầm của Meta"),
        BloatwareEntry("com.amazon.appmanager", "Amazon AppManager", "Recommended", "Dịch vụ cài đặt nền đối tác Amazon"),
        BloatwareEntry("com.microsoft.appmanager", "Microsoft App Manager", "Recommended", "Trình cài đặt nền đối tác Microsoft"),
        BloatwareEntry("com.ironsource.appcloud.oobe", "AppCloud Bloat Installer", "Recommended", "Gợi ý & tự cài app quảng cáo khi thiết lập máy"),
        BloatwareEntry("com.digitalturbine.ignite", "Digital Turbine Ignite", "Recommended", "Nền tảng đẩy app quảng cáo đối tác"),
        BloatwareEntry("com.dti.att", "DT Ignite (AT&T)", "Recommended", "Trình cài app đối tác nhà mạng"),
        BloatwareEntry("com.dti.folderlauncher", "DT Folder Launcher", "Recommended", "Thư mục gợi ý app quảng cáo"),
        BloatwareEntry("com.dti.tracfone", "DT Ignite (Tracfone)", "Recommended", "Trình cài app đối tác nhà mạng"),
        BloatwareEntry("com.aura.oobe.deutsche", "Aura App Advisor", "Recommended", "Gợi ý cài app quảng cáo"),
        BloatwareEntry("com.aura.oobe.solutions", "Aura OOBE", "Recommended", "Dịch vụ gợi ý cài app khi mới mở máy"),

        // Generic AOSP / Google Non-Essential Preloads
        BloatwareEntry("com.android.bookmarkprovider", "Bookmark Provider", "Recommended", "Đồng bộ dấu trang trình duyệt cũ"),
        BloatwareEntry("com.android.egg", "Android Easter Egg", "Recommended", "Trò chơi ẩn theo phiên bản Android"),
        BloatwareEntry("com.android.dreams.basic", "Basic Daydreams", "Recommended", "Trình bảo vệ màn hình cũ"),
        BloatwareEntry("com.android.dreams.phototable", "Photo Screensavers", "Recommended", "Trình chiếu ảnh màn hình chờ"),
        BloatwareEntry("com.android.printspooler", "Print Spooler", "Recommended", "Dịch vụ in ấn ít dùng"),
        BloatwareEntry("com.google.android.feedback", "Market Feedback Agent", "Recommended", "Dịch vụ gửi phản hồi lỗi hệ thống"),
        BloatwareEntry("com.google.android.videos", "Google TV", "Recommended", "Ứng dụng thuê phim ít dùng tại Việt Nam"),
        BloatwareEntry("com.google.android.apps.podcasts", "Google Podcasts", "Recommended", "Ứng dụng Podcast cũ đã ngừng"),
        BloatwareEntry("com.google.android.apps.wellbeing", "Digital Wellbeing", "Recommended", "Theo dõi thời lượng sử dụng chạy nền"),
        BloatwareEntry("com.google.android.apps.tips", "Pixel Tips", "Recommended", "Mẹo sử dụng máy cài sẵn"),
        BloatwareEntry("com.google.android.apps.tachyon", "Google Meet (Duo)", "Recommended", "Ứng dụng gọi video mặc định"),
        BloatwareEntry("com.google.android.wallpaper.livepicker", "Live Wallpaper Picker", "Recommended", "Bộ chọn hình nền động mặc định"),

        // Xiaomi / Redmi / POCO (HyperOS / MIUI)
        BloatwareEntry("com.miui.analytics", "MIUI Analytics", "Recommended", "Thu thập dữ liệu và quảng cáo hệ thống"),
        BloatwareEntry("com.miui.msa.global", "MSA Ad Service", "Recommended", "Dịch vụ hiển thị quảng cáo hệ thống"),
        BloatwareEntry("com.miui.daemon", "MIUI Daemon", "Recommended", "Tiến trình thu thập dữ liệu chẩn đoán nền"),
        BloatwareEntry("com.miui.systemAdSolution", "System Ad Solution", "Recommended", "Dịch vụ quảng cáo hệ thống MIUI/HyperOS"),
        BloatwareEntry("com.xiaomi.ab", "Xiaomi A/B Testing", "Recommended", "Thử nghiệm tính năng & thu thập log"),
        BloatwareEntry("com.miui.bugreport", "MIUI Feedback", "Recommended", "Ứng dụng gửi báo lỗi nền"),
        BloatwareEntry("com.miui.hybrid", "Quick Apps Service", "Recommended", "Nền tảng ứng dụng nhanh hay đẩy quảng cáo"),
        BloatwareEntry("com.miui.hybrid.accessory", "Quick Apps Accessory", "Recommended", "Thành phần phụ của Quick Apps"),
        BloatwareEntry("com.xiaomi.mipicks", "GetApps", "Recommended", "Kho ứng dụng phụ của Xiaomi"),
        BloatwareEntry("com.xiaomi.glgm", "Xiaomi Games", "Recommended", "Trung tâm trò chơi cài sẵn"),
        BloatwareEntry("com.mi.globalbrowser", "Mi Browser", "Recommended", "Trình duyệt mặc định có tin tức/quảng cáo"),
        BloatwareEntry("com.mi.globalminusscreen", "App Vault", "Recommended", "Màn hình tin tức & tiện ích bên trái"),
        BloatwareEntry("com.miui.player", "Mi Music", "Recommended", "Ứng dụng nghe nhạc mặc định có quảng cáo"),
        BloatwareEntry("com.miui.video", "Mi Video (CN)", "Recommended", "Ứng dụng xem video nội địa Trung Quốc"),
        BloatwareEntry("com.miui.videoplayer", "Mi Video", "Recommended", "Trình phát video mặc định có quảng cáo"),
        BloatwareEntry("com.xiaomi.shop", "Mi Store (CN)", "Recommended", "Cửa hàng mua sắm nội địa"),
        BloatwareEntry("com.mipay.wallet", "Mi Wallet (CN)", "Recommended", "Ví điện tử nội địa Trung Quốc"),
        BloatwareEntry("com.miui.yellowpage", "Mi Yellow Pages", "Recommended", "Danh bạ dịch vụ nội địa Trung Quốc"),
        BloatwareEntry("com.miui.miservice", "Xiaomi Service & Feedback", "Recommended", "Dịch vụ phản hồi & chẩn đoán Xiaomi"),
        BloatwareEntry("com.xiaomi.payment", "Xiaomi Payment", "Recommended", "Cổng thanh toán nội địa Xiaomi"),

        // Samsung / One UI / Carrier
        BloatwareEntry("com.samsung.android.app.tips", "Samsung Tips", "Recommended", "Ứng dụng mẹo sử dụng"),
        BloatwareEntry("com.samsung.android.bixby.wakeup", "Bixby Voice Wakeup", "Recommended", "Đánh thức Bixby chạy nền"),
        BloatwareEntry("com.samsung.android.bixby.agent", "Bixby Voice", "Recommended", "Trợ lý giọng nói Bixby"),
        BloatwareEntry("com.samsung.android.bixbyvision.framework", "Bixby Vision", "Recommended", "Khung nhận diện hình ảnh Bixby"),
        BloatwareEntry("com.samsung.android.arzone", "AR Zone", "Recommended", "Bộ công cụ thực tế ảo tăng cường"),
        BloatwareEntry("com.sec.android.mimage.avatarstickers", "AR Emoji Stickers", "Recommended", "Nhãn dán AR Emoji cài sẵn"),
        BloatwareEntry("com.samsung.android.app.spage", "Samsung Free", "Recommended", "Trang tin tức bên trái màn hình chính"),
        BloatwareEntry("com.samsung.android.kidsinstaller", "Samsung Kids", "Recommended", "Trình cài đặt chế độ trẻ em"),
        BloatwareEntry("com.samsung.android.game.gamehome", "Gaming Hub", "Recommended", "Trung tâm trò chơi Samsung"),
        BloatwareEntry("com.samsung.android.mateagent", "Galaxy Friends", "Recommended", "Dịch vụ phụ kiện đối tác Samsung"),
        BloatwareEntry("com.samsung.android.mapsagent", "Samsung Maps Agent", "Recommended", "Trình gợi ý tải bản đồ cài sẵn"),
        BloatwareEntry("com.samsung.android.app.watchmanagerstub", "Wearable Stub", "Recommended", "Trình mồi cài Galaxy Wearable"),
        BloatwareEntry("com.skt.prod.dialer", "T Phone (SKT)", "Recommended", "Ứng dụng gọi điện nhà mạng SKT Hàn Quốc"),
        BloatwareEntry("com.kt.olleh.store", "ONE Store (KT)", "Recommended", "Kho ứng dụng nhà mạng KT Hàn Quốc"),
        BloatwareEntry("com.lguplus.appstore", "U+ Store (LGU+)", "Recommended", "Kho ứng dụng nhà mạng LGU+ Hàn Quốc"),
        BloatwareEntry("com.vzw.hss.myverizon", "My Verizon", "Recommended", "Ứng dụng nhà mạng Verizon Mỹ"),
        BloatwareEntry("com.att.myWireless", "myAT&T", "Recommended", "Ứng dụng nhà mạng AT&T Mỹ"),
        BloatwareEntry("com.tmobile.pr.adapt", "T-Mobile AppSelector", "Recommended", "Trình gợi ý app nhà mạng T-Mobile"),
        BloatwareEntry("com.sprint.ce.updater", "Sprint Updater", "Recommended", "Trình cập nhật nhà mạng Mỹ cũ"),

        // OPPO / OnePlus / realme (ColorOS / realme UI)
        BloatwareEntry("com.heytap.browser", "HeyTap Browser", "Recommended", "Trình duyệt cài sẵn hay đẩy tin tức"),
        BloatwareEntry("com.heytap.market", "HeyTap App Market", "Recommended", "Kho ứng dụng phụ OPPO / realme"),
        BloatwareEntry("com.oppo.market", "OPPO App Market", "Recommended", "Kho ứng dụng cài sẵn của OPPO"),
        BloatwareEntry("com.heytap.yoli", "HeyTap Video", "Recommended", "Ứng dụng xem video cài sẵn"),
        BloatwareEntry("com.nearme.gamecenter", "Game Center", "Recommended", "Trung tâm trò chơi cài sẵn"),
        BloatwareEntry("com.finshell.wallet", "FinShell Wallet", "Recommended", "Ứng dụng ví tài chính cài sẵn"),
        BloatwareEntry("com.oplus.ads", "Oplus Ads", "Recommended", "Dịch vụ quảng cáo hệ thống"),
        BloatwareEntry("com.coloros.assistantscreen", "Breeno Feed", "Recommended", "Màn hình trợ lý tin tức nội địa"),
        BloatwareEntry("com.heytap.speechassist", "Breeno Voice", "Recommended", "Trợ lý giọng nói tiếng Trung"),
        BloatwareEntry("com.heytap.reader", "HeyTap Reader", "Recommended", "Ứng dụng đọc sách nội địa"),
        BloatwareEntry("com.nearme.statistics.rom", "ColorOS Telemetry", "Recommended", "Dịch vụ thu thập thống kê hệ thống"),
        BloatwareEntry("com.oplus.crashbox", "Oplus CrashBox", "Recommended", "Thu thập báo cáo lỗi chạy nền"),
        BloatwareEntry("com.coloros.childrenspace", "Kids Space", "Recommended", "Chế độ trẻ em cài sẵn"),

        // vivo / iQOO (OriginOS / Funtouch)
        BloatwareEntry("com.vivo.browser", "vivo Browser", "Recommended", "Trình duyệt cài sẵn hay đẩy thông báo"),
        BloatwareEntry("com.bbk.appstore", "V-Appstore", "Recommended", "Kho ứng dụng phụ của vivo"),
        BloatwareEntry("com.vivo.game", "vivo Game Center", "Recommended", "Trung tâm trò chơi cài sẵn"),
        BloatwareEntry("com.vivo.gamecube", "vivo Game Cube", "Recommended", "Kho trò chơi & quảng cáo game"),
        BloatwareEntry("com.vivo.wallet", "vivo Wallet", "Recommended", "Ví điện tử nội địa"),
        BloatwareEntry("com.vivo.ad", "vivo Ad Service", "Recommended", "Dịch vụ quảng cáo hệ thống"),
        BloatwareEntry("com.vivo.assistant", "Jovi Assistant", "Recommended", "Trợ lý ảo cài sẵn"),
        BloatwareEntry("com.vivo.hybrid", "vivo Quick Apps", "Recommended", "Nền tảng ứng dụng nhanh nội địa"),
        BloatwareEntry("com.vivo.nps", "vivo NPS Telemetry", "Recommended", "Dịch vụ khảo sát & thu thập trải nghiệm"),
        BloatwareEntry("com.android.bbklog", "BBK System Logger", "Recommended", "Tiến trình ghi nhật ký hệ thống nền"),
        BloatwareEntry("com.bbk.iqoo.logsystem", "iQOO Log System", "Recommended", "Dịch vụ thu thập log hệ thống iQOO"),

        // HONOR / Huawei / Lenovo / ZTE / Meizu / Transsion
        BloatwareEntry("com.hihonor.browser", "HONOR Browser", "Recommended", "Trình duyệt cài sẵn HONOR"),
        BloatwareEntry("com.hihonor.appmarket", "HONOR App Market", "Recommended", "Kho ứng dụng nội địa HONOR"),
        BloatwareEntry("com.hihonor.wallet", "HONOR Wallet", "Recommended", "Ví điện tử nội địa HONOR"),
        BloatwareEntry("com.hihonor.gameservice", "HONOR Game Service", "Recommended", "Dịch vụ trò chơi nội địa"),
        BloatwareEntry("com.hihonor.assistant", "YOYO Assistant", "Recommended", "Trợ lý ảo tiếng Trung"),
        BloatwareEntry("com.hihonor.himovie", "HONOR Video", "Recommended", "Ứng dụng xem video nội địa"),
        BloatwareEntry("com.hihonor.music", "HONOR Music", "Recommended", "Ứng dụng nghe nhạc nội địa"),
        BloatwareEntry("com.hihonor.tips", "HONOR Tips", "Recommended", "Ứng dụng mẹo sử dụng"),
        BloatwareEntry("com.huawei.browser", "Huawei Browser", "Recommended", "Trình duyệt mặc định của Huawei"),
        BloatwareEntry("com.huawei.himovie", "Huawei Video", "Recommended", "Ứng dụng xem phim của Huawei"),
        BloatwareEntry("com.huawei.music", "Huawei Music", "Recommended", "Ứng dụng nghe nhạc của Huawei"),
        BloatwareEntry("com.huawei.wallet", "Huawei Wallet", "Recommended", "Ví điện tử Huawei"),
        BloatwareEntry("com.huawei.gamebox", "Huawei GameCenter", "Recommended", "Trung tâm trò chơi nội địa"),
        BloatwareEntry("com.huawei.vassistant", "Celia Voice", "Recommended", "Trợ lý giọng nói Huawei"),
        BloatwareEntry("com.huawei.fans", "My Huawei", "Recommended", "Ứng dụng cộng đồng Huawei"),
        BloatwareEntry("com.huawei.tips", "Huawei Tips", "Recommended", "Ứng dụng mẹo sử dụng"),
        BloatwareEntry("com.lenovo.browser.hd", "Lenovo Browser HD", "Recommended", "Trình duyệt nội địa Trung Quốc"),
        BloatwareEntry("com.lenovo.leos.appstore", "Lenovo App Store", "Recommended", "Kho ứng dụng nội địa"),
        BloatwareEntry("com.zui.weather", "ZUI Weather", "Recommended", "Ứng dụng thời tiết nội địa"),
        BloatwareEntry("com.lenovo.ue.device", "Lenovo Telemetry", "Recommended", "Gửi dữ liệu thống kê sử dụng"),
        BloatwareEntry("com.zui.xlog", "ZUI System Diagnostics", "Recommended", "Tiến trình ghi nhật ký chẩn đoán ZUI"),
        BloatwareEntry("com.lenovo.smartengine", "Lenovo Smart Engine", "Recommended", "Dịch vụ gợi ý thông minh chạy nền"),
        BloatwareEntry("com.zui.wallpapers", "ZUI Wallpapers", "Recommended", "Kho hình nền trực tuyến nội địa"),
        BloatwareEntry("com.zte.browser", "ZTE Browser", "Recommended", "Trình duyệt nội địa"),
        BloatwareEntry("zte.com.cn.filer", "ZTE App Store", "Recommended", "Kho ứng dụng nội địa"),
        BloatwareEntry("cn.nubia.market", "Nubia App Store", "Recommended", "Kho ứng dụng Nubia nội địa"),
        BloatwareEntry("cn.zte.market", "ZTE Market", "Recommended", "Kho ứng dụng ZTE nội địa"),
        BloatwareEntry("cn.nubia.paycomponent", "Nubia Pay", "Recommended", "Thành phần thanh toán nội địa"),
        BloatwareEntry("cn.nubia.videoeditor", "Nubia Video Editor", "Recommended", "Trình chỉnh sửa video cài sẵn"),
        BloatwareEntry("cn.zte.aftersale", "ZTE Aftersale Support", "Recommended", "Ứng dụng chăm sóc hậu mãi nội địa"),
        BloatwareEntry("cn.zte.music", "ZTE Music", "Recommended", "Trình nghe nhạc nội địa"),
        BloatwareEntry("cn.zte.bbs", "ZTE Community", "Recommended", "Ứng dụng cộng đồng ZTE nội địa"),
        BloatwareEntry("com.meizu.mstore", "Meizu App Store", "Recommended", "Kho ứng dụng nội địa"),
        BloatwareEntry("com.meizu.flyme.gamecenter", "Flyme Game Center", "Recommended", "Trung tâm trò chơi nội địa"),
        BloatwareEntry("com.meizu.media.music", "Meizu Music", "Recommended", "Trình nghe nhạc nội địa"),
        BloatwareEntry("com.meizu.media.video", "Meizu Video", "Recommended", "Ứng dụng xem video nội địa"),
        BloatwareEntry("com.meizu.mread", "Meizu Reader", "Recommended", "Ứng dụng đọc sách nội địa"),
        BloatwareEntry("com.meizu.net.bbs", "Meizu Community", "Recommended", "Ứng dụng cộng đồng Meizu nội địa"),
        BloatwareEntry("com.transsion.phoenix", "Phoenix Browser", "Recommended", "Trình duyệt cài sẵn đẩy tin tức"),
        BloatwareEntry("com.transsion.aivoiceassistant", "Transsion Voice Assistant", "Recommended", "Trợ lý giọng nói cài sẵn"),
        BloatwareEntry("com.transsion.palmstore", "Palm Store", "Recommended", "Kho ứng dụng phụ HiOS / XOS"),
        BloatwareEntry("com.transsion.demomode", "Transsion Demo Mode", "Recommended", "Chế độ trưng bày cửa hàng")
    )

    private val VERIFIED_SAFE_MAP: Map<String, BloatwareEntry> =
        VERIFIED_SAFE_BLOAT.associateBy { it.pkg }

    val VERIFIED_SAFE_PACKAGES: Set<String> = VERIFIED_SAFE_MAP.keys

    fun isVerifiedSafeRecommended(pkg: String, driver: OemDriver? = null): Boolean {
        val clean = pkg.trim()
        if (clean in ESSENTIAL_PROTECTED_PACKAGES) return false
        if (driver != null && clean in driver.protectedPackages) return false
        return clean in VERIFIED_SAFE_PACKAGES
    }

    fun findVerifiedEntry(pkg: String, driver: OemDriver? = null): BloatwareEntry? {
        val clean = pkg.trim()
        if (clean in ESSENTIAL_PROTECTED_PACKAGES) return null
        if (driver != null && clean in driver.protectedPackages) return null
        val fromDriver = driver?.bloatware?.firstOrNull { it.pkg == clean }
        if (fromDriver != null) return fromDriver
        return VERIFIED_SAFE_MAP[clean]
    }

    /**
     * Scans installed packages on the connected phone to surface:
     * 1) Driver + Universal verified safe bloatware actively installed on this device.
     * 2) Safe heuristic ad/telemetry/partner suspects (suggested for non-destructive Freeze).
     */
    fun scanInstalledJunk(
        installedPackages: Set<String>,
        thirdPartyPackages: Set<String>,
        disabledPackages: Set<String>,
        frozenPackages: Set<String>,
        uninstalledUser0Packages: Set<String>,
        driver: OemDriver?
    ): List<DetectedJunkApp> {
        if (installedPackages.isEmpty()) return emptyList()
        val protected = ESSENTIAL_PROTECTED_PACKAGES + driver?.protectedPackages.orEmpty()
        val alreadyHandled = disabledPackages + frozenPackages + uninstalledUser0Packages
        val results = linkedMapOf<String, DetectedJunkApp>()

        // 1. Driver Recommended entries currently active
        driver?.bloatware.orEmpty()
            .filter { entry ->
                entry.removal.equals("Recommended", ignoreCase = true) &&
                    entry.pkg in installedPackages &&
                    entry.pkg !in protected &&
                    entry.pkg !in alreadyHandled
            }
            .forEach { entry ->
                results[entry.pkg] = DetectedJunkApp(
                    pkg = entry.pkg,
                    label = entry.label,
                    reasonVi = entry.desc.ifBlank { "Ứng dụng rác hệ thống an toàn để tắt" },
                    reasonEn = "Safe system bloatware recommended for removal",
                    category = JunkCategory.SAFE_BLOAT,
                    recommendedAction = JunkRecommendedAction.DISABLE_SAFE,
                    fromDriver = true
                )
            }

        // 2. Verified Universal / Cross-OEM Safe Bloat installed on device
        VERIFIED_SAFE_BLOAT
            .filter { entry ->
                entry.pkg in installedPackages &&
                    entry.pkg !in protected &&
                    entry.pkg !in alreadyHandled &&
                    entry.pkg !in results
            }
            .forEach { entry ->
                results[entry.pkg] = DetectedJunkApp(
                    pkg = entry.pkg,
                    label = entry.label,
                    reasonVi = entry.desc,
                    reasonEn = "Verified partner or telemetry bloatware",
                    category = JunkCategory.SAFE_BLOAT,
                    recommendedAction = JunkRecommendedAction.DISABLE_SAFE,
                    fromDriver = false
                )
            }

        // 3. Heuristic ad / telemetry / demo system packages not covered by static lists
        val driverAdvancedOrUnsafe = driver?.bloatware
            ?.filter { !it.removal.equals("Recommended", ignoreCase = true) }
            ?.map { it.pkg }
            ?.toSet()
            .orEmpty()

        installedPackages
            .asSequence()
            .filter { pkg ->
                pkg !in results &&
                    pkg !in thirdPartyPackages &&
                    pkg !in protected &&
                    pkg !in alreadyHandled &&
                    pkg !in driverAdvancedOrUnsafe
            }
            .forEach { pkg ->
                val heuristicReason = matchHeuristicReason(pkg) ?: return@forEach
                results[pkg] = DetectedJunkApp(
                    pkg = pkg,
                    label = PopularAppsCatalog.displayNameFor(pkg),
                    reasonVi = heuristicReason.first,
                    reasonEn = heuristicReason.second,
                    category = JunkCategory.HEURISTIC_AD_TELEMETRY,
                    recommendedAction = JunkRecommendedAction.FREEZE_SAFE,
                    fromDriver = false
                )
            }

        return results.values.toList()
    }

    /**
     * Scans installed 3rd-party heavy battery hogs that are not yet restricted.
     */
    fun scanBatteryHogs(
        installedPackages: Set<String>,
        disabledPackages: Set<String>,
        frozenPackages: Set<String>,
        restrictedPackages: Set<String>,
        unrestrictedConfirmed: Set<String> = emptySet()
    ): List<DetectedJunkApp> {
        if (installedPackages.isEmpty()) return emptyList()
        val inactive = disabledPackages + frozenPackages + restrictedPackages
        val hogsFromCatalog = PopularAppsCatalog.ENTRIES
            .asSequence()
            .filter { it.category == PopularAppCategory.BACKGROUND_BATTERY_HOG }
            .filter { it.pkg in installedPackages && it.pkg !in inactive }
            .filter { unrestrictedConfirmed.isEmpty() || it.pkg in unrestrictedConfirmed }
            .map { entry ->
                DetectedJunkApp(
                    pkg = entry.pkg,
                    label = entry.label,
                    reasonVi = "Thường chạy nền gửi thông báo quảng cáo, gây hao pin",
                    reasonEn = "Frequently wakes in background and drains standby battery",
                    category = JunkCategory.BATTERY_HOG,
                    recommendedAction = JunkRecommendedAction.RESTRICT_BACKGROUND
                )
            }
            .toList()
        return hogsFromCatalog
    }

    private fun matchHeuristicReason(pkg: String): Pair<String, String>? {
        val lower = pkg.lowercase()
        return when {
            HEURISTIC_AD_TOKENS.any { it in lower } ->
                "Dịch vụ quảng cáo / gợi ý cài app" to "System ad or partner app promotion service"
            HEURISTIC_TELEMETRY_TOKENS.any { it in lower } ->
                "Dịch vụ thu thập thống kê / nhật ký nền" to "Background analytics or diagnostic telemetry"
            HEURISTIC_DEMO_TOKENS.any { it in lower } ->
                "Thành phần trưng bày / đối tác không cần thiết" to "Unused demo or partner stub package"
            else -> null
        }
    }

    private val HEURISTIC_AD_TOKENS = listOf(
        ".adsolution", ".adservice", ".advertising", ".appcloud", ".digitalturbine",
        "com.dti.", "com.aura.oobe", ".msa.", ".ads."
    )

    private val HEURISTIC_TELEMETRY_TOKENS = listOf(
        ".analytics", ".telemetry", ".crashreport", ".bugreport", ".logsystem", ".ue.device"
    )

    private val HEURISTIC_DEMO_TOKENS = listOf(
        "retaildemo", "partnerbookmarks", ".demomode"
    )
}
