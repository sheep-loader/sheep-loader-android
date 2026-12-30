[中文](API_STABILITY.md) | [English](API_STABILITY.en.md)

# API Stability and Mod Compatibility Policy (0.9.6 / 1.0)

## 1. API freeze declaration

Starting with **0.9.3**, the public Java mod API of `sheep-loader` is **frozen**:

- documented public classes, methods, events, actions, UI, configuration, resource, and localization interfaces in `sheep.api.*`;
- the mod entrypoint contract of `sheep.loader.api.*` (`ModInitializer`, `LoaderContext`, `ModInfo`, `LoaderInfo`, `SheepLogger`);
- documented conventions for rules (`rules`), the script facade (`Sheep`), data/language overrides, and config directories.

**Rules going forward:**

1. **1.0.0 contains no breaking Java API changes**; interfaces public and documented since 0.9.0 remain compatible, with only backwards-compatible additions allowed.
2. Incompatible public Java API changes may only occur in the next major version (**2.0.0** onward).
3. If an interface must be deprecated, it will first be marked deprecated in documentation/changelog and retained at least until the next major version.
4. The following are **not covered by the API freeze**: internal implementation classes such as `sheep.api.core.SheepApiRuntime` and `ui.impl.*`, reflection on game-internal classes/fields, adapter-internal formats, and platform-private implementations. Mods relying on them (including Mixins injecting directly into game classes) remain affected by game versions, but are no longer filtered by the loader via the `mod.json` `game` field (adapters are only used for hook selection/bytecode adaptation).
5. Android shares the same frozen API contract, but platform capabilities remain governed by the [platform capability matrix](PLATFORMS.en.md); the freeze does not bring PC-only Mixin/script capabilities to mobile.
6. Backwards-compatible additions (without changing existing signatures) may be added to the frozen API; for example, `LoaderContext.hasEmbeddedCode()/runEmbeddedCode(...)` are explicit opt-in additions. Mods using new APIs should set the `depends.sheeploader` lower bound to the version that actually contains that API (such as `>=1.0.0, <2.0.0`), and should not declare compatibility with older loaders lacking the API.

> **0.9.5 format change note**: `mod.json` switched hard from `schema: 2` to Fabric-style `schemaVersion: 3`, without changing frozen Java API signatures. Old schema 2 manifests are explicitly rejected with a migration message and are no longer compatible; see the [mod format](MOD_FORMAT.en.md) for the new fields. Because this is a breaking manifest format change before 1.0, the loader version advanced separately to **0.9.5**.
>
> **0.9.6 extension note**: method-level hooks, native object access, save sidecar data, UI input/map camera, scenario editor, and UFMS reservations are all added as **new APIs** without changing signatures frozen in 0.9.5. Mods using these APIs should raise the `depends.sheep.api` lower bound to `>=0.9.6, <2.0.0` (same for the built-in Android API), while mods using only older APIs can keep `>=0.9.0, <2.0.0`.

## 2. Recommended form: compatible with both 0.9.0 and 1.0+

`mod.json` uses `schemaVersion: 3`. **Do not use `^0.9.x` for `sheep.api` / `sheeploader`**: under SemVer, `^0.9.5` = `>=0.9.5, <0.10.0`, which only covers 0.9.x, and **1.0.0 will be rejected because of the `<0.10.0` upper bound**.

### 2.1 Recommended: declare a range covering 0.9.0–1.x

For new mods using only APIs existing in 0.9.0:

```json
{
  "schemaVersion": 3,
  "id": "example.my_mod",
  "name": "My Mod",
  "version": "1.0.0",
  "environment": "android",
  "entrypoints": {
    "main": ["com.example.MyMod"]
  },
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.api": ">=0.9.0, <2.0.0"
  }
}
```

- Use `>=0.9.0, <2.0.0` for `depends.sheeploader`: **0.9.0 and future 1.x (including 1.0.0) can load it** (0.9.0–0.9.4 use legacy schema 2, so the manifest format itself differs and must match the version).
- Mods using `sheep-api` must declare the same compatible range for `depends["sheep.api"]`; **do not keep `^0.9.x`**. The built-in `sheep.api` on Android automatically satisfies that dependency with its current API version.
- If a mod uses APIs or behavior added/fixed in 0.9.5, raise the lower bound to the actual minimum version, such as `>=0.9.5, <2.0.0`; do not claim false compatibility with 0.9.0.
- Mods that only provide data/language overrides and do not use `sheep-api` may omit the `sheep.api` dependency, but should still declare an explicit `sheeploader` range.
- Android code mods still use `pack-mod` to convert to DEX jars as described in the [Android guide](MOBILE.en.md); declare `environment` by target platform (mobile: `"android"`, both: `"*"`, desktop only: `"pc"`).
- If you explicitly accept compatibility risk with all future versions (including 2.x), you may write `>=0.9.0`; including `<2.0.0` is generally recommended to leave room for future major versions.

### 2.2 Legacy mod migration table

0.9.5 also upgraded the `mod.json` format; legacy schema 2 mods must migrate according to [mod format](MOD_FORMAT.en.md) §8. Common version range comparisons:

| Old form (schema 2) | New form (schemaVersion 3) | Notes |
|---|---|---|
| `"schema": 2` | `"schemaVersion": 3` | Hard switch; old format is rejected with migration guidance |
| `"loaderApi": "^0.9.0"` | `"depends": { "sheeploader": ">=0.9.0, <2.0.0" }` | Pure 0.9.0 baseline API |
| `"loaderApi": "^0.9.3"` | `"depends": { "sheeploader": ">=0.9.3, <2.0.0" }` (or lower bound 0.9.0 if 0.9.3 features are truly unused) | Avoid the `<0.10.0` upper bound |
| `"dependencies": { "sheep.api": "^0.9.3" }` | `"depends": { "sheep.api": ">=0.9.0, <2.0.0" }` | Built-in `sheep.api` satisfies this range in 1.0.0 too |
| `"loaderApi": "*"` | `"depends": { "sheeploader": "*" }` (explicit range recommended) | Declare compatibility boundaries explicitly |
| `"game": ["aoh3-win32-*"]` | `"environment": "pc"` (or `"*"` / `"android"`) | No longer filtered by game build; Mixin/reflection compatibility must be checked by the author |

Validate after changes with `check-mod`:

```bash
java -jar sheep-cli.jar check-mod <mod-dir-or-jar> --game-dir <game-dir>
```

### 2.3 Remaining boundaries to note

- `depends.sheeploader` only controls loader API compatibility; mods that **directly depend on game-internal classes via Mixin/reflection** can no longer restrict game builds in the manifest (`game` field removed) and should check at runtime/in their README, ensuring Mixin targets match the current game version. API freeze does not mean game-internal signatures are frozen.
- If rules/scripts/UI invoke PC-only capabilities unsupported on Android (Mixin, Nashorn scripts, etc.), they remain governed by the platform capability matrix; `environment` only filters PC/Android platforms.
- Version ranges in `depends` / `breaks` / `conflicts` are parsed by Fabric-style SemVer rules (space/comma = AND, `||` = OR, arrays = OR); this policy does not rely on any implicit compatibility special cases—the range an author writes is the range actually checked.
