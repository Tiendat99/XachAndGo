# Architecture & Technical Reference

This document maps out the internal modules, safety invariants, test architecture, and extension points of **Xach & Go** (`vn.droidtune.adb`) for contributors optimizing the app.

---

## 1. Design Principles

1. **Standalone Execution**: Zero dependency on Shizuku or a host PC once Wireless Debugging is paired.
2. **Lean Binary Budget**: Keep the Release APK well under **50 MB** using R8 Full Mode (`android.enableR8.fullMode=true`, `isMinifyEnabled = true`, `isShrinkResources = true`) and Android platform APIs (`HttpURLConnection`, `org.json`) instead of heavy networking/serialization libraries.
3. **Fail-Closed Safety**: When device eligibility, driver integrity, input syntax, or snapshot persistence cannot be verified, the action is blocked before touching ADB shell.
4. **Reversibility**: Mutating system commands record their prior value in `rollback_snapshots.json` first and remove the snapshot if execution fails.

---

## 2. Package & Module Layout

Source root: `app/src/main/java/vn/droidtune/adb/`

### `adb/` — Standalone Wireless ADB Transport
- **`LocalAdbManager.kt`** (`AbsAdbConnectionManager` + `AdbShellGateway`):
  - Generates and stores a 2048-bit RSA keypair (`adb_private.pk8`) and a 10-year self-signed X.509 v3 certificate (`adb_cert.der` via `MinimalX509`) in app-private `filesDir`.
  - Pairs locally on `127.0.0.1` (`pairLocal(port, pairingCode)`) and connects directly or via mDNS auto-discovery (`autoConnect(context, 6000)`).
  - Wraps shell execution as `sh -c <posix-quoted-command> 2>&1; echo "__EXIT__:$?"` and parses exit codes via `parseWrappedOutput`.
  - `AdbShellGateway` decouples `OptimizationEngine` and `MainViewModel` from real sockets so unit and Compose tests can run deterministically.

### `core/` — Inspection, Driver Loading, Safety & Snapshots
- **`DeviceInspector.kt`**:
  - Reads `Build.MANUFACTURER`, `Build.BRAND`, `Build.MODEL`, `Build.VERSION.SDK_INT`, `ro.product.first_api_level`, GMS package state (`com.google.android.gms`), and layout size (`smallestScreenWidthDp >= 600` for Tablet vs. Phone).
  - Enforces `isYear2020OrNewer` (`firstApiLevel >= 29 && sdkInt >= 29`).
  - `detectRegion()` inspects OEM system properties (`ro.miui.region`, `ro.oplus.regionmark`, `ro.vivo.product.overseas`, `ro.csc.countryiso_code` / `ro.csc.sales_code`, `ro.zui.version`, `ro.config.hw_optb`, `ro.build.nubia.rom.code`, etc.) to classify `RomRegion.CN`, `GLOBAL`, or `CARRIER`.
- **`GitHubDriverLoader.kt`** (`OemDriverRepository`):
  - Downloads `manifest.json` from `BuildConfig.DRIVER_BASE_URL` (configurable via UI or `-PDROIDTUNE_DRIVER_BASE_URL=...`), matches a single OEM driver entry, fetches only that JSON file, verifies its SHA-256 digest (`verifySha256`), and caches both files in `filesDir/drivers/` for offline fallback.
  - Rejects unconfigured placeholder URLs and mismatched SHA-256 checksums fail-closed.
- **`SafetyGate.kt`** (`ProtectedPackages`, `SafeActionType`, `SafetyDecision`):
  - Central validation gate invoked before every action in `OptimizationEngine`.
  - Checks: ADB connected, `device.isYear2020OrNewer`, valid driver loaded (for debloat/freeze/locale force), GMS availability (for `FIX_GMS_NOTIFICATION`), `CORE_SYSTEM` and `driver.protectedPackages` exclusion, `Recommended`-only debloat tier, and strict regex allowlists for package names, Private DNS hostnames, and animation scales (`0.0..10.0`).
- **`SnapshotManager.kt`**:
  - Thread-safe (`@Synchronized`) JSON persistence (`rollback_snapshots.json`) deduplicating by `(type, target)` and ordering newest-first.
  - Returns `false` if saving fails so callers abort the ADB mutation.

