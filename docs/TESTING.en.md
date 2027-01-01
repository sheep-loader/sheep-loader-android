[中文](TESTING.md) | [English](TESTING.en.md)

# Sheep Loader 1.0 Acceptance Checklist (Manual)

Automated tests only prove static/offline logic is correct; this checklist is for on-device acceptance before a 1.0 release. **Do not launch the game automatically**; testers run items manually and record results.

## 0. Automated checks (run for every release)

```bash
cd sheep-loader-android
./mvnw -B clean test
bash scripts/package.sh
python3 scripts/verify-release.py release/sheep-loader-<version>
python3 scripts/generate-api-html.py --check
```

Pass criteria:

- Maven clean build and all tests pass (including `sheep-core` module tests, `GameContractTest` reflection contract checks on three builds, `HookTransformerTest` / `AdapterGeneratorTest` 22 classes / 67 hooks, `ModManagerDataTest`, `ScriptRuntimeTest`, `NativeMenuButtonRegistryTest`, `RuleEngineTest`, `SelfTestTest`, `EasterEgg8218Test`, `UpdateCheckerTest`, install/rollback/uninstall and signing/verification tests, plus mobile `MobileRuntimeTest` / patcher offline tests, including `PairipPatcherTest`, `ApkPatcherPairipTest` (synthetic PairIP APK end to end: active → neutralized, `pairip` subcommand, `--i-own-the-game` gate, manifest cleanup) and `ManifestPatcherTest`; `GameContractTest`/`HookTransformerTest`/`AdapterGeneratorTest` run when `SHEEP_TEST_GAME_FIXTURES` or `-Dsheep.test.game.fixtures` is provided, otherwise skipped; `ApkPatcherIntegrationTest` runs only with `-Dsheep.test.apk=<path>`, otherwise skipped).
- `bash scripts/package.sh` full mode generates runtime DEX, assembles `release/sheep-loader-<version>/`, runs `verify-release.py` automatically, and generates `sheep-loader-android-<version>.zip` + `.sha256` and `sheep-loader-android-<version>-src.zip` + `.sha256`; mobile artifacts are skipped only with `--pc-only`.
- `verify-release.py` prints `Release verification OK`, and the package contains **no** `examples/`, no game classes/assets, and `sheep-mobile-patcher.jar` embeds `sheep/mobile/runtime.dex`.
- `python3 scripts/generate-api-html.py --check` prints `[site-check] OK`.
- Patcher integration tests against real APKs (`-Dsheep.test.apk=...`) and on-device acceptance are run and recorded manually by testers.

## 1. Environment matrix

| Environment | Version | Required |
|---|---|---|
| Genuine Steam `game.jar` | 2026-12-19 build (sha256 `d27fbd…c496d`) | Yes |
| Legacy `aoh3.exe` | 2024-10-25 (sha256 `7621b2…fecc`) | Yes |
| Legacy `aoh3.exe` | 2024-10-21 (sha256 `df18d0…6153`) | Recommended |
| Windows 10/11 machine | — | Yes |
| Linux + Wine (optional) | — | Recommended |
| Android device (when mobile releases) | ARM64 Android 8+ | Yes (mobile) |

## 2. Installation/upgrade checks

- [ ] Extract the release package and confirm there is no `examples/` directory; `sheep-mod/` initially installs only `sheep-api.jar` (plus `.sheep/`).
- [ ] Run `install.bat` on Windows or `./install.sh <game-dir>` on Linux; installer prints `Original game files were not modified.`.
- [ ] `java -jar sheep-installer.jar doctor --game-dir <game>` returns `Result: OK`; `status` shows `Game matches: yes` and `Mods: 1`.
- [ ] Original game file check: sha256 of `game.jar` / `aoh3.exe` unchanged before/after install, and no files added to the game directory outside `sheep-mod/`.
- [ ] After upgrade install over an old version, old `config.json` and user mods are preserved; no example/test mods are auto-added to `sheep-mod/`.
- [ ] Uninstall: `uninstall.bat/.sh` (without `--purge`) removes only `.sheep`, keeping mods and config; `--purge` removes the whole `sheep-mod/`.

## 2.5 0.8.5 feature pre-checks (static/host-side)

- [ ] `HookTransformerTest` / `AdapterGeneratorTest` pass on all three builds: 22 target classes / 67 hooks.
- [ ] `preflight` prints `[problem] invalid patch ...` for invalid JSON patches; two mods overriding the same target print `[conflict]`; the `scripts/` directory does not appear in overlay targets.
- [ ] Copy `examples/example-script-mod/` from source into `sheep-mod/` (or write your own), pass `check-mod`; startup log shows `Loaded script mod script <mod>:scripts/main.js`; native buttons/script events are verified on device per item 3.2.
- [ ] Native button injection: use a test mod to register `NativeUi.addButton` on `MAIN_MENU`, confirm the button appears and is clickable on device; after closing, the button is removed from current menus.

