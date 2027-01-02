# Changelog

All notable changes to **Xach & Go** (`vn.xachandgo.adb`) are documented in this file.

## [3.1.1] - 2027-01-02

### Security, ADB & Updater Hardening
- Enforced fail-closed APK signature verification on temporary download files before publishing to `FileProvider` cache, rejected blank archive package names, and pinned `owner/repo` on GitHub download hosts (`AppUpdateChecker`).
- Enforced `isDefaultPinnedRepoUrl()`, rejected `manifest.json` filename collisions, and added copy+delete fallback in `GitHubDriverLoader`.
- Validated local hosts in `pairLocal`/`connectWithCandidates`, preserved encrypted ADB keys across transient KeyStore errors (regenerating only on permanent key loss including `AEADBadTagException`), and separated `SocketTimeoutException` from silent reconnect (`LocalAdbManager`).
- Added cancellation stream-abort hooks with a bounded `abortExecutor` (`PersistentAdbShellSession`), API 34+ `hostAddresses` with legacy fallback (`WirelessAdbDiscovery`), contention-safe status updates (`WirelessPairingBridge`), sanitized notification errors (`WirelessPairingNotificationService`), and stricter `localhost`/`githubRepo` redaction (`DiagnosticReportBuilder`).

### Engine, ViewModel & Reliability Fixes
- Batched `settings list global/secure/system` reads with `settings get` fallback, checked all 4 Doze keys and `dumpsys power` for `FIXED_PERFORMANCE`, fixed banking/refresh-rate verification, and hoisted hot-path regexes (`DiagnosticsEngine`, `EngineShellHelpers`, `DeviceAuditScanner`).
- Batched `fixGmsNotifications()`, fixed partial `queryPackageInventory()` failures (`enabled = all - disabled`), eliminated `probeUnrestrictedPackages()` false positives, gated Fallback 2 (`pm suspend`), and restored standby/Doze snapshots on toggle-off (`PackageEngine`, `SystemSettingsEngine`, `RollbackEngine`).
- Fixed `setRefreshRate("0","120")`, `wm density` read checks, `hideAdbForBanking()` disconnect/rollback handling, fail-closed tweak snapshots while preserving real ADB errors (`normalizeShellFailure` promotes buried exception lines past `Error:` and stack frames).
- Hardened `MainViewModel` and `ui/vm/*` controllers: `try/finally` around `isBusy`/`isDriverLoading`/`operationProgress`, `operationMutex.withLock` with synchronous `AtomicBoolean` double-tap guard (`launchExclusiveUserOperation`), `selectedNotifPackages + extraPackages` merge, verified success banners, `AtomicLong` update generation, `CancellationException` rethrow, `collectAsStateWithLifecycle()`, and `LaunchedEffect(isDark)` for `enableEdgeToEdge`.

### UI, Accessibility, i18n & CI
- Fixed dark-mode WCAG contrast (`primary/onPrimary`, `error/onError`, avatar palette), added confirmation dialog for bulk recommended debloat, preserved drafts with `rememberSaveable` (keeping `pairCodeInput` in `remember`), enforced `48.dp` min touch targets, improved TalkBack `stateDescription`/`liveRegion` and icon semantics, added `drawWithCache` `ChevronIcon`, switched to `Locale.ROOT`, and fixed English plural grammar and localized labels.
- Synced `CORE_SYSTEM_PACKAGES` and strict numeric checks in `scripts/validate_drivers.py`; hardened CI workflows (`permissions:`, `concurrency:`, `lintGithubRelease`, `-PXACHANDGO_STRICT_SIGNING=true`, and `assembleFdroidRelease` on tags); stabilized `MainViewModelTest`, `OptimizationEngineTest`, and `AppUpdateCheckerTest`.

### Release Metadata
- Bumped `versionCode = 15`, `versionName = "3.1.1"` (same `v3.1.0+` RSA-4096 signing certificate for seamless in-place updates).

## [3.1.0] - 2027-01-02

### Breaking Change — Signing Key Rotation
- **New Permanent Release Key (`RSA-4096`, `PKCS12`, valid until 2054-05-20)**: Rotated signing key after the legacy keystore was lost.
  - **New Signing Certificate SHA-256**: `93f7ccc922b14e5ec180ab67240ae9e18aeb6d2aeff5728c3b8ac7ae49267422`
  - **Previous Certificate SHA-256 (`v2.0.0–v3.0.1`)**: `073dbf5580b99e1d0a124f641157c2c1517c8b285c97be6bbd98d4b5c555ffb9`
  - **Action required for existing users**: Android blocks in-place upgrades across different signing certificates. Uninstall `v2.0.0–v3.0.1` once (after restoring any tweaks you want to revert), then install `v3.1.0`. All `v3.1.0+` releases share the new certificate for seamless in-app and Obtainium/IzzyOnDroid updates.

