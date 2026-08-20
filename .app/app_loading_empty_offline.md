# OPACLY Loading & Offline

- **Initial Load:** Splash screen remains until Firebase Auth resolves and feature flags are fetched.
- **Offline Behavior:** 
  - Reads rely on local IndexedDB (or SQLite/Realm on mobile).
  - Writes (like changing profile name) are queued.
  - Critical writes (Booking, Payment) throw immediate errors if offline.
