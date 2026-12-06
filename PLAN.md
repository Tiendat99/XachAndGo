# Architecture, Capabilities & Roadmap — Xach & Go (`vn.xachandgo.adb`)

**Goal:** Deliver a lean Android optimizer (`< 50 MB` hard cap; ~5–12 MB release target with R8 Full Mode) that runs **without Shizuku** and **without a PC after initial Wireless Debugging pairing**, built on **Fail-Closed Safety**, **1-tap Snapshot Rollback**, and a bilingual **Material 3 Phone/Tablet UI** for Android 10+ devices launched from 2020 onward (`first_api_level >= 29`).

---

## 1. Current Capabilities (Implemented & Verified in Code)

### A. Standalone Wireless ADB & Concurrency Hardening
- [x] **Standalone Local ADB Transport (`LocalAdbManager`)**: Generates and stores an RSA-2048 keypair + self-signed X.509 v3 certificate in app-private `filesDir` using `libadb-android:3.1.1` + `conscrypt-android:2.5.3`.
- [x] **Persistent Interactive Shell (`PersistentAdbShellSession`)**: Reuses a single `shell:` stream with per-command nonces and `stty columns 32768`, eliminating `Stream closed.` races and `adbd` socket exhaustion.
- [x] **Monotonic Stream Open Timeout (`SafeAdbStreamOpener`)**: Prevents lost-wakeup deadlocks using `System.nanoTime()` monotonic deadlines.
- [x] **mDNS Discovery, Stale-Port Recovery & Pre-ADB Guidance (`WirelessAdbDiscovery`, `AdbSetupInspector`, `WirelessPairingNotificationService`)**: Auto-detects `_adb-tls-pairing._tcp` / `_adb-tls-connect._tcp`, refreshes mDNS automatically when reconnecting to a rotated port, inspects Developer Options / Wireless Debugging state locally without ADB, and accepts 6-digit pairing codes from the notification shade.
- [x] **Lifecycle & Mutation Concurrency Guards (`LocalAdbManager`, `MainViewModel`)**: Serializes pair/connect with `connectionMutex`, guards `ON_RESUME` `syncConnectionState()` against active `operationMutex` / `isBusy` states, and prevents duplicate concurrent mutations.

### B. Fail-Closed Safety, Real-Device Fixes & Rollback
- [x] **Fail-Closed `SafetyGate`**: Validates ADB connectivity, `first_api_level >= 29`, `CORE_SYSTEM` + OEM `protectedPackages`, `Recommended`-only debloat tier, SDK floor gates (`SDK 30+` / `SDK 33+`), and strict `ALLOWED_TWEAK_SETTINGS` / numeric bounds before shell execution.
- [x] **3-Stage Reversible Debloat Fallback (`OptimizationEngine.disableBloatwareSafe`)**: Falls back safely from `pm disable-user --user 0` -> `pm uninstall -k --user 0` (`cmd package install-existing` rollback) -> `pm suspend --user 0` when CN/new OEM ROMs throw `SecurityException`.
- [x] **Multi-Line Error Cause Extraction (`OptimizationEngine.normalizeShellFailure`, `MainViewModel.buildFriendlyError`)**: Promotes root-cause lines (`SecurityException`, `Permission denial`, `Failure [`, `Unknown package`, `DELETE_FAILED`) past generic `Exception occurred:` / blank `Error:` headers and adds OEM-specific developer tips.
- [x] **Banking / VNeID Safe ADB Shutdown (`OptimizationEngine.hideAdbForBanking`)**: Executes `development_settings_enabled 0` **before** `adb_enabled 0` and closes the ADB session cleanly.
- [x] **11-Type Pre-Mutation `SnapshotManager` & State Sync**: Persists rollback snapshots before mutating, cleans up failed snapshots, resets `fixedPerfAppliedThisSession` and feature badges (`targetPhaseOnSuccess = ApplyPhase.NOT_APPLIED`) on rollback/reset, and tracks `uninstalledUser0Packages`.
- [x] **Consistent Release Signing & Cert Verification (`GitHubUpdateChecker`)**: Enforces release keystore secrets in CI, verifies APK SHA-256 + signing certificate parity, and guides users on signature mismatches.

