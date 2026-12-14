# OPACLY Data Processor Inventory
**(Last Updated: August 2026)**

This register documents all third-party entities processing personal data on behalf of OPACLY, maintained for compliance with the DPDP Act 2023.

| Processor / Data Fiduciary | Purpose | Data Categories | Country / Region | Contractual / DPA Status | Retention Policy | Deletion Mechanism | Security Controls |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Google Cloud (Firebase/GCP)** | Cloud Hosting & Database | Profile, Booking, Telemetry | India (asia-south1) | Signed DPA (Standard Clauses) | Life of account + 30 days | API automated cascade | AES-256 encryption at rest |
| **Google Maps Platform** | Location validation & mapping | Geolocation, Addresses | Global / Transfer subject to SCCs | Standard Google Terms | Transient processing | Real-time transient | HTTPS/TLS transit only |
| **Google Gemini API** | AI-assisted search & support | Search queries, Support chats | Global / Transfer subject to SCCs | Enterprise Terms | Zero Data Retention (Opt-out active) | API automated | Encrypted transit |
| **Razorpay / Stripe** | Escrow & Payment Processing | Financial details, Transactions | India | RBI Compliant PA/PG | Required by RBI (7+ years) | User-initiated request | PCI-DSS Level 1 |
| **SendGrid / Postmark** | Transactional Communications | Emails, Names | US / Global | Signed DPA | 30 days log retention | Log rotation | TLS Encryption |
| **Microsoft Clarity** | Telemetry & Analytics | Session IDs, Anonymized Interactions | Global | DPA (Anonymized) | 30 days | Automated purge | Masked PII at source |

*Note on International Transfers:* While OPACLY hosts its primary database in India, certain service providers (e.g., Google Maps, SendGrid, Clarity) process data globally. Under the DPDP Act 2023, transfers to foreign jurisdictions are permitted unless explicitly restricted by the Central Government. We verify standard contractual clauses (SCCs) for all processors outside India.
