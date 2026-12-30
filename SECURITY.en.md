[中文](SECURITY.md) | [English](SECURITY.en.md)

# Security Policy

## Supported versions

Security fixes are provided for the latest published release of `Sheep Mod Loader / Sheep Mobile (Android + PC baseline)`
(see [Releases](https://github.com/sheep-loader/sheep-loader-android/releases)). Older releases may be asked to upgrade before a
fix can be verified.

## Reporting a vulnerability

Please do **not** open a public issue for security vulnerabilities. Use GitHub's
private vulnerability reporting on the **Security** tab of this repository, or
contact the maintainer `@sheep-mc` (QQ: `2138896671`) if private reporting is
unavailable.

Please include:

- affected version, release asset, and platform;
- reproduction steps or a proof of concept;
- impact assessment and any suggested fix.

Do not attach APKs, game binaries, game assets, personal signing keystores, passwords, or unmasked paths.

The maintainer will acknowledge the report as soon as possible and coordinate
disclosure after a fix or mitigation is available.

## Scope

In scope: the Android APK patcher and re-signing flow, DEX runtime and hook wrapper points, code/data mod loading, the PC shared baseline, the installer and update checks, and release scripts and documentation.

Issues in the game itself, unrelated third-party mods, or user-modified release
archives should be reported to their respective maintainers.
