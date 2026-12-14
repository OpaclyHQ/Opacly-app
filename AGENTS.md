# AI Agent Directives for OPACLY Android App

## 1. Mandatory File Audit & Surgical Edit Rule (Minimal-Scope Protocol)
Every modification must follow **Audit First, Touch Only What Is Needed**:
* **Audit Core & Target Files First:** Before changing anything, review `ARCHITECTURE.md`, `docs/rules.md`, `AGENTS.md`, and the relevant `.app/app_*.md` specifications, then inspect the exact files, symbols, and lines involved.
* **Change Only What Is Requested:** Modify only the exact file(s) and code block(s) required for the task. Never refactor or restyle unrelated working code without explicit permission.
* **No Full-File Rewrites for Small Changes:** Use targeted edits (`edit_file`) for localized changes while preserving surrounding code, comments, and structure.

## 2. Senior Engineering Discipline
* **Efficiency Ladder:** Before writing new code:
  1. Confirm the change is needed (YAGNI).
  2. Reuse existing helpers in `io.opacly.app.data`, `io.opacly.app.ui.components`, and `io.opacly.app.ui.theme` (`GlassCard`, `GlassButton`, `OpaclyLogo`, `ThemeToggle`, `FeatureGuard`, `SecureStorage`).
  3. Prefer Kotlin standard library and Jetpack Compose / AndroidX built-ins over new dependencies.
  4. Keep functions small, single-purpose, and readable with early returns.
* **Root Cause Over Symptom:** Trace the real state flow from `ParkingViewModel` -> `ParkingRepository` -> `Room` / `OpaclyApi` before patching UI symptoms.

## 3. Documentation & Paper Trail Protocol
* **Context Log (`docs/context.md`):** Append a timestamped entry (ISO format) for significant architectural, UI, or feature changes recording what changed, files modified, key decisions, and next steps. Never store secrets, tokens, or API keys.
* **Specs First:** Before modifying UI or API behavior, check `.app/app_ui_system.md`, `.app/app_colors.md`, `.app/app_typography.md`, `.app/app_spacing.md`, `.app/app_api_contracts.md`, and `docs/legal/`.
* **Zero Root Pollution:** Keep the project root clean. Never leave temporary patch scripts, debug files, or one-off utilities in the root directory.

## 4. Visual Craftsmanship & Website Alignment Rules
The OPACLY Android UI must match the editorial and Liquid Glass design system of the OPACLY website (`d:\opacly`):
* **Dual Theme Support (`Theme.kt`, `Color.kt`):**
  * **Light Mode (Default):** Editorial canvas (`#FAF8F2`), crisp white surfaces (`#FFFFFF`), `1.dp` borders (`#E2E8F0`), Brand Purple (`#4D3280`), Electric Chartreuse (`#D5F329`), and Teal (`#0D9488` / `#0F766E`).
  * **Dark Mode:** Deep Graphite (`#090B10`), elevated Navy/Slate (`#11151F`), `1.dp` borders (`#1E293B`), Purple (`#6A44BF`), Chartreuse (`#DCF734`), and Emerald (`#10B981`).
* **Typography (`Type.kt`):**
  * `GeistFontFamily` for headings, titles, and monetary/numeric displays.
  * `InterFontFamily` for body copy, buttons, forms, and labels.
  * `JetBrainsMonoFontFamily` for telemetry badges, OTPs, license plates, and IDs.
* **Shapes & Assets (`Spacing.kt`, `res/drawable-nodpi/`):**
  * Crisp architectural corners (`6.dp` to `14.dp`), never generic heavy pill bloat.
  * Place high-resolution images in `res/drawable-nodpi/` to prevent Android density downscaling or blur.
* **Anti-Slop Copy Discipline:**
  * Use clear, direct wording. Avoid em dashes (`—`), AI filler phrases, and generic marketing buzzwords.

## 5. Data Integrity, Security & Core Flow Rules
* **Business Data Integrity:** Never fabricate production statistics, reviews, partnerships, or user credentials in production builds. Use loading states, empty states, or error messages when backend data is unavailable.
* **RBAC & Auth:** Enforce role claims (`DRIVER`, `OWNER`, `ADMIN`) via backend tokens stored in `SecureStorage` (`EncryptedSharedPreferences`). Never expose API keys or secrets in Kotlin source files.
* **DPDP Act 2023 Compliance:** Preserve user consent checks, privacy/terms disclosures (`LegalDialog`), biometric lock controls, and account deletion/data rights workflows.
* **Offline & Cache Integrity:** Keep Room SQLite (`Database.kt`) and `ParkingRepository.kt` synchronized cleanly when offline.

## 6. Verification Before Completion
Before marking a task complete:
1. Verify all `R.font.*`, `R.drawable.*`, and package imports resolve cleanly.
2. Run `./gradlew assembleDebug testDebugUnitTest` (or `gradlew.bat` on Windows) when a JDK and Android SDK are available, and report the exact scope of what ran.
