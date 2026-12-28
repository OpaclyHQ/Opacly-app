# OPACLY Android Architecture Documentation

This document describes the architectural layout, data flow mechanisms, security boundaries, and local cache schema of the **OPACLY** smart parking Android application (`io.opacly.app`).

---

## Architectural Overview

OPACLY follows **Clean Architecture** with **MVVM (Model-View-ViewModel)** in **Kotlin** and **Jetpack Compose** (Material 3, edge-to-edge).

```text
+-------------------------------------------------------------------+
|                        PRESENTATION LAYER                         |
|                                                                   |
|  MainActivity (LiquidGlassWelcomeOverlay + deep-link validation)  |
|  Screens / Driver / Owner / Admin / Welcome / QR Scanner          |
|                              ^                                    |
|                              | (Observes immutable StateFlow)     |
|                              v                                    |
|                ParkingViewModel (State Engine)                    |
+-------------------------------------------------------------------+
                               ^
                               | (Calls actions & sync flows)
                               v
+-------------------------------------------------------------------+
|                           DATA LAYER                              |
|                                                                   |
|           ParkingRepository + Domain Sync Coordinators            |
|     (BookingSync, WalletSync, FacilitySync, VehicleSync,          |
|      NotificationSync, WalletLedger, BookingCache)                |
|               /                               \                   |
|              v                                 v                  |
|      Local Cache (Room v7)           Remote API (Retrofit/OkHttp) |
|      (Database.kt)                   (RetrofitClient + Conscrypt) |
+-------------------------------------------------------------------+
```

---

## Package Layout (`app/src/main/java/io/opacly/app/`)

- **`MainActivity.kt`**: Configures edge-to-edge insets, validates `opacly://login` deep links (ignoring query claims), serves biometric verification prompts, enforces `FLAG_SECURE` when biometric lock is enabled, and hosts `LiquidGlassWelcomeOverlay` above `AppNavigation`.
- **`OpaclyApplication.kt`**: Installs bundled Conscrypt `2.10.0` at security provider priority `1` and configures safe crash metadata handling.
- **`data/`**:
  - `Database.kt`: Room SQLite v7 schema (`opacly_database`), DAOs, and migrations (`MIGRATION_3_4` through `MIGRATION_6_7`).
  - `ParkingRepository.kt`: Single account-scoped entry point coordinating local persistence and remote sync.
  - `BookingCache.kt` & `BookingSync.kt`: Server-confirmed reservations, idempotent replay attempts (`BookingAttempt`), and gate transition verification. Gate proofs/OTPs are never stored on disk.
  - `WalletLedger.kt` & `WalletSync.kt`: Integer-paise reconciliation, escrow holds/releases/refunds, and durable checkout intents (`WalletTopUp`).
  - `FacilitySync.kt`, `VehicleSync.kt`, `NotificationSync.kt`: Authoritative catalog, garage, and inbox synchronization.
  - `GeminiService.kt`: Validates server-proxied pricing recommendations (`PricingRecommendationService`); legacy AI chat endpoints are removed.
  - **`network/`**:
    - `RetrofitClient.kt`: Origin-locked, redirect-disabled HTTPS client with cookie jar, CSRF injection, `Cache-Control: no-store` on `GET`, and strict `@RequiresSession` bearer gating.
    - `TlsSecurityConfig.kt`: Conscrypt TLS 1.3 AEAD connection specs and system trust anchor enforcement.
    - `CircuitBreaker.kt` & `NetworkTelemetry.kt`: Resilience protection, W3C `traceparent`, `X-Request-ID`, rolling p50/p95 latency, and redacted JSON logging.
    - `GeocodingService.kt`: Free Photon (`photon.komoot.io`) geocoding fallback when Mappls is unavailable.
    - `DeviceConnectivity.kt`, `OpaclyApi.kt`, `FacilityApi.kt`, `ServerSignIn.kt`.
  - **`security/`**:
    - `SecureStorage.kt`: `AES-256-GCM` encrypted token storage backed by `AndroidKeyStore`.
    - `CryptoAgileKeyManager.kt`: `ML-DSA-65` and `ECDSA P-384` key generation policy.
    - `AndroidBiometricVerifier.kt`, `BiometricGate.kt`, `GateCodeDecoder.kt`, `PasswordPolicy.kt`.
