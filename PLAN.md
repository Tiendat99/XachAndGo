# Xach & Go — Audit Khắc Nghiệt (Tech & Business) + Kế Hoạch Sửa Chữa (`PLAN.md`)

> **Ngày đánh giá:** 2026-12-28  
> **Phiên bản được audit:** `v3.0.0` (`versionCode = 12`, commit `f900945`)  
> **Nguyên tắc chấm điểm:** Không nể nang, không chấm theo cảm tính README/CHANGELOG. Mọi điểm trừ đều có **bằng chứng trực tiếp trong code, driver JSON, CI/CD hoặc số liệu GitHub thực tế**. Điểm `7+` chỉ dành cho mức production-ready có user thật và vận hành bền vững.

---

## 1. Bảng điểm tổng hợp (Brutal Scorecard)

| Trục | Điểm | Xếp loại | Kết luận 1 dòng |
|---|---:|---|---|
| **Kỹ thuật (Tech)** | **4.8 / 10** | Dưới trung bình | Ý tưởng bảo vệ fail-closed tốt, nhưng dính bug thật (share file hỏng 100%, deadlock mDNS, race tắt ADB), God ViewModel 3,175 dòng và reflection mỏng manh. |
| **Kinh doanh & Sản phẩm (Business)** | **2.3 / 10** | Báo động đỏ | **0 star / 0 fork / 0 issue** sau 29 ngày & 12 release ("v3.0.0" ảo); không có đường lên Play Store, không monetization, chưa có user thật. |
| **TỔNG HỢP (50% Tech / 50% Business)** | **3.6 / 10** | **Chưa sẵn sàng ra thị trường** | Một bản PoC/side-project kỹ thuật thú vị nhưng đang được đóng gói như sản phẩm v3.0.0 trước khi kiểm chứng PMF và sửa lỗi lõi. |

### 1.1. Chi tiết điểm Kỹ thuật (Tech — **4.8 / 10**)

| Hạng mục | Trọng số | Điểm | Bằng chứng chính |
|---|---:|---:|---|
| Kiến trúc & Khả năng bảo trì | 15% | **3.5** | `MainViewModel.kt` **3,175 dòng**, `OptimizationEngine.kt` **1,644 dòng**, `AppComponents.kt` **1,481 dòng**, `AppStrings.kt` **1,085 dòng** (không dùng Android `strings.xml`); 63% tweak trong `drivers/` bị copy-paste. |
| Bảo mật & An toàn hệ thống | 20% | **6.0** | Có `SafetyGate`, atomic `SnapshotManager`, `allowBackup="false"`, POSIX quoting, chặn cài khi lệch chữ ký APK. Trừ nặng: fallback cache không verify SHA-256, lưu khóa RSA plaintext, JitPack không scope, không kiểm tra `versionCode` chống downgrade, `ConfigProfileManager` bỏ sót `driver.protectedPackages`. |
| Độ tin cậy & Bug thực chiến | 25% | **4.0** | Bug P0/P1 thật: `FileProvider` sai path (`shared_profiles`/`shared_logs`), deadlock `resolving` trong `WirelessAdbDiscovery`, `hideAdbForBanking` dùng `execBatch` bị ngắt giữa chừng, đọc/ghi file unbounded trên Main Thread, `restrictAllBatteryHogs` thiếu gate mutation, double-connect khi auto-resume. |
| Chất lượng dữ liệu Driver & Logic | 15% | **3.5** | Chỉ **128 package duy nhất** (vs 1,000+ của UAD-NG); chỉ **5/187** entry khác `Recommended`; `xiaomi_cn.json` chứa `com.miui.msa.global`; hardcode toàn bộ Huawei/Meizu là `CN`; gắn `XAA` (US unlocked) là `CARRIER`; auto-tắt Print Spooler / Digital Wellbeing / Google Meet. |
| Hiệu năng, Build & Packaging | 10% | **6.0** | Điểm cộng: R8 full mode, shrinkResources, APK ~12.2 MB, không ôm OkHttp/Gson. Trừ: universal APK (không ABI split cho Conscrypt), silent fallback debug signing ở local release build, dùng API AGP cũ `applicationVariants.all`, thiếu Baseline Profile / detekt / ktlint / dependency locking. |
| Kiểm thử & CI/CD | 10% | **6.5** | Điểm cộng: 21 bộ JVM/Robolectric/Compose test (**7,201 LOC test / 19,242 LOC main ≈ 37%**), CI check `validate_drivers.py` & `apksigner`. Trừ: `emulator-test.yml` chỉ chạy thủ công (`workflow_dispatch`), `DeviceAndAppSmokeTest` 78 dòng chỉ bấm 4 tab offline, không có test E2E trên máy OEM nội địa thật. |
| UX/UI, Accessibility & i18n | 5% | **5.5** | Điểm cộng: Material 3 gọn, Dark/Light contrast rõ, 143 `testTag`, offline gate sạch. Trừ: bỏ qua hệ thống i18n chuẩn Android (hỏng per-app locale Android 13+ & Crowdin/Weblate), `AppsScreen` hiện avatar chữ cái + cắt đuôi tên package thô, ép AdGuard DNS không hỏi consent. |

*Kiểm tra toán: `0.15×3.5 + 0.20×6.0 + 0.25×4.0 + 0.15×3.5 + 0.10×6.0 + 0.10×6.5 + 0.05×5.5 = 4.775` → **4.8 / 10**.*

