# Contributing to Xach & Go

Thank you for helping improve **Xach & Go** (`vn.droidtune.adb`)! Community pull requests are warmly welcome—whether you are optimizing app performance, hardening `SafetyGate`, refining Jetpack Compose UI/UX, expanding tests, or adding OEM driver profiles.

All pull requests are reviewed by the project maintainer ([@Tiendat99](https://github.com/Tiendat99)) before merging into `main`.

---

## Ways to Contribute

- **App & Engine Optimizations**: Improve ADB connection stability, shell batching, `OptimizationEngine` actions, `DeviceInspector` ROM detection, or `SnapshotManager` rollback coverage.
- **UI & Accessibility**: Enhance Material 3 screens (`ui/screens/`, `ui/components/`), Phone/Tablet responsiveness, or Vietnamese/English localization (`AppStrings.kt`).
- **OEM Driver Profiles (`drivers/*.json`)**: Add verified bloatware lists, `protectedPackages`, or `autostartComponent` mappings for Android 10+ (`first_api_level >= 29`) devices.
- **Tests & Documentation**: Add JVM/Robolectric/Compose UI tests or clarify setup and device troubleshooting guides.

---

## Development Setup

### Prerequisites

- **JDK 17** (Eclipse Temurin recommended)
- **Android SDK** with:
  - `platform-tools` (`adb`)
  - `platforms;android-35`
  - `build-tools;35.0.0`
- **Python 3.10+** (for `scripts/validate_drivers.py`)
- **Git** with LF line endings preserved for `.json`, `.kt`, `.kts`, `.md`, and `.yml` files (configured in `.gitattributes`)

### Option A — Automated Windows Setup (Recommended on Windows)

```powershell
git clone https://github.com/Tiendat99/XachAndGo.git xach-and-go
cd xach-and-go
.\scripts\setup-android-env.ps1
```

This installs Temurin JDK 17, verifies the Gradle 8.9 wrapper SHA-256, downloads Android SDK API 35 into `.toolchain/` (gitignored), writes `local.properties`, and creates a local test keystore under `keystore/`.

Run full local validation + Debug/Release/AndroidTest APK builds:

```powershell
.\scripts\verify-apk.ps1
```

If a physical device or emulator is attached via `adb`, append `-InstallOnDevice` to install the Release APK and run `connectedDebugAndroidTest`.

### Option B — Standard Setup (Linux / macOS / Android Studio)

1. Ensure `JAVA_HOME` points to JDK 17 and `ANDROID_HOME` points to your Android SDK (API 35 + Build-Tools 35.0.0 + Platform-Tools).
2. Validate drivers and run unit tests + Android Lint:

```bash
python3 scripts/validate_drivers.py
chmod +x gradlew
./gradlew testDebugUnitTest lintDebug --no-daemon
```

3. Build Debug, Release, and Instrumented Test APKs:

```bash
./gradlew assembleDebug assembleRelease assembleDebugAndroidTest --no-daemon
```

---

## Pull Request Workflow

1. **Fork** [`Tiendat99/XachAndGo`](https://github.com/Tiendat99/XachAndGo) and create a focused branch from `main`:
   - `feat/<short-topic>` for new capabilities or OEM drivers
   - `fix/<short-topic>` for bug fixes
   - `perf/<short-topic>` for size, memory, startup, or ADB batching optimizations
   - `docs/<short-topic>` for documentation improvements
2. **Keep changes scoped**: Avoid unrelated formatting churn or touching production signing configurations.
3. **Never weaken safety invariants**:
   - Do not bypass `SafetyGate` checks (ADB connected, `first_api_level >= 29`, `CORE_SYSTEM`, `protectedPackages`, `Recommended`-only debloat).
   - Every new mutating action must record a pre-mutation `SnapshotEntry` via `SnapshotManager` and clean it up if the ADB shell command fails.
   - Validate all user/driver-supplied identifiers with strict regexes before executing shell commands.
4. **Respect the Lean APK budget**: Keep the Release APK well under **50 MB** (R8 Full Mode + resource shrinking enabled; avoid heavy third-party dependencies when Android/JDK standard APIs suffice).
5. **Test everything before opening a PR**:
   - Run `python3 scripts/validate_drivers.py` (use `--sync` if you modified `drivers/*.json` or `drivers/manifest.json`).
   - Run `./gradlew testDebugUnitTest lintDebug --no-daemon` (or `.\scripts\verify-apk.ps1` on Windows).
   - Add or update unit/Robolectric/UI tests in `app/src/test/` for any behavioral change.
6. **Open a Pull Request** targeting `main` and fill out `.github/PULL_REQUEST_TEMPLATE.md`. `@Tiendat99` is automatically assigned for review via `.github/CODEOWNERS`, and GitHub Actions (`.github/workflows/android-ci.yml`) will validate drivers, run unit/Compose tests + Lint, build Debug/Release/AndroidTest APKs, and check the `< 50 MB` APK size and signature.

---

## Adding or Updating OEM Drivers

See [docs/DRIVER_GUIDE.md](docs/DRIVER_GUIDE.md) for the complete `manifest.json` and driver JSON specification. If your driver adds a new `(namespace, key)` tweak setting, you must allowlist it in both `SafetyGate.ALLOWED_TWEAK_SETTINGS` (`SafetyGate.kt`) and `ALLOWED_TWEAK_SETTINGS` (`scripts/validate_drivers.py`). Every driver PR **must** run:

```bash
python3 scripts/validate_drivers.py --sync
```

before committing so LF line endings and SHA-256 digests in `drivers/manifest.json` match GitHub Raw bytes.

---

## Code Style & Commit Messages

- Follow the official Kotlin coding conventions (`kotlin.code.style=official` in `gradle.properties`).
- Keep commits clear and descriptive (e.g., `feat(driver): add ...`, `fix(adb): ...`, `perf(ui): ...`, `docs: ...`).
- Never commit `keystore.properties`, production `.jks`/`.keystore` files, `local.properties`, or `.toolchain/`.
