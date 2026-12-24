package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.*
import io.opacly.app.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.net.SocketTimeoutException
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class GateVerificationTest {
    private val server = FixtureBookingApi()
    private val requests = mutableListOf<GateVerifyRequest>()
    private val keys = mutableListOf<String>()
    private var beforeEntry: suspend () -> Response<BookingActionResponse>? = { null }
    private var role = "DRIVER"
    private lateinit var model: ParkingViewModel
    private lateinit var target: GateTarget

    private val session = object : SessionTokens {
        private var value: String? = null
        override fun get() = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }

    private val api = object : OpaclyApi, BookingApi by server {
        override suspend fun login(email: String, password: String) =
            Response.success(TokenResponse("test-session", "bearer", email, "Driver", "DRIVER", wallet_balance = 0.0))
        override suspend fun getFeatureFlags() = Response.success(emptyList<FeatureFlag>())
        override suspend fun register(request: RegisterRequest) = error("unused")
        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) = error("unused")
        override suspend fun getUsers() = error("unused")
        override suspend fun deleteUser(email: String) = error("unused")

        override suspend fun checkInBooking(id: Long, key: String, request: GateVerifyRequest): Response<BookingActionResponse> {
            requests.add(request)
            keys.add(key)
            return beforeEntry() ?: server.checkInBooking(id, key, request)
        }

        override suspend fun checkoutBooking(id: Long, key: String, request: GateVerifyRequest): Response<BookingActionResponse> {
            requests.add(request)
            return server.checkoutBooking(id, key, request)
        }
    }

    private fun scenario(test: suspend () -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    server.createBooking("reservation", CreateBookingRequest(
                        7L, "2026-08-10T08:00:00Z", "2026-08-10T09:00:00Z", "CAR1", "direct"
                    ))
                    val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    model = ParkingViewModel(app, db, { api }, session, bookingApiFactory = { api },
                        connectivity = flowOf(DeviceConnection.ONLINE), verifySession = {
                            Response.success(AuthMeResponse(true, AccountIdentity(17, "driver@example.test", role, true)))
                        }, chat = { _, _, _ -> "" })
                    try {
                        withTimeout(15_000) {
                            model.sessionStatus.first { it == SessionStatus.SignedOut }
                            val login = CompletableDeferred<UserProfile?>()
                            model.loginUser("driver@example.test", "test-password") { login.complete(it) }
                            assertNotNull(login.await())
                            model.bookingsRefreshing.first { !it }
                            val row = model.bookings.first { it.size == 1 }.single()
                            model.openGate(row, entry = true)
                            target = requireNotNull(model.gateTarget.value)
                            test()
                        }
                    } finally {
                        model.viewModelScope.coroutineContext.job.cancelAndJoin()
                        db.close()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    @Test fun leadingZeroProofsUseTheCorrectServerBookingDirectionAndVersion() = scenario {
        assertNull(model.verifyGate(target, "0123"))
        model.bookings.first { it.single().status == "ACTIVE" }
        assertNotNull(model.verifyGate(target, "0123"))
        model.closeGate()
        model.openGate(model.bookings.value.single(), entry = false)
        assertNull(model.verifyGate(requireNotNull(model.gateTarget.value), "0456"))
        model.bookings.first { it.single().status == "COMPLETED" }
        assertEquals(listOf(GateVerifyRequest("0123", "entry", 1L), GateVerifyRequest("0456", "exit", 2L)), requests)
    }

    @Test fun rejectedExpiredAndInterruptedAttemptsRemainPendingUntilConfirmedRetry() = scenario {
        beforeEntry = {
            when (requests.size) {
                1 -> Response.error(422, "private".toResponseBody())
                2 -> Response.error(410, "private".toResponseBody())
                3 -> throw SocketTimeoutException("private")
                else -> null
            }
        }
        for ((proof, reason) in listOf("9999" to "rejected", "0182" to "expired", "0123" to "connection")) {
            val error = requireNotNull(model.verifyGate(target, proof))
            assertTrue(error.contains(reason, ignoreCase = true))
            assertFalse(error.contains("private") || error.contains(proof))
            assertEquals("PENDING", model.bookings.value.single().status)
            assertFalse(model.mutationPending.value)
        }
        assertNull(model.verifyGate(target, "0123"))
        assertEquals(4, keys.size)
        assertEquals(3, keys.distinct().size)
        assertEquals(keys[2], keys[3])
    }

    @Test fun secondSubmissionDuringVerificationNeverReachesTheServer() = scenario {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        beforeEntry = { entered.complete(Unit); release.await(); null }
        coroutineScope {
            val first = async { model.verifyGate(target, "0123") }
            entered.await()
            try {
                assertTrue(model.mutationPending.value)
                assertNotNull(model.verifyGate(target, "0123"))
                assertNotNull(model.verifyGate(target, "0456"))
                assertEquals("PENDING", model.bookings.value.single().status)
                assertEquals(1, requests.size)
            } finally {
                release.complete(Unit)
            }
            assertNull(first.await())
        }
    }

    @Test fun foregroundRevalidationKeepsTheSameTargetOnlyForTheVerifiedDriver() = scenario {
        model.revalidateSession()
        assertNull(model.userProfile.value)
        model.sessionStatus.first { it is SessionStatus.Verified }
        assertSame(target, model.gateTarget.value)
        role = "OWNER"
        model.revalidateSession()
        model.sessionStatus.first { it is SessionStatus.Verified }
        assertNull(model.gateTarget.value)
        assertNotNull(model.verifyGate(target, "0123"))
        assertTrue(requests.isEmpty())
    }

    @Test fun staleTargetWrongDirectionMalformedProofAndLogoutCannotVerify() = scenario {
        assertNotNull(model.verifyGate(GateTarget(target.bookingId, target.serverId + 1, true), "0123"))
        assertNotNull(model.verifyGate(GateTarget(target.bookingId, target.serverId, false), "0456"))
        assertNotNull(model.verifyGate(target, "123"))
        val signedOut = CompletableDeferred<Unit>()
        model.logOut { signedOut.complete(Unit) }
        signedOut.await()
        assertNull(model.gateTarget.value)
        assertNotNull(model.verifyGate(target, "0123"))
        assertTrue(requests.isEmpty())
    }

    @Test fun reopeningTheSameBookingRejectsThePreviousScannerCallback() = scenario {
        model.closeGate()
        model.openGate(model.bookings.value.single(), entry = true)
        val reopened = requireNotNull(model.gateTarget.value)
        assertNotSame(target, reopened)
        assertNotNull(model.verifyGate(target, "0123"))
        assertTrue(requests.isEmpty())
        assertNull(model.verifyGate(reopened, "0123"))
        assertEquals(1, requests.size)
    }
}
