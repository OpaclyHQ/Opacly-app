# OPACLY Database Architecture

## Overview
OPACLY's database layer is abstracted via `src/utils/db.ts` to support two engines:
1. **PostgreSQL** (Production): Activated when `DATABASE_URL` or `SQL_HOST` is present in the environment.
2. **SQLite** (Development / Preview): Activated when PostgreSQL variables are missing. Falls back with a warning in production environments.

## Schema
The schema is dynamically initialized on application startup via `server.ts`.

### Tables

- `active_sessions`: Manages HTTP-only authenticated sessions for Admin, Customer, and Vendor roles. Includes session invalidation.
- `admin_auth`: Stores administrator credentials with Argon2id hashing.
- `session_sync`: Tracks synchronized sessions across environments.
- `waitlist_submissions`: Captures leads for early access.
- `contact_submissions`: Captures user inquiries.
- `security_audit_logs`: General security audit logs.
- `login_attempts`: Tracks and rate-limits login failures.
- `secure_password_reset_logs` / `password_reset_logs`: Tracks password reset operations securely.
- `commission_settings`: Centralized global commission percentage settings.
- `admin_bank_details`: Stores administrator banking information.
- `settlements`: Tracks payout processing states, strictly validating gross amount, OPACLY commission, and vendor net amount.
- `banned_users`: Tracks accounts disabled for policy violations.
- `system_incidents`: General system logging.
- `health_history`: Retains periodic `/api/v1/health` metrics (CPU, RAM, API latencies).
- `security_alerts`: Stores critical security triggers and alerts.
- `dr_audit_logs`: Disaster Recovery (DR) audit logs, strictly append-only for tracking backup and restoration actions.
- `admin_audit_logs`: Append-only logs for tracking commission tweaks and other admin actions.

### DPDP Act Compliance Tables (Privacy)
- `dpdp_consent_logs`: Stores user consent grants and withdrawals.
- `dpdp_data_rights_requests`: Tracks requests for Data Access, Correction, or Erasure.
- `dpdp_grievances`: Tracks user privacy complaints and grievance resolution.
- `dpdp_processor_inventory`: Maintains inventory of third-party processors.
- `dpdp_breach_incidents`: Tracks data breach declarations and resolutions.

## Database Migration & Initialization
Schema initialization is handled procedurally in `server.ts` on startup. The abstraction layer in `src/utils/db.ts` dynamically converts SQLite `INTEGER PRIMARY KEY AUTOINCREMENT` and `DATETIME` constraints to PostgreSQL `SERIAL PRIMARY KEY` and `TIMESTAMP` dynamically based on the active driver.

## Password Hashing & DPDP Data Lifecycle Implementation
*(Appended in accordance with DPDP Act 2023 Guidelines)*

### 1. Enhanced DPDP Schemas
- `dpdp_nominations`: Implements DPDP Act Section 14 (Right to Nominate).
  - Columns: `id TEXT PRIMARY KEY`, `user_id TEXT NOT NULL`, `nominee_name TEXT NOT NULL`, `nominee_email TEXT NOT NULL`, `relationship TEXT NOT NULL`, `timestamp INTEGER NOT NULL`.
- `admin_auth`:
  - Columns: `id INTEGER PRIMARY KEY`, `email TEXT UNIQUE`, `password_hash TEXT NOT NULL` (PHC-encoded `$argon2id$` algorithm identifier), `password_last_changed INTEGER DEFAULT (Date.now())`. Enforces 90-day password expiration policy.

### 2. Cascaded Data Erasure Queries (DPDP Section 12)
When an account erasure request is processed:
1. **Consent Revocation:**
   ```sql
   UPDATE dpdp_consent_logs SET status = 'WITHDRAWN', withdrawal_timestamp = ? WHERE user_id = ?;
   ```
2. **Right to Erasure Audit:**
   ```sql
   INSERT INTO dpdp_data_rights_requests (id, user_id, request_type, status, timestamp, resolution, reviewer)
   VALUES (?, ?, 'ERASURE', 'RESOLVED', ?, ?, 'AUTOMATED_CASCADE');
   ```
3. **Session Invalidation:**
   ```sql
   DELETE FROM active_sessions WHERE user_id = ?;
   ```
4. **PII and Nomination Cleanup:**
   ```sql
   DELETE FROM dpdp_nominations WHERE user_id = ?;
   DELETE FROM waitlist_submissions WHERE email = ?;
   DELETE FROM contact_submissions WHERE email = ?;
   ```
5. **Regulatory Financial Ledger Preservation:**
   - Transactional records in `settlements` and escrow ledgers are retained in a sealed state to satisfy RBI and Indian Income Tax statutory requirements per Section 8(7) of the DPDP Act 2023.

