# OPACLY Forms & Validation

## Authentication (Login/Register)
- **Phone:** Regex `^\+?[1-9]\d{1,14}$` (E.164 format).
- **Email:** Standard email regex.
- **Password:** Min 8 chars, 1 uppercase, 1 number.

## Vendor Spot Creation
- **Name:** string, required.
- **Address/City:** string, required.
- **Price Per Hour:** numeric, required, min > 0.
- **Total Slots:** numeric, required, min >= 1.

## Booking Checkout
- **Duration (Hours):** numeric, required, min >= 1.
- **Total Cost:** Auto-calculated (Price * Duration).

*Backend schemas (Zod/Drizzle) enforce these limits server-side.*
