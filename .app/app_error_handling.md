# OPACLY Error Handling

- **Network Error:** Handled by `RecoveryManager`. App attempts exponential backoff retries.
- **Circuit Breaker:** If API repeatedly fails, circuit opens and UI informs the user ("Service temporarily unavailable").
- **User Messages:** Raw errors (e.g., SQL constraints) are never shown to users. They are mapped to user-friendly messages ("Insufficient wallet balance").
