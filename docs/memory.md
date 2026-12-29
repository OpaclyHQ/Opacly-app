# OPACLY - Canonical AI Memory

## Current State
- **Current Architecture:** React 18 (Vite) frontend, Cloudflare Worker API Gateway / Node.js BFF proxy backend, SQLite (Local/Preview) / PostgreSQL (Prod). Secured via Firebase Auth + HTTP-only sessions, custom double-submit CSRF, and strict Role-Based Access Control (RBAC).
- **Current Product Phase:** Phase 2 (Pilot).

## Important Decisions
- **Database Fallback:** The production setup falls back to SQLite gracefully with a warning if PostgreSQL environment variables are missing. This aids preview deployments but must be monitored for true production scaling.
- **BFF Proxy Pattern:** Core marketplace APIs (bookings, spots) are proxied to an external backend (e.g., Railway) to hide API keys and enforce server-side validation.
- **Repository Hygiene:** Strictly enforcing the "No Root Pollution" rule; all temporary scripts and patches must be cleared from the root `/` directory.

## Completed Work
- Implemented Disaster Recovery architecture (Immutable Logs, Admin DR UI, `SNAPSHOT_RULES.md`).
- Implemented core MVP portals (Admin, Vendor, Customer).
- Validated external Mappls integration for location discovery.
- Fully implemented DPDP Act 2023 compliance infrastructure (Consent logging, Data Rights Center, Grievance logging).
- Integrated offline resilience (Service Worker + IndexedDB) and circuit breakers.
- Cleared root directory of temporary AI script artifacts.

## Unresolved Issues & Known Risks
- **DPDP Cascading Erasure:** Right to Erasure requests currently require a cron worker implementation to execute full cascading deletions of user data across the system.
- **External Proxy Dependency:** Core settlement and booking functionalities strictly rely on the external backend. Network anomalies here could bottleneck operations despite local offline queues.

## Recent Fixes
- Consolidated and cleaned repository root to enforce `AGENTS.md` hygiene rules.
- Rectified technical inaccuracies in privacy policies regarding hashing algorithms (standardized on `Argon2id`) and token types (opaque session tokens).

## Current Roadmap & Next Tasks
- Proceed with Phase 2 Pilot testing.
- Address unresolved automated cascading deletions for DPDP compliance.
- Await feature requests or bug reports from real-world load testing.

## Known Mistakes to Avoid
- **Never Invent Business Data:** Do not fabricate emails, reviews, revenue numbers, or locations.
- **Do Not Modify Root Directory:** Always keep temporary files in `/scripts` or `/logs` and delete them after use.
- **Do Not Update Docs to Match Ideals:** Document ONLY what the code actually does (e.g., admitting the SQLite fallback exists instead of claiming a hard fail).

## Completed DPDP Act 2023 & Password Security Implementation
*(Appended in accordance with DPDP Act 2023 Guidelines)*
- **Password Hashing & Constant-Time Security:** Standardized password hashing exclusively on memory-hard `Argon2id` (RFC 9106: `64 MiB` memory, `3` iterations, `4` lanes, 16-byte random salts, 32-byte derived hash, `$argon2id$` PHC prefix) with constant-time verification. Legacy password hashing algorithms are removed.
- **Self-Service Credential Changes:** Implemented across all user portals:
  - Customer: `CustomerSecurityPrivacyView` and `/api/v1/auth/user/change-password`
  - Vendor: `VendorSecurityPrivacyView` and `/api/v1/auth/user/change-password`
  - Admin: `AdminSecurity` and `/api/v1/auth/admin/change-password`
- **Automated Cascading Account Erasure (DPDP Section 12):** Resolved the prior gap. `/api/v1/auth/user/delete-account` executes real-time atomic cascading erasure: revoking all DPDP consents, invalidating active sessions, deleting nominations and inquiry leads, purging Firebase Auth credentials, and de-listing parking bays. Transaction ledgers are retained in a sealed state strictly for RBI statutory tax compliance per Section 8(7).
- **Data Principal Rights Center:** Implemented Data Access & Portability (Section 11) via `/api/v1/privacy/export-data`, Grievance Redressal (Section 13) with 30-day DPO SLA (`opacly.main.1@gmail.com`), and Nominee Registration (Section 14) via `dpdp_nominations`.
