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
  - Generates and stores a 2048-bit RSA keypair wrapped at rest with Android Keystore AES-256-GCM (`adb_private.pk8.enc`, `[1B version=1][12B IV][ciphertext+tag]`, alias `xachandgo_adb_key_wrap`; legacy plaintext `adb_private.pk8` is migrated atomically and deleted, and both are excluded in `res/xml/data_extraction_rules.xml`) plus a 10-year self-signed X.509 v3 certificate (`adb_cert.der` via `MinimalX509`) in app-private `filesDir`. Falls back to plaintext only when `AndroidKeyStore` is unavailable (JVM/Robolectric).
  - Pairs locally on `127.0.0.1` (`pairLocal(port, pairingCode)`) and connects directly or via mDNS auto-discovery (`autoConnect(context, 6000)`).
  - Executes shell commands over a persistent `shell:` stream with random per-command sentinel delimiters and abortable timeouts (`PersistentAdbShellSession`).
  - `AdbShellGateway` decouples `OptimizationEngine` and `MainViewModel` from real sockets so unit and Compose tests can run deterministically.
- **`PersistentAdbShellSession.kt`**:
  - Maintains a reusable `shell:` stream (`AdbShellStream`) across consecutive commands to eliminate per-command stream handshake latency, automatically resetting cleanly on stream close or error.
  - Uses a shared bounded daemon `ThreadPoolExecutor` (`xg-adb-abort-*`, max 4 threads, `allowCoreThreadTimeOut(true)`) for timeout aborts instead of spawning an unbounded thread per timeout.
- **`WirelessAdbDiscovery.kt`**:
  - Passive NSD/mDNS discovery (`_adb-tls-pairing._tcp` and `_adb-tls-connect._tcp`) filtering to local device addresses (`DiscoveredAdbState`), probing reachable connect ports, using monotonic resolve tokens (`activeResolveToken`) so stale callbacks after stop/refresh cannot clobber newer resolves, and supporting `refreshConnectDiscovery()` on stale-port reconnect failures in `LocalAdbManager.connectAutoDiscovered`.
- **`AdbSetupInspector.kt`**:
  - Reads `Settings.Global.DEVELOPMENT_SETTINGS_ENABLED` and `adb_wifi_enabled` without requiring ADB and generates OEM-tailored 1-line instructions (`AdbSetupReadiness`) for Xiaomi, Samsung, OPPO/realme/OnePlus, vivo/iQOO, and Generic Android.
- **`WirelessPairingBridge.kt` & `WirelessPairingNotificationService.kt`**:
  - Foreground notification service (`RemoteInput`, guarded with API 33+ `POST_NOTIFICATIONS` permission check) and validation bridge (`parseHostAndPort`, `parsePort`, `parseCode`, `parseNotificationReply`) allowing users to submit the 6-digit Wireless Debugging pairing code directly from the notification shade while viewing Developer Options.

### `core/` — Inspection, Driver Loading, Safety, Snapshots & Utilities
- **`DeviceInspector.kt`**:
  - Reads `Build.MANUFACTURER`, `Build.BRAND`, `Build.MODEL`, `Build.VERSION.SDK_INT`, `ro.product.first_api_level`, GMS package state (`com.google.android.gms`), and layout size (`smallestScreenWidthDp >= 600` for Tablet vs. Phone).
  - Enforces `isYear2020OrNewer` (`firstApiLevel >= 29 && sdkInt >= 29`).
  - `detectRegion()` inspects OEM system properties (`ro.miui.region`, `ro.oplus.regionmark`, `ro.vivo.product.overseas`, `ro.csc.countryiso_code` / `ro.csc.sales_code`, `ro.zui.version`, `ro.config.hw_optb`, `ro.meizu.region`, `ro.build.nubia.rom.code`, etc.) to classify `RomRegion.CN`, `GLOBAL`, or `CARRIER` (with US unlocked `XAA` kept out of `CARRIER`).
- **`SecurityPreflightInspector.kt`**:
  - Read-only Banking / VNeID pre-flight inspector (`inspect(context)` -> `SecurityPreflightReport`) requiring zero extra permissions. Reports live status for Developer Options, USB ADB, Wireless ADB (when API 30+ and readable), active VPN transport (`ConnectivityManager`), and enabled Accessibility service package names. Mock location, bootloader lock, and root status are explicitly surfaced as manual checks.
