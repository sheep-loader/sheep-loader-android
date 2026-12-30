[中文](SUPPORT.md) | [English](SUPPORT.en.md)

# Support

## Getting help

1. Read the [README](README.en.md) and the documentation under `docs/` (if present).
2. Check the latest release assets and `.sha256` files on
   [GitHub Releases](https://github.com/sheep-loader/sheep-loader-android/releases).
3. Search existing [Issues](https://github.com/sheep-loader/sheep-loader-android/issues) before opening a new one.
4. Open a bug report or feature request using the issue templates and include:
   - project version, release asset name, and relevant environment details;
   - exact steps to reproduce and expected/actual behavior;
   - relevant logs with personal paths and secrets removed.
5. For security reports, follow [SECURITY.en.md](SECURITY.en.md) instead of opening a
   public issue.

## Not supported

- Redistributing game files, modified game binaries, or paid content.
- Changes or issues involving bypassing license checks, third-party DRM, or required attribution notices outside the built-in flow described below ("PairIP neutralization").
- Issues caused by unrelated third-party mods or edited release archives.

## PairIP neutralization

- Starting with 0.9.7, `patch` / `pairip` in `sheep-mobile-patcher` includes a PairIP neutralization flow, solely for players who purchased a legitimate copy of *Age of History 3* to run mods on their own lawful copy.
- When the input APK contains PairIP, you must pass `--i-own-the-game` on the command line (or tick the corresponding checkbox in the GUI) to confirm legitimate ownership; otherwise the tool refuses to patch it.
- It must not be used for pirated copies, paid-content cracking, license evasion, or redistribution of modified APKs, game files, or outputs with verification bypassed.
- When reporting issues with this feature, include the version, APK source, `info`/patch logs, and reproduction steps; the project does not provide or help obtain game APKs or cracked packages.