- **`ui/`**:
  - `ParkingViewModel.kt`: Central immutable `StateFlow` state engine with silent 60-second background cache renewal while online and unlocked.
  - `Screens.kt`, `AdminControls.kt`, `InboxState.kt`, `NotificationInbox.kt`.
  - `auth/WelcomeScreen.kt`: Blank-by-default Sign In & Registration with live password policy checklist and policy acceptance checks.
  - `components/`: `GlassComponents.kt`, `OpaclyLogo.kt`, `LiquidGlassLogoReveal.kt` (OpenGL ES 3.0 + TinySDF), `ParkingReceiptDialog.kt` (thermal receipt modal), `LegalDocuments.kt`.
  - `driver/`: `DriverPortal.kt`, `DriverExploreScreen.kt`, `FacilityDetails.kt` (with validated coordinate copy & directions), `BookingSetupScreen.kt`, `BookingVehiclePicker.kt`, `DriverBookingsScreen.kt`, `DriverWalletScreen.kt`, `DriverProfileScreen.kt`, `ExploreLocation.kt`, `ExploreMapHost.kt`, `MapplsSurface.kt`.
  - `owner/OwnerPortal.kt` & `admin/AdminPortal.kt`.
  - `scanner/`: `QrScannerScreen.kt`, `GateCameraPreview.kt`, `GateFrameAnalyzer.kt`, `GateSubmissionGuard.kt`, `CameraPermission.kt`.
  - `theme/`: `Color.kt`, `Type.kt`, `Spacing.kt`, `Theme.kt`.

---

## Core Room v7 Cache Schema

| Entity | Table | Purpose |
| :--- | :--- | :--- |
| `ParkingListing` | `parking_listings` | Account-scoped or public parking slot metadata, coordinates, rates, and availability. |
| `FacilityRecord` | `facility_catalog` | Confirmed server catalog entries keyed by `(accountId, role, serverId)`. |
| `Booking` | `bookings` | Reservations, server version/IDs, payment status, and escrow display state (gate OTPs scrubbed). |
| `BookingAttempt` | `booking_attempts` | Durable idempotency keys and replay metadata for booking/gate mutations. |
| `Vehicle` | `vehicles` | Account-scoped registered vehicles (`Car`, `SUV`, `Bike`). |
| `WalletAccount` | `wallet_accounts` | Confirmed integer-paise available/held balances and optimistic version. |
| `WalletTopUp` | `wallet_topups` | Unresolved checkout intent persisted without checkout URLs or credentials. |
| `WalletTransaction` | `wallet_transactions` | Confirmed ledger entries (`CREDIT`, `DEBIT`, `ESCROW_HOLD`, `ESCROW_RELEASE`, `REFUND`). |
| `NotificationItem` | `notifications` | Account-scoped alerts and transaction notifications (without private OTP bodies). |
| `UserProfile` | `user_profiles` | Cached profile identity, active role, and biometric preference. |

---

## Server-Proxied Pricing Recommendations

Android calls the configured backend origin through authenticated Retrofit. Provider credentials, quotas, and prompts remain strictly on the server. AI Chat / Copilot is not exposed in the Driver navigation.

Pricing recommendations require operator review of an INR hourly rate and rationale. The client validates server recommendation ID, facility identity, strong version, ₹1 to ₹10,000 bounds, and expiry within 15 minutes before sending a conditional `PUT /api/v1/spots/{id}` with `If-Match` and `Idempotency-Key`. Only a confirmed response with a new strong ETag updates Room.
