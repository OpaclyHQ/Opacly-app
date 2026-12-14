# OPACLY Android Engineering Rules

## 1. Code & Architecture
* **Mandatory File Audit & Surgical Edits:** Audit `ARCHITECTURE.md`, `AGENTS.md`, and target files before editing. Modify only what is needed for the task.
* **Clear Separation of Concerns:** Maintain strict MVVM boundaries between Compose UI (`ui/`), state management (`ParkingViewModel.kt`), repository (`ParkingRepository.kt`), local cache (`Database.kt`), and network (`OpaclyApi.kt`, `RetrofitClient.kt`).
* **Reusable Components:** Use `OpaclyTheme.colors`, `OpaclyShapes`, `OpaclyLogo`, `GlassCard`, `GlassButton`, and `ThemeToggle` instead of inline hardcoded styles.

## 2. Security
* **Never Trust Client-Only Checks:** Authorization and role enforcement (`DRIVER`, `OWNER`, `ADMIN`) must be validated server-side.
* **Protect Secrets:** Never hardcode API keys, salts, or credentials in Kotlin code. Use `.env` / `BuildConfig` / `SecureStorage` (`EncryptedSharedPreferences`).
* **Transport Security:** All network traffic through `RetrofitClient` and `GeminiService` must use HTTPS/TLS.

## 3. Input Validation
Validate all user inputs before submitting to `ParkingViewModel` or `OpaclyApi`:
* Email format and non-empty checks on authentication forms.
* Positive numeric bounds on wallet top-ups, hourly rates, and slot counts.
* Uppercase formatting and non-empty validation on vehicle license plates.

## 4. Business Data Integrity (No Fake Data)
* Never invent or hardcode fake business metrics, reviews, partnerships, or legal contacts in production UI.
* When data is missing or loading, render empty states, loading indicators, or explicit error messages.

## 5. Feature Flags
* Gate experimental or environment-specific features (such as developer seed panels or AI pricing) behind `FeatureFlag` / `FeatureGuard`.
* Ensure screens degrade cleanly when a feature flag is disabled.

## 6. Repository Hygiene
* Keep the repository root minimal. Do not leave temporary patch scripts, logs, or generated artifacts in `/`.
* Keep shared documentation in `docs/`, legal policies in `docs/legal/`, and app specifications in `.app/`.

## 7. Documentation
* Major changes must be reflected in `docs/context.md` and `CHANGELOG.md`.
* Documentation must match actual implemented behavior in the codebase.

## 8. DPDP Act 2023 Compliance & Privacy
* Require explicit policy acceptance (`Terms`, `Privacy`, `Cookies`, `Security`) during registration.
* Support biometric lock preferences, transparent escrow disclosures, and account deletion pathways.
* Keep `docs/legal/` synchronized with the OPACLY legal baseline (`PRIVACY_POLICY.md`, `TERMS_AND_CONDITIONS.md`, `CANCELLATION_AND_REFUND_POLICY.md`, `DPDP_COMPLIANCE_MATRIX.md`).
