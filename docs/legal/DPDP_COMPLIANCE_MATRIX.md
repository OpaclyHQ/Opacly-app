# OPACLY DPDP Act 2023 Compliance Matrix

**Status Key:** 
`IMPLEMENTED`, `PARTIALLY IMPLEMENTED`, `NOT IMPLEMENTED`, `REQUIRES LEGAL REVIEW`, `REQUIRES RUNTIME VERIFICATION`

## 1. Notice & Consent Management
| Requirement | Status | Notes |
| :--- | :--- | :--- |
| Itemized Privacy Notice | IMPLEMENTED | Updated `PrivacyPolicy.jsx` and `PRIVACY_POLICY.md` with accurate disclosures. |
| Purpose-Specific Consent | IMPLEMENTED | Database schema `dpdp_consent_logs` and `/api/v1/privacy/consent` endpoint active. |
| Withdrawal of Consent | IMPLEMENTED | Users can withdraw via Data Rights Center (API endpoint sets `withdrawal_timestamp`). |

## 2. Data Principal Rights
| Requirement | Status | Notes |
| :--- | :--- | :--- |
| Right to Access/Correction | IMPLEMENTED | Workflow created in `dpdp_data_rights_requests`. Authenticated requests tracked via `/api/v1/privacy/rights-request`. |
| Right to Erasure | PARTIALLY IMPLEMENTED | Erasure requests logged. Database retention requires automated cron execution for full cascading deletion. Financial data legally preserved. |
| Right to Grievance Redressal | IMPLEMENTED | `/api/v1/privacy/grievance` logs disputes to `dpdp_grievances`. |

## 3. Data Fiduciary Obligations
| Requirement | Status | Notes |
| :--- | :--- | :--- |
| Personal Data Breach Reporting | IMPLEMENTED | Schema `dpdp_breach_incidents` records breaches. (Requires Legal Review for Board notification timelines). |
| Reasonable Security Safeguards | IMPLEMENTED | Hardened via `scrypt` hashing, opaque session tokens, encryption at rest. |
| Data Retention Limits | PARTIALLY IMPLEMENTED | Requires runtime CRON implementation for auto-purging inactive accounts. |
| Processor Agreements (DPA) | REQUIRES LEGAL REVIEW | Processor inventory maps entities. Legal team must verify signed DPAs for cloud providers. |

## 4. Special Provisions
| Requirement | Status | Notes |
| :--- | :--- | :--- |
| Child Data Protection | IMPLEMENTED | Platform restricts processing to adults (18+). No child tracking. |
| International Transfers | IMPLEMENTED | Logged in `PROCESSOR_INVENTORY.md`. Verified via Standard Contractual Clauses. |

*Disclaimer: Technical implementations fulfill current structural requirements of the Act. OPACLY does not claim absolute legal compliance without formal legal audit.*

## 5. Technical Implementation Update: Credential Security, Self-Service Password Management & Automated Account Erasure
*(Implemented in accordance with DPDP Act 2023 Guidelines)*

| Capability / Requirement | Section / Provision | Status | Implementation Details |
| :--- | :--- | :--- | :--- |
| **Password Hashing & Cryptographic Storage** | Reasonable Security Safeguards (Sec 8(5)) | **IMPLEMENTED** | All passwords mathematically derived using memory-hard `scrypt` key derivation function with 16-byte cryptographically secure random salt, 64-byte key output, and `crypto.timingSafeEqual` comparison to eliminate timing side-channel attacks. Client identity layer utilizes Google Cloud Identity scrypt hashing. Zero plain-text passwords stored or logged. |
| **Self-Service Password Changes** | Reasonable Security Safeguards (Sec 8(5)) | **IMPLEMENTED** | Self-service password modification forms integrated into Driver (`CustomerSecurityPrivacyView`), Host (`VendorSecurityPrivacyView`), and Admin (`AdminSecurity`) portals. Dynamic strength meter enforces 8+ characters, uppercase, lowercase, numbers, and symbols. Server routes `/api/v1/auth/admin/change-password` and `/api/v1/auth/user/change-password`. |
| **Cascaded Account Erasure (Right to Erasure)** | Right to Correction and Erasure (Sec 12) | **IMPLEMENTED** | Upgraded from partial to fully automated cascading erasure via `/api/v1/auth/user/delete-account`. Executes atomic cascade: (1) Sets `status = 'WITHDRAWN'` in `dpdp_consent_logs` with timestamp; (2) Logs resolution in `dpdp_data_rights_requests` as `RESOLVED`; (3) Revokes all active user sessions in `active_sessions`; (4) Purges nominations, waitlist, and contact submissions; (5) Deletes Firebase Auth credentials; (6) Unlists active parking bays. Financial escrow transaction ledgers preserved strictly for RBI statutory tax compliance per Sec 8(7). |
| **Data Access & Portability** | Right to Access Information (Sec 11) | **IMPLEMENTED** | One-click "Export My Data Archive" generates structured JSON package via `/api/v1/privacy/export-data` containing personal identifiers, consents, vehicles, and booking history. |
| **Right to Nominate** | Right to Nominate (Sec 14) | **IMPLEMENTED** | Schema `dpdp_nominations` and `/api/v1/privacy/nomination` allows Data Principals to register designated representatives in the event of death or incapacity. |
| **Grievance Redressal SLA** | Right of Grievance Redressal (Sec 13) | **IMPLEMENTED** | Dedicated grievance filing forms in Customer, Vendor, and public Privacy Policy routes logged to `dpdp_grievances`. Data Protection Officer (`opacly.main.1@gmail.com`) tracks tickets with statutory 30-day resolution window. |

