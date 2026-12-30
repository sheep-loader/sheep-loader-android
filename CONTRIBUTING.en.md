[中文](CONTRIBUTING.md) | [English](CONTRIBUTING.en.md)

# Contributing and Change Requirements

These requirements apply to the code, documentation, scripts, adapters, examples, and release process of the `sheep-loader` project (the PC main repository `sheep-loader` and the mobile repository `sheep-loader-android`).

## 1. Basic principles

- Small changes (typos, documentation fixes, behavior-preserving local refactoring, additional tests) may be submitted directly as an Issue / Pull Request.
- **Before starting any "major change, core change, or route change", you must first notify the maintainer `sheep_mc`, explain the plan, and obtain explicit confirmation.** Do not make the change, merge it, or release it first and notify afterward.
- Urgent security vulnerabilities may receive the minimal necessary fix first, but the maintainer must be notified as soon as possible afterward and the change description completed.
- Before submitting, make sure you have not brought original game files, copyrighted assets, private keys, or unrelated build artifacts into the repository.

## 2. Cases that require advance notice to `sheep_mc`

### 2.1 Major changes

Including but not limited to:

- rewriting, splitting, merging, or wholesale replacing project modules;
- batch-renaming, moving, or deleting large numbers of files, classes, packages, or public interfaces;
- replacing the build system, third-party dependencies, runtime libraries, or packaging/release process;
- changing system-level flows such as installation, upgrades, backups, rollback, self-test, diagnostics, signing, or update checks;
- large-scale changes to public APIs, event models, data structures, mod formats, or Mixin/rules semantics;
- changes with a significant impact on performance, compatibility, startup behavior, or user upgrade paths.

### 2.2 Core changes

Here "core" refers only to **key code that determines how the loader works as a whole and how hooks/Mixins are loaded and applied**, not a blanket rule based on module directories. Typical examples include:

- overall loader logic: Agent startup and bootstrap flow, class loading/classloader handling, mod discovery/resolution/load order and lifecycle, safe mode/startup recovery, and other main flows;
- core hook and Mixin pipeline: core hook registration and dispatch, ASM transformation flow, Mixin bootstrap/service/config registration/application and failure handling, hook/Mixin injection point mapping;
- runtime main skeleton: initialization/lifecycle/event main flows of `SheepRuntime` and `SheepApiRuntime`, and the high-level integration logic between the loader and scripts/rules/overlays;
- cross-version/cross-platform loader core contracts, and core configuration and defaults that determine the behavior of the above flows.

Judgment criterion: **does this change alter "how the loader starts, how mods are loaded, how hooks/Mixins are applied, or how the runtime main flow proceeds"?**
Fixing a specific feature, a single event/handler, a single adapter detail, an ordinary tool command, or documentation/tests is not a "core change"; however, if the scale or impact is large, still give advance notice under 2.1 "major changes".

### 2.3 Route changes

Including but not limited to:

- removing, replacing, or weakening Mixin/ASM, runtime bytecode modification, the hook system, or the script/rule engine;
- turning the PC side into "API-only / specific-platform-only", or changing the PC side's open capabilities and cross-platform capability boundaries;
- changing the mod development model, platform support policy, compatibility commitments, or default behavior;
- changing project positioning, name, package names, repository structure, or branching strategy;
- changing the license, closed-source licensing policy, contributor agreement, or release/distribution method;
- starting another loader, closed-source derivative, compatibility layer, or fork that may compete with or split the official ecosystem.

## 3. Notification method and contents

Notification channels (choose one; written records are recommended):

- `@sheep-mc` in a GitHub Issue / Pull Request;
- QQ: `2138896671` (`sheep_mc`);
- other written channels confirmed by the maintainer.

At minimum, include:

```text
Change type: major change / core change / route change
Change description and reason:
Affected modules/files:
Compatibility impact on PC/Android/API/mod format:
Migration or rollback plan:
Test plan and risks:
Estimated time:
```

Core/route changes must not be merged without maintainer confirmation; the maintainer may require splitting changes, adding compatibility/migration plans or tests, or reject changes that do not fit the project's open direction. The maintainer may revert, decline to merge, or omit unconfirmed core/route changes from later releases.

## 4. Pull Request requirements

- Explain what changed, why, and the scope of impact;
- Core changes must include corresponding unit tests or offline validation, and at least `mvn test` must pass;
- Changes involving APIs, mod formats, hooks, scripts/rules, or installation/updates must update the relevant documentation and changelog;
- Do not mix large unrelated refactoring into a Pull Request;
- Changes that remove or bypass project licenses, attribution, release guards, or security checks are not accepted without maintainer confirmation; PairIP neutralization follows the legitimate-copy confirmation and usage limits in [SUPPORT.en.md](SUPPORT.en.md).

## 5. Mod authors and derivative projects

- Authors developing ordinary mods with the public `sheep-api`, data formats, rules, or examples do not need to notify `sheep_mc` about ordinary mods.
- For forks, secondary development, or closed-source derivatives based on this project: notify `sheep_mc` before changing the core or technical route; closed-source distribution requires prior written authorization under `LICENSE-CLOSED-SOURCE.md`.
- Derivative versions must retain `Based on sheep-loader`, copyright notices, and license information, must not impersonate the official version or use the licensor's name for endorsement, and must clearly state their unofficial status, technical differences from upstream sheep-loader, and their own feedback channels in their documentation so users do not report derivative issues to the official project.
- Release, distribution, and closed-source authorization matters are governed by `LICENSE`, `LICENSE-CLOSED-SOURCE.md`, and any separately signed written authorization in the repository root; this document does not replace or expand rights granted by the licenses.

## 6. Contribution licensing and Contributor License Agreement (CLA)

- After the [Contributor License Agreement](CLA.en.md) (version 1.0, effective 2026-12-28) takes effect, submitting a Pull Request, patch, Issue attachment, or other contribution to this project constitutes acceptance of that agreement.
- Contributors retain copyright in their contributions but grant `sheep_mc` a worldwide, perpetual, irrevocable, royalty-free, sublicensable, and transferable right to incorporate contributions into this project and use and distribute them under the dual licenses `GPL-3.0-or-later` and `Sheep Authorized Closed-Source License` (including closed-source licensing and sublicensing to licensees).
- **Contributions submitted before the agreement's effective date are not automatically retroactive**; to use prior contributions in a closed-source licensed version or dual-license distribution, the contributor must separately confirm in writing; otherwise they remain under their original license.
- Do not submit contributions if you do not accept this agreement; when submitting on behalf of an employer, school, or other organization, ensure you have the necessary authorization. The maintainer may request explicit confirmation in a Pull Request (such as checking the CLA box or replying `I have read and agree to the CLA`).
- If a contributor and `sheep_mc` have signed a separate written agreement, that written agreement prevails.