## 2.6 0.9.3 feature pre-checks

- [ ] `report` bundle includes `state/recovery.json` (when present), `reports/selftest-report.json` (after running self-test), `workshop.txt`; `doctor` notes `recovery-needed`.
- [ ] After upgrade install `.sheep/backup/state.json` exists; `java -jar sheep-installer.jar rollback --game-dir <game>` restores the previous version and `doctor` passes.
- [ ] Manually place `recovery-needed` in `.sheep/`, launch via `sheep-play`; it should automatically enter safe mode (log shows safe-mode marker), and the marker is removed after successful ready.
- [ ] In-game Mod Manager: Up/Dn ordering writes `config.json.order` and takes effect next launch; log filter box filters `latest.log`; Self-Test generates `selftest-report.json` and all pass; Reload Data/Reload Scripts log reload records.
- [ ] `version` / `status` show `versionCode 1000`; `state.json` contains `"versionCode": 1000`; update sources with `versionCode` compare numerically (without `versionCode`, compare SemVer numerically).
- [ ] `portable --game-dir <game> --payload <release>/payload --dry-run` prints the portable directory and command without adding files to the game directory; actual launch (optional) enters the game.
- [ ] All four `new-mod` types (data/script/code/mixin) pass `check-mod` after generation (code/mixin require Maven build).
- [ ] `keygen` → `sign-mod <mod> --key ...` → `verify-mod <mod>` succeed; modifying mod files makes `verify-mod` fail.
- [ ] `install-mod <local jar/folder>` installs into `sheep-mod/` and is visible to `doctor`; rejects sha256 mismatch; `registry-install` works with a local `registry-index.json`; `import-workshop` correctly recognizes sheep format and official `mod.txt` format when a Steam Workshop directory exists.
- [ ] Declarative rules: copy/build `examples/example-rules-mod/` into `sheep-mod/`; startup log contains `[rules:sheep.example.rules:rules/main.json] loaded 2 rule(s)`; `turnStart` logs appear.
- [ ] Script sandbox: when a script mod sets `"scriptSandbox": true` under `custom.sheep`, `Java.type('java.io.File')` is blocked while the `Sheep` facade and allow-listed classes work; behavior unchanged when unset.
- [ ] Invalid JSON overlay results (e.g., full-file overriding a `.json` with invalid content) make `preflight` report `invalid JSON overlay result`.

## 2.7 0.9.5 schemaVersion 3 and Gauntlet fix pre-checks

- [ ] `check-mod` on legacy `schema: 2` manifests reports `legacy schema 2 mod.json is no longer supported; migrate to schemaVersion 3`; legacy `loaderApi`/`game`/`dependencies` manifests fail to load.
- [ ] New-format examples (`schemaVersion: 3`, `environment`, `depends`, `custom.sheep`) pass `check-mod` and load; example mods and gauntlet manifests are all migrated.
- [ ] `depends` string/array OR, space/comma AND, `provides` aliases, `recommends`/`suggests` only logging/ordering, `breaks`/`conflicts` disable the declaring mod on match; invalid version ranges disable only the affected mod without breaking resolution.
- [ ] `entrypoints` supports string and array/object forms and executes multiple entrypoints by `main` + current platform key; `mixins` objects activate by `environment`.
- [ ] PC directory mod `jars` relative paths and JAR mod `jars` are extracted to `sheep-mod/.sheep/cache/nested/<modId>/` and added to class loading; `check-mod` validates entrypoints/classes for nested JARs too.
- [ ] On PC startup all enabled mods/contexts are registered before `onLoad` runs, so `sheep.api`'s first initialization discovers and loads rules/scripts of later mods; entrypoint initialization failure removes that mod and its dependents while others continue.
- [ ] `LoaderContext.readResource("/...")`, `ResourceManager`, `SheepApi.config(modId, "../x.json")`, `ModConfig.load(dir, "/tmp/x.json")` all throw `IllegalArgumentException`.
- [ ] After a script listener throws, the log records `disabled after listener error`, `ScriptRuntime.loadedScripts()` no longer contains that script, and active count decreases.
- [ ] Gauntlet cases `manifest.semver.invalid_range`, `resource.read.leading_slash`, `config.filename_traversal`, `script.listener_error_disable_contract`, `rules.manifest_loaded` all pass (Android also passes `android.resource.leading_slash`).

## 2.8 0.9.6 extension pre-checks

