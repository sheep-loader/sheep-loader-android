[中文](MOD_FORMAT.md) | [English](MOD_FORMAT.en.md)

# Mod Format (0.9.7, schemaVersion 3)

> Since **0.9.5**, `mod.json` uses Fabric-style **`schemaVersion: 3`**. Legacy `schema: 2` (including top-level `loaderApi`, `game`, and `dependencies`) is **no longer compatible**: resolution reports `legacy schema 2 mod.json is no longer supported; migrate to schemaVersion 3` and disables the mod; the loader does not guess or auto-migrate old manifests. See §8 for the migration table.
>
> The `scripts/` directory is for JavaScript script mods (see [scripting](SCRIPTING.en.md)), and `rules/` can hold declarative JSON rules (see [declarative rules](RULES.en.md)); like `lib/`, `patches/`, and `lang/`, they never participate in overlay overrides.

## 1. Package forms

Among direct children of `sheep-mod/`, the following two forms are recognized as mods:

1. **Directory mod**: `sheep-mod/<folder>/mod.json`, with resources placed at any relative path in the same directory following the game root structure (such as `game/`, `gfx/`, `ui/`, `audio/`, `map/`, `settings/`, `saves/`, `statistics/`, `jre/`, or root file `selectedProvinces.txt`); `patches/` and `lang/` are reserved patch/language entry points (see [patch format](PATCH_FORMAT.en.md), [language format](LANGUAGE_FORMAT.en.md)); code goes in `lib/*.jar`, and nested JARs at other relative paths are declared via `jars`.
2. **JAR mod**: `sheep-mod/<name>.jar`, with `mod.json` at the root; resources are root entries following the game root structure; `patches/`, `lang/`, code classes, and Mixin configs also live at the JAR root. `META-INF/`, `lib/`, and `*.class` are never override content.
3. Only **folders** (containing `mod.json`) and **JAR packages** whose filenames end with `.jar` are recognized; files with extra suffixes such as `xxx.jar.xxx`, `xxx.jar.bak`, `xxx.jar.disabled`, `xxx.jar.old` are not recognized as mods (even if they contain `mod.json`). Dot-prefixed directories/files (including `.sheep/`) are ignored; `config.json` is not a mod.
4. Plain directories without `mod.json` are ignored; `.jar` files without `mod.json` log a warning and are ignored.
5. `.zip` resource packs are not supported in 0.9.5 (use the `jars` field for nested JARs, see §3).
6. The installer automatically places `sheep-mod/sheep-api.jar` (id `sheep.api`); it is an ordinary mod and can be disabled or replaced.

## 2. `mod.json`

```json
{
  "schemaVersion": 3,
  "id": "example.my_mod",
  "version": "1.0.0",
  "name": "My Mod",
  "description": "Example Fabric-style metadata",
  "authors": ["Example Author"],
  "contributors": [],
  "contact": { "homepage": "https://example.com" },
  "license": "MIT",
  "icon": "assets/icon.png",
  "environment": "pc",
  "entrypoints": {
    "main": ["com.example.MyMod"],
    "pc": ["com.example.MyPcEntrypoint"]
  },
  "mixins": [
    { "config": "example.my_mod.mixins.json", "environment": "pc" }
  ],
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.api": ">=0.9.0, <2.0.0"
  },
  "recommends": {},
  "suggests": {},
  "breaks": {},
  "conflicts": {
    "other.mod": ">=1.0.0"
  },
  "provides": ["example.alias"],
  "jars": [],
  "custom": {
    "sheep": {
      "loadAfter": ["other.mod"],
      "priority": 0,
      "rules": ["rules/main.json"],
      "scripts": ["scripts/main.js"],
      "scriptSandbox": false
    }
  }
}
```

