# Master Plan: Final Version — Xach & Go (`vn.xachandgo.adb`)

**Objective:** Transform **Xach & Go** into a polished, cohesive **Final Version** with maximally minimalist & friendly UX/UI, clean zero-debt Kotlin/Compose code, a spotless repository structure, verified release binaries (`< 50 MB`), and a complete GitHub repository presence.

> **Status:** **v2.3.0** implementation & local verification complete (Phases 1–4 verified green); ready for release tag & GitHub polish.

---

## 1. Line-by-Line Code & Repo Audit Summary

### A. UX / UI Friction & Inconsistencies Found
1. **Triple Progress Indicator Collision (`MainActivity.kt`, `HomeScreen.kt`, `KitKatComponents.kt`)**:
   - When `isBusy == true` on Home, the user sees 3–4 simultaneous progress widgets: top-bar `LinearProgressIndicator` (`MainActivity.kt:377-397`), `OperationProgressBanner` (`MainActivity.kt:500-508`), an extra `LinearProgressIndicator` inside Home's preset card (`HomeScreen.kt:662-671`), and a `CircularProgressIndicator` ring around the brand icon (`KitKatComponents.kt:618-624`).
2. **Home Disconnected State Has Duplicate Actions (`HomeScreen.kt:122-378`)**:
   - Up to 5 buttons/links appear in one card, including **two** simultaneous "Open Developer Options" buttons when manual pairing is expanded (`btn_open_dev_options_quick` at line 316 and `btn_open_dev_options` at line 371).
3. **Home Connected State Has Split-Brain Logic (`HomeScreen.kt`, `MainUiState.kt`, `DeviceAuditScanner.kt`)**:
   - `HomeScreen` displays `audit.recommendations` checkboxes (`HomeScreen.kt:539-614`) AND a second `showChecklistPreview` list (`HomeScreen.kt:697-747`).
   - `MinimalScoreRing` uses `MainUiState.appliedPercent` (`HomeScreen.kt:399-403`), while `DeviceAuditReport.scorePercent` (`DeviceAuditScanner.kt:408-413`) is computed and unused.
   - **Execution divergence (`HomeScreen.kt:616-633`)**: When `hasCustomSelection == false`, `btn_apply_all` runs `vm.applyPreset()` (which skips `DISABLE_WINDOW_BLURS` and `TRIM_CACHES` in `RECOMMENDED`), even though `DeviceAuditScanner` marks both `defaultSelected = true` and shows them checked in the accordion. Toggling any single checkbox flips `hasCustomSelection = true` and switches to `vm.applyAuditRecommendations()`.
4. **Tweaks Screen Layout & Filter Inconsistency (`TweaksScreen.kt`)**:
   - Mixes collapsible `GmailTweakSwitchRow` items with always-expanded `REFRESH`, `DENSITY`, `ART`, and an oversized inline `NOTIF` mini-form (`TweaksScreen.kt:732-903`).
   - `TweakCategoryFilter.CN_BANKING` ("Xách tay & Ngân hàng") is displayed even on Global devices; `TweakCategoryFilter.NOTIFICATIONS` chip stays visible even when `showNotifCard` is hidden.
   - `BUILTIN_COVERED_TWEAK_IDS` (`TweaksScreen.kt:70-74`) filters 3 IDs while `DeviceAuditScanner.BUILTIN_DUPLICATE_TWEAKS` (`DeviceAuditScanner.kt:107`) only filters 1.
   - `TweaksScreen.kt:884-895` launches `ComponentName` / `Settings` intents directly instead of delegating through a shared system-navigation helper.
5. **Apps Screen Density & Silent Truncation (`AppsScreen.kt`)**:
   - `ALL_INSTALLED` silently truncates at `.take(120)` (`AppsScreen.kt:226`) with no indicator if the device has >120 apps, and renders up to 4 pill buttons per row (`Freeze`, `Restrict BG`, `Keep Alive`, `Allow Restricted`).
   - `app_context_groups_card` (180 lines of form UI) sits permanently at the bottom of the `LazyColumn` across all filter tabs.
   - `LazyColumn` carries a stale test tag `settings_tweaks_list` (`AppsScreen.kt:290`).

