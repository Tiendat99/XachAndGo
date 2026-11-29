# Xach & Go — Lean Standalone ADB Optimizer APK

Ứng dụng Android (`vn.droidtune.adb`) siêu nhẹ (**< 50 MB**, mục tiêu ~5–12 MB bản release), **không cần Shizuku**, **không cần PC sau khi ghép đôi**, tích hợp **Wireless ADB Client** (`libadb-android:3.1.1`) cùng cơ chế **Fail-Closed Safety Gate** và **Snapshot hoàn tác 1 chạm** cho điện thoại & máy tính bảng Android **từ 2020 trở lên (`first_api_level >= 29`, Android 10+)**.

---

## 1. Danh sách hãng & dòng máy hỗ trợ (`drivers/manifest.json`)

### Top 10 hãng/nhóm chính hãng tại Việt Nam
| Hãng / Dòng máy | Vùng ROM | Driver ID | Ghi chú |
|---|---|---|---|
| **Samsung** (Galaxy Phone & Tab) | Global / VN | `samsung_global` | One UI Global/VN, đã có sẵn GMS |
| **Xiaomi / Redmi / POCO** (Phone & Pad) | Global | `xiaomi_global` | HyperOS / MIUI Global |
| **OPPO** (Phone & Pad) | Global | `oppo_global` | ColorOS Global |
| **realme** (Phone & Pad) | Global | `oppo_global` | realme UI Global |
| **vivo** (Phone) | Global | `vivo_global` | Funtouch OS Global |
| **HONOR** (Phone & Pad) | Global | `generic_global` | MagicOS Global |
| **TECNO** (Phone & MegaPad) | Global | `generic_global` | HiOS Global |
| **Infinix** (Phone & XPAD) | Global | `generic_global` | XOS Global |
| **Nokia / HMD** (Phone & Tablet) | Global | `generic_global` | Stock Android / AOSP |
| **Lenovo / Motorola / Sony / ASUS** | Global | `generic_global` | ZUI Global / Stock Android |

### Top 10 hãng/nhóm xách tay phổ biến tại Việt Nam
| Hãng / Dòng máy | Vùng ROM | Driver ID | Ghi chú đặc thù |
|---|---|---|---|
| **Xiaomi / Redmi** nội địa | CN | `xiaomi_cn` | HyperOS / MIUI CN (hỗ trợ ép `vi-VN`) |
| **OPPO / OnePlus / realme** nội địa | CN | `oppo_cn` | ColorOS CN (hỗ trợ ép `vi-VN`) |
| **vivo / iQOO** nội địa | CN | `vivo_cn` | OriginOS CN (hỗ trợ ép `vi-VN`) |
| **Samsung xách tay** (Hàn / Mỹ / Nhật) | Carrier | `samsung_kr_us` | Tắt an toàn app nhà mạng SKT / KT / LGU+ / Verizon / AT&T |
| **Google Pixel** (US / JP) | Global | `pixel_imported` | Pixel UI |
| **Lenovo Xiaoxin Pad / Legion Tab** | CN | `lenovo_cn` | ZUI CN cho Tablet (hỗ trợ ép `vi-VN`) |
| **HONOR** nội địa | CN | `honor_cn` | MagicOS CN (hỗ trợ ép `vi-VN`) |
| **ZTE / Nubia / RedMagic** nội địa | CN | `zte_nubia_cn` | MyOS / RedMagic OS (hỗ trợ ép `vi-VN`) |
| **Meizu** nội địa | CN | `meizu_cn` | Flyme OS CN (hỗ trợ ép `vi-VN`) |
| **Huawei** nội địa | CN | `huawei_cn` | HarmonyOS / EMUI (khóa module GMS vì không có GMS gốc) |

---

## 2. Tính năng hỗ trợ & Bảo vệ an toàn (Fail-Closed)

1. **Standalone Wireless ADB (Android 11+ Pairing + mDNS AutoConnect)**:
   - Tự tạo và lưu khóa RSA-2048 + chứng chỉ X.509 v3 nội bộ.
   - Ghép đôi 1 lần bằng Port + Mã 6 số ngay trên máy, tự kết nối lại qua mDNS.
2. **Kiểm tra máy trước – Tải đúng 1 Driver từ GitHub**:
   - Đọc hãng, dòng máy, vùng ROM, `first_api_level`, loại thiết bị Phone/Tablet, trạng thái GMS.
   - Chỉ tải `manifest.json` + **1 file driver JSON duy nhất**, xác thực **SHA-256** và lưu cache offline.
