# Architecture, Code Audit & Perfection Plan — Xach & Go (`vn.droidtune.adb`)

> **Baseline (v1.4.0):** Standalone Wireless ADB client with persistent shell & notification pairing, 15 OEM driver profiles with safe `tweaks[]`, Fail-Closed `SafetyGate`, 10-type 1-tap `SnapshotManager`, modular 4-tab Jetpack Compose Material 3 Phone/Tablet UI (bilingual VI/EN, Light/Dark/System theme), 1-tap optimization presets, popular apps catalog, 17 JVM/Robolectric/Compose test suites, and GitHub Actions CI/CD pipelines.

**Goal:** Deliver a lean Android application (`< 50 MB` hard cap; ~5–12 MB release target with R8 Full Mode) that runs **without Shizuku** and **without a PC after initial Wireless Debugging pairing**, prioritizing **Fail-Closed Safety**, **1-tap Snapshot Rollback**, and a **near-10/10 user experience** for Android phones and tablets launched from 2020 onward (`first_api_level >= 29`, Android 10+).

---

## 1. Line-by-Line Code Review & GitHub Issue #1 Findings

A complete line-by-line audit of `app/src/main`, `drivers/*.json`, and [GitHub Issue #1](https://github.com/Tiendat99/XachAndGo/issues/1) (`vivo V2361A`, OriginOS CN, Android SDK 36, `first_api_level=34`) identified the following concrete defects and improvement opportunities:

### A. Real-Device & Protocol Correctness Fixes
1. **Issue #1 — `pm disable-user` `SecurityException` on OEM ROMs (OriginOS / ColorOS / MagicOS / HyperOS)**:
   - *Symptom*: On `vivo V2361A` (Android 16 / SDK 36), `DebloatAll` failed `0/6` because `pm disable-user --user 0` threw `java.lang.SecurityException: Cannot disable <pkg> no root permission`.
   - *Root Cause*: Newer Android / CN OEMs restrict `shell` (UID 2000) from calling `setApplicationEnabledSetting(DISABLED_USER)` on certain preinstalled vendor apps, while still allowing `pm uninstall -k --user 0` (reversible via `cmd package install-existing <pkg>`) or `pm suspend --user 0`.
   - *Fix*: Upgrade `OptimizationEngine.disableBloatwareSafe` with a **Fail-Closed 3-Stage Reversible Fallback** (strictly after `SafetyGate` allows `DEBLOAT_PACKAGE` on `Recommended` non-protected packages):
     1. Try `pm disable-user --user 0 <pkg>` (snapshot `package_disable` -> rollback `pm enable <pkg>`).
     2. If `SecurityException` / `Cannot disable` / `no root permission`, automatically fall back to `pm uninstall -k --user 0 <pkg>` (snapshot `package_uninstall_user0` -> rollback `cmd package install-existing <pkg>` with `pm install-existing <pkg>` fallback).
     3. If the OEM hard-locks user-0 uninstall as well, fall back to `pm suspend --user 0 <pkg>` (snapshot `package_suspend` -> rollback `pm unsuspend --user 0 <pkg>`).
     4. Track `uninstalledUser0Packages` from snapshots in `MainUiState` so debloat progress %, `AppsScreen`, and 1-tap Rollback All reflect `package_uninstall_user0` accurately.
2. **Issue #1 — `normalizeShellFailure` & `buildFriendlyError` Hiding the Root Cause**:
   - *Symptom*: Error banner displayed `Active Error: [DebloatAll] Dọn rác hoàn tất một phần (0/6) -> vivo Browser (Nội địa):` with blank detail after `:`.
   - *Root Cause*: `pm` prints `\nException occurred while executing 'disable-user':\njava.lang.SecurityException: ...`. `normalizeShellFailure` took the first non-blank line (`Exception occurred...`), and `buildFriendlyError` fell back to line 1 (`vivo Browser (Nội địa):`) when `enrichSecurityExceptionHint` had no OEM tip for `vivo`.
   - *Fix*: Make `normalizeShellFailure` prioritize lines containing specific error tokens (`SecurityException`, `Permission denial`, `Failure [`, `Unknown package`, `Cannot `, `No UID for`) and detect additional shell error patterns; flatten `":\n"` in `buildFriendlyError` so summaries always include the real cause; add OEM security tips for `vivo`/`iqoo`, `honor`, `samsung`, `lenovo`, `meizu`, `zte`.
3. **Issue #1 — Duplicate Tweak Cards (`disable_window_blurs`, `captive_portal_off`, `ram_plus_off`)**:
   - *Root Cause*: Driver JSONs declare `disable_window_blurs`, `captive_portal_off`, and `ram_plus_off` inside `tweaks[]` (for 1-tap preset execution), while `TweaksScreen` also renders dedicated `FeatureId` cards for them.
   - *Fix*: Deduplicate in `TweaksScreen` by filtering `driver.tweaks` IDs already surfaced by rich `FeatureId` cards (`disable_window_blurs`, `captive_portal_off`, `ram_plus_off`), while keeping `driver.tweaks` intact for presets and `inspectAppliedFeatures`.
4. **`hideAdbForBanking` Command Ordering Bug (`OptimizationEngine.kt`)**:
   - *Root Cause*: Executed `adb_enabled 0` **before** `development_settings_enabled 0`. Disabling `adb_enabled` immediately kills `adbd`, which can sever the shell stream before `development_settings_enabled 0` executes.
   - *Fix*: Execute `settings put global development_settings_enabled 0` **first**, then `settings put global adb_enabled 0`, and check `adb_enabled 0` stream-drop grace handling cleanly.
5. **Fixed Performance Rollback Session Flag Desync (`MainViewModel.kt`)**:
   - *Root Cause*: Rolling back `power_fixed_perf` via `rollback()` or `rollbackAll()` deleted the snapshot and disabled fixed performance mode on the device, but forgot to clear `fixedPerfAppliedThisSession = false`, leaving the UI badge stuck on `APPLIED`.
   - *Fix*: Reset `fixedPerfAppliedThisSession = false` whenever a `power_fixed_perf` snapshot is successfully rolled back.
6. **`tweak_settings` Snapshot Poisoning (`OptimizationEngine.kt`)**:
   - *Root Cause*: If `settings get` returned `"Setting not found"` or text with spaces/colons, `persistAndRunTweakSettings` stored it verbatim, causing `SafetyGate.isValidRollbackSettingValue` to reject rollback later.
   - *Fix*: Treat missing/non-scalar setting readouts as empty (`""`) so rollback cleanly executes `settings delete`.
7. **`DeviceInspector.detectRegion` Nubia/RedMagic & vivo Fallback (`DeviceInspector.kt`)**:
   - *Root Cause*: `nubiaRom.isNotBlank()` misclassified Global Nubia/RedMagic ROMs (e.g., `ro.build.nubia.rom.code = "GLOBAL"` or `"EEA"`) as `RomRegion.CN`.
   - *Fix*: Check `nubiaRom.contains("CN") || localeRegion == "CN"` accurately, and add `localeRegion == "CN"` fallback for `vivo`/`iqoo` when `ro.vivo.product.overseas` is absent.
8. **`GitHubDriverLoader` Region Fallback & Redirects (`GitHubDriverLoader.kt`)**:
   - *Fix*: Prefer `GLOBAL` over `CN` when `regionFallback` resolves an unmatched region (`CARRIER`/`UNKNOWN`), and enable `instanceFollowRedirects = true` + `User-Agent` in `DefaultDriverHttpFetcher`.
9. **Concurrency & Thread-Safety Hardening (`LocalAdbManager`, `SafeAdbStreamOpener`, `PersistentAdbShellSession`, `MainViewModel`, `WirelessPairingNotificationService`)**:
   - Use monotonic `System.nanoTime()` in `SafeAdbStreamOpener` timeout loop.
   - Guard `LocalAdbManager` `pairLocal`/`connectLocal` with a connection `Mutex` to prevent parallel connect races.
   - Add `stty columns 32768 2>/dev/null` in `PersistentAdbShellSession` init to prevent 80-col PTY echo wrapping on long commands.
   - Guard mutating `MainViewModel` actions against concurrent execution (`isBusy` / operation guard) so `ON_RESUME` `syncConnectionState` cannot clobber active driver loads or optimizations.
   - Ensure `WirelessPairingNotificationService` starts mDNS observation even if started directly by `ACTION_REPLY_PAIRING`, and falls back to `discoveryGateway.state.value.pairingEndpoint`.

---

## 2. UX/UI Optimization Roadmap (Near-10/10 Polish)

1. **Top Bar & Global Feedback**:
   - Interactive ADB `StatusPill`: tapping when disconnected attempts quick reconnect (if previously paired) or guides to Home.
   - Smooth animated banner transitions (`AnimatedVisibility` / `AnimatedContent`) for progress, errors, success toasts, and update banners.
   - Display `Active Refresh Rate` & `DPI` in Home Diagnostics chips when customized, plus thermal warning color if battery temp >= 40.0°C.
2. **Home Tab (`HomeScreen`)**:
   - Preset-aware pending counts & checklist: switching between **Balanced (Recommended)**, **Max Battery**, and **Smooth & Gaming** dynamically computes and displays the exact remaining items for *that* preset.
   - Direct **"Open Developer Options"** quick button on the Connect card even when `hasPairedPreviously == true` (essential after device reboots).
   - Change `pairPort` soft keyboard type from `Number` to `Uri` so users can type or paste `IP:Port` (`:` and `.`) on all OEM keyboards.
   - Inline **"Retry Profile Load"** button on Hero card whenever `driverError` is true.
   - Persist `selectedNotifPackages` and `includeArtInOneTap` in `SharedPreferences` inside `MainViewModel` so user preferences survive restarts.
3. **Tweaks Tab (`TweaksScreen`)**:
   - Eliminate duplicate driver tweak cards (`disable_window_blurs`, `captive_portal_off`, `ram_plus_off`).
   - Add **144Hz** option (`144Hz`, `120Hz`, `90Hz`, `60Hz`, `Default`) for gaming/flagship phones (like vivo/iQOO & RedMagic).
   - Active-state highlighting on multi-option cards (Private DNS, Animation Scale, Refresh Rate, Blurs, Doze, Fixed Perf, RAM Plus, Captive Portal).
   - Search bar clear (`✕`) button + friendly empty-state card when search/category filter yields zero tweaks.
   - Quick **Revert** button on applied driver tweaks that have an active snapshot.
4. **Apps Tab (`AppsScreen`)**:
   - Smart bloatware sorting: Installed Active -> Disabled/Uninstalled/Frozen -> Not Installed (so active bloatware is always first).
   - Unified **"Disabled / Frozen / Restricted"** filter showing both driver bloatware AND 3rd-party apps frozen/restricted by the user, plus `"user0"` uninstalled apps with 1-tap **"Restore"** (`cmd package install-existing`).
   - Filter chip counts + Search clear (`✕`) button.
5. **Settings & Restore Tab (`SettingsRestoreScreen`)**:
   - **3-way ThemeMode selector** (`System` / `Light` / `Dark`) so users can always switch back to `System` auto-theme.
   - Human-readable **formatted previous values** on every rollback card (e.g., `1.0x`, `DNS mặc định`, clean key/value formatting instead of raw `|` / `;;` strings).

---

## 3. Verification & Expanded Test Plan

Expand from 17 to comprehensive coverage across all components:
- `OptimizationEngineTest`: 3-stage debloat fallback (`disable-user` -> `uninstall -k --user 0` -> `suspend`) + rollback (`install-existing`), `hideAdbForBanking` ordering (`development_settings_enabled 0` before `adb_enabled 0`), `normalizeShellFailure` multi-line extraction, `tweak_settings` missing-setting sanitization, `144Hz` refresh rate lifecycle.
- `SafetyGateTest`: `144Hz` allow + out-of-range block, `isValidRollbackSettingValue`, SDK boundary checks (29–33).
- `DeviceInspectorTest`: Nubia/RedMagic Global vs CN, vivo CN `localeRegion` fallback, multi-OEM property matrices.
- `GitHubDriverLoaderTest`: `CARRIER`/`UNKNOWN` fallback preference for `GLOBAL`, malformed JSON resilience.
- `MainViewModelTest`: Issue #1 `vivo_cn` SDK 36 simulation, `power_fixed_perf` rollback state reset, preset-aware pending counts, notification/ART preference persistence, concurrent `isBusy` guard.
- `DroidTuneUiTest`: Preset dynamic counts, 144Hz & no-duplicate tweaks & empty search state on `TweaksScreen`, unified `DISABLED_FROZEN` + smart sorting on `AppsScreen`, 3-way theme selector & formatted rollback values on `SettingsRestoreScreen`.
- `SnapshotManagerTest`, `DiagnosticReportBuilderTest`, `AppStringsTest`: corrupt JSON recovery, snapshot formatting VI/EN, `LocalAdbProtocolAndStreamTest` long command PTY wrapping.

**End-to-End Verification Gate:**
1. `python scripts/validate_drivers.py`
2. `.\gradlew.bat testDebugUnitTest --rerun-tasks --no-daemon`
3. `.\scripts\verify-apk.ps1` (Lint + Debug/Release/AndroidTest APKs + `< 50 MB` check + `apksigner` + `aapt2` badging)

---

## 4. Reference Projects

| Project | Platform | Role / Inspiration | Connection Method |
|---|---|---|---|
| [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku) | Android / TV | Direct system API access for regular apps | ADB (No Root) |
| [Universal-Debloater-Alliance/universal-android-debloater-next-generation](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) | Android / TV | Community debloat lists & removal tiers (UAD-NG) | PC ADB |
| [samolego/Canta](https://github.com/samolego/Canta) | Android / TV | On-device system app removal powered by UAD data | Shizuku |
| [aistra0528/Hail](https://github.com/aistra0528/Hail) | Android / TV | Freeze (Disable/Hide/Suspend) background apps | Shizuku / Device Owner |
| [MuntashirAkon/AppManager](https://github.com/MuntashirAkon/AppManager) | Android | Comprehensive package, tracker, permission & ADB control | ADB / Shizuku / Root |