- **`GitHubDriverLoader.kt`** (`OemDriverRepository`):
  - Downloads `manifest.json` from `BuildConfig.DRIVER_BASE_URL` (configurable via UI or `-PXACHANDGO_DRIVER_BASE_URL=...`), matches a single OEM driver entry, fetches only that JSON file, verifies its SHA-256 digest (`verifySha256`), and writes atomically (`<name>.<nanoTime>.tmp` + `fsync` + `renameTo`) to `filesDir/drivers/`.
  - Offline fallback fails closed unless cached `manifest.json` matches the cached driver's SHA-256 digest. Enforces `hasPathTraversal` (including percent-encoded traversal) and `isDefaultPinnedRepoUrl`.
  - Shared base tweaks live in `drivers/_common.json` (single source of truth for 6 cross-OEM tweaks); `scripts/validate_drivers.py --sync` propagates them into all 15 self-contained driver JSONs and updates SHA-256 checksums, while check mode rejects drift.
- **`PopularAppsCatalog.kt`**:
  - Curated catalog of common Vietnam & global apps (`MESSAGING_NOTIFY`, Vietnamese banking/e-wallet apps, and `BACKGROUND_BATTERY_HOG` categories) plus `autoDetectNotificationPackages(...)` powering automatic device app discovery, friendly chip selectors, notification priority, and background restriction without raw package ID input.
- **`SmartJunkCatalog.kt`**:
  - Cross-OEM verified safe bloatware list (`VERIFIED_SAFE_BLOAT` — strictly excluding user-facing features such as Print Spooler, Digital Wellbeing, Google Meet, Live Wallpaper Picker, and Daydreams), essential system/store guard (`ESSENTIAL_PROTECTED_PACKAGES` also enforced by `SafetyGate`), heuristic ad/telemetry package scanner (`scanInstalledJunk`), and background battery-hog detector (`scanBatteryHogs`).
- **`SafetyGate.kt`** (`ProtectedPackages`, `SafeActionType`, `SafetyDecision`):
  - Central validation gate invoked before every action in `OptimizationEngine` across all 17 `SafeActionType`s (`DEBLOAT_PACKAGE`, `FREEZE_SUSPEND`, `FIX_GMS_NOTIFICATION`, `FORCE_LOCALE_VI`, `PRIVATE_DNS`, `ANIMATION_SCALE`, `APPLY_DRIVER_TWEAK`, `ART_DEXOPT`, `BANKING_HIDE_ADB`, `TRIM_CACHES`, `REFRESH_RATE`, `DISPLAY_DENSITY`, `FIXED_PERFORMANCE_MODE`, `APP_STANDBY_BUCKET`, `DEVICE_CONFIG_DOZE`, `GRANT_RESTRICTED_SETTINGS`, `SYSTEM_SETTING_TWEAK`).
  - Enforces: ADB connected, `device.isYear2020OrNewer`, valid driver loaded (for debloat/freeze/locale force/driver tweaks/restrictive standby), GMS availability (for `FIX_GMS_NOTIFICATION`), `CORE_SYSTEM` and `driver.protectedPackages` exclusion (plus VN banks, e-wallets, Laban Key, and SwiftKey), `Recommended`-only debloat tier, SDK floor checks (`SDK 30+` for fixed performance & Doze config; `SDK 33+` for restricted settings), and strict allowlists for package names, DNS hostnames, animation scales (`0.0..10.0`), refresh rates (`0`/`default` or `24.0..240.0`), font scales (`0.85..1.30`), display DPI (`reset` or `120..640`), standby buckets, Doze config keys (`0..3_600_000`), `ALLOWED_TWEAK_SETTINGS`, and rollback values (`SAFE_ROLLBACK_VAL_REGEX`).
- **`SnapshotManager.kt`**:
  - Thread-safe (`@Synchronized`) JSON persistence (`rollback_snapshots.json`) deduplicating by `(type, target)`, ordering newest-first, and quarantining corrupt JSON to `rollback_snapshots.corrupt-<ts>.json`.
  - Returns `false` if saving fails so callers abort the ADB mutation.
- **`ConfigProfileManager.kt`**:
  - Serializes and validates contextual app package lists (`SavedAppGroup`: `NOTIFY_KEEP_ALIVE` / `BATTERY_RESTRICT`) and shareable JSON configuration profiles (`ExportedConfigProfile`) with a hard `256 KB` UTF-8 size cap and fail-closed `SafetyGate` + `targetDriver.protectedPackages` filtering.
