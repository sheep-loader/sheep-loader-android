[中文](README.md) | [English](README.en.md)

# Sheep Mod Loader / Sheep Mobile

[![CI](https://github.com/sheep-loader/sheep-loader-android/actions/workflows/ci.yml/badge.svg)](https://github.com/sheep-loader/sheep-loader-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/sheep-loader/sheep-loader-android)](https://github.com/sheep-loader/sheep-loader-android/releases/latest)
[![License](https://img.shields.io/badge/license-GPL--3.0--or--later%20%7C%20Sheep%20Authorized-blue)](LICENSE)

Mod loader and Android toolkit for *Age of History 3* (current version **1.0.0**).

This repository contains two parts:

- **Android side (Sheep Mobile)**: `sheep-mobile-patcher.jar` (desktop CLI/GUI patching tool) + `sheep-mobile-runtime` (mobile runtime DEX). The tool reads a user-supplied APK, injects the runtime locally, and re-signs it; release packages contain only the tool and runtime, never APKs, game files, or game assets.
- **PC shared baseline**: `sheep-core` / `sheep-loader` / `sheep-api` / `sheep-installer` / adapters / examples and docs synchronized with the PC main repository, supporting Windows and Linux (Wine).

- **Download**: [GitHub Releases](https://github.com/sheep-loader/sheep-loader-android/releases/latest) provides the package, source archive, and matching `.sha256` files; the local `release/` directory is only for development packaging and is not committed to git.
- **Android mod directory**: `/storage/emulated/0/sheep-mod/`
- **PC mod directory**: `sheep-mod/`
- **License**: GPL-3.0-or-later or a written authorized closed-source license (see the end of this document)
- **On-device validation**: the 0.9.3 baseline has been validated by the author and several invited testers in long on-device sessions (PC startup and Android patching/runtime) with no issues found; for 1.0.0 changes see the [changelog](docs/CHANGELOG.en.md), and for detailed records see [testing](docs/TESTING.en.md).

## Key features

- **On-phone patching**: `info` checks APK compatibility (PairIP, 33 hook targets), `patch` injects the DEX runtime and hook wrappers and re-signs with APK Signature Scheme v2, `pairip` only neutralizes PairIP and re-signs, and `pack-mod` converts JVM code mods into DEX jars; includes a standalone Swing GUI (no arguments or `gui`) and the "Mobile" tab in `sheep-manager`. For legitimate APKs containing PairIP, pass `--i-own-the-game` to confirm you own the game; `patch` then neutralizes PairIP's integrity/licence/native-VM gates before injecting the runtime.
- **Mobile runtime shared baseline**: Fabric-style `schemaVersion: 3` mod manifests (`environment: "android"` / `"*"`, `custom.sheep`), data/JSON patches/language overrides, declarative rules, `SelfTest`, overlay hot reload, per-mod resource reads, built-in `sheep.api` dependency; code mods load as DEX, and nested JARs must be merged with `pack-mod`.
- **PC baseline capabilities**: Mixin/ASM bytecode (22 target classes / 67 hooks), Nashorn JavaScript scripting, Scene2D UI and native menu bridging, mod manager (F10), installation/rollback/diagnostics/signing/update checks.
- **Platform limits**: mobile does not support Mixin/ASM runtime bytecode, Nashorn scripts, or ASM native button injection. PairIP neutralization is only for players who **purchased a legitimate copy of Age of History 3** and use it on their own lawful copy (`patch`/`pairip` require `--i-own-the-game`; tick the legitimate-copy checkbox in the GUI); it must not be used for pirated copies, paid-content cracking, licence evasion, or redistribution of modified APKs. See the [platform capability matrix](docs/PLATFORMS.en.md) for the full matrix.

## Supported builds

### PC builds

| Build | Game file | Adapter |
|---|---|---|
| 2024-10-21 | `aoh3.exe` | `aoh3-win32-20241021` |
| 2024-10-25 | `aoh3.exe` | `aoh3-win32-20241025` |
| 2026-12-19 (Steam) | `game.jar` + `jre/` | `aoh3-win32-20261219` |

The installer detects `game.jar` (preferred) or `aoh3.exe` automatically; for other PC versions it attempts to generate an adapter and refuses installation if required hooks are missing. See the [usage guide](docs/USAGE.en.md) for exact SHA-256 hashes.

### Android APK

Validated against *Age of History 3* (`age.of.history3.lukasz.jakowski`, v1.035); the 0.9.3 baseline has been validated by the author and several testers in long on-device sessions (patching, installation, startup, and mod loading with no issues found). `info <apk>` lists the PairIP status, matched hooks, and missing hooks; if an official APK carries PairIP, owners of a legitimate copy can pass `--i-own-the-game` when patching and the tool neutralizes PairIP before re-signing/injecting the runtime (see the [Android guide](docs/MOBILE.en.md)).

## Quick start

Download the latest `sheep-loader-android-<version>.zip` and `.sha256` from [Releases](https://github.com/sheep-loader/sheep-loader-android/releases/latest), verify them, and install for your platform. Releases are built, tested, and uploaded automatically by `.github/workflows/release.yml` on `v*` tags or manual dispatch.

### Android (mobile)

1. Check and patch an APK (the original APK is never modified; the output must be saved separately):

   ```bash
   java -jar sheep-mobile-patcher.jar gui          # standalone GUI
   java -jar sheep-mobile-patcher.jar info game.apk
   # legitimate copies you purchased only: --i-own-the-game confirms ownership; PairIP is neutralized before runtime injection
   java -jar sheep-mobile-patcher.jar patch game.apk --i-own-the-game -o game-sheep.apk
   # optional: neutralize PairIP and re-sign only (no runtime injected)
   java -jar sheep-mobile-patcher.jar pairip game.apk --i-own-the-game -o game-pairip.apk
   ```

   Uninstall the old version before installing the output APK; on first launch, grant "All files access" when prompted. If the APK contains PairIP (as official builds do), you must own a legitimate copy and pass `--i-own-the-game` on the command line (tick the checkbox in the GUI), otherwise patching is refused with the disclaimer; PairIP's integrity/licence/native-VM gates are disabled, and the `com.pairip.application.Application` shell is kept when it carries the string vault so the game's strings are not lost.

2. Put mods in `/storage/emulated/0/sheep-mod/`: a folder containing `mod.json`, or a DEX code mod whose name ends strictly with `.jar`; convert ordinary JVM code mods with `pack-mod` first:

   ```bash
   java -jar sheep-mobile-patcher.jar pack-mod my-mod.jar -o my-mod-android.jar
   ```

3. For full steps (signing keys, hook list, mobile logs, limitations), see the [Android guide](docs/MOBILE.en.md).

   **Local patching in Termux (optional, no computer required)**: the patcher is a self-contained fat jar and needs no Android SDK/d8/apksigner; install OpenJDK 17 in Termux and run it directly:

   ```bash
   pkg install openjdk-17
   termux-setup-storage
   java -Djava.awt.headless=true -Xmx1g -jar sheep-mobile-patcher.jar info game.apk
   java -Djava.awt.headless=true -Xmx1g -jar sheep-mobile-patcher.jar patch game.apk --i-own-the-game -o game-sheep.apk
   ```

   For temporary directory/memory/disk requirements, keystore backup, and `termux-open` installation, see the Termux section of the [Android guide](docs/MOBILE.en.md).

### Windows (PC shared baseline)

1. Extract the release package and place the whole directory anywhere.
2. Install into the game directory:

   ```bat
   install.bat "D:\SteamLibrary\steamapps\common\Age of History 3"
   ```

   You can also place the release package inside the game directory (next to `aoh3.exe` or Steam `game.jar`) and double-click `install.bat`.

3. Launch the game:

   ```bat
   sheep-mod\.sheep\bin\sheep-play.bat
   ```

Common scripts live in `sheep-mod\.sheep\bin\`:

| Script | Purpose |
|---|---|
| `sheep-play.bat` | Normal launch (no console) |
| `sheep-play-debug.bat` | Debug launch (shows console/logs) |
| `sheep-doctor.bat` | Check installation and mod status |
| `sheep-safe-mode.bat` | Safe mode: disable all mods to diagnose crashes |
| `sheep-manager.bat` | GUI manager (install/update, mods, logs, doctor, mobile tab) |

You can also double-click `sheep-installer.jar` in the release package to open the GUI manager; after installation, use `sheep-cli.jar mobile info|patch|pairip|pack-mod` to invoke mobile commands.

### Linux (Wine)

```bash
chmod +x install.sh uninstall.sh
./install.sh "/path/to/Age of History 3"
"/path/to/Age of History 3/sheep-mod/.sheep/bin/sheep-play.sh"
```

Requires Wine, `winepath`, and X11/XWayland; Steam's "Play" still starts the vanilla game, so use `sheep-play` for modded play. See the [usage guide](docs/USAGE.en.md) for environment variables and commands.

### Default installation contents

The installer only installs the loader, adapters, and `sheep-api.jar`, and never installs or enables example/test mods:

```text
sheep-mod/
├─ sheep-api.jar      # sheep.api (required)
└─ .sheep/            # loader, adapters, runtime libraries, logs, launch scripts
```

PC mods go directly in `sheep-mod/`: a folder containing `mod.json`, or a JAR whose filename ends with `.jar`. See the [mod format](docs/MOD_FORMAT.en.md) for details.

## In-game usage

- PC: press **F10**, or click the `Sheep` toolbar at the bottom-left of the main menu → **Mod Manager** to open the panel: view mods, enable/disable or reorder them (effective next launch), filter logs, run self-test, and reload data/scripts.
- If PC startup fails, try `sheep-safe-mode` first; after identifying conflicts, set `SHEEP_DISABLE_MODS=mod.a,mod.b` to temporarily disable specific mods.
- PC logs are at `sheep-mod/.sheep/logs/latest.log`; uncaught exceptions/console output are at `game-output.log`.
- Mobile logs are at `/storage/emulated/0/sheep-mod/.sheep/logs/latest.log`, and can also be viewed with `adb logcat -s SheepMobile`; disabled mods/safe mode are configured in `sheep-mobile.properties`.
- Generate a PC diagnostics bundle:

  ```bash
  java -jar sheep-installer.jar report --game-dir "<game-dir>" --output sheep-report.zip
  ```

- PC update checks are offline by default; after configuring an update source, use `check-update`; `versionCode` is a monotonically increasing numeric code (currently `1000`), and a larger value means a newer version.

For the full CLI, update sources, rollback, portable launch, mod installation/signing, and troubleshooting, see the [usage guide](docs/USAGE.en.md).

## Documentation

See the [documentation index](docs/README.en.md) for the complete index.

| Document | Contents |
|---|---|
| [Android guide](docs/MOBILE.en.md) | Complete Android guide: APK patching/signing, local Termux patching, shared mod directory, DEX code mods, hook list, on-device troubleshooting |
| [Usage guide](docs/USAGE.en.md) | Release layout, installation/launch, CLI, safe mode, update checks, mod development/distribution, troubleshooting |
| [Architecture](docs/ARCHITECTURE.en.md) | Implementation scope, architecture, PC/Android platform boundaries, known limitations |
| [Building](docs/BUILDING.en.md) | Building from source, modules, Android SDK/DEX, `runtime-libs/`, release verification |
| [API reference](docs/API.en.md) / [API cookbook](docs/API_COOKBOOK.en.md) | API reference / common code examples |
| [API stability](docs/API_STABILITY.en.md) | API freeze declaration, `schemaVersion: 3` and `depends` compatibility, migration table |
| [Mod format](docs/MOD_FORMAT.en.md) | Mod directory/JAR, `mod.json` with `schemaVersion: 3`, dependencies/aliases/conflicts, Android permissions and ordering |
| [Patch format](docs/PATCH_FORMAT.en.md) | Data overrides and JSON patches |
| [Language format](docs/LANGUAGE_FORMAT.en.md) | Language override format |
| [Declarative rules](docs/RULES.en.md) / [Scripting](docs/SCRIPTING.en.md) | Declarative rules / JavaScript script mods (PC) |
| [Platform matrix](docs/PLATFORMS.en.md) | PC / Android capability matrix |
| [Testing](docs/TESTING.en.md) | 1.0 acceptance checklist and historical validation records |
| [Changelog](docs/CHANGELOG.en.md) | Changelog and detailed version records |
| [Third-party notices](docs/THIRD_PARTY.en.md) | Third-party runtime libraries and licenses |
| [Contributing](CONTRIBUTING.en.md) | Contribution requirements and core-change notice policy |
| [CLA](CLA.en.md) | Contributor License Agreement (contributions may be dual-licensed/closed-source licensed) |
| [Security](SECURITY.en.md) / [Support](SUPPORT.en.md) / [Code of Conduct](CODE_OF_CONDUCT.en.md) | Vulnerability reporting / support channels / code of conduct |

The source repository also contains the offline API function table at `site/sheep-api/index.html` (generated by `scripts/generate-api-html.py`).

## License

Copyright (C) 2026 sheep_mc (GitHub: @sheep-mc; copyright holder).

This project is **dual-licensed**; users may choose either option, but the closed-source option requires prior written authorization from the copyright holder:

1. **GPL-3.0-or-later**: see [LICENSE](LICENSE) for full terms.
2. **Sheep Authorized Closed-Source License**: see [LICENSE-CLOSED-SOURCE.md](LICENSE-CLOSED-SOURCE.md) for full terms; prior written authorization is required, copyright and attribution must be retained, and authorization does not automatically extend downstream; without authorization, the work must be open-sourced under GPL-3.0-or-later.

Contributions submitted by contributors (code, docs, scripts, adapters, examples, tests, etc.) are governed by the [Contributor License Agreement](CLA.en.md): contributors retain copyright in their contributions while granting the copyright holder the right to use, modify, and distribute them under the dual licenses above (including the Sheep Authorized Closed-Source License and sublicensing); do not submit contributions if you do not accept the CLA.

Third-party runtime libraries (SpongePowered Mixin, ASM) and the compile-time libGDX dependency follow their own licenses; see [third-party notices](docs/THIRD_PARTY.en.md).