### CI/CD & Documentation Cleanup
- Migrated GitHub Actions signing strictly to `XACHANDGO_KEYSTORE_*` / `XACHANDGO_KEY_*` and removed legacy `DROIDTUNE_KEYSTORE_*` fallbacks from `.github/workflows/release-apk.yml` (`T-20` / `S-07`).
- Updated `README.md`, `README.vi.md`, `docs/DISTRIBUTION.md`, `PLAN.md`, and `fastlane/metadata/android/{en-US,vi}/changelogs/14.txt` with the new certificate fingerprint and upgrade instructions.
- Bumped `versionCode = 14`, `versionName = "3.1.0"`.

## [3.0.1] - 2026-12-30

### Security, Reliability & Bug Fixes (P0 / P1)
- **Fixed `FileProvider` Sharing (`T-01`)**: Aligned `MainActivity` share paths to `profiles/` and `logs/` matching `res/xml/file_paths.xml`.
- **Fixed mDNS Resolve Deadlock (`T-02`)**: Replaced `AtomicBoolean` with generation-safe resolve tokens (`resolveTokenSeq` / `activeResolveToken`) in `WirelessAdbDiscovery`.
- **Fixed Sequential `hideAdbForBanking` (`T-03`)**: Disabled `development_settings_enabled`, `adb_enabled`, and `adb_wifi_enabled` sequentially instead of one failing batch; softened Banking/VNeID copy and added read-only `SecurityPreflightInspector` (0 new permissions).
- **Enforced Driver Integrity & Keystore Encryption (`T-04`, `T-13`)**: Removed unverified cache filename fallback in `GitHubDriverLoader`, added atomic `.tmp` + `fsync` writes and multi-encoded path-traversal checks, scoped JitPack to `MuntashirAkon` groups, and migrated `adb_private.pk8` to Keystore AES-256-GCM (`adb_private.pk8.enc`) excluded from cloud backup.
- **Off-Thread SAF I/O & Safe Defaults (`T-05`, `T-06`, `T-11`, `T-12`, `T-14`)**: Moved SAF import/export to `Dispatchers.IO` with a 256 KB cap and debounced JSON validation; downgraded Print Spooler, Digital Wellbeing, Google Meet, Live Wallpaper, and Dreams from `Recommended` to `Advanced`; fixed Huawei/Meizu/`XAA` detection and expanded VN bank/wallet/keyboard protection (14 banks/wallets + Laban Key + SwiftKey); made Private DNS opt-in in both Smart Audit and `applyPreset`; expanded `DiagnosticReportBuilder` redaction (IPv6, public IPv4, pairing codes, and 27 sensitive app IDs).
- **Updater & Drivers (`T-09`, `T-10`)**: Prioritized static `raw.githubusercontent.com/.../main/latest.json` with `api.github.com` fallback, added `release-assets.githubusercontent.com` host support, `longVersionCode` downgrade protection, `hasMultipleSigners()` check, `drivers/_common.json` + `scripts/validate_drivers.py`, and `scripts/generate_latest_json.py`.

### FOSS & Sideload Readiness (`Obtainium → IzzyOnDroid → F-Droid`)
- **Product Flavors (`github` vs `fdroid`)**: Added `fdroid` flavor stripping `REQUEST_INSTALL_PACKAGES` and disabling in-app self-update while keeping `github` default for GitHub Releases / Obtainium / IzzyOnDroid.
- **Minimal Permissions**: Stripped 3 legacy implied permissions (`WRITE_EXTERNAL_STORAGE`, `READ_PHONE_STATE`, `READ_EXTERNAL_STORAGE`) from `libadb-android:3.1.1` across both flavors, enforced by `aapt2` in CI.
- **Disabled Google `DEPENDENCY_INFO_BLOCK`**: Set `dependenciesInfo { includeInApk = false; includeInBundle = false }` in `app/build.gradle.kts`.
- **Store Metadata & Privacy**: Added bilingual `fastlane/metadata/android/{en-US,vi}/` (with 512×512 launcher icons), `PRIVACY.md` (linked inside Settings), `docs/obtainium-config.json`, `docs/DISTRIBUTION.md`, and Android 13+ `locales_config.xml` with `notification_pairing_*` XML strings.

