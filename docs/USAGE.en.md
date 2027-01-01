[中文](USAGE.md) | [English](USAGE.en.md)

# Usage and Installation Guide (1.0.0)

This guide covers the release package layout, PC shared baseline installation and launch, CLI tools, Android quick commands, safe mode, update checks, and mod development/distribution commands. For full Android steps and on-device notes see the [Android guide](MOBILE.en.md); for quick daily use see the root [README](../README.en.md); for development and building see [building](BUILDING.en.md).

## 0. Supported game builds

### PC (exact hashes)

Two directory layouts are supported: the legacy fat jar `aoh3.exe` and the new Steam `game.jar` + `jre/`. The installer/loader automatically detects `game.jar` (preferred) or `aoh3.exe`; **22 hook target classes / 67 hooks** all match on the three builds. Other versions attempt `AdapterGenerator` automatically; missing required hooks reject installation.

| Build | File | Size | SHA-256 | Adapter |
|---|---|---|---|---|
| 2024-10-21 | `aoh3.exe` | 31,075,239 | `df18d075d69daa917696dbc1c39152310cd87a961786251dd64d656149af6153` | `aoh3-win32-20241021` |
| 2024-10-25 | `aoh3.exe` | 28,748,676 | `7621b2a7874c507d5e1bd86ef0ff3edf017222e94e33fcd0eb37b94bbec5fecc` | `aoh3-win32-20241025` |
| 2026-12-19 (Steam) | `game.jar` | 22,480,739 | `d27fbd4db0c335be1e3ae532d06f1483984f22a9538c735b2d84f4773b5c496d` | `aoh3-win32-20261219` |

### Android (mobile)

Android uses `sheep-mobile-patcher.jar` on a user-supplied APK (validated against v1.035, package `age.of.history3.lukasz.jakowski`); `info` checks the 33 hook wrapper points, PairIP status (`absent` / `active` / `neutralized`), and whether it is already patched. If the APK contains PairIP (as official builds do), you must own a legitimate copy of *Age of History 3* and pass `--i-own-the-game` to `patch` (or use the `pairip` subcommand to neutralize PairIP and re-sign only): the tool first disables PairIP's integrity / licence / native-VM gates, cleans the manifest gates, keeps the string-vault shell, then injects the runtime and re-signs. **Legitimate copies only; do not use it for pirated copies, paid-content cracking, licence evasion, or redistribution of modified APKs.** See the [Android guide](MOBILE.en.md) for patching, signing, the shared mod directory, DEX code mods, and platform limitations.

---

## 1. Release package layout

```text
sheep-loader-1.0.0/
├─ install.bat / uninstall.bat      # Windows install/uninstall (PC)
├─ install.sh  / uninstall.sh       # Linux (Wine running the Windows game)
├─ sheep-installer.jar              # PC GUI manager (double-click) + install/status/doctor/launch/check-update/gui/mobile etc.
├─ sheep-mobile-patcher.jar         # Android patching tool (CLI + standalone Swing GUI, embeds mobile runtime DEX)
├─ payload/
│  ├─ loader/sheep-agent.jar        # loader core (no game files)
│  ├─ api/sheep-api.jar             # sheep-api mod, installed to sheep-mod/sheep-api.jar
│  ├─ lib/                          # Mixin/ASM third-party runtime libraries, installed to sheep-mod/.sheep/lib/
│  └─ adapters/<exe-sha256>.json    # version adapter rules
├─ docs/                            # all docs: usage, mobile, API, formats, building, testing, changelog, etc.
├─ README.md
└─ VERSION
```

> Release packages **do not contain example/test mods, nor any APK, game classes, game assets, or JRE**; installation also **does not install** example mods; `sheep-mod/` only installs the required API `sheep-api.jar` by default. Example mod sources remain in the source repository's `examples/` modules for development and testing.

The release guard `scripts/verify-release.py` checks all files/apk/jar: rejects game directories, `aoc/**`/`com/badlogic/**` game classes, game assets such as images/audio/fonts, and unauthorized `.apk`/`.dex`; only whitelisted third-party runtime libraries (`org/spongepowered/**`, `org/objectweb/asm/**`) are allowed; and verifies `sheep-mobile-patcher.jar` embeds `sheep/mobile/runtime.dex`.