### B. Code Quality, Duplication & Logic Bugs Found
1. **God ViewModel (`MainViewModel.kt` — 3,539 lines)**:
   - Repeats the same ~15-line post-ADB state synchronization block (`snapshots`, `frozenPackages`, `restrictedPackages`, `uninstalledUser0Packages`, `prioritizedPackages`, `featureStatuses`, `tweakStatuses`, `activeDnsHost`, etc.) across 10+ methods.
   - `logs: List<String>` duplicates `logEntries: List<LogEntry>` in `MainUiState`.
   - `lastNotificationTargets` mutable cache can drift from `selectedNotifPackages + customNotifInput`.
2. **Engine Performance & Parsing Bug (`OptimizationEngine.kt` — 1,436 lines)**:
   - **`probeUnrestrictedPackages` false positive (`OptimizationEngine.kt:111-116`)**: `detail.contains("45")` / `detail.contains("40")` can match UIDs, timestamps, or durations in `cmd appops get` output; must parse the standby bucket (`am get-standby-bucket`) independently from appops mode.
   - **Sequential ADB Roundtrips (`OptimizationEngine.kt:173-240`)**: `inspectAppliedFeatures` runs ~15+ separate `adb.exec` calls and `runFeatureAction` follows it with `readDeviceDiagnostics()`, re-reading `wm density`, `adb_enabled`, and `development_settings_enabled` twice.
3. **Notification Channel Locale (`WirelessPairingNotificationService.kt:178-183`)**:
   - `NotificationChannel` name and description are hardcoded Vietnamese even when app language is `AppLanguage.EN`.
4. **Dead Code & Legacy Branding (`KitKat*`, `DroidTune*`, `holo*`, `AppStrings.kt`)**:
   - **Dead UI components** (`KitKatComponents.kt`): `KitKatCard`, `FeatureIconBox`, `SelectableTweakButton`.
   - **Dead icons** (`KitKatIcons.kt` — 8 of 17 unused): `LinkPlug`, `BellNotif`, `ShieldDns`, `GlobeLocale`, `CpuChip`, `BankLock`, `WifiAdb`, `ArrowBack`.
   - **25+ dead `AppStrings` fields** (`settingsTabTweaks`, `settingsTabRollback`, `settingsTabApp`, `btnOpenSettings`, `btnCloseSettings`, `settingsTitle`, `sectionApplicableChecklist`, `sectionCoreTweaks`, `sectionDebloatList`, `btnCustomizeNotifPkgs`, `btnApplySingle`, `homeConnectGuideTitle`, `homeConnectStep1..3`, `presetSectionTitle`, `sectionLogsAndReport`, `stepConnectTitle`, `stepOptimizeTitle`, `adbScanningServices`, `adbNeedPairHint`, `btnRestrictedBg`, `badgeThirdPartyApp`, `badgeSystemApp`, `healthDnsDefault`, etc.).
   - **Legacy naming**: `Theme.DroidTuneVN` (`AndroidManifest.xml`, `themes.xml`), `DroidTuneApp` (`MainActivity.kt`), `CN=DroidTuneVN` (`LocalAdbManager.kt:562`), `KitKatTheme.kt` (`holoCyan`, `holoBlueDark`), `KitKatComponents.kt`, `KitKatIcons.kt`, `DroidTuneUiTest.kt`, and `DROIDTUNE_*` comments/identifiers in scripts/build/docs.

### C. Repository & GitHub Hygiene Issues Found
1. **Stale Issue Template (`.github/ISSUE_TEMPLATE/bug_report.yml`)**: Still references removed `"Connect tab"` and `"Rollback tab"` instead of `"Home tab"` and `"Settings tab"`.
2. **Build / Workflow Naming (`app/build.gradle.kts`, `.github/workflows/*.yml`, `scripts/*.ps1`, `scripts/validate_drivers.py`)**: Mixes `DroidTune` comments/dnames with `Xach & Go`. (Note: GitHub Release secrets `DROIDTUNE_KEYSTORE_*` must keep fallback compatibility in `release-apk.yml` unless updated in GitHub Repo Settings.)
3. **Documentation Sync (`README.md`, `README.vi.md`, `docs/ARCHITECTURE.md`, `CHANGELOG.md`)**: Contains references to `KitKatTheme`, `DroidTuneApp`, old component names, and test counts that will change after cleanup.

---

## 2. Phased Execution Plan

### Phase 1 — Maximal Minimalism & Friendly UX/UI Overhaul
**Goal:** Every screen has one clear visual hierarchy, calm breathing room, plain-language copy, zero duplicate controls, and unified state math.

