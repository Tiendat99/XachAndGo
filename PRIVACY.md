# Privacy Policy / Chính sách Quyền riêng tư — Xach & Go

**Effective date / Ngày hiệu lực:** 2026-12-30
**Package ID:** `vn.xachandgo.adb` • **License:** [MIT](LICENSE)

---

## English

### 1. Summary
**Xach & Go** collects **no personal data** and has **no backend servers**. It contains **no** telemetry, analytics, advertising SDKs, crash-reporting SDKs, Firebase, or Google Play Services dependencies.

### 2. Network Requests (Exact Outbound Hosts)
Xach & Go only connects to the network when fetching OEM driver metadata, checking/downloading optional updates, or when you explicitly enable Private DNS on your device:

| Host | Purpose | Flavor |
|---|---|---|
| `raw.githubusercontent.com` | Fetches `drivers/manifest.json`, 1 matched OEM driver JSON (SHA-256 verified), and static `latest.json` update manifest. | All (`latest.json` in `github` flavor only) |
| `api.github.com` | Fallback update check only if static `latest.json` is unavailable or invalid. | `github` flavor only (`fdroid` disables self-update) |
| `github.com` / `release-assets.githubusercontent.com` | Downloads the signed APK and `.sha256` checksum only when you tap Download. | `github` flavor only |
| `dns.adguard-dns.com` *(or your custom hostname)* | **Optional, opt-in only.** Routes device DNS queries to a third-party DNS resolver only if you explicitly enable Private DNS in Tweaks or check it in Smart Audit. Reversible anytime. | User-initiated only |

### 3. Local Storage & Encryption
Everything stays on your device in app-private storage:
- **Wireless ADB private key (`adb_private.pk8.enc`)**: RSA-2048 private key encrypted at rest using **Android Keystore (`AES/GCM/NoPadding`)**. Legacy plaintext `adb_private.pk8` is migrated atomically and deleted. Both files are excluded from cloud backup and device transfer (`android:allowBackup="false"`, `res/xml/data_extraction_rules.xml`).
- **Self-signed certificate (`adb_cert.der`)**, **rollback snapshots (`rollback_snapshots.json`)**, **cached driver JSONs (`filesDir/drivers/`)**, and **app preferences (`xach_and_go_prefs`)**: stored locally on-device only.
- **User-initiated exports & sharing**: JSON profiles (`profiles/`), diagnostic logs (`logs/`), and downloaded APKs (`updates/`) are written under app cache and shared via Android `FileProvider` only when you explicitly tap Export/Share/Install.

### 4. Diagnostic Report Redaction
When you generate a diagnostic report or open a pre-filled GitHub Issue, `DiagnosticReportBuilder` redacts:
- Private and public IPv4 addresses (preserving labeled version numbers such as `v1.2.3.4`).
- IPv6 addresses (including compressed, link-local with zone IDs, and IPv4-mapped forms).
- mDNS serials and 6-digit pairing codes in pairing contexts.
- 27 sensitive Vietnamese banking, e-wallet, VNeID, and authenticator package IDs (replaced with `<sensitive-app>`).

