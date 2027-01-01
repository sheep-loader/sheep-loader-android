[中文](MOBILE.md) | [English](MOBILE.en.md)

# Sheep Mobile (Android Patching Tool + Mobile Runtime) 1.0.0

Sheep Mobile consists of two parts:

1. **Patching tool (the only externally distributed artifact)**: `sheep-mobile-patcher.jar`, which reads a **user-supplied** APK in a desktop CLI/GUI, locally generates a new APK with injected runtime, and re-signs it.
2. **Mobile runtime**: compiled to `sheep-mobile-runtime.dex`, embedded in the patching tool and written into the output APK as `classes2.dex` (or the next `classesN.dex`) during patching.

> Release packages **contain only the tool and runtime**, never any APK, game classes, game assets, or patched ready-made APKs. The tool never modifies the input APK (output must be saved separately); only use it with game APKs you lawfully own.
>
> **Disclaimer (PairIP neutralization)**: PairIP neutralization is provided only for study, research, and so that players who have **purchased a legitimate copy of Age of History 3** can run mods / a mod loader on their own lawful copy. Using this feature requires passing `--i-own-the-game`, confirming that you own a legitimate copy purchased through Google Play or another official channel. It must not be used for pirated copies, paid-content cracking, licence evasion, or any copyright-infringing activity; do not redistribute modified APKs, game files, or outputs with verification bypassed.

---

## 1. Quick start

### 1.0 Standalone GUI (0.9.0)

Running directly (no arguments or `gui`) opens the standalone Swing GUI; in headless environments it automatically falls back to CLI usage:

```bash
java -jar sheep-mobile-patcher.jar gui
java -jar sheep-mobile-patcher.jar          # equivalent to gui on desktop
```

GUI features:

- Choose the original APK, output APK, mobile mod directory, and optional keystore/password/alias (leave blank to use default `~/.sheep/mobile/keystore.p12`);
- **1. Check compatibility**: shows package name/version, PairIP, hook hits, missing items, and patchability;
- **2. Patch APK & sign**: runs patching and v2 signing on a background thread, then lists install/permission/mod/log steps;
- **Convert mod JAR -> DEX**: invokes `pack-mod` to convert JVM code mods into DEX jars;
- **Open key folder**: opens the default signing key directory; the UI hint shows the default key path;
- new **"I own a legitimate copy of Age of History 3"** checkbox: patching is refused with the disclaimer shown unless it is ticked (legitimate-copy confirmation is required before PairIP is touched).
- The original APK is never modified; failures/incompatibilities (already patched, missing required hooks, unrecognized PairIP layout) stop the process and show the reason in the log area; when PairIP is detected it is neutralized automatically after the legitimate-copy confirmation, then the runtime is injected.

### 1.1 Check APK compatibility

```bash
java -jar sheep-mobile-patcher.jar info <game.apk>
# or after installation via CLI:
java -jar sheep-mod/.sheep/bin/sheep-cli.jar mobile info <game.apk>
```

Checks include: package name/version, DEX count and class count, PairIP status (`absent` / `active` (with the still-live gates listed) / `neutralized`), whether all 33 hook targets are present, and whether it has already been patched. The APK to patch must satisfy:

- it is a complete *Age of History 3* (`age.of.history3.lukasz.jakowski`) APK (v1.035 validated);
- required hooks `AA_Game.create()V` and `FileManager.loadFile(String)` exist (missing optional hooks are only logged and do not block patching);
- if the APK contains PairIP (`PairIP: active` or `neutralized`), you must own a legitimate copy and pass `--i-own-the-game` when patching (tick the checkbox in the GUI). The tool first neutralizes PairIP's integrity/licence/native-VM gates, then re-signs and injects the runtime; unrecognized PairIP layouts are refused (see the PairIP subsection in 1.2).

### 1.2 Generate a patched APK

```bash
java -jar sheep-mobile-patcher.jar patch <game.apk> -o <output.apk>
```

Available options:

| Option | Description |
|---|---|
| `-o, --output <apk>` | Output path; defaults to `<input>-sheep.apk`; must differ from input |
| `--ks <keystore>` / `--ks-pass <pw>` / `--key-alias <alias>` | Use an existing keystore; otherwise the tool default key `~/.sheep/mobile/keystore.p12` is used (auto-generated RSA 2048 self-signed key via `keytool` on first run) |
| `--mod-dir <path>` | Mobile mod directory, default `/storage/emulated/0/sheep-mod`; non-default values are written to APK `assets/sheep-mobile-dir.txt` |
| `--permission <android.permission.NAME>` | Repeatable; writes extra permissions a mod may declare into the patched `AndroidManifest.xml` (e.g., `--permission android.permission.CAMERA`); `sheep-cli mobile patch` also supports and forwards it |
| `--hook <owner#method(descriptor)>` | Repeatable; generates a generic smali wrapper for any hookable method (`GenericSmaliPatcher`), dispatched at runtime through `MethodHooks` |
| `--hook-file <json>` | Reads hook targets from JSON: array of strings, `{"hooks":[...]}`, or an `index-apk` index (selects methods with `"hook": true` by default) |
| `--hook-all-hookable` | Generates wrappers for all `"hookable": true` methods in the index/file (not enabled unless `--hook`/`--hook-file` is specified) |
| `--i-own-the-game` | Confirms that you own a legitimate copy of *Age of History 3*. Required when the input APK contains PairIP (patching is refused otherwise); when passed, `patch` neutralizes PairIP before injecting the runtime. Also mandatory for the `pairip` subcommand |
| `--dry-run` | Check only, write no output (still requires `--i-own-the-game` when the input contains PairIP) |

Output APK will:

- rename the 33 target methods to `sheep$orig$<method-name>` and append same-named wrapper methods calling `sheep.mobile.MobileHooks`;
- add the runtime DEX (`classes2.dex`, etc.) and marker `META-INF/sheep-mobile.json`;
- add `MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE(maxSdk=32)`, `WRITE_EXTERNAL_STORAGE(maxSdk=29)`, `INTERNET`, `ACCESS_NETWORK_STATE`, optional `--permission` permissions, and `requestLegacyExternalStorage="true"` to `AndroidManifest.xml`;
- if the input contains PairIP: disable the `SignatureCheck` / `VMRunner` / `StartupLauncher` gates and remove the `com.android.vending.CHECK_LICENSE` permission and any `com.pairip.*` manifest components; keep the `com.pairip.application.Application` shell when it carries the string vault (see the PairIP subsection below); `libpairipcore.so` and IAP assets stay in the APK but are never loaded;
- re-sign with APK Signature Scheme v2 using `apksig` (minSdk 26 / Android 8.0+ needs no v1; verified with `apksigner verify`).

#### PairIP neutralization (0.9.7, legitimate copies only)

> **Disclaimer**: this feature is provided only for study, research, and so that players who have purchased a legitimate copy of *Age of History 3* can run mods / a mod loader on their own lawful copy. Passing `--i-own-the-game` confirms that you own a legitimate copy; do not use it for pirated copies, paid-content cracking, licence evasion, or redistribution of modified APKs / game files.

AoH3's PairIP consists of the `com.pairip.application.Application` shell, the `StartupLauncher` / `VMRunner` + `libpairipcore.so` native VM, `SignatureCheck` signature verification, `com.pairip.licensecheck.*` licence checks, and the `com.android.vending.CHECK_LICENSE` permission in the manifest. The shell's `<init>/<clinit>` also performs PairIP string-vault initialization (writing string constants into static fields of many obfuscated classes); deleting or replacing the shell outright leaves those strings null and crashes the game.

The `pairip` subcommand performs only the minimal neutralization and re-sign, without injecting the sheep runtime:

```bash
java -jar sheep-mobile-patcher.jar pairip <legit-game.apk> --i-own-the-game -o game-pairip.apk
```

When `patch` detects PairIP and `--i-own-the-game` is passed, it performs the same neutralization automatically before injecting the runtime (recommended one-step flow):

```bash
java -jar sheep-mobile-patcher.jar patch <legit-game.apk> --i-own-the-game -o game-sheep.apk
```

What `PairipPatcher` does:

- `VMRunner.<clinit>` becomes `return-void`, so `libpairipcore.so` is never loaded;
- `VMRunner.invoke(String, Object[])` returns `null`, so the native VM startup program, licence checks, and virtualized helper methods never execute;
- `SignatureCheck.verifyIntegrity(Context)` becomes a no-op and `verifySignatureMatches(String)` always returns `true`;
- `StartupLauncher.launch()` becomes a no-op;
- `AndroidManifest.xml` is cleaned of the `com.android.vending.CHECK_LICENSE` permission and any `com.pairip.*` components / meta-data; if the `Application` shell has no string vault (no static string writes), `android:name` is restored to its superclass;
- the string-vault-carrying `com.pairip.application.Application` is kept as the manifest Application (its PairIP calls are all short-circuited by the stubs above); no game code is changed and no paid content / in-app purchase is unlocked;
- `libpairipcore.so` and IAP assets under `assets/` remain in the APK but are never loaded; the output is re-signed with a new key using v2; the input APK is never modified.

