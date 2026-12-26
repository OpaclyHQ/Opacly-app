package io.opacly.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.data.network.TlsSecurityConfig
import io.opacly.app.data.security.CryptoAgileKeyManager
import io.opacly.app.data.security.PasswordPolicy
import io.opacly.app.data.security.SecureStorage
import okhttp3.CipherSuite
import okhttp3.ConnectionSpec
import okhttp3.Dns
import okhttp3.Request
import okhttp3.TlsVersion
import org.conscrypt.Conscrypt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownServiceException
import java.security.Security
import javax.net.ssl.SSLContext
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(application = OpaclyApplication::class)
class TlsPqcSecurityTest {

    @Test
    fun conscryptIsInstalledAsPrimarySecurityProvider() {
        val installed = TlsSecurityConfig.installConscryptProvider()
        assertTrue("Bundled Conscrypt provider must install cleanly", installed)
        assertTrue("Conscrypt.isAvailable() must be true", Conscrypt.isAvailable())
        assertTrue(
            "Conscrypt must be registered at security provider priority 1",
            TlsSecurityConfig.isConscryptPrimaryProvider()
        )

        val primaryProvider = Security.getProviders().firstOrNull()
        assertNotNull(primaryProvider)
        assertEquals(TlsSecurityConfig.CONSCRYPT_PROVIDER_NAME, primaryProvider!!.name)

        val sslContext = SSLContext.getInstance("TLSv1.3", primaryProvider).apply {
            init(null, null, null)
        }
        val supportedProtocols = sslContext.supportedSSLParameters.protocols.toSet()
        assertTrue("Conscrypt must support TLSv1.3", supportedProtocols.contains("TLSv1.3"))
    }

    @Test
    fun httpClientsEnforceStrictTls13AndRejectCleartext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("https://opacly.vercel.app/", RetrofitClient.DEFAULT_BASE_URL)
        val clients = listOf(
            TlsSecurityConfig.createSecureOkHttpClient(),
            RetrofitClient.createOkHttpClient(context, RetrofitClient.DEFAULT_BASE_URL)
        )

