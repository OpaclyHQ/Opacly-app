# OPACLY Validation Rules

- **Spot Availability:** Cannot overbook a spot (handled server-side via SQL constraints / transactions).
- **Wallet Balance:** Booking fails if `total_price > wallet_balance`.
- **Check-in Constraints:** Customer can only check in between `start_time - 15m` and `end_time`.
- **Role Constraints:** Customer cannot access Vendor endpoints. Vendor cannot access Customer wallet.
