package io.github.labushuya.emberlight

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import dagger.hilt.android.HiltAndroidApp
import io.github.labushuya.emberlight.feature.space.guest.GuestMediaCache
import io.github.labushuya.emberlight.feature.space.guest.UploadPreparation
import io.github.labushuya.emberlight.feature.space.retention.RetentionWork
import io.github.labushuya.emberlight.share.server.SpaceServerService
import javax.inject.Inject
import javax.inject.Provider

@HiltAndroidApp
class EmberlightApplication :
    Application(),
    SingletonImageLoader.Factory {
    /** Provider statt direkter Instanz: Coil fragt den Loader erst beim ersten Bild, nach Hilts Injektion. */
    @Inject
    lateinit var imageLoader: Provider<ImageLoader>

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader.get()

    /**
     * Der periodische Lauf der Aufbewahrung (Paket 3.6c, ADR 0021) wird einmal je Prozessstart eingeplant. Ist er schon
     * eingeplant, bleibt er unverändert. In Tests mit einem anderen Application-Typ läuft er nicht.
     */
    override fun onCreate() {
        super.onCreate()
        RetentionWork.schedule(this)
        SpaceServerService.dismissStaleJoinNotice(this)
        // Reste aus dem Space eines anderen: Nach dem Ende des Prozesses gibt es keine Verbindung mehr dazu.
        val guestCache = GuestMediaCache.directoryOf(this)
        // Und Kopien, die beim Senden als Gast liegen geblieben sind.
        val uploadCopies = UploadPreparation.directoryOf(this)
        Thread {
            guestCache.deleteRecursively()
            uploadCopies.deleteRecursively()
        }.start()
    }
}
