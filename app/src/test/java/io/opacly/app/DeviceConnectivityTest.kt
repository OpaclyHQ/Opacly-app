package io.opacly.app

import android.app.Application
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.network.DeviceConnection
import io.opacly.app.data.network.deviceConnectivity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNetwork

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceConnectivityTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val manager get() = requireNotNull(app.getSystemService(ConnectivityManager::class.java))

    private fun capabilities(vararg flags: Int): NetworkCapabilities =
        Shadow.newInstanceOf(NetworkCapabilities::class.java).also { caps ->
            for (flag in flags) shadowOf(caps).addCapability(flag)
        }

    private val internet = NetworkCapabilities.NET_CAPABILITY_INTERNET
    private val validated = NetworkCapabilities.NET_CAPABILITY_VALIDATED

    @Test
    fun captiveAndUnvalidatedNetworksStayOfflineUntilValidationAndRecoverAfterLoss() = runTest {
        val service = shadowOf(manager)
        val network = requireNotNull(manager.activeNetwork)
        service.setNetworkCapabilities(network, capabilities(internet, NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL))
        val initial = service.networkCallbacks.toSet()
        val states = mutableListOf<DeviceConnection>()
        val observer = deviceConnectivity(app).distinctUntilChanged().onEach { states.add(it) }.launchIn(this)
        runCurrent()
        val callback = (service.networkCallbacks - initial).single()
        fun update(caps: NetworkCapabilities) {
            service.setNetworkCapabilities(network, caps)
            callback.onCapabilitiesChanged(network, caps)
            runCurrent()
        }
        update(capabilities(internet))
        update(capabilities(validated))
        assertEquals(listOf(DeviceConnection.OFFLINE), states)
        update(capabilities(internet, validated))
        service.setDefaultNetworkActive(false)
        callback.onLost(network)
        runCurrent()
        service.setDefaultNetworkActive(true)
        callback.onAvailable(network)
        runCurrent()
        assertEquals(
            listOf(DeviceConnection.OFFLINE, DeviceConnection.ONLINE, DeviceConnection.OFFLINE, DeviceConnection.ONLINE),
            states
        )
        observer.cancelAndJoin()
        assertEquals(initial, service.networkCallbacks)
    }

    @Test
    fun lateCallbacksFromPreviousDefaultDoNotOverrideValidatedHandoff() = runTest {
        val service = shadowOf(manager)
        val network = requireNotNull(manager.activeNetwork)
        service.setNetworkCapabilities(network, capabilities(internet, validated))
        val initial = service.networkCallbacks.toSet()
        val states = mutableListOf<DeviceConnection>()
        val observer = deviceConnectivity(app).distinctUntilChanged().onEach { states.add(it) }.launchIn(this)
        runCurrent()
        val callback = (service.networkCallbacks - initial).single()
        val previous = ShadowNetwork.newInstance(902)
        callback.onCapabilitiesChanged(previous, capabilities(internet))
        runCurrent()
        callback.onLost(previous)
        runCurrent()
        assertEquals(listOf(DeviceConnection.ONLINE), states)
        observer.cancelAndJoin()
        assertEquals(initial, service.networkCallbacks)
    }

    @Test
    fun restartSamplesCurrentCapabilitiesEvenWithoutAnInitialCallback() = runTest {
        val service = shadowOf(manager)
        val network = requireNotNull(manager.activeNetwork)
        service.setNetworkCapabilities(network, capabilities(internet, validated))
        assertEquals(DeviceConnection.ONLINE, deviceConnectivity(app).first())
        service.setNetworkCapabilities(network, capabilities(internet))
        assertEquals(DeviceConnection.OFFLINE, deviceConnectivity(app).first())
    }

    @Test
    fun missingServiceOrPermissionDoesNotAssumeConnectivity() = runTest {
        val absent = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? = null
        }
        val denied = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any = throw SecurityException()
        }
        assertEquals(DeviceConnection.UNKNOWN, deviceConnectivity(absent).first())
        assertEquals(DeviceConnection.UNKNOWN, deviceConnectivity(denied).first())
    }
}
