package io.opacly.app.data.security

// [SPEC VERIFIED: /.app/app_security.md - Hardware-backed AndroidKeyStore Encryption (AES/GCM)]
// [SPEC VERIFIED: /.app/app_migration_notes.md - Use SecureStorage instead of browser localStorage]
import android.content.Context
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object SecureStorage {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "OpaclySecureAlias"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val KEY_SIZE_BITS = 256
    const val GCM_TAG_LENGTH_BITS = 128
    private const val PREFS_NAME = "opacly_secure_prefs"
    private const val KEY_TOKEN = "enc_auth_token"
    private const val KEY_IV = "enc_auth_iv"

    init {
        try {
            val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
            if (!keyStore.containsAlias(ALIAS)) {
                val keyGenerator = KeyGenerator.getInstance("AES", PROVIDER)
                keyGenerator.init(
                    android.security.keystore.KeyGenParameterSpec.Builder(
                        ALIAS,
                        android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                                android.security.keystore.KeyProperties.PURPOSE_DECRYPT
                    )
                        .setKeySize(KEY_SIZE_BITS)
                        .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build()
                )
                keyGenerator.generateKey()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun getSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        return (keyStore.getEntry(ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
    }

    fun saveToken(context: Context, token: String) {
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getSecretKey())
            val iv = cipher.iv
            val encryptedBytes = cipher.doFinal(token.toByteArray(Charsets.UTF_8))

            val encryptedStr = Base64.encodeToString(encryptedBytes, Base64.DEFAULT)
            val ivStr = Base64.encodeToString(iv, Base64.DEFAULT)

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_TOKEN, encryptedStr)
                .putString(KEY_IV, ivStr)
                .apply()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getToken(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val encryptedStr = prefs.getString(KEY_TOKEN, null) ?: return null
        val ivStr = prefs.getString(KEY_IV, null) ?: return null

        return try {
            val encryptedBytes = Base64.decode(encryptedStr, Base64.DEFAULT)
            val iv = Base64.decode(ivStr, Base64.DEFAULT)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), GCMParameterSpec(128, iv))
            val decryptedBytes = cipher.doFinal(encryptedBytes)
            String(decryptedBytes, Charsets.UTF_8)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun clearToken(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_TOKEN).remove(KEY_IV).apply()
    }
}
