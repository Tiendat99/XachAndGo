<div align="center">

# Xach & Go

**Ứng dụng tối ưu Android siêu nhẹ qua Wireless ADB độc lập (`vn.xachandgo.adb`)**

Không cần Shizuku • Không cần PC sau khi ghép đôi • Bảo vệ Fail-Closed • Hoàn tác Snapshot 1 chạm

[![Android CI](https://github.com/Tiendat99/XachAndGo/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Tiendat99/XachAndGo/actions/workflows/android-ci.yml)
[![Release APK](https://github.com/Tiendat99/XachAndGo/actions/workflows/release-apk.yml/badge.svg)](https://github.com/Tiendat99/XachAndGo/actions/workflows/release-apk.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)](app/build.gradle.kts)
[![APK Budget](https://img.shields.io/badge/Release%20APK-%3C%2050%20MB-0ea5e9)](scripts/verify-apk.ps1)

[English](README.md) | **Tiếng Việt**

<br/>

[![Tải APK](https://img.shields.io/badge/T%E1%BA%A3i%20APK-Latest%20Release-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Tiendat99/XachAndGo/releases/latest/download/XachAndGo.apk)
[![Phiên bản](https://img.shields.io/github/v/release/Tiendat99/XachAndGo?style=for-the-badge&label=GitHub%20Release&color=0ea5e9)](https://github.com/Tiendat99/XachAndGo/releases/latest)

</div>

---

**Xach & Go** là ứng dụng mã nguồn mở viết bằng Kotlin & Jetpack Compose (Material 3) dành cho **máy chính hãng (Global/VN)** và **điện thoại / máy tính bảng xách tay (CN / KR / US / JP)** ra mắt từ năm 2020 trở lên (`first_api_level >= 29`, Android 10+). Ứng dụng tích hợp sẵn **Wireless ADB Client** (`libadb-android:3.1.1`) và chỉ tải **đúng 1 file Driver JSON của hãng** được xác thực **SHA-256**.

## Mục lục

1. [Điểm nổi bật](#1-điểm-nổi-bật)
2. [Kiến trúc & Luồng an toàn](#2-kiến-trúc--luồng-an-toàn)
3. [Ma trận thiết bị hỗ trợ](#3-ma-trận-thiết-bị-hỗ-trợ)
4. [Tính năng & Module chính](#4-tính-năng--module-chính)
5. [Hướng dẫn sử dụng nhanh](#5-hướng-dẫn-sử-dụng-nhanh)
6. [Lưu ý rủi ro & An toàn khi dùng ADB can thiệp hệ thống](#6-lưu-ý-rủi-ro--an-toàn-khi-dùng-adb-can-thiệp-hệ-thống)
7. [Build & Kiểm thử cho lập trình viên](#7-build--kiểm-thử-cho-lập-trình-viên)
8. [Cấu hình CI/CD & Driver URL](#8-cấu-hình-cicd--driver-url)
9. [Đóng góp, Tài liệu & Bảo mật](#9-đóng-góp-tài-liệu--bảo-mật)

---

## 1. Điểm nổi bật

- **Wireless ADB độc lập**: `LocalAdbManager` tự sinh khóa **RSA-2048** (mã hóa bằng Android Keystore AES-256-GCM trong `adb_private.pk8.enc`, loại trừ khỏi backup thiết bị qua `data_extraction_rules.xml`) + chứng chỉ **X.509 v3** trong `filesDir`, giữ phiên shell bền bỉ (`PersistentAdbShellSession`), dò cổng mDNS kèm tự làm mới khi port đổi (`WirelessAdbDiscovery`), đọc sẵn trạng thái Developer Options để hướng dẫn đúng theo hãng (`AdbSetupInspector`) và ghép đôi 6 số qua thanh thông báo (`WirelessPairingNotificationService`).
- **Tối giản tuyệt đối khi chưa kết nối ADB (`AdbRequiredGate`)**: Khi offline, `Trang chủ` chỉ hiện duy nhất thẻ kết nối (ẩn thẻ `0%` chưa quét & nút mờ), `Tinh chỉnh` và `Ứng dụng` chỉ hiện 1 thẻ khóa gọn gàng dẫn về kết nối, còn `Cài đặt` vẫn cho đổi Giao diện/Ngôn ngữ, kiểm tra cập nhật, xem chẩn đoán, kiểm tra nhanh trước khi mở Ngân hàng/VNeID và xuất JSON nhưng khóa mọi thao tác ghi lên máy cả ở UI lẫn `MainViewModel`.
- **Tự nhận diện rác, kiểm toán cấu hình & UI Minimalist**: Biểu tượng tối giản thân thiện hình điện thoại + dấu tích xanh ngọc (`#34A853` -> `#1E8E3E` -> `#137333`) cùng giao diện Material 3 đạt chuẩn tương phản WCAG AA (`XachAndGoTheme`, `MinimalSegmentedControl`, `MinimalScoreRing`, `GroupedSurface`, `ExpandableSectionCard`), tích hợp `SmartJunkCatalog` (tự nhận diện rác đa hãng, app telemetry/quảng cáo và app ngốn pin nền; không tự tắt tính năng người dùng như In ấn, Digital Wellbeing, Google Meet, hình nền động) và `DeviceAuditScanner` (đề xuất 1 chạm đo ni đóng giày theo màn hình Hz, blur, RAM ảo, bộ nhớ trống của máy; Private DNS bên thứ 3 mặc định opt-in).
- **APK siêu nhẹ (< 50 MB)**: Dùng R8 Full Mode cùng `HttpURLConnection` & `org.json` chuẩn Android (APK release ~12.2 MB).
- **Tải đúng 1 Driver OEM**: Nhận diện hãng, vùng ROM, loại máy (`Phone` / `Tablet >= 600dp`) và GMS trước, rồi tải `manifest.json` + **1 file driver JSON xác thực SHA-256** kèm cache ngoại tuyến fail-closed. 6 tinh chỉnh nền dùng chung được quản lý tập trung tại `drivers/_common.json` và đồng bộ qua `scripts/validate_drivers.py --sync`.
- **Snapshot hoàn tác 1 chạm**: Ghi lại trạng thái trước khi sửa cho 11 loại thao tác (`SnapshotManager`), tự xóa snapshot nếu lệnh lỗi và khôi phục sạch sẽ chỉ với 1 chạm.

---

## 2. Kiến trúc & Luồng an toàn

```mermaid
flowchart LR
    A["1. DeviceInspector\nHãng, Vùng ROM, first_api_level >= 29, GMS"] --> B["2. GitHubDriverLoader\nTải manifest.json + 1 Driver JSON\nKiểm tra SHA-256 & Cache"]
    B --> C["3. LocalAdbManager\nRSA-2048 (Keystore) / X.509 v3\nGhép đôi 1 lần -> Tự kết nối mDNS"]
    C --> D{"4. Fail-Closed SafetyGate\nADB Online & API >= 29?\nKhông thuộc CORE_SYSTEM / Protected?\nĐúng mức Recommended?"}
    D -- Chặn --> E["Từ chối thao tác\nKhông gọi Shell"]
    D -- Cho phép --> F["5. SnapshotManager\nLưu trạng thái hoàn tác"]
    F -- Lưu lỗi --> E
    F -- Đã lưu --> G["6. OptimizationEngine\nChạy lệnh ADB an toàn + Fallback"]
    G -- Lỗi Shell --> H["Tự động xóa Snapshot"]
    G -- Thành công --> I["Sẵn sàng Hoàn tác 1 chạm"]
```

---

## 3. Ma trận thiết bị hỗ trợ

Toàn bộ 15 hồ sơ OEM nằm trong [`drivers/manifest.json`](drivers/manifest.json) (dùng chung 6 tinh chỉnh nền từ [`drivers/_common.json`](drivers/_common.json)) và được CI kiểm tra tự động (`scripts/validate_drivers.py` + `DriverCatalogValidationTest`).

| Hãng / Dòng máy | Vùng ROM | Driver ID | Loại máy | GMS | Ép `vi-VN` | Lưu ý đặc thù |
|---|---|---|---|---|---|---|
| **Samsung** (Galaxy Phone & Tab) | `GLOBAL` | [`samsung_global`](drivers/samsung_global.json) | Phone / Tablet | Có | Không | One UI Global / VN |
| **Samsung xách tay** (Hàn / Mỹ / Nhật) | `CARRIER` | [`samsung_kr_us`](drivers/samsung_kr_us.json) | Phone / Tablet | Có | Không | Tắt an toàn app nhà mạng SKT / KT / LGU+ / Verizon / AT&T |
| **Xiaomi / Redmi / POCO** | `GLOBAL` | [`xiaomi_global`](drivers/xiaomi_global.json) | Phone / Tablet | Có | Không | HyperOS / MIUI Global |
| **Xiaomi / Redmi** nội địa | `CN` | [`xiaomi_cn`](drivers/xiaomi_cn.json) | Phone / Tablet | Tùy chọn | Có | Bật thêm *Gỡ lỗi USB (Cài đặt bảo mật)* |
| **OPPO / realme / OnePlus** | `GLOBAL` | [`oppo_global`](drivers/oppo_global.json) | Phone / Tablet | Có | Không | ColorOS / realme UI Global |
| **OPPO / OnePlus / realme** nội địa | `CN` | [`oppo_cn`](drivers/oppo_cn.json) | Phone / Tablet | Tùy chọn | Có | Bật thêm *Tắt giám sát quyền* |
| **vivo / iQOO** | `GLOBAL` | [`vivo_global`](drivers/vivo_global.json) | Phone / Tablet | Có | Không | Funtouch OS Global |
| **vivo / iQOO** nội địa | `CN` | [`vivo_cn`](drivers/vivo_cn.json) | Phone / Tablet | Tùy chọn | Có | Tự fallback `uninstall -k --user 0` / `suspend` |
| **Lenovo Xiaoxin Pad / Legion Tab** | `CN` | [`lenovo_cn`](drivers/lenovo_cn.json) | Tablet | Tùy chọn | Có | ZUI CN cho Tablet |
| **HONOR** nội địa | `CN` | [`honor_cn`](drivers/honor_cn.json) | Phone / Tablet | Tùy chọn | Có | MagicOS CN |
| **ZTE / Nubia / RedMagic** nội địa | `CN` | [`zte_nubia_cn`](drivers/zte_nubia_cn.json) | Phone / Tablet | Tùy chọn | Có | MyOS / RedMagic OS (hỗ trợ 144Hz) |
| **Meizu** nội địa | `CN` | [`meizu_cn`](drivers/meizu_cn.json) | Phone | Tùy chọn | Có | Flyme OS CN |
| **Huawei** nội địa | `CN` | [`huawei_cn`](drivers/huawei_cn.json) | Phone / Tablet | **Không** | Có | HarmonyOS / EMUI (`gmsCapable: false`; khóa sửa GMS) |
| **Google Pixel** (US / JP) | `GLOBAL` | [`pixel_imported`](drivers/pixel_imported.json) | Phone / Tablet | Có | Không | Pixel UI |
| **HONOR / TECNO / Infinix / HMD / Motorola / Sony / ASUS** | `GLOBAL` | [`generic_global`](drivers/generic_global.json) | Phone / Tablet | Có | Không | Hồ sơ chuẩn chung cho máy Global |

---

## 4. Tính năng & Module chính

1. **Tổng quan, Tự nhận diện thông minh & Tối ưu 1 chạm (`HomeScreen`)**:
   - **Kiểm tra sẵn sàng không cần ADB**: Tự đọc trạng thái Tùy chọn nhà phát triển / Gỡ lỗi không dây và gợi ý 1 dòng đúng hãng máy (`AdbSetupInspector`) kèm nút mở nhanh Cài đặt / Giới thiệu điện thoại.
   - **Kiểm toán thiết bị (`DeviceAuditScanner`)**: Tự quét rác đa hãng + app nghi vấn ngốn pin (`SmartJunkCatalog`), app nhắn tin/ngân hàng Việt Nam và phần cứng thực tế (Hz màn hình, blur, RAM ảo, bộ nhớ) để hiển thị danh sách đề xuất tick chọn 1 chạm cùng vòng tiến độ `MinimalScoreRing`.
   - **Tự đóng ADB & Kết thúc**: tắt tuần tự `development_settings_enabled=0` -> `adb_enabled=0` -> `adb_wifi_enabled=0` (khi còn phiên) và ngắt kết nối ADB. Lưu ý: thao tác này chỉ tắt ADB & Tùy chọn nhà phát triển; app Ngân hàng / VNeID vẫn có thể kiểm tra thêm VPN, Trợ năng (Accessibility), Vị trí giả (Mock Location), bootloader hoặc trạng thái root.
2. **Tinh chỉnh hệ thống & OEM (`TweaksScreen`)**:
   - Private DNS (AdGuard / Cloudflare / Quad9 / tùy chỉnh — mặc định không tự ép sang DNS bên thứ 3), Hoạt ảnh `0.5x` / `0.0x`, **Tần số quét theo phần cứng (`60 / 90 / 120 / 144Hz`)**, Tắt làm mờ GPU, DPI màn hình (`120..640`), Dọn Cache, Ngủ sâu Doze nhanh, Hiệu năng cố định (Android 11+), RAM Ảo (`ram_expand_size`), Captive Portal, ART Dexopt, Ép `vi-VN` (ROM CN) và các `tweaks[]` theo hãng kèm nút khôi phục nhanh.
   - Cho phép lưu ngay danh sách app thông báo hiện tại thành nhóm dùng lại.
3. **Quản lý Ứng dụng, App ngốn pin & Khôi phục nhanh (`AppsScreen`)**:
   - Dọn rác 3 tầng an toàn (`pm disable-user` -> `pm uninstall -k --user 0` -> `pm suspend --user 0`) khóa cứng ở mức `Recommended`, bao gồm cả rác OEM và rác đa hãng từ `SmartJunkCatalog`.
   - Khối **App chạy nền ngốn pin** riêng với nút **Hạn chế tất cả (`restrictAllBatteryHogs`)**, cùng quản lý `Tất cả app máy` (Đóng băng, Hạn chế chạy nền, Ưu tiên thông báo, cấp `ACCESS_RESTRICTED_SETTINGS` Android 13+).
   - Tab gộp `Đã tắt / Đóng băng` có nút **Khôi phục nhanh tất cả**, cùng mục **Danh sách app theo ngữ cảnh** để lưu và áp dụng 1 chạm bộ app giữ thông báo, ngân hàng hoặc bộ app hao pin.
4. **Hoàn tác, Pre-flight Check, Xuất/Nhập JSON & Cài đặt (`SettingsRestoreScreen`)**:
   - Khôi phục từng mục hoặc **Khôi phục tất cả** cho 11 loại snapshot.
   - **Kiểm tra trước khi mở Ngân hàng / VNeID (`SecurityPreflightInspector`)**: thẻ chỉ đọc không cần thêm quyền, hiển thị trạng thái Tùy chọn nhà phát triển, USB ADB, Wireless ADB, VPN đang bật, số dịch vụ Trợ năng (Accessibility), và nhắc kiểm tra thủ công Mock Location / bootloader / root.
   - **Xuất / Nhập cấu hình (JSON)**: Sao chép, lưu file `.json`, chia sẻ (`FileProvider`: `profiles/`, `logs/`, `updates/`) hoặc nhập cấu hình sang máy cùng dòng ROM (`ConfigProfileManager`, giới hạn `256 KB`, lọc lại theo `protectedPackages`).
   - Giao diện 3 chế độ (`Hệ thống`/`Sáng`/`Tối`), chuyển VI/EN, kiểm tra cập nhật ưu tiên tệp tĩnh `latest.json` (`raw.githubusercontent.com`) kèm fallback `api.github.com`, xác thực SHA-256 & chữ ký APK, xuất log chẩn đoán đã ẩn danh / báo lỗi GitHub.

---

## 5. Hướng dẫn sử dụng nhanh

1. Tải APK tại **[Tải APK mới nhất](https://github.com/Tiendat99/XachAndGo/releases/latest/download/XachAndGo.apk)** hoặc [GitHub Releases](https://github.com/Tiendat99/XachAndGo/releases/latest), cài trên Android 10+ (`first_api_level >= 29`).
2. Ở tab **Tổng quan** -> bấm **Mở Tùy chọn nhà phát triển** -> bật **Gỡ lỗi không dây**.
3. Dùng **Ghép đôi qua thông báo** (hoặc nhập Cổng + Mã 6 số thủ công) -> **Ghép đôi & Kết nối**. Những lần sau chỉ cần bấm **Kết nối ADB ngay**.
4. Chọn chế độ 1 chạm (**Khuyên dùng**, **Tiết kiệm pin**, **Mượt & Game**) -> bấm **Tối ưu**, sau đó bấm **Tự đóng ADB & Kết thúc** và kiểm tra mục **Pre-flight Check** trong Cài đặt trước khi mở app Ngân hàng / VNeID.

> [!IMPORTANT]
> **Nâng cấp từ `v2.0.0–v3.0.1` (Đổi khóa ký từ `v3.1.0`):** Do khóa ký cũ đã bị thất lạc, từ bản **`v3.1.0+`** ứng dụng dùng chứng chỉ **RSA-4096** cố định mới (hiệu lực đến năm 2054):
> - **Cert SHA-256 (`v3.1.0+`):** `93f7ccc922b14e5ec180ab67240ae9e18aeb6d2aeff5728c3b8ac7ae49267422`
> - **Thao tác 1 lần duy nhất:** Android không cho cài đè khi khác chữ ký. Hãy hoàn tác các thay đổi nếu cần, gỡ bản `v2.0.0–v3.0.1` (hoặc `v1.x` `vn.droidtune.adb`), rồi cài `v3.1.0`. Từ `v3.1.0` trở đi mọi bản phát hành đều dùng chung khóa này để cập nhật mượt qua app, Obtainium và IzzyOnDroid.

---

## 6. Lưu ý rủi ro & An toàn khi dùng ADB can thiệp hệ thống

> [!WARNING]
> **Cần đọc kỹ trước khi chỉnh hệ thống hoặc ứng dụng qua ADB:**
> - **Khóa máy đời cũ (< 2020)**: Thiết bị có `first_api_level < 29` bị khóa ở chế độ chỉ xem để tránh lỗi hệ thống trên ROM cũ.
> - **Giới hạn quyền trên ROM nội địa (`SecurityException`)**: Xiaomi/HyperOS cần bật *Gỡ lỗi USB (Cài đặt bảo mật)*; OPPO/realme cần *Tắt giám sát quyền*; vivo/OriginOS và HONOR/Huawei có thể chặn `pm disable-user` với một số app hãng (app sẽ tự fallback sang `pm uninstall -k --user 0` hoặc `pm suspend --user 0` có thể khôi phục).
> - **DPI & Tần số quét**: Đặt DPI quá nhỏ/lớn hoặc khóa tần số quét cao liên tục có thể làm lệch bố cục chữ hoặc hao pin hơn; hãy khôi phục trong tab **Cài đặt** nếu thấy bất tiện.
> - **Hiệu năng cố định & Doze nhanh**: Khóa xung nhịp game làm máy nóng và tốn pin nhanh hơn; siết nền / Doze mạnh có thể làm trễ thông báo nếu app chưa nằm trong danh sách giữ thông báo.
> - **App Ngân hàng / VNeID**: **Tự đóng ADB & Kết thúc** chỉ tắt Tùy chọn nhà phát triển và ADB — ứng dụng ngân hàng / VNeID vẫn có thể kiểm tra thêm VPN, Trợ năng (Accessibility), Vị trí giả (Mock Location), bootloader hoặc trạng thái root. Hãy xem thẻ **Kiểm tra trước khi mở Ngân hàng / VNeID** trong **Cài đặt**.
> - **Sao lưu trước khi đổi**: Mọi thao tác đều lưu Snapshot trước khi chạy, nhưng bạn nên xuất sẵn file JSON cấu hình và tránh tắt/đóng băng các app lạ ngoài danh sách `Recommended`.

---

## 7. Build & Kiểm thử cho lập trình viên

### Windows (1 lệnh cài toolchain & kiểm thử đầy đủ)

```powershell
git clone https://github.com/Tiendat99/XachAndGo.git xach-and-go
cd xach-and-go

# Cài Temurin JDK 17, kiểm tra SHA-256 Gradle 8.9 wrapper, cài Android SDK API 35 vào .toolchain/
.\scripts\setup-android-env.ps1

# Chạy validate_drivers.py + toàn bộ Unit/Robolectric/Compose tests + Lint + build APK Debug/Release/AndroidTest
.\scripts\verify-apk.ps1
```

### Linux / macOS / Đã có sẵn Android SDK

Yêu cầu: **JDK 17**, **Android SDK (`platforms;android-35`, `build-tools;35.0.0`, `platform-tools`)**, **Python 3.10+**.

```bash
python3 scripts/validate_drivers.py
chmod +x gradlew
./gradlew testGithubDebugUnitTest lintGithubDebug --no-daemon
./gradlew assembleGithubDebug assembleGithubRelease assembleGithubDebugAndroidTest assembleFdroidRelease --no-daemon
```

> [!NOTE]
> Bộ test tự động hiện có **22 bộ kiểm thử JVM/Robolectric/Compose** (`LocalAdbCertificateTest`, `LocalAdbProtocolAndStreamTest`, `WirelessAdbDiscoveryTest`, `AdbSetupInspectorTest`, `FloatingPairingTest`, `DeviceInspectorTest`, `SecurityPreflightInspectorTest`, `GitHubDriverLoaderTest`, `SafetyGateTest`, `SmartJunkCatalogTest`, `SnapshotManagerTest`, `ConfigProfileManagerTest`, `DriverCatalogValidationTest`, `PopularAppsCatalogTest`, `AppUpdateCheckerTest`, `DiagnosticReportBuilderTest`, `OptimizationEngineTest`, `DeviceAuditScannerTest`, `AppStringsTest`, `MainViewModelTest`, `XachAndGoUiTest`, `LauncherIconAndResourcesTest`) cùng kiểm thử thiết bị/emulator `DeviceAndAppSmokeTest`.

---

## 8. Phân phối Sideload, Flavor & CI/CD

- **Chiến lược ưu tiên Sideload**: Xach & Go phát hành theo lộ trình **GitHub Releases / Obtainium → IzzyOnDroid → F-Droid** (không lên Google Play). Đã tắt `dependenciesInfo` (`includeInApk = false`, `includeInBundle = false`).
- **Hai biến thể (Flavor)**:
  - `github` (mặc định): giữ `REQUEST_INSTALL_PACKAGES` và `BuildConfig.SELF_UPDATE_ENABLED = true` (cập nhật qua tệp tĩnh `latest.json`).
  - `fdroid`: gỡ `REQUEST_INSTALL_PACKAGES` (`app/src/fdroid/AndroidManifest.xml`) và tắt tự cập nhật (`SELF_UPDATE_ENABLED = false`).
- **DNS riêng tư hoàn toàn tùy chọn**: Cả Kiểm toán thông minh lẫn `applyPreset` 1 chạm đều **không** tự bật DNS bên thứ ba (`dns.adguard-dns.com`); người dùng tự bật trong Kiểm toán hoặc Tinh chỉnh.
- **Obtainium & Metadata**: Nhập [`docs/obtainium-config.json`](docs/obtainium-config.json) vào Obtainium. Metadata và icon PNG 512×512 nằm tại `fastlane/metadata/android/{en-US,vi}/` (ảnh chụp màn hình thật đang chờ S-08).
- **URL Driver & Giới hạn giấy phép**: Mặc định `https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/` (đổi qua `-PXACHANDGO_DRIVER_BASE_URL=...` hoặc `DRIVER_BASE_URL`). Chỉnh tinh chỉnh nền tại [`drivers/_common.json`](drivers/_common.json) rồi chạy `python3 scripts/validate_drivers.py --sync`. **Không** sao chép dữ liệu/mã UAD-NG (`GPL-3.0`) vào repo giấy phép `MIT` này.
- **Cập nhật tĩnh `latest.json`**: Workflow phát hành gọi `scripts/generate_latest_json.py` và đính kèm `latest.json` vào release; xem hướng dẫn đồng bộ `main/latest.json` trong [`docs/DISTRIBUTION.md`](docs/DISTRIBUTION.md).
- **Ký Release APK & Tái lập build**: Sao chép [`keystore.properties.example`](keystore.properties.example) thành `keystore.properties` khi build local và khai báo đủ 4 secret `XACHANDGO_KEYSTORE_*` cho tag `v*`. Build `fdroid` / unsigned không cần secret (lưu ý: `libadb-android:3.1.1` và `spake2-android:2.2.1` hiện tải từ `jitpack.io` có giới hạn `includeGroup`).

---

## 9. Đóng góp, Tài liệu & Bảo mật

- [`PRIVACY.md`](PRIVACY.md) — Chính sách quyền riêng tư (không theo dõi, danh sách host mạng, mã hóa Keystore, ẩn danh log)
- [`CONTRIBUTING.md`](CONTRIBUTING.md) — Quy trình tạo PR và tiêu chuẩn mã nguồn
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — Kiến trúc chi tiết các module
- [`docs/DRIVER_GUIDE.md`](docs/DRIVER_GUIDE.md) — Hướng dẫn viết Driver OEM + ví dụ thực tế
- [`docs/DISTRIBUTION.md`](docs/DISTRIBUTION.md) — Playbook sideload, Obtainium/IzzyOnDroid/F-Droid, QA 5 hãng & kịch bản B2B
- [`PLAN.md`](PLAN.md) — Đánh giá kỹ thuật và lộ trình cải tiến
- [`CHANGELOG.md`](CHANGELOG.md) — Nhật ký phiên bản
- [`SECURITY.md`](SECURITY.md) • [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md) • [`LICENSE`](LICENSE)
