package io.opacly.app.data.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.InvalidAlgorithmParameterException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.NoSuchAlgorithmException
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Crypto-agile asymmetric key manager backed by AndroidKeyStore.
 *
 * Key generation policy avoids ECDSA P-256 (secp256r1) for newly generated long-lived keys,
 * preferring hardware-backed post-quantum ML-DSA where available (Android 17+ / KeyMint PQC),
 * with deterministic fallback to ECDSA P-384 (secp384r1) and RSA-3072 (PSS).
 */
object CryptoAgileKeyManager {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val DEFAULT_SIGNING_ALIAS = "opacly_device_signing_key"

    enum class Failure { UNSUPPORTED_KEY, KEYSTORE_UNAVAILABLE, METADATA_UNAVAILABLE, SIGNATURE_FAILED }

    class SigningKeyException(val reason: Failure) : IllegalStateException("Signing key failure ($reason)")

    // Provider messages and causes can include aliases or request data.
    private inline fun <T> checked(failure: Failure, block: () -> T): T = try {
        block()
    } catch (known: SigningKeyException) {
        throw known
    } catch (_: Exception) {
        throw SigningKeyException(failure)
    }

    enum class AsymmetricAlgorithmTier(
        val keyAlgorithm: String,
        val signatureAlgorithm: String,
        val curveOrKeySize: String,
        val isPostQuantum: Boolean
    ) {
        ML_DSA(
            keyAlgorithm = "ML-DSA",
            signatureAlgorithm = "ML-DSA",
            curveOrKeySize = "ML-DSA-65",
            isPostQuantum = true
        ),
        ECDSA_P384(
            keyAlgorithm = KeyProperties.KEY_ALGORITHM_EC,
            signatureAlgorithm = "SHA384withECDSA",
            curveOrKeySize = "secp384r1",
            isPostQuantum = false
        ),
        RSA_3072(
            keyAlgorithm = KeyProperties.KEY_ALGORITHM_RSA,
            signatureAlgorithm = "SHA384withRSA/PSS",
            curveOrKeySize = "3072",
            isPostQuantum = false
        );

        companion object {
            /**
             * Ordered tier preference for newly generated long-lived keys.
             * ECDSA P-256 is intentionally excluded.
             */
            fun preferredOrder(): List<AsymmetricAlgorithmTier> = listOf(
                ML_DSA,
                ECDSA_P384,
                RSA_3072
            )

            fun forPrivateKeyAlgorithm(algorithm: String): AsymmetricAlgorithmTier {
                return when {
                    algorithm.equals("ML-DSA", ignoreCase = true) ||
                        algorithm.equals("ML-DSA-65", ignoreCase = true) -> ML_DSA
                    algorithm.equals(KeyProperties.KEY_ALGORITHM_EC, ignoreCase = true) -> ECDSA_P384
                    algorithm.equals(KeyProperties.KEY_ALGORITHM_RSA, ignoreCase = true) -> RSA_3072
                    else -> throw SigningKeyException(Failure.UNSUPPORTED_KEY)
                }
            }
        }
    }

    data class SigningKeyDescriptor(
        val alias: String,
        val tier: AsymmetricAlgorithmTier,
        val isInsideSecureHardware: Boolean
    ) {
        override fun toString() = "SigningKeyDescriptor(tier=$tier, hardware=$isInsideSecureHardware)"
    }

    internal data class KeyMetadata(val size: Int, val hardwareBacked: Boolean)

    fun getOrCreateSigningKey(alias: String = DEFAULT_SIGNING_ALIAS): SigningKeyDescriptor =
        resolveSigningKey(
            alias,
            existing = {
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                when (val entry = keyStore.getEntry(alias, null)) {
                    null -> null
                    is KeyStore.PrivateKeyEntry -> entry.privateKey
                    else -> throw SigningKeyException(Failure.UNSUPPORTED_KEY)
                }
            },
            generate = { generateKeyPairForTier(alias, it).private },
            inspect = ::inspectKey
        )

