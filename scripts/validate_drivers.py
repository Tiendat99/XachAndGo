#!/usr/bin/env python3
"""
Validates DroidTune VN OEM driver JSON files and manifest SHA-256 checksums.
Usage:
  python scripts/validate_drivers.py            # Verify schema, safety rules, and SHA-256
  python scripts/validate_drivers.py --sync     # Normalize LF endings and sync sha256 in manifest.json
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DRIVERS_DIR = ROOT / "drivers"
MANIFEST_PATH = DRIVERS_DIR / "manifest.json"

PACKAGE_RE = re.compile(r"^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$")
CORE_SYSTEM_PACKAGES = {
    "android",
    "com.android.systemui",
    "com.android.settings",
    "com.android.phone",
    "com.android.providers.settings",
    "com.android.providers.contacts",
    "com.android.providers.telephony",
    "com.android.shell",
    "com.android.packageinstaller",
    "com.google.android.packageinstaller",
    "com.google.android.gms",
    "com.google.android.gsf",
    "com.android.vending",
}
TWEAK_ID_RE = re.compile(r"^[a-z][a-z0-9_]{1,47}$")
VALID_TWEAK_CATEGORIES = {"battery", "performance", "privacy", "system", "display"}
ALLOWED_TWEAK_SETTINGS: dict[tuple[str, str], set[str] | tuple[int, int] | tuple[float, float]] = {
    ("global", "ble_scan_always_enabled"): {"0", "1"},
    ("global", "wifi_scan_always_enabled"): {"0", "1"},
    ("global", "wifi_scan_throttle_enabled"): {"0", "1"},
    ("global", "activity_starts_logging_enabled"): {"0", "1"},
    ("global", "cached_apps_freezer"): {"enabled", "disabled", "device_default"},
    ("global", "settings_enable_monitor_phantom_procs"): {"false", "true"},
    ("global", "adaptive_battery_management_enabled"): {"0", "1"},
    ("global", "app_standby_enabled"): {"0", "1"},
    ("global", "app_auto_restriction_enabled"): {"0", "1"},
    ("global", "personalized_ad_enabled"): {"0", "1"},
    ("global", "sem_enhanced_cpu_responsiveness"): {"0", "1"},
    ("global", "enhanced_processing"): {"0", "1", "2"},
    ("global", "disable_window_blurs"): {"0", "1"},
    ("global", "ram_expand_size"): {"0", "1024", "2048", "4096", "6144", "8192"},
    ("global", "captive_portal_mode"): {"0", "1", "2"},
    ("global", "stay_on_while_plugged_in"): {"0", "1", "2", "3", "7"},
    ("secure", "upload_log_pref"): {"0", "1"},
    ("secure", "upload_deferred_log_files_allowed"): {"0", "1"},
    ("secure", "speed_mode_enable"): {"0", "1"},
    ("secure", "send_action_app_error"): {"0", "1"},
    ("secure", "tap_duration_threshold"): {"0", "0.0", "0.1"},
    ("secure", "long_press_timeout"): (150, 1000),
    ("secure", "multi_press_timeout"): (150, 1000),
    ("system", "nearby_scanning_enabled"): {"0", "1"},
    ("system", "samsung_errorlog_agree"): {"0", "1"},
    ("system", "send_security_reports"): {"0", "1"},
    ("system", "min_refresh_rate"): (0.0, 240.0),
    ("system", "peak_refresh_rate"): (0.0, 240.0),
    ("system", "font_scale"): (0.85, 1.30),
}


def sha256_lf(path: Path, normalize_lf: bool = False) -> str:
    raw = path.read_bytes()
    if normalize_lf and b"\r\n" in raw:
        raw = raw.replace(b"\r\n", b"\n")
        path.write_bytes(raw)
    return hashlib.sha256(raw).hexdigest()


def validate(sync: bool) -> int:
    if not MANIFEST_PATH.exists():
        print(f"ERROR: Missing {MANIFEST_PATH}", file=sys.stderr)
        return 1

    if sync:
        raw_manifest = MANIFEST_PATH.read_bytes().replace(b"\r\n", b"\n")
        MANIFEST_PATH.write_bytes(raw_manifest)

    manifest = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    errors: list[str] = []

    if manifest.get("schemaVersion") != 1:
        errors.append(f"Expected schemaVersion=1, got {manifest.get('schemaVersion')}")
    if manifest.get("minFirstApiLevel") != 29:
        errors.append(f"Expected minFirstApiLevel=29, got {manifest.get('minFirstApiLevel')}")

    drivers = manifest.get("drivers", [])
    if not isinstance(drivers, list) or len(drivers) < 15:
        errors.append(f"Expected at least 15 drivers in manifest, got {len(drivers)}")

    seen_ids: set[str] = set()
    for entry in drivers:
        did = entry.get("id", "")
        fname = entry.get("file", "")
        if not did or not fname:
            errors.append(f"Manifest entry missing id/file: {entry}")
            continue
        if did in seen_ids:
            errors.append(f"Duplicate driver id in manifest: {did}")
        seen_ids.add(did)

        fpath = DRIVERS_DIR / fname
        if not fpath.exists():
            errors.append(f"Missing driver file: {fpath}")
            continue

        raw_bytes = fpath.read_bytes()
        if not sync and b"\r\n" in raw_bytes:
            errors.append(f"{fname} contains CRLF line endings (expected LF for GitHub Raw SHA-256 parity)")

        actual_sha = sha256_lf(fpath, normalize_lf=sync)
        if sync:
            entry["sha256"] = actual_sha
        else:
            expected_sha = entry.get("sha256", "")
            if not expected_sha:
                errors.append(f"{fname} missing sha256 in manifest.json")
            elif expected_sha.lower() != actual_sha.lower():
                errors.append(f"{fname} sha256 mismatch: manifest={expected_sha} actual={actual_sha}")

        drv = json.loads(fpath.read_text(encoding="utf-8"))
        if drv.get("id") != did:
            errors.append(f"{fname} id={drv.get('id')} != manifest id={did}")
        if bool(drv.get("gmsCapable")) != bool(entry.get("gmsCapable")):
            errors.append(f"{fname} gmsCapable mismatch with manifest")
        if bool(drv.get("supportsLocaleForce")) != bool(entry.get("supportsLocaleForce")):
            errors.append(f"{fname} supportsLocaleForce mismatch with manifest")
        if "needsNotificationFix" not in drv or not isinstance(drv.get("needsNotificationFix"), bool):
            errors.append(f"{fname} missing boolean needsNotificationFix")
        elif "needsNotificationFix" not in entry or bool(drv.get("needsNotificationFix")) != bool(entry.get("needsNotificationFix")):
            errors.append(f"{fname} needsNotificationFix mismatch with manifest")

        tweaks = drv.get("tweaks", [])
        if not isinstance(tweaks, list) or len(tweaks) == 0:
            errors.append(f"{fname} tweaks must be a non-empty list")
        else:
            seen_tweak_ids: set[str] = set()
            for tw in tweaks:
                tid = tw.get("id", "")
                cat = tw.get("category", "")
                min_sdk = tw.get("minSdk", 29)
                if not TWEAK_ID_RE.match(tid):
                    errors.append(f"{fname} invalid tweak id '{tid}'")
                elif tid in seen_tweak_ids:
                    errors.append(f"{fname} duplicate tweak id '{tid}'")
                seen_tweak_ids.add(tid)
                if cat not in VALID_TWEAK_CATEGORIES:
                    errors.append(f"{fname} invalid tweak category '{cat}' for {tid}")
                if not tw.get("titleVi") or not tw.get("titleEn"):
                    errors.append(f"{fname} tweak '{tid}' missing titleVi/titleEn")
                if not isinstance(min_sdk, int) or min_sdk < 29 or min_sdk > 40:
                    errors.append(f"{fname} tweak '{tid}' invalid minSdk={min_sdk}")
                settings = tw.get("settings", [])
                if not isinstance(settings, list) or len(settings) == 0:
                    errors.append(f"{fname} tweak '{tid}' missing settings list")
                    continue
                for s in settings:
                    ns = s.get("namespace", "")
                    key = s.get("key", "")
                    val = str(s.get("value", ""))
                    rule = ALLOWED_TWEAK_SETTINGS.get((ns, key))
                    if rule is None:
                        errors.append(f"{fname} tweak '{tid}' uses non-allowlisted setting {ns}/{key}")
                    elif isinstance(rule, tuple):
                        lo, hi = rule
                        if isinstance(lo, float) or isinstance(hi, float):
                            try:
                                fval = float(val)
                            except ValueError:
                                errors.append(f"{fname} tweak '{tid}' invalid float value '{val}' for {ns}/{key}")
                            else:
                                if not (lo <= fval <= hi):
                                    errors.append(f"{fname} tweak '{tid}' out-of-range float '{val}' for {ns}/{key}")
                        elif not val.isdigit() or not (lo <= int(val) <= hi):
                            errors.append(f"{fname} tweak '{tid}' invalid int value '{val}' for {ns}/{key}")
                    elif val not in rule:
                        errors.append(f"{fname} tweak '{tid}' invalid value '{val}' for {ns}/{key}")

        protected = set(drv.get("protectedPackages", []))
        for p in protected:
            if not PACKAGE_RE.match(p):
                errors.append(f"{fname} invalid protected package name: {p}")

        bloatware = drv.get("bloatware", [])
        if not isinstance(bloatware, list):
            errors.append(f"{fname} bloatware must be a list")
            continue

        for b in bloatware:
            pkg = b.get("pkg", "")
            removal = b.get("removal", "")
            if not PACKAGE_RE.match(pkg):
                errors.append(f"{fname} invalid bloatware package name: {pkg}")
            if removal not in {"Recommended", "Advanced", "Expert", "Unsafe"}:
                errors.append(f"{fname} invalid removal tier '{removal}' for {pkg}")
            if pkg in CORE_SYSTEM_PACKAGES or pkg in protected:
                errors.append(f"{fname} bloatware '{pkg}' overlaps protected/core system packages!")

    if sync:
        out = json.dumps(manifest, indent=2, ensure_ascii=False) + "\n"
        MANIFEST_PATH.write_bytes(out.encode("utf-8"))
        print(f"Synced LF line endings and SHA-256 checksums for {len(drivers)} drivers.")

    if errors:
        for e in errors:
            print(f"ERROR: {e}", file=sys.stderr)
        return 1

    print(f"OK: Validated {len(drivers)} OEM drivers and SHA-256 checksums in {MANIFEST_PATH}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--sync", action="store_true", help="Normalize LF and update manifest sha256")
    args = parser.parse_args()
    return validate(sync=args.sync)


if __name__ == "__main__":
    raise SystemExit(main())
