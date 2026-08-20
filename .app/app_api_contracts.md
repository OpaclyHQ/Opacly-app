# OPACLY API Contracts

Base URL proxy: `/api/v1`

## Health & System
- `GET /api/v1/health` -> Returns system status.

## Auth
- `POST /api/v1/auth/session` -> Exchanges Firebase token for session cookie.
- `POST /api/v1/auth/logout` -> Clears session.

## Customer
- `GET /api/v1/spots` -> Fetch nearby spots.
- `POST /api/v1/bookings` -> Create a booking (deducts from wallet).
- `GET /api/v1/wallet/balance` -> Get wallet balance.

## Vendor
- `GET /api/v1/vendor/spots` -> Fetch vendor's spots.
- `POST /api/v1/vendor/spots` -> Add a spot.
- `POST /api/v1/bookings/:id/checkin` -> Activate a booking.

*Mobile apps must handle cookies natively, or adapt the backend to issue Bearer tokens if cookies are unsupported in the HTTP client.*