### 5. Permissions
No new runtime privacy permissions are used beyond what Wireless ADB discovery, foreground notification pairing, and optional APK updates require (`INTERNET`, `ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, and `REQUEST_INSTALL_PACKAGES` — the last one is **removed** from the `fdroid` flavor).

### 6. Contact & Open-Source Verification
Inspect the source code or report privacy questions/issues at:
<https://github.com/Tiendat99/XachAndGo/issues>

---

## Tiếng Việt

### 1. Tóm tắt
**Xach & Go** **không thu thập dữ liệu cá nhân** và **không có máy chủ riêng**. Ứng dụng không chứa SDK theo dõi, phân tích hành vi, quảng cáo, báo lỗi tự động, Firebase hay phụ thuộc Google Play Services.

### 2. Các máy chủ mạng duy nhất được truy cập
Ứng dụng chỉ kết nối mạng khi tải hồ sơ hãng (driver), kiểm tra/tải bản cập nhật tùy chọn, hoặc khi bạn chủ động bật DNS riêng tư cho thiết bị:

| Máy chủ | Mục đích | Phiên bản |
|---|---|---|
| `raw.githubusercontent.com` | Tải `drivers/manifest.json`, 1 tệp driver JSON đúng dòng máy (xác thực SHA-256), và tệp cập nhật tĩnh `latest.json`. | Tất cả (`latest.json` chỉ trên bản `github`) |
| `api.github.com` | Kiểm tra cập nhật dự phòng nếu tệp tĩnh `latest.json` không khả dụng hoặc không hợp lệ. | Chỉ bản `github` (bản `fdroid` tắt tự cập nhật) |
| `github.com` / `release-assets.githubusercontent.com` | Tải APK đã ký và tệp `.sha256` chỉ khi bạn chủ động bấm Tải. | Chỉ bản `github` |
| `dns.adguard-dns.com` *(hoặc máy chủ DNS bạn tự nhập)* | **Tùy chọn, không tự ép bật.** Định tuyến truy vấn DNS của thiết bị qua máy chủ bên thứ ba chỉ khi bạn chủ động chọn bật trong Tinh chỉnh hoặc tích chọn trong Kiểm toán. Có thể tắt bất kỳ lúc nào. | Chỉ khi người dùng bật |

### 3. Lưu trữ cục bộ & Mã hóa
Mọi dữ liệu chỉ nằm trên thiết bị của bạn trong bộ nhớ riêng của ứng dụng:
- **Khóa riêng Wireless ADB (`adb_private.pk8.enc`)**: khóa RSA-2048 được mã hóa bằng **Android Keystore (`AES/GCM/NoPadding`)**. Khóa dạng thô cũ (`adb_private.pk8`) được chuyển đổi và xóa an toàn. Cả hai đều bị loại trừ khỏi sao lưu đám mây và chuyển thiết bị (`android:allowBackup="false"`, `res/xml/data_extraction_rules.xml`).
- **Chứng chỉ tự ký (`adb_cert.der`)**, **bản lưu hoàn tác (`rollback_snapshots.json`)**, **bộ nhớ đệm driver (`filesDir/drivers/`)**, và **cài đặt ứng dụng (`xach_and_go_prefs`)**: chỉ lưu trên máy.
- **Xuất & chia sẻ theo yêu cầu**: tệp cấu hình JSON (`profiles/`), nhật ký chẩn đoán (`logs/`) và APK tải về (`updates/`) chỉ được tạo và chia sẻ qua `FileProvider` khi bạn bấm Xuất / Chia sẻ / Cài đặt.

### 4. Ẩn danh hóa nhật ký chẩn đoán
Trước khi tạo báo cáo chẩn đoán hoặc mở GitHub Issue điền sẵn, `DiagnosticReportBuilder` tự động che:
- Địa chỉ IPv4 nội bộ và công khai (giữ nguyên số phiên bản có nhãn như `v1.2.3.4`).
- Địa chỉ IPv6 (dạng đầy đủ, rút gọn, link-local có zone ID, ánh xạ IPv4).
- Chuỗi mDNS và mã ghép đôi 6 số.
- 27 mã gói ứng dụng ngân hàng, ví điện tử Việt Nam, VNeID và xác thực 2 bước (thay bằng `<sensitive-app>`).

### 5. Quyền ứng dụng
Ứng dụng chỉ dùng các quyền tối thiểu cho dò tìm Wireless ADB, thông báo ghép đôi và cập nhật tùy chọn (`INTERNET`, `ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, và `REQUEST_INSTALL_PACKAGES` — quyền cuối **bị gỡ bỏ** ở bản `fdroid`).

### 6. Liên hệ & Kiểm chứng mã nguồn
Xem mã nguồn hoặc gửi câu hỏi/báo cáo về quyền riêng tư tại:
<https://github.com/Tiendat99/XachAndGo/issues>
