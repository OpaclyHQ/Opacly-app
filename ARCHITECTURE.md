# OPACLY Architecture Documentation

This document describes the architectural layout, patterns, data flow mechanisms, and design decisions of the **OPACLY** smart parking application.

---

## 🏛️ Architectural Overview

OPACLY utilizes **Clean Architecture** combined with **Model-View-ViewModel (MVVM)** to enforce a clean separation of concerns, testability, and high maintainability. The codebase is entirely built in **Kotlin** and utilizes **Jetpack Compose** for a modern, fluid user interface.

```
+-----------------------------------------------------------+
|                    PRESENTATION LAYER                     |
|                                                           |
|             Jetpack Compose Views (Screens.kt)            |
|                             ^                             |
|                             | (Observes state via Flows)  |
|                             v                             |
|              ParkingViewModel.kt (State Engine)           |
+-----------------------------------------------------------+
                              ^
                              | (Calls actions & fetches data)
                              v
+-----------------------------------------------------------+
|                        DATA LAYER                         |
|                                                           |
|              ParkingRepository.kt (Single Source)         |
|               /                               \           |
|              v                                 v          |
|      Local Cache (Room DB)             Remote API (OkHttp) |
|      (Database.kt)                     (GeminiService.kt)  |
+-----------------------------------------------------------+
```

---

## 📂 Structural Package Layout

The source code is organized into clean package modules reflecting their technical responsibilities:

* **`io.opacly.app`**
  * `MainActivity.kt`: The main system launcher activity. Configures edge-to-edge system insets, parses incoming deep-link intents (`opacly://`), and boots the navigation graph.
  * **`data/`**
    * `Database.kt`: Contains definitions for the Room SQL Database, schema entities, and Data Access Objects (DAOs).
    * `ParkingRepository.kt`: Orchestrates the flow of data between the local DB cache and the network client, handling pre-populations of mock data on first boot.
    * `GeminiService.kt` validates structured Copilot and pricing responses from the authenticated platform API.
    * **`security/`**
      * `SecureStorage.kt`: Encapsulates sensitive preferences (biometric configurations, tokens, offline logs) safely on device.
  * **`ui/`**
    * `ParkingViewModel.kt`: The central state engine of the app. Exposes immutable `StateFlow` structures representing listings, wallet statements, user profiles, feature flags, and active bookings.
    * `Screens.kt`: The entire visual layout representing each view state (Welcome Screen, Driver Profile, Driver Wallet, Admin Portal, Owner Portal, Interactive Map, and Chat Interface).
    * **`theme/`**
      * `Color.kt`: Defines official brand theme color constants.
      * `Theme.kt`: Implements the Material Design 3 `ColorScheme` configurations supporting Light and Dark modes.

---

## 💾 Core Room Data Cache Schema

The local SQLite cache acts as the single source of truth for offline operational support:

1. **`UserProfile`**: Stores cached driver profile metrics, email addresses, active balances, and biometric states.
2. **`ParkingListing`**: Houses information regarding slot location, naming, rating, and real-time prices.
3. **`Booking`**: Logs parking reserves, entry/exit cryptographic OTPs, status values (PENDING, ACTIVE, CANCELLED), and financial allocations.
4. **`WalletTransaction`**: Represents wallet ledger changes (CREDIT, DEBIT, ESCROW_HOLD, ESCrow_RELEASE).
5. **`NotificationItem`**: Stores transaction and network status notifications.

---

## Copilot and pricing

Android calls the configured FastAPI origin through authenticated Retrofit. Provider credentials, quotas and prompts for the model belong on the server. The app sends only the user's message and mode for chat. Grounded Places remains unavailable.

The client expects `POST /api/v1/ai/chat` and `POST /api/v1/listings/{id}/pricing-recommendation`. Backend revision `f071169` lacks both proxy routes and the feature flag endpoint. Until those are deployed, the features stay unavailable.

Pricing requires operator review of an INR hourly rate and rationale. The app checks a server recommendation ID, facility identity, strong version, ₹1 to ₹10,000 bounds and an expiry within 15 minutes. Approval rechecks identity and facility detail before a conditional `PUT /api/v1/spots/{id}` with `If-Match` and `Idempotency-Key`. FastAPI must enforce the same checks atomically. Only a confirmed response with a new strong ETag updates Room.
