# Phân phối, Kiểm thử Thực tế & Kịch bản B2B (Phase 4 Playbook)

Tài liệu này hướng dẫn phát hành công khai **Xach & Go** (`vn.xachandgo.adb`), giữ nguồn cập nhật tĩnh `main/latest.json` luôn đồng bộ, kiểm thử trên 5 dòng máy phổ biến tại Việt Nam, và phỏng vấn các cửa hàng điện thoại xách tay.

---

## English Summary

This Phase 4 playbook covers open-source distribution channels (GitHub Releases, Obtainium, IzzyOnDroid, F-Droid checklist), a 45-second Wireless ADB pairing walkthrough script, the exact release steps to sync `main/latest.json` for rate-limit-free update checks, a 5-OEM real-device QA checklist (Xiaomi HyperOS CN, OPPO ColorOS CN, vivo OriginOS, Samsung KR/US, Lenovo Xiaoxin Pad), and a Vietnamese B2B phone-shop discovery interview script. No fabricated metrics or test results are included — fill in measured outcomes during real-device runs and shop interviews.

---

## 1. Chiến lược phát hành ưu tiên Sideload (Obtainium → IzzyOnDroid → F-Droid)

Xach & Go **không** phát hành trên Google Play (ưu tiên kênh mã nguồn mở / sideload minh bạch) và tách sẵn 2 biến thể (flavor) trong `app/build.gradle.kts`:
- **`github`** (mặc định): giữ quyền `REQUEST_INSTALL_PACKAGES` và `BuildConfig.SELF_UPDATE_ENABLED = true` (tự kiểm tra tệp tĩnh `latest.json`). Dùng cho **GitHub Releases**, **Obtainium** và **IzzyOnDroid**.
- **`fdroid`**: tự động loại bỏ quyền `REQUEST_INSTALL_PACKAGES` (`app/src/fdroid/AndroidManifest.xml`) và đặt `BuildConfig.SELF_UPDATE_ENABLED = false` (ẩn nút kiểm tra/tải/cài cập nhật).

Cả hai bản đều tắt `dependenciesInfo` (`includeInApk = false`, `includeInBundle = false`) để loại bỏ khối metadata mã hóa của Google Play.

### GitHub Releases (kênh chính hiện tại)
- [x] Ký APK bản `github` bằng khóa phát hành cố định mới **RSA-4096** (`XACHANDGO_KEYSTORE_*`, Cert SHA-256: `93f7ccc922b14e5ec180ab67240ae9e18aeb6d2aeff5728c3b8ac7ae49267422`, hiệu lực đến 2054-05-20 — **đổi khóa từ `v3.1.0`**, không đổi nữa!). **Bắt buộc sao lưu file `.jks` và mật khẩu ngoài GitHub Secrets** (vì GitHub Secrets chỉ cho ghi, không tải ngược lại được).
- [ ] Đính kèm đủ 3 tệp: `XachAndGo.apk`, `XachAndGo.apk.sha256`, `latest.json`.
- [ ] Cập nhật `main/latest.json` (xem Mục 3 bên dưới).
- [ ] Ghi rõ thay đổi và giới hạn (đặc biệt: tắt ADB & Tùy chọn nhà phát triển **không** bảo đảm vượt mọi kiểm tra của app ngân hàng / VNeID nếu máy bật VPN, Accessibility, Mock Location, mở khóa bootloader hoặc root).

### Obtainium (nhanh nhất cho người dùng nâng cao)
- [x] Đã chuẩn bị sẵn tệp cấu hình nhập nhanh: [`docs/obtainium-config.json`](obtainium-config.json) (lọc đúng tệp `^XachAndGo\.apk$` trên `https://github.com/Tiendat99/XachAndGo`).
- [ ] Kiểm thử nhập trực tiếp `docs/obtainium-config.json` trên máy Android thật trước khi quảng bá rộng rãi.

### IzzyOnDroid (bước đệm trước F-Droid)
- [x] APK `< 50 MB`, không chứa thư viện theo dõi/quảng cáo/Firebase (xem [`../PRIVACY.md`](../PRIVACY.md)).
- [x] Đã tạo `fastlane/metadata/android/{en-US,vi}/` (`title.txt`, `short_description.txt`, `full_description.txt`, `changelogs/14.txt`, `images/icon.png` 512×512).
- [ ] **Chờ ảnh chụp màn hình thiết bị thật (S-08)**: chưa tạo thư mục `phoneScreenshots/` giả; cần bổ sung ảnh thật từ máy Android trước khi gửi đề xuất.
- [ ] Kiểm tra license của toàn bộ dependency (`libadb-android`, `spake2-android`, `bcprov-jdk15to18`, Compose/AndroidX). **Lưu ý license UAD-NG (T-10):** `universal-android-debloater-next-generation` dùng **`GPL-3.0`**, không tương thích với giấy phép **`MIT`** của Xach & Go — **tuyệt đối không** sao chép dữ liệu/mã GPL-3.0 vào repo này.

