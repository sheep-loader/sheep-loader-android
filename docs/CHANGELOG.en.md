[中文](CHANGELOG.md) | [English](CHANGELOG.en.md)

# Changelog

## 0.9.6 — Generic method hooks, object/save extensions, UI/map/editor, and UFMS reservation

- **Generic method-level hooks (PC + Android)**: added `sheep.api.hook.MethodHooks` / `MethodHook` / `MethodHookContext` / `MethodInfo` / `HookOperation` / `HookRegistration`, supporting `before/after`, argument modification, return value modification, skipping the original method, `self` reference, exception isolation, priority ordering, stable ID aliases, method index JSON loading, and capability queries; `SheepApi.methodHooks()` is the public entry point, and `SheepApiRuntime` reads `sheep-mod/.sheep/method-index.json` automatically at startup.
  - PC adds `GenericMethodHookTransformer` integrated into `SheepTransformer`, generating ASM wrappers for any registered method by descriptor; Android shares the PC `sheep-loader` module.
  - Android adds `GenericHookSpec` / `GenericSmaliPatcher`; patch-time options `--hook owner#method(descriptor)`, `--hook-file <json>`, `--hook-all-hookable`; wrappers call `MobileHooks.isMethodHooked/beforeMethod/afterMethod`, dispatched uniformly at runtime through `MethodHookBridge` → `MethodHooks`, so new method hooks require no loader Java code changes.
  - When `Save_1` throws, the original exception is rethrown while `GameHooks.SAVE_FAILED` triggers `SaveDataEvent.SAVE_FAILURE`.
- **Native object access and main-thread tasks**: added `GameObject`, `GameObjects`, and `GameTasks`; `SheepApi.refreshWorld()` refreshes the per-frame world cache.
- **Save extension**: added `SaveData`, `SaveDataStore`, and `SaveDataEvent`, isolated per save slot + modId as `sheep-mod/.sheep/save-data/<slot>/<modId>.json` sidecar files with atomic writes, retained after a mod is disabled; `SheepApi.saveData(modId)` is the public entry point.
- **UI takeover / input / map camera**: added `UiInput` and the `Ui.input()` interceptor chain; added `MapView` / `SheepApi.mapView()` for map coordinates, zoom, camera, and draw hooks; safely degrades on old 2024 builds lacking `MapCamera`.
- **Scenario editor interface**: added `ScenarioEditor` / `EditorData` / `EditorDataStore`; reads current editing Details/tag/campaign, supports custom page/entry mounting and per-mod + per-scenario sidecar data save/load/copy/export/import.
- **UFMS reservation**: added `Ufms` command registration/interception/dispatch, participant identity/order, time control, snapshot capture/restore placeholders, and the `UfmsProvider` extension point.
- **Automated version indexing/diff tools (Android)**: added `ApkIndexer` (`index-apk`) and `IndexDiff` (`diff-index`), plus generic hook options in `MobilePatcherMain`/`PatchOptions`.
- **Docs and tests**: synchronized API, API cookbook, Android guide, platform matrix, testing docs, and generated site; added method hook, generic smali, APK index, object access, save, input, editor, and UFMS tests; `GameContractTest` adds map/editor signature checks.
- **Version sync**: version synchronized to **0.9.6** (`pom.xml`, `Adapter.VERSION_CODE = 906`, loader/API/installer constants, adapter `loaderApi`, examples, packaging scripts, and function-table site); existing `v0.9.5` tag/release not moved; frozen Java API only receives additions.

### 0.9.6 addendum — Native settlement hook event catalog (version number unchanged)

- Added shared `SettlementHookCatalog`, `SettlementHooks`, `SettlementCatalog`, and 9 typed events (economy/finance/research/construction/army arrival/casualty/country eliminated/surrender/victory-defeat), mapping 30 native method entries; `SheepApi.settlementCatalog()` enumerates the catalog.
- PC/Android auto-generate wrappers through the generic method hook backend (ASM at PC startup; on Android `ApkPatcher` automatically appends 30 optional smali wrappers during patching, skipping missing entries and writing notes); `SheepApiRuntime` registers the catalog at startup and forwards before/after calls as typed events and `GameHookEvent`.
- `SurrenderEvent` before is cancellable; `CasualtyEvent` covers `Battle.updateBattle_SummaryCasualties`, `Province.armyDestroyed`, and `War.addCasualties`; `CountryEliminatedEvent` covers `Game.removeCivilization` and diplomacy cleanup; `VictoryDefeatEvent` reads defeat determination, alive civilization count, and the `GAME_LOST` screen.
- Scripts/rules gain event names `economysettlement`, `financesettlement`, `researchsettlement`, `constructionsettlement`, `armyarrival`, `casualty`, `countryeliminated`, `surrender`, `victorydefeat`; docs and function-table site updated.
- This addendum did not change the version number (still 0.9.6 / versionCode 906) and created no new tag or GitHub Release; old 0.9.6 patched APKs must be re-patched with the new patcher to get native settlement events.

