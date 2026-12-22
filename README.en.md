<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.svg">
  <img src="docs/assets/banner-light.svg" alt="Opt Mobileku" width="720">
</picture>

# Opt Mobileku

**A lighter phone, without root.**

[![Release](https://img.shields.io/github/v/release/qioceky/optmobileku?color=FFD02E&labelColor=161616&label=release)](https://github.com/qioceky/optmobileku/releases/latest)
[![License MIT](https://img.shields.io/badge/license-MIT-161616?labelColor=161616)](LICENSE)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-161616?labelColor=161616)](#getting-started)

[Features](#features) · [Getting started](#getting-started) · [Guide](docs/panduan.md) · [FAQ](docs/faq.md) · [Bahasa Indonesia](README.md)

</div>

Opt Mobileku tunes performance presets, bloatware, Doze, and animation
scales through [Shizuku](https://shizuku.rikka.app/) — things that usually
need root, here with no root and no ads. Every change records its original
value first, so **Restore All** returns the recorded
settings to their original values. App profiles, trimmed caches, and
uninstalled apps are restored through their own paths.
The app has no internet permission at all. The interface follows the system language, with an in-app picker for Bahasa Indonesia or English (More > Language).

<div align="center">
<img src="docs/assets/pratinjau-kuning-mockup.png" alt="Refined yellow theme preview (mockup)" width="380">
<br>
<sub>Refined yellow theme preview (mockup), not an app screenshot.</sub>
</div>

## Features

- One-tap Saver, Balanced, and Performance presets with a change preview, plus a Quick Settings tile.
- Original-value snapshots and a Restore All that is honest about its scope.
- Apps and bloatware: freeze, restrict, disable, uninstall system apps from the main profile (restorable); user apps are uninstalled through Android Settings. Per-app risk labels, bulk restore.
- Manual tuning: animations, battery and Doze, Private DNS, refresh rate, speed-profile compile, cache trim.
- Hidden tab: scan hidden settings keys and menus, fenced and covered by snapshots.
- Shizuku shell terminal with destructive-command confirmation, redacted exportable execution log.
- File backup: export and import snapshots plus profiles, checksummed, with a preview before import.
- Bahasa Indonesia/English interface, manual update check from the Info tab, and a downloaded-APK verifier (package, signature, version) before installing.
- Premium single refined-yellow-theme look with a floating pill navbar. No ads, no account, no internet permission.

## Getting started

1. Download the APK from the [latest release](https://github.com/qioceky/optmobileku/releases/latest) and install it (Android 8.0 or newer).
2. Install the official Shizuku app and start it via wireless debugging (Android 11+) or ADB from a PC.
3. Open Opt Mobileku and approve the Shizuku permission request.
4. Try one preset, then Restore All, before changing anything else.

After a reboot, Shizuku without root stops and must be started again.
That is a Shizuku limit, not a bug. Per-brand activation guides live in
the app's Info tab and in [docs/panduan.md](docs/panduan.md) (Indonesian).

## Safety

Original values are recorded before a setting changes; failing to read
one cancels the change, and every write is read back so failures are
never claimed as success. Core apps and critical roles are protected,
and every action targets the main profile (user 0) only. Details in the
[guide](docs/panduan.md#pengaman-snapshot--pulihkan-semua), honest limits
in the [FAQ](docs/faq.md) (both Indonesian).

## Documentation

- [Guide](docs/panduan.md): requirements, install, safety, permissions, build.
- [FAQ](docs/faq.md): safety, Shizuku, and what it cannot do.
- [RANCANGAN.md](RANCANGAN.md): design notes and decisions.
- [Bahasa Indonesia](README.md)

Status: v1.0.1 fixes the Shizuku shell-service connection;
v1.0.0 adds the Bahasa Indonesia/English interface, batch app
actions, an undo journal, a restart reminder, and a manual update
check; the snapshot and action-safety foundation landed in v0.8.0.

## License

[MIT](LICENSE) © 2026 xeyaro.
