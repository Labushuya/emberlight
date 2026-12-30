package io.github.labushuya.emberlight.feature.space.guest

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.labushuya.emberlight.feature.space.R
import io.github.labushuya.emberlight.share.client.GuestState
import io.github.labushuya.emberlight.share.client.Transfer
import io.github.labushuya.emberlight.share.server.SpaceServerService
import io.github.labushuya.emberlight.share.server.neutralOnLockScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private const val TAG = "EmberlightGuest"

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface GuestServiceEntry {
    fun guestRuntime(): GuestRuntime
}

private fun runtimeOf(context: Context): GuestRuntime =
    EntryPointAccessors.fromApplication(context.applicationContext, GuestServiceEntry::class.java).guestRuntime()

/** Was die Benachrichtigung zeigt. */
private data class Notice(
    val inSpace: Boolean,
    val spaceName: String,
    val connected: Boolean,
    val transfers: Int,
)

private fun noticeOf(
    state: GuestState,
    transfers: List<Transfer>,
): Notice {
    val name =
        when (state) {
            is GuestState.Joined -> state.spaceName
            is GuestState.Reconnecting -> state.spaceName
            else -> ""
        }
    return Notice(state.inSpace, name, state is GuestState.Joined, transfers.count { it.active })
}

/**
 * Hält die Verbindung zum Space und laufende Übertragungen bei App im Hintergrund und ausgeschaltetem Display. Läuft nur,
 * solange der Gast im Space ist. Nach dem Ende des Prozesses startet er nicht neu: Die Zugangsdaten des WLANs werden nie
 * gespeichert, es gäbe nichts zu halten.
 */
class GuestService : Service() {
    private val runtime: GuestRuntime by lazy { runtimeSource(this) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        NotificationManagerCompat
            .from(this)
            .createNotificationChannel(
                NotificationChannelCompat
                    .Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(getString(R.string.space_guest_channel))
                    .build(),
            )
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_LEAVE) runtime.session.leave()
        val notice = noticeOf(runtime.session.state.value, runtime.transfers.transfers.value)
        // Vordergrund zuerst: Android verlangt das nach startForegroundService in jedem Fall.
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification(notice),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } catch (refused: IllegalStateException) {
            Log.w(TAG, "Vordergrund-Start verweigert.")
            stopSelf()
            return START_NOT_STICKY
        } catch (refused: SecurityException) {
            Log.w(TAG, "Vordergrund-Start verweigert.")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!notice.inSpace) {
            finish()
        } else if (watching == null) {
            watching =
                scope.launch {
                    combine(runtime.session.state, runtime.transfers.transfers, ::noticeOf)
                        .distinctUntilChanged()
                        .collect {
                            if (it.inSpace) {
                                holdLocks(it.connected)
                                update(it)
                            } else {
                                finish()
                            }
                        }
                }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        holdLocks(false)
        super.onDestroy()
    }

    private fun finish() {
        watching?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @SuppressLint("MissingPermission")
    private fun update(notice: Notice) {
        // Ohne die Berechtigung läuft der Dienst trotzdem, nur ohne sichtbare Meldung.
        if (NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification(notice))
        }
    }

    private fun notification(notice: Notice): Notification {
        val text =
            when {
                !notice.connected -> {
                    getString(R.string.space_guest_notice_lost)
                }

                notice.transfers > 0 -> {
                    resources.getQuantityString(
                        R.plurals.space_guest_notice_transfers,
                        notice.transfers,
                        notice.transfers,
                    )
                }

                else -> {
                    getString(R.string.space_guest_notice_connected)
                }
            }
        val builder =
            NotificationCompat
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(getString(R.string.space_guest_notice_title, notice.spaceName))
                .setContentText(text)
                .setOngoing(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .neutralOnLockScreen(this, CHANNEL_ID, android.R.drawable.stat_sys_download_done)
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            launch.putExtra(SpaceServerService.EXTRA_ROUTE, ROUTE_OPEN_GUEST)
            launch.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            builder.setContentIntent(
                PendingIntent.getActivity(
                    this,
                    REQUEST_OPEN,
                    launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        val leave =
            PendingIntent.getService(
                this,
                REQUEST_LEAVE,
                Intent(this, GuestService::class.java).setAction(ACTION_LEAVE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        builder.addAction(0, getString(R.string.space_join_leave), leave)
        return builder.build()
    }

    /**
     * Sperren nur bei stehender Verbindung. Ohne sie gibt es nichts zu übertragen, und die Rückkehr wartet auf den
     * Vordergrund: Bei verschwundenem Gastgeber bliebe das Handy sonst wach, bis jemand die App öffnet. Ohne Zeitlimit
     * mit Absicht: Die Sperren gelten genau so lange wie die Verbindung. Lint sieht die Freigabe nicht („Wakelock“): Sie
     * folgt über den Aufruf mit `false`, spätestens aus onDestroy.
     */
    @SuppressLint("WakelockTimeout", "Wakelock")
    @Suppress("DEPRECATION")
    private fun holdLocks(connected: Boolean) {
        if (!connected) {
            wakeLock?.takeIf { it.isHeld }?.release()
            wifiLock?.takeIf { it.isHeld }?.release()
            return
        }
        val wake =
            wakeLock ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "emberlight:guest")
                .apply { setReferenceCounted(false) }
                .also { wakeLock = it }
        val wifi =
            wifiLock ?: (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "emberlight:guest")
                .apply { setReferenceCounted(false) }
                .also { wifiLock = it }
        wake.acquire()
        wifi.acquire()
    }

    companion object {
        const val ACTION_LEAVE = "io.github.labushuya.emberlight.feature.space.guest.LEAVE"
        const val ROUTE_OPEN_GUEST = "open_guest_space"
        const val CHANNEL_ID = "guest_space"
        private const val NOTIFICATION_ID = 4_101
        private const val REQUEST_OPEN = 4_102
        private const val REQUEST_LEAVE = 4_103

        /** Woher der Dienst den Aufenthalt nimmt. Tests setzen ihren eigenen. */
        internal var runtimeSource: (Context) -> GuestRuntime = ::runtimeOf

        /** Ob der Dienst in diesem Prozess läuft. */
        @Volatile
        var running = false
            private set
    }
}
