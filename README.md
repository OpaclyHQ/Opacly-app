# OPACLY: AI-Powered Smart Parking Ecosystem

[![Android Release Pipeline](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/android.yml/badge.svg)](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/android.yml) [![Latest Release](https://img.shields.io/badge/release-v1.0--beta-blue)](https://github.com/OpaclyHQ/Opacly-app/releases) [![License](https://img.shields.io/badge/license-Proprietary-red)](LICENSE.md) ![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white) ![Min SDK](https://img.shields.io/badge/minSdk-24-blue) ![Target SDK](https://img.shields.io/badge/targetSdk-36-blue) ![Kotlin](https://img.shields.io/badge/kotlin-2.1.0-7F52FF?logo=kotlin&logoColor=white) ![Last Commit](https://img.shields.io/badge/last--commit-active-blue)

OPACLY is a production-grade, offline-first Android application designed to modernize urban parking navigation, reservation management, and automated escrow-driven space booking. Built entirely with **Kotlin**, **Jetpack Compose**, and **Material Design 3**, OPACLY leverages advanced **Google Gemini APIs** to deliver low-latency parking support, search/map grounding, and high-thinking logistical assistance.

---

## 🚀 Key Architectural & Functional Highlights

OPACLY delivers a complete ecosystem divided across three key real-world user roles: **Drivers**, **Parking Space Owners**, and **System Administrators**.

### 1. Multi-Role Ecosystem
* **Driver Portal:**
  * **Interactive Map Exploration:** Browse registered parking slots, see dynamic AI-estimated rates, and check live availability status.
  * **Secure Escrow Booking:** Lock parking reservations with local escrow payment verification. Generates dual-sided entry and exit cryptographic OTPs for secure gate authorization.
  * **Driver Wallet:** Safe local transaction register for adding money, monitoring active escrow holds, and checking transaction histories.
  * **Driver AI Assistant:** Interactive chat powered by multiple specialized Gemini LLM routing configurations (Low-Latency, High-Thinking, Map Grounding).
  * **Security Settings:** Instant biometric lock control and offline notification feed logs.
* **Owner Portal:**
  * **Smart Asset Dashboard:** Add, edit, or remove parking listings directly from the field.
  * **Dynamic AI Pricing Engine:** Enable automated price updates that respond to spot density and peak utilization.
  * **Real-time Metrics:** Overview of aggregate earnings, average slot occupancy rates, and active check-ins.
* **Admin Portal:**
  * **Global Auditing:** View system-wide transaction histories, verify security metrics, and modify platform settings.
  * **Listing Censorship:** Manage or prune listings violating safety and usage guidelines.

### 2. Sophisticated Gemini API Integration
The app implements robust REST-level integration with the official Google Generative AI endpoints, supporting:
* **Low-Latency Chat (`gemini-3.1-flash-lite-preview`):** Fast, conversational responses for quick queries.
* **High-Thinking Mode (`gemini-3.1-pro-preview`):** Advanced logical reasoning utilizing the model's inner **Thinking Process** (`thinkingLevel = HIGH`) rendered inline in the UI.
* **Maps/Search Grounding (`gemini-3.5-flash`):** Uses Google Maps & Google Search grounding tools to provide real-time location-aware assistance.

---

## 📂 Project Structure & Package Organization

The codebase complies strictly with **Clean Architecture** principles and the standard **MVVM (Model-View-ViewModel)** design pattern.

```
/app/src/main/java/io/opacly/app
│
├── MainActivity.kt           # Standard entry-point, initializes edge-to-edge UI & routes
│
├── data/                     # Data Layer (Entities, DAOs, Repositories, APIs)
│   ├── Database.kt           # Room DB specification, Entities, and individual DAOs
│   ├── GeminiService.kt      # OkHttp REST client for Gemini 3.1/3.5 models
│   └── ParkingRepository.kt  # Repository pattern mapping Local DB with initial pre-population
│
└── ui/                       # Presentation Layer (ViewModels, Jetpack Compose UI)
    ├── ParkingViewModel.kt   # Unified state management, network listener, and UI Actions
    ├── Screens.kt            # Visual screens (Welcome, Map, Booking, Portals, Scanner, Chat)
    └── theme/
        ├── Color.kt          # Opacly Custom Theme Colors (OpaclyPrimary, Accent, etc.)
        └── Theme.kt          # Material 3 Theme setup supporting Light/Dark schemes
```

---

## 💾 Local Persistence & Room DB Schema

OPACLY implements robust **Room Database** caching to secure persistent local state and guarantee offline functionality.

| Entity | Primary Key | Description |
| :--- | :--- | :--- |
| **`ParkingListing`** | `id` (String) | Details parking slot metadata, geographical coordinates, rates, and AI dynamic pricing states. |
| **`Booking`** | `id` (Long, Auto) | Stores active and historic reservations, cryptographic OTPs, and escrow states. |
| **`Vehicle`** | `licensePlate` (String)| Stores registered driver vehicle profiles and categories (SUV, Car, Bike). |
| **`WalletTransaction`**| `id` (Long, Auto) | Detailed transaction ledger (Credit, Debit, Escrow Hold, Escrow Release). |
| **`NotificationItem`** | `id` (Long, Auto) | Stores offline alerts, system push notifications, and transaction warnings. |
| **`UserProfile`** | `email` (String) | User state caching wallet balances, biometric preferences, and active persona status. |

---

## 🎨 Visual Identity & Material 3 Styling

OPACLY adheres to modern Material Design 3 guidelines:
* **Edge-to-Edge:** Native `enableEdgeToEdge()` integration with strict safety inset mappings on dynamic bottom nav bars and action sheets.
* **Modern Geometry:** Incorporates elegant `CircleShape` buttons, high-contrast input components, and responsive cards (`RoundedCornerShape(28.dp)`).
* **Tone & Contrast:** Uses modern color mappings:
  * **Primary Deep Purples (`Color(0xFF211333)`)** combined with bright, modern neon secondary triggers for high visibility.
  * Spacious negative spacing on screen boundaries for maximum scanning and professional structure.

---

## 🛠️ Build and Dependency Specifications

Standard library and compiler configurations are maintained in `/gradle/libs.versions.toml` and `/app/build.gradle.kts`.

### Core Dependencies:
* **Jetpack Compose:** Fully declarative, type-safe navigation, and interactive UI component framework.
* **Room Database:** High-performance local SQL caching layer.
* **Coroutines & Flows:** Non-blocking reactive programming handling background database streams and REST operations smoothly.
* **OkHttp3:** Solid HTTP stack powering raw JSON calls to Google Generative APIs.
* **Robolectric and Compose:** Local JVM regression tests for portal navigation and UI state.

---

## 🔑 Environment Configuration

API keys are managed securely and must not be hardcoded in the codebase. OPACLY utilizes the **Secrets Gradle Plugin** to read environmental properties at compile time.

### Configuration Steps:
1. In your root project directory, copy the template environment file:
   ```bash
   cp .env.example .env
   ```
2. Open your new `.env` file and enter your official Gemini API Key:
   ```env
   GEMINI_API_KEY=AIzaSy...your_real_api_key_here...
   ```
3. The keys will automatically map to `BuildConfig.GEMINI_API_KEY` when compilation is triggered.

---

## 🧪 Testing and Verification

Use JDK 21, Android SDK 36.1, platform tools and the checked-in Gradle wrapper. Set `ANDROID_HOME` to the SDK directory. On Windows use `.\gradlew.bat` in place of `./gradlew`.

- `app/src/test/java/io/opacly/app` contains JVM and Robolectric tests. `PortalWireTest` signs in through Compose, exercises the production Retrofit and Moshi adapters with in-memory OkHttp replies, and checks the verified session and Room rows. The feature contract suites, migration tests and navigation tests cover individual boundaries.
- `app/src/androidTest/java/io/opacly/app` contains connected tests for Explore selection, generated QR frames and the biometric switch with a controlled verifier. These require an unlocked API 24+ device or emulator for execution. Compilation alone does not run them.

Run the host checks without a device.

```bash
./gradlew :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:lintDebug
```

Debug packaging uses the standard Android debug key at `debug.keystore` in the repository root. Use a local debug keystore and keep it out of Git. CI generates an ephemeral key. With one test device visible in `adb devices`, run the following commands.

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew :app:connectedDebugAndroidTest
```

PR verification runs the connected suite on an offline API 35 emulator. No backend account, provider keys, payment, camera feed or enrolled fingerprint is required. Check physical camera focus, low-light scanning, biometric enrollment changes and hardware-backed key invalidation on a real device separately.

---

## 📋 Documentation, Change-logs, and Technical Architecture

To ensure high reliability, architectural transparency, and rapid onboarding, we maintain an updated suite of official project records:

1. **[Architecture Overview (`/ARCHITECTURE.md`)](./ARCHITECTURE.md):** Conceptual guide detailing the Clean Architecture layout, data flows, database entity definitions, and OkHttp REST patterns.
2. **[Engineering Log (`/ENGINEERING_LOG.md`)](./ENGINEERING_LOG.md):** Formal chronological record of code-level changes, refactor paths, bug resolutions, and technical milestones.
3. **[Changelog (`/CHANGELOG.md`)](./CHANGELOG.md):** Append-only semantic history tracking user-facing enhancements, feature updates, and platform fixes.
4. **[Release Notes (`/RELEASE_NOTES.md`)](./RELEASE_NOTES.md):** High-level operational summary describing the features, capabilities, and dependencies introduced in the newest release.
5. **[Error Log (`/error-log.md`)](./error-log.md):** Register tracking all historic compile-time exceptions, Gradle build issues, and Android Lint failures along with their technical resolutions.

---

## 🛡️ Security Architecture (Post-Quantum Cryptography & Modern TLS 1.3)

OPACLY enforces a defense-in-depth transport and device-storage security architecture designed against Harvest-Now-Decrypt-Later (HNDL) adversaries and aligned with the **March 15, 2027** ECDSA P-256 CA distrust deadline:

- **Bundled Conscrypt (`2.10.0`) & Hybrid PQC (`X25519MLKEM768`):** Registered at security provider priority `1` in `OpaclyApplication` so all Android versions (`minSdk 24+`) negotiate **TLS 1.3** and `X25519MLKEM768` consistently.
- **Strict TLS 1.3 & Network Security Config:** `RetrofitClient` and `GeminiService` enforce `STRICT_TLS_1_3_SPEC` (TLS 1.3 AEAD suites only), while `app/src/main/res/xml/network_security_config.xml` blocks cleartext globally, enables Certificate Transparency (`API 36+`), and avoids brittle static P-256 certificate pins.
- **Crypto-Agile Local Keystore:** `SecureStorage` enforces **AES-256-GCM** backed by `AndroidKeyStore`, and `CryptoAgileKeyManager` prefers hardware-backed **ML-DSA-65** with fallback to **ECDSA P-384** (`secp384r1`), excluding RSA and ECDSA P-256.
- **Automated Verification & CI:** Verified via `TlsPqcSecurityTest` and weekly endpoint audits (`scripts/verify-api-pqc-tls.sh` via `.github/workflows/android-tls-pqc-audit.yml`).

For full threat modeling, live endpoint audit results, Mermaid architecture diagrams, and troubleshooting, read **[Android Security Architecture (`docs/ANDROID_SECURITY_ARCHITECTURE.md`)](./docs/ANDROID_SECURITY_ARCHITECTURE.md)**.

