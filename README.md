<div align="center">

<img src="fastlane/metadata/android/en-US/images/icon.png" alt="OPACLY Logo" width="104" height="104" />

# OPACLY for Android

**Smart Parking Ecosystem · Native Kotlin & Jetpack Compose · Post-Quantum TLS 1.3**

<!-- CI & Release Badges -->
[![Auto Release](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/auto-release.yml/badge.svg)](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/auto-release.yml)
[![TLS 1.3 & PQC Audit](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/android-tls-pqc-audit.yml/badge.svg)](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/android-tls-pqc-audit.yml)
[![F-Droid Repo](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/fdroid-repo.yml/badge.svg)](https://github.com/OpaclyHQ/Opacly-app/actions/workflows/fdroid-repo.yml)
[![Latest Release](https://img.shields.io/github/v/release/OpaclyHQ/Opacly-app?label=release&color=4D3280&style=flat)](https://github.com/OpaclyHQ/Opacly-app/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/OpaclyHQ/Opacly-app/total?color=0D9488&style=flat)](https://github.com/OpaclyHQ/Opacly-app/releases)
[![License](https://img.shields.io/badge/license-Apache--2.0-10B981?style=flat)](LICENSE.md)

<!-- Platform & Tech Stack Badges -->
![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)
![Min SDK](https://img.shields.io/badge/minSdk-24%20(Android%207.0)-0D9488)
![Target SDK](https://img.shields.io/badge/targetSdk-36%20(Android%2016)-0D9488)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1.0-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-2024.09.00-4285F4?logo=jetpackcompose&logoColor=white)
![Material 3](https://img.shields.io/badge/Material%203-Editorial%20%2B%20Glass-4D3280)
![Room](https://img.shields.io/badge/Room-Schema%20v7-0F766E)
![OpenGL ES 3.0](https://img.shields.io/badge/OpenGL%20ES-3.0%20Shader-10B981)
![TLS 1.3 + PQC](https://img.shields.io/badge/TLS%201.3-X25519MLKEM768-059669)
![Tests](https://img.shields.io/badge/Tests-394%2B%20JVM%20%26%20Compose-10B981)
[![Stars](https://img.shields.io/github/stars/OpaclyHQ/Opacly-app?style=social)](https://github.com/OpaclyHQ/Opacly-app)

<!-- Official Website & Social Channels -->
[![Website](https://img.shields.io/badge/Website-opacly.vercel.app-4D3280?style=for-the-badge&logo=vercel&logoColor=D5F329)](https://opacly.vercel.app)
[![WhatsApp Channel](https://img.shields.io/badge/WhatsApp-Channel-25D366?style=for-the-badge&logo=whatsapp&logoColor=white)](https://whatsapp.com/channel/0029VbCaXxEH5JM7DYf1YF0l)
[![Instagram](https://img.shields.io/badge/Instagram-%40opacly.india-E4405F?style=for-the-badge&logo=instagram&logoColor=white)](https://www.instagram.com/opacly.india)
[![LinkedIn](https://img.shields.io/badge/LinkedIn-OPACLY-0A66C2?style=for-the-badge&logo=linkedin&logoColor=white)](https://www.linkedin.com/company/opacly/)

**[Download Latest APK](https://github.com/OpaclyHQ/Opacly-app/releases/latest)** · **[F-Droid Guide](docs/FDROID_RELEASE_GUIDE.md)** · **[Architecture](ARCHITECTURE.md)** · **[Security](docs/ANDROID_SECURITY_ARCHITECTURE.md)** · **[Report a Bug](https://github.com/OpaclyHQ/Opacly-app/issues)**

</div>

---

## Overview

**OPACLY** is a native **Kotlin + Jetpack Compose** Android application for urban smart parking: live slot discovery, escrow-protected INR bookings, CameraX QR gate verification, thermal-style printable receipts, and role-verified workspaces for **Drivers**, **Parking Operators**, and **Administrators**.

---

## Key Features

### Launch Experience & Visual System
- **Native Liquid Glass Logo Reveal (`LiquidGlassLogoReveal.kt`):** Single-pass OpenGL ES 3.0 fragment shader using a pure-Kotlin TinySDF `512×512` `R16F` field of the OPACLY architectural bay emblem, Snell's-law refraction, 20-sample spectral dispersion, sheen sweep, top-right `SKIP` button once ready, reduced-motion handling, and Compose fallback.
- **Interactive Auth Concierge (`LoginWatcher.kt`):** Stylized portrait and glass quote bubble perched above the Sign In / Register card, reacting to focus, errors, loading, and accessible `48.dp` show/hide password toggles (eyes shut when masked, subtle peek when shown).
- **Editorial & Liquid Glass Dual Theme:**
  - **Light Mode (Default):** `#FAF8F2` canvas, `#FFFFFF` surfaces, `#4D3280` brand purple, `#D5F329` chartreuse, `#0D9488` teal.
  - **Dark Mode:** `#0A0912` / `#090B10` canvas, `#11151F` surfaces, `#6A44BF` purple, `#DCF734` chartreuse, `#10B981` emerald.
- **Typography & Geometry:** `Geist` (headings & numerals), `Inter` (body & controls), `JetBrains Mono` (telemetry, plates, OTPs, receipts) with crisp architectural corners (`6.dp`–`14.dp`).

### Multi-Role Portals (Server-Verified)
| Portal | Capabilities |
| :--- | :--- |
| **Driver** | Explore map (`Mappls SDK` + free `Photon` geocoding fallback), one-tap **Copy Coords** & **Directions**, booking setup, authoritative bookings list with serrated **Thermal Parking Receipt** (`ParkingReceiptDialog.kt`: Save PNG, Save PDF, copy ref & share, optional live entry OTP copy), INR wallet & UPI checkout status tracking, saved vehicle garage (Snackbar undo), biometric lock, legal disclosures, and official channels (WhatsApp, Instagram, LinkedIn). |
| **Operator** | Facility listing management, live availability, booking status tracking, revenue overview, and operator-reviewed dynamic pricing recommendations (`PricingRecommendationService`). |
| **Admin** | Feature-flag controls, user governance, facility oversight, and system telemetry/latency monitoring. |

### Offline-First Data & Hardware
- **CameraX + ZXing QR Gate Scanner:** Live frame decoding (`GateFrameAnalyzer.kt`, `GateCodeDecoder.kt`) with single-flight submission guards (`GateSubmissionGuard.kt`). Gate OTPs are never stored on disk.
- **Room Schema v7 (`opacly_database`):** Account-scoped persistence with explicit migrations (`MIGRATION_3_4` through `MIGRATION_6_7`), integer-paise wallet/escrow ledger reconciliation, and silent 60-second background cache renewal.
- **Resilience & Telemetry:** `CircuitBreaker`, pure-Kotlin `NetworkTelemetry` (W3C `traceparent`, `X-Request-ID`, redacted JSON logs, rolling p50/p95 latency), and reduced-motion-aware transitions.

---

## Automated Push-to-Release Architecture

Every non-skipped push to `main` automatically verifies, versions, builds, and publishes a new GitHub Release via **[.github/workflows/auto-release.yml](.github/workflows/auto-release.yml)** and **[scripts/bump_version.py](scripts/bump_version.py)** — with loop protection and test gating:

```mermaid
flowchart LR
    Push["git push origin main"] --> Guard{"Bot / [skip ci] / chore(release)?"}
    Guard -- "Yes" --> Skip["Skip (no loop)"]
    Guard -- "No" --> Test["Gate: :app:testDebugUnitTest + :app:lintDebug"]
    Test -- "Fail" --> Stop["Stop (no broken release)"]
    Test -- "Pass" --> Bump["scripts/bump_version.py\nSemVer + versionCode + CHANGELOG + Fastlane"]
    Bump --> CommitTag["Commit chore(release): vX.Y.Z [skip ci]\nPush main + tag vX.Y.Z"]
    CommitTag --> Build["R8 assembleRelease + SHA-256 checksum"]
    Build --> Release["Publish GitHub Release (Latest)\napp-release.apk + notes"]
    Release --> FDroid["Trigger fdroid-repo.yml\nRefresh self-hosted F-Droid index"]
```

**Conventional Commit Version Rules:**
| Commit Prefix | SemVer Bump | Example |
| :--- | :--- | :--- |
| `BREAKING CHANGE` / `feat!:` / `fix!:` | **Major** (`X+1.0.0`) | `1.5.2` → `2.0.0` |
| `feat:` / `feat(scope):` | **Minor** (`X.Y+1.0`) | `1.5.2` → `1.6.0` |
| `fix:`, `docs:`, `ci:`, `chore:`, `perf:`, `refactor:` | **Patch** (`X.Y.Z+1`) | `1.5.2` → `1.5.3` |

*Add `[skip release]` or `[skip ci]` to any commit message when you want to push without cutting a new release.*

---

## Security Architecture

- **TLS 1.3 & Hybrid PQC (`X25519MLKEM768`):** Bundles **Conscrypt `2.10.0`** at security provider priority `1` (`minSdk 24+`). `TlsSecurityConfig` enforces TLS 1.3 AEAD suites; `network_security_config.xml` blocks cleartext globally, enables Certificate Transparency (`API 36+`), and avoids static ECDSA P-256 pins ahead of the March 15, 2027 CA rotation deadline.
- **Origin-Locked Networking:** `RetrofitClient` disables redirects, validates the API origin, strips `Authorization` unless `@RequiresSession`, strips Retrofit invocation tags on auth endpoints, sets `Cache-Control: no-store` on `GET`, and attaches CSRF tokens when cookie-backed.
- **Storage & Keystore Agility:** `SecureStorage` encrypts tokens with **AES-256-GCM** in `AndroidKeyStore`. `CryptoAgileKeyManager` restricts keys to **ML-DSA-65** and **ECDSA P-384** (`secp384r1`). Cloud backup and transfer rules exclude encrypted prefs and Room SQLite DBs.
- **Build & Secret Hygiene:** Secrets Gradle Plugin exposes **only** `BACKEND_BASE_URL` to `BuildConfig`. Release signing reads solely from environment variables.
- **Continuous Security Audits:** Weekly endpoint audits via `scripts/verify-api-pqc-tls.sh` ([android-tls-pqc-audit.yml](.github/workflows/android-tls-pqc-audit.yml)) and `TlsPqcSecurityTest`.

See **[Android Security Architecture](docs/ANDROID_SECURITY_ARCHITECTURE.md)** and **[SECURITY.md](SECURITY.md)** for full details and private vulnerability reporting.

---

## Project Structure

```text
app/src/main/java/io/opacly/app/
├── MainActivity.kt              # Edge-to-edge host, deep-link checks, Liquid Glass welcome overlay
├── OpaclyApplication.kt         # Conscrypt provider install & crash metadata handler
├── data/
│   ├── Database.kt              # Room v7 schema, entities, DAOs, migrations 3→7
│   ├── ParkingRepository.kt     # Account-scoped offline cache & sync orchestration
│   ├── BookingCache.kt / BookingSync.kt / FacilitySync.kt / VehicleSync.kt
│   ├── NotificationSync.kt / WalletLedger.kt / WalletSync.kt / GeminiService.kt
│   ├── network/                 # RetrofitClient, TlsSecurityConfig, CircuitBreaker,
│   │                            # NetworkTelemetry, GeocodingService, OpaclyApi, FacilityApi
│   └── security/                # SecureStorage (AES-256-GCM), CryptoAgileKeyManager,
│                                # AndroidBiometricVerifier, BiometricGate, GateCodeDecoder, PasswordPolicy
└── ui/
    ├── ParkingViewModel.kt      # Immutable StateFlow engine & verified session lifecycle
    ├── Screens.kt               # Biometric gate, feature flags banner, AnimatedContent routing
    ├── auth/WelcomeScreen.kt    # Blank-by-default Sign In / Registration + password policy
    ├── components/              # GlassComponents, OpaclyLogo, LiquidGlassLogoReveal,
    │                            # ParkingReceiptDialog, LegalDocuments
    ├── driver/                  # Explore, FacilityDetails, BookingSetup, Bookings, Wallet, Profile
    ├── owner/OwnerPortal.kt     # Operator workspace & pricing approval
    ├── admin/AdminPortal.kt     # Admin controls & telemetry
    ├── scanner/                 # CameraX preview, ZXing decoder, GateSubmissionGuard
    └── theme/                   # Color.kt, Type.kt, Spacing.kt, Theme.kt
```

---

## Local Setup & Commands

**Prerequisites:** JDK 21, Android SDK 36 (minor 1), and the checked-in Gradle wrapper (`.\gradlew.bat` on Windows).

```bash
# 1. Copy public API origin template (no private keys belong in this app)
cp .env.example .env

# 2. Run JVM/Robolectric unit tests, instrumentation compile check, and Android Lint
./gradlew :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:lintDebug

# 3. Build & run connected tests (with one API 24+ device/emulator attached)
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
./gradlew :app:connectedDebugAndroidTest

# 4. Build R8-minified Release APK
./gradlew assembleRelease
```

---

## Distribution (GitHub, F-Droid & Obtainium)

| Channel | How to Install / Status |
| :--- | :--- |
| **GitHub Releases** | Download `app-release.apk` from [Releases (Latest)](https://github.com/OpaclyHQ/Opacly-app/releases/latest) |
| **Obtainium** | Add `https://github.com/OpaclyHQ/Opacly-app` for automatic updates from tagged releases |
| **Self-Hosted F-Droid** | Automated via [fdroid-repo.yml](.github/workflows/fdroid-repo.yml) — activate in ~2 min per [F-Droid Release Guide §4](docs/FDROID_RELEASE_GUIDE.md) |
| **Official F-Droid** | `Apache-2.0` + `foss` flavor (no Mappls/GMS/Firebase) + ABI splits + Fastlane metadata ready — add phone screenshots per [F-Droid Release Guide §3](docs/FDROID_RELEASE_GUIDE.md) |

---

## Documentation Index

| Document | Description |
| :--- | :--- |
| [ARCHITECTURE.md](ARCHITECTURE.md) | Clean Architecture / MVVM layout, Room v7 schema, server-proxied pricing |
| [docs/ANDROID_SECURITY_ARCHITECTURE.md](docs/ANDROID_SECURITY_ARCHITECTURE.md) | TLS 1.3, Conscrypt PQC, keystore policy, live endpoint audits |
| [SECURITY.md](SECURITY.md) | Supported versions & private vulnerability reporting |
| [docs/FDROID_RELEASE_GUIDE.md](docs/FDROID_RELEASE_GUIDE.md) | Official F-Droid, self-hosted repo & Obtainium setup |
| [CHANGELOG.md](CHANGELOG.md) | Append-only semantic release history |
| [RELEASE_NOTES.md](RELEASE_NOTES.md) | Release summaries |
| [docs/rules.md](docs/rules.md) | Engineering, security, and privacy rules |
| [docs/legal/](docs/legal/) | Privacy Policy, Terms, Refund Policy, DPDP Matrix, Third-Party Notices |

---

## Official Channels & Links

- **Website:** [https://opacly.vercel.app](https://opacly.vercel.app)
- **WhatsApp Channel:** [https://whatsapp.com/channel/0029VbCaXxEH5JM7DYf1YF0l](https://whatsapp.com/channel/0029VbCaXxEH5JM7DYf1YF0l)
- **Instagram:** [@opacly.india](https://www.instagram.com/opacly.india)
- **LinkedIn:** [OPACLY on LinkedIn](https://www.linkedin.com/company/opacly/)
- **Source & Issues:** [GitHub Issues](https://github.com/OpaclyHQ/Opacly-app/issues)

---

<div align="center">

Licensed under the **Apache License, Version 2.0** — Copyright © 2026–Present **OPACLY**.
See [LICENSE.md](LICENSE.md) for terms & trademark scope, and [docs/legal/THIRD_PARTY_NOTICES.md](docs/legal/THIRD_PARTY_NOTICES.md) for third-party attributions.

</div>
