# Plan: DroidTune VN — Lean Standalone ADB Optimizer APK

Mục tiêu: Xây dựng ứng dụng Android (`.apk`) **siêu nhẹ (< 50 MB, mục tiêu ~5–12 MB khi release)**, **KHÔNG cần cài Shizuku**, **chỉ tải APK và chạy**, ưu tiên **tính năng và an toàn tuyệt đối (Fail-Closed Safety)** cho **Điện thoại & Máy tính bảng Android (>= 2020)** tại **Việt Nam** (Top 10 hãng chính hãng + Top 10 hãng/dòng xách tay).

---

## 1. Kiến trúc Standalone ADB (Không cần Shizuku, không cần PC)

Thay vì phụ thuộc app Shizuku trung gian, ứng dụng tích hợp thẳng **Built-in Wireless ADB Client** (`com.github.MuntashirAkon:libadb-android:3.1.1` + `org.conscrypt:conscrypt-android:2.5.3`):
- **Ghép đôi 1 lần (Android 11+ Wireless Debugging)**: Người dùng bật *Gỡ lỗi không dây (Wireless Debugging)*, nhập mã ghép đôi 6 số + cổng ngay trong app (`AdbConnectionManager.pair`), app tự lưu cặp khóa RSA/X.509 nội bộ.
- **Tự động kết nối (`autoConnect` / `connectTls`)**: Tự dò mDNS (`_adb-tls-connect._tcp`) trên `127.0.0.1` để kết nối trực tiếp vào `adbd` cục bộ và mở shell stream (`openStream("shell:")`) thực thi lệnh quyền `shell` (UID 2000).
- **Lean APK (< 50 MB)**: Không nhúng database bloatware khổng lồ vào APK, bật **R8 Full Mode** (`isMinifyEnabled = true`, `isShrinkResources = true`), không dùng thư viện nặng (chỉ dùng `HttpURLConnection` chuẩn của Android để tải Driver JSON).

---

## 2. Quy trình "Check trước – Tải đúng Driver trên GitHub – An toàn mới cho Apply"

1. **Inspect trước (`DeviceInspector`)**:
   - Đọc `Build.MANUFACTURER`, `Build.MODEL`, `Build.DEVICE`, `Build.VERSION.SDK_INT`, `ro.product.first_api_level`, vùng ROM (`CN / Global / KR / US / JP`), loại thiết bị (`Phone / Tablet`), và trạng thái GMS.
   - **Kiểm tra đời máy >= 2020**: Xác thực `first_api_level >= 29` (Android 10+ / máy ra mắt từ 2020 trở lên). Máy `< 2020` bị khóa các thao tác can thiệp sâu (chỉ cho phép chế độ xem).
2. **Tải đúng 1 Driver từ GitHub (`GitHubDriverLoader`)**:
   - Đọc `drivers/manifest.json` từ GitHub Raw → khớp đúng `driverId` theo hãng + vùng ROM → chỉ tải **1 file `drivers/<driverId>.json`** duy nhất.
   - Xác thực **SHA-256 checksum** (nếu manifest cung cấp) + lưu cache offline tại `filesDir/drivers/`.
3. **Fail-Closed Safety Gate (`SafetyGate`)**:
   - Chưa kết nối ADB → Khóa Apply.
   - Máy `< 2020` hoặc không tải được Driver / sai checksum → Khóa Debloat & Tweaks đặc thù hãng.
   - Không có GMS (như Huawei nội địa) → Khóa module sửa thông báo GMS.
   - Lưu **Snapshot** trạng thái cũ thất bại → Hủy Apply ngay lập tức.
   - Gói hệ thống lõi (`android`, `systemui`, `settings`, `phone`, `gms`...) hoặc gói mức `Expert`/`Unsafe` → **Khóa cứng**, không cho disable/uninstall.

---

## 3. Cấu trúc thư mục Project (`e:\Android`)

- `drivers/`: Chứa `manifest.json` + các file driver JSON cho Top 10 chính hãng & Top 10 xách tay tại VN (sẵn sàng push lên GitHub).
- `app/`: Source code Kotlin + Jetpack Compose (Material 3):
  - `adb/`: `LocalAdbManager` (`AbsAdbConnectionManager`), `AdbShellExecutor` (batching & timeout).
  - `core/`: `DeviceInspector`, `GitHubDriverLoader`, `SafetyGate`, `SnapshotManager`, `ProtectedPackages`.
  - `features/`: `NotificationFixer`, `SafeDebloater` (kèm `AppFreezer`), `SystemTweaks` (Locale `vi-VN`, Animation, Private DNS, Banking toggle), `ArtOptimizer`.
  - `ui/`: Giao diện Lean Material 3 hỗ trợ cả Phone & Tablet.

---

## 4. Lộ trình thực hiện ngay

1. Tạo `drivers/manifest.json` + bộ driver JSON cho Top 10 chính hãng & Top 10 xách tay VN.
2. Tạo cấu trúc Gradle project chuẩn tại `e:\Android` (`settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, `proguard-rules.pro`).
3. Implement đầy đủ Core ADB, SafetyGate, SnapshotManager, DriverLoader, 5 module tối ưu và UI Compose.
4. Kiểm tra build (nếu có Android SDK/JDK trên máy sẽ build thử; nếu chưa có sẽ hướng dẫn 1 lệnh build ra `.apk` < 50 MB).

## 5. Dự án tham khảo
1.	RikkaApps/Shizuku	Android / TV	Cấp quyền API hệ thống trực tiếp qua ADB cho ứng dụng thường	ADB (Không Root)
2.	Universal-Debloater-Alliance/universal-android-debloater-next-generation	Android / TV	Gỡ bloatware qua giao diện PC (bản kế thừa chính thức của UAD)	ADB qua PC
3.	samolego/Canta	Android / TV	Gỡ bỏ app hệ thống trực tiếp trên thiết bị dùng dữ liệu UAD	Shizuku
4.	aistra0528/Hail	Android / TV	Đóng băng (Disable/Hide/Suspend) ứng dụng chạy ngầm	Shizuku / Device Owner
5.	MuntashirAkon/AppManager	Android	Quản lý gói toàn diện, chặn tracker, kiểm soát quyền & tiến trình	ADB / Shizuku / Root
6.	celzero/rethink-app	Android / TV	Tường lửa theo từng app, DNS mã hóa (DoH/DNSCrypt) & chặn theo dõi	VPN nội bộ (Không Root)
7.	AdAway/AdAway	Android / TV	Chặn quảng cáo & telemetry toàn hệ thống qua tệp hosts / VPN	VPN nội bộ / Root
8.	yuliskov/SmartTube	Android TV	Thay thế YouTube TV: nhẹ, không quảng cáo, tích hợp SponsorBlock	Cài đặt APK thường
9.	svrooij/flauncher (GitLab: etienn01/flauncher)	Android TV	Launcher mã nguồn mở siêu nhẹ, loại bỏ hoàn toàn quảng cáo màn hình chính	ADB (để đặt mặc định)
10. termux/termux-app	Android / TV	Môi trường dòng lệnh Linux để chạy script tối ưu, ADB cục bộ & tự động hóa	Không yêu cầu