### C. OEM Drivers & User Features (4-Tab Compose UI)
- [x] **Minimalist Green Material 3 UI & Smartphone-Check Icon (`KitKatTheme`, `KitKatComponents`, `ic_launcher_*`)**: Clean, breathable Material 3 surfaces with `MinimalSegmentedControl`, `MinimalScoreRing`, hairline-grouped lists (`GmailGroupedSurface`), circular app avatars (`GmailAppAvatar`), and a friendly minimalist rounded smartphone + emerald checkmark + sparkle adaptive icon.
- [x] **Smart Junk Detection & Hardware-Aware Audit (`SmartJunkCatalog`, `DeviceAuditScanner`)**: Auto-scans installed cross-OEM safe bloat, ad/telemetry heuristics, background battery hogs, VN banking/messaging alert apps, and real hardware capabilities (`dumpsys display` Hz rates, blur/RAM Plus support, free storage) into 1-tap toggleable recommendations (`applyAuditRecommendations`, `restrictAllBatteryHogs`).
- [x] **Package ID Migration (`vn.xachandgo.adb`)**: Migrated `namespace`, `applicationId`, source/test packages, notification actions, and CI/update verification to `vn.xachandgo.adb` (v2.0.0).
- [x] **15 SHA-256-Verified OEM Drivers (`drivers/manifest.json`)**: Covers Samsung (Global & Carrier), Xiaomi/Redmi/POCO (Global & CN), OPPO/OnePlus/realme (Global & CN), vivo/iQOO (Global & CN), Lenovo CN Tablets, HONOR CN, ZTE/Nubia/RedMagic CN, Meizu CN, Huawei CN, Google Pixel, and Generic Global.
- [x] **1-Tap Presets (`HomeScreen`)**: **Balanced (Recommended)**, **Max Battery**, and **Smooth & Gaming** with dynamic pending counts, persisted notification/ART preferences, and live device health telemetry.
- [x] **Granular Tweaks (`TweaksScreen`)**: Private DNS (AdGuard/Cloudflare/Quad9/Custom), Animation Scale (`0.5x`/`0.0x`), **Refresh Rate (`60/90/120/144Hz`)**, GPU Blurs, Display DPI (`120..640`), Fast Doze, Fixed Performance, Virtual RAM, Captive Portal, ART Dexopt, `vi-VN` locale force (CN ROMs), and deduplicated OEM driver tweaks with inline Revert.
- [x] **Apps Manager (`AppsScreen`)**: Smart bloatware sorting, `All Installed` 3rd-party/system app controls (`Freeze`, `Restrict BG`, `Prioritize`, Android 13+ `ACCESS_RESTRICTED_SETTINGS`), unified `Disabled / Frozen` tab with **1-tap Quick Restore All (`restoreAllManagedApps`)**, and **Contextual App Lists (`SavedAppGroup`)**.
- [x] **JSON Profile Backup & Settings (`SettingsRestoreScreen`, `ConfigProfileManager`)**: Export/Copy/Save/Share/Import validated JSON configuration profiles across devices, 3-way theme (`System`/`Light`/`Dark`), VI/EN switch, sanitized diagnostic logs, and GitHub issue pre-fill.

---

## 2. Roadmap / Planned Enhancements (Not Yet Implemented)

- [ ] **Optional Shizuku / Root Transport Fallback**: Add an optional secondary shell gateway for pre-2020 or root-enabled power-user scenarios while keeping Standalone Wireless ADB as the zero-dependency default.
- [ ] **Scheduled Background Maintenance**: Periodic WorkManager reminders or optional auto-trim-cache when Wireless ADB reconnects.
- [ ] **Per-App Language & Refresh-Rate Overrides (Android 13+/14+)**: Expose `cmd locale set-app-locales` and per-app frame-rate hints in `AppsScreen` with `SafetyGate` allowlisting.
- [ ] **Community Driver Contribution Helper**: In-app export of redacted `pm list packages -s` + `ro.*` properties formatted directly for `drivers/<id>.json` PR submissions.
- [ ] **Expanded On-Device OEM Integration Matrix**: Automated instrumented smoke runs across physical HyperOS, OriginOS, ColorOS, and One UI devices via Firebase Test Lab / self-hosted runners.

---

## 3. End-to-End Verification Gate

1. `python scripts/validate_drivers.py`
2. `.\gradlew.bat testDebugUnitTest --rerun-tasks --no-daemon` (21 JVM/Robolectric/Compose test suites)
3. `.\scripts\verify-apk.ps1` (Lint + Debug/Release/AndroidTest APKs + `< 50 MB` budget + `apksigner` + `aapt2` badging)

---

## 4. Reference Projects

| Project | Platform | Role / Inspiration | Connection Method |
|---|---|---|---|
| [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku) | Android / TV | Direct system API access for regular apps | ADB (No Root) |
| [Universal-Debloater-Alliance/universal-android-debloater-next-generation](https://github.com/Universal-Debloater-Alliance/universal-android-debloater-next-generation) | Android / TV | Community debloat lists & removal tiers (UAD-NG) | PC ADB |
| [samolego/Canta](https://github.com/samolego/Canta) | Android / TV | On-device system app removal powered by UAD data | Shizuku |
| [aistra0528/Hail](https://github.com/aistra0528/Hail) | Android / TV | Freeze (Disable/Hide/Suspend) background apps | Shizuku / Device Owner |
| [MuntashirAkon/AppManager](https://github.com/MuntashirAkon/AppManager) | Android | Comprehensive package, tracker, permission & ADB control | ADB / Shizuku / Root |
