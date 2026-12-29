package io.github.labushuya.emberlight.feature.space.join

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.labushuya.emberlight.share.client.GuestMembership
import io.github.labushuya.emberlight.share.client.GuestRole
import io.github.labushuya.emberlight.share.client.GuestSession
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
import java.security.GeneralSecurityException
import java.security.ProviderException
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

/** Meldet der Sitzung, ob die App im Vordergrund ist. */
private class ForegroundWatcher(
    private val session: GuestSession,
) : Application.ActivityLifecycleCallbacks {
    override fun onActivityStarted(activity: Activity) = session.setForeground(true)

    override fun onActivityStopped(activity: Activity) {
        if (!activity.isChangingConfigurations) session.setForeground(false)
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

    /** Eine Sitzung je Prozess. Sie überlebt den Wechsel des Bildschirms, etwa in die Galerie. */
    @Provides
    @Singleton
    fun provideGuestSession(
        @ApplicationContext context: Context,
        wifi: GuestWifi,
        store: GuestAccessStore,
        runs: SpaceRunRepository,
    ): GuestSession {
        val role =
            object : GuestRole {
                override suspend fun claim(): Boolean = DeviceRole.claimGuest { runs.findActive() != null }

                override fun release() = DeviceRole.releaseGuest()
            }
        val session =
            GuestSession(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                wifi = wifi,
                links = PinnedGuestLinks(),
                vault = StoredGuestVault(store),
                role = role,
                sdk = Build.VERSION.SDK_INT,
            )
        (context as Application).registerActivityLifecycleCallbacks(ForegroundWatcher(session))
        return session
    }
}
