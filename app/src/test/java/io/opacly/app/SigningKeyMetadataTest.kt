package io.opacly.app

import io.opacly.app.data.security.CryptoAgileKeyManager
import io.opacly.app.data.security.CryptoAgileKeyManager.AsymmetricAlgorithmTier as Tier
import io.opacly.app.data.security.CryptoAgileKeyManager.Failure
import io.opacly.app.data.security.CryptoAgileKeyManager.KeyMetadata
import io.opacly.app.data.security.CryptoAgileKeyManager.SigningKeyException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.InvalidAlgorithmParameterException
import java.security.NoSuchAlgorithmException
import java.security.PrivateKey
import java.security.ProviderException

class SigningKeyMetadataTest {
    private val alias = "private-alias-marker"
    private val payload = "request-body-marker"

    private class FakeKey(private val name: String) : PrivateKey {
        override fun getAlgorithm() = name
        override fun getFormat(): String? = null
        override fun getEncoded(): ByteArray? = null
    }

    private fun resolve(
        existing: () -> PrivateKey? = { FakeKey("EC") },
        generate: (Tier) -> PrivateKey = { throw AssertionError("Unexpected key generation") },
        inspect: (PrivateKey) -> KeyMetadata = { KeyMetadata(384, true) }
    ) = CryptoAgileKeyManager.resolveSigningKey(alias, existing, generate, inspect)

    private fun expectFailure(reason: Failure, attempt: () -> Unit) {
        try {
            attempt()
            throw AssertionError("Expected $reason")
        } catch (error: SigningKeyException) {
            assertEquals(reason, error.reason)
            assertNull(error.cause)
            assertFalse(error.toString().contains(alias))
            assertFalse(error.toString().contains(payload))
        }
    }

    @Test
    fun existingKeyUsesVerifiedMetadataWithoutRegeneration() {
        for (hardware in listOf(true, false)) {
            val key = resolve(inspect = { KeyMetadata(384, hardware) })
            assertEquals(Tier.ECDSA_P384, key.tier)
            assertEquals(hardware, key.isInsideSecureHardware)
            assertFalse(key.toString().contains(alias))
        }
    }

    @Test
    fun unrecognizedOrMismatchedKeysAreNeverRelabeledOrReplaced() {
        expectFailure(Failure.UNSUPPORTED_KEY) { resolve(existing = { FakeKey(payload) }) }
        expectFailure(Failure.UNSUPPORTED_KEY) { resolve(inspect = { KeyMetadata(256, true) }) }
        expectFailure(Failure.UNSUPPORTED_KEY) {
            resolve(existing = { FakeKey("RSA") }, inspect = { KeyMetadata(2048, false) })
        }
        expectFailure(Failure.UNSUPPORTED_KEY) {
            resolve(existing = { FakeKey("RSA") }, inspect = { KeyMetadata(3072, false) })
        }
    }

    @Test
    fun onlyUnsupportedGenerationCapabilitiesAdvanceTheTier() {
        val attempts = mutableListOf<Tier>()
        val key = resolve(
            existing = { null },
            generate = { tier ->
                attempts.add(tier)
                when (tier) {
                    Tier.ML_DSA -> throw NoSuchAlgorithmException(payload)
                    Tier.ECDSA_P384 -> FakeKey("EC")
                }
            },
            inspect = { KeyMetadata(384, false) }
        )
        assertEquals(listOf(Tier.ML_DSA, Tier.ECDSA_P384), attempts)
        assertEquals(Tier.ECDSA_P384, key.tier)
        expectFailure(Failure.UNSUPPORTED_KEY) {
            resolve(existing = { null }, generate = { throw NoSuchAlgorithmException(payload) })
        }
        val paramFallbackAttempts = mutableListOf<Tier>()
        val paramFallbackKey = resolve(
            existing = { null },
            generate = { tier ->
                paramFallbackAttempts.add(tier)
                when (tier) {
                    Tier.ML_DSA -> throw InvalidAlgorithmParameterException(payload)
                    Tier.ECDSA_P384 -> FakeKey("EC")
                }
            },
            inspect = { KeyMetadata(384, false) }
        )
        assertEquals(listOf(Tier.ML_DSA, Tier.ECDSA_P384), paramFallbackAttempts)
        assertEquals(Tier.ECDSA_P384, paramFallbackKey.tier)
    }

    @Test
    fun providerFailureStopsGenerationAndSanitizesDiagnostics() {
        val attempts = mutableListOf<Tier>()
        expectFailure(Failure.KEYSTORE_UNAVAILABLE) {
            resolve(existing = { null }, generate = {
                attempts.add(it)
                throw ProviderException("$alias $payload")
            })
        }
        assertEquals(listOf(Tier.ML_DSA), attempts)
        expectFailure(Failure.KEYSTORE_UNAVAILABLE) {
            resolve(existing = { throw ProviderException("$alias $payload") })
        }
    }

    @Test
    fun unavailableMetadataNeverReportsSoftwareOrRetriesGeneration() {
        expectFailure(Failure.METADATA_UNAVAILABLE) {
            resolve(inspect = { throw NoSuchAlgorithmException(payload) })
        }
        val attempts = mutableListOf<Tier>()
        expectFailure(Failure.METADATA_UNAVAILABLE) {
            resolve(
                existing = { null },
                generate = {
                    attempts.add(it)
                    FakeKey(it.keyAlgorithm)
                },
                inspect = { throw NoSuchAlgorithmException(payload) }
            )
        }
        assertEquals(listOf(Tier.ML_DSA), attempts)
    }
}