### Architecture & CI/CD
- Decomposed `MainViewModel.kt` (`3,204 → 922` lines), `OptimizationEngine.kt` (`1,671 → 215` lines), `OptimizationRunner.kt` (`1,376 → 370` lines), and `AppComponents.kt` (`1,481 → 299` lines) with 100% public API and `testTag` parity.
- Fixed KVM hardware acceleration race (`udevadm settle`) in `emulator-test.yml` (`7/7` instrumented tests passing on Android 14 API 34), added Robolectric SDK caching in `android-ci.yml` and `release-apk.yml`, replaced deprecated `applicationVariants.all` with `base { archivesName.set("XachAndGo") }`, and kept legacy `DROIDTUNE_KEYSTORE_*` fallback until `XACHANDGO_KEYSTORE_*` secrets are configured.

## [3.0.0] - 2026-12-22

### Security & Reliability
- **ADB Transport Hardening**: Fixed uninterruptible ping/read deadlock via abortable stream timeout (`PersistentAdbShellSession` + `LocalAdbManager`), added `connectionGeneration` / `stateLock` race guards, `SafeAdbStreamOpener` cleanup on `InterruptedException` + best-effort `A_CLSE`, lazy atomic RSA-2048 keygen off the Main thread, strict `isIdempotentReadCommand` & `isStandaloneAdbDisableCommand` checks, `SSLHandshakeException` mapping, reference-counted mDNS `acquire`/`release` + `MulticastLock` + off-thread TCP probing, `START_NOT_STICKY` FGS lifecycle stopping cleanly on success, and `xach_and_go_adb_prefs.xml` device-transfer exclusion.
- **Core Integrity & Protection**: Added path-traversal protection (`GitHubDriverLoader`, `AppUpdateChecker`), fail-closed HTTPS + GitHub host allowlists + SHA-256 / signing cert checks, SemVer 2.0.0 pre-release comparison, atomic `SnapshotManager` writes with corrupt-file quarantine and baseline preservation, expanded `ProtectedPackages.ESSENTIAL_PROTECTED` covering critical Android system components plus Vietnamese banking/wallet apps (`ConfigProfileManager` & `SafetyGate` unified without circular dependencies), hardened `DiagnosticReportBuilder` redaction (IPs, mDNS serials, spaced/hyphenated codes, `<= 7500` URL cap), `Locale.ROOT`/`Locale.US` safety across Turkish/international locales, and `scanBatteryHogs` tri-state `null` vs `emptySet()`.
- **Optimization Engine & Rollback**: Eliminated shell interpolation risks in `rollback()` (`private_dns`, `animation_scale`, `setting_system`, `setting_refresh_rate`), switched `fixGmsNotifications` / Doze rollback to independent per-item execution, checked `ShellResult.isSuccess` with POSIX `df -Pk /data` & strict locale regex, disabled `adb_wifi_enabled` in `hideAdbForBanking()`, added coroutine timeout on `bg-dexopt-job`, enforced `--user 0` on package rollback, returned `null` instead of assuming `120Hz` when display rates are unknown, and made `probeUnrestrictedPackages()` fail closed with batch chunking.

### UX/UI Minimalism & Accessibility
- **WCAG AA Contrast & System Integration**: Fixed Dark Mode contrast across `OperationProgressBanner`, `ErrorAlertBanner`, `MinimalToggleSwitch`, and `BrandStateBadge`; darkened Light Mode `primary` (`#106A37`); synced `enableEdgeToEdge` bar icons with in-app `themeMode`; removed duplicate `XachAndGoTheme` / progress hairlines; added `SaveableStateProvider` tab persistence, `rememberSaveable` drafts, `VerticalDivider` on Rail, `24.dp` nav icons, TalkBack semantics (`MinimalSegmentedControl`, `MinimalScoreRing`, `AppAvatar`, `MinimalSearchBar`), and safe SAF/FGS/APK-installer feedback with off-thread share file writes.
- **Refined Screens (`Home`, `Tweaks`, `Apps`, `SettingsRestore`)**: Unified `ExpandableSectionCard`, preserved `pairPortInput` across mDNS updates, collapsed applied audit items under `"Done (N)"`, fixed `0x` vs `0.5x` animation & `APPLIED`-gated refresh-rate highlights, converted 2-state tweaks to clean toggle rows, added preview confirmation dialog before bulk battery-hog restriction, fixed `AppsScreen` `remember` keys / filter-before-sort / `Show all` junk toggle / accessible contextual groups with `FlowRow` & delete confirmation, enabled offline JSON profile import (gating only device apply), added scrollable log terminal, softened technical jargon, and extracted `PresetStepBuilder` + `UiErrorFormatter` as single sources of truth.

