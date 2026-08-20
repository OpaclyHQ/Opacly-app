# OPACLY Security

- **RBAC:** Roles (admin, vendor, customer) are enforced strictly on the backend API Gateway.
- **CSRF:** Native apps do not strictly need CSRF tokens for internal HTTP clients, but if using WebViews or shared networking code, double-submit cookie headers (`x-csrf-token`) must be passed.
- **Data Storage:** Mobile apps must use secure storage (Keychain / Keystore) for caching sensitive profile data. Firebase Auth natively handles token security.