| Top-level field | Required | Description |
|---|---|---|
| `$schema` | No | Optional editor schema hint field; ignored by the loader. |
| `schemaVersion` | Yes | Must be integer `3`; legacy `schema: 2`, `schemaVersion: 99`, non-integers, or strings are rejected. |
| `id` | Yes | `[a-z0-9][a-z0-9_.-]{1,63}`, must not contain `..`, globally unique; id `sheeploader` is reserved (virtual loader mod). Dots are valid and recommended separators (e.g., `sheep.api`, `sheep.crypto`). |
| `version` | Yes | Semantic version (e.g., `1.2.3`, `1.0.0-beta`). |
| `name` | No | Display name, defaults to `id`. |
| `description` | No | Description text. |
| `authors` | No | Array of strings or `{ "name": "...", "contact": {...} }` objects; display `author` is joined from author names; anti-impersonation relies on the signing public-key fingerprint. |
| `contributors` | No | Same format as `authors`. |
| `contact` | No | String-to-string map (e.g., `homepage`, `sources`, `issues`). |
| `license` | No | String or array of strings. |
| `icon` | No | Relative path string, or `{ "64": "assets/icon.png", ... }` (positive integer sizes to relative paths). |
| `environment` | No | Platform filter: `"*"` (default, loads on both PC and Android), `"pc"`, or `"android"`. Filters only by platform, no longer by game build. |
| `entrypoints` | No | Map from keys to entrypoint definitions. Values may be a single class name string, or an array of strings/`{ "value": "class", "adapter": "default" }` objects; currently only `adapter: "default"` is supported. At runtime all entrypoint classes execute in order of `main`, then the current platform key (`pc` or `android`); each class must implement `sheep.loader.api.ModInitializer` with a no-arg constructor. |
| `mixins` | No | String, string array, or `{ "config": "file.json", "environment": "*|pc|android" }` object array; Mixin configs must be at the code package root. String shorthand equals `environment: "*"`. PC registers only configs matching the environment (`pc` or `*`); Android rejects the mod when an active Mixin config is present. |
| `depends` | No | Required dependencies: `{ "mod.id": "version range" }`; values may also be arrays of ranges (OR). See §4. |
| `recommends` / `suggests` | No | Optional dependencies, same syntax as `depends`; only affect ordering and logs (`recommends` version mismatch logs a warning, `suggests` logs info); missing targets or version mismatches **never** disable the declaring mod. |
| `breaks` / `conflicts` | No | Declarative mutual exclusion: `{ "mod.id": "version range" }` or `{ "mod.id": ["range1", "range2"] }`. When the target is enabled and its version matches, the **declaring mod** is disabled (`breaks` checked before `conflicts`, same rules); see §4. |
| `provides` | No | Alias id array (e.g., `["example.alias"]`); other mods may reference aliases in dependency/conflict fields. |
| `jars` | No | Nested JAR array: `{ "file": "relative/path.jar" }`. PC directory mods load by relative path; PC JAR mods are extracted to `sheep-mod/.sheep/cache/nested/<modId>/` then added to class loading. Android explicitly rejects nested JARs (merge with `pack-mod`). See §3. |
| `custom` | No | Third-party/loader custom metadata object; sheep-specific fields all live under `custom.sheep`, see §2.1. |

- Unknown top-level fields are logged as warnings and ignored (for forward compatibility); invalid types, invalid ids, invalid paths, or invalid version ranges in known fields such as `entrypoints`/`depends` reject **that mod package** without breaking resolution of other mods.
- Presence of `entrypoints`, `mixins`, directory-mod `lib/*.jar`, or `jars` classifies the mod as a "code mod" subject to validation; pure data jars/directories do not enter the system classloader.
- A JAR with only Mixins and no entrypoint class is also a valid mod (pure Mixin mod).
- Mods using Mixin or direct reflection on game-internal classes can no longer restrict game builds via the `game` field; check supported builds in your README/runtime. Game adapters (`aoh3-win32-*` / `aoh3-android-*`) are only used for hook selection and bytecode adaptation, not mod filtering.

### 2.1 `custom.sheep` fields