### Repository & Release Cleanup
- Standardized `versionCode = 12`, `versionName = "3.0.0"`, output APK `XachAndGo.apk`, and full migration from legacy `DROIDTUNE_*` env/secret names to `XACHANDGO_*` across Gradle, scripts, CI/CD, and docs.
- Purged verified dead code across `AppTheme`, `AppIcons`, `AppComponents`, `AppStrings`, `MainUiState`, `MainViewModel`, `OptimizationEngine`, `DeviceAuditScanner`, `SmartJunkCatalog`, and `WirelessAdbDiscovery`, removed `PLAN.md` from `main`, and synchronized bilingual documentation.

## [2.4.0] - 2026-12-20

### Added
- **Strict ADB Connection Gate (`AdbRequiredGate` & `AppIcons.LockClosed`)**:
  - Added a minimal centered `AdbRequiredGate` card with a quick `Go to Connect` / `Về trang Kết nối` action replacing full offline screens in `TweaksScreen` and `AppsScreen`.
  - Added `enabled` support to `MinimalSegmentedControl` and bilingual VI/EN strings for offline gating, rollback/profile hints, and collapsible custom DNS controls.

### Changed
- **Ultra-Minimalist Offline Experience Across All Tabs**:
  - `HomeScreen` now displays **only** `ConnectionHeroCard` (plus the pre-2020 safety banner if applicable, centered at `max 560dp` on tablets) when offline; hides `OptimizationSummaryCard` (`0%` un-scanned score ring) and `SafeFinishBankingCard` until connected. After closing ADB for banking (`bankingApplied = true`), shows only the completion banner and reconnect card.
  - Removed duplicate `Tweaks` / `Apps` quick-jump pills from connected `OptimizationSummaryCard` and locked the preset selector when busy or pre-2020.
  - `TweaksScreen` now hides search/filter bars and cards when offline, collapses custom Private DNS input behind a compact toggle (`DNS tùy chỉnh...`), and gates DNS/notification chip & text inputs with `canMutate`.
  - `AppsScreen` no longer renders un-scanned OEM driver bloat lists offline; when connected, locks contextual app group inputs, chips, apply/delete/save buttons, and row expansion with `canMutate`.
  - `SettingsRestoreScreen` keeps Language, Theme, Device Info, Update Check, Diagnostics, and JSON Export usable offline while showing concise ADB-required hints and locking JSON profile import/apply when offline.
  - TopBar `adb_status_pill` now only invokes quick reconnect when `isYear2020OrNewer && !isBusy && (hasPairedPreviously || discoveredConnectPort != null)`; otherwise navigates directly to `HOME`.
  - Bumped `versionCode` to `11` and `versionName` to `"2.4.0"`.

### Fixed
- Added defense-in-depth guards in `MainViewModel` blocking `pairWirelessAdb()` / `connectWirelessAdb()` on pre-2020 devices and preventing offline mutations in `toggleNotifPackage`, `setCustomNotifInput`, `toggleIncludeArtInOneTap`, `toggleRecommendationSelection`, `setPreset`, `applyAppGroup` (including `NOTIFY_KEEP_ALIVE`), and `importAndApplyProfile(..., applyToDevice = true)`.
- Updated `DeviceAndAppSmokeTest`, `AppStringsTest`, and added offline ADB-gating coverage in `XachAndGoUiTest` (135 unit/Compose tests passing).

## [2.3.0] - 2026-12-15

