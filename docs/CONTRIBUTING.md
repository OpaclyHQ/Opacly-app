# OPACLY Contribution & Engineering Guidelines

This document outlines the mandatory engineering standards and contribution guidelines for the **OPACLY** Android application repository.

---

## 📋 Mandatory Engineering Policy

To maintain complete historical records and prevent undocumented code changes, the OPACLY engineering team enforces a strict **Documentation First** policy. No change or pull request is considered complete, ready for review, or mergeable until the appropriate documentation registries are updated.

### When is Documentation Mandatory?

You **must** update the engineering history files whenever any of the following occur:
- **Source Code Changes**: Modifying logic, presentation layer layouts, UI components, data layers, database schemas, model definitions, or backend service integrations.
- **Workflow & CI/CD Changes**: Modifying GitHub Actions files, runners, triggers, jobs, step sequences, environments, or release deployment configurations.
- **Dependency & SDK Updates**: Upgrading or downgrading libraries, compiler tooling, Kotlin compiler, Android SDK (compileSdk, targetSdk, minSdk), or the Android Gradle Plugin (AGP).
- **Build Configurations**: Modifying Gradle files (`build.gradle.kts` at project or app levels), version catalogs (`libs.versions.toml`), properties (`gradle.properties`), wrapper configs, or keystores.
- **Signing Configurations**: Updating keys, alias flags, password ingestion methods, or signing configurations.
- **Assets & Media**: Adding, deleting, or editing icons, launcher badges, illustrations, typography, vector assets, or logos.
- **Permissions**: Altering user-facing runtime permissions or hard declarations in the `AndroidManifest.xml` manifest.
- **Package & Architecture**: Renaming directories, namespaces, modules, routing paths, or refactoring the Clean Architecture MVVM structure.
- **API & System Specifications**: Modifying model interfaces, Gemini API model setups, network layers, or system prompts.

---

## 🛠️ Required Historical Files to Update

Every single modification to the repository must be synchronously logged in three specific registers:
1. **`CHANGELOG.md`** - Public-facing high-level log of feature changes, improvements, and fixes, organized chronologically (newest at top).
2. **`ENGINEERING_LOG.md`** - Engineering-focused technical log tracking precise low-level compiler alignments, directory shifts, and internal structural adjustments.
3. **`RELEASE_NOTES.md`** - User and stakeholder release notes highlighting key milestones, installations, and operational parameters of the version.

---

## ✍️ Logging Structure Standard (Phase 4)

Every single log entry appended to these files must contain the following seven headers in order:

### `## Summary`
A concise (1-2 sentence) overview of what was modified, added, or resolved in this version.

### `## Motivation`
Why this change was introduced. Cite specific issue numbers, design goals, or dependencies triggering this action.

### `## Technical Details`
Detailed technical breakdown of the implementation. Describe algorithms, compiler adjustments, layout hierarchy, classes created, or APIs called.

### `## Files Changed`
A bulleted list of all files created, modified, relocated, or deleted.

### `## Risks`
Potential stability risks, compatibility warnings, migration liabilities, or security concerns introduced by these modifications. If there are no risks, state so explicitly.

### `## Validation`
Details of local test executions, linter checks, and compiler tasks executed to verify the code (e.g., successful run of `compile_applet` or unit test outputs).

### `## Future Work`
Planned next steps, optimization tracks, or technical debt clearing tasks resulting from or following this contribution.

---

## 🔒 Proprietary Code Protection

OPACLY is a proprietary software platform governed by the strict legal terms found in `/LICENSE.md`. Under no circumstances should contribution activities:
- Clone, copy, or redistribute any part of this repository to public or third-party networks.
- Incorporate open-source licenses (such as MIT, Apache-2.0, or GPL) that would compromise the proprietary licensing status of OPACLY.
- Expose private environment variables, keys, or keystores.

---

*Any contribution failing to adhere to this mandatory engineering policy will automatically fail code review and be rejected by the Release Management team.*
