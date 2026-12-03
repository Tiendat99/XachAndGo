<div align="center">

# Xach & Go

**Lean, Standalone Wireless ADB Optimizer for Android (`vn.droidtune.adb`)**

No Shizuku • No PC after pairing • Fail-Closed Safety Gate • 1-Tap Snapshot Rollback

[![Android CI](https://github.com/Tiendat99/XachAndGo/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Tiendat99/XachAndGo/actions/workflows/android-ci.yml)
[![Release APK](https://github.com/Tiendat99/XachAndGo/actions/workflows/release-apk.yml/badge.svg)](https://github.com/Tiendat99/XachAndGo/actions/workflows/release-apk.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android 10+](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)](app/build.gradle.kts)
[![APK Budget](https://img.shields.io/badge/Release%20APK-%3C%2050%20MB-0ea5e9)](scripts/verify-apk.ps1)

**English** | [Tiếng Việt](README.vi.md)

<br/>

[![Download APK](https://img.shields.io/badge/Download-Latest%20APK-3DDC84?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Tiendat99/XachAndGo/releases/latest/download/XachAndGo.apk)
[![All Releases](https://img.shields.io/github/v/release/Tiendat99/XachAndGo?style=for-the-badge&label=GitHub%20Release&color=0ea5e9)](https://github.com/Tiendat99/XachAndGo/releases/latest)

</div>

---

**Xach & Go** is an open-source, lightweight Android optimizer built with Kotlin and Jetpack Compose (Material 3) for **official Global/VN devices** and **imported (CN / KR / US / JP) phones & tablets** launched from 2020 onward (`first_api_level >= 29`, Android 10+).

Instead of bundling a bloated static package database or requiring Shizuku, **Xach & Go** embeds a standalone Wireless ADB client (`libadb-android:3.1.1`) and downloads **only the single SHA-256-verified OEM driver JSON** matched to your device.

> [!IMPORTANT]
> **Safety First (Fail-Closed by Default):** Every optimization is blocked unless Wireless ADB is connected, the device launched in 2020+ (`first_api_level >= 29`), and a pre-mutation rollback snapshot is successfully persisted first.

---

## Table of Contents

- [Why Xach & Go?](#why-xach--go)
- [Architecture & Safety Flow](#architecture--safety-flow)
- [Supported Brands & OEM Drivers](#supported-brands--oem-drivers)
- [Core Modules](#core-modules)
- [Quick Start (Users)](#quick-start-users)
- [Build & Test Locally (Developers)](#build--test-locally-developers)
- [CI/CD & Custom Driver Hosting](#cicd--custom-driver-hosting)
- [Contributing & Pull Requests](#contributing--pull-requests)
- [Documentation & Security](#documentation--security)

---

## Why Xach & Go?

- **Standalone Wireless ADB**: Built-in `AbsAdbConnectionManager` (`libadb-android:3.1.1` + `conscrypt-android:2.5.3`) generates and stores a local RSA-2048 keypair and self-signed X.509 v3 certificate in app-private storage (`filesDir`). Pair once on Android 11+ using Wireless Debugging; reconnect automatically via mDNS (`_adb-tls-connect._tcp`).
- **Lean APK Footprint**: Compiled with R8 Full Mode (`isMinifyEnabled = true`, `isShrinkResources = true`) and Android's standard `HttpURLConnection` + `org.json`—strictly enforced under **50 MB** (targeting ~5–12 MB release).
- **On-Demand Single-Driver Fetch**: Inspects device manufacturer, brand, ROM region, form factor (`Phone` vs. `Tablet` via `smallestScreenWidthDp >= 600`), and GMS status first, then fetches `manifest.json` + **1 matching driver file** with **SHA-256 verification** and offline cache fallback.
- **1-Tap Snapshot Rollback**: Persists previous states (`pm disable-user`, `pm suspend`, Private DNS, animation scales, `system_locales`) before executing ADB commands, removes failed snapshots automatically, and restores prior states in one tap.

---

## Architecture & Safety Flow

```mermaid
flowchart LR
    A["1. DeviceInspector\nBrand, ROM Region, first_api_level >= 29, GMS"] --> B["2. GitHubDriverLoader\nFetch manifest.json + 1 Driver JSON\nVerify SHA-256 & Cache"]
    B --> C["3. LocalAdbManager\nRSA-2048 / X.509 v3\nPair Once -> mDNS Reconnect"]
    C --> D{"4. Fail-Closed SafetyGate\nADB Online & API >= 29?\nNot CORE_SYSTEM / Protected?\nRecommended Tier?"}
    D -- Blocked --> E["Action Denied\nNo Shell Execution"]
    D -- Allowed --> F["5. SnapshotManager\nPersist Rollback State"]
    F -- Save Failed --> E
    F -- Saved --> G["6. OptimizationEngine\nExecute Quoted ADB Shell"]
    G -- Shell Error --> H["Auto-Clean Snapshot"]
    G -- Success --> I["Ready for 1-Tap Rollback"]
```

---

## Supported Brands & OEM Drivers

All 15 driver profiles live in [`drivers/manifest.json`](drivers/manifest.json) and are validated against core safety invariants in CI (`scripts/validate_drivers.py` + `DriverCatalogValidationTest`).

### Official Global / Vietnam Devices

| Brand / Family | ROM Region | Driver ID | Notes |
|---|---|---|---|
| **Samsung** (Galaxy Phone & Tab) | `GLOBAL` | [`samsung_global`](drivers/samsung_global.json) | One UI Global / VN with native GMS |
| **Xiaomi / Redmi / POCO** (Phone & Pad) | `GLOBAL` | [`xiaomi_global`](drivers/xiaomi_global.json) | HyperOS / MIUI Global |
| **OPPO / realme / OnePlus** (Phone & Pad) | `GLOBAL` | [`oppo_global`](drivers/oppo_global.json) | ColorOS / realme UI Global |
| **vivo / iQOO** | `GLOBAL` | [`vivo_global`](drivers/vivo_global.json) | Funtouch OS Global |
| **HONOR / TECNO / Infinix / Nokia (HMD) / Lenovo / Motorola / Sony / ASUS** | `GLOBAL` | [`generic_global`](drivers/generic_global.json) | Stock Android / MagicOS / HiOS / XOS / ZUI Global |

### Imported Devices (CN / Carrier / Global)

| Brand / Family | ROM Region | Driver ID | Specific Handling |
|---|---|---|---|
| **Xiaomi / Redmi** (China) | `CN` | [`xiaomi_cn`](drivers/xiaomi_cn.json) | HyperOS / MIUI CN (`supportsLocaleForce`: `vi-VN`) |
| **OPPO / OnePlus / realme** (China) | `CN` | [`oppo_cn`](drivers/oppo_cn.json) | ColorOS CN (`supportsLocaleForce`: `vi-VN`) |
| **vivo / iQOO** (China) | `CN` | [`vivo_cn`](drivers/vivo_cn.json) | OriginOS CN (`supportsLocaleForce`: `vi-VN`) |
| **Samsung Carrier** (KR / US / JP) | `CARRIER` | [`samsung_kr_us`](drivers/samsung_kr_us.json) | Safely disables SKT / KT / LGU+ / Verizon / AT&T carrier bloat |
| **Google Pixel** (US / JP) | `GLOBAL` | [`pixel_imported`](drivers/pixel_imported.json) | Pixel UI |
| **Lenovo Xiaoxin Pad / Legion Tab** | `CN` | [`lenovo_cn`](drivers/lenovo_cn.json) | ZUI CN Tablet profile (`supportsLocaleForce`: `vi-VN`) |
| **HONOR** (China) | `CN` | [`honor_cn`](drivers/honor_cn.json) | MagicOS CN (`supportsLocaleForce`: `vi-VN`) |
| **ZTE / Nubia / RedMagic** (China) | `CN` | [`zte_nubia_cn`](drivers/zte_nubia_cn.json) | MyOS / RedMagic OS (`supportsLocaleForce`: `vi-VN`) |
| **Meizu** (China) | `CN` | [`meizu_cn`](drivers/meizu_cn.json) | Flyme OS CN (`supportsLocaleForce`: `vi-VN`) |
| **Huawei** (China) | `CN` | [`huawei_cn`](drivers/huawei_cn.json) | HarmonyOS / EMUI (`gmsCapable: false`; locks GMS notification fix) |

---

## Core Modules

1. **Home Dashboard, Wireless Pairing & 1-Tap Presets**
   - **Live Device Telemetry (`DeviceInspector` + `DeviceDiagnostics`)**: displays battery level/temperature, available storage, free RAM, active Private DNS, and detected OEM driver profile.
   - **Quick Notification Pairing & mDNS Discovery**: `WirelessPairingNotificationService` + `WirelessAdbDiscovery` let you reply with the 6-digit pairing code directly from the notification shade while auto-detecting local Wireless ADB ports over a persistent shell (`PersistentAdbShellSession`).
   - **3 One-Tap Presets**: **Recommended** (*Khuyên dùng*), **Battery & Cool** (*Tiết kiệm pin*), and **Gaming Smooth** (*Mượt & Game*) batch safe tweaks with live step-by-step progress.
2. **Notification Fixer & Popular Apps Catalog (`PopularAppsCatalog`)**
   - Whitelists GMS (`com.google.android.gms`, when present) and user-selected apps via curated friendly chips (Zalo, Messenger, Telegram, WhatsApp, Gmail, MoMo, VNeID, Shopee, TikTok, Grab, etc.) against Doze (`dumpsys deviceidle whitelist +<pkg>`), granting `RUN_ANY_IN_BACKGROUND` and `WAKE_LOCK` (`cmd appops set`).
   - Provides a direct shortcut to each OEM's Autostart management activity (`autostartComponent`) when available.
3. **Apps Manager (Safe Debloater, App Freezer, Standby & Restricted Settings)**
   - **Safe Disable** (`pm disable-user --user 0`): strictly locked to `Recommended`-tier packages; `CORE_SYSTEM`, driver `protectedPackages`, and `Advanced`/`Expert`/`Unsafe` tiers are hard-blocked.
   - **App Freezer** (`pm suspend --user 0`): suspends non-protected packages without removing app data.
   - **Background Restriction & Android 13+ Restricted Settings**: applies `am set-standby-bucket` (`restricted`/`active`) + `RUN_ANY_IN_BACKGROUND` to third-party apps, and grants `ACCESS_RESTRICTED_SETTINGS` (`appops set`) on Android 13+ (API 33+) when needed.
   - Reads live package status (`pm list packages`, `-e`, `-d`, `-3`) to show **Enabled / Disabled / Not installed / Frozen** accurately.
4. **System & Display Tweaks, OEM Driver Tweaks & Banking Mode**
   - **Private DNS**: 1-tap AdGuard DNS (`dns.adguard-dns.com`) or Cloudflare Security (`security.cloudflare-dns.com`) with zero local VPN battery overhead.
   - **Display & Motion**: **Animation Scale `0.5x`**, **Refresh Rate** (`60/90/120/144Hz` via `min_refresh_rate` / `peak_refresh_rate`), **Disable GPU Window Blurs** (`disable_window_blurs`), and **Display DPI** (`wm density` validated within `120..640`).
   - **Performance, Battery & Network**: **Trim App Caches** (`pm trim-caches`), **Fast Doze** (`device_config put device_idle`), **Fixed Performance Mode** (Android 11+ / SDK 30+), **Virtual RAM / RAM Plus Off** (`ram_expand_size`), **Captive Portal** mode, **ART Optimization** (`cmd package bg-dexopt-job`), and **OEM-specific `tweaks[]`** from the matched driver JSON.
   - **Force Locale `vi-VN` & Banking Mode**: Writes `settings put system system_locales vi-VN` (enabled only when `driver.supportsLocaleForce == true`), and toggles `development_settings_enabled=0` then `adb_enabled=0` before cleanly closing the local ADB session for Banking / VNeID apps.
5. **1-Tap Snapshot Rollback & Settings**
   - Persists snapshots across 11 reversible types (`package_disable`, `package_uninstall_user0`, `package_suspend`, `setting_global`, `setting_system`, `tweak_settings`, `setting_refresh_rate`, `wm_density`, `power_fixed_perf`, `app_standby`, `device_config_doze`) with 1-tap **Restore All**, EN/VI language switch, Light/Dark/System theme toggle, GitHub release update check with SHA-256 + signing certificate verification (`GitHubUpdateChecker`), and diagnostic report / GitHub issue export (`DiagnosticReportBuilder`).

---

## Quick Start (Users)

1. Download the ready-to-install APK directly using the **[Download Latest APK](https://github.com/Tiendat99/XachAndGo/releases/latest/download/XachAndGo.apk)** button above (or pick a version + SHA-256 checksum from [GitHub Releases](https://github.com/Tiendat99/XachAndGo/releases/latest)).
2. Install the APK on an Android 10+ device launched in 2020 or newer (`first_api_level >= 29`).
   > [!NOTE]
   > **Upgrading from v1.4.0 or earlier:** GitHub releases prior to `v1.5.0` were signed with ephemeral CI debug keys. If Android reports a package signature conflict when updating to `v1.5.0`, restore any tweaks you want to revert, uninstall the older build once, and install `v1.5.0`. All `v1.5.0+` releases share a consistent release signature for seamless in-app updates.
3. On the **Home** (`Tổng quan`) tab:
   - Verify your detected device info, health telemetry (battery, storage, RAM, DNS), and loaded OEM driver.
   - Tap **Open Developer Options** (`Mở Tùy chọn nhà phát triển`) -> enable **Wireless Debugging** (*Gỡ lỗi không dây*).
   - Use **Quick Notification Pairing** (`Ghép đôi qua thông báo`) or expand **Manual Port & Code** (`Nhập cổng & mã thủ công`) to enter the **Pairing Port** and **6-digit code**, then tap **Pair & Connect** (`Ghép đôi & Kết nối`).
   - Next time, just tap **Connect ADB Now** (`Kết nối ADB ngay`) while Wireless Debugging is enabled.
   - Choose a 1-tap preset (**Recommended**, **Battery & Cool**, or **Gaming Smooth**) and tap **Optimize** (`Tối ưu`), then tap **Close ADB & Finish** (`Tự đóng ADB & Kết thúc`) when done for Banking / VNeID apps.
4. Switch to **Tweaks** (`Tinh chỉnh`) for granular ADB controls (Notification Delay Fix with Zalo/Messenger chips, Refresh Rate 60/90/120Hz, Disable GPU Blurs, Display DPI, Trim Caches, Fast Doze, Fixed Performance, Virtual RAM Off, Captive Portal, Private DNS), **Apps** (`Ứng dụng`) to debloat/freeze/restrict background or grant restricted settings, or **Settings** (`Cài đặt`) for 1-tap **Restore All**, diagnostics & GitHub issue reports.

---

## Build & Test Locally (Developers)

### Windows (One-Command Toolchain Bootstrap & Verification)

```powershell
git clone https://github.com/Tiendat99/XachAndGo.git xach-and-go
cd xach-and-go

# Installs Temurin JDK 17, verifies Gradle 8.9 wrapper SHA-256,
# installs Android SDK API 35 into .toolchain/ (gitignored), and creates a local test keystore
.\scripts\setup-android-env.ps1

# Validates drivers + runs unit/Robolectric/Compose tests + Lint + Debug/Release/AndroidTest APKs
.\scripts\verify-apk.ps1
```

Attach a device or emulator via `adb` and run `.\scripts\verify-apk.ps1 -InstallOnDevice` to also install the Release APK and execute `connectedDebugAndroidTest`.

### Linux / macOS / Existing Android SDK

Requirements: **JDK 17**, **Android SDK (`platforms;android-35`, `build-tools;35.0.0`, `platform-tools`)**, and **Python 3.10+**.

```bash
python3 scripts/validate_drivers.py
chmod +x gradlew
./gradlew testDebugUnitTest lintDebug --no-daemon
./gradlew assembleDebug assembleRelease assembleDebugAndroidTest --no-daemon
```

> [!NOTE]
> The automated test suite covers 17 JVM/Robolectric/Compose test suites (`LocalAdbCertificateTest`, `LocalAdbProtocolAndStreamTest`, `WirelessAdbDiscoveryTest`, `FloatingPairingTest`, `DeviceInspectorTest`, `GitHubDriverLoaderTest`, `SafetyGateTest`, `SnapshotManagerTest`, `DriverCatalogValidationTest`, `PopularAppsCatalogTest`, `AppUpdateCheckerTest`, `DiagnosticReportBuilderTest`, `OptimizationEngineTest`, `AppStringsTest`, `MainViewModelTest`, `DroidTuneUiTest`, `LauncherIconAndResourcesTest`) plus instrumented `DeviceAndAppSmokeTest`.

---

## CI/CD & Custom Driver Hosting

- **Default Driver Endpoint**: Built into `BuildConfig.DRIVER_BASE_URL` as:
  `https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/`
  Override at build time with `-PDROIDTUNE_DRIVER_BASE_URL=https://...` or GitHub Actions Repository Variable `DRIVER_BASE_URL`.
- **Driver Sync Before Commit**: Whenever you edit files under `drivers/`, normalize LF endings and refresh SHA-256 digests in `drivers/manifest.json`:
  ```bash
  python3 scripts/validate_drivers.py --sync
  ```
- **Release Signing**: Copy [`keystore.properties.example`](keystore.properties.example) to `keystore.properties` (gitignored) locally, and configure all 4 GitHub Secrets (`DROIDTUNE_KEYSTORE_BASE64`, `DROIDTUNE_KEYSTORE_PASSWORD`, `DROIDTUNE_KEY_ALIAS`, `DROIDTUNE_KEY_PASSWORD`) matching the same keystore. `.github/workflows/release-apk.yml` requires these secrets fail-closed on `v*` tag pushes and verifies the release signature with `apksigner` so all releases share one permanent signing certificate.

---

## Contributing & Pull Requests

**Contributions and optimization PRs are actively welcome!** Every Pull Request targeting `main` is automatically checked by CI and routed to [@Tiendat99](https://github.com/Tiendat99) for review.

- Read [`CONTRIBUTING.md`](CONTRIBUTING.md) for development rules, safety invariants, and PR workflow.
- Read [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for codebase structure and extension points.
- Read [`docs/DRIVER_GUIDE.md`](docs/DRIVER_GUIDE.md) to add or refine OEM bloatware & ROM profiles.
- Open a structured [Bug Report](https://github.com/Tiendat99/XachAndGo/issues/new?template=bug_report.yml), [Feature / Optimization Idea](https://github.com/Tiendat99/XachAndGo/issues/new?template=feature_request.yml), or [OEM Driver Request](https://github.com/Tiendat99/XachAndGo/issues/new?template=driver_request.yml).

---

## Documentation & Security

- [Changelog & Release History](CHANGELOG.md)
- [Architecture & Technical Reference](docs/ARCHITECTURE.md)
- [OEM Driver Authoring Guide](docs/DRIVER_GUIDE.md)
- [Project Plan & Reference Ecosystem](PLAN.md)
- [Security Policy](SECURITY.md)
- [Code of Conduct](CODE_OF_CONDUCT.md)
- [MIT License](LICENSE)
