<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.png">
  <img src="docs/assets/banner-light.png" alt="Opt Mobileku — a lighter phone, without root" width="860">
</picture>

[![Latest release](https://img.shields.io/github/v/release/qioceky/optmobileku?style=flat-square&color=FFD02E&labelColor=191713&label=release)](https://github.com/qioceky/optmobileku/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/qioceky/optmobileku/total?style=flat-square&color=FFD02E&labelColor=191713&label=downloads)](https://github.com/qioceky/optmobileku/releases)
[![MIT license](https://img.shields.io/badge/license-MIT-191713?style=flat-square&labelColor=191713)](LICENSE)

### [Download the latest APK](https://github.com/qioceky/optmobileku/releases/latest)

[Features](#features) · [Why it is safe](#why-it-is-safe) · [Getting started](#getting-started) · [Guide](docs/panduan.md) · [FAQ](docs/faq.md) · [Bahasa Indonesia](README.md)

</div>

**Android optimization and debloating through
[Shizuku](https://shizuku.rikka.app/), without root.** Performance
presets, bloatware, Doze, and animations from one app. Every change
records its original value first, so there is always a way back.

| No root | No ads | No internet permission | Restorable |
|---|---|---|---|
| Just Shizuku, no bootloader unlock | No account, no trackers | The app cannot go online at all | Snapshots + Restore All |

<div align="center">
<img src="docs/assets/pratinjau-aplikasi-mockup.png" alt="Home, Apps, and Terminal preview (mockup)" width="860">
<br>
<sub>Mockup of the current interface, not an app screenshot.</sub>
</div>

## Features

| | |
|---|---|
| **Presets & temporary sessions** — Saver, Balanced, Performance in one tap, or a 30/60/120-minute session that restores itself | **Apps & bloatware** — batch actions, freeze, restrict background data, uninstall system apps (restorable), rarely-used recommendations |
| **Manual tuning** — animations, battery & Doze, Private DNS, refresh rate, Game Mode, display comfort, measured selected cache trim | **Permissions & health** — privacy and special-access audit (overlay, exact alarms, installs), health report |
| **Hidden keys** — scan hidden settings keys and device secret menus | **Shell terminal** — Shizuku commands with destructive confirmation and a redacted log |
| **File backup** — export/import snapshots + profiles, checksummed, preview before importing | **This phone's capabilities** — device compatibility matrix with redacted report export, plus a downloaded-APK verifier |

Interface in English or Bahasa Indonesia, following the system
language or your pick in More > Language.

## Why it is safe

- **Original values are recorded first.** Failing to read one cancels
  the change, and every write is read back so failures are never
  claimed as success.
- **Restore All is honest about scope.** Recorded settings return to
  their original values; app profiles, trimmed caches, and uninstalled
  apps come back through their own paths. An undo journal covers the rest.
- **Core apps are protected.** Active critical roles cannot be removed,
  and every action targets the main profile only.

Details in the [guide](docs/panduan.md#pengaman-snapshot--pulihkan-semua)
and honest limits in the [FAQ](docs/faq.md) (both Indonesian).

## Getting started

Requirements: Android 8.0 or newer and the official Shizuku app.
Wireless debugging needs Android 11+; below that, start Shizuku via ADB.

1. Download the APK from the [latest release](https://github.com/qioceky/optmobileku/releases/latest) and install it.
2. Install [Shizuku](https://shizuku.rikka.app/) and start it via wireless debugging or ADB.
3. Open Opt Mobileku and approve the Shizuku permission request.
4. Try one preset, then Restore All, before changing anything else.

After a reboot, Shizuku without root stops and must be started again.
The app will remind you and offer to reapply your settings. Per-brand
guides live in the app's Info tab and [docs/panduan.md](docs/panduan.md).

## Documentation

[Guide](docs/panduan.md) · [FAQ](docs/faq.md) ·
[Design notes](RANCANGAN.md) · [Bahasa Indonesia](README.md)

## License

[MIT](LICENSE) © 2026 xeyaro. Icons: Font Awesome Free 6.5.2
(CC BY 4.0, fontawesome.com); font SIL OFL 1.1.
