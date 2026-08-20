# OPACLY Web-to-App Migration Notes

- **DO NOT** use `window.localStorage` -> Use SecureStorage or MMKV.
- **DO NOT** use browser APIs (`navigator.geolocation`) -> Use native location modules.
- **DO NOT** rely strictly on CSS `backdrop-filter` -> Use native blur views (e.g., `@react-native-community/blur` or `UIVisualEffectView`).