```json
"custom": {
  "sheep": {
    "loadAfter": ["other.mod"],
    "priority": 0,
    "rules": ["rules/main.json"],
    "scripts": ["scripts/main.js"],
    "scriptSandbox": true,
    "embeddedCode": {
      "jar": "lib/helper.jar",
      "dex": "lib/helper.dex",
      "entry": "com.example.Helper",
      "method": "main"
    },
    "encryptedArchive": {
      "archive": "sheep.cipher/payload.zip",
      "format": "sheep-crypt-v1",
      "keyMode": "offline",
      "keyId": "offline-v1",
      "wrappedKey": "<base64>",
      "ephemeralPublicKey": "<base64>",
      "keySalt": "<base64>"
    },
    "rainfall": false
  }
}
```

| `custom.sheep` field | Type | Description |
|---|---|---|
| `loadAfter` | String array | Only affects load order, placing this mod after those mods; ignored if the target is absent or disabled. |
| `priority` | Integer | Default `0`; **smaller loads earlier**; Kahn sort tie-breaker (first `priority`, then id). Non-numeric values are rejected. |
| `rules` | String or array | Declarative JSON rule files relative to the mod root, rejecting absolute paths and `..`; loaded by `sheep-api`'s `RuleEngine` (see [declarative rules](RULES.en.md)). |
| `scripts` | String or array | JavaScript script files relative to the mod root; loaded by `sheep-api`'s Nashorn runtime (PC only; Android skips and logs; see [scripting](SCRIPTING.en.md)). A script whose listener throws is disabled and removed. |
| `scriptSandbox` | Boolean | When `true`, enables the Nashorn ClassFilter allow-list sandbox for scripts. |
| `embeddedCode` | Object | Explicitly declared on-demand embedded code (PC `.jar` / Android `.dex`), never auto-executed; see §5. |
| `encryptedArchive` | Object | Declares the entire mod uses a `sheep-crypt-v1` encrypted archive, requiring the `sheep.crypto` mod; Android uses `sheep-crypto-android.jar`, see §6. |
| `rainfall` | Boolean/truthy | 8218 easter egg flag (only effective when the mod `name` is `8218`). |

Unrecognized extra keys in `custom` and `custom.sheep` are preserved as-is for tools and do not participate in loading logic.

### Version range syntax

- `*` (or `x`): any version; `1.2.3` / `=1.2.3`: exact version.
- `>=1.0.0`, `>1.0`, `<=2.0.0`, `<2.0.0`; **spaces or commas** mean AND (e.g., `>=1.0.0 <2.0.0`, `>=1.0.0, <2.0.0`).
- `||` means OR (e.g., `1.2.x || >=2.0.0`); when `depends`/`breaks`/`conflicts` values are arrays, array elements are also OR.
- `^0.9.5`: `>=0.9.5` and `<0.10.0`; `^1.2.3`: `>=1.2.3` and `<2.0.0`; `^0.0.3`: `>=0.0.3` and `<0.0.4`.
- `~1.2.3`: `>=1.2.3` and `<1.3.0`; `~1.2` is likewise `>=1.2.0` and `<1.3.0`.
- Wildcards: `1.2.x` = `>=1.2.0 <1.3.0`; `1.x` = `>=1.0.0 <2.0.0`.
- Prerelease suffixes compare per SemVer, `1.0.0-beta < 1.0.0`.
- **API freeze compatibility**: `^0.9.x` only covers 0.9.x and cannot be used for 1.0.0; to support both 0.9.0+ and 1.0+, write `>=0.9.0, <2.0.0` (same for `depends.sheeploader` and `depends["sheep.api"]`), see [API stability](API_STABILITY.en.md).

## 3. Nested JARs (`jars`)

Fabric-style `jars` adds extra JARs to the code classpath:

```json
"jars": [
  { "file": "lib/extra.jar" },
  { "file": "embedded/helper.jar" }
]
```