### Changed
- **Minimalist UX/UI Overhaul & Code Consolidation**:
  - Replaced legacy `KitKat*` UI files (`KitKatTheme`, `KitKatIcons`, `KitKatComponents`, `Theme.DroidTuneVN`, `DroidTuneApp`) with clean semantic modules (`AppTheme`, `AppIcons`, `AppComponents`, `Theme.XachAndGo`, `XachAndGoApp`).
  - Simplified `HomeScreen` (single contextual connection hero card, single Developer Options/About Phone shortcut, unified Smart Audit accordion with preset alignment, strictly one progress indicator at a time).
  - Simplified `AppsScreen` (compact 1-line rows revealing secondary actions on tap, unified `apps_list` tag, removed arbitrary 120-app cap) and `SettingsRestoreScreen` (clean 1-row expandable JSON profile card, stacked rollback values, collapsed Advanced Diagnostics).
  - Updated `TweaksScreen` to reuse `DeviceAuditScanner.BUILTIN_COVERED_TWEAK_IDS`, hide `NOTIFICATIONS` filter when not needed, and support OEM autostart settings fallback via `openComponentOrBatterySettingsSafely`.
  - Refactored `MainViewModel` with shared batch-step and state-sync helpers and derived `MainUiState.logs` dynamically from `logEntries`.

### Fixed
- Fixed `OptimizationEngine.probeUnrestrictedPackages` false positives by evaluating standby buckets and appops fields independently instead of substring-matching `"ignore"` across package names.
- Eliminated duplicate ADB reads inside `OptimizationEngine.readDeviceDiagnostics` by passing already-probed `AppliedSystemInspection`.
- Localized `WirelessPairingNotificationService` notification channels for Vietnamese & English and updated `MinimalX509` CN to `"XachAndGo"`.
- Fixed `TweaksScreen` refresh-rate card visibility when `supportedRefreshRatesHz` has not been populated yet.

## [2.2.0] - 2026-12-06

### Added
- **Smart Auto-Detection & Hardware-Aware Audit Engine**:
  - Added `SmartJunkCatalog` with cross-OEM `VERIFIED_SAFE_BLOAT`, heuristic ad/telemetry detection (`scanInstalledJunk`), background battery-hog scanning (`scanBatteryHogs`), and hard-enforced `ESSENTIAL_PROTECTED_PACKAGES` protection in `SafetyGate`.
  - Added `DeviceAuditScanner` and `OptimizationEngine` capability probing (`dumpsys display` supported refresh rates, `ro.surface_flinger.supports_background_blur`, `ram_expand_size`, storage headroom, and background appops states) to synthesize personalized `DeviceAuditReport` recommendations tailored to the actual device.
  - Expanded `PopularAppsCatalog` with major Vietnamese banking/wallet packages and expanded safe `Recommended` bloatware coverage across 7 OEM drivers (`samsung_global`, `samsung_kr_us`, `xiaomi_cn`, `xiaomi_global`, `oppo_cn`, `oppo_global`, `generic_global`).
  - Added `SmartJunkCatalogTest`, `DeviceAuditScannerTest`, `AdbSetupInspectorTest`, and `MainViewModel` smart-audit tests (21 JVM/Robolectric/Compose test suites total).
- **10/10 Wireless ADB Readiness & Auto-Apply Flow**:
  - Added `AdbSetupInspector` to read local Developer Options and Wireless Debugging state without ADB and show OEM-accurate 1-line instructions + direct About Phone / Developer Options shortcuts.
  - Added `refreshConnectDiscovery()` in `WirelessAdbDiscovery` + stale-port reconnect retry in `LocalAdbManager` alongside silent foreground reconnect on `ON_RESUME`.
  - Added recommendation selection toggles (`toggleRecommendationSelection`), hardware-aware 1-tap bundle apply (`applyAuditRecommendations`), and bulk battery-hog restriction (`restrictAllBatteryHogs`).

### Changed
- **Complete Minimalist Material 3 Redesign & Friendly App Icon**:
  - Replaced the previous hand-with-robot launcher icon with a minimalist rounded smartphone + emerald checkmark & 4-point sparkle design across adaptive foreground, gradient background, monochrome Material You, notification status (`ic_stat_app`), and header brand badge (`ic_app_brand`).
  - Upgraded `KitKatTheme`, `KitKatComponents` (`MinimalSegmentedControl`, `MinimalScoreRing`, simplified `KitKatBrandStateBadge`), `AppStrings`, and all 4 screens (`HomeScreen`, `TweaksScreen`, `AppsScreen`, `SettingsRestoreScreen`) for calm minimalist spacing, clear plain-language copy, and effortless 1-tap workflows.
  - Bumped `versionCode` to `9` and `versionName` to `"2.2.0"`.

## [2.1.0] - 2026-12-03