- [x] **1.1 Global Shell & Progress Consolidation (`MainActivity.kt`, `AppComponents.kt`)**
  - Rename `DroidTuneApp` -> `XachAndGoApp`, `Theme.DroidTuneVN` -> `Theme.XachAndGo`.
  - Keep **one** clean global progress cue (`OperationProgressBanner` when `operationProgress != null`, or subtle top hairline bar during driver/update download) — remove the duplicate third `LinearProgressIndicator` in `HomeScreen` and the extra spinning ring around the top-bar logo.
  - Polish top-bar `StatusPill` copy (`Đã kết nối` / `Chưa kết nối` or `Connected` / `Offline` — friendly, human-readable instead of terse `ADB: Tắt`).
- [x] **1.2 Home Screen Redesign (`HomeScreen.kt`, `DeviceAuditScanner.kt`, `MainUiState.kt`)**
  - **Disconnected state**: Strictly **1 primary CTA + 1 contextual guide + 1 collapsible manual link**:
    - Never paired: Primary CTA = *Ghép đôi qua thông báo* / *Pair via Notification*; single contextual settings action (*Mở Giới thiệu điện thoại* if Dev Options locked, else *Mở Tùy chọn nhà phát triển*); muted link *Nhập cổng & mã thủ công* revealing only Port + 6-digit Code + *Ghép đôi & Kết nối* (no duplicate Dev Options button).
    - Previously paired: Primary CTA = *Kết nối ngay* / *Connect Now*; subtle secondary *Ghép đôi lại* + single Dev Options link.
  - **Connected state**: Unify `MinimalScoreRing`, pending badge count, accordion recommendations, and `btn_apply_all` onto **one single source of truth** (`DeviceAuditReport` parameterized by `selectedPreset` and `includeArtInOneTap`), removing the redundant second `showChecklistPreview` (`applicable_checklist_card`) and fixing the `applyPreset` vs `applyAuditRecommendations` divergence.
  - Keep Connected Home to 3 calm cards: (1) Score Ring + 1-line vitals (`Pin · Trống · RAM · DNS/Hz`), (2) Preset Segmented Control + compact collapsible Smart Audit buckets + single Primary CTA, (3) 1-row *Đóng ADB an toàn (Ngân hàng / VNeID)* card.
- [x] **1.3 Tweaks Screen Simplification (`TweaksScreen.kt`)**
  - Unify `REFRESH` and `DENSITY` into the same clean collapsible/compact `GroupedRow` rhythm (current value shown cleanly on the right; tap row to reveal options/description).
  - Hide `NOTIFICATIONS` filter chip when `showNotifFeature == false`; rename `CN_BANKING` filter label to `"Hệ thống & Ngân hàng"` / `"System & Banking"` (or `"Bảo mật & Vùng"`) so it feels natural on both Global and CN devices.
  - Streamline the Notification Fix card: keep popular installed messaging chips + *Áp dụng* / *Mở Tự khởi chạy* clean, and move custom package input + save-group form into a single compact expandable *"Tùy chỉnh..."* panel.
  - Share `BUILTIN_COVERED_TWEAK_IDS` between `TweaksScreen` and `DeviceAuditScanner` so built-in tweaks never duplicate OEM driver tweaks.
  - Extract `ComponentName` / Android Settings intent helpers out of `TweaksScreen.kt` into a shared launcher utility.
- [x] **1.4 Apps Screen Clarity (`AppsScreen.kt`)**
  - Fix test tag `settings_tweaks_list` -> `apps_list`.
  - Remove silent `.take(120)` blind cap in `ALL_INSTALLED` (rely on `LazyColumn` virtualization, or show an explicit count caption when filtered).
  - Unify row density in `ALL_INSTALLED`: show app avatar + name + 1 primary pill (`Đóng băng` / `Bật lại`), and reveal secondary actions (`Hạn chế nền`, `Ưu tiên tin`, `Mở quyền hạn chế`) smoothly on row tap — matching the clean bloatware row pattern.
  - Keep `Contextual App Lists` clean and out of the main scrolling bloat list (accessible via a sleek compact header chip/pill or collapsed single-line drawer at the bottom only when expanded).
