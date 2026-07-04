# OPACLY Release Notes - Version 1.5.7

This DevOps alignment patch (Version 1.5.7) resolves compatibility mismatches between our Android Gradle Plugin configuration and the remote Gradle version in the CI/CD environment by standardising the build around a local, committed Gradle 9.3.1 Wrapper and Java 21 JDK.

---

## 🛠️ What's New in 1.5.7

### 📦 Committed Gradle Wrapper (Gradle 9.3.1)
* **Unified Build Environment**: Standardised build orchestration by committing local Gradle Wrapper files (`gradlew`, `gradle/wrapper/gradle-wrapper.properties`). This guarantees that both local developers and GitHub Action runners utilize the exact same compiler context.
* **Mismatched Version Resolution**: Fully resolved compilation blocks caused by the Android Gradle Plugin 9.1.1 requiring a minimum Gradle version of 9.3.1.

### ☕ JDK 21 Runtime Upgrade
* **AGP 9.x Toolchain Alignment**: Upgraded the remote Java build target in `.github/workflows/android.yml` from JDK 17 to JDK 21 to meet the official compilation and execution requirements of the Android Gradle Plugin 9.x framework.

---

# OPACLY Release Notes - Version 1.5.6

This DevOps resilience release (Version 1.5.6) implements an automated, self-healing keystore generation pipeline to eliminate build crashes in fresh remote clone environments where `debug.keystore.base64` is not tracked.

---

## 🛠️ What's New in 1.5.6

### 🛡️ Self-Healing Keystore Pipeline
* **Zero-Dependency Fallback**: Configured an intelligent, dynamic step that checks for the existence of `debug.keystore` and `debug.keystore.base64`. If neither are available, the pipeline automatically spins up JDK's `keytool` to generate a fresh, compliant debug keystore on the fly.
* **Flawless Android Build Falling Back**: Prevents compilation crashes during the Gradle task execution, guaranteeing a successful fall back to a valid debug certificate inside the GitHub Actions runner.
* **Robust Configuration Layer**: Fortified `.env` template synchronization with graceful path checks, maintaining standard workspace compatibility under any checkout condition.

---

# OPACLY Release Notes - Version 1.5.5

This DevOps optimization patch (Version 1.5.5) migrates our Android build pipeline to use the official and modern Gradle GitHub Action. This integration delivers advanced and robust dependency caching mechanisms to streamline pull-request checks and tag-triggered releases.

---

## 🛠️ What's New in 1.5.5

### ⚡ Official Gradle GitHub Action Integration
* **Optimised Cache Management**: Switched to the official `gradle/actions/setup-gradle@v4` action, which handles full-featured, automated caching of the Gradle User Home directory (wrapper, dependencies, etc.) natively.
* **Cleaner Pipeline Configuration**: Deprecated the redundant `cache: 'gradle'` attribute under `setup-java` to prevent conflicts and ensure a single, optimized cache provider handles the lifecycle cleanly.

---

# OPACLY Release Notes - Version 1.5.4

This major DevOps stability patch (Version 1.5.4) resolves execution-time packaging failures within the remote GitHub Actions environment. We have integrated dynamic bootstrapping steps to secure, sign, and build our Android APK artifacts on any fresh Git workspace clone.

---

## 🛠️ What's New in 1.5.4

### 📦 Dynamic Gradle Wrapper Generation
* **Executable Bootstrapping**: Automated the execution of `gradle wrapper` to generate standard `gradlew` scripts dynamically, preventing run errors from absent wrapper files in git.
* **Resilient Compilation**: Standardized task invocations through the generated wrapper, keeping builds fully compliant with Gradle version configurations.

### 🔑 Secure Keystore and Workspace Recovery
* **Self-Contained Keystore Decoding**: Restored the git-ignored `debug.keystore` dynamically by decoding the securely tracked `debug.keystore.base64` on demand.
* **Automatic Property Preparation**: Injected a clean `.env` template prior to execution, avoiding syntax or plugin errors from the Secrets Gradle Plugin.

---

# OPACLY Release Notes - Version 1.5.3

This patch release (Version 1.5.3) addresses a strict syntax parsing issue in our GitHub Actions pipeline, cleaning up git tag triggers for validation compatibility.

---

## 🛠️ What's New in 1.5.3

### ⚙️ YAML Syntax Refinement
* **Cleaned Tag Trigger Patterns**: Standardized version triggers using double quotes (`"v*"`) and removed inline comments to comply with highly restrictive YAML specifications.
* **Strict Schema Verification**: Handled workspace formatting to ensure uninterrupted execution of automated release APK packaging and deployment tasks.