---

## 2. Quick start

### Android (mobile)

1. Check and generate a patched APK (the original APK is never modified; the output must be saved separately; incompatible APKs stop the process):

   ```bash
   java -jar sheep-mobile-patcher.jar gui          # standalone Swing GUI (falls back to CLI without desktop)
   java -jar sheep-mobile-patcher.jar info game.apk
   java -jar sheep-mobile-patcher.jar patch game.apk -o game-sheep.apk
   ```

2. Uninstall the old game on the phone, then install the output APK; on first launch it prompts to open the "All files access" settings page; grant it and return to the game (restart once if already launched).
3. Put data mod folders (containing `mod.json`) or DEX code mod jars in `/storage/emulated/0/sheep-mod/`; convert ordinary JVM code mods to DEX jars first:

   ```bash
   java -jar sheep-mobile-patcher.jar pack-mod my-mod.jar -o my-mod-android.jar
   ```

4. After installing the PC loader, `sheep-cli.jar` can also forward mobile commands uniformly (the installer copies `sheep-mobile-patcher.jar` to `sheep-mod/.sheep/bin/`):

   ```bash
   java -jar sheep-mod/.sheep/bin/sheep-cli.jar mobile info <game.apk>
   java -jar sheep-mod/.sheep/bin/sheep-cli.jar mobile patch <game.apk> -o <out.apk>
   java -jar sheep-mod/.sheep/bin/sheep-cli.jar mobile pack-mod <mod.jar> [-o <out.jar>]
   ```

See the [Android guide](MOBILE.en.md) for full mobile parameters, hook list, signing key (default `~/.sheep/mobile/keystore.p12`), disabling (`sheep-mobile.properties`), and known limitations.

### Windows (PC shared baseline)

```bat
install.bat "D:\SteamLibrary\steamapps\common\Age of History 3"
```

Or place the release package inside the game directory (the level containing `aoh3.exe` or Steam `game.jar`) and double-click `install.bat`. The installer will:

- install the loader into `sheep-mod/.sheep/` (`loader/`, `lib/`, `adapters/`, `bin/`, `state.json`, `manifest.sha256`);
- install `sheep-api.jar` as an ordinary mod at `sheep-mod/sheep-api.jar`;
- generate `sheep-play`, `sheep-play-debug`, `sheep-doctor`, `sheep-safe-mode`, `sheep-manager` scripts (`.bat` / `.sh`) under `sheep-mod/.sheep/bin/`.

> New Steam layout (`game.jar` + `jre/`, no `aoh3.exe`): the installer automatically selects an adapter by `game.jar`'s SHA-256 and records `launchFile` in `state.json`; launch scripts detect `game.jar` and start with `-cp game.jar aoc.kingdoms.lukasz.jakowski.desktop.DesktopLauncher`.
> Linux Wine launch scripts support `game.jar` likewise; when running the genuine Steam client, keep launching via Steam, or use the scripts with Steam already logged in.
> On Windows you can also double-click `sheep-installer.jar` to open the GUI manager (with a "Mobile" tab); once installed, run `sheep-mod/.sheep/bin/sheep-manager.bat` (`.sh` on Linux).

Launch:

```bat
sheep-mod\.sheep\bin\sheep-play.bat          :: javaw, no console
sheep-mod\.sheep\bin\sheep-play-debug.bat    :: java, shows console/debug logs
sheep-mod\.sheep\bin\sheep-doctor.bat        :: doctor check
sheep-mod\.sheep\bin\sheep-safe-mode.bat     :: safe mode: disable all mods/Mixins to diagnose startup crashes
sheep-mod\.sheep\bin\sheep-manager.bat       :: GUI manager (install/update, mod toggle/order, logs, doctor, launch, mobile)
```

Diagnostic commands (system Java or the `sheep-cli.jar` used by `sheep-doctor`):

```bash
java -jar sheep-mod/.sheep/bin/sheep-cli.jar check-mod my-mod.jar --game-dir <game-dir>
java -jar sheep-mod/.sheep/bin/sheep-cli.jar dump-overlay --game-dir <game-dir> [--json]
java -jar sheep-mod/.sheep/bin/sheep-cli.jar explain-path game/Governments.json --game-dir <game-dir>
```

