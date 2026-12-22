# Architecture & Technical Reference

This document maps out the internal modules, safety invariants, test architecture, and extension points of **Xach & Go** (`vn.xachandgo.adb`) for contributors optimizing the app.

---

## 1. Design Principles

1. **Standalone Execution**: Zero dependency on Shizuku or a host PC once Wireless Debugging is paired.
2. **Lean Binary Budget**: Keep the Release APK well under **50 MB** using R8 Full Mode (`android.enableR8.fullMode=true`, `isMinifyEnabled = true`, `isShrinkResources = true`) and Android platform APIs (`HttpURLConnection`, `org.json`) instead of heavy networking/serialization libraries.
3. **Fail-Closed Safety**: When device eligibility, driver integrity, input syntax, or snapshot persistence cannot be verified, the action is blocked before touching ADB shell.
4. **Reversibility**: Mutating system commands record their prior value in `rollback_snapshots.json` first and remove the snapshot if execution fails.

---

## 2. Package & Module Layout

Source root: `app/src/main/java/vn/xachandgo/adb/`

### `adb/` — Standalone Wireless ADB Transport, Discovery & Pairing
- **`LocalAdbManager.kt`** (`AbsAdbConnectionManager` + `AdbShellGateway`):
  - Generates and stores a 2048-bit RSA keypair (`adb_private.pk8`) and a 10-year self-signed X.509 v3 certificate (`adb_cert.der` via `MinimalX509`) in app-private `filesDir`.
  - Pairs locally on `127.0.0.1` (`pairLocal(port, pairingCode)`) and connects directly or via mDNS auto-discovery (`autoConnect(context, 6000)`).
  - Executes shell commands over a persistent `shell:` stream with random per-command sentinel delimiters and abortable timeouts (`PersistentAdbShellSession`).
  - `AdbShellGateway` decouples `OptimizationEngine` and `MainViewModel` from real sockets so unit and Compose tests can run deterministically.
- **`PersistentAdbShellSession.kt`**:
  - Maintains a reusable `shell:` stream (`AdbShellStream`) across consecutive commands to eliminate per-command stream handshake latency, automatically resetting cleanly on stream close or error.
- **`WirelessAdbDiscovery.kt`**:
  - Passive NSD/mDNS discovery (`_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp`) filtering to local device addresses (`DiscoveredAdbState`), probing reachable connect ports, and supporting `refreshConnectDiscovery()` on stale-port reconnect failures in `LocalAdbManager.connectAutoDiscovered`.
- **`AdbSetupInspector.kt`**:
  - Reads `Settings.Global.DEVELOPMENT_SETTINGS_ENABLED` and `adb_wifi_enabled` without requiring ADB and generates OEM-tailored 1-line instructions (`AdbSetupReadiness`) for Xiaomi, Samsung, OPPO/realme/OnePlus, vivo/iQOO, and Generic Android.
- **`WirelessPairingBridge.kt` & `WirelessPairingNotificationService.kt`**:
  - Foreground notification service (`RemoteInput`) and validation bridge (`parseHostAndPort`, `parsePort`, `parseCode`, `parseNotificationReply`) allowing users to submit the 6-digit Wireless Debugging pairing code directly from the notification shade while viewing Developer Options.

### `core/` — Inspection, Driver Loading, Safety, Snapshots & Utilities
- **`DeviceInspector.kt`**:
  - Reads `Build.MANUFACTURER`, `Build.BRAND`, `Build.MODEL`, `Build.VERSION.SDK_INT`, `ro.product.first_api_level`, GMS package state (`com.google.android.gms`), and layout size (`smallestScreenWidthDp >= 600` for Tablet vs. Phone).
  - Enforces `isYear2020OrNewer` (`firstApiLevel >= 29 && sdkInt >= 29`).
  - `detectRegion()` inspects OEM system properties (`ro.miui.region`, `ro.oplus.regionmark`, `ro.vivo.product.overseas`, `ro.csc.countryiso_code` / `ro.csc.sales_code`, `ro.zui.version`, `ro.config.hw_optb`, `ro.build.nubia.rom.code`, etc.) to classify `RomRegion.CN`, `GLOBAL`, or `CARRIER`.
- **`GitHubDriverLoader.kt`** (`OemDriverRepository`):
  - Downloads `manifest.json` from `BuildConfig.DRIVER_BASE_URL` (configurable via UI or `-PXACHANDGO_DRIVER_BASE_URL=...`), matches a single OEM driver entry, fetches only that JSON file, verifies its SHA-256 digest (`verifySha256`), and caches both files in `filesDir/drivers/` for offline fallback.
  - Rejects unconfigured placeholder URLs and mismatched SHA-256 checksums fail-closed.
