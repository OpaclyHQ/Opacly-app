# OPACLY Feature Flags

Mobile app should poll `/api/v1/health` or a config endpoint on startup to resolve feature flags.

- `vendor.payouts`: (Boolean) If OFF, hide the "Payouts" tab in the Vendor app and show a "Coming Soon" or empty state fallback.
- `customer.portal`: (Boolean) Controls global access to customer flows.
