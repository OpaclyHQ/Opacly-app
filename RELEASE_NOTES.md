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
