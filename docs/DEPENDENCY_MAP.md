# OPACLY Dependency Health Map
**Date:** 2026-07-27

## Internal Backend Dependencies
| Dependency | Check Mechanism | State Logic |
|------------|-----------------|-------------|
| **Database** | Backend DB Ping (SQLite `SELECT 1`) | Fails = Critical. Pass = Healthy. |
| **API** | Fetch `/api/v1/admin/monitoring/health` | Network Error = Unavailable. OK = Healthy. |
| **Background Workers** | Backend `failed_jobs` count from DB | > 10 = Critical. > 0 = Degraded. 0 = Healthy. |
| **Memory** | Backend `process.memoryUsage()` | > 95% Heap = Critical. > 85% = Degraded. |
| **Disk** | Backend `fs.statfsSync()` | > 95% Full = Critical. > 85% = Degraded. |

## Internal Frontend Dependencies
| Dependency | Check Mechanism | State Logic |
|------------|-----------------|-------------|
| **Service Worker** | `navigator.serviceWorker.getRegistrations()` | Exists = Healthy. Missing = Degraded. API Fail = Unavailable. |
| **Offline Queue** | `getQueuedRequests().length` | > 50 = Degraded. < 50 = Healthy. Read Fail = Critical. |
| **Storage** | `navigator.storage.estimate()` | > 95% = Critical. > 85% = Degraded. |
| **CPU** | `navigator.hardwareConcurrency` | Logs core count. Defaults to Healthy. |
| **Authentication** | `opacly.auth.session()` | 200/401 = Healthy (system up). Timeout/500 = Critical. |
| **Sessions** | Bound to Authentication check | Bound to Authentication state. |

## External Dependencies
| Dependency | Check Mechanism | State Logic |
|------------|-----------------|-------------|
| **External Services** | Centralized `circuitBreaker.getStats()` | Any OPEN = Unavailable. Any HALF_OPEN = Degraded. |
