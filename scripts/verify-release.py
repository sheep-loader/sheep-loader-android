#!/usr/bin/env python3
"""Release guard: fail if the package contains game files, game classes or game assets."""
import json
import os
import sys
import zipfile

ALLOWED_TOP = {
    "README.md", "README.en.md", "LICENSE", "LICENSE-CLOSED-SOURCE.md", "VERSION", "install.bat", "uninstall.bat", "install.sh", "uninstall.sh",
    "sheep-installer.jar", "sheep-mobile-patcher.jar", "payload", "docs",
}
ALLOWED_EXT = {".md", ".bat", ".sh", ".jar", ".json"}
RUNTIME_LIBS = {
    "sponge-mixin-0.15.5.jar": ("org/spongepowered/",),
    "asm-9.6.jar": ("org/objectweb/asm/",),
    "asm-tree-9.6.jar": ("org/objectweb/asm/",),
    "asm-commons-9.6.jar": ("org/objectweb/asm/",),
    "asm-util-9.6.jar": ("org/objectweb/asm/",),
    "asm-analysis-9.6.jar": ("org/objectweb/asm/",),
}
FORBIDDEN_ENTRY_PREFIXES = (
    "aoc/", "com/badlogic/", "com/codedisaster/", "org/lwjgl/", "org/lwjgl3/",
    "jre/", "settings/", "audio/", "gfx/", "ui/", "map/",
)
FORBIDDEN_ENTRY_EXT = (".exe", ".dll", ".so", ".dylib", ".ogg", ".ttf", ".otf", ".png", ".jpg", ".jpeg", ".gif")
MAX_FILE_BYTES = 2 * 1024 * 1024
MAX_PATCHER_BYTES = 256 * 1024 * 1024


def fail(errors, message):
    errors.append(message)


def allowed_file_path(rel):
    if rel in ("README.md", "README.en.md", "LICENSE", "LICENSE-CLOSED-SOURCE.md", "VERSION", "install.bat", "uninstall.bat", "install.sh", "uninstall.sh", "sheep-installer.jar", "sheep-mobile-patcher.jar"):
        return True
    if rel in ("payload/loader/sheep-agent.jar", "payload/api/sheep-api.jar"):
        return True
    if rel.startswith("payload/adapters/") and rel.count("/") == 2:
        name = rel.split("/")[2]
        return len(name) == 69 and name.endswith(".json") and all(c in "0123456789abcdef" for c in name[:-5])
    if rel.startswith("payload/lib/") and rel.count("/") == 2 and rel.split("/")[2] in RUNTIME_LIBS:
        return True
    if rel.startswith("docs/") and rel.count("/") == 1 and rel.endswith(".md"):
        return True
    return False


def inspect_jar(path, rel, errors):
    lib_name = rel.split("/")[2] if rel.startswith("payload/lib/") else None
    is_patcher = rel == "sheep-mobile-patcher.jar"
    try:
        with zipfile.ZipFile(path) as zf:
            bad = zf.testzip()
            if bad:
                fail(errors, f"{rel}: corrupt zip entry {bad}")
            names = zf.namelist()
            if is_patcher and "sheep/mobile/runtime.dex" not in names:
                fail(errors, f"{rel}: embedded runtime DEX is missing")
            for name in names:
                low = name.lower()
                if name.endswith("/"):
                    continue
                if any(name.startswith(p) for p in FORBIDDEN_ENTRY_PREFIXES) and lib_name is None:
                    fail(errors, f"{rel}: contains forbidden game/engine entry {name}")
                if any(low.endswith(ext) for ext in FORBIDDEN_ENTRY_EXT):
                    fail(errors, f"{rel}: contains forbidden binary/asset entry {name}")
                if low.endswith(".apk") or low.endswith(".dex") and name != "sheep/mobile/runtime.dex":
                    fail(errors, f"{rel}: unexpected dex/apk entry {name}")
                if low.endswith(".class") and name != "module-info.class":
                    if lib_name is not None:
                        if not any(name.startswith(p) for p in RUNTIME_LIBS[lib_name]):
                            fail(errors, f"{rel}: unexpected class outside library namespace: {name}")
                    elif is_patcher:
                        # Tool-only fat jar: third-party libraries (dexlib2/smali/axml/apksig/R8/slf4j) are allowed,
                        # but game/engine classes and assets remain forbidden (checked above).
                        if any(name.startswith(p) for p in ("aoc/", "com/badlogic/", "com/codedisaster/", "org/lwjgl/", "org/lwjgl3/")):
                            fail(errors, f"{rel}: contains game/engine class {name}")
                    elif not name.startswith("sheep/"):
                        fail(errors, f"{rel}: class outside sheep/ namespace: {name}")
                if name.startswith("game/") and not name.startswith("game/sheep_example/"):
                    fail(errors, f"{rel}: contains game/ data entry {name}")
                if name.startswith("patches/"):
                    fail(errors, f"{rel}: unexpected patches/ entry {name}")
                if name.startswith("templates/") and rel != "sheep-installer.jar":
                    fail(errors, f"{rel}: unexpected templates/ entry {name}")
            print(f"  jar ok ({len(names)} entries): {rel}")
    except zipfile.BadZipFile:
        fail(errors, f"{rel}: not a valid jar/zip")


