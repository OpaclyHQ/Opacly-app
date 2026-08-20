# OPACLY App User Flows

## Customer Booking Flow
1. **Start:** User opens app, sees map centered on location.
2. **Search/Select:** User taps a map marker or searches an address.
3. **Spot Details:** Bottom sheet expands with pricing and slots.
4. **Checkout:** User selects duration.
5. **Payment Validation:** App checks Wallet balance. If insufficient, prompts top-up.
6. **Success:** Booking confirmed, QR code generated.
7. **Failure:** Offline -> Queue for sync if safe, or show error if payment requires immediate network.

## Vendor Check-in Flow
1. **Start:** Vendor taps "Scanner" tab.
2. **Scan:** Camera reads customer QR code.
3. **Validation:** App requests backend to verify booking ID.
4. **Success:** Status updates to "Active", customer gets notification.

## Authentication Flow (Vendor)
1. **Start:** Vendor selects "Phone Portal".
2. **Input:** Enters +91 phone number.
3. **OTP:** reCAPTCHA verifies, SMS sent.
4. **Verification:** Enter 6-digit code.
5. **Success:** Firebase token exchanged for HTTP-only cookie session.
