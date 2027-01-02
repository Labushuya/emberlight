package io.github.labushuya.emberlight.feature.space.join

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.labushuya.emberlight.feature.space.guest.GuestService
import io.github.labushuya.emberlight.share.client.GuestMembership
import io.github.labushuya.emberlight.share.client.GuestRole
import io.github.labushuya.emberlight.share.client.GuestSession
import io.github.labushuya.emberlight.share.client.GuestTrace
import io.github.labushuya.emberlight.share.client.GuestTraceSwitch
import io.github.labushuya.emberlight.share.client.GuestVault
import io.github.labushuya.emberlight.share.client.GuestWifi
import io.github.labushuya.emberlight.share.client.PinnedGuestLinks
import io.github.labushuya.emberlight.share.server.DeviceRole
import io.github.labushuya.emberlight.share.space.guest.GuestAccess
import io.github.labushuya.emberlight.share.space.guest.GuestAccessStore
import io.github.labushuya.emberlight.share.space.run.SpaceRunRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.Optional
import javax.inject.Singleton

/** Die Ablage des Zugangs für die Sitzung. Scheitert der Keystore, bleibt der Zugang nur im Speicher. */
internal class StoredGuestVault(
    private val store: GuestAccessStore,
) : GuestVault {
    override fun load(): GuestMembership? = store.load()?.let(::membershipOf)

    override fun remembered(): GuestMembership? = store.remembered()?.let(::membershipOf)

    private fun membershipOf(access: GuestAccess) =
        GuestMembership(access.fingerprint, access.spaceId, access.spaceName, access.token, access.endsAtEpochSeconds)

    override fun save(membership: GuestMembership) {
        try {
            store.save(
                GuestAccess(
                    membership.fingerprint,
                    membership.spaceId,
                    membership.spaceName,
                    membership.token,
                    membership.endsAtEpochSeconds,
                ),
            )
        } catch (unavailable: GeneralSecurityException) {
            store.clear()
        } catch (unavailable: ProviderException) {
            store.clear()
        }
    }

    override fun extend(endsAtEpochSeconds: Long) = store.extend(endsAtEpochSeconds)

    override fun clear() = store.clear()
}

/**
 * Meldet der Sitzung, ob die App im Vordergrund ist: solange mindestens eine Activity gestartet ist. Eine neue Activity
 * startet, bevor die alte stoppt (CLEAR_TASK, zweite Instanz), daher zählt die Menge und nicht der letzte Aufruf. Eine
 * Menge statt eines Zählers, weil eine vor der Registrierung gestartete Activity sonst eine fremde abzöge.
 */
internal class ForegroundWatcher(
    private val report: (Boolean) -> Unit,
) : Application.ActivityLifecycleCallbacks {
    private val started = mutableSetOf<Activity>()

    override fun onActivityStarted(activity: Activity) {
        started += activity
        report(true)
    }

    override fun onActivityStopped(activity: Activity) {
        started -= activity
        // Beim Konfigurationswechsel folgt sofort die neue Activity: Das ist kein Verlassen.
        if (started.isEmpty() && !activity.isChangingConfigurations) report(false)
    }

    override fun onActivityCreated(
        activity: Activity,
        savedInstanceState: Bundle?,
    ) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(
        activity: Activity,
        outState: Bundle,
    ) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}

/** Ob aufgezeichnet wird, entscheidet der Build: Nur `src/devtools` stellt den Schalter bereit. */
@Module
@InstallIn(SingletonComponent::class)
abstract class GuestTraceModule {
    @BindsOptionalOf
    abstract fun traceSwitch(): GuestTraceSwitch
}

@Module
@InstallIn(SingletonComponent::class)
object GuestModule {
    @Provides
    @Singleton
    fun provideGuestWifi(
        @ApplicationContext context: Context,
    ): GuestWifi = AndroidGuestWifi(context)

    @Provides
    @Singleton
    fun provideGuestAccessStore(
        @ApplicationContext context: Context,
    ): GuestAccessStore = GuestAccessStore.of(context)

    /**
     * Zeitpunkte der WLAN-Anfragen für den Gerätetest, aufgezeichnet nur mit dem Debug-Einstieg. Neben jedem Eintrag: ob der
     * Vordergrunddienst läuft und wie viele WLAN-Netze das Gerät gerade hält. Keine Namen und Adressen.
     */
    @Provides
    @Singleton
    fun provideGuestTrace(
        @ApplicationContext context: Context,
        switch: Optional<GuestTraceSwitch>,
    ): GuestTrace {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return GuestTrace(
            recording = switch.isPresent,
            surroundings = {
                @Suppress("DEPRECATION")
                val wifiNetworks =
                    connectivity.allNetworks.count {
                        connectivity.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ==
                            true
                    }
                "dienst=${if (GuestService.running) "an" else "aus"} wlan-netze=$wifiNetworks"
            },
        )
    }

    /** Eine Sitzung je Prozess. Sie überlebt den Wechsel des Bildschirms, etwa in die Galerie. */
    @Provides
    @Singleton
    fun provideGuestSession(
        @ApplicationContext context: Context,
        wifi: GuestWifi,
        store: GuestAccessStore,
        runs: SpaceRunRepository,
        trace: GuestTrace,
    ): GuestSession {
        val role =
            object : GuestRole {
                override suspend fun claim(): Boolean = DeviceRole.claimGuest { runs.findActive() != null }

                override fun release() = DeviceRole.releaseGuest()
            }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch { wifi.enabled.collect { trace.record("wlan=${if (it) "an" else "aus"}") } }
        val session =
            GuestSession(
                scope = scope,
                wifi = wifi,
                links = PinnedGuestLinks(),
                vault = StoredGuestVault(store),
                role = role,
                sdk = Build.VERSION.SDK_INT,
                elapsedMillis = SystemClock::elapsedRealtime,
                trace = trace,
            )
        (context as Application).registerActivityLifecycleCallbacks(ForegroundWatcher(session::setForeground))
        return session
    }
}
