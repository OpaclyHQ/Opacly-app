# OPACLY Payment & Commission Architecture

## Settlement Architecture
The platform operates a marketplace model where OPACLY acts as the intermediary between Customers and Vendors.

- **Customer Payment:** Processed via external gateways (handled by the external proxy backend).
- **Escrow:** Funds are held in escrow until the booking is fulfilled.
- **Settlement Execution:** The BFF (`server.ts`) exposes a `/api/v1/settlements/process` endpoint to record finalized transactions locally for audit purposes.

## Commission Model
- **Gross Amount:** The total amount paid by the Customer.
- **OPACLY Commission:** A configurable percentage (default 5.0%) deducted from the Gross Amount.
- **Vendor Net Amount:** The final payout received by the Vendor.
- **Mathematical Enforcement:** The application strictly enforces that `commission_amount` + `net_amount` exactly equals the `gross_amount`.

## Admin Configuration
- Commission percentages are centrally managed by Administrators.
- Changes to the commission percentage are logged in the `admin_audit_logs` table.

## Idempotency
- **Duplicate Protection:** The settlement process verifies if a `booking_id` already exists in the `settlements` table before inserting, preventing double payouts.

*(Note: Actual fund transfers rely on third-party payment gateways integrated via the external Python backend. The local system manages the accounting ledger and commission calculations).*