## 0.9.5 — Fabric-style schemaVersion 3 and Gauntlet fixes

- **Mod format upgrade (hard switch to `schemaVersion: 3`)**: shared `sheep-core`/`sheep-api`/loader and Android runtime synchronized to Fabric-style top-level fields (`schemaVersion`, `id`, `version`, `name`, `description`, `authors`, `contributors`, `contact`, `license`, `icon`, `environment`, `entrypoints`, `mixins`, `depends`, `recommends`, `suggests`, `breaks`, `conflicts`, `provides`, `jars`, `custom`); legacy `schema: 2` manifests return an explicit migration error; sheep-specific fields all moved under `custom.sheep` (`loadAfter`/`priority`/`rules`/`scripts`/`scriptSandbox`/`embeddedCode`/`encryptedArchive`/`rainfall`).
- **Platform and dependency model**: removed `game` build filtering in favor of `environment: "*" | "pc" | "android"`; `entrypoints` executes multiple entry classes via `main` + `android`; `depends` supports string/array OR, space/comma AND, `||` OR; `recommends`/`suggests` optional, `breaks`/`conflicts` disable the declaring mod on match, `provides` aliases; virtual `sheeploader` and Android built-in `sheep.api` satisfy dependencies automatically; invalid SemVer ranges only disable the affected mod. The Android resolver continues rejecting active Mixin configs (Mixin with only `environment: "pc"` is inactive and not rejected), rejects nested JARs (prompting to merge with `pack-mod`), and requires code mods to be DEX jars containing `classes*.dex`.
- **Gauntlet fixes synced**: `ModResolver` invalid-range isolation; `MobileLoaderContext.readResource`/`ResourceManager` reject leading `/`; `SheepApi.config`/`ModConfig` reject filename path traversal; script listeners removed from loaded/active after exceptions; example/gauntlet manifests and `MobileRuntimeTest` all migrated to `schemaVersion: 3`, with `custom.sheep` paths synced into `ScriptRuntime`/`RuleEngine`/`SheepMobileRuntime`.
- **Tools and docs**: Android modules and PC shared baseline synchronized to version **0.9.5** (`pom.xml`, `Adapter.VERSION_CODE = 905`, adapter `loaderApi`, examples, docs, packaging scripts, and function-table site); `MOD_FORMAT.md`, `API_STABILITY.md`, `MOBILE.md`, etc. updated with `schemaVersion: 3`, `custom.sheep`, Android permissions/nested JAR notes; `sheep-crypto` manifests and tools updated to the new format; frozen Java API signatures unchanged.

## 0.9.4 — Engineering and encrypted mod support