- [x] **1.5 Settings & Rollback Screen Polish (`SettingsRestoreScreen.kt`)**
  - Group **Appearance & Language** + **App Updates** into crisp hairline-separated rows inside calm `GroupedSurface` cards.
  - Collapse the 4 JSON Profile buttons (*Copy / Save / Share / Import*) into a clean 1-row expandable *"Sao lưu & Khôi phục cấu hình (JSON)"* card so the top-level Settings screen shows 4 clean sections: (1) Khôi phục thay đổi, (2) Ngôn ngữ & Giao diện, (3) Thiết bị & Cập nhật, (4) Sao lưu JSON & Chẩn đoán nâng cao.

---

### Phase 2 — Deep Code Cleanup, Bug Fixes & Refactoring
**Goal:** Lean, readable, idiomatic Kotlin with zero dead code, zero duplicated state-sync logic, and verified bug fixes.

- [x] **2.1 Fix Identified Engine & Service Bugs**
  - **`OptimizationEngine.probeUnrestrictedPackages`**: Parse standby bucket (`am get-standby-bucket`) separately from appops (`RUN_ANY_IN_BACKGROUND`) instead of substring-matching `"40"`/`"45"` across the combined line.
  - **Batch ADB Inspection (`OptimizationEngine`)**: Combine `settings get` queries inside `inspectAppliedFeatures` into a single batched shell script (while keeping fallback compatibility for test `FakeAdbShellGateway` handlers) and reuse `wm density`, `adb_enabled`, and `development_settings_enabled` instead of re-querying them in `readDeviceDiagnostics()`.
  - **`WirelessPairingNotificationService`**: Localize `NotificationChannel` name and description in both VI and EN.
  - **`LocalAdbManager`**: Change certificate CN `"DroidTuneVN"` -> `"XachAndGo"`.
- [x] **2.2 Refactor `MainViewModel.kt` (3,539 -> ~1,400 lines)**
  - Extract unified `syncDeviceStateAfterMutation(...)` helper eliminating all 10 duplicated post-ADB state copy blocks.
  - Unify `applyPreset` and `applyAuditRecommendations` into one clean `applySelectedOptimizations(...)` path.
  - Derive `notificationTargets` cleanly from state (`selectedNotifPackages + customNotifInput`) instead of mutable `lastNotificationTargets`.
  - Remove redundant `logs: List<String>` field from `MainUiState` (format directly from `logEntries` when building reports/UI).
- [x] **2.3 Naming & Dead-Code Purge**
  - Rename:
    - `ui/theme/KitKatTheme.kt` -> `ui/theme/AppTheme.kt` (`XachAndGoExtendedColors`, `LocalAppColors`, `primaryGreen`, `primaryGreenDark`)
    - `ui/components/KitKatComponents.kt` -> `ui/components/AppComponents.kt` (`GroupedSurface`, `GroupedRow`, `SectionHeader`, `BrandBadge`, `PillActionButton`, `SearchBar`, `ToggleSwitch`, `AppAvatar`)
    - `ui/components/KitKatIcons.kt` -> `ui/components/AppIcons.kt` (keep only used icons; delete the 8 dead icons)
    - `DroidTuneUiTest.kt` -> `XachAndGoUiTest.kt`
  - Delete dead components (`KitKatCard`, `FeatureIconBox`, `SelectableTweakButton`) and all ~25+ orphaned properties in `AppStrings.kt`, keeping `AppStringsTest.kt` strictly synchronized.

---

### Phase 3 — Repository Cleanup & Documentation Sync
**Goal:** Minimalist, consistent repository layout with zero legacy references, clean `.github/` metadata, and accurate bilingual docs.