- **`PopularAppsCatalog.kt`**:
  - Curated catalog of common Vietnam & global apps (`MESSAGING_NOTIFY`, Vietnamese banking/wallet tokens, and `BACKGROUND_BATTERY_HOG` categories) plus `autoDetectNotificationPackages(...)` powering automatic device app discovery, friendly chip selectors, notification priority, and background restriction without raw package ID input.
- **`SmartJunkCatalog.kt`**:
  - Cross-OEM verified safe bloatware list (`VERIFIED_SAFE_BLOAT`), essential system/store guard (`ESSENTIAL_PROTECTED_PACKAGES` also enforced by `SafetyGate`), heuristic ad/telemetry package scanner (`scanInstalledJunk`), and background battery-hog detector (`scanBatteryHogs`).
- **`SafetyGate.kt`** (`ProtectedPackages`, `SafeActionType`, `SafetyDecision`):
  - Central validation gate invoked before every action in `OptimizationEngine` across all 17 `SafeActionType`s (`DEBLOAT_PACKAGE`, `FREEZE_SUSPEND`, `FIX_GMS_NOTIFICATION`, `FORCE_LOCALE_VI`, `PRIVATE_DNS`, `ANIMATION_SCALE`, `APPLY_DRIVER_TWEAK`, `ART_DEXOPT`, `BANKING_HIDE_ADB`, `TRIM_CACHES`, `REFRESH_RATE`, `DISPLAY_DENSITY`, `FIXED_PERFORMANCE_MODE`, `APP_STANDBY_BUCKET`, `DEVICE_CONFIG_DOZE`, `GRANT_RESTRICTED_SETTINGS`, `SYSTEM_SETTING_TWEAK`).
  - Enforces: ADB connected, `device.isYear2020OrNewer`, valid driver loaded (for debloat/freeze/locale force/driver tweaks/restrictive standby), GMS availability (for `FIX_GMS_NOTIFICATION`), `CORE_SYSTEM` and `driver.protectedPackages` exclusion, `Recommended`-only debloat tier, SDK floor checks (`SDK 30+` for fixed performance & Doze config; `SDK 33+` for restricted settings), and strict allowlists for package names, DNS hostnames, animation scales (`0.0..10.0`), refresh rates (`0`/`default` or `24.0..240.0`), font scales (`0.85..1.30`), display DPI (`reset` or `120..640`), standby buckets, Doze config keys (`0..3_600_000`), `ALLOWED_TWEAK_SETTINGS`, and rollback values (`SAFE_ROLLBACK_VAL_REGEX`).
- **`SnapshotManager.kt`**:
  - Thread-safe (`@Synchronized`) JSON persistence (`rollback_snapshots.json`) deduplicating by `(type, target)` and ordering newest-first.
  - Returns `false` if saving fails so callers abort the ADB mutation.
- **`ConfigProfileManager.kt`**:
  - Serializes and validates contextual app package lists (`SavedAppGroup`: `NOTIFY_KEEP_ALIVE` / `BATTERY_RESTRICT`) and shareable JSON configuration profiles (`ExportedConfigProfile`) through fail-closed `SafetyGate` checks.
- **`AppUpdateChecker.kt` & `DiagnosticReportBuilder.kt`**:
  - Checks GitHub Releases API (`Tiendat99/XachAndGo`) for newer APK versions, downloads & verifies SHA-256 checksums (`GitHubUpdateChecker`), validates package ID and signing certificate compatibility against the installed app (`inspectInstalledAndArchiveSigning`) before launching Android's installer, and builds sanitized device/log diagnostic reports plus pre-filled GitHub issue URLs.

### `features/` — Optimization Actions
- **`DeviceAuditScanner.kt`**:
  - Synthesizes `DeviceCapabilities` (real `dumpsys display` supported refresh rates, `ro.surface_flinger.supports_background_blur`, `ram_expand_size`, free storage), installed/disabled packages, `SmartJunkCatalog` findings, and OEM driver tweaks into a tailored `DeviceAuditReport` with bucketed, toggleable 1-tap `AuditRecommendation` items.
