# OPACLY for Android

[![Android Release Pipeline](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/android.yml/badge.svg)](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/android.yml)
[![Android TLS 1.3 & PQC Audit](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/android-tls-pqc-audit.yml/badge.svg)](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/android-tls-pqc-audit.yml)
[![Latest Release](https://img.shields.io/badge/release-v1.5.2-4D3280)](https://github.com/OpaclyHQ/Opacly-app/releases/latest)
[![License](https://img.shields.io/badge/license-Proprietary-B91C1C)](LICENSE.md)
![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)
![Min SDK](https://img.shields.io/badge/minSdk-24-0D9488)
![Target SDK](https://img.shields.io/badge/targetSdk-36-0D9488)
![Kotlin](https://img.shields.io/badge/kotlin-2.1.0-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-2024.09.00-4285F4?logo=jetpackcompose&logoColor=white)

**OPACLY** is a native Kotlin and Jetpack Compose Android application for urban smart parking: live slot discovery, escrow-protected INR bookings, CameraX QR gate verification, thermal-style receipts, and multi-role operations for **Drivers**, **Parking Operators**, and **Administrators**.

---

## Highlights

- **Native Liquid Glass Launch Reveal:** Single-pass OpenGL ES 3.0 fragment shader (`LiquidGlassLogoReveal.kt`) using a pure-Kotlin TinySDF `512×512` `R16F` field of the OPACLY architectural bay emblem, Snell's-law refraction, 20-sample spectral dispersion, sheen sweep, reduced-motion support, and Compose fallback.
- **Role-Based Portals (Server-Verified):**
  - **Driver Portal:** Explore map (Mappls SDK + free Photon geocoding fallback), one-tap **Copy Coords** & **Directions**, booking setup, authoritative bookings list with **View Receipt** thermal receipt modal (copy ref & share), INR wallet & UPI checkout status tracking, saved vehicle garage (with Snackbar undo), biometric lock, legal disclosures, and official community channels (WhatsApp Channel, Instagram `@opacly.india`, LinkedIn).
  - **Operator Portal:** Facility listings, live availability, booking status tracking, revenue view, and server-backed dynamic pricing review (`PricingRecommendationService.kt`).
  - **Admin Portal:** Feature-flag management, user governance, facility oversight, and system telemetry/latency view.
- **CameraX + ZXing QR Gate Scanner:** Live frame analysis (`GateFrameAnalyzer.kt`, `GateCodeDecoder.kt`) with single-flight submission guards (`GateSubmissionGuard.kt`). Gate OTPs are never persisted in local SQLite cache.
- **Authoritative Offline-First Sync:** Room schema v7 (`opacly_database`) with explicit migrations (`MIGRATION_3_4` through `MIGRATION_6_7`), atomic wallet/escrow ledger reconciliation in integer paise, `CircuitBreaker`, pure-Kotlin `NetworkTelemetry` (W3C `traceparent`, `X-Request-ID`, redacted JSON logs, rolling p50/p95 latency), and 60-second background cache renewal.
- **Editorial & Liquid Glass Design System:**
  - **Light Mode (Default):** `#FAF8F2` canvas, `#FFFFFF` surfaces, `#4D3280` brand purple, `#D5F329` chartreuse, `#0D9488` teal.
  - **Dark Mode:** `#0A0912` / `#090B10` canvas, `#11151F` surfaces, `#6A44BF` purple, `#DCF734` chartreuse, `#10B981` emerald.
  - **Typography:** `Geist` (headings & numerals), `Inter` (body & controls), `JetBrains Mono` (badges, IDs, plates, receipts).
  - **Geometry:** Crisp architectural corners (`6.dp`–`14.dp`).

---

## Project Structure

```text
app/src/main/java/io/opacly/app/
├── MainActivity.kt              # Edge-to-edge host, deep-link validation, Liquid Glass welcome overlay
├── OpaclyApplication.kt         # Conscrypt provider setup & crash metadata handler
├── data/
│   ├── Database.kt              # Room v7 schema, entities, DAOs, migrations 3→7
│   ├── ParkingRepository.kt     # Account-scoped offline cache & sync orchestration
│   ├── BookingCache.kt / BookingSync.kt
│   ├── FacilitySync.kt / VehicleSync.kt / NotificationSync.kt
│   ├── WalletLedger.kt / WalletSync.kt
│   ├── GeminiService.kt         # Server-proxied pricing recommendation validator (PricingRecommendationService)
│   ├── network/                 # RetrofitClient, OpaclyApi, FacilityApi, TlsSecurityConfig,
│   │                            # CircuitBreaker, NetworkTelemetry, GeocodingService, DeviceConnectivity
│   └── security/                # SecureStorage (AES-256-GCM), CryptoAgileKeyManager,
│                                # AndroidBiometricVerifier, BiometricGate, GateCodeDecoder, PasswordPolicy
└── ui/
    ├── ParkingViewModel.kt      # Immutable StateFlow engine & verified session lifecycle
    ├── Screens.kt               # Biometric gate, feature-flag banner, AnimatedContent routing
    ├── auth/WelcomeScreen.kt    # Sign in & registration with live password policy checklist
    ├── components/              # GlassComponents, OpaclyLogo, LiquidGlassLogoReveal,
    │                            # ParkingReceiptDialog, LegalDocuments
    ├── driver/                  # DriverPortal, DriverExploreScreen, FacilityDetails,
    │                            # BookingSetupScreen, DriverBookingsScreen, DriverWalletScreen, DriverProfileScreen
    ├── owner/OwnerPortal.kt     # Operator workspace & pricing approval
    ├── admin/AdminPortal.kt     # Admin controls & telemetry
    ├── scanner/                 # CameraX preview, permission flow, ZXing decoder, guard
    └── theme/                   # Color.kt, Type.kt, Spacing.kt, Theme.kt
```

---

## Security Architecture

OPACLY uses defense-in-depth transport, storage, and session controls:

- **TLS 1.3 & Hybrid PQC (`X25519MLKEM768`):** Bundles **Conscrypt `2.10.0`** at security provider priority `1` (`minSdk 24+`). `TlsSecurityConfig` enforces TLS 1.3 AEAD suites; `network_security_config.xml` disables cleartext traffic globally, enables Certificate Transparency (`API 36+`), and avoids static ECDSA P-256 pins ahead of the March 15, 2027 CA rotation deadline.
- **Origin-Locked HTTP Client:** `RetrofitClient` disables redirects, validates the API origin, strips `Authorization` headers on endpoints without `@RequiresSession`, strips Retrofit invocation tags on auth endpoints, injects `Cache-Control: no-store` on `GET`, and attaches CSRF tokens when cookie-backed.
- **Device Storage & Key Policy:** `SecureStorage` encrypts auth tokens with **AES-256-GCM** backed by `AndroidKeyStore`. `CryptoAgileKeyManager` restricts key generation to **ML-DSA-65** and **ECDSA P-384** (`secp384r1`). Cloud backup and device transfer rules (`backup_rules.xml`, `data_extraction_rules.xml`) exclude session preferences and SQLite databases.
- **Build & Secret Hygiene:** The Secrets Gradle Plugin allows **only** `BACKEND_BASE_URL` into `BuildConfig`. Release signing reads exclusively from environment variables (`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
- **Continuous Audits:** Verified by `TlsPqcSecurityTest` and weekly endpoint checks via `scripts/verify-api-pqc-tls.sh` ([android-tls-pqc-audit.yml](.github/workflows/android-tls-pqc-audit.yml)).

See **[Android Security Architecture](docs/ANDROID_SECURITY_ARCHITECTURE.md)** and **[SECURITY.md](SECURITY.md)** for full details and vulnerability reporting.

---

## Setup & Building Locally

**Prerequisites:** JDK 21, Android SDK 36 (minor 1), and the checked-in Gradle wrapper. Use `.\gradlew.bat` on Windows.

1. **Copy environment template:**
   ```bash
   cp .env.example .env
   ```
   `.env.example` contains only the public API gateway origin:
   ```env
   BACKEND_BASE_URL=https://opacly.vercel.app/
   ```
   *(No client-side AI, database, or private API keys belong in this app. Mappls `.a.olf` / `.a.conf` files are optional, gitignored, and proprietary.)*

2. **Run JVM/Robolectric unit tests, instrumentation compile check, and Android Lint:**
   ```bash
   ./gradlew :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:lintDebug
   ```

3. **Build Debug APK & run connected tests (with one API 24+ device/emulator attached):**
   ```bash
   ./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
   ./gradlew :app:connectedDebugAndroidTest
   ```

4. **Build R8-minified Release APK (requires release keystore env vars or explicit test flag):**
   ```bash
   ./gradlew assembleRelease
   ```

---

## Downloads, F-Droid & Distribution

- **GitHub Releases:** Download the latest `app-release.apk` from [Releases](https://github.com/OpaclyHQ/Opacly-app/releases/latest) *(currently debug-signed for testing/sideloading until repository upload keystore secrets are configured)*.
- **Obtainium:** Add `https://github.com/OpaclyHQ/Opacly-app` to auto-update from tagged releases.
- **F-Droid:** Fastlane metadata (`fastlane/metadata/android/en-US/`), `dependenciesInfo` stripping (`app/build.gradle.kts`), and the recipe template ([docs/fdroid/io.opacly.app.yml](docs/fdroid/io.opacly.app.yml)) are ready. See **[F-Droid Release Guide](docs/FDROID_RELEASE_GUIDE.md)** for official `fdroiddata` blockers (license & proprietary SDKs) and self-hosted F-Droid repository setup.

---

## Documentation Index

| Document | Purpose |
| :--- | :--- |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Clean Architecture / MVVM layout, Room v7 cache schema, and API contracts |
| [docs/ANDROID_SECURITY_ARCHITECTURE.md](docs/ANDROID_SECURITY_ARCHITECTURE.md) | TLS 1.3, Conscrypt PQC, keystore policy, and audit results |
| [SECURITY.md](SECURITY.md) | Supported versions and private vulnerability reporting |
| [docs/FDROID_RELEASE_GUIDE.md](docs/FDROID_RELEASE_GUIDE.md) | Fastlane metadata, F-Droid blockers, self-hosted repo & Obtainium steps |
| [CHANGELOG.md](CHANGELOG.md) | Append-only semantic release history |
| [RELEASE_NOTES.md](RELEASE_NOTES.md) | Release summaries |
| [docs/rules.md](docs/rules.md) | Android engineering, security, and privacy rules |
| [docs/legal/](docs/legal/) | Privacy Policy, Terms, Refund Policy, DPDP Matrix, Third-Party Notices |

---

## Channels

- **Website:** [opacly.vercel.app](https://opacly.vercel.app)
- **WhatsApp Channel:** [Follow OPACLY on WhatsApp](https://whatsapp.com/channel/0029VbCaXxEH5JM7DYf1YF0l)
- **Instagram:** [@opacly.india](https://www.instagram.com/opacly.india)
- **LinkedIn:** [OPACLY on LinkedIn](https://www.linkedin.com/company/opacly/)

---

## License

Copyright © 2026–Present **OPACLY**. All Rights Reserved. See [LICENSE.md](LICENSE.md) for full terms and [docs/legal/THIRD_PARTY_NOTICES.md](docs/legal/THIRD_PARTY_NOTICES.md) for open-source library attributions.
