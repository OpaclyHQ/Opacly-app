# OPACLY Technical Architecture

## Overview
The OPACLY ecosystem is built on a modern full-stack web architecture utilizing a Backend-For-Frontend (BFF) proxy pattern to secure integrations.

## Frontend
- **Framework:** React 18 with Vite.
- **Styling:** Tailwind CSS, Framer Motion, Radix UI.
- **PWA & Offline:** Service Worker implemented with IndexedDB for offline queueing.

## Backend & APIs
- **Gateway / Proxy (Production):** A Cloudflare Worker (`src/worker.ts`) acts as the edge API gateway. It natively proxies `/api/*` traffic to an external backend (e.g., hosted on Railway), ensuring CORS avoidance and hiding client keys. Static Vite assets are served via Cloudflare's `ASSETS` binding with SPA fallback.
- **BFF (Local/Legacy):** Node.js with Express (`server.ts`). Serves native API routes for health, telemetry, and admin auth in non-Cloudflare environments.
- **Third-Party Services:** Firebase Auth, Mappls (Maps), Leaflet, Nodemailer, Gemini AI, Microsoft Clarity.

## Database
- **Local Development:** SQLite (`better-sqlite3`).
- **Production:** PostgreSQL.
  - *Note:* The system prioritizes PostgreSQL in production if `DATABASE_URL` or `SQL_HOST` is configured. If the configuration is missing, the code gracefully falls back to SQLite with a logged warning, suitable for pilot/preview deployments but not intended for horizontally scaled production instances.

## Authentication, Authorization, and Sessions
- **Authentication:** End-users (Customers, Vendors) authenticate via Firebase on the client. The Firebase token is verified on the backend to establish an `HttpOnly` opaque session cookie (`opacly_session`). Admins authenticate directly via the SQL database using `Argon2id` hashing.
- **Authorization:** Server-side Role-Based Access Control (RBAC). A custom double-submit CSRF cookie complements the session logic.
- **Sessions:** Tracked in the `active_sessions` database table. Includes session invalidation and limits.

## Payments, Wallet, Escrow & Settlement
- Core processing is offloaded to the external proxy backend. 
- The system supports gross amount, net amount, and commission percentage tracking, ensuring exact mathematical parity between amounts.
- Admin portal connects to settlements API for overview and configuration of global commission rates.

## Monitoring & Health Systems
- **Health Systems:** Real-time `/api/v1/health` API providing telemetry on database, proxy connectivity, memory, and load. A 24/7 background worker autonomously polls metrics.
- **Monitoring:** OpenTelemetry (OTEL) traces database and API requests. Microsoft Clarity is used on the frontend (disabled in authenticated portals).
- **Recovery & Circuit Breaker:** The frontend utilizes a `RecoveryManager` class featuring exponential backoff and circuit breaking to manage failed API requests and handle intermittent network drops.

## Feature Flags
- Configurable feature toggles (e.g., `customer.portal`, `vendor.payouts`) allow safe UI reflows. State is fetched and applied globally across the React application.

## Deployment & Environment Configuration
- **Environment Variables:** Control connectivity (`BACKEND_ORIGIN`, DB configs, `VITE_FIREBASE_*`).
- **Cloudflare Workers:** Configured via `wrangler.jsonc`. `npm run deploy` invokes Wrangler to deploy the bundled `src/worker.ts` and the static assets in `dist/`.
- **Local Build:** `npm run build` compiles Vite assets and esbuilds the `server.ts` file for a fully contained Node environment deployable anywhere.


## Disaster Recovery & Backups
- **Snapshot Architecture:** Adheres to explicit `SNAPSHOT_RULES.md` trigger guidelines.
- **Database Backups:** Relies on independent managed provider policies (e.g., pg_dump), encrypted at rest.
- **Recovery Audit:** Admin actions and rollback procedures are immutably logged into the `dr_audit_logs` table.

## DPDP Act 2023 Compliance & Credential Security Architecture
*(Appended in accordance with DPDP Act 2023 Guidelines)*

### 1. Dual-Tier Credential Protection
- **Driver & Vendor Authentication:** Platform-managed passwords use `Argon2id` hashing at rest (`64 MiB / t=3`, optional `OPACLY_PASSWORD_PEPPER`, transparent `needsRehash()` upgrades on sign-in) with zero plaintext leakage.
- **Portal Subroutes & Admin Isolation:** Web portals expose clean, bookmarkable subroutes under `/customer/*` and `/vendor/*` (`/login`, `/register`, `/signup` redirect to `/customer/*`), immutable signed customer workspace/pass URLs (`/customer/u/:opaqueToken`, `/customer/pass/:signedPassToken`), and opaque Admin node codes (`/ops/c-924a7511cdfe12f33f92/n01..n15`). On Android, only `opacly://login` is exposed as a public deep link.
- **Administrative Authentication:** Handled natively using `Argon2id` (RFC 9106: `64 MiB` memory, `3` iterations, `p=1` native Node.js OpenSSL 3.5+ / `p=4` in `seed_accounts.py`, 16-byte CSPRNG salt, 32-byte tag, `$argon2id$` PHC format) with constant-time verification to eliminate timing side-channels. Legacy password hashing algorithms are disallowed.
- **Encryption v2 & Shared WAF:** Backend field/phone encryption uses `enc:v2:` / `enc2:` AES-256-GCM with HKDF-SHA-384 subkeys, AAD domain binding, and rotated `kid` values. Edge (Cloudflare Worker), Express, and Vercel enforce shared `src/utils/firewall.ts` WAF rules.
- **Password Complexity Engine:** Centralized in `src/shared/functions/passwordPolicy.js` and enforced by Zod schemas in `src/shared/schemas.ts`, requiring minimum 8 characters with uppercase, lowercase, numbers, and symbols.

### 2. Cascading Erasure Architecture (DPDP Section 12)
- **Initiation:** Invoked via self-service UI in `CustomerSecurityPrivacyView` and `VendorSecurityPrivacyView` with explicit `"DELETE"` text confirmation.
- **Atomic Backend Orchestration:**
  1. `POST /api/v1/auth/user/delete-account` logs consent revocation (`WITHDRAWN`) in `dpdp_consent_logs`.
  2. Resolves Right to Erasure in `dpdp_data_rights_requests` as `RESOLVED`.
  3. Purges active sessions in `active_sessions`, nomination records in `dpdp_nominations`, and lead records in `waitlist_submissions` / `contact_submissions`.
  4. Delists vendor parking inventory from discovery.
  5. Clears `opacly_session` and `csrf_token` cookies.
- **Client Cascade:** Invokes Firebase Auth `deleteUser(auth.currentUser)` and resets local context state.
- **Statutory Escrow Ledger Quarantine:** Closed financial transactions remain sealed strictly to satisfy RBI banking and tax audit guidelines (DPDP Section 8(7)).

### 3. Data Portability & Rights Center Architecture
- **Data Export (Section 11):** Users generate a standardized machine-readable JSON archive via `/api/v1/privacy/export-data`.
- **Grievance Redressal (Section 13):** Direct statutory channel via `/api/v1/privacy/grievance` routed to the designated Data Protection Officer (`opacly.main.1@gmail.com`) with 30-day SLA tracking.
- **Nomination Pipeline (Section 14):** Data Principals can register and manage designated representatives via `/api/v1/privacy/nomination`.