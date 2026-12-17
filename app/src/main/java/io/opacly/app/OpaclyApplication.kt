package io.opacly.app

import android.app.Application
import io.opacly.app.data.network.TlsSecurityConfig

/**
 * Application entrypoint that installs bundled Conscrypt as the highest-priority
 * cryptographic provider before any networking or Keystore consumers initialize.
 */
class OpaclyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        TlsSecurityConfig.installConscryptProvider()
    }
}
