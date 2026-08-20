# OPACLY Authentication

- **Provider:** Firebase Auth (Client-Side).
- **Session:** Firebase ID token is sent to backend `/api/v1/auth/session` to mint an `HttpOnly` cookie (`opacly_session`).
- **Logout:** Call `/api/v1/auth/logout` and `firebase.auth().signOut()`.
- **Mobile Caveat:** Mobile environments may need to manage cookie jars manually depending on the networking library (e.g., fetch, axios, Alamofire, OkHttp).