3. **5 Module tối ưu**:
   - **NotificationFixer**: Whitelist Doze + cấp `AppOps` (`RUN_ANY_IN_BACKGROUND`, `WAKE_LOCK`) cho GMS, Zalo, Messenger + nút mở trang Autostart của hãng.
   - **SafeDebloater + AppFreezer**: `pm disable-user --user 0` (chỉ mở cho gói `Recommended`) và `pm suspend --user 0` (đóng băng an toàn), hiển thị đúng trạng thái Bật/Đã tắt/Đã đóng băng.
   - **SystemTweaks**:
     - Private DNS chặn quảng cáo không tốn pin (`dns.adguard-dns.com`, `security.cloudflare-dns.com`).
     - Chỉnh tốc độ hoạt ảnh `0.5x`.
     - Ép locale `vi-VN` (chỉ mở khi ROM hỗ trợ `supportsLocaleForce`).
     - Tắt ADB nhanh cho app Ngân hàng / VNeID (`adb_enabled=0`, `development_settings_enabled=0` + ngắt session).
   - **ArtOptimizer**: Chạy `cmd package bg-dexopt-job`.
4. **Fail-Closed Safety Gate & Snapshot hoàn tác 1 chạm**:
   - Khóa toàn bộ Apply nếu chưa kết nối ADB hoặc máy `< 2020` (`first_api_level < 29`).
   - Khóa cứng gói hệ thống lõi (`CORE_SYSTEM` + `protectedPackages` từng hãng) và gói mức `Advanced` / `Expert` / `Unsafe`.
   - Bắt buộc ghi Snapshot trước khi sửa; ghi thất bại thì hủy thao tác ngay; nếu lệnh ADB lỗi thì tự dọn snapshot.

---

## 3. Cấu trúc kiểm thử & Tạo file APK

### Thiết lập môi trường Windows (1 lệnh trong thư mục `xach-and-go`)
```powershell
git clone https://github.com/Tiendat99/XachAndGo.git xach-and-go
cd xach-and-go
.\scripts\setup-android-env.ps1
```
Script tự cài **Temurin JDK 17**, **Gradle 8.9 wrapper (kiểm tra SHA-256)**, **Android SDK (API 35, Build-Tools 35.0.0, Platform-Tools `adb`)** vào `.toolchain/` (đã gitignore) và tạo keystore test cục bộ.

### Chạy toàn bộ Test Cases + Build Debug & Release APK
```powershell
.\scripts\verify-apk.ps1
```
Bao gồm:
- `scripts/validate_drivers.py`: Kiểm tra schema 15 driver JSON, không trùng gói lõi, dòng kết thúc LF và SHA-256.
- `testDebugUnitTest`: Unit test + Robolectric + Compose UI test (`SafetyGateTest`, `DeviceInspectorTest`, `GitHubDriverLoaderTest`, `SnapshotManagerTest`, `OptimizationEngineTest`, `DriverCatalogValidationTest`, `LocalAdbCertificateTest`, `MainViewModelTest`, `DroidTuneUiTest`).
- `lintDebug`: Android Lint.
- `assembleDebug`, `assembleRelease`, `assembleDebugAndroidTest`.
- Kiểm tra dung lượng APK Release `< 50 MB`, `aapt2 dump badging`, `apksigner verify`.
- Nếu có điện thoại/emulator nối qua `adb`, thêm `-InstallOnDevice` để cài APK thật và chạy `connectedDebugAndroidTest`.

---

## 4. Cấu hình GitHub & CI/CD (`Tiendat99/XachAndGo`)

1. URL Driver mặc định đã trỏ sẵn tới:
   `https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/`
   (có thể ghi đè khi build qua `-PDROIDTUNE_DRIVER_BASE_URL=...` hoặc GitHub Actions Variable `DRIVER_BASE_URL`).
2. Nếu chỉnh sửa file trong `drivers/`, chạy để đồng bộ mã SHA-256 trước khi commit:
   ```bash
   python scripts/validate_drivers.py --sync
   ```
3. (Tuỳ chọn) Thêm GitHub Secrets để ký Release APK bằng keystore chính thức:
   - `DROIDTUNE_KEYSTORE_BASE64`
   - `DROIDTUNE_KEYSTORE_PASSWORD`
   - `DROIDTUNE_KEY_ALIAS`
   - `DROIDTUNE_KEY_PASSWORD`
4. Push code lên nhánh `main` của `https://github.com/Tiendat99/XachAndGo` -> `.github/workflows/android-ci.yml` sẽ tự chạy toàn bộ test, build và xuất `.apk` trong Artifacts (hoặc tạo GitHub Release khi push tag `v1.0.0`).
