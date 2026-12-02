# OEM Driver Authoring Guide

**Xach & Go** fetches only `drivers/manifest.json` and **one matching `<driver_id>.json`** per device. This guide explains how to add or update OEM driver profiles safely via Pull Request.

---

## 1. File Layout

All driver files live in `drivers/` and **must use LF (`\n`) line endings** so GitHub Raw responses match the local SHA-256 checksums byte-for-byte (enforced in `.gitattributes` and `scripts/validate_drivers.py`).

```text
drivers/
├── manifest.json          # Index of all OEM profiles + SHA-256 checksums
├── xiaomi_cn.json         # Individual driver JSON referenced by manifest.json
├── xiaomi_global.json
└── ...
```

---

## 2. `drivers/manifest.json` Schema

Top-level fields:
- `schemaVersion` (`int`): Must be `1`.
- `minFirstApiLevel` (`int`): Must be `29` (Android 10+ / 2020+ devices).
- `drivers` (`array`): At least 15 driver objects.

Each entry in `drivers[]`:

| Field | Type | Description |
|---|---|---|
| `id` | `string` | Unique driver ID (must match `"id"` inside `<file>`) |
| `brand` | `string` | Human-readable brand/series label |
| `region` | `string` | `"CN"`, `"GLOBAL"`, or `"CARRIER"` (matched against `RomRegion`) |
| `os` | `string` | ROM / skin name (e.g., `"HyperOS / MIUI CN"`) |
| `file` | `string` | Filename inside `drivers/` (e.g., `"xiaomi_cn.json"`) |
| `manufacturers` | `string[]` | Lowercase tokens matched against `Build.MANUFACTURER` or `Build.BRAND` |
| `gmsCapable` | `boolean` | Must match `"gmsCapable"` in `<file>` (`false` for Huawei CN) |
| `needsNotificationFix` | `boolean` | Must match `"needsNotificationFix"` in `<file>` (`true` only on ROMs with delayed background notifications) |
| `supportsLocaleForce` | `boolean` | Must match `"supportsLocaleForce"` in `<file>` (`true` only for CN ROMs supporting `vi-VN`) |
| `sha256` | `string` | Lowercase hex SHA-256 of `<file>` with LF endings (auto-updated by `--sync`) |

### Routing Precedence (`GitHubDriverLoader.matchManifestEntry`)

1. Finds entries where any token in `manufacturers` is a substring of `device.manufacturer` or `device.brand`.
2. Prefers an entry whose `region` matches `device.romRegion.name`.
3. Falls back to the first manufacturer-matching entry, and finally to `generic_global`.

If your device needs new ROM region system properties, inspect `DeviceInspector.detectRegion()` in `app/src/main/java/vn/droidtune/adb/core/DeviceInspector.kt` and add matching unit tests in `DeviceInspectorTest.kt`.

---

## 3. Individual Driver JSON Schema (`drivers/<id>.json`)

```json
{
  "id": "xiaomi_cn",
  "brand": "Xiaomi / Redmi (HyperOS CN)",
  "gmsCapable": true,
  "needsNotificationFix": true,
  "supportsLocaleForce": true,
  "limitations": [
    "Optional user-facing notes shown in Settings."
  ],
  "autostartComponent": "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
  "protectedPackages": [
    "com.miui.securitycenter",
    "com.miui.home",
    "com.xiaomi.xmsf"
  ],
  "tweaks": [
    {
      "id": "ble_scan_off",
      "category": "battery",
      "titleVi": "Tắt quét Bluetooth nền",
      "titleEn": "Disable Background BLE Scan",
      "descVi": "Ngăn quét thiết bị BLE ngầm khi tắt Bluetooth để tiết kiệm pin chờ.",
      "descEn": "Stops background BLE beacon scanning when Bluetooth is off.",
      "minSdk": 29,
      "settings": [
        { "namespace": "global", "key": "ble_scan_always_enabled", "value": "0" }
      ]
    }
  ],
  "bloatware": [
    {
      "pkg": "com.miui.analytics",
      "label": "MIUI Analytics",
      "removal": "Recommended",
      "desc": "Telemetry & system ads"
    }
  ]
}
```

### Field Rules & Safety Invariants

- **`protectedPackages`**: OEM-critical packages (security center, launcher, push framework, system services). Every entry must pass `^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$`.
- **`tweaks[]`**: Optional/recommended OEM system tweaks displayed on the **Tweaks** tab and included in presets. Each tweak requires:
  - `id`: unique within the driver, matching `^[a-z][a-z0-9_]{1,47}$`.
  - `category`: one of `"battery"`, `"performance"`, `"privacy"`, `"system"`, or `"display"`.
  - `titleVi`, `titleEn`, `descVi`, `descEn`: bilingual UI strings.
  - `minSdk`: integer between `29` and `40`.
  - `settings[]`: non-empty list of `{ "namespace": "global"|"secure"|"system", "key": "...", "value": "..." }`. Every `(namespace, key, value)` **must** be allowlisted in both `SafetyGate.ALLOWED_TWEAK_SETTINGS` (`SafetyGate.kt`) and `ALLOWED_TWEAK_SETTINGS` (`scripts/validate_drivers.py`), including numeric bounds such as `system/min_refresh_rate` & `system/peak_refresh_rate` (`0.0..240.0`), `system/font_scale` (`0.85..1.30`), and `secure/long_press_timeout` & `secure/multi_press_timeout` (`150..1000`).
- **`limitations[]`**: Optional user-facing OEM caveats shown in Settings / Driver diagnostics.
- **`bloatware[].pkg`**: Must be a valid package name and **must NEVER overlap** with `ProtectedPackages.CORE_SYSTEM` or this driver's `protectedPackages`.
- **`bloatware[].removal`**: Must be one of:
  - `"Recommended"` — Safe to disable (`pm disable-user --user 0`) on the **Apps** tab.
  - `"Advanced"` — Locked from disabling in the UI; only eligible for freeze (`pm suspend --user 0`) or informational listing when risk depends on user features (e.g., `com.xiaomi.joyose`).
  - `"Expert"` / `"Unsafe"` — Hard-blocked from disabling by `SafetyGate`.
- **`autostartComponent`**: Optional `package/activity` string launched via `ComponentName.unflattenFromString` for the OEM's Autostart settings page. Verify the exported activity exists on real devices before submitting.

---

## 4. Mandatory Validation Before Opening a PR

Whenever you add or modify any file in `drivers/`:

```bash
# 1. Normalize LF line endings and update SHA-256 digests in drivers/manifest.json
python3 scripts/validate_drivers.py --sync

# 2. Verify validation passes cleanly without --sync
python3 scripts/validate_drivers.py

# 3. Run JVM & Robolectric tests (includes DriverCatalogValidationTest)
./gradlew testDebugUnitTest --no-daemon
```

> [!TIP]
> On Windows, running `.\scripts\verify-apk.ps1` automatically runs `validate_drivers.py`, all unit/Compose tests, Android Lint, and Debug/Release APK verification.