- **PC directory mod**: `file` is a path relative to the mod root, must be inside the mod directory and end with `.jar`; the JAR is added to the system classloader. Directory mod `lib/*.jar` files are still auto-discovered; `jars` explicitly declares other paths (and may also declare `lib/*.jar`).
- **PC JAR mod**: `file` is an entry path at the outer JAR root; the loader extracts it to `sheep-mod/.sheep/cache/nested/<modId>/<sha16>-<name>.jar` and adds it to the classloader (identical content reuses the cache).
- Classes inside nested JARs participate alongside the main code package in entrypoint existence, Mixin config, duplicate class conflict, and forbidden `sheep/loader/**` and `sheep/api/**` packaging checks.
- **Android**: nested JARs are not supported; the resolver reports `nested jars are not supported on Android (ART requires DEX); merge them with pack-mod` and disables the mod. Merge into a single DEX JAR with `pack-mod` first.
- **Encrypted archive mods**: v1 does not support nested JARs (`encrypted mods do not support nested jars (sheep-crypt-v1)`).

## 4. Dependency, alias, and conflict semantics

### 4.1 Required and optional dependencies

- Targets in `depends` must exist, not be disabled, and satisfy at least one range (all AND clauses inside a string satisfied, or any range in an array satisfied); otherwise the mod is disabled with the reason recorded in logs/`ModResolution.errors`; other mods depending on a disabled mod are disabled recursively.
- Virtual mods: `sheeploader` always exists with the current loader API version (`Adapter.API_VERSION`, currently `0.9.7`). On PC, `sheep.api` comes from the real `sheep-api.jar`; **on Android**, the built-in API automatically satisfies the `sheep.api` dependency (same version `Adapter.API_VERSION`), with no need to install `sheep-api.jar`.
- `provides` exposes the mod under multiple alias ids; references to aliases in dependencies, `recommends`, `suggests`, `breaks`, and `conflicts` resolve to the provider and its version.
- `recommends`/`suggests` only affect load order when the target exists (provider before declaring mod) and log version mismatches; they never disable the declaring mod.
- Invalid version ranges are rejected during manifest parsing, attributed to that mod package and disabling that mod, without making resolution throw.

### 4.2 `breaks` / `conflicts`

```json
"conflicts": {
  "other.mod": ">=1.0.0",
  "legacy.mod": "*"
},
"breaks": {
  "alias.mod": ["<1.0.0", ">=2.0.0"]
}
```

- Only triggered when the target mod is **enabled** and its version matches a range; ignored if the target is absent, disabled by `config.json`/safe mode, platform-mismatched, or out of range.
- On trigger, the **declaring mod** is disabled and the reason is written to logs/`ModResolution.errors` (e.g., `conflicts with 'other.mod' version 1.2.0 (declared >=1.0.0)` or `breaks with ...`); mods depending on the disabled mod propagate as missing/disabled dependencies.
- Checks use "snapshot first, then disable uniformly"; if both sides declare conflict with each other, both are disabled regardless of iteration order.
- To keep the declaring mod, disable the conflicting target in `config.json`'s `disabled`.
- "Conflict" here means declarative mod-vs-mod mutual exclusion, not load-order conflict where multiple mods override the same game file (handled by `preflight`/override order).

## 5. Embedded code (explicit declaration, on-demand execution)

A mod may carry a `.jar` (PC) or `.dex` (Android) as embedded code, but it **must be explicitly declared in `custom.sheep.embeddedCode`**; otherwise the loader neither recognizes nor executes it:

```json
"custom": {
  "sheep": {
    "embeddedCode": {
      "jar": "lib/helper.jar",
      "dex": "lib/helper.dex",
      "entry": "com.example.Helper",
      "method": "main"
    }
  }
}
```

- `jar`: relative path for PC, must be `.jar`; `dex`: relative path for Android, must be `.dex`; both may be provided for cross-platform support. Directory mods resolve from the mod root; JAR mods resolve from outer JAR root entries.
- `entry`: fully qualified class name; required for Android `.dex`; optional on PC, where the embedded JAR's `Main-Class` is used.
- `method`: static method name, defaults to `main`; supports `public static <any return type> method(String[] args)` or `public static <any return type> method()`, and the return value is returned to the caller.
- The loader validates declarations, paths, platform, and file headers only during resolution and **never executes automatically**; mods call `ctx.runEmbeddedCode(args...)` when needed in entrypoint code (`ctx.hasEmbeddedCode()` checks availability first).
- Calling the API without declaring `embeddedCode` throws; declaring only `dex` on PC or only `jar` on Android errors at resolution. A directory mod's `lib/*.jar` declared as `embeddedCode.jar` is not auto-added to the system classpath and only loads on demand through the API.
- **Security note**: embedded code is arbitrary code execution with the current process's privileges; only run trusted mods. The loader never executes it automatically and does not sandbox its behavior.