### F-Droid & Ghi chú Reproducible Build
- [x] Đã có flavor `fdroid` (gỡ `REQUEST_INSTALL_PACKAGES`, tắt self-update) và tắt `dependenciesInfo`.
- [x] Không cần secret riêng để build APK `fdroid` / unsigned từ mã nguồn sạch.
- [ ] Lưu ý trung thực về tính tái lập: dự án hiện kéo `com.github.MuntashirAkon:libadb-android:3.1.1` và `spake2-android:2.2.1` từ **`jitpack.io`** (được giới hạn `content { includeGroup(...) }` trong `settings.gradle.kts`, theo dõi ở `T-08`); nên kiểm tra kỹ hoặc vendor/fork upstream nếu F-Droid yêu cầu loại bỏ phụ thuộc JitPack.
- [ ] Đính kèm ảnh chụp màn hình thật (S-08) vào `fastlane/metadata/android/{en-US,vi}/images/phoneScreenshots/` rồi mở Merge Request trên `fdroid/fdroiddata`.

---

## 2. Kịch bản video 45 giây: Ghép đôi Wireless ADB lần đầu

Mục tiêu: giúp người dùng phổ thông tự ghép đôi trong dưới 1 phút, không cần máy tính hay Shizuku.

| Thời gian | Hình ảnh trên màn hình | Lời thoại / Phụ đề ngắn |
|---|---|---|
| **0:00–0:06** | Mở app **Xach & Go** tab **Tổng quan** (chưa kết nối). | "Tối ưu máy xách tay không cần PC, không cần Shizuku — chỉ cần Wi-Fi." |
| **0:06–0:14** | Bấm **Mở Tùy chọn nhà phát triển** -> bật **Gỡ lỗi không dây** (nhấn *Cho phép* trên mạng Wi-Fi đang dùng). | "Vào Tùy chọn nhà phát triển và bật Gỡ lỗi không dây." |
| **0:14–0:22** | Quay lại Xach & Go -> bấm **Ghép đôi qua thông báo** -> mở lại mục *Gỡ lỗi không dây* -> bấm **Ghép đôi thiết bị bằng mã ghép đôi**. | "Bấm Ghép đôi qua thông báo, rồi lấy mã 6 số ngay trong cài đặt." |
| **0:22–0:32** | Kéo thanh thông báo xuống -> nhập **Mã 6 số** (và cổng nếu thông báo chưa tự điền) -> bấm Gửi. | "Nhập mã 6 số ngay trên thanh thông báo — xong, không cần chuyển qua lại!" |
| **0:32–0:40** | App hiện trạng thái **Đã kết nối** + gợi ý kiểm toán thông minh. | "Chọn chế độ tối ưu phù hợp và bấm áp dụng. Mọi thay đổi đều có Snapshot hoàn tác." |
| **0:40–0:45** | Bấm **Tự đóng ADB & Kết thúc** và mở mục **Kiểm tra trước khi mở Ngân hàng / VNeID** trong Cài đặt. | "Xong nhớ tắt ADB và kiểm tra thêm VPN/Trợ năng trước khi mở app ngân hàng." |

---

## 3. Lệnh đồng bộ `main/latest.json` khi phát hành bản mới

CI trong `.github/workflows/release-apk.yml` tạo sẵn `latest.json` và đính kèm vào GitHub Release, **không tự push ngược vào `main`** để giữ quyền bảo vệ nhánh. Sau khi tag release `vX.Y.Z` chạy xong, chạy lệnh sau để cập nhật `main/latest.json` (nhờ vậy `AppUpdateChecker` đọc file tĩnh từ `raw.githubusercontent.com`, tránh lỗi HTTP 403/429 từ `api.github.com` trên mạng CGNAT):

```bash
# Cách 1: Tải trực tiếp latest.json từ release vừa tạo
TAG="v3.0.1"   # Thay bằng tag thực tế
gh release download "$TAG" --pattern "latest.json" --clobber
git add latest.json
git commit -m "chore(release): sync latest.json for $TAG"
git push origin main

# Cách 2: Sinh lại tại máy local nếu cần tùy chỉnh tiêu đề hoặc ghi chú
python3 scripts/generate_latest_json.py \
  --tag "$TAG" \
  --repo "Tiendat99/XachAndGo" \
  --apk "XachAndGo.apk" \
  --notes-file "release-notes-header.md" \
  --output "latest.json"
```

---

## 4. Ma trận QA thiết bị thật (5 dòng máy phổ biến tại VN)

Ghi nhận kết quả thực tế (`PASS` / `FAIL` / `N/A` + ghi chú lỗi & log đã ẩn danh qua `DiagnosticReportBuilder`) cho mỗi bản phát hành lớn:

| Dòng máy (ROM) | Kiểm tra bắt buộc | Trạng thái | Ghi chú thực tế |
|---|---|---|---|
| **Xiaomi / Redmi / POCO** (`HyperOS CN`, `xiaomi_cn`) | Bật *Gỡ lỗi USB (Cài đặt bảo mật)*; ghép đôi qua thông báo; áp dụng `xiaomi_cn` (không có `com.miui.msa.global`); đóng ADB tuần tự không báo lỗi giả; rollback 1 chạm; kiểm tra khóa `adb_private.pk8.enc`. | `[ ] Chưa đo` | |
| **OPPO / OnePlus / realme** (`ColorOS CN`, `oppo_cn`) | Bật *Tắt giám sát quyền*; test fallback `uninstall -k --user 0` / `suspend` khi gặp `SecurityException`; giữ thông báo Zalo/Messenger; kiểm tra `FileProvider` chia sẻ JSON/log; rollback. | `[ ] Chưa đo` | |
| **vivo / iQOO** (`OriginOS CN`, `vivo_cn`) | Ghép đôi mDNS sau khi đổi cổng; test sửa thông báo + `disableBloatwareSafe`; xác nhận `printspooler` / `wellbeing` không bị auto-tick; đóng ADB & mở Pre-flight Check. | `[ ] Chưa đo` | |
| **Samsung xách tay** (`One UI KR/US`, `samsung_kr_us`) | Kiểm tra nhận diện đúng `CARRIER` (không nhầm US unlocked `XAA`); tắt rác nhà mạng an toàn; kiểm tra `ram_plus_off` opt-in; xuất/nhập JSON profile 256 KB; rollback. | `[ ] Chưa đo` | |
| **Lenovo Xiaoxin Pad / Legion Tab** (`ZUI CN`, `lenovo_cn`) | Xác nhận UI Tablet (`NavigationRail`, `>= 600dp`); ép `vi-VN` (nếu máy hỗ trợ); tần số quét theo phần cứng thực tế; chia sẻ file `logs/` & `profiles/` qua `FileProvider`. | `[ ] Chưa đo` | |

> **Tiêu chí đạt trước khi gắn tag công khai:**
> - Ít nhất 1 máy Android thật chạy sạch toàn bộ `hideAdbForBanking`, `FileProvider` share JSON/log, và `DeviceAndAppSmokeTest`.
> - Không có app ngân hàng/ví Việt Nam hay bàn phím (Laban Key, SwiftKey) nào bị chạm bởi 1-tap Optimize.

---

## 5. Kịch bản phỏng vấn B2B cửa hàng điện thoại xách tay (5–10 cửa hàng)

Mục tiêu: kiểm chứng nhu cầu thật trước khi làm thêm tính năng thương mại/Pro (không bán giải pháp khi chưa hiểu quy trình hiện tại của shop).

### Chuẩn bị
- Đối tượng: chủ shop hoặc kỹ thuật viên chuyên setup máy xách tay CN / KR / US (5–10 cửa hàng).
- Thời lượng: 10–15 phút (hỏi trực tiếp hoặc gọi điện, ghi chép nguyên văn).

### Câu hỏi cốt lõi
1. **Quy trình hiện tại:** "Mỗi khi khách mua máy xách tay (Xiaomi CN, OPPO CN, vivo OriginOS, Samsung Hàn/Mỹ, Xiaoxin Pad), bên anh/chị đang mất bao lâu để setup xong cho khách? Gồm những bước nào?"
2. **Điểm đau lớn nhất:** "Bước nào dễ lỗi hoặc khách quay lại bảo hành nhiều nhất? (trễ thông báo Zalo/Messenger, app rác quảng cáo, lỗi app ngân hàng/VNeID, mất tiếng Việt, hao pin nền...)"
3. **Công cụ đang dùng:** "Hiện bên anh/chị dùng máy tính + lệnh ADB, tool bên thứ ba, hay làm tay từng máy? Có ngại cắm cáp PC hoặc cấp quyền Shizuku cho máy khách không?"
4. **Tính năng giá trị nhất:** "Nếu có một app Android mã nguồn mở chạy trực tiếp trên máy khách, lưu sẵn **file JSON cấu hình theo từng dòng máy**, làm xong **tự tắt ADB & kiểm tra nhanh VPN/Trợ năng**, anh/chị còn thiếu bước nào nữa?"
5. **Niềm tin & rủi ro:** "Điều gì khiến cửa hàng **ngại** cài một app tối ưu lên máy khách? (lo mất bảo hành, lo app ngân hàng chặn, lo đụng nhầm app hệ thống, lo lộ dữ liệu?)"
6. **Sẵn sàng chi trả / hợp tác (chỉ hỏi cuối):** "Nếu có gói hỗ trợ shop (ví dụ đồng bộ profile JSON riêng cho nhiều dòng máy, logo/hướng dẫn bàn giao, hoặc cập nhật driver nội bộ), bên anh/chị có sẵn sàng trả phí theo tháng/máy hay thích dùng bản miễn phí tự cấu hình?"

### Ghi chép kết quả (mẫu trống — điền sau khi phỏng vấn)
- Số cửa hàng đã phỏng vấn: `0 / 5–10`
- Thời gian setup trung bình hiện tại: *(chưa thu thập)*
- Top 3 lỗi khách phàn nàn lại nhiều nhất: *(chưa thu thập)*
- Số shop sẵn sàng dùng thử bản beta trên 1 máy test: *(chưa thu thập)*