---

# OPACLY Release Notes - Version 1.5.2

This deployment patch update (Version 1.5.2) resolves a critical block in our GitHub Actions build workflow. We have corrected the YAML structure and triggers to ensure reliable, continuous packaging and deployment.

---

## 🛠️ What's New in 1.5.2

### ⚙️ CI/CD Workflow Syntax Fix
* **Corrected YAML Tree Structure**: Fixed severe indentation and structural nesting errors that broke pipeline parsing.
* **Streamlined Triggers**: Cleanly separated standard git push version triggers (`v*`) and manual workflow dispatch configurations at the top level.
* **Resilient APK Packaging**: Ensured automated release artifact compilation remains robust and executes with zero workflow schema exceptions.

---

# OPACLY Release Notes - Version 1.5.1

This patch update (Version 1.5.1) focuses on enhancing **public client security boundaries** on our authentication screens. We have isolated developer tools, restricted seed credential visibility, and added recovery utilities to secure the smart parking platform.

---

## 🔐 What's New in 1.5.1

### 🛡️ Isolated Developer Quick-Fill Tool
We have removed the visible Hackathon / Seed Accounts panel from public authentication screens to keep client credentials private:
* **Production Protection**: The quick-fill panel is completely hidden in production/release builds by default.
* **Feature Flag Control**: Remotely enable or disable the quick-fill panel using the `seed_accounts_quickfill_enabled` feature flag.
* **Secret Logo Gesture**: Developers and QA auditors can instantly reveal the hidden panel by **tapping the OPACLY branding logo seven times** on the Sign In view.

### 📧 Form Prefill Protection
Selecting a development account in the developer/audit panel strictly populates the Email and Password fields. It **never** bypasses authentication or automatically submits the form, requiring the auditor or developer to manually click the **Secure Login** button to authenticate normally.

### 🔑 Simulated "Forgot Password" Recovery
Public users can now request credentials recovery. Added a simulated "Forgot Password?" recovery utility that checks the input email and triggers mock dispatch alerts.

---

# OPACLY Release Notes - Version 1.5.0

We are thrilled to announce the official release of **OPACLY Version 1.5.0**, a major update to our AI-Powered Smart Parking Ecosystem! This version addresses critical technical debt, resolves compilation issues, establishes our official brand identity design system, and brings interactive operator tools to the platform.

---

## 🌟 What's New in 1.5.0

### 🎨 Custom Visual Design System & Dark Theme
We have fully integrated the official brand-aligned visual system across all platforms:
* **The Color Suite**: Added primary Deep Indigo, interactive Slate Blue, vivid Accent Emerald, and Destructive Red states.
* **Material Design 3 Theme**: Fully compatible with both Light and Dark modes. Generous negative space and polished cards provide a spacious, highly readable look.

### 🤖 Robust Google Gemini Assistant
Our integrated AI chatbot and pricing recommendations are now smoother than ever:
* **Multiple Models Supported**: Choose between low-latency configurations (`gemini-3.5-flash`), high-thinking analysis (`gemini-3.1-pro-preview`), or search/maps grounding options.
* **Reliable OkHttp Foundation**: A completely re-engineered backend network client that handles raw JSON payloads securely and safely retrieves responses under strict timeout parameters.

### 🔐 Unified Launcher & Deep-Linking
* **Standard MainActivity**: Added the primary entry-point activity for proper edge-to-edge system insets and initialization.
* **Role-Based Deep Links**: Easily onboard users and auto-login with custom links (e.g. `opacly://?email=user@example.com&role=ADMIN`).

### ⚙️ Admin Supervision Dashboard
Our global administrators have more control than ever before:
* **Feature Flag Supervisor**: A toggle dashboard that modifies live platform behavior on the fly.
* **Global User Registry**: Track and audit system-wide registrations, labeled with precise role badges. Critical profiles are safeguarded by a "PROTECTED" safety shield to prevent accidental deletions.

---

## 🛠️ Developer & Pipeline Enhancements
* **CI/CD Simplification**: Streamlined the release pipeline workflow on GitHub Actions to compile release-ready APKs and publish them automatically as GitHub Release artifacts.
* **Import Sanity**: Cleaned up the presentation layer imports, resolving multiple compilation and dependency issues.

---

## 📦 How to Run/Install
1. **API Key Setup**: Ensure you copy `.env.example` to `.env` and fill in your secure `GEMINI_API_KEY`.
2. **Compile Application**: Use `./gradlew assembleDebug` or click Build inside the AI Studio console.
3. **Run Verification Suite**: Verify code quality and visual alignment with `gradle :app:testDebugUnitTest`.