### 1.2. Chi tiết điểm Kinh doanh & Sản phẩm (Business — **2.3 / 10**)

| Hạng mục | Trọng số | Điểm | Bằng chứng chính |
|---|---:|---:|---|
| PMF & Traction thực tế | 25% | **1.5** | **0 stars, 0 forks, 0 watchers, 0 issues** (tạo ngày `2026-11-29`, audit `2026-12-28`). Ship 12 release (4 release trong 1 ngày `2026-12-03`) mà không có vòng lặp phản hồi user. |
| Định vị & Hào kinh tế (Moat) | 20% | **4.0** | Đúng pain point ngách điện thoại xách tay VN (trễ thông báo, bloat CN, tiếng Việt), nhưng moat rất mỏng: kho package nhỏ (128 pkg), không có cộng đồng đóng góp, không có ecosystem như Shizuku, đổi tên `DroidTune` → `XachAndGo` làm gãy nhận diện. |
| Kênh phân phối & Growth | 20% | **2.0** | Gần như **0% cơ hội lên Google Play** (`REQUEST_INSTALL_PACKAGES` + `FOREGROUND_SERVICE_SPECIAL_USE` + ADB shell + `pm uninstall --user 0`). Phân phối chỉ bằng GitHub Releases → rào cản cực lớn với user phổ thông VN + cảnh báo Play Protect; check update qua `api.github.com` không auth dính rate limit 60 req/giờ/IP dưới CGNAT VN. |
| Mô hình kiếm tiền (Monetization) | 15% | **1.0** | MIT open-source thuần, 0 cơ chế doanh thu (freemium, support, B2B licensing cho cửa hàng máy xách tay, affiliate/sponsor). Chi phí bảo trì OEM ROM theo thời gian > doanh thu (0 đ). |
| Niềm tin, Pháp lý & Rủi ro | 10% | **3.5** | Thiếu Privacy Policy / ToS / consent khi chuyển toàn bộ DNS sang bên thứ 3 (`dns.adguard-dns.com`). Tuyên bố "sẵn sàng cho Ngân hàng / VNeID" gây hiểu sai nguy hiểm (ADB chỉ là 1 trong nhiều cờ VNeID/bank kiểm tra). Thiếu bảo vệ phần lớn ngân hàng/ví VN & Laban Key. |
| Kỷ luật vận hành & Bus Factor | 10% | **2.5** | **1 contributor duy nhất** (21/21 commits — bus factor = 1). Version inflation nghiêm trọng (`v1.0.0` → `v3.0.0` trong 24 ngày). Còn fallback secret cũ `DROIDTUNE_KEYSTORE_*` trong CI. |

*Kiểm tra toán: `0.25×1.5 + 0.20×4.0 + 0.20×2.0 + 0.15×1.0 + 0.10×3.5 + 0.10×2.5 = 2.325` → **2.3 / 10**.*

---

## 2. Điểm mạnh thật sự (giữ lại, không đập bỏ)

Để công bằng, repo này **không phải code rác** — nhiều phần được làm kỹ hơn hẳn đa số side-project Android:

1. **Tư duy fail-closed rõ ràng**: [SafetyGate.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/SafetyGate.kt#L131-L426) chặn trước khi gọi shell nếu thiếu ADB, máy `< API 29`, sai allowlist hoặc đụng package hệ thống lõi.
2. **Transport ADB có chiều sâu kỹ thuật**: [PersistentAdbShellSession.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/adb/PersistentAdbShellSession.kt#L43-L474) dùng nonce framing, POSIX `shellQuote`, giới hạn output UTF-8 và abort timer tách thread.
3. **Cơ chế snapshot hoàn tác tử tế**: [SnapshotManager.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/SnapshotManager.kt#L21-L144) ghi file atomic (`tmp` + `fsync` + `renameTo`), giữ baseline ban đầu khi sửa nhiều lần, tự cách ly file corrupt.
4. **Phát hiện xung đột chữ ký APK đúng hướng**: [AppComponents.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/components/AppComponents.kt#L1285-L1344) khóa nút Install khi `signatureMatchesInstalled == false`.
5. **Kỷ luật APK nhẹ & test unit cao**: R8 full mode, không ôm thư viện nặng, 21 bộ unit/Robolectric/Compose test (7,201 dòng), 0 `TODO`/`FIXME`/`HACK`, 143 `testTag`.

---

## 3. Audit Kỹ thuật chi tiết (bằng chứng theo từng mức độ)

### 3.1. P0 — Bug thật & Lỗ hổng chức năng/bảo mật nghiêm trọng

| # | Vấn đề | Bằng chứng (file & dòng) | Tác động thực tế |
|---|---|---|---|
| **T-01** | **Tính năng chia sẻ file JSON Profile & Diagnostic Log hỏng 100%** | [file_paths.xml](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/res/xml/file_paths.xml#L3-L12) chỉ khai báo `updates/`, `logs/`, `profiles/`, nhưng [MainActivity.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/MainActivity.kt#L722-L725) và [MainActivity.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/MainActivity.kt#L748-L756) ghi vào `shared_profiles/` và `shared_logs/`. | `FileProvider.getUriForFile(...)` **luôn ném `IllegalArgumentException`**. Do bị nuốt trong `runCatching`, app im lặng fallback về clipboard/plain-text — toàn bộ luồng share file là dead code. |
| **T-02** | **Deadlock vĩnh viễn hàng đợi mDNS (`resolving = true`)** | [WirelessAdbDiscovery.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/adb/WirelessAdbDiscovery.kt#L280-L307) (`stopTypeLocked`) tăng `generationCounter` nhưng **không** reset `resolving`. Ở [WirelessAdbDiscovery.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/adb/WirelessAdbDiscovery.kt#L411-L425), `onResolveFailed` / `onServiceResolved` return sớm khi lệch generation **mà không gọi `resolving.set(false)` + `drainResolveQueue()`**. | Khi gọi `refreshConnectDiscovery()` hoặc tắt 1 loại discovery lúc đang resolve dở, **mọi lần dò pairing/connect mDNS tiếp theo bị treo cứng** cho tới khi tất cả owner cùng release. |
| **T-03** | **`hideAdbForBanking` tự bắn vào chân mình giữa batch** | [OptimizationEngine.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/features/OptimizationEngine.kt#L918-L926) gọi `execBatch(["...development_settings_enabled 0", "...adb_wifi_enabled 0", "...adb_enabled 0"])`. Trong khi đó [LocalAdbManager.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/adb/LocalAdbManager.kt#L661-L662) (`isStandaloneAdbDisableCommand`) chỉ match lệnh đơn, không match chuỗi `&&`. | Tắt `adb_wifi_enabled 0` giết `adbd` ngay lập tức trước khi `adb_enabled 0` kịp chạy, và ném `AdbStreamClosedException` → báo lỗi thất bại đúng lúc người dùng vừa tắt xong Wireless ADB. |
| **T-04** | **Fallback driver cache bỏ qua kiểm tra SHA-256** | [GitHubDriverLoader.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/GitHubDriverLoader.kt#L219-L237) (`loadAnyCachedFallback`) quét tên file thô trong `cacheDir` theo substring (`lower.contains(m) && lower.contains(region)`) và parse thẳng **không xác thực SHA-256**. Ngoài ra dòng 144/147 ghi cache không atomic (`writeText`). | Khi mạng lỗi hoặc `manifest.json` lỗi SHA-256, cơ chế kiểm toàn vẹn fail-closed bị bypass hoàn toàn — phá vỡ chính cam kết trong [SECURITY.md](file:///home/antigravity/Tiendat99/XachAndGo/SECURITY.md#L18). |
| **T-05** | **Đọc/ghi file unbounded trên Main Thread + nguy cơ `TransactionTooLargeException`** | [MainActivity.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/MainActivity.kt#L225-L249) gọi `openOutputStream` và `bufferedReader().readText()` đồng bộ trên UI thread, **không giới hạn dung lượng** trước khi chuyển cho ViewModel kiểm tra 256 KB. Dòng 201 giữ `importedProfileJsonDraft` trong `rememberSaveable`. [SettingsRestoreScreen.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/screens/SettingsRestoreScreen.kt#L97-L104) parse JSON trực tiếp trong `remember` trên UI thread mỗi lần gõ. | Chọn file JSON lớn → ANR/OOM hoặc crash `TransactionTooLargeException` khi xoay màn hình / app vào background. |
| **T-06** | **Gắn mác `Recommended` (auto-tick tắt) cho tính năng hệ thống hợp lệ** | [SmartJunkCatalog.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/SmartJunkCatalog.kt#L58-L67) và [generic_global.json](file:///home/antigravity/Tiendat99/XachAndGo/drivers/generic_global.json#L189-L219) xếp `com.android.printspooler` (in ấn), `com.google.android.apps.wellbeing` (Digital Wellbeing / Focus Mode / kiểm soát trẻ em), `com.google.android.apps.tachyon` (Google Meet), `com.google.android.wallpaper.livepicker` vào `Recommended`. | Người dùng bấm "Tối ưu 1 chạm" bị âm thầm tắt chức năng in Wi-Fi, gọi video Meet, hẹn giờ tập trung mà không hiểu tại sao. |

### 3.2. P1 — Rủi ro kiến trúc, bảo mật & độ tin cậy lớn

| # | Vấn đề | Bằng chứng (file & dòng) | Tác động |
|---|---|---|---|
| **T-07** | **God ViewModel & các file quá khổ** | `MainViewModel.kt` (**3,175 dòng**), `OptimizationEngine.kt` (**1,644 dòng**), `AppComponents.kt` (**1,481 dòng**), `AppsScreen.kt` (**1,146 dòng**), `TweaksScreen.kt` (**1,105 dòng**). | Sửa 1 tính năng dễ kéo theo regression ở 3 luồng khác; review PR và onboarding contributor gần như bất khả thi. |
| **T-08** | **Reflection cực mỏng manh vào nội bộ `libadb-android:3.1.1`** | [SafeAdbStreamOpener.java](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/io/github/muntashirakon/adb/SafeAdbStreamOpener.java#L36-L41) đọc/ghi private field (`mLastLocalId`, `mOpenedStreams`, `mWriteReady`) và giả danh package `io.github.muntashirakon.adb`; [LocalAdbManager.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/adb/LocalAdbManager.kt#L482-L495) reflection `mHost`/`mPort`. | Bất kỳ bản cập nhật `libadb-android` nào đều có thể làm gãy silent fallback về deadlock gốc. |
| **T-09** | **Khoá updater dễ hỏng & thiếu chống downgrade** | [AppUpdateChecker.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/AppUpdateChecker.kt#L116) gọi `api.github.com` không auth (60 req/giờ/IP → chết ngay dưới CGNAT Viettel/VNPT/FPT). Dòng [276-281](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/AppUpdateChecker.kt#L276-L281) thiếu `release-assets.githubusercontent.com`. Không check `archiveInfo.longVersionCode > installedInfo.longVersionCode`. [extractSigningSha256Digests](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/AppUpdateChecker.kt#L559-L571) gộp bừa `apkContentsSigners` + `signingCertificateHistory` (không check `hasMultipleSigners()`). | Updater vừa dễ lỗi HTTP 403/429/chặn host ở VN, vừa thiếu lớp kiểm tra versionCode chuẩn Android. |
| **T-10** | **Kho Driver cực mỏng, trùng lặp & có dữ liệu sai vùng** | 15 file chỉ có **128 package duy nhất** (187 entry, chỉ **5 entry** khác `Recommended`). 6/30 tweak ID bị copy-paste trên cả **15/15 driver** (90/143 entry = **63% trùng lặp**). [xiaomi_cn.json](file:///home/antigravity/Tiendat99/XachAndGo/drivers/xiaomi_cn.json#L228) chứa `com.miui.msa.global` (gói của ROM Global). [generic_global.json](file:///home/antigravity/Tiendat99/XachAndGo/drivers/generic_global.json#L11) có `protectedPackages: []`. | Dễ tạo cảm giác "chuyên sâu 15 OEM" trên README nhưng thực tế phần lõi gần giống nhau; thiếu rất nhiều bloat HyperOS CN / OriginOS / MagicOS mới. |
| **T-11** | **Phân loại máy & bảo vệ app VN còn thiếu hụt** | [DeviceInspector.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/DeviceInspector.kt#L162-L164) ép **mọi** máy Huawei/Meizu là `CN`; dòng [28-33, 126-131](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/DeviceInspector.kt#L28-L33) xếp `XAA` (Samsung Mỹ bản quốc tế không nhà mạng) là `CARRIER`. [SafetyGate.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/SafetyGate.kt#L87-L99) chỉ bảo vệ 10 bank/ví VN (thiếu VietinBank, Agribank, Sacombank, VIB, HDBank, SHB, MSB, OCB, SeABank, Eximbank, LPBank, ShopeePay, Viettel Money, VNPT Money) và thiếu Laban Key / SwiftKey. | Có thể gán sai driver cho máy Global/Unlocked hoặc không ưu tiên thông báo / lỡ động vào app ngân hàng & bàn phím phổ biến tại VN. |
| **T-12** | **Bug logic nhỏ nhưng rải rác trong `MainViewModel` & `ConfigProfileManager`** | • `restrictAllBatteryHogs()` ([MainViewModel.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/MainViewModel.kt#L1171-L1184)) quên gọi `requireReadyForMutation(...)`.<br>• `syncConnectionState()` ([MainViewModel.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/MainViewModel.kt#L282-L284)) gọi `adb.connectLocal(null)` rồi gọi `performConnectInternal` (connect lần 2!).<br>• `setLanguage()` ([MainViewModel.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/MainViewModel.kt#L304-L312)) không cập nhật `driverStatus`, `auditReport`, error/success banner.<br>• `importAndApplyProfile(..., applyToDevice = false)` ([MainViewModel.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/MainViewModel.kt#L1959-L1966)) ghi đè `SharedPreferences` ngay không cần dialog xác nhận.<br>• [ConfigProfileManager.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/ConfigProfileManager.kt#L326-L329) không check `targetDriver.protectedPackages` và không giới hạn input size ở tầng parser. | Trạng thái UI dễ lệch, tốn roundtrip ADB thừa, import JSON có thể ghi đè danh sách nhóm app của người dùng mà không hỏi trước. |
| **T-13** | **Rủi ro chuỗi cung ứng (Supply Chain) & Bảo vệ khóa riêng** | [settings.gradle.kts](file:///home/antigravity/Tiendat99/XachAndGo/settings.gradle.kts#L20) khai báo `jitpack.io` **không `content { includeGroup(...) }`**; không có `verification-metadata.xml` / Gradle lockfile. [GitHubDriverLoader.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/GitHubDriverLoader.kt#L337-L340) cho phép bất kỳ repo nào trên GitHub nếu URL bị đổi (không pin `owner/repo`). [LocalAdbManager.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/adb/LocalAdbManager.kt#L621-L639) lưu khóa RSA `adb_private.pk8` dạng plaintext PKCS#8 trong `filesDir`. | Mở rộng bề mặt tấn công supply-chain không cần thiết và yếu trước máy root/backup pháp y (dù đã chặn cloud backup). |
| **T-14** | **Privacy redaction & DNS consent chưa đạt chuẩn** | [DiagnosticReportBuilder.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/DiagnosticReportBuilder.kt#L18-L24) chỉ che IPv4 nội bộ & code có tiền tố nhãn — bỏ sót IPv6, IP public, mã 6 số đứng riêng, tên package app nhạy cảm trong log lỗi. [MainViewModel.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/MainViewModel.kt#L2167-L2174) **ép cứng `dns.adguard-dns.com`** trong 1-tap không hỏi đồng ý. | Nguy cơ lộ thông tin khi user bấm report GitHub Issue công khai; chuyển toàn bộ traffic DNS của người dùng sang bên thứ 3 mà không minh bạch có thể làm lỗi Wi-Fi công ty, app bank hoặc link affiliate. |

### 3.3. P2 — Nợ kỹ thuật, i18n, Packaging & Test Gate

- **T-15 (`AppStrings.kt` chống lại chuẩn Android):** 1,085 dòng Kotlin hardcode VI/EN thay vì `res/values/strings.xml` + `values-vi/strings.xml`. Hậu quả: mất hỗ trợ Android 13+ per-app language settings, mất `plurals`, mất Lint kiểm tra thiếu dịch, không dùng được Weblate/Crowdin.
- **T-16 (Điểm số `scorePercent` là vanity metric):** [DeviceAuditScanner.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/features/DeviceAuditScanner.kt#L426-L432) tính `done / (defaultSelected || isApplied).size`. Cài thêm 1 app bloat/hog làm điểm tụt tùy tiện; không đo được delta thật (RAM trống tăng, wakelock giảm, pin chờ cải thiện).
- **T-17 (Build & AGP debt):** [app/build.gradle.kts](file:///home/antigravity/Tiendat99/XachAndGo/app/build.gradle.kts#L107-L108) fallback ký `release` bằng `debug` key; dòng [151-161](file:///home/antigravity/Tiendat99/XachAndGo/app/build.gradle.kts#L151-L161) dùng `applicationVariants.all` / `BaseVariantOutputImpl` (deprecated); dòng [73-82](file:///home/antigravity/Tiendat99/XachAndGo/app/build.gradle.kts#L73-L82) nội suy chuỗi thô vào `buildConfigField`; thiếu `abiFilters`/split cho Conscrypt native libs; thiếu `detekt`/`ktlint`/JaCoCo/Baseline Profile.
- **T-18 (`emulator-test.yml` chỉ là đồ trang trí):** [emulator-test.yml](file:///home/antigravity/Tiendat99/XachAndGo/.github/workflows/emulator-test.yml#L3-L10) chỉ chạy `workflow_dispatch`. [DeviceAndAppSmokeTest.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/androidTest/java/vn/xachandgo/adb/DeviceAndAppSmokeTest.kt#L61-L76) chỉ bấm 4 tab offline — chưa từng kiểm chứng thật `FileProvider`, Wireless ADB, `pm disable-user`, fallback `uninstall -k --user 0`, hay `rollback()` trên máy thật/emulator.
- **T-19 (Trải nghiệm danh sách app nghèo nàn):** [AppsScreen.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/screens/AppsScreen.kt#L224-L237) dùng `AppAvatar` 1 chữ cái + `substringAfterLast('.')` nên người dùng nhìn thấy `"Files"`, `"Service"`, `"Core"` thay vì icon & tên app thật (cũng do không có `QUERY_ALL_PACKAGES` — đánh đổi hợp lý về quyền, nhưng chưa có giải pháp cache label từ `dumpsys package` hoặc database phổ biến).
- **T-20 (Tàn dư rebrand & hidden API):** [release-apk.yml](file:///home/antigravity/Tiendat99/XachAndGo/.github/workflows/release-apk.yml#L39-L59) vẫn fallback secret `DROIDTUNE_KEYSTORE_*`. [DeviceInspector.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/DeviceInspector.kt#L169-L179) dùng reflection hidden API `android.os.SystemProperties.get`.
- **T-21 (`PersistentAdbShellSession` nhỏ):** [PersistentAdbShellSession.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/adb/PersistentAdbShellSession.kt#L376-L385) spawn raw `Thread` mới mỗi lần timeout abort (nên tái sử dụng executor cố định).

---

## 4. Audit Kinh doanh & Sản phẩm (thẳng thắn, không tô hồng)

### 4.1. Sự thật về Traction & "Ảo giác v3.0.0"
- Repo được tạo ngày `2026-11-29`, đến `2026-12-28` (29 ngày): **0 star, 0 fork, 0 watcher, 0 issue**.
- Nhưng đã có **12 bản release** (từ `v1.0.0` đến `v3.0.0`), riêng ngày `2026-12-03` ra liên tiếp **4 release (`v1.4.0`, `v1.5.0`, `v2.0.0`, `v2.1.0`)**.
- **Chẩn đoán:** Bạn đang tối ưu *cảm giác tiến triển* (đẩy feature, refactor UI 3 lần, bump SemVer lớn) thay vì tối ưu *giá trị được người dùng thật xác nhận*. Chưa có bằng chứng 10 người dùng ngoài đời thực cài và dùng hết luồng Wireless ADB → Optimize → Close ADB thành công.

### 4.2. Mâu thuẫn chí tử giữa ICP và Kênh phân phối
- **Người dùng mục tiêu (ICP) bạn đang vẽ:** Người Việt mua điện thoại xách tay Trung/Hàn/Mỹ (Xiaomi CN, OPPO CN, vivo OriginOS, Samsung KR/US) muốn fix trễ thông báo, gỡ rác, dùng tiếng Việt & app ngân hàng.
- **Thực tế kênh phân phối hiện tại:**
  - App **không thể lên Google Play** vì combo quyền/hành vi: `REQUEST_INSTALL_PACKAGES` + `FOREGROUND_SERVICE_SPECIAL_USE` + tự kết nối Wireless ADB + `pm uninstall --user 0`.
  - Tải APK từ GitHub Releases + bật Developer Options + bật "Gỡ lỗi USB (Cài đặt bảo mật)" + nhập mã ghép đôi 6 số → **rớt >80–90% người dùng phổ thông** ngay ở bước cài đặt & Play Protect cảnh báo!
  - Thậm chí sau khi cài, nút kiểm tra cập nhật gọi `api.github.com` không token sẽ liên tục dính **403/429** trên mạng 4G/5G CGNAT ở Việt Nam.

### 4.3. Rủi ro tuyên bố quá đà (Overpromising) với VNeID & Ngân hàng
- Luồng [hideAdbForBanking](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/features/OptimizationEngine.kt#L913-L931) hiển thị banner: *"Đã đóng ADB an toàn! Có thể dùng Ngân hàng / VNeID ngay."*
- **Thực tế:** Ngân hàng VN & VNeID kiểm tra thêm: Accessibility Service đang bật (app auto-click, macro, trợ năng lạ), VPN/Proxy, Mock Location, bootloader mở khóa, root/Magisk/LSPosed, Play Integrity / Key Attestation. Đóng ADB mà vẫn hứa "dùng được ngay" sẽ tạo kỳ vọng sai → mất niềm tin ngay lần đầu khách bị văng app bank.
- Ngoài ra, **không có Privacy Policy / ToS / cảnh báo trách nhiệm** trong app khi tự chuyển DNS sang AdGuard và chạy lệnh cấp UID 2000 (shell).

### 4.4. Hào kinh tế (Moat) hiện gần bằng 0 — nhưng có hướng xoay rất sáng
- Hiện tại: 128 package (nhỏ hơn UAD-NG gần 10x), 1 người maintain (bus factor = 1), không có server/tài khoản/dữ liệu benchmark thực tế. Mỗi năm OEM đổi ROM (HyperOS 3/4, OriginOS 6/7, One UI 8/9) sẽ cần rất nhiều công test máy thật mà 1 cá nhân không thể gánh miễn phí mãi.
- **Cơ hội B2B bị bỏ lỡ hoàn toàn (góc vàng nhất của dự án):**
  - Khách mua lẻ sợ Wireless ADB, **nhưng nhân viên kỹ thuật tại các cửa hàng bán điện thoại xách tay VN thì KHÔNG** — mỗi ngày họ phải "setup máy cho khách" hàng chục chiếc (fix thông báo Zalo/bank, gỡ rác Tàu, bật tiếng Việt, tắt Developer Options trước khi giao máy!).
  - Nếu chuyển góc nhìn thành **công cụ chuẩn hóa setup máy cho shop/thợ + bản miễn phí cộng đồng cho vọc sĩ**, bạn giải quyết đồng thời cả **phân phối** (1 shop = hàng trăm máy/tháng), **doanh thu** (gói Pro / Branded / QR profile cho shop) lẫn **nguồn test máy thật** (hàng chục model CN/KR/US mỗi tuần!).

---

## 5. Kế hoạch hành động cụ thể (Action Plan — làm đúng thứ tự)

### Giai đoạn 1 — Cầm máu lỗi thật (P0, **1–2 ngày**)
- [x] **Sửa T-01 (`FileProvider`)**: Đồng bộ `MainActivity.kt` sang `profiles/` & `logs/` khớp [file_paths.xml](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/res/xml/file_paths.xml) và `DiagnosticReportBuilder.writeReportFile` + thêm test Robolectric xác nhận `FileProvider.getUriForFile` không ném exception (`LauncherIconAndResourcesTest.kt`).
- [x] **Sửa T-02 (`WirelessAdbDiscovery` deadlock)**: Thay cờ `AtomicBoolean` bằng `resolveTokenSeq` / `activeResolveToken` + `finishResolve(token)` trong [WirelessAdbDiscovery.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/adb/WirelessAdbDiscovery.kt) + unit test mô phỏng `refreshConnectDiscovery()` khi resolve đang pending và stop/restart.
- [x] **Sửa T-03 (`hideAdbForBanking`)**: Tách thứ tự thực thi tuần tự trong [OptimizationEngine.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/features/OptimizationEngine.kt): `development_settings_enabled 0` → `adb_enabled 0` → `adb_wifi_enabled 0` (xử lý ngắt socket gọn gàng + báo lỗi từng phần trung thực). Đã cập nhật copy VI/EN trong [AppStrings.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/AppStrings.kt) & [MainViewModel.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/MainViewModel.kt).
- [x] **Sửa T-04 (`GitHubDriverLoader` SHA-256 bypass)**: Đã xóa fallback quét tên file không verify SHA-256 ở [GitHubDriverLoader.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/GitHubDriverLoader.kt); offline fallback bắt buộc khớp SHA-256 từ `manifest.json` đã xác thực + ghi file atomic (`writeTextAtomic` với `.tmp` + `fsync` + `renameTo`).
- [x] **Sửa T-05 (Main-thread I/O & JSON crash)**: Đã đưa đọc/ghi SAF (`openInputStream`/`openOutputStream`) sang `Dispatchers.IO` kèm cap **256 KB** streaming, đổi cả `importedProfileJsonDraft` lẫn `pendingSaveProfileJson` sang `remember`, debounce & chuyển `parseAndValidate` sang `Dispatchers.Default` trong [SettingsRestoreScreen.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/ui/screens/SettingsRestoreScreen.kt). Đã sửa test `XachAndGoUiTest` tự tua Compose virtual clock (`awaitDebouncedProfileNode`).
- [x] **Sửa T-06 (`Recommended` bloat an toàn)**: Đã gỡ `printspooler`, `wellbeing`, `tachyon`, `livepicker`, `dreams.*` khỏi `VERIFIED_SAFE_BLOAT` trong [SmartJunkCatalog.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/SmartJunkCatalog.kt) và hạ xuống `Advanced` kèm cảnh báo tiếng Việt trong `generic_global.json` / `pixel_imported.json` + sync SHA-256.
- [x] **Sửa nhanh T-12**: Đã thêm `requireReadyForMutation(...)` vào `restrictAllBatteryHogs()`; bỏ double `connectLocal(null)` trong `syncConnectionState()`; localize `driverStatus` khi `setLanguage()`; thêm cap 256 KB & lọc `targetDriver.protectedPackages` vào [ConfigProfileManager.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/ConfigProfileManager.kt).
- [x] **Sửa nhanh T-21 (`PersistentAdbShellSession`)**: Thay raw `Thread("xg-adb-abort")` bằng bounded daemon `ThreadPoolExecutor` (4 thread, `xg-adb-abort-N`) + test tái sử dụng thread.

**DoD Giai đoạn 1 (trạng thái thực tế ngày 2026-12-29):**
- [x] `python3 scripts/validate_drivers.py` PASS (15 drivers + 6 common tweaks + SHA-256)
- [x] `./gradlew :app:compileDebugKotlin :app:compileDebugUnitTestKotlin :app:compileDebugAndroidTestKotlin :app:assembleDebug :app:lintAnalyzeDebug --no-daemon` PASS (`lint-definite.xml`: 0 error/fatal, 23 warnings)
- [x] Chạy runtime `testDebugUnitTest` & full `lintDebug` — **PASS trên GitHub Actions CI** (run [`52487902120`](https://github.com/Tiendat99/XachAndGo/actions/runs/52487902120), commit `464ecef`, `5m19s`)
- [ ] Xác minh `hideAdbForBanking` + share JSON/log trên **ít nhất 1 máy Android thật**

### Giai đoạn 2 — Củng cố Bảo mật, Dữ liệu & Kiến trúc lõi (P1, **1–2 tuần**)
- [x] **Sửa T-09 (Updater)**: Thêm `release-assets.githubusercontent.com`, chống downgrade `longVersionCode`, sửa `selectSigningCertificates` dùng `hasMultipleSigners()`, dọn 2 warning `ObsoleteSdkInt`, ưu tiên đọc file tĩnh `raw.githubusercontent.com/.../main/latest.json` với fallback `api.github.com` và kiểm tra `ALLOWED_UPDATE_HOSTS` ngay lúc parse, kèm script `scripts/generate_latest_json.py` tích hợp vào `release-apk.yml` ([AppUpdateChecker.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/AppUpdateChecker.kt)).
- [ ] **Sửa T-10 (Tái cấu trúc Driver)** *(gần xong)*:
  - [x] Gỡ `com.miui.msa.global` khỏi [xiaomi_cn.json](file:///home/antigravity/Tiendat99/XachAndGo/drivers/xiaomi_cn.json), thêm 6 launcher vào `protectedPackages` của [generic_global.json](file:///home/antigravity/Tiendat99/XachAndGo/drivers/generic_global.json), và tách 6 tweak dùng chung ra [drivers/_common.json](file:///home/antigravity/Tiendat99/XachAndGo/drivers/_common.json) + `validate_drivers.py --sync` (giữ mỗi driver JSON tự chứa 1 fetch).
  - [ ] Đồng bộ mở rộng dữ liệu an toàn từ **UAD-NG** (kiểm tra license trước khi dùng).
- [x] **Sửa T-11 (Nhận diện máy & bảo vệ app VN)**: Bỏ `XAA` khỏi `CARRIER_CODES`, thôi ép toàn bộ Huawei/Meizu là `CN` ([DeviceInspector.kt](file:///home/antigravity/Tiendat99/XachAndGo/app/src/main/java/vn/xachandgo/adb/core/DeviceInspector.kt)); bổ sung Laban Key, SwiftKey và 14 ngân hàng/ví VN (VietinBank, Agribank, Sacombank, VIB, HDBank, SHB, MSB, OCB, ShopeePay, Viettel Money, SeABank, LPBank, Eximbank `com.vnpay.EximBankOmni`, VNPT Money `vnptpay.vnptmedia.vnpt.com.vnptpay`).
- [ ] **Sửa T-13 (Supply chain & Keystore)** *(gần xong)*:
  - [x] Scope `jitpack.io` (`com.github.MuntashirAkon` + `com.github.MuntashirAkon.spake2-java`); mã hóa `adb_private.pk8` → `adb_private.pk8.enc` bằng Android Keystore `AES/GCM/NoPadding` + tự migrate giữ ghép đôi + exclude `adb_private.pk8.enc` trong `data_extraction_rules.xml`; unique `.tmp` cho `writeTextAtomic`, `isDefaultPinnedRepoUrl`, và chặn `%2e`/`%2f`/`%5c` multi-encoded path traversal.
  - [ ] Bật Gradle dependency verification (`verification-metadata.xml` — cần mạng Maven Central không bị HTTP 429).
- [ ] **Sửa T-14 (Privacy & Consent)** *(gần xong)*:
  - [x] Nâng cấp `DiagnosticReportBuilder.sanitizeText` che IPv6, IPv4 công khai (giữ nguyên version 4 số có nhãn như `v1.2.3.4`), mã 6 số ngữ cảnh pairing; thêm card Privacy & Risk Notice non-blocking trong `SettingsRestoreScreen.kt` và dòng lưu ý DNS bên thứ 3 AdGuard ở `HomeScreen.kt`/`TweaksScreen`.
  - [ ] Đưa Private DNS ra khỏi default auto-tick trong 1-tap Optimize (chỉ bật khi người dùng chủ động chọn); cân nhắc che tên package nhạy cảm trong log lỗi.
- [x] **Sửa T-07 (Chẻ nhỏ God Files)**: Đã tách `OptimizationEngine.kt` (`1,671 → 215` dòng) thành 5 domain file dưới `features/engine/` (`EngineShellHelpers`, `PackageEngine`, `SystemSettingsEngine`, `DiagnosticsEngine`, `RollbackEngine`) và tách `MainViewModel.kt` (`3,204 → 1,157` dòng, `-64%`) thành 4 collaborator dưới `ui/vm/` (`DriverSyncCoordinator`, `ConnectionController`, `ProfileController`, `OptimizationRunner`) — giữ nguyên 100% API public. *(Còn có thể kéo `MainViewModel.kt` xuống `< 1,000` dòng để khớp chặt Guardrail #4.)*
- [ ] **Sửa T-08 (Giảm rủi ro reflection `libadb`)**: Cân nhắc gửi PR upstream hoặc fork/vendor bản `libadb-android` có fix mất wakeup để loại bỏ reflection package-spoofing trong `SafeAdbStreamOpener.java` và `mHost`/`mPort`.

### Giai đoạn 3 — Chất lượng Engineering & Trải nghiệm (P2, **2–4 tuần**)
- [ ] **Di cư i18n về `res/values/strings.xml` & `values-vi/strings.xml`** (bỏ `AppStrings.kt` 1,085 dòng, bật Android 13+ per-app language).
- [ ] **Thay vanity `scorePercent`** bằng checklist thực tế ("3 mục chưa xử lý • 2 ứng dụng rác tìm thấy") hoặc hiển thị số đo trước/sau thật (số app bị chặn nền, dung lượng cache giải phóng).
- [ ] **Nâng cấp `build.gradle.kts`** *(một phần đã xong)*:
  - [x] Escape `buildConfigField` cho `DRIVER_BASE_URL` và `GITHUB_REPO` ([app/build.gradle.kts](file:///home/antigravity/Tiendat99/XachAndGo/app/build.gradle.kts)).
  - [ ] Bỏ silent debug signing fallback cho task `assembleRelease` (tách build type `staging`/`releaseTest`), chuyển sang AGP Android Components API thay `applicationVariants.all`, bật `detekt` + `ktlint` + JaCoCo/Kover coverage gate + ABI split nếu muốn cắt thêm ~3–4 MB APK.
- [ ] **Tự động hóa kiểm thử thật**: Chạy `emulator-test.yml` trên PR chạm `adb/`/`core/`/`features/`; mở rộng `androidTest` kiểm chứng `FileProvider`, import/export profile, `SnapshotManager` corrupt recovery.

### Giai đoạn 4 — Kiểm chứng Kinh doanh & Phân phối (QUAN TRỌNG NHẤT, chạy song song từ tuần 1!)
- [ ] **Đóng băng thêm tính năng mới** cho tới khi có **ít nhất 20 người dùng thật** (không phải tác giả) chạy trọn flow trên tối thiểu 5 dòng máy thực tế (Xiaomi HyperOS CN, OPPO ColorOS CN, vivo OriginOS, Samsung KR/US, Lenovo Xiaoxin Pad).
- [ ] **Xây kênh phân phối thực tế ngoài GitHub**: Landing page siêu nhẹ tiếng Việt + nút tải trực tiếp + mã SHA-256 + video quay màn hình 45 giây hướng dẫn ghép đôi Wireless ADB + link cộng đồng (VoZ, Tinhte, group Facebook điện thoại xách tay Xiaomi/OPPO/vivo VN) + đăng ký **F-Droid / IzzyOnDroid / Obtainium** (phù hợp với app open-source ngoài Play Store).
- [ ] **Thử nghiệm hướng B2B (shop điện thoại xách tay)**: Phỏng vấn 5–10 chủ shop/kỹ thuật viên bán máy xách tay xem họ có sẵn sàng trả phí (vd. 199k–499k/tháng hoặc license theo cửa hàng) cho **bản setup nhanh bằng 1 click / profile preset riêng của shop + hỗ trợ qua PC USB fallback** (bỏ hẳn nỗi đau ghép đôi Wireless ADB cho thợ!) hay không.
- [ ] **Xóa bỏ overclaim Banking/VNeID**: Thêm mục "Pre-flight Check" chỉ đọc để báo trung thực trạng thái ADB, Developer Options, Mock Location, Accessibility services đang bật — không hứa hão.

---

## 6. Guardrails (Quy tắc không được tái phạm)

1. **Dừng version inflation:** Không bump `MAJOR` (v4.0.0) nếu không có breaking change rõ ràng hoặc milestone user thật. Đóng băng `v3.0.x` chỉ cho bug fix (sửa P0) cho đến khi qua mốc 20+ user test thật.
2. **Không bao giờ ship tính năng share/intent/FGS mà chưa mở thật trên thiết bị vật lý** (tránh tái diễn bug `FileProvider` chết 100%).
3. **Không gộp `Auto-select` cho bất kỳ package hệ thống nào có chức năng người dùng có thể dùng hàng ngày** (in ấn, video call, kiểm soát thời gian, hình nền).
4. **Không thêm tweak mới khi `MainViewModel.kt` vẫn > 1,000 dòng.**
5. **Mọi tuyên bố "đạt chuẩn / an toàn / sẵn sàng cho X" trong README/UI phải có test hoặc điều kiện kiểm chứng trung thực đi kèm.**
