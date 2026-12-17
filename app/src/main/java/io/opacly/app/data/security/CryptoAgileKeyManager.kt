package io.opacly.app.data.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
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
                    algorithm.equals("ML-DSA", ignoreCase = true) -> ML_DSA
                    algorithm.equals(KeyProperties.KEY_ALGORITHM_EC, ignoreCase = true) -> ECDSA_P384
                    else -> RSA_3072
                }
            }
        }
    }

    data class SigningKeyDescriptor(
        val alias: String,
        val tier: AsymmetricAlgorithmTier,
        val isInsideSecureHardware: Boolean
    )

    fun getOrCreateSigningKey(alias: String = DEFAULT_SIGNING_ALIAS): SigningKeyDescriptor {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingEntry = keyStore.getEntry(alias, null) as? KeyStore.PrivateKeyEntry
        if (existingEntry != null) {
            val tier = AsymmetricAlgorithmTier.forPrivateKeyAlgorithm(existingEntry.privateKey.algorithm)
            return SigningKeyDescriptor(
                alias = alias,
                tier = tier,
                isInsideSecureHardware = isHardwareBacked(existingEntry.privateKey)
            )
        }

        var lastError: Throwable? = null
        for (tier in AsymmetricAlgorithmTier.preferredOrder()) {
            try {
                val keyPair = generateKeyPairForTier(alias, tier)
                return SigningKeyDescriptor(
                    alias = alias,
                    tier = tier,
                    isInsideSecureHardware = isHardwareBacked(keyPair.private)
                )
            } catch (t: Throwable) {
                lastError = t
            }
        }

        throw IllegalStateException(
            "Unable to provision any crypto-agile AndroidKeyStore signing key for alias=$alias",
            lastError
        )
    }

    fun signPayload(payload: ByteArray, alias: String = DEFAULT_SIGNING_ALIAS): ByteArray {
        val descriptor = getOrCreateSigningKey(alias)
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val privateKey = keyStore.getKey(alias, null) as? PrivateKey
            ?: throw IllegalStateException("Missing private key for alias=$alias")

        return Signature.getInstance(descriptor.tier.signatureAlgorithm).run {
            initSign(privateKey)
            update(payload)
            sign()
        }
    }

    fun verifyPayload(
        payload: ByteArray,
        signatureBytes: ByteArray,
        alias: String = DEFAULT_SIGNING_ALIAS
    ): Boolean {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val cert = keyStore.getCertificate(alias) ?: return false
        val tier = AsymmetricAlgorithmTier.forPrivateKeyAlgorithm(cert.publicKey.algorithm)
        return Signature.getInstance(tier.signatureAlgorithm).run {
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

    private fun isHardwareBacked(privateKey: PrivateKey): Boolean {
        return try {
            val factory = KeyFactory.getInstance(privateKey.algorithm, ANDROID_KEYSTORE)
            val keyInfo = factory.getKeySpec(privateKey, KeyInfo::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                    keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
            } else {
                @Suppress("DEPRECATION")
                keyInfo.isInsideSecureHardware
            }
        } catch (_: Throwable) {
            false
        }
    }
}