Safe mode / temporarily disabling a single mod:

```bash
SHEEP_SAFE_MODE=1 "<game-dir>/sheep-mod/.sheep/bin/sheep-play.sh"       # disable all mods
SHEEP_DISABLE_MODS=mod.a,mod.b "<game-dir>/sheep-mod/.sheep/bin/sheep-play.sh"
```

On Windows, set the same environment variables `SHEEP_SAFE_MODE=1`, `SHEEP_DISABLE_MODS=mod.a,mod.b` before running `sheep-play.bat`, or run `sheep-safe-mode.bat` directly.

`sheep-cli.jar` also supports unified CLI options (system Java on Linux; bundled `jre\bin\java.exe` on Windows):

```bash
java -jar sheep-cli.jar launch --debug --game-dir <game-dir>            # launch via script (--safe-mode / --disable-mod id / --disable-steam-api optional)
java -jar sheep-cli.jar gui --lang zh_CN --game-dir <game-dir>           # open GUI manager
java -jar sheep-cli.jar check-update --game-dir <game-dir> [--force]    # check update source
java -jar sheep-cli.jar gen-adapter <aoh3.exe|game.jar> [--output <adapter.json>] # auto-generate adapter for unknown/new game
```

Update checks are offline by default; enable them by configuring an update source (`-Dsheep.updateUrl=...`, environment variable `SHEEP_UPDATE_URL`, or `sheep-mod/.sheep/update-source.txt`); the source returns `{"version":"1.0.0","versionCode":1000,"url":"...","notes":"..."}`, and results are cached for 3 days. `versionCode` is an independent monotonically increasing numeric code (currently `Adapter.VERSION_CODE = 1000`, written to `state.json` and visible in `status`/`version`); when present, updates are compared directly by numeric value, otherwise it falls back to component-wise numeric SemVer comparison (`0.9.114514 < 0.10.1`).

### Linux (Wine running the Windows game)

```bash
chmod +x install.sh uninstall.sh
./install.sh "/path/to/Age of History 3"
"/path/to/Age of History 3/sheep-mod/.sheep/bin/sheep-play.sh"
"/path/to/Age of History 3/sheep-mod/.sheep/bin/sheep-play-debug.sh"
"/path/to/Age of History 3/sheep-mod/.sheep/bin/sheep-doctor.sh"
./uninstall.sh "/path/to/Age of History 3" [--purge]
```

- Requires Wine with 32/64-bit support, `winepath`, and X11/XWayland.
- Install/doctor scripts prefer system Java 8+ and fall back to the Wine-bundled Windows JRE when no system Java exists (force with `SHEEP_INSTALLER_VIA=wine`).
- Launch scripts always run the bundled `jre/bin/java.exe` through Wine; `SHEEP_WINE`, `WINEPREFIX`, `WINEDEBUG`, `SHEEP_DISABLE_STEAM`, `SHEEP_SAFE_MODE`, and `SHEEP_DISABLE_MODS` can override settings.
- Steam's "Play" still launches the vanilla game; use the `sheep-play` entry for modded play.

Diagnostic command examples:

```bash
java -jar sheep-installer.jar doctor --game-dir "<game>"
java -jar sheep-installer.jar preflight --game-dir "<game>"
java -jar sheep-installer.jar report --game-dir "<game>" --output sheep-report.zip
java -jar sheep-installer.jar rollback --game-dir "<game>"      # restore previous installation backup
java -jar sheep-installer.jar portable --game-dir "<game>" --payload "<release>/payload" [--dry-run]
```

Mod development/distribution command examples (see `--help` for details):

```bash
java -jar sheep-installer.jar new-mod ./my-mod --id example.my_mod --type script
java -jar sheep-installer.jar install-mod ./my-mod.jar --sha256 <hex> [--force]
java -jar sheep-installer.jar registry-install my.mod --index registry-index.json
java -jar sheep-installer.jar import-workshop --game-dir "<game>"
java -jar sheep-installer.jar keygen --output-dir ./keys
java -jar sheep-installer.jar sign-mod ./my-mod.jar --key ./keys/sheep-private.key
java -jar sheep-installer.jar verify-mod ./my-mod.jar
```

