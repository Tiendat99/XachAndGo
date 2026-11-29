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