- **`OptimizationEngine.kt`**:
  - `queryPackageInventory()`: aggregates `pm list packages`, `-e` (enabled), `-d` (disabled), and `-3` (third-party).
  - `readDeviceDiagnostics()`, `inspectAppliedFeatures()`, and `probeUnrestrictedPackages()`: reads live battery, storage, RAM, Private DNS, supported display refresh rates (`dumpsys display`), GPU blur support, RAM Plus, captive portal, DPI, Doze config, background battery-hog appops states, and OEM driver tweak states.
  - `fixGmsNotifications()`: executes `dumpsys deviceidle whitelist +<pkg>` and `cmd appops set` (`RUN_ANY_IN_BACKGROUND`, `WAKE_LOCK`) in a single batch.
  - `disableBloatwareSafe()` / `suspendPackageSafe()`: saves snapshot -> executes `pm disable-user --user 0` (with fail-closed fallback to `pm uninstall -k --user 0` and `pm suspend --user 0` on OEM `SecurityException`) -> cleans up snapshot on shell failure.
  - `setPrivateDns()`, `setAnimationScale()`, `forceLocaleVi()`, `applyDriverTweak()`, `setRefreshRate()`, `setWindowBlursDisabled()`, `setRamExpandSize()`, `setCaptivePortalMode()`, `setDisplayDensity()`, `setFixedPerformanceMode()`, `setAppStandbyRestriction()`, `setAggressiveDoze()`: records pre-mutation values into snapshots before executing ADB changes.
  - `runArtDexopt()`, `trimAllAppCaches()`, `grantRestrictedSettings()`: executes `cmd package bg-dexopt-job`, `pm trim-caches`, and Android 13+ `ACCESS_RESTRICTED_SETTINGS`.
  - `hideAdbForBanking()`: sets `development_settings_enabled=0` then `adb_enabled=0`, and disconnects the local ADB session.
  - `rollback()`: reverses all 11 snapshot types (`package_disable`, `package_uninstall_user0`, `package_suspend`, `setting_global`, `setting_system`, `tweak_settings`, `setting_refresh_rate`, `wm_density`, `power_fixed_perf`, `app_standby`, `device_config_doze`).

### `ui/` & Root Activity
  - `MainViewModel.kt`, `MainUiState.kt`, `ui/vm/PresetStepBuilder.kt`, & `ui/vm/UiErrorFormatter.kt`: Holds `StateFlow<MainUiState>`, coordinates `DeviceInspector`, `OemDriverRepository`, `AdbShellGateway`, `SnapshotManager`, `OptimizationEngine`, `WirelessAdbDiscovery`, `WirelessPairingController`, and `AppUpdateRepository`. `PresetStepBuilder` is the single source of truth for preset pending counts and execution steps; `UiErrorFormatter` keeps raw stack/exception text strictly in `technicalDetails`.
- **`AppStrings.kt`**: Full bilingual Vietnamese (`VI`) and English (`EN`) string catalog (`LocalizedStrings`).
- **`ui/screens/`**: Modular Compose Material 3 screens across 4 destinations:
  - `HomeScreen.kt` (**Home** / *Tổng quan*) — shows only `ConnectionHeroCard` (plus pre-2020 lock banner or post-banking completion banner) while offline; reveals `OptimizationSummaryCard` + `SafeFinishBankingCard` once ADB is connected.
  - `TweaksScreen.kt` (**Tweaks** / *Tinh chỉnh*) — gated by `AdbRequiredGate` while offline; collapses custom DNS input behind a toggle and binds mutating controls to `canMutate`.
  - `AppsScreen.kt` (**Apps** / *Ứng dụng*) — gated by `AdbRequiredGate` while offline (avoiding un-scanned bloat lists) and binds app-group/row mutations to `canMutate`.
  - `SettingsRestoreScreen.kt` (**Settings** / *Cài đặt*) — keeps Language/Theme/Updates/Diagnostics/JSON Export usable offline while locking Rollback and JSON profile import/apply with concise ADB-required hints.
- **`ui/components/` & `ui/theme/`**: Minimalist Material 3 components (`AppComponents.kt`: `AdbRequiredGate`, `MinimalSegmentedControl`, `MinimalScoreRing`, `MinimalSearchBar`, `GroupedSurface`, `GroupedRow`, `AppAvatar`, `BrandStateBadge`), vector icons (`AppIcons.kt`, including `LockClosed`), friendly smartphone-check brand/launcher drawables (`ic_app_brand.xml`, `ic_stat_app.xml`, `ic_launcher_*`), and Light/Dark/System green theme (`AppTheme.kt`).
- **`MainActivity.kt`**: Single-activity entry point (`XachAndGoApp`) with adaptive navigation (`NavigationBar` on Phone, `NavigationRail` on Tablet), guarded top-bar quick reconnect, notification permission handling, About Phone / Developer Options / Autostart shortcuts, and APK update/report sharing helpers.