- [x] **3.1 Clean Build, Scripts & Workflows**
  - Update comments, keystore test CN, and property hints in `app/build.gradle.kts`, `keystore.properties.example`, `scripts/setup-android-env.ps1`, `scripts/verify-apk.ps1`, `scripts/validate_drivers.py` to `Xach & Go` (`XACHANDGO_*` primary env/Gradle props with `DROIDTUNE_*` fallback so existing GitHub Secrets continue working seamlessly).
  - Fix `.github/ISSUE_TEMPLATE/bug_report.yml` to reference **Home tab** and **Settings tab -> Diagnostics** (not Connect/Rollback tabs).
  - Verify `.gitignore`, `.gitattributes` (LF line endings across all `.kt`, `.kts`, `.xml`, `.json`, `.md`, `.yml`), and confirm zero stray/temp files or unused drawables in `res/`.
  - Note on workspace root: `e:\Anti\xach-and-go\XachAndGo\` is the git root; keep the repo root spotless (no stray artifacts outside `build/` and `.toolchain/`).
- [x] **3.2 Update Documentation (`README.md`, `README.vi.md`, `docs/ARCHITECTURE.md`, `docs/DRIVER_GUIDE.md`, `CHANGELOG.md`, `PLAN.md`)**
  - Sync module/file names (`AppTheme.kt`, `AppComponents.kt`, `AppIcons.kt`, `XachAndGoUiTest.kt`), exact UI flow screenshots/descriptions, test suite list, and `CHANGELOG.md` entry for the Final Version release (`v3.0.0` or `v2.3.0` — confirm version tag before tagging).
  - Update `PLAN.md` to reflect completed final state.

---

### Phase 4 — Full Local Verification Gate
**Goal:** Zero failures, zero lint errors, verified Release APK `< 50 MB` and valid signatures.

- [x] **4.1 Driver & Schema Validation**: `python scripts/validate_drivers.py`
- [x] **4.2 Full Test & Lint Gate**: `.\gradlew.bat testDebugUnitTest lintDebug --no-daemon`
- [x] **4.3 Release APK & Badging Verification**: `.\scripts\verify-apk.ps1` (verify Debug + Release + AndroidTest APKs build, Release APK `< 50 MB`, `apksigner verify --print-certs`, `aapt2 dump badging` shows `vn.xachandgo.adb`).
- [ ] **4.4 On-Device / Emulator Smoke Check** (if emulator/device available): install Release APK and run `connectedDebugAndroidTest` + visual UI check across Light/Dark and Phone/Tablet.

---

### Phase 5 — GitHub Repository Finalization via `/browser`
**Goal:** Ship the Final Version cleanly to `Tiendat99/XachAndGo` and polish every public detail in the browser.

- [ ] **5.1 Git Commit, Push & Version Tag**: Push clean commits to `main` and push the final release tag `v*` to trigger `android-ci.yml` and `release-apk.yml`.
- [ ] **5.2 Open `/browser` on `https://github.com/Tiendat99/XachAndGo` & Polish**:
  - Update **About** section: crisp description, website/latest release URL, and topics (`android`, `wireless-adb`, `adb`, `kotlin`, `jetpack-compose`, `material3`, `debloat`, `vietnamese`).
  - Confirm **Actions** (`Android CI` & `Release Signed APK`) complete green on the final commit & tag.
  - Inspect & polish the **Latest Release** page (verify `XachAndGo.apk`, `XachAndGo.apk.sha256`, clean release notes, and signing cert SHA-256).
  - Verify `README.md` / `README.vi.md` badges, Mermaid diagram, and Issue/PR templates render cleanly.

---

## 3. Baseline Reference (Current `v2.2.0` Capabilities & Verification)

- **Package ID:** `vn.xachandgo.adb` (`minSdk = 29`, `targetSdk = 35`, `< 50 MB` APK budget with R8 Full Mode).
- **Standalone Wireless ADB:** `LocalAdbManager` (RSA-2048 + X.509 v3), `PersistentAdbShellSession`, `SafeAdbStreamOpener`, `WirelessAdbDiscovery`, `AdbSetupInspector`, `WirelessPairingNotificationService`.
- **Fail-Closed Safety & Rollback:** `SafetyGate` (17 `SafeActionType`s, `first_api_level >= 29`, `CORE_SYSTEM` + OEM `protectedPackages`, `Recommended`-only debloat), 3-stage debloat fallback (`disable-user` -> `uninstall -k --user 0` -> `suspend`), 11-type `SnapshotManager`, `GitHubUpdateChecker` (SHA-256 + signing cert check).
- **15 SHA-256-Verified OEM Drivers:** `drivers/manifest.json` covering Samsung, Xiaomi, OPPO/OnePlus/realme, vivo/iQOO, Lenovo CN, HONOR CN, ZTE/Nubia/RedMagic CN, Meizu CN, Huawei CN, Google Pixel, and Generic Global.
- **Verification Commands:**
  1. `python scripts/validate_drivers.py`
  2. `.\gradlew.bat testDebugUnitTest lintDebug --no-daemon`
  3. `.\scripts\verify-apk.ps1`