PairIP states reported by `info`: `absent` (no PairIP), `active` (live gates found; `patch`/`pairip` will neutralize them), `neutralized` (all gates are already stubs). A `pairip` output has no sheep marker/runtime and can still be passed to `patch ... --i-own-the-game` to inject the runtime. Only the AoH3 v1.035 layout and a 2026 repackage with the same layout have been validated; other/newer PairIP variants that cannot be recognized or lack target methods are refused with the unpatched gates listed, so the tool never outputs an APK that might fail to start.

#### Generic method hooks, APK indexing, and version diff (0.9.6)

```bash
# export full class/method/field and method capability index (schema 1)
java -jar sheep-mobile-patcher.jar index-apk game.apk -o index.json
# compare two APK indices (added/removed/changed methods and fields)
java -jar sheep-mobile-patcher.jar diff-index old.json new.json
# attach generic method hooks at patch time
java -jar sheep-mobile-patcher.jar patch game.apk -o patched.apk \
  --hook 'aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V' \
  --hook-file hooks.json
```

- ART cannot modify game classes at runtime, so new method hooks require wrappers generated at patch time via `--hook` / `--hook-file` / index batch options; generated wrappers call `MobileHooks.isMethodHooked/beforeMethod/afterMethod`, dispatched uniformly at runtime by `MethodHookBridge` → `MethodHooks`, with no loader Java code changes and no patcher template rewrites.
- `index-apk` outputs `schema: 1`, `kind: "android-apk"`, package name/version, PairIP/package info, per-class `methods` (`name/desc/key/static/abstract/native/constructor/hookable/capabilities`) and `fields`. `diff-index` outputs added/removed/changed methods and fields to quickly detect signature drift after game updates.
- `--hook-file` supports `["owner#method(desc)"]`, `{"hooks":["owner#method(desc)"]}`, or an `index-apk` index JSON directly. In index mode only methods with `"hook": true` are selected by default; with `--hook-all-hookable` all `"hookable": true` methods are selected.
- At runtime startup it reads mobile `sheep-mod/.sheep/method-index.json` as `MethodHooks` metadata (same format as the method index); when absent only full descriptor selectors work. The `MobileHooks` `Save_1` wrapper now triggers `onSaveFailed` in `.catchall` and rethrows the original exception, corresponding to `SaveDataEvent.SAVE_FAILURE`.
- Patching also automatically attaches the built-in **native settlement hook event catalog** (`SettlementHookCatalog`'s 30 entries: economy/finance/research/construction/army arrival/casualty/country eliminated/surrender/victory-defeat) as **optional** generic wrappers; entries missing from the APK are skipped and written to notes, never failing the patch. Scripts/rules/Java subscribe via `EconomySettlementEvent`, `FinanceSettlementEvent`, `ResearchSettlementEvent`, `ConstructionSettlementEvent`, `ArmyArrivalEvent`, `CasualtyEvent`, `CountryEliminatedEvent`, `SurrenderEvent`, `VictoryDefeatEvent`, or lowercase event names; earlier 0.9.6 patched APKs must be re-patched to include these wrappers.
- `MapView`, `UiInput`, `GameObject`, `SaveData`, `ScenarioEditor`, and `Ufms` all enter the mobile runtime with the shared `sheep-api` baseline; `MapCamera` is only available in newer game builds, and on old APKs `MapView` safely returns `NaN`/`null`/defaults.

**You must uninstall the old version before installing** (different signing keys; official or other test-key patched builds cannot be installed over it). Uninstalling clears internal app saves; back up/export needed saves in-game first.

### 1.3 Install and grant permissions

1. Transfer the output APK to the phone and install it.
2. On first launch it prompts and jumps to the "All files access" settings page (Android 11+); enable the switch for *Age of History 3* and return to the game. Android 8–10 requests normal storage permission.
3. If the game has already started when you return, it prompts "Storage permission granted, please restart the game to load mods"; simply reopen once.
4. Without permission the loader degrades quietly: the game runs as vanilla, no mods load, and it does not crash.

### 1.4 Shared mod directory

```text
/storage/emulated/0/sheep-mod/
├─ <mod-id>/mod.json                  # data mod folder
├─ <mod-id>/android-permissions.json  # optional: Android permission declaration for embeddedCode.dex mods
├─ <mod-id>/patches/...               # JSON patches
├─ <mod-id>/game/...  map/...  ui/... # override files (game-relative paths)
├─ <name>.jar                         # DEX code mod (contains mod.json + classes.dex, optional lib/*.dex)
├─ sheep-mobile.properties            # optional: safeMode=true / disabledMods=id1,id2
├─ config.json                        # optional: same disabled / order as desktop (compatible)
└─ .sheep/
   ├─ logs/latest.log                 # runtime log
   ├─ cache/overlay/                  # merged temporary files
   └─ config/<mod-id>/                # per-mod config directory
```

- Recognition rules match desktop: under `sheep-mod/` only **folders containing `mod.json`** and **files ending strictly with `.jar`** are recognized; `xxx.jar.bak`, `xxx.jar.disabled`, etc. are not.
- Data mod `mod.json` uses `schemaVersion: 3` and declares mobile availability via `"environment": "android"` (or `"*"`); desktop-only mods with `"environment": "pc"` are not loaded on mobile (platform skips are not logged as errors). Legacy `game` build wildcards and top-level `loaderApi`/`dependencies` fields are no longer used.
- Overrides and patches take effect through both `Gdx.files.internal(...)` and `FileManager.loadFile(...)`; resources inside the original APK are read-only and never written back.

### 1.5 Code mods and pack-mod

Code mods on mobile must be **DEX jars** (`mod.json` + `classes.dex`, optional `classes2.dex`). Ordinary JVM mod jars compiled against the same `sheep-api` source can be converted with the tool:

```bash
java -jar sheep-mobile-patcher.jar pack-mod <mod.jar> [-o <mod-android.jar>]
```

- Uses built-in R8/D8 (`--min-api 26`) to convert `.class` to `classes.dex`, keeping `mod.json` and resource files and removing `.class`.
- The mobile runtime loads DEX from memory via `InMemoryDexClassLoader` and calls `ModInitializer.onLoad(LoaderContext)` in dependency order.
- The mobile runtime embeds the `sheep-api` 1.0.0 shared baseline; you may declare `"depends": {"sheep.api": ">=0.9.0, <2.0.0"}` in `mod.json` (auto-satisfied by the built-in API version), but **do not** bundle `sheep/api/*` or `sheep.loader.*` into mod jars.
- Ordinary JVM jars (only `.class`, no `classes.dex`) get the error `use 'sheep mobile pack-mod'` and are skipped.
- A single code mod initialization failure only logs an error and skips it, without affecting other mods or the game itself.
- `examples/example-mobile-code-mod` in the source repository is a convertible code mod example (use `pack-mod` to generate a DEX jar; examples are not in release packages); `examples/example-mobile-data-mod/` is a data mod example (sets `PEACE_TAKE_PROVINCES_FROM_ALLIES` in `GV_Peace.json` to `true`).
- **On-demand embedded DEX (`custom.sheep.embeddedCode.dex`)**: mods may explicitly declare `"embeddedCode": {"dex":"lib/helper.dex","entry":"com.example.Helper","method":"main"}` under `custom.sheep` in `mod.json` and place the `.dex` in the mod directory/JAR; at runtime it executes via `InMemoryDexClassLoader` (parent loader is the mod's own DEX loader), but **only when mod code calls `LoaderContext.runEmbeddedCode(args...)`**, never automatically. Undeclared, wrong path/format, or jar-only declarations are rejected at resolution or throw on call; see the Embedded code section of [mod format](MOD_FORMAT.en.md). The loader checks only the `dex\n` header and declaration and does not sandbox embedded code; only use trusted mods.
- **Android permission declaration (`android-permissions.json`)**: mods declaring `embeddedCode.dex` may place `android-permissions.json` in the mod root (directory mod root or JAR root entry), e.g., `{"permissions":["android.permission.INTERNET","android.permission.ACCESS_NETWORK_STATE"]}`. The loader validates format and permission names at resolution, aggregates declarations from all enabled mods at startup, and requests permissions that are declared in the patched APK manifest but not yet granted through the game Activity; permissions not declared in the manifest log a warning and are skipped; mods carrying this file without declaring `embeddedCode.dex` are disabled. `INTERNET`/`ACCESS_NETWORK_STATE` are added to the manifest by the patcher by default; other dangerous permissions (such as `CAMERA`) require re-patching the **original APK** with `patch --permission android.permission.CAMERA` (older patched APKs lack new default permissions such as network access and also need re-patching). Permissions are app-level capabilities, not isolated per mod; see the Android permission declaration section of [mod format](MOD_FORMAT.en.md).
- **Archive mods (`custom.sheep.encryptedArchive` / `sheep-crypt-v1`)**: after placing `sheep-crypto-android.jar` in `sheep-mod/`, tools can generate an archive mod containing only plaintext `mod.json` (`custom.sheep.encryptedArchive`, `depends.sheep.crypto`) and `sheep.cipher/payload.zip`; before overlay/DEX loading, the loader uses the decryption mod to verify the token with the key server, obtain a random DEK, and decrypt file by file; decrypted resources and DEX enter overlay and `InMemoryDexClassLoader` respectively. The patched APK needs `INTERNET` permission (currently added by default by the patcher) and startup synchronously waits for the key server response (default timeout 15 seconds); v1 does not support encrypted Mixin/nested JARs/embeddedCode/android-permissions. See the encrypted mod section of [mod format](MOD_FORMAT.en.md) and the `sheep-crypto` project README.

The 0.9.0 shared baseline is also available in the mobile runtime: declarative rules (`custom.sheep.rules` in `mod.json`, no JS needed), `SheepApi.runSelfTest()` (writes `.sheep/reports/selftest-report.json`), `SheepApi.reloadData()` / `LoaderContext.reloadData()` overlay hot reload, `LoaderContext.readResource()` per-mod resource reads, and `SheepApi.mods()` includes built-in `sheep.api`. DEX code classes themselves do not support hot reload.

0.9.3 synchronized the PC shared baseline: `Adapter.VERSION_CODE = 903`, numeric `UpdateChecker` comparison, `UiRuntime` input/default CJK font fixes, and the `SheepApiRuntime` 8218 easter egg entered this repository via shared source; `UiRuntime` skips desktop AWT resolution detection and prompts on Android (mobile does not show the desktop "resolution differs from screen resolution" dialog). `sheep-mobile-*` modules and the 33 DEX hook wrapper points keep their mobile implementation and limitations; 0.9.5 synchronized `schemaVersion: 3` manifests, `custom.sheep`, `environment` platform filtering, and built-in `sheep.api` virtual dependency. 0.9.6 synchronized generic method hooks (`--hook`/`--hook-file`/`--hook-all-hookable` + `MethodHooks` runtime), `index-apk`/`diff-index` tools, object access, save sidecar, `UiInput`/`MapView`, scenario editor, and UFMS reservation interfaces, and added the `Save_1` exception callback. 0.9.7 adds PairIP neutralization: the `pairip` subcommand and `patch --i-own-the-game` (legitimate copies only) disable AoH3's PairIP integrity/licence/native-VM gates, clean manifest gates, and keep the string-vault shell; `PairipPatcher` + `ManifestPatcher` node-tree rewrite + synthetic-APK end-to-end tests; `info` now treats handleable `PairIP: active` as patchable and lists the live gates. 1.0.0 synchronizes the PC shared baseline to 1.0.0 (version, docs, and function-table site); Android-side functionality remains the same as 0.9.7.

### 1.6 GUI manager

`sheep-manager` (`java -jar sheep-installer.jar gui`) adds a "Mobile" tab:

- choose the game APK, output APK, mobile shared mod directory, optional keystore and password;
- one-click "check compatibility / generate patched APK / convert mod jar";
- the patching tool runs in a separate subprocess (default `-Xmx1g`, adjustable with `-Dsheep.mobile.heap=2g`), showing results in the tab log area.

---

## 2. Wired events (33 wrapper methods)

Same names/parameters as desktop `SheepHooks`, published through `GameHooks` / `sheep-api`:

- lifecycle: `AA_Game.create/render/dispose` (`GameReadyEvent`, `FrameEvent`, `GameShutdownEvent`)
- time: `Game_Calendar.updateDateNextTurn`, `GameThread.updateNewMonth/updateNewYear`, `Game_Calendar.nextDays` (`DateChangedEvent`, `MonthChangedEvent`, `YearChangedEvent`, `TurnEndEvent`, `TurnStartEvent`)
- save/load/scenario: `SaveGameManager.Save_1`, `Menu_LoadSavedGame.loadAction` (inserts a load marker before calling `NewGame.initNewGame`), `MapScenarios.loadScenario_64`, `NewGame.initNewGame` (`SaveGameEvent`, `LoadGameEvent`, `ScenarioLoadedEvent`, `NewGameStartedEvent`, `SaveLoadedEvent`)
- UI: `MenuManager.setViewID/setViewIDWithoutAnimation`, `Menu.actionElement` (`MenuOpenEvent`, `MenuCloseEvent`, `NativeElementClickEvent`, and ScreenId mapping)
- diplomacy: `DiplomacyManager.declareWar/whitePeace`, 10 `(II)V` diplomatic actions, `addMilitaryAccess` (`WarDeclaredEvent`, `PeaceMadeEvent`, `DiplomacyActionEvent`)
- provinces/armies: `Province.addBuildingConstruction/addNewBuilding`, `Civilization.recruitArmy/newMove` (`BuildingQueuedEvent`, `BuildingCompletedEvent`, `RecruitQueuedEvent`, `ArmyMoveOrderedEvent`)
- file overrides: `FileManager.loadFile` checks the overlay first
- mobile-specific: `AndroidLauncher.onCreate` calls `MobileHooks.onLauncherCreated(activity)` on return for permission onboarding

The runtime also calls `SheepApiRuntime.onGameReady/onFrame/onShutdown/onDateChanged/onMonthChanged/onYearChanged`, equivalent to the corresponding desktop Mixin callbacks; `Scheduler.runOnMainThread` drains its queue in each frame's `render` callback.

**Platform capability matrix (PC vs Android)**

| Capability / feature | PC | Android | Notes |
|---|---|---|---|
| Mod format (`schemaVersion: 3`) | ✅ | ✅ | Fabric-style top-level fields and `custom.sheep`; legacy `schema: 2` rejected outright |
| Platform filtering (`environment`) | ✅ | ✅ | `"*"` / `"pc"` / `"android"`; no longer filtered by game build (adapters only select hooks) |
| Data mods / JSON patches / language overrides | ✅ | ✅ | Shared `sheep-core` overlay and language merge pipeline |
| Declarative JSON rules (`custom.sheep.rules`) | ✅ | ✅ | On mobile only events wired to hooks fire; `cancel` works for some events only |
| Java API code mods | ✅ | ✅ | Android requires `pack-mod` to convert to a DEX jar; supports `entrypoints.main` + platform keys (`pc`/`android`) |
| Nested JARs (`jars`) | ✅ | ❌ | PC directory mods use relative paths; JAR mods extracted to `.sheep/cache/nested/<modId>`; Android rejects nested JARs—merge with `pack-mod` |
| Script mods (`custom.sheep.scripts` / `scriptSandbox`) | ✅ | ❌ | PC JVM Nashorn only; mobile logs an error and skips |
| Mixin / ASM arbitrary bytecode injection | ✅ | ❌ | PC Agent + Mixin; ART does not support runtime class transformation, and Android rejects mods with active Mixin configs |
| ASM native button injection (`NativeUi.addButton`) | ✅ | ❌ | Mobile can use the shared Scene2D `Ui` API |
| Scene2D custom UI (overlay / screen / settings pages) | ✅ | ✅ | Shared API; mobile rendering and input validated in long on-device sessions |
| Native UI bridge / Mod Manager panel | ✅ | ✅ | Shared API; mobile native view/menu mapping validated in long on-device sessions |
| Cancellable events `.cancel()` | ✅ | ⚠️ | Mobile `MobileHooks` does not yet fully wire cancellable wrappers |
| Core hook coverage | ✅ 67 hooks / 22 classes | ⚠️ Fixed 33 DEX wrapper points | New hooks require re-patching the APK / updating the runtime DEX |
| Generic method hooks (`MethodHooks`) | ✅ ASM wrappers at startup | ✅ smali wrappers via `--hook` / `--hook-file` / index at patch time | Both sides share the `MethodHooks` runtime and `MethodHookBridge` dispatch; 30 built-in native settlement entries generate wrappers automatically (optional on Android; old patched APKs must be re-patched) |
| Native object access / save sidecar / UI input interception / map camera / editor / UFMS reservation | ✅ | ✅ | Shared `sheep-api` source; `MapView` degrades safely when old APKs lack `MapCamera` |
| APK indexing and version diff (`index-apk` / `diff-index`) | — | ✅ | Exports class/method/field and hook capabilities; detects signature drift after game updates |
| Overlay data hot reload `reloadData()` | ✅ | ✅ | Available on mobile; DEX classes cannot be hot-reloaded |
| Script hot reload `reloadScripts()` | ✅ | ❌ | Requires Nashorn |
| Rule hot reload `reloadRules()` | ✅ | ✅ | Shared `RuleEngine` |
| Built-in self-test `runSelfTest()` | ✅ | ✅ | Shared `SelfTest`; validated in long on-device sessions |
| Built-in `sheep.api` dependency | ✅ | ✅ | Android auto-satisfies `depends.sheep.api` (virtual built-in API); PC uses the real `sheep-api.jar` |
| PC / Android on-device acceptance | ✅ Validated on device | ✅ Validated on device | Author and several invited testers found no issues in long on-device sessions (recorded 2026-12-28) |

**Not supported**: Mixin / arbitrary ASM bytecode mods (ART has no runtime class transformation; mods with active `mixins` configs in `mod.json` are rejected with a reason; Mixins declaring only `environment: "pc"` are inactive on Android), nested JARs (`jars` reports a `pack-mod` prompt and disables), Nashorn JavaScript script mods (`custom.sheep.scripts` / `scriptSandbox` are desktop JVM only; missing script engine logs an error and skips), ASM-generated native button injection (`NativeMenuButtonRegistry` is desktop only; ordinary Scene2D `Ui` API still works), desktop Steam-related branches (`CFG.isDesktop()` is false on Android, so they never execute anyway). The desktop Mixin behind `EconomyIncomeEvent` is not wired on mobile.

---

## 3. Runtime and troubleshooting

- Logs: `/storage/emulated/0/sheep-mod/.sheep/logs/latest.log` (previous run at `previous.log`), and `adb logcat -s SheepMobile` for key messages.
- Disabling mods: write `disabledMods=mod.a,mod.b` in `sheep-mobile.properties`; safe mode: write `safeMode=true` (still initializes API and writes logs, but loads no mods and installs no overlay).
- Permission not granted: `.sheep/logs` will not be created (shared directory not writable); check logcat or "All files access" in system settings.
- Game fails to start after patching:
  1. Confirm `info` on the output APK shows `PairIP: neutralized` (when the input shows `PairIP: active`, `patch` neutralizes it with `--i-own-the-game`; if the tool says the PairIP layout is unrecognized, that PairIP variant is not supported yet);
  2. Confirm the old version was uninstalled and the APK signed with the new key is installed;
  3. Use `--dry-run` to view the hook report; if no `.sheep/logs` exists at all, check storage permission.
- Message `Refusing to patch/re-sign it without --i-own-the-game`: the APK contains PairIP. Only add `--i-own-the-game` (tick the GUI checkbox) when you own a legitimate copy of *Age of History 3*; the tool will disable PairIP first and continue.
- Runtime failures never crash the game: any startup exception is caught, logged, and the game enters "vanilla mode without mods".

---

## 4. Building from source (requires Android SDK build-tools and platform android.jar)

For the fuller module table, obtaining `runtime-libs/`, and release verification, see [building](BUILDING.en.md).

Environment variables `ANDROID_HOME` (default `/opt/android-sdk`) or directly `D8`, `ANDROID_JAR`, `GDX_JAR`.

```bash
# build command example with limited CPU and memory (2 cores, Maven max heap 1.5G, single thread):
taskset -c 0,1 env MAVEN_OPTS="-Xmx1536m -XX:ActiveProcessorCount=2" \
  ./mvnw -q -T1 -pl sheep-core,sheep-api,sheep-mobile-runtime,sheep-mobile-patcher -am package -DskipTests

# generate runtime DEX (requires d8 and android.jar):
bash scripts/build-mobile-runtime.sh

# run only mobile runtime unit tests:
taskset -c 0,1 env MAVEN_OPTS="-Xmx1g -XX:ActiveProcessorCount=2" \
  ./mvnw -q -T1 -pl sheep-mobile-runtime -am test

# optional: integration test against a real APK (slow, repackage about 780MB):
taskset -c 0,1 env MAVEN_OPTS="-Xmx2g -XX:ActiveProcessorCount=2" \
  ./mvnw -q -T1 -pl sheep-mobile-patcher -am test \
  -Dsheep.test.apk=/path/to/inner.apk
```

`scripts/package.sh` sequentially compiles core/API/runtime → generates runtime DEX → packages all modules → copies `sheep-mobile-patcher.jar` and docs → runs the release guard → generates release zip, source zip, and `.sha256`. Release packages **contain no example/test mods** (`examples/` remains in the source repository for development/debugging); when you need examples, convert the repository examples yourself with `pack-mod`.

The release guard checks: no `.apk`/game classes/game assets inside the release package, rejects any `examples/`, verifies `sheep-mobile-patcher.jar` embeds `sheep/mobile/runtime.dex`, and disallows game/engine classes such as `aoc/` or `com/badlogic/` in the tool jar.

---

## 5. Patching in Termux (locally on the phone, optional)

A computer is not strictly required: `sheep-mobile-patcher.jar` is a self-contained fat jar embedding dexlib2/baksmali/smali, apksig, and R8/D8, **requiring no root, Android SDK, d8, or apksigner**. All you need is OpenJDK 11+ in Termux (recommended **OpenJDK 17**, validated) plus `keytool`.

### 5.1 Install dependencies and prepare directories

```bash
pkg update && pkg upgrade
pkg install openjdk-17          # if unavailable in repos, pkg search openjdk and choose 17/21
which java keytool
termux-setup-storage
mkdir -p "$HOME/sheep" "$HOME/tmp"
cp ~/storage/downloads/sheep-mobile-patcher.jar "$HOME/sheep/"
cd "$HOME/sheep"
```

- `info`, `patch --dry-run`, and `pack-mod` have been validated on desktop with Java 17 + `-Djava.awt.headless=true -Xmx1g`; the full patching flow depends on remaining phone memory/storage.
- Use no `gui` in the pure CLI Termux environment; add `-Djava.awt.headless=true` to avoid opening Swing.
- Place the input APK somewhere Termux can read (e.g., `~/storage/downloads/aoh3.apk`, or copy it to `$HOME` first).

### 5.2 Check, dry-run, and patch

```bash
INPUT=~/storage/downloads/aoh3.apk   # a legitimate APK you purchased

java -Djava.awt.headless=true -Xmx1g \
  -jar sheep-mobile-patcher.jar info "$INPUT"

java -Djava.awt.headless=true -Xmx1g \
  -jar sheep-mobile-patcher.jar patch "$INPUT" --dry-run --i-own-the-game

# optional: neutralize PairIP and re-sign only (no runtime injected)
java -Djava.awt.headless=true -Xmx1g \
  -jar sheep-mobile-patcher.jar pairip "$INPUT" --i-own-the-game \
  -o "$HOME/tmp/aoh3-pairip.apk"

java -Djava.awt.headless=true -Xmx1g \
  -Djava.io.tmpdir="$HOME/tmp" \
  -jar sheep-mobile-patcher.jar patch "$INPUT" --i-own-the-game \
  -o "$HOME/tmp/aoh3-sheep.apk"
```

- `info` on a legitimate untouched APK may show `PairIP: active` (with the live gates listed); this is handleable: `patch`/`pairip` neutralizes it when `--i-own-the-game` is passed, and `info` on the output should show `PairIP: neutralized` and `hooks: 33/33 found`. The input must still have `already patched: false`. If the tool reports an unrecognized PairIP layout it refuses, avoiding an APK that would fail to start.
- `--i-own-the-game` is the legitimate-copy confirmation: only players who own a legitimate copy of *Age of History 3* may use it; the original APK is never modified and the output path must differ from the input.
- After completion, copy the output to shared storage and open it with the system installer:

```bash
cp "$HOME/tmp/aoh3-sheep.apk" ~/storage/downloads/
termux-open ~/storage/downloads/aoh3-sheep.apk
```

Before installing, uninstall the old version and back up saves (different signing keys, no in-place upgrade); on first launch grant "All files access" when prompted.

### 5.3 Storage, memory, and signing notes

- **Disk space**: input APK is about 742MB, output about 739MB; patching also creates an unsigned APK and smali temp files, so keep **at least 3GB free** across Termux private storage (`$HOME`) and shared storage. Put `-Djava.io.tmpdir="$HOME/tmp"` in Termux private storage, not `/sdcard` (poor FUSE permissions/performance).
- **Memory**: try `-Xmx1g` first; on `OutOfMemoryError`, raise to `-Xmx1536m` or `-Xmx2g` if phone memory allows, avoiding values so large that Android kills it in the background.
- **Signing key**: by default `keytool` generates a key and `keystore.properties` at `$HOME/.sheep/mobile/keystore.p12`; **be sure to back up both files**, otherwise you cannot later install updates generated by the same tool over the existing app. You may also copy the desktop keystore over, or specify `--ks`/`--ks-pass`/`--key-alias`.
- **Installation requirement**: the v2 re-signing scheme requires Android 8.0+; the default key differs from the official one, so uninstall the old version first and back up in-app saves.
- Full patching time in Termux depends on phone CPU/storage (APK about 742MB); if it fails, keep `latest.log` or error output and confirm the `info` pre-check passes.

---

## 6. Known limitations and risks

- The input APK has only been validated on v1.035 (the inner APK of the Xuanxing Chinese/ANZ modified build); for newer game versions with changed class/method signatures, `info` lists missing hooks.
- DEX wrapper methods are rewritten by baksmali/smali; unit and offline validation cover templates and re-disassembly of real APKs, and the author and several testers completed long on-device validation with no issues found; if a specific device shows ART verification errors, report `latest.log`.
- The runtime DEX is a single DEX (about 0.37 MB) appended as `classesN.dex`, without changing constraints beyond the original `classes.dex` method-count limit.
- Re-signing uses the tool's own key by default (`~/.sheep/mobile/keystore.p12`); keep this file and `keystore.properties`, otherwise you cannot install updates later generated by the same tool over the existing app.
- The shared directory approach depends on "All files access" permission; Android 11+ users must enable it manually once in system settings. If `--mod-dir` points to another shared path, the same permission is required.