- [ ] `SheepApi.methodHooks()`: register `before/after` hooks by descriptor, read/modify arguments and return values, call `skipOriginal()`; exception isolation count increases; `onIfAvailable` returns null for nonexistent methods.
- [ ] Android: `index-apk game.apk -o index.json` and `diff-index old.json new.json` run; after `patch --hook owner#method(desc)` or `--hook-file` generates wrappers, confirm the corresponding `MethodHooks` callbacks fire in runtime logs (via test mod or logs).
- [ ] `GameObjects` reads the player civilization's `fGold` and modifies it via `trySet`; `SheepApi.refreshWorld()` refreshes the cache; `GameTasks.runOnMainThread` returns to the main thread from a background thread.
- [ ] `SheepApi.saveData(modId)` writes per slot to `.sheep/save-data/<slot>/<modId>.json`; automatically restores on load; file remains after disabling and re-enabling the mod; `SaveDataEvent` fires all four stages as required, and a `Save_1` exception triggers `SAVE_FAILURE` while preserving the original exception.
- [ ] `SheepApi.ui().input().register(priority, ...)` intercepts F8/clicks and consumes events; closing the registration restores event propagation; `NativeUi`/`NativeMenu` native elements remain operable.
- [ ] `SheepApi.mapView()`: camera coordinates/zoom/visible bounds work on the Steam build; old 2024 builds return `NaN`/null/defaults without throwing; `onDrawAfter` runs after `Map.drawMap`.
- [ ] Editor: in the scenario editor `SheepApi.editor().isEditingScenario()`/`scenario()`/`details()`/`scenarioTag()` are readable; `addPage` + `addEntry` show an entry on the specified editor screen and open the custom page; `EditorData` `save/copyTo/exportTo/importFrom` create/read `.sheep/editor-data/<modId>/<scenarioTag>.json`.
- [ ] UFMS reservation: register a test command `ping` and `dispatch("/ping")` returns a reply; interceptors can consume commands; `Ufms.time().advanceTurns` returns unsupported without a provider; `capture` returns metadata, `restore` defaults to unsupported; after installing a test `UfmsProvider`, restore/time/participant interfaces go through the provider.
- [ ] `version`/`status` show `0.9.6` and `versionCode 906`; `site/sheep-api/index.html` and `api-contract.json` have version 0.9.6.

## 2.9 Native settlement hook event catalog pre-checks (0.9.6 addendum, version unchanged)

- [ ] `SheepApi.settlementCatalog()` returns 30 catalog entries covering 9 categories: ECONOMY/FINANCE/RESEARCH/CONSTRUCTION/ARMY_ARRIVAL/CASUALTY/COUNTRY_ELIMINATED/SURRENDER/VICTORY_DEFEAT.
- [ ] Re-running `patch <apk> -o <out.apk>` on Android lists `generic hook wrapped` or optional skip notes for settlement catalog wrappers in notes (missing methods do not fail patching); the generated APK fires corresponding `EconomySettlementEvent` etc. in monthly settlement/battle/surrender/victory-defeat scenarios (verifiable with test mods or logs).
- [ ] `SurrenderEvent` before is cancellable and blocks surrender returning false; `CasualtyEvent`, `CountryEliminatedEvent`, `ArmyArrivalEvent`, `VictoryDefeatEvent` fields match native state.
- [ ] Scripts/rules can subscribe to `economysettlement`/`financesettlement`/`researchsettlement`/`constructionsettlement`/`armyarrival`/`casualty`/`countryeliminated`/`surrender`/`victorydefeat`.
- [ ] Version remains 0.9.6 / versionCode 906; no new tag/release created.

## 2.10 0.9.7 PairIP neutralization pre-checks (automated + manual)

