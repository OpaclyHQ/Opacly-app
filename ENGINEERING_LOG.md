# OPACLY Engineering Log

This log is the official engineering record for the **OPACLY** Android application, documenting architecture refactoring, compilation fixes, dependency updates, and feature rollouts.

---

## [1.5.0] - 2026-07-04
* **Author:** Engineering Documentation Lead
* **Summary:** Successfully fixed all major build-blocking issues, resolved multiple critical unresolved symbols across Screens and ViewModels, integrated a customized brand-aligned visual theme system, re-engineered the Google Gemini API OkHttp REST client, introduced deep-linking parameter injection in `MainActivity`, and implemented supervision features in `AdminPortal` alongside CI/CD pipeline enhancements.

### Files Modified
* `app/src/main/java/io/opacly/app/ui/Screens.kt` (Refactored `AdminPortal`, added imports)
* `app/src/main/java/io/opacly/app/ui/ParkingViewModel.kt` (Refactored to support deep links and AI models)
* `app/src/main/java/io/opacly/app/ui/theme/Color.kt` (New - Created Opacly theme color variables)
* `app/src/main/java/io/opacly/app/ui/theme/Theme.kt` (New - Created Material 3 Theme setup)
* `app/src/main/java/io/opacly/app/data/GeminiService.kt` (New - Re-implemented OkHttp REST-level integration client)
* `app/src/main/java/io/opacly/app/MainActivity.kt` (New - Standard application entry-point and deep-link extractor)
* `/.github/workflows/android.yml` (Updated build workflow pipeline)

### Major Changes
1. **Official Theme Setup (`io.opacly.app.ui.theme`)**:
   - Created `Color.kt` and `Theme.kt` to resolve compile errors resulting from missing references.
   - Standardized `MyApplicationTheme` with high-contrast Material 3 definitions for both light and dark modes.
2. **Re-engineered `GeminiService`**:
   - Re-implemented the native OkHttp client routing to generative language beta APIs, resolving build-blocking references to `GeminiService` inside `ParkingViewModel`.
   - Enabled secure parsing of raw JSON without reliance on complex or heavy external dependencies.
3. **Engineered Entry-Point (`MainActivity.kt`)**:
   - Created a solid activity entry-point wrapping `MyApplicationTheme` and initializing edge-to-edge screens.
   - Built an automated deep-link parameter extraction layer parsing `opacly://` URL schemes with custom query variables `email` and `role`.

### Minor Changes
1. **Dynamic Feature Flag Supervisor**:
   - Expanded the `AdminPortal` with a global feature flag controller using custom card designs, real-time switch transitions, and status updates.
2. **Global User Registry Control**:
   - Integrated admin dashboard elements mapping system user profiles, role-badge styling (Owner, Driver, Admin), and warning dialog triggers.
3. **Password Visual Transformations**:
   - Resolved syntax blockages in security inputs by importing standard visual state masks.

### Bug Fixes
* **Resolved Unresolved Reference 'PasswordVisualTransformation'**: Added appropriate text/input imports in `Screens.kt` to allow password masking.
* **Resolved Unresolved Reference 'OpaclyError' and Theme Colors**: Created missing color constants to solve extensive compilation failure.
* **Resolved Unresolved Reference 'GeminiService'**: Created the wrapper class in `io.opacly.app.data` to fix compiler crashes.
* **Resolved Missing MainActivity**: Added `MainActivity.kt` aligned with the `AndroidManifest.xml` definition, preventing package installation errors.

### Performance Improvements
* **Custom OkHttp Networking**: Added robust timeout settings (60s connect/read/write) for Gemini API queries to handle prolonged thinking queries in high-thinking configurations.
* **Dynamic Frame Stability**: Aligned state flows to ensure LazyColumn indexes do not trigger redundant recompositions when rendering complex operator dashboards or system registries.

### Security Improvements
* **API Key Ingress**: Bound Gemini calls strictly to `BuildConfig.GEMINI_API_KEY` mapping securely to environmental variables, preventing key exposure.
* **Protected Admin Records**: Added a strict visual and operational shield on protected admin profile states (`is_protected = true`) to prevent accidental deletion of critical global supervisor accounts.
* **Secure Fallback Local Validation**: Fallback validation is performed on-device if network calls to backend services fail or return credential blocks.

### Known Issues & Technical Debt
* **Grounding Tool Mocking**: Search grounding uses automated text hints for India maps; full real-time SDK maps overlay integrations represent a minor debt to be resolved in future releases.
* **Keystore Dependency**: Debug builds rely on local `debug.keystore` which must be generated gracefully during CI runs.

### Next Engineering Milestone
* **Milestone 1.6.0**: Integrate full dynamic maps SDK overlays inside the Driver Portal, and complete localized Room caching schemas for Gemini history sequences.
