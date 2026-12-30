[中文](PLATFORMS.md) | [English](PLATFORMS.en.md)

# Platform Capability Matrix (PC vs Android)

This table helps avoid writing mods from PC-only documentation that cannot run on mobile. The "Platform Capability Matrix" in the function-table page `site/sheep-api/index.html` stays synchronized with it.

| Capability / feature | PC | Android | Notes |
|---|---|---|---|
| Mod format (`schemaVersion: 3`) | ✅ | ✅ | Fabric-style top-level fields and `custom.sheep`; legacy `schema: 2` is rejected outright |
| Platform filtering (`environment`) | ✅ | ✅ | `"*"` / `"pc"` / `"android"`; no longer filtered by game build (adapters only select hooks) |
| Data mods / JSON patches / language overrides | ✅ | ✅ | Shared `sheep-core` overlay and language merge pipeline |
| Declarative JSON rules (`custom.sheep.rules`) | ✅ | ✅ | On mobile only events wired to hooks fire; `cancel` works for some events only |
| Java API code mods | ✅ | ✅ | Android requires `pack-mod` to convert to a DEX jar; supports `entrypoints.main` + platform keys (`pc`/`android`) |
| Nested JARs (`jars`) | ✅ | ❌ | PC directory mods use relative paths; JAR mods are extracted to `.sheep/cache/nested/<modId>`; Android rejects nested JARs—merge with `pack-mod` |
| Script mods (`custom.sheep.scripts` / `scriptSandbox`) | ✅ | ❌ | PC JVM Nashorn only; mobile logs an error and skips |
| Mixin / ASM arbitrary bytecode injection | ✅ | ❌ | PC Agent + Mixin; ART does not support runtime class transformation |
| ASM native button injection (`NativeUi.addButton`) | ✅ | ❌ | Mobile can use the shared Scene2D `Ui` API |
| Scene2D custom UI (overlay / screen / settings pages) | ✅ | ✅ | Shared API; mobile rendering and input validated in long on-device sessions |
| Native UI bridge / Mod Manager panel | ✅ | ✅ | Shared API; mobile native view/menu mapping validated in long on-device sessions |
| Cancellable events `.cancel()` | ✅ | ⚠️ | Mobile `MobileHooks` does not yet fully wire cancellable wrappers |
| Core hook coverage | ✅ 67 hooks / 22 classes | ⚠️ Fixed 33 DEX wrapper points | New hooks require re-patching the APK / updating the runtime DEX |
| Generic method hooks (`MethodHooks`) | ✅ ASM wrappers at startup | ✅ smali wrappers via `--hook` / `--hook-file` / index at patch time | Both sides share the `MethodHooks` runtime and `MethodHookBridge` dispatch; 30 built-in native settlement entries generate wrappers automatically (optional on Android; old patched APKs must be re-patched) |
| Native object access / save sidecar / UI input interception / map camera / editor / UFMS reservation | ✅ | ✅ | Shared `sheep-api` source; `MapView` degrades safely on old 2024 builds lacking `MapCamera` |
| APK indexing and version diff (`index-apk` / `diff-index`) | — | ✅ | Exports class/method/field and hook capabilities; detects signature drift after game updates |
| PairIP neutralization (legitimate copies + `--i-own-the-game` only) | — | ✅ | Disables AoH3's PairIP integrity / licence / native-VM gates and cleans manifest gates while keeping the string-vault shell; `pairip` runs it standalone and `patch` applies it automatically; you must own a legitimate copy |
| Overlay data hot reload `reloadData()` | ✅ | ✅ | Available on mobile; DEX classes cannot be hot-reloaded |
| Script hot reload `reloadScripts()` | ✅ | ❌ | Requires Nashorn |
| Rule hot reload `reloadRules()` | ✅ | ✅ | Shared `RuleEngine` |
| Built-in self-test `runSelfTest()` | ✅ | ✅ | Shared `SelfTest`; validated in long on-device sessions |
| Built-in `sheep.api` dependency | ✅ | ✅ | Android auto-satisfies `depends.sheep.api` (virtual built-in API); PC uses the real `sheep-api.jar` |
| PC / Android on-device acceptance | ✅ Validated on device | ✅ Validated on device | Author and several invited testers found no issues in long on-device sessions (recorded 2026-12-28) |

> Android patching tools and runtime live in the same repository, `sheep-loader-android`; the PC release package contains only the desktop loader. PairIP neutralization is only for players who purchased a legitimate copy of *Age of History 3* to run mods on their own lawful copy; it must not be used for pirated copies, paid-content cracking, licence evasion, or redistribution of modified APKs. See the [Android guide](MOBILE.en.md) for details.
