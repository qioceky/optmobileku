<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.png">
  <img src="docs/assets/banner-light.png" alt="Opt Mobileku — a lighter phone, without root" width="860">
</picture>

[![Latest release](https://img.shields.io/github/v/release/qioceky/optmobileku?color=FFD02E&labelColor=161616&label=release)](https://github.com/qioceky/optmobileku/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/qioceky/optmobileku/total?color=FFD02E&labelColor=161616&label=downloads)](https://github.com/qioceky/optmobileku/releases)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-161616?labelColor=161616)](#getting-started)
[![License MIT](https://img.shields.io/badge/license-MIT-161616?labelColor=161616)](LICENSE)

### [⬇ Download the latest APK](https://github.com/qioceky/optmobileku/releases/latest)

[Features](#features) · [Getting started](#getting-started) · [Guide](docs/panduan.md) · [FAQ](docs/faq.md) · [Bahasa Indonesia](README.md)

</div>

Opt Mobileku tunes performance presets, bloatware, Doze, and animation
scales through [Shizuku](https://shizuku.rikka.app/), things that usually
need root, here with no root and no ads. Every change records its
original value first, so **Restore All** returns the recorded settings
to their original values; app profiles, trimmed caches, and uninstalled
apps are restored through their own paths. The app has no internet
permission at all, and its interface follows the system language, with
an in-app picker for Bahasa Indonesia or English (More > Language).

<div align="center">
<img src="docs/assets/pratinjau-kuning-mockup.png" alt="Refined yellow theme preview (mockup)" width="320">
<br>
<sub>Refined yellow theme preview (mockup), not an app screenshot.</sub>
</div>

## Features

- **One-tap presets** Saver, Balanced, and Performance with a change preview, plus a Quick Settings tile.
- **Snapshots + Restore All** that is honest about its scope, plus an undo journal for the last action.
- **Apps & bloatware**: batch multi-select, freeze, restrict background data, disable, uninstall system apps from the main profile (restorable); per-app risk labels and bulk restore.
- **Manual tuning**: animations, battery and Doze, Private DNS, refresh rate, Game Mode, display comfort, speed-profile compile, cache trim.
- **Privacy permissions & a health report** per app, fenced and covered by snapshots.
- **Hidden tab**: scan hidden settings keys and menus, covered by snapshots.
- **Shizuku shell terminal** with destructive-command confirmation and a redacted, exportable execution log. If the user service fails to start, the app falls back to a direct-process mode proven on a real device.
- **File backup**: export/import snapshots plus profiles, checksummed, with a preview before importing.
- **Manual update announcements** from the Info tab and a downloaded-APK verifier (package, signature, version) before installing.
- Single refined-yellow theme with a floating pill navbar. No ads, no account, no internet permission.

## Getting started

1. Download the APK from the [latest release](https://github.com/qioceky/optmobileku/releases/latest) and install it (Android 8.0 or newer).
2. Install the official Shizuku app and start it via wireless debugging (Android 11+) or ADB from a PC.
3. Open Opt Mobileku and approve the Shizuku permission request.
4. Try one preset, then Restore All, before changing anything else.

After a reboot, Shizuku without root stops and must be started again;
the app will remind you and offer to reapply your settings. Per-brand
activation guides live in the app's Info tab and in
[docs/panduan.md](docs/panduan.md) (Indonesian).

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

Status: v1.3.1 fixes the v1.3.0 crash; v1.3.0 uses Font Awesome icons on every surface, shorter
Indonesian/English copy, and tidier rows, cards, and chips; v1.2.1 made icons and columns consistent;
v1.2.0 makes every screen feel roomier; v1.1.1 fixes the navbar; v1.0.4 adds the Shizuku direct-process mode.

## License

[MIT](LICENSE) © 2026 xeyaro. Icons: Font Awesome Free 6.5.2
(CC BY 4.0, fontawesome.com); font SIL OFL 1.1.
