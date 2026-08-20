# OPACLY App Screens Inventory

## Customer Screens
- **Map Discovery (Home):**
  - **Purpose:** Find parking.
  - **Data:** Geolocation, map markers, cluster data.
  - **API:** `GET /api/v1/spots`
  - **States:** Map loading, no spots nearby, offline mode.
- **Booking Checkout:**
  - **Purpose:** Finalize time and pay.
  - **Components:** Time picker, wallet balance check, confirm button.
- **QR Ticket:**
  - **Purpose:** Display active booking code.
  - **Components:** QR Code, timer, location info.

## Vendor Screens
- **Dashboard:**
  - **Purpose:** High-level metrics.
  - **Data:** Total earnings, escrow balance, occupancy.
- **Scanner:**
  - **Purpose:** Check-in customers.
  - **Components:** Camera view, manual code entry fallback.
  - **API:** `POST /api/v1/bookings/:id/checkin`

## Common Screens
- **Login/Register:**
  - **Purpose:** Authentication via Email or Phone OTP.
  - **Components:** Glassmorphism forms, reCAPTCHA integration.