- **`AppUpdateChecker.kt` & `DiagnosticReportBuilder.kt`**:
  - Checks static `https://raw.githubusercontent.com/<repo>/main/latest.json` first (`parseLatestManifestJson`, generated by `scripts/generate_latest_json.py`) to avoid CGNAT HTTP 403/429 rate limits on `api.github.com`, falling back seamlessly to GitHub Releases API on non-200 or parse failure.
  - Enforces `ALLOWED_UPDATE_HOSTS` (including `release-assets.githubusercontent.com`), SHA-256 verification, anti-downgrade `longVersionCode` checks, and `hasMultipleSigners()`/`signingCertificateHistory` signing certificate validation before launching Android's installer.
  - `DiagnosticReportBuilder` redacts private/public IPv4, IPv6, and pairing-context 6-digit codes while preserving version labels (e.g. `v1.2.3.4`), timestamps, and ports.

### `features/` — Optimization Actions & Domain Engines
- **`DeviceAuditScanner.kt`**:
  - Synthesizes `DeviceCapabilities` (real `dumpsys display` supported refresh rates, `ro.surface_flinger.supports_background_blur`, `ram_expand_size`, free storage), installed/disabled packages, `SmartJunkCatalog` findings, and OEM driver tweaks into a tailored `DeviceAuditReport` with bucketed, toggleable 1-tap `AuditRecommendation` items. Third-party Private DNS (`dns.adguard-dns.com`) defaults to opt-in (`defaultSelected = false`).
- **`OptimizationEngine.kt`** (facade) delegating to `features/engine/`:
  - **`engine/EngineShellHelpers.kt`**: shared shell execution helpers, error normalization, setting/package/DPI/whitelist parsers, and regex/mode constants.
  - **`engine/PackageEngine.kt`**: `queryPackageInventory()`, `probeUnrestrictedPackages()`, `fixGmsNotifications()`, `disableBloatwareSafe()`, `suspendPackageSafe()`, `setAppStandbyRestriction()`, `grantRestrictedSettings()`, and standby/appops queries.
  - **`engine/SystemSettingsEngine.kt`**: `setPrivateDns()`, `setAnimationScale()`, `forceLocaleVi()`, `applyDriverTweak()`, `runArtDexopt()`, `setWindowBlursDisabled()`, `setRamExpandSize()`, `setCaptivePortalMode()`, `setRefreshRate()`, `setDisplayDensity()`, `setFixedPerformanceMode()`, `trimAllAppCaches()`, `setAggressiveDoze()`, and sequential `hideAdbForBanking()` (`development_settings_enabled=0` -> `adb_enabled=0` -> `adb_wifi_enabled=0`, handling clean ADB teardown honestly).
  - **`engine/DiagnosticsEngine.kt`**: `readDeviceDiagnostics()`, `needsNotificationFix()`, `inspectAppliedFeatures()`, and offline status builders.
  - **`engine/RollbackEngine.kt`**: reverses all 11 snapshot types (`package_disable`, `package_uninstall_user0`, `package_suspend`, `setting_global`, `setting_system`, `tweak_settings`, `setting_refresh_rate`, `wm_density`, `power_fixed_perf`, `app_standby`, `device_config_doze`).

### `ui/` & Root Activity
- **`MainViewModel.kt` & `MainUiState.kt`** (thin orchestration facade delegating to `ui/vm/` helpers in `package vn.xachandgo.adb.ui`):
  - **`ui/vm/DriverSyncCoordinator.kt`**: driver URL validation, pre-2020 check, localized loading/status formatting, serialized fetch flow.
  - **`ui/vm/ConnectionController.kt`**: pairing validation, notification pairing event mapping, single-connect `syncConnectionState`, error/phase mapping.
  - **`ui/vm/ProfileController.kt`**: contextual app group CRUD/merge, 256 KB profile import cap, profile batch step planning.
  - **`ui/vm/OptimizationRunner.kt`**: `BatchStep`, `SyncedDeviceSnapshot`, state mapping, batch progress runner, and tracked action orchestrators (with offline guards on mutating actions such as `restrictAllBatteryHogs`).
  - **`ui/vm/AppPrefsStore.kt`**: persisted preferences (language, theme, notification/excluded packages, saved app groups, `includeArt`, banking safe lock).
  - **`ui/vm/UpdateController.kt`**: `checkForUpdates`, `downloadUpdate`, `dismissUpdateBanner`, and request/job state.
  - **`ui/vm/PresetStepBuilder.kt`**: single source of truth for preset pending counts and execution steps.
  - **`ui/vm/UiErrorFormatter.kt`**: keeps raw stack/exception text strictly in `technicalDetails`.
