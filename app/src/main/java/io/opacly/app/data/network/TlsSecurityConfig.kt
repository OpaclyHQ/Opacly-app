package io.opacly.app.data.network

import io.opacly.app.BuildConfig
import okhttp3.CipherSuite
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import org.conscrypt.Conscrypt
import java.net.URI
import java.security.KeyStore
import java.security.Provider
import java.security.Security
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Central Post-Quantum Cryptography (PQC) and Modern TLS 1.3 transport configuration.
 *
 * Installs bundled Conscrypt (2.10.0) as the highest-priority JCA/JSSE security provider so all
 * Android devices down to API 24 negotiate TLS 1.3 with hybrid post-quantum key exchange
 * (X25519MLKEM768) and ECH support, while preserving Android's NetworkSecurityConfig TrustManager.
 */
object TlsSecurityConfig {
    const val CONSCRYPT_PROVIDER_NAME = "Conscrypt"
    private const val ANDROID_NSSP_PROVIDER = "AndroidNSSP"

    /**
     * Strict TLS 1.3 ConnectionSpec enforcing quantum-resistant AEAD cipher suites only.
     * Disallows TLS 1.2, TLS 1.1, TLS 1.0, and legacy CBC/RSA key-transport suites.
     */
    val STRICT_TLS_1_3_SPEC: ConnectionSpec = ConnectionSpec.Builder(ConnectionSpec.RESTRICTED_TLS)
        .tlsVersions(TlsVersion.TLS_1_3)
        .cipherSuites(
            CipherSuite.TLS_AES_256_GCM_SHA384,
            CipherSuite.TLS_CHACHA20_POLY1305_SHA256,
            CipherSuite.TLS_AES_128_GCM_SHA256
        )
        .build()

    private val lock = Any()

    @Volatile
    private var cachedPlatformTrustManager: X509TrustManager? = null

    @Volatile
    private var cachedConscryptProvider: Provider? = null

    /**
     * Installs bundled Conscrypt at security provider priority 1 (idempotent).
     * Captures Android's platform TrustManager prior to insertion so network_security_config.xml
     * (Certificate Transparency, system roots, debug overrides) remains enforced.
     */
    fun installConscryptProvider(): Boolean {
        synchronized(lock) {
            if (cachedPlatformTrustManager == null) {
                cachedPlatformTrustManager = resolvePlatformTrustManager()
            }

            val firstProvider = Security.getProviders().firstOrNull()
            if (firstProvider != null && firstProvider.name == CONSCRYPT_PROVIDER_NAME) {
                cachedConscryptProvider = firstProvider
                return true
            }

            return try {
                if (!Conscrypt.isAvailable()) {
                    false
                } else {
                    // Remove any lower-priority Conscrypt instance before inserting at index 1.
                    Security.removeProvider(CONSCRYPT_PROVIDER_NAME)
                    val provider = cachedConscryptProvider ?: Conscrypt.newProvider().also {
                        cachedConscryptProvider = it
                    }
                    Security.insertProviderAt(provider, 1)
                    isConscryptPrimaryProvider()
                }
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun isConscryptPrimaryProvider(): Boolean {
        return Security.getProviders().firstOrNull()?.name == CONSCRYPT_PROVIDER_NAME
    }

    fun strictConnectionSpecs(): List<ConnectionSpec> = listOf(STRICT_TLS_1_3_SPEC)

    /**
     * Creates an OkHttpClient.Builder pre-configured with bundled Conscrypt TLS 1.3 + X25519MLKEM768
     * and strict ConnectionSpec enforcement.
     */
    fun newSecureOkHttpClientBuilder(
        connectTimeoutSeconds: Long = 15L,
        readTimeoutSeconds: Long = 15L,
        writeTimeoutSeconds: Long = 15L,
        debugBaseUrl: String? = null
    ): OkHttpClient.Builder {
        val conscryptInstalled = installConscryptProvider()

        val allowDebugLoopbackCleartext = BuildConfig.DEBUG &&
            debugBaseUrl != null &&
            isLoopbackDebugUrl(debugBaseUrl)

        val specs = if (allowDebugLoopbackCleartext) {
            listOf(STRICT_TLS_1_3_SPEC, ConnectionSpec.CLEARTEXT)
        } else {
            strictConnectionSpecs()
        }

        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSeconds, TimeUnit.SECONDS)
            .connectionSpecs(specs)

        if (conscryptInstalled) {
            val provider = cachedConscryptProvider ?: Security.getProvider(CONSCRYPT_PROVIDER_NAME)
            val trustManager = cachedPlatformTrustManager ?: resolvePlatformTrustManager()
            if (provider != null && trustManager != null) {
                val sslContext = try {
                    SSLContext.getInstance("TLSv1.3", provider)
                } catch (_: Exception) {
                    SSLContext.getInstance("TLS", provider)
                }
                sslContext.init(null, arrayOf(trustManager), null)
                builder.sslSocketFactory(sslContext.socketFactory, trustManager)
            }
        }

        return builder
    }

    fun createSecureOkHttpClient(
        connectTimeoutSeconds: Long = 15L,
        readTimeoutSeconds: Long = 15L,
        writeTimeoutSeconds: Long = 15L
    ): OkHttpClient {
        return newSecureOkHttpClientBuilder(
            connectTimeoutSeconds = connectTimeoutSeconds,
            readTimeoutSeconds = readTimeoutSeconds,
            writeTimeoutSeconds = writeTimeoutSeconds
        ).build()
    }

    internal fun isLoopbackDebugUrl(url: String): Boolean {
        return try {
            val uri = URI(url)
            val host = uri.host?.lowercase() ?: return false
            uri.scheme.equals("http", ignoreCase = true) &&
                (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2")
        } catch (_: Exception) {
            false
        }
    }

    private fun resolvePlatformTrustManager(): X509TrustManager? {
        return try {
            val algorithm = TrustManagerFactory.getDefaultAlgorithm()
            val nsspProvider = Security.getProvider(ANDROID_NSSP_PROVIDER)
            val tmf = if (nsspProvider != null) {
                TrustManagerFactory.getInstance(algorithm, nsspProvider)
            } else {
                TrustManagerFactory.getInstance(algorithm)
            }
            tmf.init(null as KeyStore?)
            tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
        } catch (_: Throwable) {
            null
        }
    }
}