In-game, press **F10** (or main menu `Sheep` toolbar → **Mod Manager**) to open the mod manager: view mods, enable/disable or move load order up/down (effective next launch), filter logs, run self-test, and hot-reload data/scripts. With `SHEEP_DEV=1` (or `-Dsheep.dev=true`), F11/F12 also trigger hot reload.

### Default installation and optional example mods

The installer only installs the loader, adapters, and API mod `sheep-api.jar`, and **never installs any example/test mods**; release packages do not contain them either:

```text
sheep-mod/
├─ sheep-api.jar                  # sheep.api (API mod, required)
└─ .sheep/                        # loader itself
```

The first-launch log should contain (with no other mods installed):

```text
Registered Mixin config sheep-api.mixins.json from sheep.api
Mixin subsystem ready
Mod initializer finished: sheep.api 1.0.0 (sheep.api.SheepApiMod)
Game ready (mods active=1, mixin configs=1)
FrameEvent: frames=1
```

If you really need example mods for development/debugging, build the modules under `examples/` in the source repository and copy them into `sheep-mod/` manually; release packages and the installer never provide or auto-enable them. Mobile examples are in `examples/example-mobile-code-mod/` and `examples/example-mobile-data-mod/` in the source repository.

---

## 3. Troubleshooting

- **Startup crash / mod causes startup failure**: run `sheep-mod/.sheep/bin/sheep-safe-mode` (or set `SHEEP_SAFE_MODE=1`) to disable all mods and launch; after identifying a suspect mod, isolate with `SHEEP_DISABLE_MODS=mod.id`.
- **In-game buttons unclickable / tofu font boxes / resolution prompt**: 0.9.3 fixed full-screen layers blocking clicks, default CJK font loading, and the desktop resolution prompt; search the log for `[sheep-ui]` to see font, click hit, and resolution decision records.
- **Viewing logs**: loader log at `sheep-mod/.sheep/logs/latest.log`, game console and uncaught Java exceptions at `sheep-mod/.sheep/logs/game-output.log`, previous run log at `previous.log`.
- **Generating a diagnostics bundle**: `java -jar sheep-installer.jar report --game-dir "<game>" --output sheep-report.zip`, or click "Export report" in the GUI manager; the bundle contains no game files or signing private keys.
- **Automatic recovery after startup failure**: the loader tracks consecutive startup failures; after 2 consecutive failures it marks `recovery-needed`, and the next launch through `sheep-play` automatically enters safe mode; pre-upgrade `.sheep` backups can be restored with `rollback`.
- **Mod not recognized**: direct children of `sheep-mod/` only recognize folders containing `mod.json` and JARs whose filenames end strictly with `.jar`; `xxx.jar.bak`, `xxx.jar.1`, etc. are not recognized.
- **Checking mods / override conflicts**: use `check-mod`, `preflight`, `dump-overlay`, `explain-path`, or the in-game Mod Manager's self-test/reload features.
- **Blank Linux GUI manager**: `sheep-manager.sh` already sets `_JAVA_AWT_WM_NONREPARENTING=1`; set that environment variable yourself when running `java -jar sheep-installer.jar gui` manually.
- **Android patch rejected**: the tool stops if `info` shows already patched, missing required hooks, or PairIP present without `--i-own-the-game`. An input with `PairIP: active` is handleable: owners of a legitimate copy of *Age of History 3* pass `--i-own-the-game` (tick the checkbox in the GUI), and `patch` neutralizes PairIP before injecting the runtime; the `pairip` subcommand can also neutralize PairIP and re-sign only. If the tool reports an unrecognized PairIP layout, that variant is not supported yet and the tool refuses instead of outputting an APK that might fail to start—see the [Android guide](MOBILE.en.md).
- **Android install/startup failure**: uninstall the old version first (different signature), check that "All files access" is granted; logs are at `/storage/emulated/0/sheep-mod/.sheep/logs/latest.log` or `adb logcat -s SheepMobile`.
- **Android code mod not loaded**: mobile only accepts DEX jars containing `mod.json` + `classes.dex`; convert ordinary JVM jars with `mobile pack-mod` first, and they must not contain `mixins`, Nashorn scripts, or `sheep/api/**` classes.
- **More acceptance items**: see [testing](TESTING.en.md).