### Android permission declaration (`android-permissions.json`)

Android mods that declare `embeddedCode.dex` may place an extra `android-permissions.json` in the mod root (directory mod root or JAR mod root entry) to declare Android permissions the loader should request from the system:

```json
{
  "permissions": [
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE"
  ]
}
```

- Permission names must be `android.permission.<UPPERCASE_NAME>`; only mods declaring `embeddedCode.dex` may use it. If `embeddedCode.dex` is not declared, the JSON is invalid, or a permission name is invalid, the mod is disabled at resolution; `android-permissions.json` is mod metadata and never becomes overlay content.
- At startup, the loader aggregates declarations from all enabled mods and checks the patched APK's `AndroidManifest.xml`: permissions declared in the manifest but not yet granted are requested through the game Activity (dangerous permissions such as `CAMERA`, `RECORD_AUDIO` show system prompts); `INTERNET` and `ACCESS_NETWORK_STATE` are install-time normal permissions that only need manifest declaration. Permissions not declared in the patched APK manifest log a warning and are skipped.
- The patcher adds `INTERNET` and `ACCESS_NETWORK_STATE` (plus storage permissions) to the manifest by default; for other mod permissions, re-patch with `sheep-mobile-patcher patch <apk> --permission android.permission.CAMERA` and declare them in the file so the loader can request them (see [Android guide](MOBILE.en.md)).
- Permissions are app process-level capabilities, not isolated per mod and cannot be revoked separately at runtime; declare only what is truly needed and run only trusted mods. Declaring permissions does not make the loader auto-execute embedded code.

## 6. Encrypted mods (`custom.sheep.encryptedArchive` / `sheep-crypt-v1`)

The `sheep-encrypt` tool can package an entire mod (code, `game/` resources, `patches/`, `lang/`, `ctx.readResource` resources, etc.) into an encrypted archive, leaving only a plaintext `mod.json` and `sheep.cipher/payload.zip` outside:

```json
{
  "schemaVersion": 3,
  "id": "my.encrypted.mod",
  "version": "1.0.0",
  "environment": "*",
  "entrypoints": { "main": ["com.example.MyMod"] },
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.crypto": ">=0.1.0"
  },
  "custom": {
    "sheep": {
      "encryptedArchive": {
        "archive": "sheep.cipher/payload.zip",
        "format": "sheep-crypt-v1",
        "keyMode": "server",
        "keyId": "<random keyId>",
        "serverUrl": "https://keys.example.com",
        "clientToken": "<client verification token>",
        "expectedServerToken": "<expected server auth token>"
      }
    }
  }
}
```