        for (client in clients) {
            assertEquals(
                "Client must only allow STRICT_TLS_1_3_SPEC",
                listOf(TlsSecurityConfig.STRICT_TLS_1_3_SPEC),
                client.connectionSpecs
            )
            assertFalse(
                "Cleartext ConnectionSpec must not be enabled",
                client.connectionSpecs.contains(ConnectionSpec.CLEARTEXT)
            )

            val spec = client.connectionSpecs.single()
            assertTrue(spec.isTls)
            assertEquals(listOf(TlsVersion.TLS_1_3), spec.tlsVersions)
            assertEquals(
                listOf(
                    CipherSuite.TLS_AES_256_GCM_SHA384,
                    CipherSuite.TLS_CHACHA20_POLY1305_SHA256,
                    CipherSuite.TLS_AES_128_GCM_SHA256
                ),
                spec.cipherSuites
            )

            val cleartextRequest = Request.Builder()
                .url("http://opacly.vercel.app/api/v1/health")
                .build()

            // OkHttp may resolve a route before rejecting the cleartext connection spec.
            val isolated = client.newBuilder().proxy(Proxy.NO_PROXY).dns(object : Dns {
                override fun lookup(hostname: String) = listOf(InetAddress.getLoopbackAddress())
            }).build()
            try {
                isolated.newCall(cleartextRequest).execute().close()
                fail("OkHttp client must reject cleartext HTTP requests")
            } catch (_: UnknownServiceException) {
                // Expected: CLEARTEXT communication not permitted by ConnectionSpec.
            }
        }
    }

    @Test
    fun releaseNetworkSecurityConfigDisallowsCleartextAndAvoidsP256Pins() {
        val releaseConfigFile = resolveProjectFile("app/src/main/res/xml/network_security_config.xml")
        assertTrue(
            "Release network_security_config.xml must exist at ${releaseConfigFile.path}",
            releaseConfigFile.exists()
        )

        val document = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(releaseConfigFile)
        document.documentElement.normalize()

        val baseConfigs = document.getElementsByTagName("base-config")
        assertEquals("Expected exactly one <base-config> element", 1, baseConfigs.length)
        val baseConfigCleartext = baseConfigs.item(0)
            .attributes
            ?.getNamedItem("cleartextTrafficPermitted")
            ?.nodeValue
        assertEquals("false", baseConfigCleartext)

        val domainConfigs = document.getElementsByTagName("domain-config")
        for (i in 0 until domainConfigs.length) {
            val cleartextAttr = domainConfigs.item(i)
                .attributes
                ?.getNamedItem("cleartextTrafficPermitted")
                ?.nodeValue
            assertFalse(
                "Release network_security_config.xml must never permit cleartext in domain-config",
                cleartextAttr == "true"
            )
        }

        val ctElements = document.getElementsByTagName("certificateTransparency")
        assertTrue(
            "Certificate Transparency must be configured in network_security_config.xml",
            ctElements.length > 0
        )
        val ctEnabled = ctElements.item(0).attributes?.getNamedItem("enabled")?.nodeValue
        assertEquals("true", ctEnabled)

        val pinSets = document.getElementsByTagName("pin-set")
        assertEquals(
            "Release config must not hardcode P-256 certificate pins ahead of March 15, 2027 CA distrust",
            0,
            pinSets.length
        )

        val manifestFile = resolveProjectFile("app/src/main/AndroidManifest.xml")
        val manifestText = manifestFile.readText()
        assertTrue(
            "AndroidManifest.xml must declare OpaclyApplication",
            manifestText.contains("android:name=\".OpaclyApplication\"")
        )
        assertTrue(
            "AndroidManifest.xml must wire @xml/network_security_config",
            manifestText.contains("android:networkSecurityConfig=\"@xml/network_security_config\"")
        )
    }

    @Test
    fun localCryptographyStandardsEnforceAes256AndAvoidP256() {
        assertEquals(256, SecureStorage.KEY_SIZE_BITS)
        assertEquals("AES/GCM/NoPadding", SecureStorage.TRANSFORMATION)
        assertEquals(128, SecureStorage.GCM_TAG_LENGTH_BITS)

        val tiers = CryptoAgileKeyManager.AsymmetricAlgorithmTier.preferredOrder()
        assertEquals(
            listOf(
                CryptoAgileKeyManager.AsymmetricAlgorithmTier.ML_DSA,
                CryptoAgileKeyManager.AsymmetricAlgorithmTier.ECDSA_P384
            ),
            tiers
        )
        assertTrue(tiers.first().isPostQuantum)
        assertTrue(
            "Preferred tiers must never select RSA",
            tiers.none { it.keyAlgorithm.contains("RSA", ignoreCase = true) }
        )
        assertTrue(
            "Preferred tiers must never select P-256 / secp256r1 / prime256v1",
            tiers.none {
                it.curveOrKeySize.contains("256", ignoreCase = true) ||
                    it.curveOrKeySize.contains("prime256v1", ignoreCase = true)
            }
        )
    }

    @Test
    fun passwordPolicyRejectsWeakPasswordsAndAcceptsStrongOnes() {
        assertFalse(PasswordPolicy.validate("opacly123").isValid)
        assertFalse(PasswordPolicy.validate("weakpass").isValid)
        assertFalse(PasswordPolicy.validate("NoSymbol123").isValid)
        assertTrue(PasswordPolicy.validate("short1!A").isValid)

        val strong = PasswordPolicy.validate("Opacly#Parking2026!")
        assertTrue(strong.isValid)
        assertEquals("Very Strong", strong.label)
    }

    private fun resolveProjectFile(repoRelativePath: String): File {
        val fromRoot = File(repoRelativePath)
        if (fromRoot.exists()) return fromRoot

        val strippedAppPrefix = repoRelativePath.removePrefix("app/")
        val fromAppModule = File(strippedAppPrefix)
        if (fromAppModule.exists()) return fromAppModule

        return File("..", repoRelativePath)
    }
}
