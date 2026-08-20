# OPACLY Mobile Architecture

- **Framework:** React Native (Expo) or Native (SwiftUI/Kotlin).
- **State Management:** Zustand, Redux, or native equivalents.
- **Network:** REST API client with cookie management or token injection.
- **Offline Storage:** SQLite (Expo SQLite / Room / CoreData) or MMKV for fast key-value pairs.
- **API Gateway:** Proxies requests to `https://api.opacly.com/v1`.
