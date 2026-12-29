#!/usr/bin/env python3
"""Create release zip + .sha256 + source zip + .sha256 from a packaged directory.

Usage:
  python3 scripts/make_release_archive.py --release-dir release --folder sheep-loader-0.9.5 \
      --binary sheep-loader-0.9.5-windows-linux.zip --source sheep-loader-0.9.5-src.zip

The binary archive contains the packaged folder (e.g. sheep-loader-0.9.5/...).
The source archive contains tracked and non-ignored untracked working-tree files,
excluding build artifacts covered by .gitignore. No external zip binary is required.
"""
import argparse
import hashlib
import os
import subprocess
import zipfile
from pathlib import Path


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def write_sha256(path):
    sidecar = Path(str(path) + ".sha256")
    sidecar.write_text(f"{sha256(path)}  {path.name}\n", encoding="utf-8")
    return sidecar


def zip_directory(release_dir, folder_name, out_path):
    base = release_dir / folder_name
    if not base.is_dir():
        raise SystemExit(f"release folder not found: {base}")
    with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr(zipfile.ZipInfo(folder_name + "/"), "")
        for dirpath, dirs, files in os.walk(base):
            dirs.sort()
            files.sort()
            dirpath = Path(dirpath)
            rel_dir = dirpath.relative_to(release_dir).as_posix()
            if rel_dir != folder_name:
                zf.writestr(zipfile.ZipInfo(rel_dir + "/"), "")
            for name in files:
                full = dirpath / name
                if not full.is_file():
                    continue
                rel = full.relative_to(release_dir).as_posix()
                zf.write(full, rel)


def zip_source(root, prefix, out_path):
    raw = subprocess.check_output(
        ["git", "-C", str(root), "ls-files", "--cached", "--others", "--exclude-standard", "-z"]
    )
    files = []
    for item in raw.split(b"\0"):
        if not item:
            continue
        rel = item.decode("utf-8")
        full = root / rel
        if full.is_file():
            files.append((rel, full))
    files.sort(key=lambda pair: pair[0])
    if not files:
        raise SystemExit("no source files found for source archive")
    with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr(zipfile.ZipInfo(prefix + "/"), "")
        for rel, full in files:
            zf.write(full, prefix + "/" + rel)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--release-dir", required=True, help="release directory containing the packaged folder")
    parser.add_argument("--folder", required=True, help="packaged folder name inside release")
    parser.add_argument("--binary", required=True, help="binary release zip file name")
    parser.add_argument("--source", required=True, help="source release zip file name")
    parser.add_argument("--source-prefix", default=None, help="top-level folder in source zip (default: folder)")
    args = parser.parse_args()

    root = Path(__file__).resolve().parent.parent
    release_dir = (root / args.release_dir).resolve() if not os.path.isabs(args.release_dir) else Path(args.release_dir)
    binary_zip = release_dir / args.binary
    source_zip = release_dir / args.source
    zip_directory(release_dir, args.folder, binary_zip)
    write_sha256(binary_zip)
    zip_source(root, args.source_prefix or args.folder, source_zip)
    write_sha256(source_zip)
    print(f"[archive] {binary_zip}")
    print(f"[archive] {binary_zip}.sha256")
    print(f"[archive] {source_zip}")
    print(f"[archive] {source_zip}.sha256")


if __name__ == "__main__":
    main()
