# OPACLY Security Documentation

## Authentication & Authorization
- **Authentication:** End-users (Customers, Vendors) authenticate via Firebase on the client. Admin users authenticate natively using an `Argon2id` hashed password stored in the `admin_auth` table.
- **Sessions:** The backend verifies Firebase tokens or native credentials and issues an `HttpOnly` opaque session cookie (`opacly_session`), avoiding JWT exposure in local storage.
- **CSRF Protection:** A custom double-submit cookie (`opacly_csrf_token`) is required for all state-mutating requests.
- **Role-Based Access Control (RBAC):** Middleware on the server strictly validates roles (e.g., `requireRole(['ADMIN'])`) before granting access to sensitive routes.

## Validation & Input Sanitization
- All API routes use `zod` for strict schema-based input validation.
- Inputs are validated for type, format, length, and semantic constraints (e.g., positive numeric values, valid UUIDs).

## API & Infrastructure Protections
- **Rate Limiting:** IP-based rate limiting via `express-rate-limit` is enforced on all critical endpoints (e.g., login, password resets, contact forms).
- **Helmet & CSP:** `helmet` is configured to set security headers, including Content Security Policy (CSP), to prevent XSS and clickjacking.
- **Secret Management:** Secrets are managed via secure environment variables. API keys are shielded from the frontend using the Backend-For-Frontend (BFF) proxy pattern.

## Monitoring & Audit Logs
- **Security Audit Logs:** Sensitive actions (e.g., logins, password resets, admin tweaks) are immutably logged into `security_audit_logs` and `admin_audit_logs`.
- **System Incidents:** Health anomalies and critical errors are logged into `system_incidents` and `security_alerts`.
- **Active Sessions Control:** Users and administrators can revoke active sessions remotely.

## Deployment & Production
- Production environments prioritize PostgreSQL.
- Communications between Edge Gateways (Cloudflare) and Backend Services (Railway) must occur over HTTPS.

## DPDP Act 2023 Compliance, Password Security & Account Lifecycle
*(Appended in accordance with DPDP Act 2023 and NIST SP 800-63B Guidelines)*

### Password Hashing & Key Derivation Architecture
- **Cryptographic Algorithm:** All passwords are derived exclusively using **Argon2id** (RFC 9106 memory-hard, GPU/ASIC-resistant password hashing function). On the Node.js backend (`d:\opacly/src/utils/passwordHash.ts`), native OpenSSL 3.5+ `crypto.argon2Sync` defaults to `64 MiB` memory, `3` iterations, `1` thread, 16-byte CSPRNG salt, and 32-byte tag (`$argon2id$` PHC string) with optional `OPACLY_PASSWORD_PEPPER` HMAC-SHA-256 pre-hashing and transparent `needsRehash()` upgrades on customer sign-in. In `seed_accounts.py`, `argon2-cffi` uses `64 MiB`, `3` iterations, `4` lanes. Legacy password hashing algorithms are removed and rejected on verification.
- **Salt Generation:** 16 bytes of cryptographically secure pseudo-random entropy generated per password hash.
- **Timing-Safe Verification:** Password verification uses constant-time comparison (`crypto.timingSafeEqual` / `argon2-cffi`), eliminating timing side-channel vulnerabilities.
- **Field-Level & Phone Encryption (Backend v2):** Stored PII uses `enc:v2:` (`fieldEncryption.ts`) and phone numbers use `enc2:` (`phonePrivacy.ts`): AES-256-GCM with independent HKDF-SHA-384 subkeys for encryption vs. HMAC-SHA-256 blind indexes, AAD domain binding, and `kid` rotation (backward-compatible with `enc:v1:` / `enc1:` decryption).
- **Shared Multi-Layer WAF & Route Hygiene (Backend):** Edge and Express gateways share `src/utils/firewall.ts` (HTTP method allowlist, 4KB URL cap, 3-pass URL decoding + NFKC normalization, SQLi/NoSQLi/XSS/CMD/SSTI/XXE/SSRF signatures, recursive prototype-pollution blocking, scanner UA and honeypot blocking, and bounded 5-strike / 15-minute IP jail). Admin panels remain isolated behind opaque node codes (`/ops/c-924a7511cdfe12f33f92/n01..n15`) rather than predictable paths.
- **Non-Password Digests:** Deterministic `SHA-256` / `SHA-384` digests remain strictly for non-password purposes (AndroidKeyStore alias derivation, opaque bearer-token lookup keys, device consent fingerprint, ECDSA P-384 signatures, TLS 1.3 cipher suites, and APK release checksums).
- **Zero Plaintext:** Plaintext passwords are never logged, stored in application state, or included in telemetry/traces.
- **Complexity Standards:** Mandatory validation requires minimum 8 characters with at least one uppercase letter, one lowercase letter, one numeric digit, and one special symbol (`[!@#$%^&*()_+\-=[\]{};':"\\|,.<>/?]`).

### Self-Service Password Management
- Authenticated endpoints `/api/v1/auth/admin/change-password` and `/api/v1/auth/user/change-password` validate complexity rules, verify current credentials, derive new Argon2id hashes, update `password_last_changed` timestamps, and write immutable audit records to `security_audit_logs`.

### Automated Cascading Account Erasure (DPDP Act Section 12)
- **Endpoint:** `POST /api/v1/auth/user/delete-account` with explicit `confirm: true` check.
- **Cascading Workflow:**
  1. **Consent Revocation:** Updates all records in `dpdp_consent_logs` for user ID to `status = 'WITHDRAWN'` with `withdrawal_timestamp = Date.now()`.
  2. **Audit Logging:** Immutably writes resolution to `dpdp_data_rights_requests` as `RESOLVED`.
  3. **Session Invalidation:** Deletes all active user records from `active_sessions`.
  4. **PII Purge:** Removes nomination records, waitlist submissions, and contact messages.
  5. **Client Auth Purge:** Invokes Firebase Auth `deleteUser` to remove Identity Platform credentials.
  6. **Vendor Delisting:** De-lists and deactivates published parking bays.
  7. **Cookie & Session Termination:** Clears `opacly_session` and `csrf_token` cookies.
  8. **Statutory Retention:** Financial ledger records remain sealed strictly under RBI regulations and Section 8(7) of the DPDP Act.

