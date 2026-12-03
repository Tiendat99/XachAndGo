# Changelog

All notable changes to **Xach & Go** (`vn.droidtune.adb`) are documented in this file.

## [1.5.0] - 2026-12-03

### Fixed
- **Release Signing Consistency & In-App Update Conflict Detection**:
  - Enforced mandatory release keystore secrets (`DROIDTUNE_KEYSTORE_BASE64`, `DROIDTUNE_KEYSTORE_PASSWORD`, `DROIDTUNE_KEY_ALIAS`, `DROIDTUNE_KEY_PASSWORD`) in `.github/workflows/release-apk.yml` for `v*` tag releases, preventing ephemeral CI debug keys from breaking upgrades between GitHub releases.
  - Added `apksigner` verification and automatic signing certificate SHA-256 fingerprint publishing to GitHub Release notes, plus fail-closed release signing credential checks in `app/build.gradle.kts`.
  - Added in-app APK signing certificate compatibility inspection (`GitHubUpdateChecker.inspectInstalledAndArchiveSigning`) and clear mismatch guidance (`AppUpdateBanner` & `SettingsRestoreScreen`) when an installed build uses a different signing key.
- **GitHub Issue #1 — 3-Stage Reversible Debloat Fallback (`OptimizationEngine`)**:
  - Added automatic fail-closed fallback from `pm disable-user --user 0` -> `pm uninstall -k --user 0` (`package_uninstall_user0`, reversible via `cmd package install-existing`) -> `pm suspend --user 0` when OEM ROMs (OriginOS, ColorOS, MagicOS, HyperOS) throw `SecurityException`.
  - Improved `normalizeShellFailure` and `buildFriendlyError` to extract specific root-cause error lines and added OEM hints for vivo/iQOO, HONOR, Samsung, Lenovo, Meizu, and ZTE.
- **ADB Session & Concurrency Hardening**:
  - Ordered `hideAdbForBanking` to write `development_settings_enabled 0` before `adb_enabled 0`, preventing `adbd` shutdown from aborting the setting update.
  - Used monotonic `System.nanoTime()` in `SafeAdbStreamOpener`, guarded `LocalAdbManager` pair/connect flows with a `Mutex`, added `stty columns 32768` in `PersistentAdbShellSession`, fixed `DeviceInspector` Nubia/vivo CN region detection, and reset `fixedPerfAppliedThisSession` on `power_fixed_perf` rollback.

### Changed
- Bumped `versionCode` to `6` and `versionName` to `"1.5.0"`.
- Polished 4-tab Compose UI: deduplicated built-in driver tweak cards, added `144Hz` refresh rate option, smart bloatware sorting, unified Disabled/Frozen/Restricted filter, 3-way `ThemeMode` (`System`/`Light`/`Dark`), persisted notification/ART preferences, preset-aware pending counts, and human-readable rollback values across all 11 snapshot types.
- Updated `README.md`, `README.vi.md`, `docs/ARCHITECTURE.md`, and `CHANGELOG.md`.

> **Upgrade Note:** Releases prior to `v1.5.0` on GitHub used ephemeral CI debug certificates. Uninstall `v1.4.0` or earlier once before installing `v1.5.0`; all `v1.5.0+` releases share the same persistent signing certificate for seamless in-app updates.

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
