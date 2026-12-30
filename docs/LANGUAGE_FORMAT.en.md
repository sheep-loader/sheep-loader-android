[中文](LANGUAGE_FORMAT.md) | [English](LANGUAGE_FORMAT.en.md)

# Language Override Format (0.5.1)

Game languages are read by libGDX `I18NBundle` from `game/languages/Bundle*.properties` (UTF-8 `key = value` text). Since 0.2.1, **partial language overrides merged by key** are supported, so mods no longer need to copy entire language files.

## 1. Placement

Create a `lang/` directory in the mod package (`<mod>/lang/` for directory mods, `lang/` at the jar root for JAR mods) and place `.properties` files there:

```text
<mod>/
├─ mod.json
└─ lang/
   ├─ default.properties          # → game/languages/Bundle.properties (English base bundle)
   ├─ cn_sp.properties            # → game/languages/Bundle_cn_sp.properties
   ├─ de.properties               # → game/languages/Bundle_de.properties
   ├─ civilizations/
   │  ├─ default.properties       # → game/languages/civilizations/Bundle.properties
   │  └─ cn_sp.properties         # → game/languages/civilizations/Bundle_cn_sp.properties
   └─ loading/
      ├─ default.properties       # → game/languages/loading/Bundle.properties
      └─ ja.properties            # → game/languages/loading/Bundle_ja.properties
```

Path mapping rules (paths relative to `lang/`):

| File under `lang/` | Target virtual path |
|---|---|
| `default.properties`, `en.properties`, `Bundle.properties` | `game/languages/Bundle.properties` |
| `cn_sp.properties` | `game/languages/Bundle_cn_sp.properties` |
| `Bundle_xx.properties` | `game/languages/Bundle_xx.properties` (same filename) |
| `civilizations/<code>.properties` | `game/languages/civilizations/Bundle_<code>.properties` |
| `loading/<code>.properties` | `game/languages/loading/Bundle_<code>.properties` |

- `<code>` may only contain `[A-Za-z0-9_]+`; the names `default`, `en`, and `Bundle` (in any of the above directories) all map to that directory's `Bundle.properties`.
- Only the top level of `lang/` and the two subdirectories `civilizations/` and `loading/` are supported; other paths are ignored with a warning.
- `lang/` itself is not exposed to the game root; it is only an override entry point recognized by the loader.
- Existing game language codes are in `game/languages/Languages.txt` and `Bundle_*.properties` (such as `cn_sp`, `cn_tr`, `de`, `ja`, `ko`, `ru`, `sp`, `ptbr`, etc.).
- To add a completely new language pack: provide `lang/<new-code>.properties` (when there is no base file, a complete bundle is generated directly) and handle the game's language selection list (currently by overriding `game/languages/Languages.txt` or via a future API; placing only the bundle file will not make it appear in the language menu).

## 2. File format

Ordinary `.properties` format (matching the game):

```properties
# comment line
NewGame = New Game (Sheep language override)
SheepLangDemo = Language overlay works!
```

- Separate key and value with `=` (key must not be empty).
- Write Chinese and other characters directly in UTF-8; no `\uXXXX` escaping is required (`\uXXXX`-style escapes are also preserved as-is).
- Lines starting with `#` or `!` are comments; blank lines are ignored.
- Values may span lines: after a key line, lines without `=` before a blank line/comment/next `key =` line are treated as continuation lines for that key (matching the game's own bundles).
- Keys not present in the mod file keep their vanilla values.
- Write only entries to change or add; there is no need to copy the entire vanilla language file.

## 3. Merge rules

- Load order follows mod load order (low → high priority); each mod's `lang/` override is applied in turn to the same target file.
- For each mod override:
  - keys already in the base file: replace their values (including duplicate occurrences of the same key in the base file); existing continuation lines for that key are replaced too;
  - keys not in the base file: append to the end of the file (with a `# Language overrides (Sheep loader)` group comment);
  - higher-priority mods override lower-priority mods for the same key; changes to different keys accumulate.
- Unmodified vanilla lines, comments, blank lines, and line-ending style (CRLF/LF) are preserved.
- `lang/` overrides share the same composition pipeline with full-file overrides/JSON patches, applied in mod order; direct full-file overrides of `game/languages/Bundle_*.properties` remain available (they replace the whole file without merging the base language).
- Merged results are generated on demand each startup at `sheep-mod/.sheep/cache/overlay/merged/game/languages/...`; vanilla language files are never modified.
- This is **data override**; no Mixin/code is needed, so pure data mods work.

## 4. Example

The source repository example module `examples/example-data-mod` (example mods are not included in release packages; build it yourself) contains:

- `lang/default.properties`: overrides `NewGame` and adds `SheepLangDemo`
- `lang/cn_sp.properties`: Chinese versions overriding `NewGame` and adding `SheepLangDemo`

After building and manually placing it in `sheep-mod/` and launching the game, the "New Game" button text in the English/Simplified Chinese menus should be changed to include the Sheep language-overlay suffix (using the English or Simplified Chinese localized text respectively), and the log should contain:

```text
Registered language overlay from sheep.example.data: example-data-mod.jar!lang/default.properties -> game/languages/Bundle.properties
Registered language overlay from sheep.example.data: example-data-mod.jar!lang/cn_sp.properties -> game/languages/Bundle_cn_sp.properties
```

## 5. Relationship with the game loading flow

- `LanguageManager` reads the merged bundle at construction via `FileManager.loadFile("game/languages/Bundle...")`; the `FileManager.loadFile` overlay hook returns the merged result.
- Sub-bundles (`game/languages/civilizations/Bundle*`, `game/languages/loading/Bundle*`) use the same mechanism.
- `game/languages/Languages.txt` is not a `.properties` file; modify it with a normal full-file override (or a future text patch).
- `settings/` is not modified; the game's currently selected language is still controlled by vanilla settings.
