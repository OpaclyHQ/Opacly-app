# OPACLY TERMS AND CONDITIONS
**Effective Date:** July 2026
**Jurisdiction:** Republic of India

Welcome to OPACLY. By accessing or using our Smart Parking Ecosystem, web portals, or APIs, you agree to be bound by these Terms and Conditions.

## 1. Platform Overview
OPACLY is an enterprise-grade cloud marketplace connecting drivers seeking parking ("Customers") with property owners listing parking inventory ("Vendors"). OPACLY provides the technological infrastructure—including real-time mapping, double-ledger escrow payments, and cryptographic QR validations—but does not own or operate physical parking real estate.

## 2. User Accounts & Security
* You must provide accurate, current information during registration.
* You are responsible for safeguarding your credentials, OTPs, and JWT session tokens.
* Accounts are role-based (Customer or Vendor). Attempting to spoof roles, manipulate administrative endpoints, or bypass rate-limiting constraints will result in immediate account termination.

## 3. Digital Wallet & Escrow Payments
* **INR Currency:** All transactions within OPACLY are conducted in Indian Rupees (₹).
* **Wallet Top-ups:** Users may add funds to their OPACLY digital wallet via integrated payment gateways (e.g., Razorpay).
* **Escrow Mechanism:** Upon creating a reservation, the estimated parking fee is deducted from your wallet and held in a secure `ESCROWED` state. Funds are legally settled to the Vendor only upon successful exit scan (`COMPLETED`) or administrative dispute resolution.
* **Vendor Payouts:** Vendors accrue earnings in their digital wallets, which are subject to periodic settlement to registered bank accounts.

## 4. QR Validation & Telemetry
* OPACLY utilizes cryptographic QR codes for physical entry/exit validation.
* **Fraud Prevention:** Scanning a QR code requires your device's GPS telemetry to match the physical coordinates of the parking lot. GPS spoofing, coordinate manipulation, or QR replay attacks are strictly prohibited and actively monitored.

## 5. Vendor Obligations
* Vendors must provide accurate facility data (hourly rates, EV capabilities, clearance heights).
* Vendors must honor accepted reservations. Repeated failure to accommodate valid OPACLY reservations may result in delisting.

## 6. Intellectual Property
All platform architecture, frontend React components, FastAPI backend structures, database schemas, visual UI tokens (Liquid Glass design system), and branding are the exclusive proprietary property of OPACLY (Founder: Subrat Malik). Reverse engineering, unauthorized cloning, commercial resale, or utilizing OPACLY code for AI/ML model training is strictly prohibited under Indian and International Copyright Law.

## 7. Limitation of Liability
OPACLY is provided "AS IS". We are not liable for vehicle damage, theft, or personal injury occurring at a Vendor's physical parking facility. Any physical disputes must be resolved directly with the property owner.

## 8. Governing Law
These Terms shall be governed by and construed in accordance with the laws of the Republic of India. Exclusive jurisdiction for any disputes lies with the competent courts of India.

**Contact Information:**
Email: opacly.main.1@gmail.com

## 9. DPDP Act 2023 Compliance & Account Lifecycle
*(Appended in compliance with the Digital Personal Data Protection Act, 2023)*
* **Data Principal Rights:** Users retain the absolute right to manage consent, request structured data exports, correct inaccuracies, and trigger irrevocable account erasure under Section 12 of the DPDP Act 2023.
* **Account Erasure:** Executing an account erasure request cascades through all active databases, revoking authentication credentials, sessions, and listings. Financial settlement records remain sealed under mandatory RBI statutory retention requirements (Section 8(7) DPDP Act).
* **Credential Security:** All account passwords are protected using `Argon2id` password hashing with random 16-byte salts. OPACLY enforces strict password complexity standards across all user tiers.
* **Grievance Redressal:** Disputes regarding personal data may be escalated directly to the OPACLY Data Protection Officer at `opacly.main.1@gmail.com` with statutory 30-day resolution adherence.

