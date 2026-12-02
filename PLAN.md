# Architecture & Implementation Plan — Xach & Go (`vn.droidtune.adb`)

> **Status (v1.4.0):** Standalone Wireless ADB client with persistent shell & notification pairing, 15 OEM driver profiles with safe `tweaks[]`, Fail-Closed `SafetyGate`, 10-type 1-tap `SnapshotManager`, modular 4-tab Jetpack Compose Material 3 Phone/Tablet UI (bilingual VI/EN, Light/Dark/System theme), 1-tap optimization presets, popular apps catalog, 17 JVM/Robolectric/Compose test suites, and GitHub Actions CI/CD pipelines are implemented. Open-source optimization PRs are welcome via [`CONTRIBUTING.md`](CONTRIBUTING.md).

**Goal:** Deliver a lean Android application (`< 50 MB` hard cap; ~5–12 MB release target with R8 Full Mode) that runs **without Shizuku** and **without a PC after initial Wireless Debugging pairing**, prioritizing **Fail-Closed Safety** and **1-tap Snapshot Rollback** for Android phones and tablets launched from 2020 onward (`first_api_level >= 29`, Android 10+).

---

## 1. Standalone Wireless ADB Architecture

Instead of depending on Shizuku as an external middleware service, **Xach & Go** embeds a built-in Wireless ADB client powered by `com.github.MuntashirAkon:libadb-android:3.1.1` and `org.conscrypt:conscrypt-android:2.5.3`:

- **One-time on-device pairing (Android 11+ Wireless Debugging)**: Users enable *Wireless Debugging*, enter the 6-digit pairing code and port in the app (`LocalAdbManager.pairLocal`), and persist a locally generated RSA-2048 keypair plus minimal X.509 v3 certificate inside app-private storage (`filesDir`).
- **Automatic mDNS reconnection (`connectLocal` / `autoConnect`)**: Discovers `_adb-tls-connect._tcp` on `127.0.0.1` to connect directly to local `adbd` and execute `shell:` streams (`sh -c ...` with exit-code wrapping).
- **Lean APK footprint (< 50 MB)**: No bundled bloatware database inside the APK; relies on R8 Full Mode (`isMinifyEnabled = true`, `isShrinkResources = true`) and Android's standard `HttpURLConnection` + `org.json` for on-demand driver fetching.

---

## 2. "Inspect First -> Fetch Single Driver -> Fail-Closed Apply" Flow

1. **Inspect First (`DeviceInspector`)**:
   - Reads `Build.MANUFACTURER`, `Build.BRAND`, `Build.MODEL`, `Build.VERSION.SDK_INT`, `ro.product.first_api_level`, ROM region (`CN` / `GLOBAL` / `CARRIER`), device form factor (`smallestScreenWidthDp >= 600` for Tablet vs. Phone), and GMS installation/system status.
   - **2020+ Device Gate**: Enforces `firstApiLevel >= 29 && sdkInt >= 29`. Pre-2020 devices are locked to read-only inspection.
2. **Fetch Only the Matched Driver (`GitHubDriverLoader`)**:
   - Downloads `drivers/manifest.json` from `BuildConfig.DRIVER_BASE_URL` (defaulting to `https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/`).
   - Matches exactly one `<driverId>.json` profile for the device's OEM + ROM region, validates its **SHA-256** checksum, and caches it under `filesDir/drivers/` for offline reuse.
3. **Fail-Closed Safety Gate (`SafetyGate`)**:
   - Blocks all apply operations if Wireless ADB is disconnected or `first_api_level < 29`.
   - Locks debloat & freeze actions if no verified driver is loaded.
   - Blocks GMS notification fixes on non-GMS devices (e.g., Huawei CN) and locale forcing (`vi-VN`) when `supportsLocaleForce == false`.
   - Hard-blocks `ProtectedPackages.CORE_SYSTEM`, driver-level `protectedPackages`, and non-`Recommended` debloat tiers (`Advanced`, `Expert`, `Unsafe`).
   - Aborts any mutation if `SnapshotManager.record()` fails, and cleans up the snapshot if the ADB shell command returns an error or `SecurityException`.

---

## 3. Repository Layout