- **Version sync**: version synchronized to **0.9.4** (`pom.xml`, loader/API/installer constants, `Adapter.VERSION_CODE = 904`, adapter `loaderApi`, examples, current-version docs, packaging scripts, and function-table site); Android shared baseline synced to PC 0.9.4.
- **Encrypted mods (`sheep-crypt-v1`)**: added outer `encryptedArchive` declaration and Android pre-resolution decryption flow; companion standalone project `sheep-crypto` (standalone core `.jar/.dex`, PC/Android decryption mod, encryption tool, reference key server). Archives use ZIP STORE plain archives with independent AES-256-GCM encryption per file; `game/` resources, `patches/`, `lang/`, and `MobileLoaderContext.readResource` load through decrypted entries, and DEX loads in memory via `InMemoryDexClassLoader`. Keys are delivered via server token validation + ECDH/HKDF wrapping of a random DEK, supporting `serverUrl`/`clientToken`/`expectedServerToken`; v1 does not support encrypted Mixin/embeddedCode/android-permissions. Added `OverlayEngine` virtual entry source, `ModResolution.decryptedEntries`, and Android decrypted-load end-to-end tests.
- **Dual key modes for encrypted mods**: `encryptedArchive` adds `keyMode: "offline" | "server"`; offline mode wraps a random DEK with the decryption mod's built-in offline public key (`wrappedKey`/`ephemeralPublicKey`/`keySalt`), needing no network and not binding to a device; server mode remains optional for studios; both modes share the same `ArchiveCrypto` decryption core. `sheep-crypto` adds `keygen` and offline key wrap/unwrap tests.
- **Protection and signing enhancements**: decrypted resources of encrypted mods use in-memory overlay file handles instead of writing plaintext to `.sheep/cache/overlay`; the loader automatically verifies optional `<mod>.sheep.sig` signatures (valid ones record author and public-key fingerprint; tampered ones are disabled with `signature invalid`; unsigned mods still load); added `author` field; all `sheep-crypto` artifacts are R8-obfuscated with debug info stripped (keeping reflection entry points), plus a `loader-api-stub` compile-time interface module, CI, and Maven Wrapper.
- **Engineering and build fixes**: parent `pom.xml` explicitly sets `<proc>none</proc>` for Maven Compiler to avoid clean-build failures of `sheep-api`/Mixin examples when target game classes are absent and Sponge Mixin's annotation processor runs; added JDK 17 recommendation, Maven Wrapper (`./mvnw`, Maven 3.9.11), and GitHub Actions CI (`./mvnw -B clean test`, site `--check`).
- **Release scripts and docs aligned**: added `scripts/make_release_archive.py` (Python standard library only); `scripts/package.sh` generates `sheep-loader-android-<version>.zip`, source zip, and matching `.sha256` automatically after the release guard (`--pc-only` uses separate names), requiring no system `zip` command; updated build and testing docs.
- **Declarative conflicts `conflicts`**: `mod.json` adds optional `conflicts` (`mod id -> SemVer range` object or mod id array); the resolver disables the declaring mod when a conflicting target is enabled and version-matching, propagates dependency failures, and supports mutual exclusion (Android's built-in `sheep.api` also participates using the current API version); disabling the target in config lifts the conflict. Added resolution/mutual-exclusion/config-override tests and format documentation.
- **Test structure strengthened**: pure `sheep-core` tests (`JsonTest`, `SemVerTest`, `LanguagePropertiesTest`, `LoggingTest`, `OverlayEngineTest`, `ModResolverTest`, `SheepFilesTest`) moved to `sheep-core/src/test`; added install/upgrade backup/rollback/uninstall lifecycle and `ModTools` keygen/sign/verify/tamper/local install/scaffold tests; `GameContractTest`/`HookTransformerTest`/`AdapterGeneratorTest` support `SHEEP_TEST_GAME_FIXTURES` or `-Dsheep.test.game.fixtures`, failing instead of silently skipping when explicitly configured invalid.
- **Deterministic site generation**: `generate-api-html.py` reads the version from `Adapter.java` (no longer hardcoded), removes nondeterministic fields such as generation time/current commit ID, and adds `--check` mode verified in CI so the site is reproducible.
- **License ownership clarified**: copyright holder in `LICENSE-CLOSED-SOURCE.md` and the README unified as `sheep_mc` (GitHub `@sheep-mc`), consistent with the CLA.

## 0.8.5 — Data/script tooling and large gameplay API completion

- **Script mod runtime (JavaScript / Nashorn)**: mods can declare `scripts` in `mod.json`; `sheep-api` loads scripts before `LoaderReadyEvent` and binds a `Sheep` facade (all typed events including cancellable before-events, hooks, scheduling, per-mod config, actions, content, UI, world access), isolates errors per script, and excludes `scripts/` from overlay candidates. Added `docs/SCRIPTING.md` and source-only `examples/example-script-mod/`.
- **Overlay/JSON patch preflight hardening**: `OverlayEngine` records diagnostics for invalid patches, missing base files, and failed patch application; `preflight` reports them and load-order conflicts; `doctor` already surfaces conflict counts; `scripts/` is excluded from directory/archive overlay scans.
- **AI hooks**: `AI_Manager.updateAll()` (`AiUpdateEvent`) and 6 per-civ cancellable decision steps (`AiDecisionEvent`: build_invest, recruit_army, recruit_generals, cores_religion, move_units, reorganize_peace).
- **Battle internals**: `BattleManager.addBattle(Battle)` (`BattleCreatedEvent`) and `Battle.updateBattle()` (`BattleUpdateEvent`) with `BattleView` metadata.
- **Peace treaty terms**: cancellable `PeaceTreatyEvent` before `PeaceTreaty.enforceDemands(boolean)` with `PeaceTreatyView` (war key, civ ids, demanded provinces, gold, war reparations, vassalization, government/religion demands, military access, humiliate, return provinces, scores).
- **Event condition/outcome hooks**: `Event.runTriggers(int)` (`EventTriggerEvent` with event id/civ/passed) and cancellable `EventOption.executeOutcome(int)` (`EventOutcomeEvent`).
- **Native menu injection**: ASM-generated `Button` subclass with Java callback registry; `NativeMenu.addButton(...)` for one-off injection and `NativeUi.addButton(ScreenId, ...)` for persistent per-screen injection at safe frame boundaries; callbacks unregistered on removal.
- Core hooks now **67 hooks / 22 target classes** (offline-verified on all three supported builds); `GameContractTest` extended with new gameplay and native-button reflection contracts; added script runtime and native button generation tests.
- No version bump to 0.9/1.0: kept at 0.8.5 while real-game validation continues.

## 0.8.0 — 1.0 hardening (diagnostics and in-game manager)

- **Diagnostic report (`report` / `bugreport`)**: added `java -jar sheep-installer.jar report [--output <zip>]` and GUI "Export report" button; writes a zip with environment, status, doctor, overlay diagnostics, adapter summary, mod inventory, state/config files, and log tails (last 512 KB per log). No game files or signing keys included.
- **Preflight validation (`preflight`)**: dry-run overlay validation; reports mod resolution errors, unresolved overlay targets, and load-order conflicts (multiple mods contributing to the same target). `doctor` now mentions load-order conflicts and points to `preflight`.
- **In-game Mod Manager**: press **F10** (or main-menu toolbar button **Mod Manager**, or `SheepApi.ui().openModManager()`) to open the built-in overlay showing loader/API/adapter info, installed mods (id/name/version/package/loaded state), toggling mods for the next launch (safely writes `sheep-mod/config.json` preserving order and extra keys; `sheep.api` locked enabled), and the latest log tail. The main-menu toolbar always includes a built-in Mod Manager entry.
- **New `SheepApi` helpers**: `SheepApi.sheepHome()`, `Ui.openModManager()`, `Ui.closeModManager()`, `Ui.isModManagerOpen()`; new `ModManagerData` utility (unit tested).
- **Docs**: added the 1.0 manual acceptance checklist `docs/TESTING.md` and this changelog.

## 0.7.1 — Release package cleanup

- Removed example/test mods from the PC release package and installer install set; `sheep-mod/` defaults to only `sheep-api.jar`.
- Release guard rejects any `examples/` directory or example jar in the package.

## 0.7.0 — sheep-api overhaul

- Per-mod config (`SheepApi.config(modId, fileName)`), `ModConfig.save()` failure handling + `trySave()`.
- `Actions` return `ActionResult` with validation, main-thread guard, and failure logging; fixed `cancelAllRecruits` false success.
- `EventBus` supports `Dispatch.MAIN_THREAD`, listener argument cloning, and `Cancellable` before-events.
- 20 new core hooks (55 total / 16 target classes): cancellable war/building/recruit/army-move/province-owner/menu-click/right-click, plus building cancel/destroy, loans, tech/research, province controller, battle start/end, siege status/progress, law adoption, event decision, hover.
- Typed content wrappers (buildings/tech/events/governments/religions/laws/units/armies/scenarios) with by-id/tag lookups; `ProvinceData5`–`10` + population data.
- Diplomacy vassals/overlord/rivals/defensive pacts/guaranteedBy/relations; Civilization tech/loans/war weariness; Economy loans.
- Per-frame world cache for `Civilization.all` / `Province.all` / `Army.all`; tag/name/key/owner lookups.
- UI: `ScreenIds` covers all 165 Steam `MenuManager` view fields; keybindings, main-menu toolbar buttons, Mod Settings hub/pages, confirm/input dialogs; `NativeUi.enqueue` safe mutation queue; typed `NativeButton`/`NativeText`/`NativeSlider`.
- Per-mod resource reading; `Localization` reads game language; `Scheduler.submit/callOnMainThread` and seconds-based tasks; `TextFormat` locale-stable; `FontManager` stream leak fix.
- libGDX compile baseline 1.10.0 (Steam runtime; compatible with 1.13.0 old builds).
- Offline `GameContractTest` against all three supported builds; 16-class / 55-hook transform tests; rewrote `docs/API.md` and `docs/API_COOKBOOK.md`.

## 0.6.1 — Steam game.jar support

- `GameTarget` auto-detects Steam `game.jar` (preferred) or legacy `aoh3.exe`; bundled adapter `aoh3-win32-20261219`.
- Installer records `launchFile`; status/doctor/GUI/CLI/launch scripts support `game.jar`; install/uninstall wrappers auto-detect both layouts.

## 0.6.0 and earlier

- PC/mobile split, `sheep-core` extraction, Mixin 0.15.5, data/asset virtual overlay, JSON patches, language overlay, installer/manager GUI, diagnostics CLI, 0.5.1 API events/actions/content lookup, mobile APK patcher/runtime.