- `keyMode` is `"offline"` (uses the decryption mod's built-in offline private key to unwrap `wrappedKey`, no network) or `"server"` (fetches keys from `serverUrl`, optionally enabled by studios); offline mode uses `wrappedKey` / `ephemeralPublicKey` / `keySalt` fields, and both modes share the same `ArchiveCrypto` per-file decryption core.
- Archives are **ZIP STORE plain archives** (no ZIP built-in encryption); each file is independently AES-256-GCM encrypted, ZIP entry names are opaque ids, and real paths exist only in the encrypted manifest.
- At resolution time the Android loader first loads the installed `sheep.crypto` decryption mod (`sheep-crypto-android.jar` installed in `sheep-mod/`; the patched APK needs `INTERNET` permission), requests the key server to verify the token, unwraps each archive's random DEK, and decrypts file by file; decrypted entries are then used for:
  - DEX code validation and loading decrypted `classes*.dex` via `InMemoryDexClassLoader` (may also contain PC `.class` files for cross-platform encrypted jars; Android ignores `.class`);
  - `OverlayEngine`: override files, JSON patches, and language merging behave like ordinary mods;
  - `MobileLoaderContext.readResource()`: reading the mod's encrypted resources.
- The outer jar contains no plaintext code or resources; decrypted content is not written back to the mod package. The key server returns `serverToken`, nonce, expiration time, and a DEK wrapped with the client's ephemeral ECDH public key; on token/archive hash/ciphertext verification failure the mod is disabled with an error, without affecting other valid mods.
- **Limitations**: v1 does not support encrypted Mixin mods, encrypted nested JARs, encrypted `embeddedCode`, or `android-permissions.json` inside encrypted archives (tools/resolver give explicit errors); startup requires access to the key server (HTTP requests run on a background thread but wait synchronously, default timeout 15 seconds), so encrypted mods fail to load offline.
- **Security note**: the request token is stored in the outer `mod.json` and can be extracted; the server can only verify requests holding the token, not prove the client binary is unmodified. This raises the bar for direct copying/reading of resources, but in-memory decryption can still be debugged/dumped; production servers should use HTTPS.
- Decrypted resources of encrypted mods exist only in in-memory overlay handles and are never written as plaintext into `.sheep/cache/overlay`.

## 7. Optional signature verification (`<mod>.sheep.sig`)

Detached RSA/SHA-256 signatures generated with `sheep-cli sign-mod <jar|dir> --key <private.key>` are verified automatically during loading:

- Valid signature: the log shows `Mod signature OK [id] author=... key=<public key fingerprint>`, and `ModResolution.signatureFor(id)` returns the result;
- Signature exists but files were tampered with/manifest hash mismatches: the mod is disabled and `signature invalid: ...` is logged;
- Ordinary unsigned mods still load normally, marked as unsigned (`unsigned`), so third-party development is unaffected; `authors` is for display, and anti-impersonation should rely on public-key fingerprints/trusted author configuration.

## 8. Migrating from schema 2

0.9.5 hard-switched to `schemaVersion: 3`; the old format gets a clear migration error. Item-by-item comparison:

| Old `schema: 2` field | New `schemaVersion: 3` form |
|---|---|
| `"schema": 2` | `"schemaVersion": 3` (required) |
| `"loaderApi": ">=0.9.0, <2.0.0"` | Merged into `"depends": { "sheeploader": ">=0.9.0, <2.0.0" }` |
| `"dependencies": { "mod.id": ">=1.0.0" }` | Merged into `"depends"` (`depends` values may be a string or an array of strings) |
| `"game": ["aoh3-win32-*"]` | Use `"environment": "pc"` (or `"*"` / `"android"`); build restrictions removed, loader no longer filters by game build |
| `"author": "Name"` | `"authors": ["Name"]` (or `{ "name": "Name", "contact": {...} }`) |
| `"loadAfter": [...]`, `"priority": 0` | Moved into `"custom": { "sheep": { "loadAfter": [...], "priority": 0 } }` |
| `"rules": [...]`, `"scripts": [...]`, `"scriptSandbox": true` | Moved into `"custom": { "sheep": { "rules": [...], "scripts": [...], "scriptSandbox": true } }` |
| `"embeddedCode": {...}` | Moved into `"custom": { "sheep": { "embeddedCode": {...} } }` |
| `"encryptedArchive": {...}` | Moved into `"custom": { "sheep": { "encryptedArchive": {...} } }` |
| `"rainfall": true` | Moved into `"custom": { "sheep": { "rainfall": true } }` |
| `"entrypoints": { "main": "com.example.MyMod" }` | `"entrypoints": { "main": ["com.example.MyMod"] }` (or an object array `{ "value": "...", "adapter": "default" }`; single-string shorthand is still parsed by 0.9.5, but an array is recommended) |
| `"mixins": ["mod.mixins.json"]` | `"mixins": [{ "config": "mod.mixins.json", "environment": "pc" }]` (explicit `pc` is recommended for PC-only mixins; otherwise strings/`*` count as active on Android and are rejected) |
| `"conflicts": ["other.mod"]` (old array shorthand) | `"conflicts": { "other.mod": "*" }` (`breaks`/`conflicts` accept only object maps) |
| `"recommends"` / `"suggests"` / `"breaks"` / `"provides"` | New top-level fields, see §2/§4 |
| `"jars"` (absent in old format) | `"jars": [{ "file": "lib/extra.jar" }]` (PC; Android needs `pack-mod` merging) |

Validate migrated mods with `check-mod`:

```bash
java -jar sheep-cli.jar check-mod <mod-dir-or-jar> --game-dir <game-dir>
```

## 9. Resolution, dependencies, and ordering

1. Scan direct children of `sheep-mod/` and parse `mod.json` (`schemaVersion` must be 3; legacy schema 2 reports a migration error); invalid manifests only affect their own package.
2. Remove mods listed in `config.json` `disabled` or whose `environment` does not match the current platform (platform skips log info, not errors).
3. On PC, prepare nested JARs (directory relative paths / JAR extraction, auto-discovery of `lib/*.jar`); on Android, `jars` reports an error and disables the mod.
4. Check required dependencies (including virtual `sheeploader`, Android built-in `sheep.api`, and `provides` aliases); missing/disabled/version-mismatched/invalid ranges disable the mod and propagate recursively. `recommends`/`suggests` only log and add ordering edges when the target exists.
5. `breaks`/`conflicts` snapshot check: on a match, disable the declaring mod uniformly and re-resolve dependencies.
6. Decrypt encrypted archives (requires `sheep.crypto`), optional signature verification.
7. Build the ordering graph: dependency edges (dependent → dependency), `recommends`/`suggests` (provider → declaring mod), `custom.sheep.loadAfter` (target → declaring mod), `config.order` (earlier → later); Kahn topological sort with `(priority, id)` min-heap tie-breaking.
8. Disable all mods on cycles and blocked by cycles, then re-check dependencies.
9. Code/capability validation:
   - PC: entrypoint classes exist (`main` + `pc`); Mixin config resources exist at the code jar root (active environments `pc`/`*` only); bundling `sheep/loader/**` or (except `sheep.api`) `sheep/api/**` is forbidden; duplicate classes within a mod or conflicting with earlier-loaded mods → disable the mod and re-sort;
   - Android: entrypoint classes use `main` + `android`; code JARs must contain `classes*.dex`, and `.class` (JVM bytecode) prompts conversion with `sheep mobile pack-mod` and is disabled; active Mixin configs (`environment` `android` or `*`) report `Mixin configs are not supported on Android (ART)` and disable the mod; Mixin with only `environment: "pc"` is inactive on Android and does not trigger rejection;
   - `embeddedCode` platform files exist with valid headers; Android permission declarations are valid and only used by mods declaring `embeddedCode.dex`;
   - Encrypted mods do not support Mixin/nested JARs/embeddedCode/android-permissions.
10. Final `ordered` sequence runs low to high; later entries have higher priority; overlay files, patches, Mixin registration, and entrypoint initialization all follow this order.

Resolution failures never block other valid mods; errors are written to `latest.log` (`Mod '<id>' disabled: <reason>`), and `check-mod` / `doctor` list problems.

## 10. Unified class loading and Mixin

- At startup the loader Agent appends every surviving code mod's jars (including nested JARs) to the **system classloader** (`Instrumentation.appendToSystemClassLoaderSearch`), no longer using isolated child classloaders.
- Game classes, `sheep-api` classes, mod classes, and Mixin classes are all visible in the same classloader; methods merged into game classes by Mixins can directly reference the mod's own helper classes.
- `sponge-mixin-0.15.5.jar` and `asm*-9.6.jar` in `.sheep/lib/` are appended first by the Agent at startup; the loader jar itself contains no Mixin/ASM classes.
- Startup order: resolve/validate mods → append mod JARs → `MixinBootstrap.init()` → register all active Mixin configs → advance INIT/DEFAULT → register composite Transformer → **register all enabled mods and their `LoaderContext` first, then execute each `ModInitializer.onLoad` in load order** (so when `sheep.api` initializes to load rules/scripts it sees all later mods) → build overlay.
- A mod may declare multiple entrypoint classes; they execute in order of `main`, then platform key (such as `pc`). If an entrypoint class or its `onLoad` throws: log `Mod initializer failed: ...`, remove that mod and its dependents from this enabled set, and continue with other mods.
- Mixin config example:

```json
{
  "required": true,
  "minVersion": "0.8",
  "package": "com.example.mixin",
  "compatibilityLevel": "JAVA_8",
  "mixins": ["MyGameMixin"],
  "injectors": { "defaultRequire": 1 }
}
```

- Class loading order: loader core hooks (filesystem wrapping, lifecycle, Steam compatibility) run first, then Mixins transform the same bytecode.
- Initialization/transformation failure policy:
  - Mixin subsystem startup failure or Mixin transformation exception: log error and abort modded startup (avoid partial Mixin application);
  - Missing Mixin config reference, missing entrypoint class, duplicate classes, dependency issues, invalid manifests: disable the affected mod at resolution; other mods continue;
  - `ModInitializer` exception: log error and isolate that mod and its dependents (see above).
- `onLoad(LoaderContext)` is called on the main thread before the game window is created; do not access runtime game state at that time.

### Android runtime notes

- ART does not support runtime Mixin/ASM bytecode transformation, so Android does not start the Mixin subsystem; code mods with active Mixin configs are rejected at resolution.
- Startup order: resolution (`ModResolver.resolveAndroid`) → install overlay filesystem wrapper → initialize built-in `sheep.api` first (so rules/scripts/event bus see all mods) → load code mod `main` and `android` entrypoint classes in load order via `InMemoryDexClassLoader` and call `onLoad`. A single code mod initialization failure logs `Failed to load code mod ...` and is skipped without affecting other mods or the game.
- Platform filtering uses `environment: "android"` or `"*"`; mods with `environment: "pc"` are not loaded on mobile and are not logged as errors.

## 11. `config.json`

Path: `sheep-mod/config.json`, optional. Invalid files log an error and fall back to an empty default config.

```json
{
  "disabled": ["example.bad_mod"],
  "order": ["sheep.api", "example.data", "example.hello"]
}
```

## 12. Log keywords

| Log/error | Meaning |
|---|---|
| `legacy schema 2 mod.json is no longer supported; migrate to schemaVersion 3` | Legacy manifest rejected (wrapped in `invalid mod package`). |
| `Mod '<id>' disabled: ...` | Mod disabled due to resolution/dependency/conflict/code validation error. |
| `Mod skipped on this platform: ...` | `environment` does not match the current platform. |
| `Mod disabled by config: ...` | Disabled by `config.json` `disabled` or an environment variable. |
| `Registered Mixin config ... from ...` | Active Mixin config of a registered mod. |
| `Mixin subsystem ready` | Mixin service and Transformer available. |
| `Mod initializer finished: ...` | Entrypoint initialization completed. |
| `Mod initializer failed: ...` | Entrypoint initialization failed; that mod and its dependents removed for this run. |
| `Mod disabled: dependency '...' failed to initialize` | Cascade disable due to dependency initialization failure. |
| `Mod signature OK [id] ...` / `Mod unsigned [id] ...` | Optional signature verification result. |
| `Decrypted encrypted archive for mod ...` | Encrypted archive decrypted by `sheep.crypto`. |
| `mixin config '...' was not found` | Declared Mixin config not at the code jar root. |
| `must not bundle sheep-api classes` | A mod other than `sheep.api` bundles `sheep/api/**`. |
| `duplicate class ...` | Class name conflict between code mods (earlier loader wins). |
| `entrypoint class ... was not found` | Entrypoint class missing. |
| `Mixin configs are not supported on Android (ART); remove "mixins" from mod.json` | Android encountered an active Mixin config. |
| `contains JVM bytecode ... build an Android DEX mod with 'sheep mobile pack-mod'` | Android code package is not a DEX jar. |
| `Failed to load code mod ...` | A single Android code mod failed to initialize (isolated). |
| `nested jars are not supported on Android (ART requires DEX); merge them with pack-mod` | Android encountered a `jars` declaration. |
| `cycle` | Circular dependency or blocked by one. |
