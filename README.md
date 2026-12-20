<div align="center">

# Xach & Go

**Lean, Standalone Wireless ADB Optimizer for Android (`vn.xachandgo.adb`)**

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

**Xach & Go** is an open-source Kotlin + Jetpack Compose (Material 3) optimizer for **official Global/VN** and **imported (CN / KR / US / JP)** Android phones and tablets launched from 2020 onward (`first_api_level >= 29`, Android 10+). It embeds a standalone Wireless ADB client (`libadb-android:3.1.1`) and fetches **only 1 SHA-256-verified OEM driver JSON** matched to your device.

## Table of Contents

1. [Why Xach & Go?](#1-why-xach--go)
2. [Architecture & Safety Flow](#2-architecture--safety-flow)
3. [Supported Device Matrix](#3-supported-device-matrix)
4. [Core Modules & Features](#4-core-modules--features)
5. [Quick Start (Users)](#5-quick-start-users)
6. [Risks & Safety Precautions (ADB System Modifications)](#6-risks--safety-precautions-adb-system-modifications)
7. [Build & Test Locally (Developers)](#7-build--test-locally-developers)
8. [CI/CD & Custom Driver Hosting](#8-cicd--custom-driver-hosting)
9. [Contributing, Documentation & Security](#9-contributing-documentation--security)

---

## 1. Why Xach & Go?

- **Standalone Wireless ADB**: Uses `LocalAdbManager` (RSA-2048 + X.509 v3 in app-private `filesDir`), persistent shell streaming (`PersistentAdbShellSession`), mDNS discovery with stale-port refresh (`WirelessAdbDiscovery`), pre-ADB readiness detection (`AdbSetupInspector` with 1-line OEM hints), and inline 6-digit notification pairing (`WirelessPairingNotificationService`).
- **Strict Offline Minimalism (`AdbRequiredGate`)**: While ADB is disconnected, `Home` shows only the connection card (no un-scanned `0%` summary or disabled cards), `Tweaks` and `Apps` show a single clean gate leading back to Connect, and `Settings` keeps Theme, Language, Updates, Diagnostics, and JSON Export available while locking device mutations with defense-in-depth `MainViewModel` guards.
- **Auto-Detected Junk, Hardware Audit & Minimalist UI**: Features a friendly minimalist smartphone + checkmark adaptive icon (`#34A853` -> `#0F9D58`) and a clean, breathable Material 3 UI (`XachAndGoTheme`, `MinimalSegmentedControl`, `MinimalScoreRing`, `GroupedSurface`) paired with `SmartJunkCatalog` (cross-OEM bloatware, ad/telemetry heuristics, and background battery hogs) and `DeviceAuditScanner` (personalized 1-tap recommendations tailored to detected Hz/blur/RAM/storage).
- **Lean APK Footprint (< 50 MB)**: Built with R8 Full Mode and standard Android `HttpURLConnection` + `org.json` (~12.2 MB release APK).
- **On-Demand Single-Driver Fetch**: Detects brand, ROM region, form factor (`Phone` vs. `Tablet >= 600dp`), and GMS status first, then downloads `manifest.json` + **1 SHA-256-verified OEM driver** with offline cache fallback.
- **1-Tap Snapshot Rollback**: Saves prior state before mutating across 11 reversible snapshot types (`SnapshotManager`), removes snapshots on shell failure, and restores changes in one tap.

---

## 2. Architecture & Safety Flow

```mermaid
flowchart LR
    A["1. DeviceInspector\nBrand, ROM Region, first_api_level >= 29, GMS"] --> B["2. GitHubDriverLoader\nFetch manifest.json + 1 Driver JSON\nVerify SHA-256 & Cache"]
    B --> C["3. LocalAdbManager\nRSA-2048 / X.509 v3\nPair Once -> mDNS Reconnect"]
    C --> D{"4. Fail-Closed SafetyGate\nADB Online & API >= 29?\nNot CORE_SYSTEM / Protected?\nRecommended Tier?"}
    D -- Blocked --> E["Action Denied\nNo Shell Execution"]
    D -- Allowed --> F["5. SnapshotManager\nPersist Rollback State"]
    F -- Save Failed --> E
    F -- Saved --> G["6. OptimizationEngine\nExecute Safe ADB Command + Fallback"]
    G -- Shell Error --> H["Auto-Clean Snapshot"]
    G -- Success --> I["Ready for 1-Tap Rollback"]
```

---

## 3. Supported Device Matrix

All 15 OEM driver profiles live in [`drivers/manifest.json`](drivers/manifest.json) and are verified in CI (`scripts/validate_drivers.py` + `DriverCatalogValidationTest`).

| Brand / Series | Region | Driver ID | Form Factor | GMS | `vi-VN` Force | Key Notes |
|---|---|---|---|---|---|---|
| **Samsung** (Galaxy Phone & Tab) | `GLOBAL` | [`samsung_global`](drivers/samsung_global.json) | Phone / Tablet | Yes | No | One UI Global / VN |
| **Samsung Carrier** (KR / US / JP) | `CARRIER` | [`samsung_kr_us`](drivers/samsung_kr_us.json) | Phone / Tablet | Yes | No | Disables SKT / KT / LGU+ / Verizon / AT&T carrier bloat |
| **Xiaomi / Redmi / POCO** | `GLOBAL` | [`xiaomi_global`](drivers/xiaomi_global.json) | Phone / Tablet | Yes | No | HyperOS / MIUI Global |
| **Xiaomi / Redmi** (China) | `CN` | [`xiaomi_cn`](drivers/xiaomi_cn.json) | Phone / Tablet | Optional | Yes | Enable *USB debugging (Security settings)* |
| **OPPO / realme / OnePlus** | `GLOBAL` | [`oppo_global`](drivers/oppo_global.json) | Phone / Tablet | Yes | No | ColorOS / realme UI Global |
| **OPPO / OnePlus / realme** (China) | `CN` | [`oppo_cn`](drivers/oppo_cn.json) | Phone / Tablet | Optional | Yes | Enable *Disable permission monitoring* |
| **vivo / iQOO** | `GLOBAL` | [`vivo_global`](drivers/vivo_global.json) | Phone / Tablet | Yes | No | Funtouch OS Global |
| **vivo / iQOO** (China) | `CN` | [`vivo_cn`](drivers/vivo_cn.json) | Phone / Tablet | Optional | Yes | 3-stage fallback (`uninstall -k --user 0` / `suspend`) |
| **Lenovo Xiaoxin Pad / Legion Tab** | `CN` | [`lenovo_cn`](drivers/lenovo_cn.json) | Tablet | Optional | Yes | ZUI CN Tablet profile |
| **HONOR** (China) | `CN` | [`honor_cn`](drivers/honor_cn.json) | Phone / Tablet | Optional | Yes | MagicOS CN |
| **ZTE / Nubia / RedMagic** (China) | `CN` | [`zte_nubia_cn`](drivers/zte_nubia_cn.json) | Phone / Tablet | Optional | Yes | MyOS / RedMagic OS (144Hz-ready) |
| **Meizu** (China) | `CN` | [`meizu_cn`](drivers/meizu_cn.json) | Phone | Optional | Yes | Flyme OS CN |
| **Huawei** (China) | `CN` | [`huawei_cn`](drivers/huawei_cn.json) | Phone / Tablet | **No** | Yes | HarmonyOS / EMUI (`gmsCapable: false`; GMS fix locked) |
| **Google Pixel** (US / JP) | `GLOBAL` | [`pixel_imported`](drivers/pixel_imported.json) | Phone / Tablet | Yes | No | Pixel UI |
| **HONOR / TECNO / Infinix / HMD / Motorola / Sony / ASUS** | `GLOBAL` | [`generic_global`](drivers/generic_global.json) | Phone / Tablet | Yes | No | Safe cross-OEM Global baseline |

---

## 4. Core Modules & Features

1. **Home Dashboard, Smart Audit & 1-Tap Apply (`HomeScreen`)**:
   - **Pre-ADB Setup Readiness**: Automatically inspects Developer Options / Wireless Debugging state without ADB and displays OEM-accurate 1-line guidance (`AdbSetupInspector`) + direct Settings / About Phone shortcuts.
   - **Personalized Device Audit (`DeviceAuditScanner`)**: Scans installed universal bloatware + telemetry suspects (`SmartJunkCatalog`), background battery hogs, messaging/VN banking apps, and real display refresh rates / blur / RAM Plus support to present 1-tap toggleable recommendations and live optimization score (`MinimalScoreRing`).
   - **Close ADB & Finish**: sets `development_settings_enabled=0` then `adb_enabled=0` and disconnects cleanly for Banking / VNeID apps.
2. **System, Display & OEM Tweaks (`TweaksScreen`)**:
   - Private DNS (AdGuard / Cloudflare / Quad9 / Custom), Animation Scale (`0.5x` / `0.0x`), hardware-filtered Refresh Rate (`60 / 90 / 120 / 144Hz`), Disable GPU Blurs, Display DPI (`120..640`), Trim Caches, Fast Doze, Fixed Performance (Android 11+), Virtual RAM (`ram_expand_size`), Captive Portal, ART Dexopt, `vi-VN` locale force (CN ROMs), and deduplicated OEM driver `tweaks[]` with inline Revert.
   - Save & reuse notification keep-alive lists right inside the Notification Fix card.
3. **Apps Manager, Battery Hogs & Quick Restore (`AppsScreen`)**:
   - 3-stage reversible bloatware cleanup (`pm disable-user` -> `pm uninstall -k --user 0` -> `pm suspend --user 0`) locked to `Recommended` tier, covering both OEM driver bloat and cross-OEM `SmartJunkCatalog` junk.
   - Dedicated **Battery Hogs** audit strip with **1-tap Restrict All** (`restrictAllBatteryHogs`), plus `All Installed` apps (`Freeze`, `Restrict Background`, `Prioritize Notifications`, Android 13+ `ACCESS_RESTRICTED_SETTINGS`).
   - Unified `Disabled / Frozen` tab with **1-tap Quick Restore All**, plus **Contextual App Lists** (save named messaging, VN banking, or battery-heavy package lists and apply in 1 tap).
4. **1-Tap Rollback, JSON Profile Export/Import & Settings (`SettingsRestoreScreen`)**:
   - Individual & **Restore All** rollback across 11 snapshot types.
   - **Export / Import Configuration Profiles (JSON)**: Copy, save `.json`, share, or import validated configuration profiles across devices on the same ROM (`ConfigProfileManager`).
   - 3-way Theme (`System`/`Light`/`Dark`), VI/EN language toggle, SHA-256 + signing-cert update checker (`GitHubUpdateChecker`), and sanitized diagnostic log / GitHub bug reporter.

---

## 5. Quick Start (Users)

1. Download the APK from **[Download Latest APK](https://github.com/Tiendat99/XachAndGo/releases/latest/download/XachAndGo.apk)** or [GitHub Releases](https://github.com/Tiendat99/XachAndGo/releases/latest) and install on Android 10+ (`first_api_level >= 29`).
   > [!NOTE]
   > **Upgrading from v1.x (`vn.droidtune.adb`):** Starting with **v2.0.0**, Xach & Go uses the dedicated package ID `vn.xachandgo.adb`. Restore any tweaks you want to revert on `v1.x`, install `v2.0.0`, and uninstall the legacy `vn.droidtune.adb` build once. All `v2.0.0+` releases share both `vn.xachandgo.adb` and the permanent signing certificate for seamless in-app updates.
2. Open **Home** -> tap **Open Developer Options** -> enable **Wireless Debugging**.
3. Tap **Pair via Notification** (or enter Port + 6-digit code manually) -> **Pair & Connect**. Next time, simply tap **Connect ADB Now**.
4. Pick a preset (**Balanced**, **Max Battery**, or **Smooth & Gaming**) -> tap **Optimize**, then tap **Close ADB & Finish** before opening Banking / VNeID apps.

---

## 6. Risks & Safety Precautions (ADB System Modifications)

> [!WARNING]
> **Read before modifying system settings or packages via ADB:**
> - **Pre-2020 Lock**: Devices with `first_api_level < 29` stay strictly read-only to avoid legacy OEM bootloops.
> - **CN OEM Permission Locks (`SecurityException`)**: Xiaomi/HyperOS requires *USB debugging (Security settings)*; OPPO/realme requires *Disable permission monitoring*; vivo/OriginOS and HONOR/Huawei restrict `pm disable-user` on certain vendor apps without root (Xach & Go automatically falls back to reversible `pm uninstall -k --user 0` or `pm suspend --user 0`).
> - **Display DPI & Refresh Rate**: Extreme DPI or locked refresh rates can cause layout clipping or higher battery drain; always test changes gradually and use **Restore** in Settings if needed.
> - **Fixed Performance Mode & Fast Doze**: Locking CPU/GPU clocks increases heat and battery draw; aggressive Doze/background restriction can delay alerts for apps not in your Notification Keep-Alive list.
> - **Banking & VNeID Apps**: Always tap **Close ADB & Finish** after optimizing so Developer Options and ADB are disabled cleanly.
> - **Backup First**: Every change records a snapshot before running, but keeping a JSON profile backup and avoiding third-party/unknown package modifications outside `Recommended` is strongly advised.

---

## 7. Build & Test Locally (Developers)

### Windows (One-Command Toolchain Bootstrap & Verification)

```powershell
git clone https://github.com/Tiendat99/XachAndGo.git xach-and-go
cd xach-and-go

# Installs Temurin JDK 17, verifies Gradle 8.9 wrapper SHA-256, installs Android SDK API 35 into .toolchain/
.\scripts\setup-android-env.ps1

# Runs validate_drivers.py + all unit/Robolectric/Compose tests + Lint + Debug/Release/AndroidTest APKs
.\scripts\verify-apk.ps1
```

### Linux / macOS / Existing Android SDK

Requirements: **JDK 17**, **Android SDK (`platforms;android-35`, `build-tools;35.0.0`, `platform-tools`)**, **Python 3.10+**.

```bash
python3 scripts/validate_drivers.py
chmod +x gradlew
./gradlew testDebugUnitTest lintDebug --no-daemon
./gradlew assembleDebug assembleRelease assembleDebugAndroidTest --no-daemon
```

> [!NOTE]
> The automated suite includes **21 JVM/Robolectric/Compose test suites** (`LocalAdbCertificateTest`, `LocalAdbProtocolAndStreamTest`, `WirelessAdbDiscoveryTest`, `AdbSetupInspectorTest`, `FloatingPairingTest`, `DeviceInspectorTest`, `GitHubDriverLoaderTest`, `SafetyGateTest`, `SmartJunkCatalogTest`, `SnapshotManagerTest`, `ConfigProfileManagerTest`, `DriverCatalogValidationTest`, `PopularAppsCatalogTest`, `AppUpdateCheckerTest`, `DiagnosticReportBuilderTest`, `OptimizationEngineTest`, `DeviceAuditScannerTest`, `AppStringsTest`, `MainViewModelTest`, `XachAndGoUiTest`, `LauncherIconAndResourcesTest`) plus instrumented `DeviceAndAppSmokeTest`.

---

## 8. CI/CD & Custom Driver Hosting

- **Driver URL**: Defaults to `https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/`. Override via `-PXACHANDGO_DRIVER_BASE_URL=...` (or `-PDROIDTUNE_DRIVER_BASE_URL=...`) or GitHub Actions variable `DRIVER_BASE_URL`.
- **Sync Driver Digests**: Run `python3 scripts/validate_drivers.py --sync` before committing changes under `drivers/`.
- **Release Signing**: Copy [`keystore.properties.example`](keystore.properties.example) to `keystore.properties` locally, and set `DROIDTUNE_KEYSTORE_BASE64`, `DROIDTUNE_KEYSTORE_PASSWORD`, `DROIDTUNE_KEY_ALIAS`, `DROIDTUNE_KEY_PASSWORD` in GitHub Secrets for `v*` tag releases.

---

## 9. Contributing, Documentation & Security

- [`CONTRIBUTING.md`](CONTRIBUTING.md) — PR workflow and coding rules
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — Module map & technical design
- [`docs/DRIVER_GUIDE.md`](docs/DRIVER_GUIDE.md) — OEM driver schema + worked examples
- [`PLAN.md`](PLAN.md) — Implemented capabilities vs. planned roadmap
- [`CHANGELOG.md`](CHANGELOG.md) — Release history
- [`SECURITY.md`](SECURITY.md) • [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md) • [`LICENSE`](LICENSE)