### `features/` — Optimization Actions
- **`OptimizationEngine.kt`**:
  - `queryPackageInventory()`: aggregates `pm list packages`, `-e` (enabled), and `-d` (disabled).
  - `fixGmsNotifications()`: executes `dumpsys deviceidle whitelist +<pkg>` and `cmd appops set` (`RUN_ANY_IN_BACKGROUND`, `WAKE_LOCK`) in a single batch.
  - `disableBloatwareSafe()` / `suspendPackageSafe()`: saves snapshot -> executes `pm disable-user --user 0` or `pm suspend --user 0` -> cleans up snapshot on shell or `SecurityException` failure.
  - `setPrivateDns()`, `setAnimationScale()`, `forceLocaleVi()`: reads current setting values (`settings get ...`) into a snapshot before writing (`settings put ...`).
  - `runArtDexopt()`: executes `cmd package bg-dexopt-job`.
  - `hideAdbForBanking()`: sets `adb_enabled=0` and `development_settings_enabled=0`, then disconnects the local ADB session.
  - `rollback()`: reverses recorded snapshots (`pm enable`, `pm unsuspend --user 0`, restoring previous Private DNS/animation scales, or `settings delete system` when previous locale was unset).

### `ui/` & Root Activity
- **`MainViewModel.kt`**: Holds `StateFlow<MainUiState>`, coordinates `DeviceInspector`, `OemDriverRepository`, `AdbShellGateway`, `SnapshotManager`, and `OptimizationEngine`, refreshes package inventory after debloat/freeze/rollback, and keeps the last 40 log entries.
- **`MainActivity.kt`**: Single-activity Jetpack Compose Material 3 UI (`DroidTuneApp`) with adaptive navigation (`NavigationBar` on Phone, `NavigationRail` on Tablet) across four tabs: **Kết nối** (Connect), **Tối ưu** (Optimize), **Dọn rác** (Debloat), and **Hoàn tác** (Rollback).

---

## 3. Build, Signing & Packaging Configuration

- **SDK & Tooling** (`build.gradle.kts`, `app/build.gradle.kts`, `gradle.properties`):
  - AGP `8.7.2`, Kotlin `2.0.21`, Gradle `8.9`, JDK `17`
  - `compileSdk = 35`, `minSdk = 29`, `targetSdk = 35`
  - `applicationId = "vn.droidtune.adb"`
- **Signing Resolution** (`app/build.gradle.kts`):
  1. `keystore.properties` (gitignored; template at `keystore.properties.example`)
  2. Environment variables (`DROIDTUNE_KEYSTORE_PATH`, `DROIDTUNE_KEYSTORE_PASSWORD`, `DROIDTUNE_KEY_ALIAS`, `DROIDTUNE_KEY_PASSWORD`)
  3. Local test keystore (`keystore/local-release-test.jks`, generated by `scripts/setup-android-env.ps1`)
  4. Fallback debug signing when none of the above exist

---

## 4. Test Suite Map

Unit, Robolectric, and Compose UI tests live under `app/src/test/java/vn/droidtune/adb/`:

| Test Class | Coverage |
|---|---|
| `LocalAdbCertificateTest` | RSA-2048 X.509 v3 self-signed cert validity and `parseWrappedOutput` exit code parsing |
| `DeviceInspectorTest` | Phone/Tablet dp detection, OEM `detectRegion` props, `firstApiLevel` 2020 boundary |
| `GitHubDriverLoaderTest` | Single-driver fetch, SHA-256 verification, tamper rejection, offline cache fallback |
| `SafetyGateTest` | Disconnected/pre-2020 locks, `CORE_SYSTEM`/protected blocks, tier locks, injection payloads |
| `SnapshotManagerTest` | Deduplication, newest-first ordering, fail-closed write failure behavior |
| `DriverCatalogValidationTest` | Live validation of all `drivers/*.json` against `manifest.json`, SHA-256 & `SafetyGate` rules |
| `OptimizationEngineTest` | Snapshot-before-mutate, failure cleanup, `SecurityException` normalization, all 1-tap rollbacks |
| `MainViewModelTest` | State updates across pairing, connecting, debloating, freezing, banking toggle, and rollback |
| `DroidTuneUiTest` | Compose UI tests (`NavigationBar` vs `NavigationRail`, pre-2020 button locks, CN vs Global locale lock) |

On-device instrumented smoke checks live in `app/src/androidTest/java/vn/droidtune/adb/DeviceAndAppSmokeTest.kt`.
