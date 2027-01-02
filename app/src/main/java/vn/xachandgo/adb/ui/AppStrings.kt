package vn.xachandgo.adb.ui

import vn.xachandgo.adb.core.AppGroupContext
import vn.xachandgo.adb.core.DeviceInfo
import vn.xachandgo.adb.core.ExportedConfigProfile
import vn.xachandgo.adb.core.RomRegion
import java.util.Locale

data class AppStrings(
    val language: AppLanguage,
    val appTitle: String,
    val switchLangLabel: String,
    val labelLanguageSetting: String,
    val labelThemeSetting: String,
    val toggleThemeDesc: String,
    val themeSystemLabel: String,
    val themeLightLabel: String,
    val themeDarkLabel: String,
    val statusConnected: String,
    val statusDisconnected: String,
    val topStatusConnected: String,
    val topStatusDisconnected: String,
    val statusBusy: String,
    val statusBlockedPre2020: String,
    val errorDismiss: String,
    val errorSendGithub: String,
    val updateChecking: String,
    val updateUpToDate: (String) -> String,
    val updateAvailableTitle: (String) -> String,
    val updateDownloadInstall: String,
    val updateDownloading: (Int) -> String,
    val updateReadyInstall: String,
    val updateOpenBrowser: String,
    val updateCheckNow: String,
    val updateInstallPermissionNeeded: String,
    val updateShaVerifiedBadge: String,
    val updateDismiss: String,
    val sectionDeviceAndDriver: String,
    val labelDeviceModel: String,
    val labelFormFactorPhone: String,
    val labelFormFactorTablet: String,
    val labelAndroidSdk: String,
    val labelRomRegion: String,
    val labelYearEligibility: String,
    val labelYearPassed: String,
    val labelYearFailed: String,
    val labelGmsStatus: String,
    val labelGmsSystem: String,
    val labelGmsUser: String,
    val labelGmsNone: String,
    val labelDriverProfile: String,
    val labelDriverNotes: String,
    val labelDriverSourceUrl: String,
    val btnReloadDriver: String,
    val sectionWirelessAdb: String,
    val adbReadySummary: (Int) -> String,
    val adbDetectedPairingPort: (Int) -> String,
    val adbDetectedConnectPort: (Int) -> String,
    val adbPhaseLabel: (AdbConnectionPhase) -> String,
    val labelPairPort: String,
    val labelPairCode: String,
    val btnPairAndConnect: String,
    val btnReconnectAdb: String,
    val btnRefreshStatus: String,
    val btnOpenDevOptions: String,
    val btnQuickPairNotif: String,
    val btnStopQuickPairNotif: String,
    val quickPairNotifActiveBadge: String,
    val quickPairNotifDesc: String,
    val btnToggleManualPair: String,
    val btnHideManualPair: String,
    val sectionAppUpdate: String,
    val currentVersionLabel: (String) -> String,
    val optimizeSummaryTitle: String,
    val optimizePercentSummary: (Int, Int, Int) -> String,
    val optimizeNeedAdbHint: String,
    val stepFinishTitle: String,
    val btnApplyAllOneTap: String,
    val btnApplyAllDone: String,
    val btnAutoCloseAdb: String,
    val finishDoneTitle: String,
    val finishDoneDesc: String,
    val includeArtToggleLabel: String,
    val sectionDriverTweaks: String,
    val badgeApplied: String,
    val badgeNotApplied: String,
    val badgeApplying: String,
    val badgeFailed: String,
    val badgeUnavailable: String,
    val featNotifTitle: String,
    val featNotifDesc: String,
    val featNotifInputLabel: String,
    val btnApplyNotif: String,
    val btnOpenAutostart: String,
    val featDnsTitle: String,
    val featDnsDesc: String,
    val btnDnsAdguard: String,
    val btnDnsCloudflare: String,
    val btnDnsReset: String,
    val featAnimTitle: String,
    val featAnimDesc: String,
    val btnAnimFast: String,
    val btnAnimDefault: String,
    val featLocaleTitle: String,
    val featLocaleDesc: String,
    val btnApplyLocaleVi: String,
    val featArtTitle: String,
    val featArtDesc: String,
    val btnRunArt: String,
    val featBankingTitle: String,
    val featBankingDesc: String,
    val btnHideAdb: String,
    val debloatNoDriver: String,
    val debloatSearchHint: String,
    val btnDebloatAllRecommended: (Int) -> String,
    val debloatProgressLabel: (Int, Int, Int) -> String,
    val filterAll: String,
    val filterRecommended: String,
    val filterFrozen: String,
    val debloatEmptyFilter: String,
    val btnDisableApp: String,
    val btnDisabledApp: String,
    val btnLockedTier: String,
    val btnFreezeApp: String,
    val btnFrozenApp: String,
    val sectionRollback: String,
    val rollbackEmpty: String,
    val rollbackOldValue: (String) -> String,
    val btnRollbackOneTap: String,
    val sectionLogsAndReport: String,
    val logsEmpty: String,
    val btnReportGithub: String,
    val btnCopyLogs: String,
    val btnShareLogs: String,
    val copiedLogsToast: String,
    val dialogBugTitle: String,
    val dialogBugSubtitle: String,
    val dialogBugDescLabel: String,
    val dialogBugDescPlaceholder: String,
    val dialogBugPreviewLabel: String,
    val dialogBugSubmitGithub: String,
    val dialogCancel: String,
    // --- v1.4 Friendly UX, Presets & Full ADB Capabilities ---
    val navHome: String,
    val navTweaks: String,
    val navApps: String,
    val navSettings: String,
    val errorViewDetails: String,
    val errorDetailsDialogTitle: String,
    val errorFixOpenDevOptions: String,
    val errorFixPairAdb: String,
    val errorFixReloadDriver: String,
    val healthBatteryLabel: (Int, Double?) -> String,
    val healthStorageLabel: (Double) -> String,
    val healthRamLabel: (Long) -> String,
    val presetRecommendedTitle: String,
    val presetRecommendedDesc: String,
    val presetBatteryTitle: String,
    val presetBatteryDesc: String,
    val presetSmoothTitle: String,
    val presetSmoothDesc: String,
    val tweaksSearchHint: String,
    val catAll: String,
    val catNotif: String,
    val catDisplaySmooth: String,
    val catBatteryBg: String,
    val catPrivacyNet: String,
    val catCnBanking: String,
    val notifPickerHint: String,
    val notifCustomToggle: String,
    val featAnimInstant: String,
    val featRefreshTitle: String,
    val featRefreshDesc: String,
    val btnRefreshDefault: String,
    val btnRefresh60: String,
    val btnRefresh90: String,
    val btnRefresh120: String,
    val featBlurTitle: String,
    val featBlurDesc: String,
    val btnBlurDisable: String,
    val btnBlurEnable: String,
    val featTrimCacheTitle: String,
    val featTrimCacheDesc: String,
    val btnTrimCacheNow: String,
    val featDozeTitle: String,
    val featDozeDesc: String,
    val btnDozeAggressive: String,
    val btnDozeDefault: String,
    val featFixedPerfTitle: String,
    val featFixedPerfDesc: String,
    val btnFixedPerfOn: String,
    val btnFixedPerfOff: String,
    val featDensityTitle: String,
    val featDensityDesc: String,
    val btnDensityCompact: String,
    val btnDensityLarge: String,
    val btnDensityReset: String,
    val featRamPlusTitle: String,
    val featRamPlusDesc: String,
    val btnRamPlusOff: String,
    val btnRamPlusDefault: String,
    val featCaptiveTitle: String,
    val featCaptiveDesc: String,
    val btnCaptiveOff: String,
    val btnCaptiveDefault: String,
    val btnDnsQuad9: String,
    val dnsCustomHint: String,
    val btnDnsApplyCustom: String,
    val appsFilterAllInstalled: String,
    val appsSearchAllHint: String,
    val btnRestrictBg: String,
    val btnUnrestrictBg: String,
    val btnPrioritizeNotif: String,
    val btnGrantRestricted: String,
    val btnEnableBack: String,
    val btnUnfreezeApp: String,
    val btnRollbackAll: (Int) -> String,
    val sectionAdvancedDiagTitle: String,
    val sectionAdvancedDiagDesc: String,
    val btnShowAdvanced: String,
    val btnHideAdvanced: String,
    val adbGateTitle: String,
    val adbGateTweaksDesc: String,
    val adbGateAppsDesc: String,
    val adbGatePre2020Desc: String,
    val btnGoConnectAdb: String,
    val rollbackNeedAdbHint: String,
    val profileApplyNeedAdbHint: String,
    val dnsCustomToggle: String,
    val dnsCustomHide: String
) {
    val sectionPrivacyNoticeTitle: String
        get() = if (language == AppLanguage.VI) "Quyền riêng tư & Lưu ý an toàn" else "Privacy & Safety Notice"
    val privacyKeyStorageNote: String
        get() = if (language == AppLanguage.VI) {
            "Khóa ADB RSA-2048 được lưu cục bộ trên thiết bị (được mã hóa bởi Android Keystore khi máy hỗ trợ)."
        } else {
            "The RSA-2048 ADB key is stored locally on this device (encrypted with Android Keystore when supported)."
        }
    val privacyNoTelemetryNote: String
        get() = if (language == AppLanguage.VI) {
            "Ứng dụng không có máy chủ thu thập dữ liệu hay theo dõi hành vi. Chỉ kết nối GitHub khi tải hồ sơ hãng hoặc kiểm tra cập nhật."
        } else {
            "No telemetry or tracking servers. Network requests only go to GitHub for OEM profiles or update checks."
        }
    val privacyDnsNote: String
        get() = if (language == AppLanguage.VI) {
            "Tùy chọn DNS riêng tư (dns.adguard-dns.com) gửi truy vấn DNS tới máy chủ bên thứ ba của AdGuard, có thể ảnh hưởng Wi-Fi công ty hoặc một số app; bạn có thể đổi hoặc tắt bất cứ lúc nào."
        } else {
            "Optional Private DNS (dns.adguard-dns.com) routes DNS queries to third-party AdGuard servers, which may affect corporate Wi-Fi or some apps; you can change or disable it anytime."
        }
    val privacyRiskRollbackNote: String
        get() = if (language == AppLanguage.VI) {
            "Các tinh chỉnh ADB có thể hoạt động khác nhau tùy hãng/phiên bản ROM. Hãy luôn giữ bản lưu hoàn tác và dùng nút Khôi phục nếu cần."
        } else {
            "ADB tweaks may behave differently across OEMs and ROM versions. Always keep snapshots and use Rollback to revert if needed."
        }
    val updateManagedExternallyNote: String
        get() = if (language == AppLanguage.VI) {
            "Cập nhật được quản lý qua F-Droid hoặc Obtainium."
        } else {
            "Updates are managed by F-Droid or Obtainium."
        }
    val btnOpenPrivacyPolicy: String
        get() = if (language == AppLanguage.VI) {
            "Xem Chính sách quyền riêng tư"
        } else {
            "View Privacy Policy"
        }
    val dnsThirdPartyNotice: String
        get() = if (language == AppLanguage.VI) {
            "Lưu ý: định tuyến truy vấn qua AdGuard bên thứ ba (có thể ảnh hưởng Wi-Fi công ty/app). Tùy chọn & tắt lại được."
        } else {
            "Note: routes DNS queries to third-party AdGuard servers (may affect corporate Wi-Fi/apps). Optional & reversible."
        }
    val sectionPreflightTitle: String
        get() = if (language == AppLanguage.VI) "Kiểm tra trước Ngân hàng / VNeID" else "Banking / VNeID Pre-flight Check"
    val btnRefreshPreflight: String
        get() = if (language == AppLanguage.VI) "Quét lại" else "Refresh"
    val preflightDevOptionsLabel: String
        get() = if (language == AppLanguage.VI) "Tùy chọn nhà phát triển" else "Developer Options"
    val preflightUsbAdbLabel: String
        get() = if (language == AppLanguage.VI) "Gỡ lỗi USB" else "USB Debugging"
    val preflightWirelessAdbLabel: String
        get() = if (language == AppLanguage.VI) "Gỡ lỗi không dây" else "Wireless Debugging"
    val preflightVpnLabel: String
        get() = if (language == AppLanguage.VI) "VPN đang bật" else "Active VPN"
    val preflightAccessibilityLabel: String
        get() = if (language == AppLanguage.VI) "Dịch vụ trợ năng" else "Accessibility Services"
    val preflightManualItemsLabel: String
        get() = if (language == AppLanguage.VI) "Vị trí giả / Bootloader / Root" else "Mock Location / Bootloader / Root"
    val preflightStatusOn: String
        get() = if (language == AppLanguage.VI) "Đang bật" else "On"
    val preflightStatusOff: String
        get() = if (language == AppLanguage.VI) "Đã tắt" else "Off"
    val preflightStatusUnknown: String
        get() = if (language == AppLanguage.VI) "Không rõ" else "Unknown"
    val preflightVpnActive: String
        get() = if (language == AppLanguage.VI) "Đang hoạt động" else "Active"
    val preflightVpnNone: String
        get() = if (language == AppLanguage.VI) "Không có" else "None"
    val preflightManualCheckValue: String
        get() = if (language == AppLanguage.VI) "Cần kiểm tra thủ công" else "Manual check"
    val preflightDisclaimer: String
        get() = if (language == AppLanguage.VI) {
            "Chỉ đọc trạng thái cục bộ để bạn tự kiểm tra; chính sách phát hiện khác nhau tùy từng app Ngân hàng / VNeID."
        } else {
            "Read-only local status check; detection policies vary by Banking / VNeID app."
        }
    fun preflightAccessibilityValue(services: List<String>): String =
        if (services.isEmpty()) {
            if (language == AppLanguage.VI) "0 dịch vụ" else "0 services"
        } else {
            val preview = services.take(2).joinToString(", ")
            val suffix = if (services.size > 2) ", +${services.size - 2}" else ""
            if (language == AppLanguage.VI) "${services.size} đang bật ($preview$suffix)"
            else "${services.size} enabled ($preview$suffix)"
        }
    fun optimizeActionableCounts(pending: Int, snapshots: Int): String =
        if (language == AppLanguage.VI) {
            "Chờ xử lý: $pending mục • Bản lưu hoàn tác: $snapshots"
        } else {
            "Pending: $pending items • Saved snapshots: $snapshots"
        }
    val btnOpenAboutPhone: String
        get() = if (language == AppLanguage.VI) "Mở Giới thiệu điện thoại" else "Open About Phone"
    val connectUnlockDevTitle: String
        get() = if (language == AppLanguage.VI) "Mở khóa Tùy chọn nhà phát triển" else "Unlock Developer Options"
    val connectEnableWifiAdbTitle: String
        get() = if (language == AppLanguage.VI) "Kết nối điện thoại an toàn" else "Connect Your Device"
    val connectReadyDesc: String
        get() = if (language == AppLanguage.VI) {
            "Máy đã ghép đôi trước đó. Bật Gỡ lỗi không dây để tự động kết nối trong 1 chạm."
        } else {
            "Previously paired. Turn on Wireless Debugging to connect in 1 tap."
        }
    val connectFirstTimeDesc: String
        get() = if (language == AppLanguage.VI) {
            "Chỉ cần ghép đôi 1 lần ngay trên điện thoại, không cần dây cáp hay máy tính."
        } else {
            "Pair once directly on your phone — no cables or PC needed."
        }
    val auditTitleReady: String
        get() = if (language == AppLanguage.VI) "Kết quả quét thiết bị" else "Device Scan Report"
    val auditAllCleanTitle: String
        get() = if (language == AppLanguage.VI) "Thiết bị gọn sạch & tối ưu" else "Device Clean & Optimized"
    val auditBucketJunk: String
        get() = if (language == AppLanguage.VI) "Dọn rác & chạy nền" else "Junk & Background"
    val auditBucketPerf: String
        get() = if (language == AppLanguage.VI) "Mượt & tiết kiệm pin" else "Smooth & Battery"
    val auditBucketNotif: String
        get() = if (language == AppLanguage.VI) "Thông báo & tiếng Việt" else "Alerts & Locale"
    val appsSectionJunkTitle: String
        get() = if (language == AppLanguage.VI) "Ứng dụng rác phát hiện trên máy" else "Detected Bloatware & Junk"
    val appsSectionHogsTitle: String
        get() = if (language == AppLanguage.VI) "Ứng dụng chạy nền tốn pin" else "Background Battery Hogs"
    val appsEmptyClean: String
        get() = if (language == AppLanguage.VI) "Tuyệt vời! Không phát hiện ứng dụng rác nào đang hoạt động." else "Great! No active bloatware or junk detected."
    val btnShowAllHardwareTweaks: String
        get() = if (language == AppLanguage.VI) "Hiện thêm tùy chọn phần cứng khác" else "Show all hardware options"
    val btnHideUnsupportedTweaks: String
        get() = if (language == AppLanguage.VI) "Chỉ hiện mục phù hợp máy này" else "Show only supported tweaks"

    fun btnApplySelectedAudit(count: Int): String = if (language == AppLanguage.VI) {
        "Áp dụng đề xuất ($count mục)"
    } else {
        "Apply Recommended ($count ${if (count == 1) "item" else "items"})"
    }

    fun btnRestrictAllHogs(count: Int): String = if (language == AppLanguage.VI) {
        "Hạn chế chạy nền ($count app)"
    } else {
        "Restrict Background ($count ${if (count == 1) "app" else "apps"})"
    }
    val btnRefresh144: String
        get() = if (language == AppLanguage.VI) "144Hz Siêu mượt" else "144Hz Ultra"
    val tweaksEmptyFilter: String
        get() = if (language == AppLanguage.VI) {
            "Không tìm thấy tinh chỉnh nào khớp từ khóa hoặc bộ lọc."
        } else {
            "No tweaks match your search or category filter."
        }
    val btnRevertTweak: String
        get() = if (language == AppLanguage.VI) "Khôi phục" else "Revert"
    val badgeUninstalledUser0: String
        get() = if (language == AppLanguage.VI) "Đã gỡ an toàn" else "Removed (Safe)"
    val clearSearchDesc: String
        get() = if (language == AppLanguage.VI) "Xóa tìm kiếm" else "Clear search"
    val updateSignatureConflictTitle: String
        get() = if (language == AppLanguage.VI) "Xung đột chữ ký APK" else "APK Signature Mismatch"
    val updateSignatureConflictDesc: String
        get() = if (language == AppLanguage.VI) {
            "Bản mới dùng chữ ký khác bản đang cài (thường do bản cũ ký bằng khóa debug/local). Hãy Khôi phục thay đổi nếu cần, gỡ bản cũ rồi cài bản mới từ trang Release để đồng bộ chữ ký."
        } else {
            "This release uses a different signing key than your installed build (older debug/local build). Restore tweaks if needed, uninstall the old app, then install the new APK from Releases."
        }
    val updateOpenAppInfo: String
        get() = if (language == AppLanguage.VI) "Mở thông tin app để gỡ" else "App Info (Uninstall)"

    fun btnRestoreAllApps(count: Int): String = if (language == AppLanguage.VI) {
        "Khôi phục nhanh tất cả ($count app)"
    } else {
        "Quick Restore All ($count ${if (count == 1) "app" else "apps"})"
    }

    fun notifAutoDetectedLabel(count: Int): String = if (language == AppLanguage.VI) {
        if (count > 0) "Tự nhận diện $count app nhắn tin / thông báo trong máy" else "Tự nhận diện app thông báo khi kết nối ADB"
    } else {
        if (count > 0) "Auto-detected $count installed messaging & alert apps" else "Auto-detects installed alert apps once ADB connects"
    }

    fun btnReoptimizeNotif(count: Int): String = if (language == AppLanguage.VI) {
        if (count > 0) "Tối ưu lại ($count app)" else "Tối ưu lại thông báo"
    } else {
        if (count > 0) "Re-optimize ($count ${if (count == 1) "app" else "apps"})" else "Re-optimize Alerts"
    }

    val sectionAppContextGroupsTitle: String
        get() = if (language == AppLanguage.VI) "Danh sách app theo ngữ cảnh" else "Contextual App Lists"

    val sectionAppContextGroupsDesc: String
        get() = if (language == AppLanguage.VI) {
            "Lưu nhanh bộ app nhắn tin giữ thông báo hoặc bộ app dễ hao pin để áp dụng 1 chạm."
        } else {
            "Save custom messaging or battery-heavy package lists for 1-tap reuse."
        }

    fun appGroupContextLabel(context: AppGroupContext): String = when (context) {
        AppGroupContext.NOTIFY_KEEP_ALIVE -> if (language == AppLanguage.VI) "Giữ thông báo" else "Keep Alerts"
        AppGroupContext.BATTERY_RESTRICT -> if (language == AppLanguage.VI) "Hạn chế nền" else "Restrict BG"
    }

    val appGroupNameHint: String
        get() = if (language == AppLanguage.VI) "Tên danh sách (vd: Nhắn tin chính, App hao pin)" else "List name (e.g. Work Chat, Battery Hogs)"

    val appGroupPkgsHint: String
        get() = if (language == AppLanguage.VI) "Chọn chip hoặc nhập mã gói (phân tách dấu phẩy)" else "Pick chips or enter package IDs (comma separated)"

    val btnSaveAppGroup: String
        get() = if (language == AppLanguage.VI) "Lưu danh sách" else "Save List"

    val btnApplyAppGroup: String
        get() = if (language == AppLanguage.VI) "Áp dụng" else "Apply"

    val btnSaveCurrentNotifGroup: String
        get() = if (language == AppLanguage.VI) "Lưu bộ app hiện tại" else "Save current list"

    val appGroupEmpty: String
        get() = if (language == AppLanguage.VI) {
            "Chưa có danh sách lưu sẵn. Hãy chọn app rồi bấm lưu để dùng nhanh cho lần sau."
        } else {
            "No saved lists yet. Pick apps and save a list for 1-tap reuse."
        }

    val sectionProfileBackupTitle: String
        get() = if (language == AppLanguage.VI) "Xuất / Nhập cấu hình (JSON)" else "Export / Import Profile (JSON)"

    val sectionProfileBackupDesc: String
        get() = if (language == AppLanguage.VI) {
            "Lưu và áp dụng lại bộ tinh chỉnh, danh sách app hoặc chia sẻ giữa các máy cùng dòng ROM."
        } else {
            "Back up or share tweaks, app states, and saved lists across devices on the same ROM."
        }

    val btnExportProfileCopy: String
        get() = if (language == AppLanguage.VI) "Sao chép JSON" else "Copy JSON"

    val btnExportProfileSave: String
        get() = if (language == AppLanguage.VI) "Lưu file .json" else "Save .json"

    val btnExportProfileShare: String
        get() = if (language == AppLanguage.VI) "Chia sẻ .json" else "Share .json"

    val btnImportProfileOpen: String
        get() = if (language == AppLanguage.VI) "Nhập cấu hình" else "Import JSON"

    val profileImportHint: String
        get() = if (language == AppLanguage.VI) "Dán nội dung JSON hoặc chọn file .json" else "Paste exported JSON or pick a .json file"

    val btnPickProfileFile: String
        get() = if (language == AppLanguage.VI) "Chọn file .json" else "Pick .json File"

    val btnApplyImportedProfile: String
        get() = if (language == AppLanguage.VI) "Áp dụng cấu hình" else "Apply Profile"

    val profileCopiedToast: String
        get() = if (language == AppLanguage.VI) "Đã sao chép cấu hình JSON vào bộ nhớ tạm." else "Copied JSON profile to clipboard."

    val profileSavedToast: String
        get() = if (language == AppLanguage.VI) "Đã lưu file cấu hình JSON." else "Saved JSON profile file."

    val profileSaveFailedToast: String
        get() = if (language == AppLanguage.VI) "Không thể lưu file cấu hình." else "Could not save profile file."

    val profileImportFailedToast: String
        get() = if (language == AppLanguage.VI) "Không thể đọc file cấu hình JSON." else "Could not read JSON profile file."

    val quickPairStartFailedToast: String
        get() = if (language == AppLanguage.VI) "Không thể bật thông báo ghép đôi." else "Could not start pairing notification."

    val statusPillReconnectAction: String
        get() = if (language == AppLanguage.VI) "Chạm để kết nối lại nhanh" else "Tap to quick-reconnect"

    val statusPillOpenHomeAction: String
        get() = if (language == AppLanguage.VI) "Chạm để mở trang Kết nối" else "Tap to open Connection tab"

    fun profilePreviewSummary(profile: ExportedConfigProfile): String = if (language == AppLanguage.VI) {
        val src = listOf(profile.manufacturer, profile.model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { profile.profileName }
        "Nguồn: $src • Hồ sơ: ${profile.driverId.ifBlank { "?" }} • ${profile.appliedDriverTweakIds.size} tinh chỉnh OEM • ${profile.notificationPackages.size} app thông báo • ${profile.disabledPackages.size + profile.frozenPackages.size + profile.restrictedPackages.size} app quản lý • ${profile.savedAppGroups.size} nhóm app"
    } else {
        val src = listOf(profile.manufacturer, profile.model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { profile.profileName }
        "Source: $src • Profile: ${profile.driverId.ifBlank { "?" }} • ${profile.appliedDriverTweakIds.size} OEM tweaks • ${profile.notificationPackages.size} notif apps • ${profile.disabledPackages.size + profile.frozenPackages.size + profile.restrictedPackages.size} managed apps • ${profile.savedAppGroups.size} lists"
    }

    fun updateCertPairLabel(installedHex: String?, downloadedHex: String?): String? {
        val inst = installedHex?.takeIf { it.isNotBlank() }?.take(12) ?: return null
        val dl = downloadedHex?.takeIf { it.isNotBlank() }?.take(12) ?: return null
        return if (language == AppLanguage.VI) {
            "Chữ ký đang cài: $inst… • Bản mới: $dl…"
        } else {
            "Installed cert: $inst… • New cert: $dl…"
        }
    }

    fun romRegionLabel(region: RomRegion): String = when (language) {
        AppLanguage.VI -> when (region) {
            RomRegion.CN -> "Nội địa Trung Quốc"
            RomRegion.GLOBAL -> "Quốc tế / Chính hãng"
            RomRegion.CARRIER -> "Nhà mạng (Hàn / Mỹ / Nhật)"
            RomRegion.UNKNOWN -> "Chưa xác định"
        }
        AppLanguage.EN -> when (region) {
            RomRegion.CN -> "China ROM"
            RomRegion.GLOBAL -> "Global / Official ROM"
            RomRegion.CARRIER -> "Carrier (KR / US / JP)"
            RomRegion.UNKNOWN -> "Unknown"
        }
    }

    fun gmsLabel(device: DeviceInfo): String = when {
        !device.hasGms -> labelGmsNone
        device.isGmsSystemApp -> labelGmsSystem
        else -> labelGmsUser
    }

    fun tierLabel(removal: String): String = when (language) {
        AppLanguage.VI -> when (removal.lowercase(Locale.US)) {
            "recommended" -> "Khuyên dùng"
            "advanced" -> "Nâng cao"
            "expert" -> "Chuyên sâu"
            "unsafe" -> "Hạn chế"
            else -> removal
        }
        AppLanguage.EN -> when (removal.lowercase(Locale.US)) {
            "recommended" -> "Recommended"
            "advanced" -> "Advanced"
            "expert" -> "Expert"
            "unsafe" -> "Restricted"
            else -> removal.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        }
    }

    fun snapshotTypeLabel(type: String): String = when (language) {
        AppLanguage.VI -> when (type) {
            "package_disable" -> "Tắt ứng dụng"
            "package_uninstall_user0" -> "Gỡ an toàn (người dùng chính)"
            "package_suspend" -> "Đóng băng ứng dụng"
            "setting_global" -> "Cài đặt hệ thống"
            "setting_system" -> "Ngôn ngữ hệ thống"
            "tweak_settings" -> "Tinh chỉnh hệ thống"
            "setting_refresh_rate" -> "Tần số quét màn hình"
            "wm_density" -> "Tỉ lệ hiển thị (DPI)"
            "power_fixed_perf" -> "Chế độ hiệu năng game"
            "app_standby" -> "Hạn chế chạy nền"
            "device_config_doze" -> "Ngủ sâu Doze"
            else -> type
        }
        AppLanguage.EN -> when (type) {
            "package_disable" -> "Disabled App"
            "package_uninstall_user0" -> "Removed (Current User)"
            "package_suspend" -> "Frozen App"
            "setting_global" -> "Global Setting"
            "setting_system" -> "System Setting"
            "tweak_settings" -> "System Tweak"
            "setting_refresh_rate" -> "Display Refresh Rate"
            "wm_density" -> "Display Density (DPI)"
            "power_fixed_perf" -> "Fixed Performance Mode"
            "app_standby" -> "Background Standby Limit"
            "device_config_doze" -> "Fast Doze Tuning"
            else -> type
        }
    }

    fun friendlySnapshotTitle(type: String, target: String): String = when (language) {
        AppLanguage.VI -> when (type) {
            "package_disable", "package_uninstall_user0", "package_suspend", "app_standby" ->
                vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(target)
            "setting_global" -> when (target) {
                "private_dns" -> "DNS riêng tư chặn quảng cáo"
                "animation_scale" -> "Tốc độ hiệu ứng chuyển cảnh"
                else -> target
            }
            "setting_system" -> if (target == "system_locales") "Ngôn ngữ hệ thống (vi-VN)" else target
            "setting_refresh_rate" -> "Tần số quét màn hình"
            "wm_density" -> "Tỉ lệ hiển thị màn hình (DPI)"
            "power_fixed_perf" -> "Chế độ hiệu năng cố định"
            "device_config_doze" -> "Ngủ sâu Doze nhanh"
            else -> target.replace('_', ' ')
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
        AppLanguage.EN -> when (type) {
            "package_disable", "package_uninstall_user0", "package_suspend", "app_standby" ->
                vn.xachandgo.adb.core.PopularAppsCatalog.displayNameFor(target)
            "setting_global" -> when (target) {
                "private_dns" -> "Private DNS"
                "animation_scale" -> "Window Animation Scale"
                else -> target
            }
            "setting_system" -> if (target == "system_locales") "System Locale (vi-VN)" else target
            "setting_refresh_rate" -> "Display Refresh Rate"
            "wm_density" -> "Display Density (DPI)"
            "power_fixed_perf" -> "Fixed Performance Mode"
            "device_config_doze" -> "Fast Doze Tuning"
            else -> target.replace('_', ' ')
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    fun formatSnapshotPreviousValue(snap: vn.xachandgo.adb.core.SnapshotEntry): String {
        val raw = snap.previousValue.trim()
        val isVi = language == AppLanguage.VI
        val formatted = when (snap.type) {
            "package_disable" -> if (isVi) "Đang bật" else "Enabled"
            "package_uninstall_user0" -> if (isVi) "Đã cài đặt" else "Installed"
            "package_suspend" -> if (isVi) "Đang hoạt động" else "Active"
            "app_standby" -> if (isVi) "Chạy nền bình thường" else "Active standby"
            "power_fixed_perf" -> if (isVi) "Tắt (Mặc định)" else "Off (Default)"
            "wm_density" -> if (raw.equals("reset", ignoreCase = true) || raw.isBlank()) {
                if (isVi) "Mặc định gốc" else "Stock default"
            } else {
                "${raw}dpi"
            }
            "setting_global" -> when (snap.target) {
                "private_dns" -> {
                    val parts = raw.split("|", limit = 2)
                    val mode = parts.getOrNull(0).orEmpty().lowercase(Locale.US)
                    val host = parts.getOrNull(1).orEmpty()
                    when {
                        mode == "hostname" && host.isNotBlank() -> host
                        mode == "off" -> if (isVi) "Tắt" else "Off"
                        else -> if (isVi) "Mặc định (Tự động)" else "Default (Auto)"
                    }
                }
                "animation_scale" -> {
                    val first = raw.split("|").firstOrNull()?.takeIf { it.isNotBlank() && it != "null" } ?: "1.0"
                    "${first}x"
                }
                else -> raw
            }
            "setting_refresh_rate" -> {
                val peak = raw.split("|").getOrNull(1)?.trim().orEmpty()
                val peakValue = peak.toDoubleOrNull()
                if (peak.isBlank() || peak == "null" || (peakValue != null && peakValue <= 0.0)) {
                    if (isVi) "Mặc định" else "Auto"
                } else {
                    "${peak.substringBefore('.')}Hz"
                }
            }
            "device_config_doze" -> {
                val inactive = raw.split("|").getOrNull(1)?.trim().orEmpty()
                if (inactive.isBlank() || inactive == "null") {
                    if (isVi) "Mặc định hệ thống" else "System default"
                } else {
                    inactive
                }
            }
            "tweak_settings" -> {
                val pairs = raw.split(";;").filter { it.isNotBlank() }.mapNotNull { rec ->
                    val p = rec.split("|", limit = 3)
                    val k = p.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val v = p.getOrNull(2)?.takeIf { it.isNotBlank() && it != "null" }
                        ?: if (isVi) "mặc định" else "default"
                    "$k=$v"
                }
                pairs.joinToString(", ")
            }
            else -> raw
        }
        return rollbackOldValue(formatted)
    }

    fun phaseBadgeLabel(phase: ApplyPhase): String = when (phase) {
        ApplyPhase.NOT_APPLIED -> badgeNotApplied
        ApplyPhase.APPLYING -> badgeApplying
        ApplyPhase.APPLIED -> badgeApplied
        ApplyPhase.FAILED -> badgeFailed
        ApplyPhase.UNAVAILABLE -> badgeUnavailable
    }

    companion object {
        fun of(language: AppLanguage): AppStrings = when (language) {
            AppLanguage.VI -> Vietnamese
            AppLanguage.EN -> English
        }

        val Vietnamese = AppStrings(
            language = AppLanguage.VI,
            appTitle = "Xach & Go",
            switchLangLabel = "Tiếng Việt",
            labelLanguageSetting = "Ngôn ngữ",
            labelThemeSetting = "Giao diện",
            toggleThemeDesc = "Chuyển giao diện Sáng / Tối",
            themeSystemLabel = "Hệ thống",
            themeLightLabel = "Sáng",
            themeDarkLabel = "Tối",
            statusConnected = "Đã kết nối ADB",
            statusDisconnected = "Chưa kết nối ADB",
            topStatusConnected = "Đã kết nối",
            topStatusDisconnected = "Chưa kết nối",
            statusBusy = "Đang xử lý...",
            statusBlockedPre2020 = "Chỉ xem (<2020)",
            errorDismiss = "Đóng",
            errorSendGithub = "Gửi lỗi GitHub",
            updateChecking = "Đang kiểm tra bản cập nhật...",
            updateUpToDate = { ver -> "Bạn đang dùng bản mới nhất ($ver)" },
            updateAvailableTitle = { ver -> "Có bản cập nhật mới: $ver" },
            updateDownloadInstall = "Tải & Cài đặt",
            updateDownloading = { pct -> "Đang tải bản cập nhật... $pct%" },
            updateReadyInstall = "Đã tải xong — Cài đặt ngay",
            updateOpenBrowser = "Mở trang tải",
            updateCheckNow = "Kiểm tra cập nhật",
            updateInstallPermissionNeeded = "Hãy cấp quyền Cài đặt ứng dụng không xác định rồi bấm Cài đặt ngay.",
            updateShaVerifiedBadge = "Đã xác thực mã SHA-256",
            updateDismiss = "Ẩn",
            sectionDeviceAndDriver = "Thông tin máy & Hồ sơ tối ưu",
            labelDeviceModel = "Thiết bị",
            labelFormFactorPhone = "Điện thoại",
            labelFormFactorTablet = "Máy tính bảng",
            labelAndroidSdk = "Phiên bản",
            labelRomRegion = "Vùng phần mềm",
            labelYearEligibility = "Chuẩn đời máy (>= 2020)",
            labelYearPassed = "Đạt chuẩn an toàn",
            labelYearFailed = "Không đạt (Khóa chỉnh sửa)",
            labelGmsStatus = "Dịch vụ Google",
            labelGmsSystem = "Tích hợp hệ thống",
            labelGmsUser = "Cài đặt bổ sung",
            labelGmsNone = "Không có dịch vụ Google",
            labelDriverProfile = "Hồ sơ máy",
            labelDriverNotes = "Lưu ý tương thích dòng máy",
            labelDriverSourceUrl = "Đường dẫn nguồn hồ sơ (GitHub)",
            btnReloadDriver = "Tải lại hồ sơ máy",
            sectionWirelessAdb = "Kết nối Gỡ lỗi không dây",
            adbReadySummary = { count -> "Đã kết nối • $count gói ứng dụng" },
            adbDetectedPairingPort = { port -> "Đã thấy cổng ghép đôi: $port" },
            adbDetectedConnectPort = { port -> "Sẵn sàng kết nối (cổng $port)" },
            adbPhaseLabel = { phase ->
                when (phase) {
                    AdbConnectionPhase.DISCONNECTED -> "Chưa kết nối"
                    AdbConnectionPhase.DISCOVERING -> "Đang dò cổng"
                    AdbConnectionPhase.PAIRING -> "Đang ghép đôi"
                    AdbConnectionPhase.CONNECTING -> "Đang kết nối"
                    AdbConnectionPhase.VERIFYING -> "Đang đồng bộ"
                    AdbConnectionPhase.CONNECTED -> "Đã sẵn sàng"
                    AdbConnectionPhase.PAIRING_REQUIRED -> "Cần ghép đôi mới"
                    AdbConnectionPhase.ERROR -> "Kết nối lỗi"
                }
            },
            labelPairPort = "Cổng ghép đôi",
            labelPairCode = "Mã 6 số",
            btnPairAndConnect = "Ghép đôi & Kết nối",
            btnReconnectAdb = "Kết nối ADB ngay",
            btnRefreshStatus = "Đồng bộ lại",
            btnOpenDevOptions = "Mở Tùy chọn nhà phát triển",
            btnQuickPairNotif = "Ghép đôi qua thông báo",
            btnStopQuickPairNotif = "Tắt thông báo ghép đôi",
            quickPairNotifActiveBadge = "Thông báo ghép đôi đang bật",
            quickPairNotifDesc = "Mở Ghép đôi bằng mã → kéo thanh thông báo → gõ đúng 6 số.",
            btnToggleManualPair = "Nhập cổng & mã thủ công",
            btnHideManualPair = "Ẩn nhập thủ công",
            sectionAppUpdate = "Cập nhật ứng dụng",
            currentVersionLabel = { ver -> "Phiên bản hiện tại: $ver" },
            optimizeSummaryTitle = "Mức độ tối ưu",
            optimizePercentSummary = { pct, applied, total -> "Đã áp dụng $pct% ($applied/$total mục khả dụng)" },
            optimizeNeedAdbHint = "Kết nối ADB ở bước 1 để tự động đồng bộ và áp dụng tối ưu.",
            stepFinishTitle = "Tự đóng ADB & Tùy chọn nhà phát triển",
            btnApplyAllOneTap = "Tối ưu ngay (1 chạm)",
            btnApplyAllDone = "Đã tối ưu 100%",
            btnAutoCloseAdb = "Tự đóng ADB & Kết thúc",
            finishDoneTitle = "Đã đóng ADB an toàn",
            finishDoneDesc = "Đã tắt Gỡ lỗi & Tùy chọn nhà phát triển. Lưu ý: app Ngân hàng / VNeID có thể vẫn kiểm tra Trợ năng, VPN, vị trí giả, bootloader hoặc root.",
            includeArtToggleLabel = "Kèm tối ưu biên dịch nền (chạy lâu hơn ~15 giây)",
            sectionDriverTweaks = "Tinh chỉnh theo hãng máy",
            badgeApplied = "Đã bật",
            badgeNotApplied = "Chờ bật",
            badgeApplying = "Đang bật",
            badgeFailed = "Lỗi",
            badgeUnavailable = "Không hỗ trợ",
            featNotifTitle = "Chống trễ thông báo",
            featNotifDesc = "Ưu tiên chạy nền cho Dịch vụ Google và ứng dụng nhắn tin để không trễ tin.",
            featNotifInputLabel = "Mã gói ứng dụng (cách nhau dấu phẩy)",
            btnApplyNotif = "Áp dụng ưu tiên chạy nền",
            btnOpenAutostart = "Mở Tự khởi chạy hãng",
            featDnsTitle = "Chặn quảng cáo DNS riêng tư",
            featDnsDesc = "Lọc quảng cáo cấp hệ thống qua máy chủ AdGuard DNS bên thứ ba (không hao pin). Có thể ảnh hưởng Wi-Fi công ty; tắt/đổi lại bất cứ lúc nào.",
            btnDnsAdguard = "AdGuard DNS",
            btnDnsCloudflare = "Cloudflare",
            btnDnsReset = "Mặc định",
            featAnimTitle = "Tăng tốc hiệu ứng 0.5x",
            featAnimDesc = "Rút ngắn hiệu ứng chuyển cảnh xuống 0.5x giúp phản hồi nhanh hơn.",
            btnAnimFast = "Tốc độ 0.5x",
            btnAnimDefault = "Mặc định 1.0x",
            featLocaleTitle = "Bật Tiếng Việt hệ thống",
            featLocaleDesc = "Áp dụng ngôn ngữ vi-VN cho máy nội địa Trung Quốc hỗ trợ.",
            btnApplyLocaleVi = "Áp dụng Tiếng Việt",
            featArtTitle = "Biên dịch mượt ứng dụng",
            featArtDesc = "Chạy trình biên dịch nền giúp mở ứng dụng mượt hơn.",
            btnRunArt = "Chạy ngay",
            featBankingTitle = "Ẩn gỡ lỗi cho Ngân hàng & VNeID",
            featBankingDesc = "Tắt Gỡ lỗi & Tùy chọn nhà phát triển rồi ngắt phiên an toàn. Không thay đổi Trợ năng, VPN, vị trí giả, bootloader hoặc root.",
            btnHideAdb = "Đóng ADB ngay",
            debloatNoDriver = "Chưa có hồ sơ máy hợp lệ.",
            debloatSearchHint = "Tìm tên ứng dụng hoặc mã gói...",
            btnDebloatAllRecommended = { count -> "Dọn nhanh Khuyên dùng ($count app)" },
            debloatProgressLabel = { pct, done, total -> "Đã dọn $pct% ($done/$total app Khuyên dùng)" },
            filterAll = "Tất cả",
            filterRecommended = "Khuyên dùng",
            filterFrozen = "Đã đóng băng",
            debloatEmptyFilter = "Không có ứng dụng nào khớp bộ lọc.",
            btnDisableApp = "Tắt",
            btnDisabledApp = "Đã tắt",
            btnLockedTier = "Khóa",
            btnFreezeApp = "Đóng băng",
            btnFrozenApp = "Đã đóng băng",
            sectionRollback = "Khôi phục nhanh (1 chạm)",
            rollbackEmpty = "Chưa có thay đổi nào cần khôi phục.",
            rollbackOldValue = { v -> "Giá trị trước đó: ${v.ifBlank { "Mặc định" }}" },
            btnRollbackOneTap = "Khôi phục",
            sectionLogsAndReport = "Nhật ký & Báo lỗi",
            logsEmpty = "Chưa có nhật ký hoạt động nào.",
            btnReportGithub = "Gửi nhật ký báo lỗi lên GitHub",
            btnCopyLogs = "Sao chép nhật ký",
            btnShareLogs = "Chia sẻ tệp nhật ký",
            copiedLogsToast = "Đã sao chép nhật ký chẩn đoán (đã che mã ghép đôi).",
            dialogBugTitle = "Gửi báo lỗi lên GitHub",
            dialogBugSubtitle = "Nhật ký chẩn đoán tự động ẩn mã ghép đôi 6 số trước khi gửi.",
            dialogBugDescLabel = "Mô tả lỗi bạn gặp phải",
            dialogBugDescPlaceholder = "Ví dụ: Ghép đôi báo lỗi hoặc không tắt được ứng dụng...",
            dialogBugPreviewLabel = "Xem trước dữ liệu chẩn đoán",
            dialogBugSubmitGithub = "Sao chép & Mở GitHub",
            dialogCancel = "Hủy",
            navHome = "Trang chủ",
            navTweaks = "Tinh chỉnh",
            navApps = "Ứng dụng",
            navSettings = "Cài đặt",
            errorViewDetails = "Xem chi tiết",
            errorDetailsDialogTitle = "Chi tiết lỗi kỹ thuật",
            errorFixOpenDevOptions = "Mở Tùy chọn nhà phát triển",
            errorFixPairAdb = "Mở ghép đôi ADB",
            errorFixReloadDriver = "Thử tải lại hồ sơ",
            healthBatteryLabel = { pct, temp ->
                if (temp != null) "Pin $pct% (${"%.1f".format(Locale.US, temp)}°C)" else "Pin $pct%"
            },
            healthStorageLabel = { freeGb -> "Trống ${"%.1f".format(Locale.US, freeGb)} GB" },
            healthRamLabel = { freeMb -> "RAM trống ${freeMb} MB" },
            presetRecommendedTitle = "Chuẩn (Khuyên dùng)",
            presetRecommendedDesc = "Mượt, chặn quảng cáo DNS, chống trễ thông báo, dọn rác an toàn.",
            presetBatteryTitle = "Pin tối đa",
            presetBatteryDesc = "Thêm đóng băng nền sâu, ngủ sâu Doze nhanh, dọn bộ nhớ đệm.",
            presetSmoothTitle = "Mượt & Game",
            presetSmoothDesc = "Hiệu ứng 0.5x, tắt làm mờ nặng, chạm nhạy 250ms, làm mới mượt.",
            tweaksSearchHint = "Tìm tinh chỉnh (ví dụ: DNS, 120Hz, Pin, Mờ)...",
            catAll = "Tất cả",
            catNotif = "Thông báo",
            catDisplaySmooth = "Mượt & Màn hình",
            catBatteryBg = "Pin & Nền",
            catPrivacyNet = "Riêng tư & Mạng",
            catCnBanking = "Hệ thống & Ngân hàng",
            notifPickerHint = "Chạm để chọn ứng dụng cần nhận thông báo tức thì:",
            notifCustomToggle = "Nhập mã gói ứng dụng khác",
            featAnimInstant = "Tắt (0.0x)",
            featRefreshTitle = "Tần số quét màn hình",
            featRefreshDesc = "Khóa 120Hz/90Hz siêu mượt hoặc 60Hz tiết kiệm pin (có thể khôi phục mặc định).",
            btnRefreshDefault = "Mặc định",
            btnRefresh60 = "60Hz Pin",
            btnRefresh90 = "90Hz",
            btnRefresh120 = "120Hz Mượt",
            featBlurTitle = "Tắt làm mờ cửa sổ (Giảm giật lag GPU)",
            featBlurDesc = "Thay hiệu ứng mờ nền nặng bằng nền phẳng giúp cuộn và đa nhiệm mượt hơn (Android 12+).",
            btnBlurDisable = "Tắt làm mờ",
            btnBlurEnable = "Bật mặc định",
            featTrimCacheTitle = "Dọn bộ nhớ đệm (Cache) toàn máy",
            featTrimCacheDesc = "Giải phóng dung lượng rác tạm thời của các ứng dụng mà không mất dữ liệu cá nhân.",
            btnTrimCacheNow = "Dọn Cache ngay",
            featDozeTitle = "Ngủ sâu Doze nhanh khi tắt màn",
            featDozeDesc = "Đưa máy vào trạng thái tiết kiệm pin chờ sớm hơn sau khi tắt màn hình (Android 11+).",
            btnDozeAggressive = "Bật ngủ sâu nhanh",
            btnDozeDefault = "Mặc định",
            featFixedPerfTitle = "Chế độ hiệu năng cố định (Chơi game)",
            featFixedPerfDesc = "Giữ xung nhịp ổn định khi chơi game. Lưu ý: dễ nóng và hao pin hơn, nên tắt sau khi chơi.",
            btnFixedPerfOn = "Bật hiệu năng",
            btnFixedPerfOff = "Tắt",
            featDensityTitle = "Tỉ lệ hiển thị màn hình (DPI)",
            featDensityDesc = "Thu gọn để xem nhiều nội dung hơn hoặc phóng to chữ dễ đọc hơn.",
            btnDensityCompact = "Gọn hơn (-10%)",
            btnDensityLarge = "Chữ lớn (+10%)",
            btnDensityReset = "Mặc định",
            featRamPlusTitle = "Tắt RAM Ảo (RAM Plus)",
            featRamPlusDesc = "Giảm ghi bộ nhớ flash trên máy Samsung / tương thích (khởi động lại sau khi đổi).",
            btnRamPlusOff = "Tắt (0 MB)",
            btnRamPlusDefault = "Mặc định (4 GB)",
            featCaptiveTitle = "Tắt kiểm tra dấu chấm than Wi-Fi",
            featCaptiveDesc = "Khắc phục tình trạng Wi-Fi báo dấu chấm than (!) dù vẫn có mạng trên ROM nội địa.",
            btnCaptiveOff = "Tắt kiểm tra",
            btnCaptiveDefault = "Mặc định",
            btnDnsQuad9 = "Quad9",
            dnsCustomHint = "Tên miền DNS riêng tư (vd: dns.nextdns.io)",
            btnDnsApplyCustom = "Đặt DNS",
            appsFilterAllInstalled = "Tất cả app máy",
            appsSearchAllHint = "Tìm tên ứng dụng để đóng băng hoặc hạn chế chạy nền...",
            btnRestrictBg = "Hạn chế nền",
            btnUnrestrictBg = "Mở lại nền",
            btnPrioritizeNotif = "Ưu tiên tin",
            btnGrantRestricted = "Mở quyền hạn chế",
            btnEnableBack = "Bật lại",
            btnUnfreezeApp = "Gỡ đóng băng",
            btnRollbackAll = { count -> "Khôi phục tất cả ($count mục)" },
            sectionAdvancedDiagTitle = "Chẩn đoán, Nhật ký & Nguồn nâng cao",
            sectionAdvancedDiagDesc = "Dành cho kiểm tra kỹ thuật, tùy chỉnh nguồn hồ sơ và gửi báo lỗi GitHub.",
            btnShowAdvanced = "Mở nâng cao",
            btnHideAdvanced = "Thu gọn",
            adbGateTitle = "Cần kết nối ADB",
            adbGateTweaksDesc = "Kết nối Gỡ lỗi không dây ở Trang chủ để xem và áp dụng tinh chỉnh.",
            adbGateAppsDesc = "Kết nối Gỡ lỗi không dây ở Trang chủ để quét và quản lý ứng dụng trên máy.",
            adbGatePre2020Desc = "Thiết bị ra mắt trước năm 2020 nên các thao tác hệ thống đã được khóa an toàn.",
            btnGoConnectAdb = "Về trang Kết nối",
            rollbackNeedAdbHint = "Kết nối ADB để khôi phục các thay đổi đã lưu.",
            profileApplyNeedAdbHint = "Kết nối ADB để áp dụng cấu hình lên máy. Bạn vẫn có thể xuất tệp dự phòng.",
            dnsCustomToggle = "DNS tùy chỉnh...",
            dnsCustomHide = "Ẩn DNS tùy chỉnh"
        )

        val English = AppStrings(
            language = AppLanguage.EN,
            appTitle = "Xach & Go",
            switchLangLabel = "English",
            labelLanguageSetting = "Language",
            labelThemeSetting = "Appearance",
            toggleThemeDesc = "Toggle Light / Dark theme",
            themeSystemLabel = "System",
            themeLightLabel = "Light",
            themeDarkLabel = "Dark",
            statusConnected = "ADB Connected",
            statusDisconnected = "ADB Offline",
            topStatusConnected = "Connected",
            topStatusDisconnected = "Offline",
            statusBusy = "Working...",
            statusBlockedPre2020 = "Read-only (<2020)",
            errorDismiss = "Dismiss",
            errorSendGithub = "Report on GitHub",
            updateChecking = "Checking for updates...",
            updateUpToDate = { ver -> "You are on the latest version ($ver)" },
            updateAvailableTitle = { ver -> "Update available: $ver" },
            updateDownloadInstall = "Download & Install",
            updateDownloading = { pct -> "Downloading update... $pct%" },
            updateReadyInstall = "Downloaded — Install Now",
            updateOpenBrowser = "Open Release Page",
            updateCheckNow = "Check for Updates",
            updateInstallPermissionNeeded = "Allow installing unknown apps for Xach & Go, then tap Install Now.",
            updateShaVerifiedBadge = "SHA-256 verified",
            updateDismiss = "Hide",
            sectionDeviceAndDriver = "Device & OEM Profile",
            labelDeviceModel = "Device",
            labelFormFactorPhone = "Phone",
            labelFormFactorTablet = "Tablet",
            labelAndroidSdk = "Build",
            labelRomRegion = "ROM Region",
            labelYearEligibility = "2020+ Eligibility",
            labelYearPassed = "Eligible",
            labelYearFailed = "Pre-2020 (Read-Only)",
            labelGmsStatus = "Google Services",
            labelGmsSystem = "System App",
            labelGmsUser = "User Installed",
            labelGmsNone = "Not Present",
            labelDriverProfile = "Profile",
            labelDriverNotes = "Compatibility Notes",
            labelDriverSourceUrl = "Driver Repository URL (GitHub)",
            btnReloadDriver = "Check & Reload Profile",
            sectionWirelessAdb = "Standalone Wireless ADB",
            adbReadySummary = { count -> "Connected • $count packages read" },
            adbDetectedPairingPort = { port -> "Pairing port detected: $port" },
            adbDetectedConnectPort = { port -> "Wireless Debugging ready (port $port)" },
            adbPhaseLabel = { phase ->
                when (phase) {
                    AdbConnectionPhase.DISCONNECTED -> "Offline"
                    AdbConnectionPhase.DISCOVERING -> "Scanning"
                    AdbConnectionPhase.PAIRING -> "Pairing"
                    AdbConnectionPhase.CONNECTING -> "Connecting"
                    AdbConnectionPhase.VERIFYING -> "Syncing"
                    AdbConnectionPhase.CONNECTED -> "Ready"
                    AdbConnectionPhase.PAIRING_REQUIRED -> "Needs Pairing"
                    AdbConnectionPhase.ERROR -> "Error"
                }
            },
            labelPairPort = "Pairing Port",
            labelPairCode = "6-Digit Code",
            btnPairAndConnect = "Pair & Connect",
            btnReconnectAdb = "Connect ADB Now",
            btnRefreshStatus = "Refresh",
            btnOpenDevOptions = "Open Developer Options",
            btnQuickPairNotif = "Pair via Notification",
            btnStopQuickPairNotif = "Stop Pairing Notification",
            quickPairNotifActiveBadge = "Pairing notification active",
            quickPairNotifDesc = "Open Pair with code → pull down notification → enter 6 digits.",
            btnToggleManualPair = "Enter port & code manually",
            btnHideManualPair = "Hide manual input",
            sectionAppUpdate = "App Updates",
            currentVersionLabel = { ver -> "Installed version: $ver" },
            optimizeSummaryTitle = "Optimization Progress",
            optimizePercentSummary = { pct, applied, total -> "$pct% Applied ($applied/$total available items)" },
            optimizeNeedAdbHint = "Connect Wireless ADB in Step 1 to verify and apply optimizations.",
            stepFinishTitle = "Close ADB & Developer Options",
            btnApplyAllOneTap = "Optimize Now (1-Tap)",
            btnApplyAllDone = "100% Optimized",
            btnAutoCloseAdb = "Close ADB & Finish",
            finishDoneTitle = "ADB Closed Safely",
            finishDoneDesc = "ADB & Developer Options are off. Note: Banking / VNeID apps may still check Accessibility, VPN, Mock Location, bootloader, or root status.",
            includeArtToggleLabel = "Include ART background compilation (~15s slower)",
            sectionDriverTweaks = "OEM Driver Tweaks",
            badgeApplied = "Applied",
            badgeNotApplied = "Pending",
            badgeApplying = "Applying",
            badgeFailed = "Failed",
            badgeUnavailable = "Unavailable",
            featNotifTitle = "Notification Delay Fix",
            featNotifDesc = "Whitelists Google Services and messaging apps from Doze limits.",
            featNotifInputLabel = "App package names (comma separated)",
            btnApplyNotif = "Apply Background Whitelist",
            btnOpenAutostart = "Open OEM Autostart",
            featDnsTitle = "Ad-Blocking Private DNS",
            featDnsDesc = "Blocks ads system-wide via third-party AdGuard DNS servers (zero VPN drain). May affect corporate Wi-Fi; optional and reversible anytime.",
            btnDnsAdguard = "AdGuard DNS",
            btnDnsCloudflare = "Cloudflare",
            btnDnsReset = "Default",
            featAnimTitle = "Snappier Animations (0.5x)",
            featAnimDesc = "Sets window, transition, and animator scales to 0.5x.",
            btnAnimFast = "0.5x Fast",
            btnAnimDefault = "1.0x Default",
            featLocaleTitle = "System Vietnamese Locale",
            featLocaleDesc = "Applies vi-VN system locale on supported China ROMs.",
            btnApplyLocaleVi = "Apply vi-VN",
            featArtTitle = "ART App Compilation",
            featArtDesc = "Runs background optimization for smoother app launches.",
            btnRunArt = "Run Now",
            featBankingTitle = "Hide ADB for Banking / VNeID",
            featBankingDesc = "Disables ADB & Developer Options and closes the session. Does not change Accessibility, VPN, Mock Location, bootloader, or root status.",
            btnHideAdb = "Close ADB Now",
            debloatNoDriver = "No valid OEM profile loaded.",
            debloatSearchHint = "Filter by app name or package...",
            btnDebloatAllRecommended = { count -> "Clean All Recommended ($count)" },
            debloatProgressLabel = { pct, done, total -> "$pct% Cleaned ($done/$total Recommended)" },
            filterAll = "All",
            filterRecommended = "Recommended",
            filterFrozen = "Frozen",
            debloatEmptyFilter = "No packages match the selected filter.",
            btnDisableApp = "Disable",
            btnDisabledApp = "Disabled",
            btnLockedTier = "Locked",
            btnFreezeApp = "Freeze",
            btnFrozenApp = "Frozen",
            sectionRollback = "1-Tap Rollback Snapshots",
            rollbackEmpty = "No recorded changes to restore.",
            rollbackOldValue = { v -> "Previous value: ${v.ifBlank { "Default" }}" },
            btnRollbackOneTap = "Restore",
            sectionLogsAndReport = "Logs & Bug Report",
            logsEmpty = "No execution logs yet.",
            btnReportGithub = "Send Error Log to GitHub",
            btnCopyLogs = "Copy Logs",
            btnShareLogs = "Share Log File",
            copiedLogsToast = "Copied sanitized diagnostic logs to clipboard.",
            dialogBugTitle = "Report Bug to GitHub",
            dialogBugSubtitle = "Diagnostic logs automatically redact 6-digit pairing codes.",
            dialogBugDescLabel = "Describe what went wrong",
            dialogBugDescPlaceholder = "Example: Pairing failed or disabling an app was blocked...",
            dialogBugPreviewLabel = "Diagnostic Payload Preview",
            dialogBugSubmitGithub = "Copy & Open Issue",
            dialogCancel = "Cancel",
            navHome = "Home",
            navTweaks = "Tweaks",
            navApps = "Apps",
            navSettings = "Settings",
            errorViewDetails = "View Details",
            errorDetailsDialogTitle = "Technical Error Details",
            errorFixOpenDevOptions = "Open Developer Options",
            errorFixPairAdb = "Open ADB Pairing",
            errorFixReloadDriver = "Retry Profile Load",
            healthBatteryLabel = { pct, temp ->
                if (temp != null) "Battery $pct% (${"%.1f".format(Locale.US, temp)}°C)" else "Battery $pct%"
            },
            healthStorageLabel = { freeGb -> "${"%.1f".format(Locale.US, freeGb)} GB free" },
            healthRamLabel = { freeMb -> "${freeMb} MB RAM free" },
            presetRecommendedTitle = "Balanced (Recommended)",
            presetRecommendedDesc = "Smooth UI, ad-blocking DNS, instant alerts, safe bloat cleanup.",
            presetBatteryTitle = "Max Battery",
            presetBatteryDesc = "Adds deep background freeze, faster Doze sleep, and cache trim.",
            presetSmoothTitle = "Smooth & Gaming",
            presetSmoothDesc = "0.5x animations, no window blur, 250ms touch, high refresh rate.",
            tweaksSearchHint = "Search tweaks (e.g. DNS, 120Hz, Battery, Blur)...",
            catAll = "All",
            catNotif = "Notifications",
            catDisplaySmooth = "Smooth & Display",
            catBatteryBg = "Battery & Background",
            catPrivacyNet = "Privacy & Network",
            catCnBanking = "System & Banking",
            notifPickerHint = "Tap apps to keep instant notifications alive:",
            notifCustomToggle = "Add custom app package",
            featAnimInstant = "Instant (0.0x)",
            featRefreshTitle = "Display Refresh Rate",
            featRefreshDesc = "Lock 120Hz/90Hz smoothness or 60Hz battery saver (reversible to default).",
            btnRefreshDefault = "Default",
            btnRefresh60 = "60Hz Saver",
            btnRefresh90 = "90Hz",
            btnRefresh120 = "120Hz Smooth",
            featBlurTitle = "Disable Window Blurs (Boost GPU Fluidity)",
            featBlurDesc = "Replaces heavy GPU blur layers with crisp surfaces on Android 12+.",
            btnBlurDisable = "Disable Blurs",
            btnBlurEnable = "Default",
            featTrimCacheTitle = "Trim System App Caches",
            featTrimCacheDesc = "Reclaims temporary cache storage across all apps without deleting personal data.",
            btnTrimCacheNow = "Clean Cache Now",
            featDozeTitle = "Faster Deep Doze Sleep",
            featDozeDesc = "Triggers Android idle power saving sooner after screen-off (Android 11+).",
            btnDozeAggressive = "Enable Fast Doze",
            btnDozeDefault = "Default",
            featFixedPerfTitle = "Fixed Performance Mode (Gaming)",
            featFixedPerfDesc = "Locks CPU/GPU clocks for gaming. Note: increases heat & battery drain.",
            btnFixedPerfOn = "Enable Boost",
            btnFixedPerfOff = "Turn Off",
            featDensityTitle = "Display Density Scaling (DPI)",
            featDensityDesc = "Show more content (-10%) or larger readable UI (+10%).",
            btnDensityCompact = "Compact (-10%)",
            btnDensityLarge = "Larger (+10%)",
            btnDensityReset = "Default",
            featRamPlusTitle = "Disable Virtual RAM (RAM Plus)",
            featRamPlusDesc = "Reduces swap overhead on Samsung & compatible OEMs (reboot applies).",
            btnRamPlusOff = "Off (0 MB)",
            btnRamPlusDefault = "Default (4 GB)",
            featCaptiveTitle = "Disable Wi-Fi 'No Internet' Check",
            featCaptiveDesc = "Fixes false 'No Internet (!)' Wi-Fi warnings on China ROMs or restricted networks.",
            btnCaptiveOff = "Disable Check",
            btnCaptiveDefault = "Default",
            btnDnsQuad9 = "Quad9",
            dnsCustomHint = "Custom DNS address (e.g. dns.nextdns.io)",
            btnDnsApplyCustom = "Set DNS",
            appsFilterAllInstalled = "All Installed",
            appsSearchAllHint = "Search any installed app to freeze or restrict background...",
            btnRestrictBg = "Restrict BG",
            btnUnrestrictBg = "Allow BG",
            btnPrioritizeNotif = "Keep Alive",
            btnGrantRestricted = "Allow Restricted",
            btnEnableBack = "Enable",
            btnUnfreezeApp = "Unfreeze",
            btnRollbackAll = { count -> "Restore All ($count items)" },
            sectionAdvancedDiagTitle = "Diagnostics, Logs & Driver Source",
            sectionAdvancedDiagDesc = "Technical logs, custom driver repo URL, and GitHub bug reporting.",
            btnShowAdvanced = "Show Advanced",
            btnHideAdvanced = "Hide",
            adbGateTitle = "ADB Connection Required",
            adbGateTweaksDesc = "Connect Wireless ADB on Home to inspect and apply device tweaks.",
            adbGateAppsDesc = "Connect Wireless ADB on Home to scan and manage installed apps.",
            adbGatePre2020Desc = "Devices launched before 2020 have system actions safely locked.",
            btnGoConnectAdb = "Go to Connect",
            rollbackNeedAdbHint = "Connect ADB to restore saved snapshots.",
            profileApplyNeedAdbHint = "Connect ADB to apply a profile to this device. Export still works offline.",
            dnsCustomToggle = "Custom DNS...",
            dnsCustomHide = "Hide custom DNS"
        )
    }
}
