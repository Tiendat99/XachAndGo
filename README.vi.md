<div align="center">

# Xach & Go

**Ứng dụng tối ưu Android siêu nhẹ qua Wireless ADB độc lập (`vn.droidtune.adb`)**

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

**Xach & Go** là ứng dụng Android mã nguồn mở viết bằng Kotlin & Jetpack Compose (Material 3), tối ưu cho **máy chính hãng (Global/VN)** và **điện thoại / máy tính bảng xách tay (CN / KR / US / JP)** ra mắt **từ năm 2020 trở lên (`first_api_level >= 29`, Android 10+)**.

Thay vì nhúng cơ sở dữ liệu bloatware cồng kềnh vào APK hay phụ thuộc app Shizuku trung gian, **Xach & Go** tích hợp thẳng **Wireless ADB Client** (`libadb-android:3.1.1`) và chỉ tải về **đúng 1 file Driver JSON của hãng** được xác thực **SHA-256** từ GitHub.

> [!IMPORTANT]
> **Nguyên tắc an toàn Fail-Closed:** Mọi thao tác chỉnh sửa đều bị khóa trừ khi đã kết nối Wireless ADB, thiết bị đạt chuẩn đời 2020+ (`first_api_level >= 29`), và Snapshot hoàn tác được lưu thành công trước khi chạy lệnh.

---

## Mục lục

