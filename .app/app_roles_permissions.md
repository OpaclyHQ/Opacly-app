# OPACLY Roles & Permissions Matrix

| Feature | Guest | Customer | Vendor | Admin |
| :--- | :---: | :---: | :---: | :---: |
| Browse Map | ✓ | ✓ | - | ✓ |
| Book Spot | - | ✓ | - | - |
| Manage Spots | - | - | ✓ | ✓ (Global) |
| Scan QR | - | - | ✓ | - |
| View System Health | - | - | - | ✓ |
| Withdraw Funds | - | - | ✓ | - |
| Adjust Global Commission | - | - | - | ✓ |

**Notes:**
- **Ownership:** Vendors can only edit their own spots and view their own bookings.
- **Session:** Verified natively via Firebase UID + Server-side RBAC validation on every request.
