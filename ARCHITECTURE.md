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
    * `GeminiService.kt`: OkHttp client executing raw REST API calls directly to Google Generative AI beta endpoints securely.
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

## 🤖 Gemini AI Integration Flow

The application interfaces directly with Google Generative AI REST endpoints to query specialized LLMs without high-latency SDK footprints:

1. **Routing Strategy**:
   - **Low-Latency Mode**: Routes conversational user prompts to the highly efficient `gemini-3.5-flash` model.
   - **High-Thinking Mode**: Queries the `gemini-3.1-pro-preview` model, requesting deep logical reasoning or complex structural calculations.
   - **Search Grounding Mode**: Enables Google Search & Maps Grounding capabilities on the model, returning location-aware references.
2. **REST Execution**:
   - Requests are configured inside `GeminiService` using raw `JSONObject` construction.
   - Sent via an `OkHttp` client with strict `60s` read and write timeouts to prevent connection drops during long-running reasoning phases.
   - Parses the returned response JSON on `Dispatchers.IO` to extract the final generated text before passing it to the Presentation Flow.