### Added
- **Auto-Detection & Re-Optimization for Notification Delay Fix**:
  - Added `PopularAppsCatalog.autoDetectNotificationPackages(...)` to automatically scan installed enabled apps (catalog messaging/work/wallet apps plus third-party messaging heuristics) whenever Wireless ADB syncs `pm list packages`.
  - `MainViewModel` syncs newly discovered messaging apps into `selectedNotifPackages` (respecting user-toggled exclusions), verifies `dumpsys deviceidle whitelist` coverage for every detected app, and automatically re-runs Notification Delay Fix during 1-tap optimize or direct re-optimize whenever newly installed alert apps are missing from the whitelist.

### Changed
- **Launcher Icon & Unified Gmail-Density UI Alignment**:
  - Refined the adaptive launcher, Material You monochrome, and header brand hand + Android robot icon geometry with plump rounded 5-finger contours, diagonal green gradient (`#34A853` -> `#1E8E3E` -> `#137333`) with no outer ring, and larger mint palm medallion cradling a friendly Android head strictly within the `33dp` safe zone.
  - Polished the top bar (`#F6F8F7` light / `#101412` dark canvas matching the background without dividers), Home hero + unified Step 1/Step 2 surface + compact Step 3 card, Tweaks unified `GmailGroupedRow` + `GmailToggleSwitch` list + inline `60 / 90 / 120 / 144Hz` pills, and Apps inbox-density grouped rows + mint pill quick banners.
  - Bumped `versionCode` to `8` and `versionName` to `"2.1.0"`.

## [2.0.0] - 2026-12-03

### Added
- **Calm Green Material 3 UI (Gmail-Inspired Layout)**:
  - Redesigned the palette to calm neutral surfaces (`#F6F8F7` light / `#101412` dark) with restrained Android Green accents (`#1E8E3E` / `#81C995`) and soft tonal containers (`#E6F4EA` / `#1B3B24`).
  - Added Gmail-style pill search bars (`GmailSearchBar`), hairline-separated grouped list surfaces (`GmailGroupedSurface`), and circular letter avatars (`GmailAppAvatar`) across `TweaksScreen` and `AppsScreen`.
- **New Green Hand + Android Robot Adaptive Icon**:
  - Updated launcher foreground, background gradient (`#34A853` -> `#1E8E3E` -> `#137333`), Material You monochrome, notification status, and header brand icons to feature a friendly 5-finger hand cradling an Android robot head emblem.
- **Contextual App Lists & Quick Batch Restore**:
  - Added `SavedAppGroup` (`NOTIFY_KEEP_ALIVE` & `BATTERY_RESTRICT`) persisted in `SharedPreferences` with quick-save & 1-tap apply in `AppsScreen` and `TweaksScreen`.
  - Added 1-tap **Quick Restore All** (`restoreAllManagedApps`) in `AppsScreen`'s unified `Disabled / Frozen` tab.
- **JSON Configuration Profile Export / Import (`ConfigProfileManager`)**:
  - Export, copy, save (`.json` via SAF), share (`FileProvider`), preview, and import validated JSON configuration profiles across devices on the same ROM, enforced fail-closed through `SafetyGate`.
  - Added `ConfigProfileManagerTest` (18 JVM/Robolectric/Compose test suites total).

### Changed
- **Package ID Migration (`vn.droidtune.adb` -> `vn.xachandgo.adb`)**:
  - Migrated `namespace`, `applicationId`, Kotlin source/test trees, notification intent actions, and verification scripts to `vn.xachandgo.adb`.
  - Bumped `versionCode` to `7` and `versionName` to `"2.0.0"`.
- **Stability & State Sync Refinements**:
  - Improved `OptimizationEngine.extractBestErrorLine` / `normalizeShellFailure` to skip blank `Error:` prefixes and stack frames so real `SecurityException` / `Failure [` causes appear first.
  - Added `targetPhaseOnSuccess` to `MainViewModel.runFeatureAction` so resetting features to default clears `APPLIED` badges accurately, plus `operationMutex.isLocked` / `isBusy` guards on `ON_RESUME` `syncConnectionState()` and concurrent mutations.

> **Upgrade Note (v1.x -> v2.0.0):** Because `v2.0.0` switches the Android package ID from `vn.droidtune.adb` to `vn.xachandgo.adb`, Android treats it as a new app ID. If you have `v1.x` installed, restore any tweaks you wish to revert, install `XachAndGo.apk` (`v2.0.0`), and uninstall the legacy `vn.droidtune.adb` build once. All `v2.0.0+` releases share both `vn.xachandgo.adb` and the permanent release signing key for seamless in-app updates.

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
