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

If your device needs new ROM region system properties, inspect `DeviceInspector.detectRegion()` in `app/src/main/java/vn/xachandgo/adb/core/DeviceInspector.kt` and add matching unit tests in `DeviceInspectorTest.kt`.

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

---

## 5. Complete Worked Examples

### Example A: Adding a New China Tablet Profile (e.g., `iqoo_pad_cn` / Tablet Case)

When adding a new CN tablet or brand family (for example, an iQOO Pad or Redmi Pad variant that needs its own bloatware/protected list):

1. **Check Region Detection (`DeviceInspector.kt`)**:
   - Inspect `DeviceInspector.detectRegion()` (`app/src/main/java/vn/xachandgo/adb/core/DeviceInspector.kt`).
   - Confirm which `ro.*` property identifies CN vs. Global on that tablet (for vivo/iQOO: `ro.vivo.product.overseas = "no"` or `localeRegion == "CN"`). If a new OEM property is needed, add a unit test in `DeviceInspectorTest.kt`.
2. **Create `drivers/<id>.json` (LF line endings)**:
   ```json
   {
     "id": "iqoo_pad_cn",
     "brand": "iQOO Pad (OriginOS CN Tablet)",
     "gmsCapable": true,
     "needsNotificationFix": true,
     "supportsLocaleForce": true,
     "limitations": [
       "Some OriginOS system packages reject `pm disable-user` without root; Xach & Go falls back to reversible `pm uninstall -k --user 0` or `pm suspend --user 0`."
     ],
     "autostartComponent": "com.iqoo.secure/com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
     "protectedPackages": [
       "com.bbk.launcher2",
       "com.vivo.permissionmanager",
       "com.vivo.pushservice"
     ],
     "tweaks": [
       {
         "id": "gaming_144hz_refresh",
         "category": "display",
         "titleVi": "Ưu tiên tần số quét 144Hz",
         "titleEn": "Prefer 144Hz Refresh Rate",
         "descVi": "Giữ màn hình tablet ở mức 144Hz mượt cho game và cuộn trang.",
         "descEn": "Requests 144Hz refresh rate on supported gaming tablets.",
         "minSdk": 30,
         "recommendedDefault": false,
         "settings": [
           { "namespace": "system", "key": "min_refresh_rate", "value": "144.0" },
           { "namespace": "system", "key": "peak_refresh_rate", "value": "144.0" }
         ]
       }
     ],
     "bloatware": [
       {
         "pkg": "com.vivo.browser",
         "label": "vivo Browser (Nội địa)",
         "removal": "Recommended",
         "desc": "Trình duyệt nội địa có tin tức tiếng Trung"
       }
     ]
   }
   ```
3. **Register in `drivers/manifest.json`**:
   Add the matching manifest entry (`id`, `brand`, `region: "CN"`, `file: "iqoo_pad_cn.json"`, `manufacturers`, and identical `gmsCapable`, `needsNotificationFix`, `supportsLocaleForce` flags).
4. **Sync SHA-256 & Validate**:
   ```bash
   python3 scripts/validate_drivers.py --sync
   python3 scripts/validate_drivers.py
   ./gradlew testDebugUnitTest --no-daemon
   ```

### Example B: Adding a New Safe Tweak to `ALLOWED_TWEAK_SETTINGS` (Both Kotlin & Python!)

Every setting key used in `drivers/*.json` `tweaks[].settings[]` **must** be declared in **two places** so runtime `SafetyGate` and CI `validate_drivers.py` stay in sync. For example, to allow `("global", "animator_duration_scale")` or a new binary setting `("global", "example_safe_flag")`:

1. **Allowlist in `app/src/main/java/vn/xachandgo/adb/core/SafetyGate.kt`** (`ALLOWED_TWEAK_SETTINGS`):
   ```kotlin
   ("global" to "example_safe_flag") to { it in ALLOWED_BINARY_FLAGS },
   ```
   *(For numeric bounds, use `(it.toIntOrNull() ?: -1) in 150..1000` or a dedicated `isValid...` helper.)*
2. **Mirror the exact same rule in `scripts/validate_drivers.py`** (`ALLOWED_TWEAK_SETTINGS`):
   ```python
   ("global", "example_safe_flag"): {"0", "1"},
   ```
   *(For numeric ranges in Python, use `(min_val, max_val)`, e.g., `(150, 1000)` for ints or `(0.0, 240.0)` for floats.)*
3. **Use it in `drivers/<id>.json`** under `tweaks[]` and add a unit test in `app/src/test/java/vn/xachandgo/adb/core/SafetyGateTest.kt` verifying both valid values (Allowed) and out-of-range/injection values (Blocked).
4. **Run `python3 scripts/validate_drivers.py --sync`** and `./gradlew testDebugUnitTest --no-daemon` (`DriverCatalogValidationTest` tests live `drivers/*.json` against `SafetyGate` directly).