- [Điểm nổi bật](#điểm-nổi-bật)
- [Kiến trúc & Luồng an toàn](#kiến-trúc--luồng-an-toàn)
- [Danh sách hãng & dòng máy hỗ trợ](#danh-sách-hãng--dòng-máy-hỗ-trợ)
- [Các module tối ưu](#các-module-tối-ưu)
- [Hướng dẫn sử dụng nhanh](#hướng-dẫn-sử-dụng-nhanh)
- [Thiết lập build & kiểm thử cho lập trình viên](#thiết-lập-build--kiểm-thử-cho-lập-trình-viên)
- [Cấu hình CI/CD & Driver URL](#cấu-hình-cicd--driver-url)
- [Đóng góp mã nguồn & Tạo Pull Request](#đóng-góp-mã-nguồn--tạo-pull-request)
- [Tài liệu & Bảo mật](#tài-liệu--bảo-mật)

---

## Điểm nổi bật

- **Wireless ADB độc lập (Standalone)**: Tích hợp `AbsAdbConnectionManager` (`libadb-android:3.1.1` + `conscrypt-android:2.5.3`), tự sinh và lưu khóa **RSA-2048** + chứng chỉ **X.509 v3** trong bộ nhớ riêng của app (`filesDir`). Ghép đôi 1 lần qua *Gỡ lỗi không dây* trên Android 11+ và tự kết nối lại qua mDNS (`_adb-tls-connect._tcp`).
- **APK siêu nhẹ (< 50 MB)**: Bật **R8 Full Mode** (`isMinifyEnabled = true`, `isShrinkResources = true`), chỉ dùng `HttpURLConnection` và `org.json` chuẩn Android (mục tiêu bản release ~5–12 MB).
- **Kiểm tra máy trước – Tải đúng 1 Driver**: Nhận diện hãng, dòng máy, vùng ROM, loại thiết bị (`Phone` dùng `NavigationBar` / `Tablet >= 600dp` dùng `NavigationRail`), trạng thái GMS; sau đó tải `manifest.json` + **duy nhất 1 file driver JSON**, kiểm tra **SHA-256** và lưu cache offline.
- **Snapshot hoàn tác 1 chạm**: Ghi trạng thái trước khi sửa (`pm disable-user`, `pm suspend`, Private DNS, tốc độ hoạt ảnh, `system_locales`); tự dọn snapshot nếu lệnh ADB lỗi và cho phép khôi phục lại chỉ với 1 chạm.

---

## Kiến trúc & Luồng an toàn

```mermaid
flowchart LR
    A["1. DeviceInspector\nHãng, Vùng ROM, first_api_level >= 29, GMS"] --> B["2. GitHubDriverLoader\nTải manifest.json + 1 Driver JSON\nKiểm tra SHA-256 & Cache"]
    B --> C["3. LocalAdbManager\nRSA-2048 / X.509 v3\nGhép đôi 1 lần -> Tự kết nối mDNS"]
    C --> D{"4. Fail-Closed SafetyGate\nADB Online & API >= 29?\nKhông thuộc CORE_SYSTEM / Protected?\nĐúng mức Recommended?"}
    D -- Chặn --> E["Từ chối thao tác\nKhông gọi Shell"]
    D -- Cho phép --> F["5. SnapshotManager\nLưu trạng thái hoàn tác"]
    F -- Lưu lỗi --> E
    F -- Đã lưu --> G["6. OptimizationEngine\nThực thi lệnh ADB an toàn"]
    G -- Lỗi Shell --> H["Tự động xóa Snapshot"]
    G -- Thành công --> I["Sẵn sàng Hoàn tác 1 chạm"]
```

---

## Danh sách hãng & dòng máy hỗ trợ

Toàn bộ 15 driver profile được khai báo tại [`drivers/manifest.json`](drivers/manifest.json) và được CI kiểm tra tự động qua `scripts/validate_drivers.py` + `DriverCatalogValidationTest`.

### Top 10 hãng/nhóm chính hãng tại Việt Nam

| Hãng / Dòng máy | Vùng ROM | Driver ID | Ghi chú |
|---|---|---|---|
| **Samsung** (Galaxy Phone & Tab) | `GLOBAL` | [`samsung_global`](drivers/samsung_global.json) | One UI Global / VN, có sẵn GMS |
| **Xiaomi / Redmi / POCO** (Phone & Pad) | `GLOBAL` | [`xiaomi_global`](drivers/xiaomi_global.json) | HyperOS / MIUI Global |
| **OPPO / realme / OnePlus** (Phone & Pad) | `GLOBAL` | [`oppo_global`](drivers/oppo_global.json) | ColorOS / realme UI Global |
| **vivo / iQOO** | `GLOBAL` | [`vivo_global`](drivers/vivo_global.json) | Funtouch OS Global |
| **HONOR / TECNO / Infinix / Nokia (HMD) / Lenovo / Motorola / Sony / ASUS** | `GLOBAL` | [`generic_global`](drivers/generic_global.json) | Stock Android / MagicOS / HiOS / XOS / ZUI Global |

### Top 10 hãng/nhóm xách tay phổ biến tại Việt Nam

| Hãng / Dòng máy | Vùng ROM | Driver ID | Ghi chú đặc thù |
|---|---|---|---|
| **Xiaomi / Redmi** nội địa | `CN` | [`xiaomi_cn`](drivers/xiaomi_cn.json) | HyperOS / MIUI CN (hỗ trợ ép `vi-VN`) |
| **OPPO / OnePlus / realme** nội địa | `CN` | [`oppo_cn`](drivers/oppo_cn.json) | ColorOS CN (hỗ trợ ép `vi-VN`) |
| **vivo / iQOO** nội địa | `CN` | [`vivo_cn`](drivers/vivo_cn.json) | OriginOS CN (hỗ trợ ép `vi-VN`) |
| **Samsung xách tay** (Hàn / Mỹ / Nhật) | `CARRIER` | [`samsung_kr_us`](drivers/samsung_kr_us.json) | Tắt an toàn app nhà mạng SKT / KT / LGU+ / Verizon / AT&T |
| **Google Pixel** (US / JP) | `GLOBAL` | [`pixel_imported`](drivers/pixel_imported.json) | Pixel UI |
| **Lenovo Xiaoxin Pad / Legion Tab** | `CN` | [`lenovo_cn`](drivers/lenovo_cn.json) | ZUI CN cho Tablet (hỗ trợ ép `vi-VN`) |
| **HONOR** nội địa | `CN` | [`honor_cn`](drivers/honor_cn.json) | MagicOS CN (hỗ trợ ép `vi-VN`) |
| **ZTE / Nubia / RedMagic** nội địa | `CN` | [`zte_nubia_cn`](drivers/zte_nubia_cn.json) | MyOS / RedMagic OS (hỗ trợ ép `vi-VN`) |
| **Meizu** nội địa | `CN` | [`meizu_cn`](drivers/meizu_cn.json) | Flyme OS CN (hỗ trợ ép `vi-VN`) |
| **Huawei** nội địa | `CN` | [`huawei_cn`](drivers/huawei_cn.json) | HarmonyOS / EMUI (`gmsCapable: false`, khóa module sửa GMS) |

---

## Các module tối ưu

1. **Bảng điều khiển Tổng quan, Ghép đôi thông minh & Preset 1 chạm**
   - **Thông số sức khỏe máy (`DeviceInspector` + `DeviceDiagnostics`)**: hiển thị % pin, nhiệt độ, dung lượng trống, RAM trống, Private DNS hiện tại và driver OEM đã nạp.
   - **Ghép đôi qua thông báo & Tự tìm cổng mDNS**: `WirelessPairingNotificationService` + `WirelessAdbDiscovery` cho phép nhập mã ghép đôi 6 số ngay trên thanh thông báo và duy trì phiên shell bền bỉ (`PersistentAdbShellSession`).
   - **3 Chế độ tối ưu 1 chạm**: **Khuyên dùng** (*Recommended*), **Tiết kiệm pin** (*Battery & Cool*), và **Mượt & Game** (*Gaming Smooth*) gộp sẵn các tinh chỉnh an toàn kèm thanh tiến trình theo từng bước.
2. **Sửa trễ thông báo & Danh mục App phổ biến (`PopularAppsCatalog`)**
   - Đưa GMS (`com.google.android.gms`, nếu máy có GMS) và các ứng dụng phổ biến qua danh sách chip thân thiện (Zalo, Messenger, Telegram, WhatsApp, Gmail, MoMo, VNeID, Shopee, TikTok, Grab...) vào whitelist Doze (`dumpsys deviceidle whitelist +<pkg>`), cấp `RUN_ANY_IN_BACKGROUND` và `WAKE_LOCK` (`cmd appops set`).
   - Có nút mở nhanh trang **Autostart của hãng** (`autostartComponent`) khi driver hỗ trợ.
3. **Quản lý Ứng dụng (Dọn rác an toàn, Đóng băng, Hạn chế chạy nền & Quyền hạn chế)**
   - **Tắt an toàn** (`pm disable-user --user 0`): chỉ mở cho gói mức `Recommended`; khóa cứng `CORE_SYSTEM`, `protectedPackages` từng hãng và các gói mức `Advanced`/`Expert`/`Unsafe`.
   - **Đóng băng** (`pm suspend --user 0`): tạm ngưng chạy nền mà vẫn giữ nguyên app và dữ liệu.
   - **Hạn chế chạy nền & Cài đặt bị hạn chế Android 13+**: áp dụng `am set-standby-bucket` (`restricted`/`active`) + `RUN_ANY_IN_BACKGROUND` cho app cài thêm, và cấp quyền `ACCESS_RESTRICTED_SETTINGS` (`appops set`) trên Android 13+ (API 33+).
   - Đọc trực tiếp danh sách gói từ `pm list packages` (`-e`, `-d`, `-3`) để hiển thị đúng trạng thái **Tắt / Đã tắt / Chưa cài / Đã đóng băng**.
4. **Tinh chỉnh hệ thống, Màn hình, Tinh chỉnh OEM & Chế độ Ngân hàng**
   - **Private DNS**: Chọn nhanh AdGuard DNS (`dns.adguard-dns.com`) hoặc Cloudflare (`security.cloudflare-dns.com`) chặn quảng cáo không tốn pin.
   - **Màn hình & Chuyển động**: **Hoạt ảnh `0.5x`**, **Tần số quét** (`60/90/120/144Hz` qua `min_refresh_rate` / `peak_refresh_rate`), **Tắt làm mờ GPU** (`disable_window_blurs`), và **DPI màn hình** (`wm density` giới hạn an toàn `120..640`).
   - **Hiệu năng, Pin & Mạng**: **Dọn Cache toàn máy** (`pm trim-caches`), **Ngủ sâu Doze nhanh** (`device_config put device_idle`), **Hiệu năng cố định** (Android 11+ / SDK 30+), **Tắt RAM ảo / RAM Plus** (`ram_expand_size`), **Captive Portal**, **ART Dexopt** (`cmd package bg-dexopt-job`), và **các `tweaks[]` riêng của từng hãng** trong driver JSON.
   - **Ép Tiếng Việt (`vi-VN`) & Chế độ Ngân hàng / VNeID**: Chỉ mở nút ép `vi-VN` khi `driver.supportsLocaleForce == true` (ROM CN); nút **Tự đóng ADB & Kết thúc** tắt `development_settings_enabled=0` rồi `adb_enabled=0` trước khi ngắt phiên ADB cục bộ.
5. **Hoàn tác 1 chạm & Cài đặt (`Rollback` & `Settings`)**
   - Lưu snapshot đầy đủ cho 11 loại thao tác (`package_disable`, `package_uninstall_user0`, `package_suspend`, `setting_global`, `setting_system`, `tweak_settings`, `setting_refresh_rate`, `wm_density`, `power_fixed_perf`, `app_standby`, `device_config_doze`) với nút **Khôi phục tất cả** 1 chạm, đổi ngôn ngữ VI/EN, giao diện Sáng/Tối/Hệ thống, kiểm tra cập nhật từ GitHub kèm kiểm tra SHA-256 & chữ ký APK (`GitHubUpdateChecker`), và xuất báo cáo chẩn đoán / tạo Issue GitHub (`DiagnosticReportBuilder`).

---

## Hướng dẫn sử dụng nhanh

1. Tải trực tiếp file APK hoàn chỉnh bằng nút **[Tải APK mới nhất](https://github.com/Tiendat99/XachAndGo/releases/latest/download/XachAndGo.apk)** ở đầu trang (hoặc xem mã kiểm tra SHA-256 tại [GitHub Releases](https://github.com/Tiendat99/XachAndGo/releases/latest)).
2. Cài đặt lên điện thoại / máy tính bảng Android 10+ ra mắt từ 2020 trở lên (`first_api_level >= 29`).
   > [!NOTE]
   > **Khi nâng cấp từ bản v1.4.0 trở xuống:** Các bản GitHub Release trước `v1.5.0` được ký bằng debug keystore tạm thời trên CI nên có chữ ký khác nhau. Nếu gặp lỗi xung đột chữ ký khi lên `v1.5.0`, hãy bấm Khôi phục (nếu cần), gỡ bản cũ một lần rồi cài bản `v1.5.0`. Từ `v1.5.0` trở đi, mọi bản phát hành đều dùng chung một chữ ký cố định để cập nhật trực tiếp trong app.
3. Ở tab **Tổng quan**:
   - Kiểm tra thông số sức khỏe máy (pin, bộ nhớ, RAM trống, DNS) và driver OEM đã nạp.
   - Bấm **Mở Tùy chọn nhà phát triển** -> bật **Gỡ lỗi không dây** (*Wireless Debugging*).
   - Dùng **Ghép đôi qua thông báo** hoặc mở **Nhập cổng & mã thủ công** để nhập **Cổng ghép đôi** + **Mã 6 số**, sau đó bấm **Ghép đôi & Kết nối**.
   - Những lần sau chỉ cần bật Gỡ lỗi không dây và bấm **Kết nối ADB ngay**.
   - Chọn chế độ tối ưu 1 chạm (**Khuyên dùng**, **Tiết kiệm pin**, hoặc **Mượt & Game**), bấm **Tối ưu**, rồi bấm **Tự đóng ADB & Kết thúc** để dùng Ngân hàng / VNeID.
4. Chuyển sang tab **Tinh chỉnh** (chống trễ Zalo/Messenger, tần số quét 60/90/120Hz, tắt làm mờ GPU, DPI màn hình, dọn Cache, ngủ sâu Doze, hiệu năng game, tắt RAM ảo, DNS riêng tư...), tab **Ứng dụng** (tắt bloatware, đóng băng, hạn chế chạy nền app cài thêm, mở quyền Cài đặt bị hạn chế Android 13+), hoặc tab **Cài đặt** để **Khôi phục tất cả** chỉ 1 chạm và xem chẩn đoán / báo lỗi GitHub.

---

## Thiết lập build & kiểm thử cho lập trình viên

### Windows (1 lệnh cài toolchain & kiểm thử đầy đủ)

```powershell
git clone https://github.com/Tiendat99/XachAndGo.git xach-and-go
cd xach-and-go

# Tự cài Temurin JDK 17, xác thực SHA-256 Gradle 8.9 wrapper,
# cài Android SDK API 35 vào .toolchain/ (đã gitignore) và tạo keystore test cục bộ
.\scripts\setup-android-env.ps1

# Kiểm tra driver JSON + chạy Unit/Robolectric/Compose tests + Lint + build APK Debug/Release/AndroidTest
.\scripts\verify-apk.ps1
```

Nếu đang cắm điện thoại hoặc bật emulator qua `adb`, thêm `-InstallOnDevice` để cài Release APK và chạy `connectedDebugAndroidTest`.

### Linux / macOS / Đã có sẵn Android SDK

Yêu cầu: **JDK 17**, **Android SDK (`platforms;android-35`, `build-tools;35.0.0`, `platform-tools`)**, và **Python 3.10+**.

```bash
python3 scripts/validate_drivers.py
chmod +x gradlew
./gradlew testDebugUnitTest lintDebug --no-daemon
./gradlew assembleDebug assembleRelease assembleDebugAndroidTest --no-daemon
```

> [!NOTE]
> Bộ test tự động hiện có 17 bộ kiểm thử JVM/Robolectric/Compose (`LocalAdbCertificateTest`, `LocalAdbProtocolAndStreamTest`, `WirelessAdbDiscoveryTest`, `FloatingPairingTest`, `DeviceInspectorTest`, `GitHubDriverLoaderTest`, `SafetyGateTest`, `SnapshotManagerTest`, `DriverCatalogValidationTest`, `PopularAppsCatalogTest`, `AppUpdateCheckerTest`, `DiagnosticReportBuilderTest`, `OptimizationEngineTest`, `AppStringsTest`, `MainViewModelTest`, `DroidTuneUiTest`, `LauncherIconAndResourcesTest`) cùng kiểm thử trên thiết bị/emulator `DeviceAndAppSmokeTest`.

---

## Cấu hình CI/CD & Driver URL

- **URL Driver mặc định**: `BuildConfig.DRIVER_BASE_URL` trỏ về `https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/`. Có thể ghi đè khi build bằng `-PDROIDTUNE_DRIVER_BASE_URL=...` hoặc GitHub Actions Variable `DRIVER_BASE_URL`.
- **Đồng bộ SHA-256 trước khi commit driver**:
  ```bash
  python3 scripts/validate_drivers.py --sync
  ```
- **Ký Release APK**: Sao chép [`keystore.properties.example`](keystore.properties.example) thành `keystore.properties` (đã gitignore) khi build local, và cấu hình đầy đủ 4 GitHub Secrets (`DROIDTUNE_KEYSTORE_BASE64`, `DROIDTUNE_KEYSTORE_PASSWORD`, `DROIDTUNE_KEY_ALIAS`, `DROIDTUNE_KEY_PASSWORD`) trùng với keystore đó. Workflow `.github/workflows/release-apk.yml` bắt buộc phải có đủ 4 secret khi push tag `v*` (fail-closed) và kiểm tra lại bằng `apksigner` để đảm bảo mọi bản Release dùng chung một chữ ký duy nhất.

---

## Đóng góp mã nguồn & Tạo Pull Request

**Chào mừng cộng đồng tạo PR để cùng tối ưu app!** Mọi Pull Request gửi vào nhánh `main` sẽ chạy CI tự động và được maintainer ([@Tiendat99](https://github.com/Tiendat99)) trực tiếp review trước khi merge.

- Xem [`CONTRIBUTING.md`](CONTRIBUTING.md) để biết quy trình fork, tạo nhánh, tiêu chuẩn code & kiểm thử.
- Xem [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) để nắm cấu trúc module và điểm mở rộng.
- Xem [`docs/DRIVER_GUIDE.md`](docs/DRIVER_GUIDE.md) để thêm hoặc tinh chỉnh driver JSON cho từng dòng máy/ROM.
- Gửi yêu cầu hoặc báo lỗi qua [Bug Report](https://github.com/Tiendat99/XachAndGo/issues/new?template=bug_report.yml), [Feature / Optimization Idea](https://github.com/Tiendat99/XachAndGo/issues/new?template=feature_request.yml), hoặc [OEM Driver Request](https://github.com/Tiendat99/XachAndGo/issues/new?template=driver_request.yml).

---

## Tài liệu & Bảo mật

- [Nhật ký phiên bản (`CHANGELOG.md`)](CHANGELOG.md)
- [Kiến trúc & Tài liệu kỹ thuật (`docs/ARCHITECTURE.md`)](docs/ARCHITECTURE.md)
- [Hướng dẫn viết Driver OEM (`docs/DRIVER_GUIDE.md`)](docs/DRIVER_GUIDE.md)
- [Kế hoạch & Hệ sinh thái tham khảo (`PLAN.md`)](PLAN.md)
- [Chính sách bảo mật (`SECURITY.md`)](SECURITY.md)
- [Quy tắc ứng xử cộng đồng (`CODE_OF_CONDUCT.md`)](CODE_OF_CONDUCT.md)
- [Giấy phép MIT (`LICENSE`)](LICENSE)
