## Summary

<!-- Briefly describe what this PR changes or optimizes, and why. -->

## Type of Change

- [ ] App / Engine optimization (`OptimizationEngine`, `LocalAdbManager`, performance, APK size)
- [ ] UI / UX improvement (`MainActivity`, `MainViewModel`, accessibility, localization)
- [ ] Safety / Device detection (`SafetyGate`, `DeviceInspector`, `SnapshotManager`)
- [ ] OEM Driver update (`drivers/*.json` / `drivers/manifest.json`)
- [ ] Bug fix
- [ ] Tests / CI / Documentation

## Related Issue

<!-- Closes #123 (if applicable) -->

## Devices / Environment Tested

- **Device / Emulator:** e.g., Xiaomi 14 (HyperOS CN, Android 15) / Robolectric API 35
- **ROM Region & `first_api_level`:** e.g., `CN` / `34`

## Pre-Review Checklist

- [ ] Changes stay focused and follow Kotlin official style (`kotlin.code.style=official`)
- [ ] Fail-Closed `SafetyGate` invariants and `SnapshotManager` pre-mutation rollback rules remain intact
- [ ] If any `drivers/*.json` file changed, ran `python3 scripts/validate_drivers.py --sync` (LF endings + SHA-256)
- [ ] Ran `./gradlew testDebugUnitTest lintDebug` (or `.\scripts\verify-apk.ps1` on Windows) and all checks pass
- [ ] Added or updated unit / Robolectric / Compose tests for behavioral changes
- [ ] Release APK remains under the **50 MB** budget without unnecessary dependencies