- `drivers/`: `manifest.json` + 15 OEM driver JSON files covering Top 10 official Global/VN brands and Top 10 imported CN/Carrier devices (including allowlisted OEM `tweaks[]`).
- `app/`: Kotlin + Jetpack Compose (Material 3) application (`vn.droidtune.adb`):
  - `adb/`: `LocalAdbManager`, `PersistentAdbShellSession`, `WirelessAdbDiscovery`, `WirelessPairingBridge`, `WirelessPairingNotificationService`, `AdbShellGateway`, `MinimalX509`.
  - `core/`: `DeviceInspector`, `GitHubDriverLoader`, `PopularAppsCatalog`, `SafetyGate`, `ProtectedPackages`, `SnapshotManager`, `AppUpdateChecker`, `DiagnosticReportBuilder`.
  - `features/`: `OptimizationEngine` (Live `DeviceDiagnostics`, GMS/App notification fix, Safe Debloat + App Freezer + Standby restriction + Restricted Settings, Private DNS, Animation Scale `0.5x`, Refresh Rate `60/90/120Hz`, GPU Blurs, Display DPI, Trim Caches, Fast Doze, Fixed Performance, RAM Plus Off, Captive Portal, OEM Driver Tweaks, `vi-VN` Locale Force, ART `bg-dexopt-job`, Banking ADB Hide, and 10-type Rollback).
  - `ui/`: `MainActivity`, `MainViewModel`, `MainUiState`, `AppStrings` (VI/EN), `ui/screens/` (`HomeScreen`, `TweaksScreen`, `AppsScreen`, `SettingsRestoreScreen`), `ui/components/` (`KitKatComponents`, `KitKatIcons`), `ui/theme/` (`KitKatTheme`), adaptive `NavigationBar` (Phone) / `NavigationRail` (Tablet).
- `scripts/`: `setup-android-env.ps1` (Windows toolchain bootstrap), `verify-apk.ps1` (end-to-end validation + APK verification), `validate_drivers.py` (driver schema + LF + SHA-256 validator).
- `docs/`: Deep-dive contributor guides (`ARCHITECTURE.md`, `DRIVER_GUIDE.md`).

---

## 4. Milestones & Community Optimization Opportunities

Delivered across `v1.0.0` – `v1.4.0`:
- Standalone Wireless ADB pairing & persistent shell session (`PersistentAdbShellSession`).
- Passive mDNS discovery (`WirelessAdbDiscovery`) + notification shade pairing (`WirelessPairingNotificationService`).
- Modular 4-tab UI (`Home`, `Tweaks`, `Apps`, `Settings`) with 1-tap presets (**Recommended**, **Battery & Cool**, **Gaming Smooth**), bilingual VI/EN strings, Light/Dark/System themes, `PopularAppsCatalog` chips, and GitHub self-updater + diagnostic issue reporter.

Contributions via Pull Request remain welcome in these areas:

1. **Driver Catalog Expansion**: Verify additional OEM models, regional props, `autostartComponent` activities, allowlisted `tweaks[]`, and safe `Recommended` bloatware packages.
2. **ADB & Feature Ergonomics**: Per-OEM battery/thermal presets, Shizuku-free permission helpers, and deeper diagnostics for newer Android releases.
3. **Reliability & Test Coverage**: Additional `DeviceInspector` OEM property fixtures, `OptimizationEngine` edge-case tests, and Android Emulator instrumented smoke checks.

---

## 5. Reference Projects

| Project | Platform | Role / Inspiration | Connection Method |
|---|---|---|---|
| [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku) | Android / TV | Direct system API access for regular apps | ADB (No Root) |
| [Universal-Debloater-Alliance/universal-android-debloater-next-generation](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) | Android / TV | Community debloat lists & removal tiers (UAD-NG) | PC ADB |
| [samolego/Canta](https://github.com/samolego/Canta) | Android / TV | On-device system app removal powered by UAD data | Shizuku |
| [aistra0528/Hail](https://github.com/aistra0528/Hail) | Android / TV | Freeze (Disable/Hide/Suspend) background apps | Shizuku / Device Owner |
| [MuntashirAkon/AppManager](https://github.com/MuntashirAkon/AppManager) | Android | Comprehensive package, tracker, permission & ADB control | ADB / Shizuku / Root |
| [celzero/rethink-app](https://github.com/celzero/rethink-app) | Android / TV | Per-app firewall, encrypted DNS (DoH/DNSCrypt) & tracker blocking | Local VPN (No Root) |
| [AdAway/AdAway](https://github.com/AdAway/AdAway) | Android / TV | System-wide ad & telemetry blocking | Local VPN / Root |
| [yuliskov/SmartTube](https://github.com/yuliskov/SmartTube) | Android TV | Lightweight ad-free YouTube TV client with SponsorBlock | Standard APK |
| [svrooij/flauncher](https://github.com/svrooij/flauncher) | Android TV | Lightweight open-source ad-free TV launcher | ADB default launcher |
| [termux/termux-app](https://github.com/termux/termux-app) | Android / TV | Linux terminal environment for scripting & local ADB | Standalone |
