# OPACLY App Navigation

## Navigation Patterns
- **Customer:** Bottom Tab Navigation (Map, Bookings, Wallet, Profile).
- **Vendor:** Bottom Tab Navigation (Dashboard, Spots, Scanner, Payouts, Profile).
- **Admin:** Drawer/Sidebar Navigation due to high information density.

## Deep-Link Behavior
- `opacly://booking/:id` -> Opens specific booking receipt.
- `opacly://wallet` -> Opens wallet view.
- `opacly://vendor/checkin` -> Opens QR scanner.

## Screen Routing Rules
- All protected screens must verify session tokens before rendering.
- Offline navigation is allowed for cached views (e.g., past bookings), but attempting new bookings while offline adds to the Offline Queue or blocks the action if critical (e.g., payment).
