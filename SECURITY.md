# Security Policy

## Supported Versions

Security fixes and driver integrity updates are applied to the `main` branch and the latest tagged release.

| Version / Branch | Supported |
|---|---|
| `main` (latest) | Yes |
| Latest `v*` Release | Yes |
| Older snapshots | No |

## Security Model & Safety Design

Because **Xach & Go** executes local shell commands over Wireless ADB (UID 2000), safety and integrity are core design invariants:

1. **Local Credential Isolation**: RSA-2048 keys (`adb_private.pk8`) and self-signed X.509 v3 certificates (`adb_cert.der`) are generated locally in app-private storage (`filesDir`) and excluded from cloud backups and device-to-device transfers via `app/src/main/res/xml/data_extraction_rules.xml` and `android:allowBackup="false"`.
2. **Driver Integrity Verification**: Remote driver JSON profiles fetched from GitHub Raw are verified against the SHA-256 digests declared in `drivers/manifest.json` before parsing or caching.
3. **Fail-Closed Safety Gate (`SafetyGate`)**:
   - All mutations are blocked when ADB is disconnected or when `first_api_level < 29` (pre-2020 devices).
   - `CORE_SYSTEM` and OEM-specific `protectedPackages` are hard-blocked from disabling or freezing.
   - Only `Recommended`-tier packages can be disabled via `pm disable-user --user 0`.
   - Package names, DNS hostnames, animation scales, refresh rates (`24.0..240.0` or `0`/`default`), font scales (`0.85..1.30`), display DPI (`reset` or `120..640`), standby buckets, Doze `device_config` keys, OEM driver `tweaks[]` settings (`ALLOWED_TWEAK_SETTINGS`), and rollback values (`SAFE_ROLLBACK_VAL_REGEX`) are validated against strict allowlist patterns before command construction, and arguments sent to `sh -c` are POSIX-quoted.
4. **Mandatory Pre-Mutation Snapshots (`SnapshotManager`)**: Every reversible optimization writes its previous state to `rollback_snapshots.json` before executing ADB changes and cleans up the snapshot if the command fails.

## Reporting a Vulnerability

If you discover a security vulnerability—such as shell command injection, driver checksum bypass, unsafe package classification, or credential leakage—please **do not** disclose exploit details in a public issue before the maintainer can review it.

Instead:
1. Prefer opening a **Private Security Advisory** under the repository's **Security** tab on GitHub (`https://github.com/Tiendat99/XachAndGo/security/advisories`).
2. Include clear reproduction steps, affected component (`SafetyGate`, `GitHubDriverLoader`, `LocalAdbManager`, `drivers/*.json`, etc.), and potential impact.
3. Wait for maintainer review (`@Tiendat99`) before publishing details.
