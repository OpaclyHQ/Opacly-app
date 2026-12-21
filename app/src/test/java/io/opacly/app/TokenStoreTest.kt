package io.opacly.app

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import io.opacly.app.data.security.TokenStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TokenStoreTest {
    private val prefs get() = ApplicationProvider.getApplicationContext<Application>()
        .getSharedPreferences("credentials-test", Context.MODE_PRIVATE)
    private val key by lazy { KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }
    private val marker = "private-fixture"

    private fun assertFailure(expected: StorageFailure, result: Result<*>) {
        val error = result.exceptionOrNull() as StorageException
        assertEquals(expected, error.reason)
        assertNull(error.cause)
        assertFalse(error.toString().contains(marker))
    }

    @Test
    fun emptyPreferencesSkipTheKeyAndTransientCreationFailureCanRetry() {
        var unavailable = true
        val store = TokenStore({ prefs }, {
            if (unavailable) throw ProviderException(marker)
            key
        }, {})
        assertNull(store.read().getOrThrow())
        assertFailure(StorageFailure.KEYSTORE, store.save(marker))
        assertTrue(prefs.all.isEmpty())
        unavailable = false
        store.save(marker).getOrThrow()
        assertEquals(setOf("enc_auth_token", "enc_auth_iv"), prefs.all.keys)
        assertFalse(prefs.all.toString().contains(marker))
        assertEquals(marker, store.read().getOrThrow())
        store.clear(invalidate = false).getOrThrow()
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun encryptionAndCommitFailureNeverReportSuccess() {
        val unusable = TokenStore({ prefs }, { SecretKeySpec(ByteArray(1), "AES") }, {})
        assertFailure(StorageFailure.ENCRYPTION, unusable.save(marker))
        val broken = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor by prefs.edit() {
                override fun commit() = false
            }
        }
        assertFailure(StorageFailure.PERSISTENCE, TokenStore({ broken }, { key }, {}).save(marker))
        assertTrue(prefs.all.isEmpty())
    }

    @Test
    fun corruptedOrIncompletePairIsDistinctFromInvalidationAndNoSession() {
        var invalidated = false
        var deleted = false
        val store = TokenStore({ prefs }, {
            if (invalidated) throw KeyPermanentlyInvalidatedException()
            key
        }, { deleted = true })
        store.save(marker).getOrThrow()
        invalidated = true
        assertFailure(StorageFailure.INVALIDATED, store.read())
        store.clear(invalidate = true).getOrThrow()
        assertTrue(deleted)
        assertNull(store.read().getOrThrow())

        invalidated = false
        store.save(marker).getOrThrow()
        assertTrue(prefs.edit().putString("enc_auth_token", "AA==").commit())
        assertFailure(StorageFailure.DECRYPTION, store.read())
        assertTrue(prefs.edit().remove("enc_auth_iv").commit())
        assertFailure(StorageFailure.DECRYPTION, store.read())
    }
}
