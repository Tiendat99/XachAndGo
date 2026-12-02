# Changelog

All notable changes to **Xach & Go** (`vn.droidtune.adb`) are documented in this file.

## [1.4.0] - 2026-12-02

### Added
- **Modular 4-Tab Compose UI**: Split `MainActivity` into dedicated screen modules (`HomeScreen`, `TweaksScreen`, `AppsScreen`, `SettingsRestoreScreen`) with shared KitKat-styled components (`KitKatComponents`, `KitKatIcons`).
- **1-Tap Optimization Presets**: Added **Recommended**, **Battery & Cool**, and **Gaming Smooth** presets on the Home tab with step-by-step progress tracking.
- **Popular Apps Catalog (`PopularAppsCatalog`)**: Curated Vietnam & global app chips (Zalo, Messenger, Telegram, WhatsApp, Gmail, MoMo, VNeID, Shopee, TikTok, Grab, etc.) for 1-tap notification priority or background restriction without typing raw package IDs.
- **Expanded System & Display Tweaks**:
  - Refresh Rate selector (`60/90/120Hz` via `min_refresh_rate` / `peak_refresh_rate`).
  - Disable GPU Window Blurs (`disable_window_blurs`).
  - Display Density / DPI (`wm density`, safely bounded to `120..640` or `reset`).
  - Trim App Caches (`pm trim-caches`), Fast Doze (`device_config put device_idle`), Fixed Performance Mode (Android 11+), Virtual RAM / RAM Plus Off (`ram_expand_size`), and Captive Portal mode (`captive_portal_mode`).
  - Third-party app background restriction (`am set-standby-bucket` + `RUN_ANY_IN_BACKGROUND`) and Android 13+ `ACCESS_RESTRICTED_SETTINGS` unlock.
- **Live Device Diagnostics (`DeviceDiagnostics`)**: Reads battery level/temperature, available storage, free RAM, Private DNS, and active tweak states directly over ADB.
- **Display Category & Expanded Driver Tweaks**: Added `"display"` tweak category and updated all 15 OEM driver profiles (`drivers/*.json` + `manifest.json`) with expanded, validated tweaks.
- **Test Coverage**: Added `PopularAppsCatalogTest` and expanded `SafetyGateTest`, `OptimizationEngineTest`, `MainViewModelTest`, `DroidTuneUiTest`, and `AppStringsTest` (17 unit/Robolectric/Compose test suites total).

### Changed
- Bumped `versionCode` to `5` and `versionName` to `"1.4.0"`.
- Expanded `SafetyGate` and `scripts/validate_drivers.py` allowlists to validate refresh rates, display DPI, font scale, standby buckets, Doze config keys, driver tweaks, and rollback values fail-closed.
- Expanded `OptimizationEngine.rollback()` to support 10 reversible snapshot types (`tweak_settings`, `setting_refresh_rate`, `wm_density`, `power_fixed_perf`, `app_standby`, `device_config_doze`, plus existing package/DNS/animation/locale snapshots).
- Updated all documentation (`README.md`, `README.vi.md`, `docs/ARCHITECTURE.md`, `docs/DRIVER_GUIDE.md`, `PLAN.md`, `CONTRIBUTING.md`, `SECURITY.md`, `CHANGELOG.md`).

## [1.3.0] - 2026-12-01

### Added
- Minimalist 3-step Home flow and quick notification pairing (`WirelessPairingNotificationService` + `WirelessPairingBridge`).
- Expanded OEM `tweaks[]` schema and validation across all 15 OEM drivers.
- Bilingual Vietnamese/English UI strings (`AppStrings`) and deterministic async test helpers.

## [1.2.0] - 2026-12-01

### Added
- Persistent ADB shell session (`PersistentAdbShellSession`) for faster multi-command execution.
- Passive mDNS Wireless ADB port discovery (`WirelessAdbDiscovery`).
- 1-tap Apply with percentage progress and Light/Dark/System KitKat Material 3 theme.

## [1.1.0] - 2026-11-30

### Added
- KitKat-inspired UX refresh, 5-finger launcher icon, and floating ADB pairing overlay.
- GitHub Releases update checker (`AppUpdateChecker`) and diagnostic log / GitHub issue reporter (`DiagnosticReportBuilder`).

## [1.0.0] - 2026-11-29

### Added
- Initial **Xach & Go** standalone Wireless ADB optimizer (`libadb-android:3.1.1` + `conscrypt-android:2.5.3`).
- 15 SHA-256-verified OEM driver JSON profiles (`drivers/manifest.json`).
- Fail-Closed `SafetyGate`, pre-mutation `SnapshotManager`, `OptimizationEngine`, and Phone/Tablet Compose UI.
