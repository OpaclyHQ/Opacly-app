# OPACLY Android Security Architecture (PQC & Modern TLS 1.3)

## 1. Executive Summary & Threat Model

OPACLY handles sensitive authentication credentials, bearer tokens, vehicle metadata, location telemetry, and escrow wallet operations. To protect user traffic and local device secrets against both present-day interception and future cryptanalysis, the Android client implements a Post-Quantum Cryptography (PQC) and TLS 1.3 defense-in-depth architecture.

### Harvest-Now-Decrypt-Later (HNDL) & Shor's Algorithm
- **Harvest-Now-Decrypt-Later (HNDL):** Passive adversaries can capture encrypted TLS traffic today and store it until a Cryptographically Relevant Quantum Computer (CRQC) becomes available. Once capable of running **Shor's algorithm**, a CRQC can break classical Diffie-Hellman and Elliptic Curve Diffie-Hellman (`X25519`, `ECDHE P-256`) key exchanges retroactively, exposing past recorded sessions.
- **Lattice-Based Key Encapsulation (LWE / ML-KEM):** NIST FIPS 203 (`ML-KEM`, based on Module Learning With Errors) resists known quantum attacks. Combining classical `X25519` with `ML-KEM-768` in the hybrid TLS 1.3 key exchange **`X25519MLKEM768`** guarantees security as long as at least one of the two primitives remains unbroken.
- **Symmetric & Hash Quantum Resistance (Grover's Algorithm):** Grover's algorithm provides at most a quadratic speedup against symmetric ciphers. Using **AES-256-GCM** and **SHA-384** maintains at least 128-bit post-quantum security margin.

### Why Bundled Conscrypt (`2.10.0`) is Mandatory on Android
Unlike iOS 26+, Android's platform TLS provider varies across OEM builds, OS API levels (`minSdk = 24` through `targetSdk = 36`), and Google Play System Update (Mainline) rollouts. Many devices do not emit `X25519MLKEM768` key shares from `OkHttp` / `HttpsURLConnection` using the platform default provider alone.

By bundling **`org.conscrypt:conscrypt-android:2.10.0`** (above the `2.7.0+` baseline that enabled `X25519MLKEM768` and Encrypted Client Hello support by default) and inserting it at security provider priority `1` in `OpaclyApplication.onCreate()`, OPACLY ensures consistent BoringSSL-backed **TLS 1.3** and **`X25519MLKEM768`** negotiation across all supported Android versions, while preserving Android's `NetworkSecurityTrustManager` (`AndroidNSSP`) for `network_security_config.xml` enforcement.

---

## 2. March 15, 2027 Compliance (ECDSA P-256 CA Distrust)

### Industry Deadline & Certificate Pinning Risk
Root certificate programs and mobile/browser trust stores are enforcing the **March 15, 2027** phase-out/distrust of **ECDSA P-256 (`prime256v1` / `secp256r1`) intermediate and root CA certificates** for long-lived CA hierarchy security.

If an Android application hardcodes a `CertificatePinner` or `<pin-set>` pointing at a single ECDSA P-256 leaf or intermediate CA without a P-384 backup pin and bounded expiration, routine backend CA rotation to ECDSA P-384 (`secp384r1`) or RSA-3072/4096 causes immediate TLS handshake failures (`SSLPeerUnverifiedException`), locking out installed app versions until users update.

### OPACLY Pinning Strategy
- **Code & Manifest Audit:** Confirmed zero hardcoded `CertificatePinner` calls in Kotlin code and zero `<pin-set>` entries in XML.
- **Pin-Free Agility + Certificate Transparency:** OPACLY intentionally avoids static SPKI/CA pinning in `app/src/main/res/xml/network_security_config.xml` and instead relies on system trust anchors paired with **Certificate Transparency (`<certificateTransparency enabled="true" />`)** on Android 16+ (API 36+, enabled by default on Android 17+ / API 37+). This prevents user lockouts during backend CA rotation while blocking mis-issued certificates lacking valid SCTs.
- **P-384 Migration Guidance for Backend Ops:** Ensure CDN/edge TLS termination uses ECDSA P-384 (`secp384r1`) or RSA 2048/4096+ intermediate and root CAs. Leaf certificates may migrate to ECDSA P-384 as well for uniform cryptographic strength.

### Live Domain Audit Status (December 26, 2026)

Audited with `OpenSSL 4.1.0` (`openssl s_client -showcerts -servername <domain> -connect <domain>:443 -groups X25519MLKEM768`):

| Domain | Role in Workspace | Reachability | Protocol & Cipher | Key Exchange Group | CA Chain (Depth >= 1) | P-256 CA Risk |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `opacly.vercel.app` | Primary OPACLY API Gateway (`RetrofitClient.kt`, `.env.example`, proxying `/api/*` to `https://opacly.onrender.com`) | Reachable | `TLSv1.3` / `TLS_AES_128_GCM_SHA256` | `X25519MLKEM768` | Leaf `*.vercel.app` (`RSA 2048`); Depth 1: GTS `WR1` (`RSA 2048`); Depth 2: `GTS Root R1` (`RSA 4096`, cross-signed by `GlobalSign Root CA`) | **Compliant (0 P-256 CAs)** |
| `generativelanguage.googleapis.com` | Gemini AI REST endpoint (`GeminiService.kt`) | Reachable | `TLSv1.3` / `TLS_AES_256_GCM_SHA384` | `X25519MLKEM768` | Leaf ECDSA P-256 (`upload.video.google.com`); Depth 1: GTS `WR2` (`RSA 2048`); Depth 2: `GTS Root R1` (`RSA 4096`, cross-signed by `GlobalSign Root CA`) | **Compliant (0 P-256 CAs)** |
| `photon.komoot.io` | Unauthenticated geocoding fallback (`GeocodingService.kt`, no cookies/auth headers) | Reachable | `TLSv1.2` / `AES128-GCM-SHA256` | None (no TLS 1.3 / no `X25519MLKEM768`) | Leaf `photon.lonvia.de` (`RSA 2048`); Depth 1: Let's Encrypt `YR1` (`RSA 2048`); Depth 2: `ISRG Root YR` (`RSA 4096`) | **Warning:** No TLS 1.3 or PQC key exchange; migrate behind `opacly.vercel.app` proxy to enforce `X25519MLKEM768` |
| `opacly.onrender.com` | Direct Render + Neon backend origin behind `opacly.vercel.app` (last audited Dec 22, 2026) | Reachable | `TLSv1.3` / `TLS_AES_256_GCM_SHA384` | `X25519MLKEM768` | Depth 1: GTS `WE1` (`EC prime256v1`); Depth 2: `GTS Root R4` (`EC secp384r1`) | **Warning:** `WE1` intermediate uses P-256; mobile app routes through `opacly.vercel.app` |

*(Note: Android app API traffic routes through `https://opacly.vercel.app/` so all OPACLY API requests terminate on a non-P-256 CA chain with `X25519MLKEM768`. External server leaf and CA keys are managed by Vercel and Google, not by the Android client.)*

---

## 3. Security Architecture Diagram

```mermaid
flowchart LR
    subgraph Android["Android Client (minSdk 24, targetSdk 36)"]
        App["OpaclyApplication.onCreate()\nSecurity.insertProviderAt(Conscrypt, 1)"]
        Net["RetrofitClient & GeminiService\nOkHttp 4.12 + STRICT_TLS_1_3_SPEC"]
        NSC["res/xml/network_security_config.xml\ncleartextTrafficPermitted=false + CT=true"]
        KS["AndroidKeyStore\nSecureStorage (AES-256-GCM)\nCryptoAgileKeyManager (ML-DSA-65 -> ECDSA P-384)"]
        App --> Net
        NSC --> Net
        KS --> Net
    end

    subgraph Transport["Post-Quantum Hybrid TLS 1.3"]
        TLS["TLSv1.3 + X25519MLKEM768\nTLS_AES_256_GCM_SHA384\nTLS_CHACHA20_POLY1305_SHA256\nTLS_AES_128_GCM_SHA256"]
    end

    subgraph Edge["CDN / Edge & Backend APIs"]
        Backend["OPACLY API Gateway (opacly.vercel.app)\nGTS WR1 / GTS Root R1 (0 P-256 CAs)"]
        Gemini["Google Gemini API\nGTS WR2 / GTS Root R1 (0 P-256 CAs)"]
    end

    Net --> TLS
    TLS --> Backend
    TLS --> Gemini
```

---

## 4. Implemented Controls & Modified Files

### Gradle & ProGuard/R8 Configuration
- [gradle/libs.versions.toml](../gradle/libs.versions.toml): Added `conscrypt = "2.10.0"` with `conscrypt-android` (app) and `conscrypt-openjdk-uber` (JVM/Robolectric unit tests).
- [app/build.gradle.kts](../app/build.gradle.kts): Added `implementation(libs.conscrypt.android)`, `testImplementation(libs.conscrypt.openjdk.uber)`, and unit-test classpath exclusion of `conscrypt-android` so local JVM tests load desktop JNI binaries cleanly.
- [app/proguard-rules.pro](../app/proguard-rules.pro): Added `-keep class org.conscrypt.** { *; }`, `-dontwarn`, and `-dontnote` rules to prevent R8/ProGuard from stripping Conscrypt JNI/reflection classes in release builds.

### Transport & Provider Initialization
- [OpaclyApplication.kt](../app/src/main/java/io/opacly/app/OpaclyApplication.kt): Calls `TlsSecurityConfig.installConscryptProvider()` on startup.
- [TlsSecurityConfig.kt](../app/src/main/java/io/opacly/app/data/network/TlsSecurityConfig.kt):
  - Installs bundled Conscrypt at security provider priority `1` (idempotent).
  - Preserves Android's `AndroidNSSP` `X509TrustManager` so `network_security_config.xml` rules remain active alongside Conscrypt's `SSLContext`.
  - Defines `STRICT_TLS_1_3_SPEC` (`TlsVersion.TLS_1_3` only; `TLS_AES_256_GCM_SHA384`, `TLS_CHACHA20_POLY1305_SHA256`, `TLS_AES_128_GCM_SHA256`).
- [RetrofitClient.kt](../app/src/main/java/io/opacly/app/data/network/RetrofitClient.kt): Routes backend traffic through `TlsSecurityConfig.newSecureOkHttpClientBuilder(...)` and restricts `HttpLoggingInterceptor` to `NONE` in release builds (`BASIC` with `Authorization`/`Cookie` header redaction in debug).
- [GeminiService.kt](../app/src/main/java/io/opacly/app/data/GeminiService.kt): Uses `TlsSecurityConfig.createSecureOkHttpClient(...)` for Gemini REST calls.

### Network Security Configuration & Manifest
- [app/src/main/res/xml/network_security_config.xml](../app/src/main/res/xml/network_security_config.xml): Globally enforces `cleartextTrafficPermitted="false"`, enables `<certificateTransparency enabled="true" />`, trusts system roots, omits static P-256 pins, and limits `<debug-overrides>` user CAs to debuggable builds.
- [app/src/debug/res/xml/network_security_config.xml](../app/src/debug/res/xml/network_security_config.xml): Keeps global `cleartextTrafficPermitted="false"` while permitting local loopback (`localhost`, `127.0.0.1`, `10.0.2.2`) during debug builds only.
- [AndroidManifest.xml](../app/src/main/AndroidManifest.xml): Wires `android:name=".OpaclyApplication"` and `android:networkSecurityConfig="@xml/network_security_config"`.

### Data-at-Rest & Keystore Cryptographic Agility
- [SecureStorage.kt](../app/src/main/java/io/opacly/app/data/security/SecureStorage.kt): Explicitly sets `KEY_SIZE_BITS = 256` (`AES/GCM/NoPadding`, `setRandomizedEncryptionRequired(true)`, 128-bit GCM auth tag) on `AndroidKeyStore`.
- [CryptoAgileKeyManager.kt](../app/src/main/java/io/opacly/app/data/security/CryptoAgileKeyManager.kt): Crypto-agile `AndroidKeyStore` asymmetric signing helper preferring hardware-backed `ML-DSA` (`ML-DSA-65`) where supported, with automatic fallback to `ECDSA P-384` (`secp384r1`, `SHA384withECDSA`). Both RSA (including RSA-2048/3072) and ECDSA P-256 are explicitly excluded.
- [ParkingRepository.kt](../app/src/main/java/io/opacly/app/data/ParkingRepository.kt): Generates entry and exit gate OTP codes with `java.security.SecureRandom`.
- [DriverWalletAndAi.kt](../app/src/main/java/io/opacly/app/ui/driver/DriverWalletAndAi.kt): Restricts external payment redirect intents to `https` and `upi` schemes with a non-blank host.

### Automated Verification & CI Guardrails
- [TlsPqcSecurityTest.kt](../app/src/test/java/io/opacly/app/TlsPqcSecurityTest.kt): Robolectric unit tests verifying Conscrypt priority-1 installation, strict TLS 1.3 `ConnectionSpec` and cleartext rejection, release `network_security_config.xml` policy, and AES-256 / PQC key-tier policies.
- [scripts/verify-api-pqc-tls.sh](../scripts/verify-api-pqc-tls.sh): Audits target domains with OpenSSL >= 3.5.0 for `TLSv1.3`, `X25519MLKEM768`, chain verification, and absence of ECDSA P-256 intermediate/root CAs.
- [.github/workflows/android-tls-pqc-audit.yml](../.github/workflows/android-tls-pqc-audit.yml): Weekly CI schedule (Monday 06:00 UTC) plus PR/push checks running both `verify-api-pqc-tls.sh` and `TlsPqcSecurityTest`.

---

## 5. Verification & Troubleshooting Guide

### Running Local Verification
1. **Android Unit & Security Tests** (requires JDK 17/21 and Android SDK):
   ```bash
   ./gradlew :app:testDebugUnitTest --tests "io.opacly.app.TlsPqcSecurityTest"
   ./gradlew testDebugUnitTest
   ```
2. **Backend TLS 1.3 & PQC Endpoint Audit** (requires OpenSSL >= 3.5.0):
   ```bash
   ./scripts/verify-api-pqc-tls.sh opacly.vercel.app generativelanguage.googleapis.com
   ```
   When a custom production API domain is later attached to Cloudflare/edge TLS, pass it as an argument or set `TARGET_API_DOMAINS` in GitHub Actions repository variables.

### Verifying `X25519MLKEM768` Negotiation
- **CLI Check:** Run `openssl s_client -servername <domain> -connect <domain>:443 -groups X25519MLKEM768` and confirm `Protocol: TLSv1.3` and `Negotiated TLS1.3 group: X25519MLKEM768`.
- **On-Device Packet / Proxy Check:** Capture the TLS `ClientHello` on a test network (e.g., Wireshark `tls.handshake.type == 1`). Look for `supported_groups` and `key_share` extension `0x11ec` (`X25519MLKEM768`).

### Troubleshooting Common Issues
- **Corporate Proxies / Middleboxes Interfering with PQC `ClientHello`:** Some legacy middleboxes drop oversized `ClientHello` packets containing ML-KEM-768 key shares (~1.2 KB) or do not support TLS 1.3. Conscrypt `2.10.0` performs standard TLS 1.3 HelloRetryRequest fallback to `X25519` if the server supports TLS 1.3 without `X25519MLKEM768`. If an enterprise TLS-intercepting proxy only supports TLS 1.2 or injects a private root CA without CT SCTs, CT validation will reject it by design in release builds; debug builds honor user-installed CAs via `<debug-overrides>`.
- **Upgrading to Android 17 (API 37) & Full ECH (`<domainEncryption>`):** Once `compileSdk` and `targetSdk` are bumped to `37` and OkHttp is upgraded to `5.5.0+` (for HTTPS/SVCB DNS record resolution), add `<domainEncryption mode="enabled" />` inside `<base-config>` in `network_security_config.xml`.
- **Safe Certificate Rotation:** Keep certificate pinning disabled unless a strict compliance mandate requires it. If pinning is ever introduced later, always include at least two independent P-384/RSA backup root SPKI pins and an explicit `expiration` date.
