package io.opacly.app.data.security

// [SPEC VERIFIED: /.app/app_security.md - Hardware-backed AndroidKeyStore Encryption (AES/GCM)]
// [SPEC VERIFIED: /.app/app_migration_notes.md - Use SecureStorage instead of browser localStorage]
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal enum class StorageFailure { MISSING, KEYSTORE, ENCRYPTION, DECRYPTION, INVALIDATED, PERSISTENCE }

internal class StorageException(val reason: StorageFailure) : IOException(reason.name)

object SecureStorage {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "OpaclySecureAlias"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val KEY_SIZE_BITS = 256
    const val GCM_TAG_LENGTH_BITS = 128
    private const val PREFS_NAME = "opacly_secure_prefs"

    // A temporary provider failure must not permanently poison object initialization.
    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun key(create: Boolean): SecretKey {
        val store = keyStore()
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        if (!create || store.containsAlias(ALIAS)) throw StorageException(StorageFailure.INVALIDATED)
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(KEY_SIZE_BITS)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun store(context: Context) = TokenStore(
        preferences = { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) },
        key = ::key,
        deleteKey = { keyStore().deleteEntry(ALIAS) }
    )

    // Calls run on the session IO dispatcher or an OkHttp worker. Never interleave key rotation
    // or the two preference reads with a save from another caller.
    @Synchronized
    fun saveToken(context: Context, token: String): Result<Unit> = store(context).save(token)

    @Synchronized
    fun getToken(context: Context): Result<String?> = store(context).read()

    @Synchronized
    fun clearToken(context: Context, invalidate: Boolean = false): Result<Unit> = store(context).clear(invalidate)
}

internal class TokenStore(
    private val preferences: () -> SharedPreferences,
    private val key: (create: Boolean) -> SecretKey,
    private val deleteKey: () -> Unit
) {
    private companion object {
        const val KEY_TOKEN = "enc_auth_token"
        const val KEY_IV = "enc_auth_iv"
    }

    private inline fun <T> operation(reason: StorageFailure, block: () -> T): T = try {
        block()
    } catch (failure: StorageException) {
        throw failure
    } catch (_: KeyPermanentlyInvalidatedException) {
        throw StorageException(StorageFailure.INVALIDATED)
    } catch (_: UnrecoverableKeyException) {
        throw StorageException(StorageFailure.INVALIDATED)
    } catch (_: Exception) {
        // Never forward provider diagnostics, preferences or key material to the UI or logs.
        throw StorageException(reason)
    } catch (_: LinkageError) {
        throw StorageException(reason)
    }

    private inline fun <T> result(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (failure: StorageException) {
        Result.failure(failure)
    }

    fun save(token: String): Result<Unit> = result {
        val secret = operation(StorageFailure.KEYSTORE) { key(true) }
        val (encrypted, iv) = operation(StorageFailure.ENCRYPTION) {
            val cipher = Cipher.getInstance(SecureStorage.TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secret)
            Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP) to
                Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        }
        operation(StorageFailure.PERSISTENCE) {
            val editor = preferences().edit()
            editor.putString(KEY_TOKEN, encrypted)
            editor.putString(KEY_IV, iv)
            if (!editor.commit()) throw StorageException(StorageFailure.PERSISTENCE)
        }
    }

    fun read(): Result<String?> = result {
        val (encrypted, iv) = operation(StorageFailure.PERSISTENCE) {
            val prefs = preferences()
            prefs.getString(KEY_TOKEN, null) to prefs.getString(KEY_IV, null)
        }
        if (encrypted == null && iv == null) return@result null
        if (encrypted == null || iv == null) throw StorageException(StorageFailure.DECRYPTION)
        val secret = operation(StorageFailure.KEYSTORE) { key(false) }
        operation(StorageFailure.DECRYPTION) {
            val cipher = Cipher.getInstance(SecureStorage.TRANSFORMATION)
            val params = GCMParameterSpec(SecureStorage.GCM_TAG_LENGTH_BITS, Base64.decode(iv, Base64.DEFAULT))
            cipher.init(Cipher.DECRYPT_MODE, secret, params)
            String(cipher.doFinal(Base64.decode(encrypted, Base64.DEFAULT)), Charsets.UTF_8)
        }
    }

    fun clear(invalidate: Boolean): Result<Unit> = result {
        operation(StorageFailure.PERSISTENCE) {
            if (!preferences().edit().remove(KEY_TOKEN).remove(KEY_IV).commit()) {
                throw StorageException(StorageFailure.PERSISTENCE)
            }
        }
        if (invalidate) operation(StorageFailure.KEYSTORE) { deleteKey() }
    }
}
