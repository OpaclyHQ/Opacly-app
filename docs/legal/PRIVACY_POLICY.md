# OPACLY PRIVACY POLICY
**Effective Date:** July 2026
**Jurisdiction:** Republic of India

At OPACLY, we are committed to protecting the privacy and security of our users (Drivers, Vendors, and Partners). This Privacy Policy outlines how we collect, use, process, and safeguard your information across the OPACLY Smart Parking Ecosystem, our mobile interfaces, and associated APIs.

## 1. Information We Collect
We collect information to provide, maintain, and secure our dual-sided parking marketplace:
* **Account & Identity Data:** Full name, email address, phone number, vehicle license plate numbers, and business details (for vendors, including GSTIN).
* **Financial & Wallet Data:** OPACLY digital wallet balances, top-up histories, and escrow transaction records. Payment processing is securely handled by our PCI-DSS compliant partner (Razorpay); OPACLY does not store raw credit card details.
* **Geospatial & Telemetry Data:** GPS coordinates, location data, and device fingerprinting used specifically for QR-based gate entry/exit verification and out-of-bounds fraud prevention.
* **Platform Usage Data:** Interactions with our AI Copilot (powered by Gemini), search queries, parking history, dispute logs, and IP addresses.

## 2. How We Use Your Information
* **Service Delivery:** To facilitate real-time parking discovery, advance reservations, and automated entry/exit validation.
* **Financial Operations:** To manage our double-ledger escrow system, ensuring funds are held securely and settled accurately upon parking completion.
* **Security & Fraud Prevention:** To block replay attacks, verify physical proximity during QR scanning, and prevent system abuse via device fingerprinting and rate-limiting.
* **AI & Platform Optimization:** To provide intelligent parking recommendations via the OPACLY Smart Parking AI Copilot.

## 3. Data Sharing & Third-Party Integrations
OPACLY does not sell personal data. We share necessary data strictly with authorized service providers:
* **Payment Gateways:** Razorpay for secure fiat processing and wallet top-ups.
* **Mapping Services:** Mappls (MapMyIndia) and OpenStreetMap for geocoding, directions, and proximity matching.
* **AI Processing:** Google Gemini API for natural language assistance (conversation contexts are sanitized and anonymized where possible).
* **Legal Compliance:** With Indian law enforcement or regulatory authorities if legally compelled.

## 4. Data Security
OPACLY employs enterprise-grade security protocols:
* **Encryption:** Passwords are mathematically hashed using a strong memory-hard key derivation function (scrypt). Access is managed via secure, cryptographically random opaque session tokens.
* **Data Masking:** Automated log sanitization strips sensitive fields (OTPs, tokens, keys) before persistence.
* **Zero-Trust Access:** Strict Role-Based Access Control (RBAC) separates Customer, Vendor, and Administrative data planes.

## 5. User Rights & Data Deletion
Users may access, modify, or request deletion of their personal profiles and parking histories by contacting our support team. Financial ledgers (escrow and wallet transactions) may be retained for specific periods to comply with Indian tax and accounting laws.

## 6. Contact Us
For any privacy-related inquiries, data requests, or compliance matters, please contact:
**OPACLY Legal & Compliance**
Email: opacly.main.1@gmail.com

## 7. DPDP Act 2023 Compliance & Data Principal Rights
*(Appended in compliance with the Digital Personal Data Protection Act, 2023 - Republic of India)*

### 7.1 Mandatory Notice & Purpose-Specific Consent (Sections 5 & 6)
All personal data processed by OPACLY (Driver identity, vehicle numbers, GPS proximity for QR entry locks, vendor facility profiles, banking payout identifiers) is gathered solely following explicit, itemized, and unambiguous affirmative consent. Users may review, adjust, or withdraw operational consents at any time via their portal Security & Privacy settings.

### 7.2 Right to Access & Data Portability (Section 11)
Data Principals possess the statutory right to request and export an itemized summary of personal data held across the OPACLY ecosystem. Users can generate and download a comprehensive JSON archive directly through the self-service Data Rights Center.

### 7.3 Right to Correction & Cascaded Account Erasure (Section 12)
Data Principals hold the unconditional right to correct inaccurate data and permanently delete their accounts:
* **Self-Service Deletion:** Drivers and Hosts can trigger permanent account erasure from their respective portals.
* **Cascaded Deletion:** Account deletion automatically withdraws all DPDP consent logs, revokes all active HTTP-only sessions, deletes Firebase credentials, purges user profiles, and unlists active vendor parking slots.
* **Statutory Financial Retention:** In compliance with Section 8(7) of the DPDP Act 2023 and Reserve Bank of India (RBI) payment and tax audit mandates, immutable transaction settlement ledgers are retained for mandatory audit periods and are strictly sealed from commercial operations.

### 7.4 Cryptographic Credential Security
* **Password Hashing:** All passwords are mathematically derived using the `scrypt` key derivation function with 16-byte cryptographically secure random salts and 64-byte key lengths.
* **Timing-Safe Evaluation:** Password verifications are evaluated using constant-time buffer comparisons (`crypto.timingSafeEqual`) to prevent timing side-channel attacks.
* **Password Policy:** Self-service password modifications require minimum 8 characters with mixed uppercase, lowercase, numbers, and special symbols.

### 7.5 Right to Nominate (Section 14)
Data Principals may designate a legal representative or nominee through their portal settings to exercise data rights in the event of death or incapacity.

### 7.6 Right to Grievance Redressal & Designated DPO (Section 13)
OPACLY has designated a dedicated Data Protection Officer (DPO) and Grievance Officer:
* **Officer Designation:** Data Protection Officer & Grievance Redressal Officer
* **Official Compliance Contact:** `opacly.main.1@gmail.com`
* **Grievance Turnaround:** Acknowledged promptly with formal resolution completed within statutory 30-day limits.