- **`AppStrings.kt`**: Full bilingual Vietnamese (`VI`) and English (`EN`) string catalog (`LocalizedStrings`).
- **`ui/screens/`**: Modular Compose Material 3 screens across 4 destinations:
  - `HomeScreen.kt` (**Home** / *Tổng quan*) — shows only `ConnectionHeroCard` (plus pre-2020 lock banner or post-banking completion banner) while offline; reveals `OptimizationSummaryCard` (with actionable `summaryLine` counts) + `SafeFinishBankingCard` once ADB is connected, plus a third-party DNS routing notice on the Private DNS row.
  - `TweaksScreen.kt` (**Tweaks** / *Tinh chỉnh*) — gated by `AdbRequiredGate` while offline; collapses custom DNS input behind a toggle and binds mutating controls to `canMutate`.
  - `AppsScreen.kt` (**Apps** / *Ứng dụng*) — gated by `AdbRequiredGate` while offline (avoiding un-scanned bloat lists) and binds app-group/row mutations to `canMutate`.
  - `SettingsRestoreScreen.kt` (**Settings** / *Cài đặt*) — keeps Language/Theme/Updates/Diagnostics/JSON Export usable offline, displays the read-only **Banking / VNeID Pre-flight Check** card (`SecurityPreflightInspector`) and **Privacy & Risk Notice** card, debounces JSON profile parsing on `Dispatchers.Default`, and locks Rollback and JSON profile import/apply while offline.
- **`ui/components/` & `ui/theme/`**: Minimalist Material 3 components (`AppComponents.kt`), vector icons (`AppIcons.kt`), friendly smartphone-check brand/launcher drawables, and Light/Dark/System green theme (`AppTheme.kt`).
- **`MainActivity.kt`**: Single-activity entry point (`XachAndGoApp`) with adaptive navigation (`NavigationBar` on Phone, `NavigationRail` on Tablet), background `Dispatchers.IO` SAF profile save/load (256 KB streaming read cap), guarded top-bar quick reconnect, notification permission handling, About Phone / Developer Options / Autostart shortcuts, and `FileProvider` sharing using cache subdirectories declared in `res/xml/file_paths.xml` (`updates/`, `logs/`, `profiles/`).

---

## 3. Build, Signing & Packaging Configuration

- **SDK & Tooling** (`build.gradle.kts`, `app/build.gradle.kts`, `settings.gradle.kts`, `gradle.properties`):
  - AGP `8.7.2`, Kotlin `2.0.21`, Gradle `8.9`, JDK `17`
  - `compileSdk = 35`, `minSdk = 29`, `targetSdk = 35`
  - `applicationId = "vn.xachandgo.adb"` (`versionCode = 12`, `versionName = "3.0.0"`, output `XachAndGo.apk`)
  - JitPack is scoped via `content { includeGroup("com.github.MuntashirAkon"); includeGroup("com.github.MuntashirAkon.spake2-java") }`.
  - `buildConfigField` string values are escaped before code generation.
  - `resourceConfigurations` trims third-party resources to `en` and `vi`.
- **Signing Resolution** (`app/build.gradle.kts`):
  1. `keystore.properties` (gitignored; template at `keystore.properties.example`)
  2. Environment variables (`XACHANDGO_KEYSTORE_*`)
  3. Local test keystore (`keystore/local-release-test.jks`, generated by `scripts/setup-android-env.ps1`)
  4. Fallback debug signing for non-release CI verification builds (`android-ci.yml`) when none of the above exist (fails with `GradleException` when `-PXACHANDGO_STRICT_SIGNING=true` or `XACHANDGO_STRICT_SIGNING=true`)
  - Custom release keystores (`keystore.properties` or `XACHANDGO_KEYSTORE_PATH`) validate credentials fail-closed in Gradle, and `.github/workflows/release-apk.yml` enforces all 4 `XACHANDGO_KEYSTORE_*` secrets, `apksigner` checks, and `scripts/generate_latest_json.py` manifest generation on `v*` tag releases.