def main():
    args = [a for a in sys.argv[1:] if a != "--pc-only"]
    pc_only = "--pc-only" in sys.argv[1:]
    if len(args) != 1:
        print("usage: verify-release.py <release-dir> [--pc-only]", file=sys.stderr)
        return 2
    root = os.path.abspath(args[0])
    errors = []
    if not os.path.isdir(root):
        print(f"not a directory: {root}", file=sys.stderr)
        return 2
    required = [
        "README.md", "README.en.md", "LICENSE", "LICENSE-CLOSED-SOURCE.md", "VERSION", "install.bat", "uninstall.bat", "install.sh", "uninstall.sh", "sheep-installer.jar",
        "payload/loader/sheep-agent.jar", "payload/api/sheep-api.jar",
        "payload/lib/sponge-mixin-0.15.5.jar", "payload/lib/asm-9.6.jar",
        "docs/MOD_FORMAT.md", "docs/PATCH_FORMAT.md", "docs/API.md",
    ]
    if not pc_only:
        required += [
            "sheep-mobile-patcher.jar", "docs/MOBILE.md",
        ]
    for r in required:
        if not os.path.isfile(os.path.join(root, r)):
            fail(errors, f"missing required file: {r}")
    agent_jar = os.path.join(root, "payload", "loader", "sheep-agent.jar")
    if os.path.isfile(agent_jar):
        try:
            with zipfile.ZipFile(agent_jar) as az:
                if "sheep/loader/mod/ModResolver.class" not in az.namelist():
                    fail(errors, "payload/loader/sheep-agent.jar is missing shaded sheep-core classes")
        except zipfile.BadZipFile:
            pass
    adapter_dir = os.path.join(root, "payload", "adapters")
    adapters = [f for f in os.listdir(adapter_dir) if f.endswith(".json")] if os.path.isdir(adapter_dir) else []
    if not adapters:
        fail(errors, "payload/adapters has no adapter json")
    if os.path.exists(os.path.join(root, "examples")):
        fail(errors, "release package must not contain examples/ (default test mods)")
    for f in adapters:
        p = os.path.join(adapter_dir, f)
        try:
            data = json.load(open(p, encoding="utf-8"))
            if data.get("exeSha256") + ".json" != f:
                fail(errors, f"adapter file name does not match exeSha256: {f}")
            if not data.get("classHashes"):
                fail(errors, f"adapter has no classHashes: {f}")
        except Exception as e:
            fail(errors, f"invalid adapter {f}: {e}")

    total = 0
    total_bytes = 0
    for base, dirs, files in os.walk(root):
        for name in list(files):
            path = os.path.join(base, name)
            rel = os.path.relpath(path, root).replace(os.sep, "/")
            top = rel.split("/")[0]
            total += 1
            total_bytes += os.path.getsize(path)
            if top not in ALLOWED_TOP:
                fail(errors, f"unexpected top-level item: {rel}")
                continue
            ext = os.path.splitext(name)[1].lower()
            if rel not in ("VERSION", "LICENSE", "LICENSE-CLOSED-SOURCE.md") and ext not in ALLOWED_EXT:
                fail(errors, f"forbidden file extension: {rel}")
            if not allowed_file_path(rel):
                fail(errors, f"file path is not part of the release whitelist: {rel}")
            limit = MAX_PATCHER_BYTES if rel == "sheep-mobile-patcher.jar" else MAX_FILE_BYTES
            if os.path.getsize(path) > limit:
                fail(errors, f"file exceeds size guard ({os.path.getsize(path)} bytes): {rel}")
            if ext == ".jar":
                inspect_jar(path, rel, errors)
            elif ext == ".json":
                try:
                    json.load(open(path, encoding="utf-8"))
                except Exception as e:
                    fail(errors, f"invalid json {rel}: {e}")
        for d in dirs:
            rel = os.path.relpath(os.path.join(base, d), root).replace(os.sep, "/")
            top = rel.split("/")[0]
            if top not in ALLOWED_TOP:
                fail(errors, f"unexpected top-level directory: {rel}")
            elif rel == "payload" or rel.startswith("payload/loader") or rel.startswith("payload/api") or rel.startswith("payload/adapters") or rel.startswith("payload/lib"):
                pass
            elif rel == "docs" or rel.startswith("docs/"):
                pass
            else:
                fail(errors, f"unexpected directory: {rel}")
    if errors:
        print("RELEASE VERIFICATION FAILED:")
        for e in errors:
            print("  - " + e)
        return 1
    print(f"Release verification OK: {total} files, {total_bytes} bytes, no game files/classes/assets detected.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
