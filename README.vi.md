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

1. **Sửa trễ thông báo (`NotificationFixer`)**
   - Đưa GMS (`com.google.android.gms`, nếu máy có GMS) và các app do bạn chọn (mặc định: Zalo `com.zing.zalo`, Messenger `com.facebook.orca`) vào whitelist Doze (`dumpsys deviceidle whitelist +<pkg>`).
   - Cấp `RUN_ANY_IN_BACKGROUND` và `WAKE_LOCK` qua `cmd appops set`.
   - Có nút mở nhanh trang **Autostart của hãng** (`autostartComponent`) khi driver hỗ trợ.
2. **Dọn rác an toàn & Đóng băng app (`SafeDebloater` + `AppFreezer`)**
   - **Tắt an toàn** (`pm disable-user --user 0`): chỉ mở cho gói mức `Recommended`; khóa cứng `CORE_SYSTEM`, `protectedPackages` từng hãng và các gói mức `Advanced`/`Expert`/`Unsafe`.
   - **Đóng băng** (`pm suspend --user 0`): tạm ngưng chạy nền mà vẫn giữ nguyên app và dữ liệu.
   - Đọc trực tiếp danh sách gói từ `pm list packages` (`-e`, `-d`) để hiển thị đúng trạng thái **Tắt / Đã tắt / Chưa cài / Đã đóng băng**.
3. **Tinh chỉnh hệ thống & Chế độ Ngân hàng (`SystemTweaks` + `ArtOptimizer`)**
   - **Private DNS**: Chọn nhanh AdGuard DNS (`dns.adguard-dns.com`) hoặc Cloudflare (`security.cloudflare-dns.com`) chặn quảng cáo không tốn pin.
   - **Hoạt ảnh 0.5x**: Chỉnh đồng bộ `window_animation_scale`, `transition_animation_scale`, `animator_duration_scale`.
   - **Ép Tiếng Việt (`vi-VN`)**: Chỉ mở nút khi `driver.supportsLocaleForce == true` (các máy ROM CN).
   - **ART Dexopt**: Chạy tối ưu biên dịch nền `cmd package bg-dexopt-job`.
   - **Tắt ADB (Ngân hàng / VNeID)**: Tắt `adb_enabled=0`, `development_settings_enabled=0` và ngắt phiên ADB cục bộ.
4. **Hoàn tác 1 chạm (`Rollback`)**
   - Lưu danh sách snapshot (`package_disable`, `package_suspend`, `setting_global`, `setting_system`) kèm nhật ký thực thi để khôi phục nguyên trạng.

---

## Hướng dẫn sử dụng nhanh

1. Tải trực tiếp file APK hoàn chỉnh bằng nút **[Tải APK mới nhất](https://github.com/Tiendat99/XachAndGo/releases/latest/download/XachAndGo.apk)** ở đầu trang (hoặc xem mã kiểm tra SHA-256 tại [GitHub Releases](https://github.com/Tiendat99/XachAndGo/releases/latest)).
2. Cài đặt lên điện thoại / máy tính bảng Android 10+ ra mắt từ 2020 trở lên (`first_api_level >= 29`).
3. Ở tab **Kết nối**:
   - Kiểm tra thông tin máy và driver OEM đã nạp.
   - Bấm **Mở Tùy chọn nhà phát triển** -> bật **Gỡ lỗi không dây** (*Wireless Debugging*).
   - Chọn **Ghép đôi thiết bị bằng mã ghép đôi**, nhập **Port ghép đôi** + **Mã 6 số** vào app và bấm **Ghép đôi & Kết nối**.
   - Những lần sau chỉ cần bật Gỡ lỗi không dây và bấm **Tự kết nối lại**.
4. Chuyển sang các tab **Tối ưu**, **Dọn rác**, hoặc **Hoàn tác** để thao tác.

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
> Bộ test tự động hiện có: `LocalAdbCertificateTest`, `DeviceInspectorTest`, `GitHubDriverLoaderTest`, `SafetyGateTest`, `SnapshotManagerTest`, `DriverCatalogValidationTest`, `OptimizationEngineTest`, `MainViewModelTest`, `DroidTuneUiTest` và `DeviceAndAppSmokeTest`.

---

## Cấu hình CI/CD & Driver URL

- **URL Driver mặc định**: `BuildConfig.DRIVER_BASE_URL` trỏ về `https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/`. Có thể ghi đè khi build bằng `-PDROIDTUNE_DRIVER_BASE_URL=...` hoặc GitHub Actions Variable `DRIVER_BASE_URL`.
- **Đồng bộ SHA-256 trước khi commit driver**:
  ```bash
  python3 scripts/validate_drivers.py --sync
  ```
- **Ký Release APK**: Sao chép [`keystore.properties.example`](keystore.properties.example) thành `keystore.properties` (đã gitignore) khi build local, hoặc cấu hình GitHub Secrets (`DROIDTUNE_KEYSTORE_BASE64`, `DROIDTUNE_KEYSTORE_PASSWORD`, `DROIDTUNE_KEY_ALIAS`, `DROIDTUNE_KEY_PASSWORD`) để `.github/workflows/release-apk.yml` tự build & phát hành khi push tag `v*`.

---

## Đóng góp mã nguồn & Tạo Pull Request

**Chào mừng cộng đồng tạo PR để cùng tối ưu app!** Mọi Pull Request gửi vào nhánh `main` sẽ chạy CI tự động và được maintainer ([@Tiendat99](https://github.com/Tiendat99)) trực tiếp review trước khi merge.

- Xem [`CONTRIBUTING.md`](CONTRIBUTING.md) để biết quy trình fork, tạo nhánh, tiêu chuẩn code & kiểm thử.
- Xem [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) để nắm cấu trúc module và điểm mở rộng.
- Xem [`docs/DRIVER_GUIDE.md`](docs/DRIVER_GUIDE.md) để thêm hoặc tinh chỉnh driver JSON cho từng dòng máy/ROM.
- Gửi yêu cầu hoặc báo lỗi qua [Bug Report](https://github.com/Tiendat99/XachAndGo/issues/new?template=bug_report.yml), [Feature / Optimization Idea](https://github.com/Tiendat99/XachAndGo/issues/new?template=feature_request.yml), hoặc [OEM Driver Request](https://github.com/Tiendat99/XachAndGo/issues/new?template=driver_request.yml).

---

## Tài liệu & Bảo mật

- [Kiến trúc & Tài liệu kỹ thuật (`docs/ARCHITECTURE.md`)](docs/ARCHITECTURE.md)
- [Hướng dẫn viết Driver OEM (`docs/DRIVER_GUIDE.md`)](docs/DRIVER_GUIDE.md)
- [Kế hoạch & Hệ sinh thái tham khảo (`PLAN.md`)](PLAN.md)
- [Chính sách bảo mật (`SECURITY.md`)](SECURITY.md)
- [Quy tắc ứng xử cộng đồng (`CODE_OF_CONDUCT.md`)](CODE_OF_CONDUCT.md)
- [Giấy phép MIT (`LICENSE`)](LICENSE)
