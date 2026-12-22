# Opt Mobileku

[Bahasa Indonesia](README.md) · English

Opt Mobileku is an Android optimizer **without root**, powered by
[Shizuku](https://shizuku.rikka.app/) (shell/ADB privileges, uid 2000).
The app UI is in Indonesian. No ads, no analytics, and **no INTERNET
permission** — everything happens on your own phone and is recorded in
a local log. In short: disable bloatware with Shizuku, tune system
settings, and always keep a way back.

Current version: **v0.8.0**.

## Features

- One-tap presets (Battery Saver / Balanced / Performance) plus a
  Quick Settings tile that cycles them.
- Manual tuning: animation scale, battery saver, adaptive battery,
  ART optimization (`bg-dexopt`), trim all caches.
- Network & display: Private DNS (off / automatic / a hostname you
  enter yourself), global data saver, always-on Wi-Fi scanning, font
  scale, refresh rate, `wm density`/`wm size` with reset. Transsion
  vendor refresh keys (`tran_*`) are only written on Transsion devices
  or when the key already exists.
- App manager: user + system apps (including apps already uninstalled
  for the current user), search, filters, sort by APK size, and a
  conservative curated "commonly removed" bloatware label. Per app:
  APK size (data/cache sizes only if you grant Usage Access), standby
  bucket, Doze whitelist, background restriction, force-stop,
  suspend/unsuspend, disable/enable, uninstall for the current user
  (system apps, reversible), restore, speed-profile compile, and
  Game/Sleep profiles with a snapshot of the original state. The
  uninstalled list can be restored in bulk after a preview and
  confirmation.
- Read-only battery & Doze diagnosis on the home tab. It changes
  nothing and claims no percentage savings.
- Hidden-settings scanner with range/type/denylist guards, a Shizuku
  shell terminal with destructive-command classification and a stop
  button, change/execution logs with secret redaction, and a local
  crash log.
- Backup file export/import: snapshot + app profiles in one versioned
  JSON file with a checksum, via the system file picker. Import
  validates strictly, shows a preview, and restores data only —
  settings are never applied automatically.
- Per-brand Shizuku setup guide in the Info tab.

Without active Shizuku the app runs in view-only mode instead of
pretending buttons work.

## Install

Requirements: Android 8.0+ (minSdk 26); Wireless Debugging pairing
needs Android 11+ (Android 8–10 can only start Shizuku via PC ADB or
root). Shizuku must be installed and running; after a reboot, non-root
Shizuku stops and must be started again — that is a Shizuku limit.

1. Download the APK from
   [Releases](https://github.com/qioceky/optmobileku/releases) and
   install it. Installing over an older version is safe; the signer is
   the same.
2. Install Shizuku, enable Developer Options and Wireless Debugging,
   pair, and start Shizuku (detailed per-brand steps are in the app's
   Info tab).
3. Open Opt Mobileku, tap the Shizuku permission button, and approve.
4. If Shizuku keeps dying, set its battery usage to unrestricted and
   lock it in the recents screen.

## Safety: snapshot & Restore All

Before a setting is first changed, its original value is recorded in
a local snapshot. If the original value cannot be read, the change is
cancelled (fail-closed) instead of being recorded as "absent".
Snapshots are written atomically with a backup copy; a corrupt file
is quarantined and new changes are blocked until you consciously
choose a way out. Every write is read back and verified.

**Restore All** returns snapshotted settings (animation, battery,
Private DNS, Wi-Fi scanning, font, refresh rate, hidden keys, data
saver, `wm density`/`size`) to their original values, with per-item
results. Outside its scope: per-app profiles (remove them in the Apps
tab), cache trimming and ART/compile work (not undoable), and
disabled/uninstalled apps (restore them in the Apps tab). Local data
is not part of Android backup — export a backup file from the Info tab
before switching phones or uninstalling. The backup file contains
your profiled app list and original setting values; keep it private.

Core system apps and active critical roles (launcher, keyboard,
dialer, default SMS/browser, WebView, accessibility, device admin,
always-on VPN, Shizuku, Opt Mobileku itself) are protected in the core
layer: restricting/removing actions are refused, not just hidden.
Everything targets the main profile (user 0) only.

## Permissions

- Shizuku API permission (`rikka.shizuku.manager.permission.API_V23`).
- `QUERY_ALL_PACKAGES` — the core of the app manager and hidden-menu
  scanner, declared openly here and in the app.
- **No INTERNET permission**, no ads, no analytics.
- Per-app data/cache sizes are only readable if you grant "Usage
  Access" to Opt Mobileku in Android Settings yourself. The app does
  not declare a usage-stats permission and never asks silently;
  without that access the numbers show as unknown.

## Honest limits

Shizuku is shell access, **not root**: no CPU/GPU governor, kernel, or
"FPS unlock" claims. No RAM-booster loops, no scheduled automation
running behind your back, and no one-tap mass bloatware removal — the
"commonly removed" label is a hint, removal stays per app with
confirmation.

## Build

Release builds run on GitHub Actions (`.github/workflows/build.yml`)
with a pinned keystore restored from repository secrets, verified with
the official `apksigner`:

- Signer SHA-256: `A34A3196F98848AF36A5EC8A217E5E69189FADE495A21084C21AAEA84267764D`
- Package: `id.optmobileku`
- compileSdk/targetSdk 35, minSdk 26, Kotlin + Jetpack Compose.

Design notes (Indonesian): [`RANCANGAN.md`](RANCANGAN.md).

## License

[MIT](LICENSE) © 2026 xeyaro.