    internal fun resolveSigningKey(
        alias: String,
        existing: () -> PrivateKey?,
        generate: (AsymmetricAlgorithmTier) -> PrivateKey,
        inspect: (PrivateKey) -> KeyMetadata
    ): SigningKeyDescriptor = checked(Failure.KEYSTORE_UNAVAILABLE) {
        fun describe(key: PrivateKey): SigningKeyDescriptor {
            val tier = AsymmetricAlgorithmTier.forPrivateKeyAlgorithm(key.algorithm)
            val metadata = checked(Failure.METADATA_UNAVAILABLE) { inspect(key) }
            if ((tier == AsymmetricAlgorithmTier.ECDSA_P384 && metadata.size != 384) ||
                (tier == AsymmetricAlgorithmTier.RSA_3072 && metadata.size != 3072)
            ) throw SigningKeyException(Failure.UNSUPPORTED_KEY)
            return SigningKeyDescriptor(alias, tier, metadata.hardwareBacked)
        }

        existing()?.let { return@checked describe(it) }
        for (tier in AsymmetricAlgorithmTier.preferredOrder()) {
            // Only unsupported generation capabilities permit trying a different tier.
            val key = try {
                generate(tier)
            } catch (_: NoSuchAlgorithmException) {
                continue
            } catch (_: InvalidAlgorithmParameterException) {
                continue
            }
            val descriptor = describe(key)
            if (descriptor.tier != tier) throw SigningKeyException(Failure.UNSUPPORTED_KEY)
            return@checked descriptor
        }
        throw SigningKeyException(Failure.UNSUPPORTED_KEY)
    }

    fun signPayload(
        payload: ByteArray, alias: String = DEFAULT_SIGNING_ALIAS
    ): ByteArray = checked(Failure.SIGNATURE_FAILED) {
        val descriptor = getOrCreateSigningKey(alias)
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val privateKey = keyStore.getKey(alias, null) as? PrivateKey
            ?: throw SigningKeyException(Failure.KEYSTORE_UNAVAILABLE)

        Signature.getInstance(descriptor.tier.signatureAlgorithm).run {
            initSign(privateKey)
            update(payload)
            sign()
        }
    }

    fun verifyPayload(
        payload: ByteArray,
        signatureBytes: ByteArray,
        alias: String = DEFAULT_SIGNING_ALIAS
    ): Boolean = checked(Failure.SIGNATURE_FAILED) {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val cert = keyStore.getCertificate(alias) ?: return@checked false
        val tier = AsymmetricAlgorithmTier.forPrivateKeyAlgorithm(cert.publicKey.algorithm)
        Signature.getInstance(tier.signatureAlgorithm).run {
            initVerify(cert.publicKey)
            update(payload)
            verify(signatureBytes)
        }
    }

    private fun generateKeyPairForTier(alias: String, tier: AsymmetricAlgorithmTier): KeyPair {
        val purposes = KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        val specBuilder = KeyGenParameterSpec.Builder(alias, purposes)

        when (tier) {
            AsymmetricAlgorithmTier.ML_DSA -> {
                specBuilder.setDigests(KeyProperties.DIGEST_NONE)
            }
            AsymmetricAlgorithmTier.ECDSA_P384 -> {
                specBuilder
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp384r1"))
                    .setDigests(KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
            }
            AsymmetricAlgorithmTier.RSA_3072 -> {
                specBuilder
                    .setKeySize(3072)
                    .setDigests(KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PSS)
            }
        }

        val generator = KeyPairGenerator.getInstance(tier.keyAlgorithm, ANDROID_KEYSTORE)
        generator.initialize(specBuilder.build())
        return generator.generateKeyPair()
    }

    private fun inspectKey(privateKey: PrivateKey): KeyMetadata {
        val factory = KeyFactory.getInstance(privateKey.algorithm, ANDROID_KEYSTORE)
        val keyInfo = factory.getKeySpec(privateKey, KeyInfo::class.java)
        val hardwareBacked = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            when (keyInfo.securityLevel) {
                KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT, KeyProperties.SECURITY_LEVEL_STRONGBOX -> true
                KeyProperties.SECURITY_LEVEL_SOFTWARE -> false
                else -> throw SigningKeyException(Failure.METADATA_UNAVAILABLE)
            }
        } else {
            @Suppress("DEPRECATION")
            keyInfo.isInsideSecureHardware
        }
        return KeyMetadata(keyInfo.keySize, hardwareBacked)
    }
}
