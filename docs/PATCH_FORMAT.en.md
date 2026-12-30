[中文](PATCH_FORMAT.md) | [English](PATCH_FORMAT.en.md)

# Data Override and Patch Format (0.5.1)

## 1. Full-file overrides

Place any file in the mod package following the game root directory structure (both top-level directories and root files are supported):

```text
game/Governments.json
gfx/flags/custom.png
ui/.../something.png
audio/...
map/...
settings/Settings.txt
saves/...
statistics/...
modsExamples/...
selectedProvinces.txt
steam_appid.txt
jre/...
aoh3.exe
```

- Since 0.5.1, except for `sheep-mod/**` and `.sheep/**` reserved by the loader itself, **all relative file paths** under the game directory can be override targets (including `settings/`, `saves/`, `statistics/`, `mods/`, `modsExamples/`, `jre/`, `aoh3.exe`, and root files such as `selectedProvinces.txt`).
- Forbidden paths: `sheep-mod/**`, `.sheep/**`, absolute paths, drive-letter paths, backslash paths, and non-canonical paths containing `..` or duplicate `/`.
- Mod metadata is not treated as override content: `mod.json`, `android-permissions.json`, `lib/`, `patches/`, `lang/`, and dot-prefixed directories/files in directory mod roots; `META-INF/`, `lib/`, `*.class`, `mod.json`, `android-permissions.json` in JAR mods. `patches/` and `lang/` continue through their respective patch/language channels.
- Root files: directory mods place them directly in the mod root (e.g., `selectedProvinces.txt`); JAR mods place them at the jar root with the same name.
- Symbolic links are ignored and never followed outside the mod directory.
- Full-file overrides work for text and binary files; when multiple mods override the same path, the highest load order wins.
- Original files are never modified; binary or in-JAR resources are written to `.sheep/cache/overlay/` when first needed.

## 2. JSON patch files

To let multiple mods modify the same JSON, use patch files placed under the mod package's `patches/` directory with names ending in `.patch.json`:

```text
patches/game/Governments.json.patch.json
```

Example content:

```json
{
  "target": "game/Governments.json",
  "ops": [
    {
      "op": "set",
      "path": "$.Government[0].Name",
      "value": "Democracy (Sheep Mod)"
    },
    {
      "op": "append",
      "path": "$.Government",
      "value": {
        "Name": "Custom Government",
        "Extra_Tag": "sg",
        "GOV_GROUP_ID": 0
      }
    }
  ]
}
```

Fields:

- `target`: game-relative path to modify; can be any game file except `sheep-mod/**` and `.sheep/**` (including `settings/`, `saves/`, and root files). When omitted, it is derived from the file's relative path: `patches/<target>.patch.json` → `<target>`, e.g., `patches/selectedProvinces.txt.patch.json` → `selectedProvinces.txt`.
- `ops`: array of operations executed in order; the entire patch file is atomic (if any operation fails, the whole patch does not apply).
- The file itself uses lenient JSON; output is strict JSON (quoted keys, no comments, no trailing commas).
- Since 0.2.1 the lenient parser covers all 4638 `.json` data files in the game, including: unquoted keys/strings, single quotes, comments, trailing commas, multi-member objects/arrays omitting commas across lines, `0.1f`/`2.0d` numeric suffixes, and bare string values containing spaces (e.g., `Name: Barclay de Tolly,`).

### Path syntax

- Starts with `$`.
- Object members: `.Name`, `.Government`; use `["weird key"]` for special characters (single quotes are also accepted, but escaped quotes are not supported).
- Array indices: `[0]` or `.0`.
- Examples: `$`, `$.Government`, `$.Government[0].Name`, `$.Government.0.Name`.

### Operations

| `op` | Semantics |
|---|---|
| `set` | Object member: overwrite if present, add if absent; array index: replace existing element, index must be valid; `$` replaces the entire root document |
| `remove` | Delete an object member or array element; deleting the root document is not allowed |
| `merge` | Deep merge: recursively merge objects key by key; append arrays to the old array; replace other values directly; `$` merges the entire root document |
| `append` | Target must be an array; append one element `value` at the end |

`remove` may omit `value`. Patch files with unknown operations or missing `op`/`path` are ignored as a whole at registration time with an error logged.

## 3. Multi-mod composition order

For each overridden or patched virtual path, composition proceeds as follows:

1. Start with the vanilla base file (if present).
2. Walk mods contributing to that path in ascending load order.
3. For each mod: apply full-file override first (if provided), then apply that mod's patch files in registration order.
4. When there are no patches, the highest-priority full-file override applies directly without composition.
5. When patches exist, the result is written to `.sheep/cache/overlay/merged/<target>` and exposed to the game as a file handle.
6. If an individual patch file fails, log the source, target, and failed operation, retain the content before that patch, and continue; if there is no base content and no full-file override, the target does not apply and an error is logged.

Note: a higher-priority mod's full-file override **resets** current content, discarding patches and overrides to that file from lower-priority mods; this is intentional and predictable. Use patch files instead of full-file copies when you need layered modifications.

## 4. Read paths and priority

- `FileManager.loadFile(String)` queries the loader overlay first at entry; a hit (full-file or merged result) returns a `FileHandle` directly without entering the vanilla `mods/`/Workshop chain.
- Non-`FileManager` loads (images, audio, fonts, direct `Gdx.files` calls) go through `SheepFiles` + `SheepFileHandle`:
  - reads prefer the overlay, then vanilla `Gdx.files`;
  - `list()`/`child()` etc. merge vanilla directories and virtual directories;
  - `write*`, `delete`, `mkdirs`, `moveTo` still target vanilla locations.
- Original `mods/` and Steam Workshop files are never rewritten; if the same path exists in both a Sheep mod and a vanilla mod, the Sheep mod wins.

## 5. Limitations

- Only JSON/lenient JSON patches are supported; plain text (such as `Settings.txt`, `.csv`, root `selectedProvinces.txt`) and binary files (including files inside `aoh3.exe`/`jre/`) can only be overridden as whole files.
- The overlay is a read-only virtual layer: game writes to `settings/`, `saves/`, etc. still go to the real files in the vanilla game directory; if a file is overridden/patched, subsequent reads still prefer the overlay result and never write back to the mod package.
- Patches address arrays by position/index; patches may fail and roll back atomically if game files are reordered.
- Patch validation occurs at startup; no hot reload.
- Output is compacted single-line strict JSON; if a game file relies on unusual syntax not covered by the parser and parsing fails, that patch falls back to the previous content and logs an error.
- Patch files count as ordinary resources but are outside code mod JAR conflict checks; they are not extracted into the game directory.