---

## 3. Build, Signing & Packaging Configuration

- **SDK & Tooling** (`build.gradle.kts`, `app/build.gradle.kts`, `gradle.properties`):
  - AGP `8.7.2`, Kotlin `2.0.21`, Gradle `8.9`, JDK `17`
  - `compileSdk = 35`, `minSdk = 29`, `targetSdk = 35`
  - `applicationId = "vn.xachandgo.adb"` (`versionCode = 12`, `versionName = "3.0.0"`, output `XachAndGo.apk`)
- **Signing Resolution** (`app/build.gradle.kts`):
  1. `keystore.properties` (gitignored; template at `keystore.properties.example`)
  2. Environment variables (`XACHANDGO_KEYSTORE_*`)
  3. Local test keystore (`keystore/local-release-test.jks`, generated by `scripts/setup-android-env.ps1`)
  4. Fallback debug signing for non-release CI verification builds (`android-ci.yml`) when none of the above exist
  - Custom release keystores (`keystore.properties` or `XACHANDGO_KEYSTORE_PATH`) validate credentials fail-closed in Gradle, and `.github/workflows/release-apk.yml` enforces all 4 `XACHANDGO_KEYSTORE_*` secrets + `apksigner` certificate checks on `v*` tag releases.

---

## 4. Test Suite Map

Unit, Robolectric, and Compose UI tests live under `app/src/test/java/vn/xachandgo/adb/`:

| Test Class | Coverage |
|---|---|
| `LocalAdbCertificateTest` | RSA-2048 X.509 v3 self-signed cert validity and `parseWrappedOutput` exit code parsing |
| `LocalAdbProtocolAndStreamTest` | `PersistentAdbShellSession` stream reuse, reset on close, and command echo filtering |
| `WirelessAdbDiscoveryTest` | mDNS `_adb-tls-*` endpoint filtering, local IPv6 zone stripping, and reachability probing |
| `AdbSetupInspectorTest` | Pre-ADB `Settings.Global` Developer Options & Wireless ADB inspection plus OEM-tailored 1-line hints |
| `FloatingPairingTest` | `WirelessPairingBridge` host/port/code parsing, notification reply validation, and flow |
| `DeviceInspectorTest` | Phone/Tablet dp detection, OEM `detectRegion` props, `firstApiLevel` 2020 boundary |
| `GitHubDriverLoaderTest` | Single-driver fetch, SHA-256 verification, tamper rejection, offline cache fallback |
| `SafetyGateTest` | Disconnected/pre-2020 locks, `CORE_SYSTEM`/protected blocks, tier locks, tweak & injection allowlists |
| `SmartJunkCatalogTest` | Cross-OEM bloatware, ad/telemetry heuristics, battery-hog detection, and essential system protection |
| `SnapshotManagerTest` | Deduplication, newest-first ordering, fail-closed write failure behavior |
| `ConfigProfileManagerTest` | Contextual app group JSON codec and fail-closed configuration profile export/import |
| `DriverCatalogValidationTest` | Live validation of all `drivers/*.json` against `manifest.json`, SHA-256 & `SafetyGate` rules |
| `PopularAppsCatalogTest` | Curated app catalog lookup, display names, and installed messaging app filtering |
| `AppUpdateCheckerTest` | GitHub Releases version comparison, APK download, and SHA-256 verification |
| `DiagnosticReportBuilderTest` | Report sanitization, device/log formatting, and GitHub issue URL generation |
| `OptimizationEngineTest` | Snapshot-before-mutate, failure cleanup, `SecurityException` normalization, tweaks, and all 11 rollback types |
| `DeviceAuditScannerTest` | Hardware refresh-rate parsing (`dumpsys display`), ROM capability filtering, and tailored `DeviceAuditReport` synthesis |
| `AppStringsTest` | Bilingual VI/EN string parity and non-empty localized resource validation |
| `MainViewModelTest` | State updates across pairing, smart device audit, presets, tweaks, apps/battery-hog management, banking toggle, and rollback |
| `XachAndGoUiTest` | Compose UI tests (`NavigationBar` vs `NavigationRail`, offline ADB gating across tabs, pre-2020 locks, presets, CN vs Global locale lock) |
| `LauncherIconAndResourcesTest` | Adaptive launcher icon, XML backup/extraction rules, and manifest resource integrity |

On-device instrumented smoke checks live in `app/src/androidTest/java/vn/xachandgo/adb/DeviceAndAppSmokeTest.kt`.