- [ ] `PairipPatcherTest` passes: all 4 gates of an active synthetic fixture (`SignatureCheck.verifyIntegrity`, `VMRunner.invoke`, `StartupLauncher.launch`, `VMRunner.<clinit>` loading `libpairipcore.so`) are recognized and rewritten to stubs, the string-vault `Application` shell is kept and a thin shell is restored to its superclass, reassembly reports `neutralized`, and a second pass is idempotent.
- [ ] `ApkPatcherPairipTest` passes: without `--i-own-the-game`, `patch`/`pairip` on a synthetic PairIP APK refuse, print the disclaimer, and write no output; with `--i-own-the-game`, `patch` output reports `PairIP: neutralized`, hooks are applied, v2 signature verifies, `CHECK_LICENSE`/`com.pairip.*` components are removed, and `com.pairip.application.Application` is kept; `pairip` output has no sheep marker/`classes2.dex` and can still be processed by `patch`.
- [ ] Manual check on a real legitimate APK (testers' own lawfully owned copies only): `info` lists the live gates; after `patch <apk> --i-own-the-game -o <out.apk>`, `info` on the output shows `PairIP: neutralized`, `hooks: 33/33 found`, `already patched: true`; `apksigner verify` passes; on-device install and startup work.
- [ ] An unrecognized PairIP layout (missing `SignatureCheck`/`VMRunner` gates) is refused and produces no output.

## 2.11 1.0.0 Version Sync Pre-checks

- [ ] `pom.xml`, `Adapter`, `SheepApi`, installer and patcher/runtime versions, adapter `loaderApi`, example and API `mod.json`, and packaging script all report `1.0.0`, with `versionCode` `1000`.
- [ ] `version`/`status` output `1.0.0 (versionCode 1000, API 1.0.0)`; `sheep-mobile-patcher version` outputs `1.0.0`; `site/sheep-api/index.html` and `api-contract.json` show version `1.0.0`.
- [ ] `./mvnw -B clean test` passes; `bash scripts/package.sh` generates the 1.0.0 full package and passes `verify-release.py`; the shared PC baseline matches PC main repository 1.0.0.

## 3. PC on-device smoke test (each build)

Clear or back up the old `latest.log` before launch for easy inspection.

### 3.1 Launch and lifecycle

- [ ] Normal launch (`sheep-play.bat` / `sheep-play.sh`) reaches the main menu with normal title/version.
- [ ] `.sheep/logs/latest.log`: `Game ready` appears; no `[ERROR]`, no `required hook was not applied`, no Mixin injection failures.
- [ ] `.sheep/state.json` `adapterId` / `launchFile` match the actual game build (Steam should be `aoh3-win32-20261219` / `game.jar`).
- [ ] New game → select scenario → enter map; `ScenarioLoadedEvent`, `NewGameStartedEvent` fire normally (check logs or example test mod).
- [ ] Save → load; `SaveGameEvent`, `LoadGameEvent`, `SaveLoadedEvent` work normally.
- [ ] Quit game; no lingering crash window; `GameShutdownEvent` logs normally.
- [ ] Debug launch (`sheep-play-debug`) and console logs work; safe mode (`sheep-safe-mode`) still reaches the game with all mods disabled.
- [ ] After uninstalling/disabling `sheep-api.jar`, mods depending on `sheep.api` are rejected with a clear dependency error in logs.

### 3.2 Core hooks and cancellable events

Verify in a temporary test mod (built from `examples/` in source, or a custom Mixin/API test mod):

- [ ] `WarDeclareEvent.cancel()` blocks declaration with no subsequent `WarDeclaredEvent`; without cancelling, declaration succeeds and fires after-events.
- [ ] `BuildingQueueEvent.cancel()` blocks queueing; without cancelling, `BuildingQueuedEvent` fires and gold deduction/queueing work normally.
- [ ] `RecruitEvent.cancel()`, `ArmyMoveEvent.cancel()` similarly.
- [ ] `ProvinceOwnerChangeEvent.cancel()` blocks `setProvinceOwner`; without cancelling, ownership changes and vanilla behavior is normal.
- [ ] `NativeElementClickEvent.cancel()` blocks vanilla button logic; `NativeElementRightClickEvent` intercepts right-click; hover events fire only when the element changes, without flooding.
- [ ] Spot-check new notification events: `BattleStartedEvent`/`BattleEndedEvent`, `BattleCreatedEvent`/`BattleUpdateEvent`, `SiegeStatusEvent`/`SiegeProgressEvent`, `TechnologyResearchedEvent`, `LoanTakenEvent`/`LoanRepaidEvent`, `LawAdoptedEvent`, `EventDecisionEvent`, `EventTriggerEvent`, `AiUpdateEvent`, `ProvinceControllerChangedEvent` (at least once each, reasonable arguments).
- [ ] `AiDecisionEvent.cancel()` skips the corresponding AI decision step (test one as needed); `PeaceTreatyEvent.cancel()` prevents `enforceDemands`; `EventOutcomeEvent.cancel()` skips event option outcome execution.
- [ ] Script mods: `Sheep.on(...)`/`onCancellable` events, `Sheep.actions()`, `Sheep.ui().toast()`, `Sheep.config()`, `Sheep.scheduleSeconds` work; script exceptions only disable that script and log, without affecting other mods.
- [ ] `TurnEndEvent`/`TurnStartEvent` fire on the game thread; modifying UI in listeners via `Dispatch.MAIN_THREAD` or `scheduler().submit` does not crash.

### 3.3 Actions and data access

- [ ] `addGold` / `setGold` / `addManpower`: state matches `ActionResult.ok()`; invalid civId returns `ok=false` without crashing.
- [ ] `addBuildingConstruction` / `completeBuilding` / `destroyBuilding` / `cancelBuildingConstruction`.
- [ ] `declareWar` / `makePeace` / `addAlliance` / `addTruce` / `setRelation` / `addVassal` / `setVassalTributeLevel`.
- [ ] `recruitArmy` / `moveArmy` / `disbandArmy` / `moveCapital`.
- [ ] `setActiveResearch` / `takeLoan` / `repayLoan` / `setWarWeariness` / `advanceDays` / `setGameSpeed` (check speed clamped to MIN/MAX).
- [ ] Calling actions off the main thread returns failure reason `must be called on the game main thread`.
- [ ] `ContentLookup` spot-check: `buildingById`, `technologyById`, `eventById`, `governmentById`, `religionById`, `lawById`, `armyType`, `scenarioByTag` fields sensible; `Province.data5()`–`data10()`, `populationData()` non-null (when the build has data).
- [ ] `Diplomacy.vassals()`/`overlordCivId()`/`rivals()`/`defensivePacts()`/`guaranteedBy()` match in-game checks.
- [ ] `Civilization.hasTechnology/researchProgress/loans/warWeariness` match UI display.
- [ ] `WorldCache`: repeated queries in the same frame are consistent; refresh after turn change, load, new scenario (e.g., province list/civilization gold changes visible).

### 3.4 In-game Mod Manager and UI

- [ ] `Sheep` toolbar appears at the bottom-left of the main menu; clicking **Mod Manager** opens the panel; **F10** also opens/refreshes it.
- [ ] Mod Manager shows loader/API/adapter, `sheep-mod` path, installed mods (id/name/version/source/loaded state); `sheep.api` checkbox is disabled.
- [ ] Unchecking a mod (not `sheep.api`) updates `sheep-mod/config.json` `disabled` while preserving `order`/other keys; after restart that mod no longer loads; re-checking restores it.
- [ ] Mod Manager bottom shows the last ~18 lines of `latest.log`; shows placeholder text when there are no logs.
- [ ] Main-menu toolbar buttons (`Ui.menuButtons()`), Mod Settings pages (`Ui.settings()`), confirm/input dialogs, toasts, keybindings (F10 and custom keys) work on main menu/in-game; after closing, vanilla main-menu input is restored.
- [ ] Full-screen replacement (e.g., example `SHEEP_EXAMPLE_CUSTOM_MENU=1` test): enters replacement screen, vanilla rendering/input suppressed; "Restore native menu" restores vanilla.
- [ ] `NativeUi.enqueue` modifies vanilla menu element text/visibility inside `GameReadyEvent`/button callbacks without `ConcurrentModificationException`.
- [ ] Custom fonts/CJK: `UiTheme.useDefaultCjkFont(26)` renders Chinese normally; falls back to default font on load failure without crashing.

### 3.5 Diagnostics and release tools

- [ ] `java -jar sheep-installer.jar preflight --game-dir <game>` returns 0 and lists overlay targets; two mods overriding the same path report a load-order conflict.
- [ ] `java -jar sheep-installer.jar report --game-dir <game>` generates a zip; extracting verifies `report.txt`, `env.txt`, `status.txt`, `doctor.txt`, `overlay.txt`, `mods.txt`, `state/*`, `logs/*`, `adapters/index.txt` exist with sensible content; must not contain game classes/assets or keys.
- [ ] GUI diagnostics page "Export report" button generates and displays the path successfully.
- [ ] After manually deleting `sheep-api.jar` from `sheep-mod` (or in an uninstalled directory), `report` still generates and clearly explains the missing state.
- [ ] `check-mod`, `dump-overlay`, `explain-path` still work on user mods.
- [ ] Standalone mobile GUI: `java -jar sheep-mobile-patcher.jar gui` (or double-clicking the JAR with no arguments) opens a window, allows selecting APK/output/keystore, runs compatibility check, patch+sign, and `pack-mod` conversion; original APK is never modified.
- [ ] `new-mod`, `keygen`, `sign-mod`, `verify-mod`, `install-mod`, `registry-install`, `import-workshop` CLI commands pass as shown in the [usage guide](USAGE.en.md).

## 4. Mobile acceptance (required when mobile releases with 1.0)

- [ ] `sheep-mobile-patcher.jar info <apk>` identifies PairIP status and target version: an untouched legitimate APK shows `PairIP: active` (with live gates) and `compatible`; a PairIP-neutralized APK shows `PairIP: neutralized`.
- [ ] Legitimate-copy gate: when the input contains PairIP, `patch`/`pairip` without `--i-own-the-game` are refused with the disclaimer shown and no output written; they proceed only with `--i-own-the-game` (the GUI likewise refuses when the legitimate-copy checkbox is unticked).
- [ ] `pairip <apk> --i-own-the-game -o <out.apk>` succeeds: output has no `META-INF/sheep-mobile.json`/`classes2.dex`; `info` shows `PairIP: neutralized`, `already patched: false`; `CHECK_LICENSE` and `com.pairip.*` manifest components are removed without adding permissions; the string-vault `com.pairip.application.Application` shell is kept; the output can still be passed to `patch ... --i-own-the-game` to inject the runtime.
- [ ] `patch <apk> --i-own-the-game -o <out.apk>` succeeds (input may have active or neutralized PairIP); `apksigner verify` passes (v2); `zipalign -c` passes; `classes2.dex` and `META-INF/sheep-mobile.json` exist; `info` recognizes the output as `already patched: true` with PairIP `neutralized`.
- [ ] On device uninstall old version → install output APK → grant "All files access".
- [ ] Put a data mod (copied from source `examples/example-mobile-data-mod/`) and a DEX code mod (`pack-mod` output) into `/storage/emulated/0/sheep-mod/`, launch the game and confirm mods take effect; logs are written to `.sheep/logs/latest.log` or `adb logcat -s SheepMobile`.
- [ ] Shared 0.9.5 baseline: mods declaring `schemaVersion: 3`, `environment: "android"`, and `"depends": {"sheep.api": ">=0.9.0, <2.0.0"}` load normally; `custom.sheep.rules` triggers logs; `SheepApi.runSelfTest()` generates `.sheep/reports/selftest-report.json`; modifying override files then `SheepApi.reloadData()` hot-reloads data; `SheepApi.mods()` includes built-in `sheep.api`.
- [ ] Script mods (`custom.sheep.scripts`) are not loaded on mobile; errors are logged and skipped without crashing; mods with active `mixins` are rejected with a reason; mods with `jars` nested JARs are rejected with a `pack-mod` prompt.
- [ ] Mobile 0.9.5 UI regression: custom UI Chinese labels display normally instead of tofu, buttons/backdrops are clickable; Android does not show the desktop "resolution differs from screen resolution" dialog (`[sheep-ui]` log should show `resolution check: android ... mismatch=false`).
- [ ] Without permission/missing directory/empty directory, the app does not crash and shows readable prompts.
- [ ] The mobile tool signing key (default `~/.sheep/mobile/keystore.p12` + `keystore.properties`) stays unchanged after upgrade packaging and can install over old patched builds.
- [ ] Mobile contains no game classes/assets/JRE; release packages contain no example/test mods (`examples/` only in source repository), confirming no game content is distributed.

## 5. Pass criteria

- All "required" environments + all blocking items checked and passing;
- No new crashes/blocking bugs; no unknown `[ERROR]` in `latest.log`;
- Release package verification passes and the changelog and this checklist are updated;
- Only then mark the version as 1.0.0 (running a 1.0.0-rc.1 for small-scale community validation first is recommended).

---

## 6. Validation records (migrated from the old README)

Environment: Linux + Wine 11.23 + Xvfb + bundled Windows JRE (2024-10-25 build uses amd64 JRE 8u191; 2024-10-21 build uses x86 JRE 8u472).

Validated:

- **Unit tests (Maven)**: all loader + sheep-api tests pass (JSON/patches/dependencies/overlay/all-file-path overrides/SheepFiles/adapters/Mixin config validation/language properties merge/EventBus priority and main-thread dispatch/ModConfig isolation and failure handling/Scheduler frame and second tasks/ScreenIds 165 mappings/GameHooks cancellable and argument cloning/SheepCli/Hook transforms/new event bridges/Localization/ActionResult/per-mod resource reads/log ring buffer, plus `GameContractTest` reflection contract checks on three game builds). 0.8.5 only ran host-side unit tests and offline bytecode validation, without launching the game.
- **0.5.1 UX feature host-side validation**: `gui` compiled/packaged; `check-update` verified version comparison/URL/notes output using a local HTTP update source; install script template bash syntax checked; GUI interactive testing on device not performed.
- **Offline bytecode validation (no game launch)**: `HookTransformerTest` transforms all 22 hooked target classes in the 2024-10-21 / 2024-10-25 `aoh3.exe` and 2026-12-19 Steam `game.jar`, verified with ASM `CheckClassAdapter`. `AdapterGeneratorTest` verifies all 22 target classes / 67 hooks match across all three builds.
- **Reflection contract validation (no game launch)**: `GameContractTest` uses ASM to read class files from the three builds and checks all hardcoded `sheep-api` class/field/method signatures (including 165 `ScreenIds` native fields, content tables, Diplomacy/Vassal, tech/loans, battle/siege/law/event decisions, AI/peace treaties/event trigger and outcome, native button construction, map/editor, etc.); the Steam build strictly validates all `ScreenIds`, while old builds treat new view fields as optional.
- **CLI host-side validation**: `dump-overlay`, `explain-path game/Governments.json`, `check-mod` (example data mod), and `doctor` on a local game directory all returned expected results; no game launch.
- **0.8.5 tool host-side validation**: `report` generated a diagnostics zip with expected `report.txt`/`env.txt`/`status.txt`/`doctor.txt`/`overlay.txt`/`mods.txt`/`state/*`/`adapters/index.txt`; `preflight` returned `Result: OK`; `doctor` still passed; `ModManagerDataTest` passed (scan/toggle config.json/log tail/reject overwriting corrupt config); GUI and report button compiled but GUI interactive testing not performed; in-game Mod Manager not yet shown on device.
- **Language override host-side validation (no game launch)**: `LanguageProperties` merged real `Bundle.properties`, `Bundle_cn_sp.properties`, and `civilizations/Bundle_cn_sp.properties`; all original keys preserved, overridden keys took effect, new keys appended correctly. Example language overrides not validated in-game.
- **2024-10-25 build launched via Wine + new loader**: adapter `aoh3-win32-20241025` verified; `.sheep/lib` Mixin/ASM libraries loaded; two Mixin configs (`sheep-api.mixins.json`, `sheep.example.mixin.mixins.json`) registered and transformed; `sheep.api` and example API mod initialized; entrypoint-less pure Mixin example mod injected `AA_Game.create()` RETURN; `LoaderReadyEvent`/`GameReadyEvent`/`FrameEvent` fired via `sheep-api` Mixin; data patch applied and hit by `FileManager.loadFile`; native Steam initialization skipped automatically when Steam not running, no `steamworks4j64.dll` crash; `MixinMenuManager` injected; custom HUD overlay confirmed above vanilla UI via screenshot; `EconomyIncomeEvent` fired during old-build scenario load; full-screen replacement/native menu suppression API implemented and Mixin-injected, but full interactive acceptance still requires later manual verification and the default example is not enabled.
- **2024-10-21 old build regression**: loader 0.2.0 + Mixin subsystem + example mod passed startup validation (0.2.1 only added pure-data language overlay, game not launched again).
- **0.5.1 new features** (GUI manager, multilingual UI, update checks, log capture, CLI options, extended core hooks, safe mode and startup recovery, diagnostics CLI, sheep-api new events/accessors/actions/fonts, etc.) only had host-side unit tests, offline bytecode validation, CLI, and local HTTP update source validation, **not on-device game validation** (per agreement the game is no longer launched automatically).
- **0.5.1 release SHA-256** in `release/sheep-loader-0.5.1-windows-linux.zip.sha256`.
- **0.8.5 new capability host-side validation**: all 53 Maven tests passed (new `ScriptRuntimeTest`: script manifest reading, directory/JAR script resources, Nashorn registering events and cancelling war declaration; `NativeMenuButtonRegistryTest`: ASM generating native button subclass and invoking callbacks); `HookTransformerTest`/`AdapterGeneratorTest` cover 22 target classes / 67 hooks across three builds; `GameContractTest` extended AI/battle/peace treaty/event trigger and outcome/native button construction contracts; `preflight` verified reporting invalid JSON patch diagnostics and multi-mod load-order conflicts; `examples/example-script-mod` passed `check-mod`; script runtime and native button injection not yet validated on device.
- **0.9.0 host-side validation**: all 56 Maven tests passed (new `RuleEngineTest`, `SelfTestTest`, script sandbox/Nashorn tests, ModManagerData ordering tests, etc.); CLI verified `new-mod` four types, `check-mod` script/rules examples (0 overlay candidates), `install-mod`/`registry-install` (including sha256 mismatch rejection), `keygen`/`sign-mod`/`verify-mod` (verification fails after tampering), `portable --dry-run`, install backup/`rollback` round-trip, and `doctor`; `preflight` errored on invalid JSON override results; `report` included `workshop.txt`/recovery/backup/self-test entries; mobile `sheep-mobile-patcher` tests passed (standalone GUI compiled, not clicked on desktop/device).
- **0.9.0 release SHA-256** in `release/sheep-loader-0.9.0-windows-linux.zip.sha256`; genuine Steam directory `Age_of_History_3_steam/` installed (`launchFile=game.jar`, `adapter=aoh3-win32-20261219`), `doctor` returned `Result: OK`; game not auto-launched at that time, and these features were later validated by the author and several testers in long on-device sessions (see the 0.9.3 record below).
- **0.9.1 version sync validation**: all 58 Maven tests passed; loader/API/installer/adapter/examples/docs/function-table site version unified to 0.9.1; no release package rebuilt.
- **0.9.2 easter egg validation**: all 61 Maven tests passed; added `name="8218"` + `rainfall=true` metadata parsing, trigger matching, and 8218 modal overlay tests; version unified to 0.9.2; no release package rebuilt.
- **0.9.3 fix validation**: all 65 Maven tests passed; covered UI input chain fixes, default CJK font loading, resolution prompt, 8218 text/close logic, `GameReady` auto-trigger integration test, war-declare `NoSuchMethodError` fix (`HookTransformerTest` verifies all `SheepHooks` static call signatures in transformed bytecode), and `versionCode` (903) numeric comparison plus `0.9.114514 < 0.10.1` SemVer regression test; 0.9.3 was repackaged and synced to two workspace game directories.
- **0.9.5 validation**: `./mvnw -B clean test` passed fully (`ApkPatcherIntegrationTest` skipped 1 item because `-Dsheep.test.apk` was not provided); `bash scripts/package.sh` rebuilt runtime DEX and generated `release/sheep-loader-android-0.9.5.zip` with sha256, passing `verify-release.py`; site check passed; `pack-mod` smoke output had `schemaVersion: 3` + `classes.dex`.
- **0.9.6 native settlement hook addendum validation (version remains 0.9.6)**: Android `./mvnw -B clean test` passed fully (`SettlementHooksTest` 4 items; `GenericSmaliPatcherTest` verified parsing/dedup and missing-entry skipping of 30 optional selectors; `ApkPatcherIntegrationTest` still skipped 1 item without `-Dsheep.test.apk`); `scripts/generate-api-html.py --check` passed; PC side passed `clean test` and 30-entry Steam build contracts; version not bumped, no new tag/release.
- **0.9.6 validation**: shared baseline `./mvnw -B clean test` passed fully (new `GenericMethodHookTransformerTest`, `GenericSmaliPatcherTest`, `ApkIndexerTest`, `MobileMethodHookTest`, `UiInputTest`, `EditorDataTest`, `SaveFailureEventTest`, `UfmsReservedTest`, etc.; `ApkPatcherIntegrationTest` skipped 1 item because `-Dsheep.test.apk` was not provided); `bash scripts/package.sh` rebuilt runtime DEX (498140 bytes) and generated `release/sheep-loader-android-0.9.6.zip`, source zip, and sha256, passing `verify-release.py`; site check passed; `sheep-mobile-patcher version` outputs `0.9.6`, `pack-mod` smoke generated a DEX JAR with 1 dex / 3 classes; end-to-end patching tests of `index-apk`/`--hook` against a real APK still await `-Dsheep.test.apk`.
- **0.9.7 validation**: `./mvnw -B clean test` passed fully (11 modules, 138 tests, 1 skipped: `ApkPatcherIntegrationTest` without `-Dsheep.test.apk`; `PairipPatcherTest` 4 items, `ApkPatcherPairipTest` 3 items, and `ManifestPatcherTest` 4 items passed); `bash scripts/package.sh` rebuilt the runtime DEX (541136 bytes) and generated `release/sheep-loader-android-0.9.7.zip`, source zip, and sha256, with `verify-release.py` printing `Release verification OK` (56 files); `scripts/generate-api-html.py --check` passed; `sheep-mobile-patcher version` outputs `0.9.7`, and `sheep-installer version` outputs `0.9.7 (versionCode 907, API 0.9.7)`; real-APK end-to-end patching tests still await `-Dsheep.test.apk`.
- **1.0.0 release validation (2027-01-02)**: `./mvnw -B clean test` passed fully (11 modules, 138 tests, 1 skipped: `ApkPatcherIntegrationTest` without `-Dsheep.test.apk`); `bash scripts/package.sh` rebuilt the runtime DEX (541136 bytes) and generated `release/sheep-loader-android-1.0.0.zip`, source zip, and sha256, with `verify-release.py` printing `Release verification OK` (56 files); `scripts/generate-api-html.py --check` passed; `sheep-mobile-patcher version` outputs `1.0.0`, and `sheep-installer version` outputs `1.0.0 (versionCode 1000, API 1.0.0)`; the shared PC baseline is synced to 1.0.0, and the game was not auto-launched.
- **Install/launch/doctor flows** did not modify vanilla `aoh3.exe`, `jre/`, `game/`, `gfx/`, `ui/`, `audio/`, `map/`, or `settings/`; release package passed `verify-release.py` (no game files/classes/assets).
- **Android 0.9.3 sync validation**: of 79 `mvn test` items, 78 passed, 0 failed, 1 skipped (`ApkPatcherIntegrationTest` requires `-Dsheep.test.apk`); `UiRuntime` skips desktop AWT resolution detection on Android and logs `resolution check: android ... mismatch=false`; `bash scripts/package.sh` rebuilt runtime DEX (374468 bytes) and generated `release/sheep-loader-android-0.9.3/`, passing the release guard (37 files, no game files/classes/assets), all relative links in packaged docs valid, and embedded DEX SHA-256 in `sheep-mobile-patcher.jar` matched build output; smoke test confirmed `sheep-installer version` outputs `versionCode 903, API 0.9.3` and patcher `help` outputs `Sheep Mobile Patcher 0.9.3`; shared source retains only expected Android-specific differences from PC 0.9.3 (`ModResolver.resolveAndroid`, `InstallerMain` mobile, `SheepManagerGui` mobile tab, `UiRuntime` AWT guard). Android on-device patching/launch/UI interaction was validated by the author and several testers in long on-device sessions with no issues found; neither PC workspace game directory was modified, and `doctor` returned `Result: OK` for both.
- **0.9.3 on-device validation (recorded 2026-12-28)**: the project author and several invited testers completed long on-device testing covering PC launch/runtime and Android patching/runtime with no issues found; earlier "pending manual acceptance/on-device acceptance" statuses were updated (see the [platform capability matrix](PLATFORMS.en.md)). Individual interactions can still be regressed using the checklist above.
