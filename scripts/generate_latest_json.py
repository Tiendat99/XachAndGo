#!/usr/bin/env python3
"""
Generates a deterministic LF-ended latest.json manifest matching
AppUpdateChecker.parseLatestManifestJson() for static update checks via
raw.githubusercontent.com.

Usage:
  python3 scripts/generate_latest_json.py \
    --tag v2.1.0 \
    --repo Tiendat99/XachAndGo \
    --apk XachAndGo.apk \
    --notes-file release-notes-header.md \
    --output latest.json
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import sys
from urllib.parse import quote

REPO_RE = re.compile(r"^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")


def normalize_version_display(tag: str) -> str:
    stripped = tag.strip().lstrip("vV")
    return stripped or tag.strip()


def validate_repo(repo: str) -> str:
    clean = repo.strip().strip("/")
    if not REPO_RE.match(clean):
        raise ValueError(f"Invalid GitHub repository '{repo}' (expected owner/repo)")
    owner, name = clean.split("/")
    if owner in {".", ".."} or name in {".", ".."}:
        raise ValueError(f"Invalid GitHub repository '{repo}'")
    return clean


def build_manifest(
    tag: str,
    repo: str,
    apk_path: Path,
    title: str | None = None,
    notes_file: Path | None = None,
    published_at: str | None = None,
) -> dict[str, str | int]:
    version_tag = tag.strip()
    if not version_tag:
        raise ValueError("--tag must not be empty")
    if any(ch in version_tag for ch in ("/", "\\", " ", "\r", "\n")) or ".." in version_tag:
        raise ValueError(f"Invalid release tag '{tag}'")

    clean_repo = validate_repo(repo)
    if not apk_path.is_file():
        raise FileNotFoundError(f"APK file not found: {apk_path}")

    version_name = normalize_version_display(version_tag)
    apk_file_name = apk_path.name
    encoded_apk_name = quote(apk_file_name, safe=".-_")
    encoded_tag = quote(version_tag, safe=".-_+~")
    apk_size_bytes = apk_path.stat().st_size

    release_notes = ""
    if notes_file is not None:
        if not notes_file.is_file():
            raise FileNotFoundError(f"Notes file not found: {notes_file}")
        release_notes = notes_file.read_text(encoding="utf-8").replace("\r\n", "\n").strip()

    resolved_title = (title or "").strip() or f"Xach & Go {version_name}"
    resolved_published_at = (
        (published_at or "").strip()
        or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    )

    base_download_url = f"https://github.com/{clean_repo}/releases/download/{encoded_tag}"
    return {
        "versionTag": version_tag,
        "versionName": version_name,
        "title": resolved_title,
        "releaseNotes": release_notes,
        "htmlUrl": f"https://github.com/{clean_repo}/releases/tag/{encoded_tag}",
        "apkDownloadUrl": f"{base_download_url}/{encoded_apk_name}",
        "apkFileName": apk_file_name,
        "apkSizeBytes": apk_size_bytes,
        "sha256Url": f"{base_download_url}/{encoded_apk_name}.sha256",
        "publishedAt": resolved_published_at,
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Generate deterministic LF-ended latest.json for Xach & Go in-app updates."
    )
    parser.add_argument("--tag", required=True, help="Release git tag (e.g. v2.1.0)")
    parser.add_argument("--repo", required=True, help="GitHub repository in owner/repo format")
    parser.add_argument("--apk", required=True, type=Path, help="Path to the built APK file")
    parser.add_argument("--output", required=True, type=Path, help="Destination path for latest.json")
    parser.add_argument("--title", default=None, help="Optional release title override")
    parser.add_argument("--notes-file", default=None, type=Path, help="Optional path to release notes markdown")
    parser.add_argument("--published-at", default=None, help="Optional ISO-8601 UTC timestamp")
    args = parser.parse_args(argv)

    try:
        manifest = build_manifest(
            tag=args.tag,
            repo=args.repo,
            apk_path=args.apk,
            title=args.title,
            notes_file=args.notes_file,
            published_at=args.published_at,
        )
    except (ValueError, FileNotFoundError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1

    args.output.parent.mkdir(parents=True, exist_ok=True)
    payload = json.dumps(manifest, indent=2, ensure_ascii=False) + "\n"
    args.output.write_bytes(payload.encode("utf-8"))
    print(f"Generated {args.output} for {manifest['versionTag']} ({manifest['apkSizeBytes']} bytes)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
