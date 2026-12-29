# OPACLY - Product Requirements Document (PRD)

## Product
**Overview:** OPACLY is a next-generation smart parking management platform designed to connect consumers with parking vendors seamlessly.
**Vision:** Eliminate fragmented parking experiences through a centralized, transparent, and responsive digital ecosystem.
**Problem Statement:** Parking spaces are underutilized, opaque in pricing, and lack unified discovery and settlement layers.
**Product Goals:** Provide a robust, real-time escrow, booking, and discovery platform that ensures trust between operators and consumers.
**Current Product Stage:** Pilot Readiness.
**MVP Scope:** Core authentication, vendor/customer/admin portals, interactive map discovery, secure wallet-based booking, automated escrow, and commission settlement.
**Explicit Non-Goals:** Full hardware IoT boom-barrier integration (reserved for Phase 6), automated license plate recognition (ALPR), immediate nationwide scaling.

## Users
### Customer
- **Goals:** Discover, book, and securely pay for parking spaces.
- **Permissions:** Manage personal wallet, create bookings, view history.
- **Workflows:** Map discovery → Wallet Top-up → Booking Creation → Checkout.
- **Pain Points:** Hidden fees, uncertain spot availability, complicated payment methods.

### Vendor (Parking Operator)
- **Goals:** Monetize empty spots, manage active bookings, and receive stable payouts.
- **Permissions:** Create/manage parking spots, view occupancy, process settlements.
- **Workflows:** Dashboard Overview → Spot Management → Settlement Processing.
- **Pain Points:** Unreliable payments, double-bookings, lack of visibility into occupancy.

### Admin
- **Goals:** Oversee platform health, enforce security, resolve disputes, and configure economics.
- **Permissions:** Full RBAC, system monitoring, feature flags, commission adjustments, security overrides.
- **Workflows:** Security Logs → System Health → Commission Tweak → User Management.
- **Pain Points:** Platform anomalies, undetected crashes, dispute resolution bottlenecks.

## Core Features
- **Authentication:** IMPLEMENTED
- **Customer Portal:** IMPLEMENTED
- **Vendor Portal:** IMPLEMENTED
- **Admin Portal:** IMPLEMENTED
- **Parking Discovery:** IMPLEMENTED
- **Maps:** IMPLEMENTED (via Mappls & Leaflet)
- **Booking:** IMPLEMENTED
- **Payment:** IMPLEMENTED
- **Wallet / Escrow:** IMPLEMENTED
- **Settlement:** IMPLEMENTED
- **Commission:** IMPLEMENTED
- **Notifications:** IMPLEMENTED (System + Email)
- **Monitoring:** IMPLEMENTED
- **Disaster Recovery:** IMPLEMENTED (Snapshot Rules & Immutable Logs)
- **Feature Flags:** IMPLEMENTED
- **PWA/Offline Functionality:** IMPLEMENTED
- **Hardware IoT Integration:** PLANNED
- **Automated License Plate Recognition:** PLANNED

## Business Model & Commission Model
- **Commission Concept:** OPACLY charges a configurable vendor commission on every successful booking.
- **Range:** Currently defaults to 5.0%, configurable between 0% and 100% via Admin settings.
- **Tracking:** Each settlement transaction accurately tracks:
  - `gross_amount`
  - `commission_amount` (OPACLY's cut)
  - `net_amount` (Vendor's payout)
  - `status` (e.g., 'settled')
- **Status:** Payment settlement backend processing is production-live (`/api/v1/settlements/process`).

## Acceptance Criteria
- **Auth:** All sessions must leverage secure HTTP-only cookies paired with strict CSRF verification.
- **Booking:** Concurrent booking attempts for the same spot must strictly fail or queue properly.
- **Settlement:** The sum of `commission_amount` and `net_amount` must precisely equal `gross_amount` with zero floating-point errors.
- **Resilience:** The application must survive momentary network drops and sync pending offline requests to the cloud upon reconnection.

## DPDP Act 2023 Compliance & Credential Lifecycle Requirements
*(Appended in accordance with DPDP Act 2023 & Security Standards)*

### 1. Credential Security & Password Hashing
- **Cryptographic Hashing:** Every stored password must be derived via memory-hard `Argon2id` (RFC 9106: `64 MiB` memory, `3` iterations, `4` lanes, 16-byte cryptographically secure random salt, 32-byte hash output, `$argon2id$` PHC encoding) and verified in constant time to prevent timing side-channel attacks. Legacy password hashing algorithms are prohibited.
- **Complexity Enforcement:** Centralized validation via `validatePasswordStrength` requiring minimum 8 characters with uppercase, lowercase, numbers, and symbols.
- **Self-Service Modification:** Dedicated password change workflows provided across Customer (`CustomerSecurityPrivacyView`), Vendor (`VendorSecurityPrivacyView`), and Admin (`AdminSecurity`) portals with immediate backend synchronization (`/api/v1/auth/user/change-password` and `/api/v1/auth/admin/change-password`).

### 2. User Account Deletion & Cascading Erasure (DPDP Section 12)
- **Self-Service Erasure:** Data Principals retain the unconditional right to erase their account from portal settings upon explicit `"DELETE"` confirmation.
- **Cascading Workflow:** Invocation of `/api/v1/auth/user/delete-account` atomically:
  1. Revokes active DPDP consents (`WITHDRAWN`) in `dpdp_consent_logs`.
  2. Resolves Right to Erasure in `dpdp_data_rights_requests` as `RESOLVED`.
  3. Purges active sessions from `active_sessions`.
  4. Deletes nomination records (`dpdp_nominations`) and inquiry submissions.
  5. Deletes Firebase Auth client credentials via `deleteUser`.
  6. De-lists and deactivates active vendor parking bays.
  7. Clears authentication cookies (`opacly_session`, `csrf_token`).
  8. Seals closed financial escrow ledgers strictly for statutory RBI tax compliance (DPDP Section 8(7)).

### 3. Data Principal Rights Matrix
- **Data Access & Portability (Section 11):** Structured machine-readable JSON data export via `/api/v1/privacy/export-data`.
- **Grievance Redressal (Section 13):** Direct complaint filing to Data Protection Officer (`opacly.main.1@gmail.com`) with 30-day statutory SLA.
- **Right to Nominate (Section 14):** Nominee designation pipeline via `/api/v1/privacy/nomination`.