---

## 4. Test Suite Map

Unit, Robolectric, and Compose UI tests live under `app/src/test/java/vn/xachandgo/adb/`:

| Test Class | Coverage |
|---|---|
| `LocalAdbCertificateTest` | RSA-2048 X.509 v3 cert validity, AES-256-GCM envelope roundtrip/tamper rejection, legacy plaintext migration, and `parseWrappedOutput` |
| `LocalAdbProtocolAndStreamTest` | `PersistentAdbShellSession` stream reuse, reset on close, bounded daemon abort pool, and command echo filtering |
| `WirelessAdbDiscoveryTest` | mDNS `_adb-tls-*` endpoint filtering, local IPv6 zone stripping, reachability probing, and resolve-token isolation |
| `AdbSetupInspectorTest` | Pre-ADB `Settings.Global` Developer Options & Wireless ADB inspection plus OEM-tailored 1-line hints |
| `FloatingPairingTest` | `WirelessPairingBridge` host/port/code parsing, notification reply validation, and flow |
| `DeviceInspectorTest` | Phone/Tablet dp detection, OEM `detectRegion` props (incl. Huawei/Meizu/XAA), `firstApiLevel` 2020 boundary |
| `SecurityPreflightInspectorTest` | Read-only Banking / VNeID pre-flight report building and status fields |
| `GitHubDriverLoaderTest` | Single-driver fetch, SHA-256 verification, atomic writes, fail-closed offline fallback, path traversal & pinned repo checks |
| `SafetyGateTest` | Disconnected/pre-2020 locks, `CORE_SYSTEM`/protected blocks (incl. VN banks/wallets & keyboards), tier locks, tweak & injection allowlists |
| `SmartJunkCatalogTest` | Cross-OEM bloatware (excluding user-facing Android features), ad/telemetry heuristics, battery-hog detection, and essential protection |
| `SnapshotManagerTest` | Deduplication, newest-first ordering, corruption quarantine, fail-closed write failure behavior |
| `ConfigProfileManagerTest` | Contextual app group JSON codec, 256 KB UTF-8 cap, driver-protected filtering, and fail-closed export/import |
| `DriverCatalogValidationTest` | Live validation of all `drivers/*.json` against `manifest.json`, `_common.json`, SHA-256, T-06/T-10 invariants & `SafetyGate` rules |
| `PopularAppsCatalogTest` | Curated app catalog lookup, display names, VN banking/wallet detection, and installed messaging app filtering |
| `AppUpdateCheckerTest` | Static `latest.json` parsing & host allowlist, GitHub API fallback, anti-downgrade, signing cert history, and SHA-256 verification |
| `DiagnosticReportBuilderTest` | IPv4/IPv6/pairing-code redaction (preserving version labels/ports), formatting, and GitHub issue URL generation |
| `OptimizationEngineTest` | Snapshot-before-mutate, failure cleanup, sequential `hideAdbForBanking`, `SecurityException` normalization, tweaks, and all 11 rollback types |
| `DeviceAuditScannerTest` | Hardware refresh-rate parsing (`dumpsys display`), ROM capability filtering, opt-in DNS default, and `DeviceAuditReport` synthesis |
| `AppStringsTest` | Bilingual VI/EN string parity, purity checks, and non-empty localized resource validation |
| `MainViewModelTest` | State updates across pairing, single-connect sync, offline guards, language switching, presets, tweaks, banking toggle, and rollback |
| `XachAndGoUiTest` | Compose UI tests (`NavigationBar` vs `NavigationRail`, offline gating, pre-2020 locks, debounced async JSON profile import, CN vs Global locale lock) |
| `LauncherIconAndResourcesTest` | Adaptive launcher icon, `file_paths.xml` / `FileProvider` resolution (`updates/`, `logs/`, `profiles/`), `data_extraction_rules.xml`, and manifest integrity |

On-device instrumented smoke checks live in `app/src/androidTest/java/vn/xachandgo/adb/DeviceAndAppSmokeTest.kt` (activity navigation, `DeviceInspector`, encrypted ADB private key storage, `FileProvider` cache paths, and `SnapshotManager` persistence + corruption quarantine).
