package io.github.labushuya.emberlight.feature.space.guest

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.labushuya.emberlight.share.client.BoundedOutputStream
import io.github.labushuya.emberlight.share.client.GuestContent
import io.github.labushuya.emberlight.share.client.MediaBounds
import io.github.labushuya.emberlight.share.client.MediaItem
import io.github.labushuya.emberlight.share.client.ResponseTooLargeException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/** Gleichzeitige Ladevorgänge. Der Gastgeber begrenzt Anfragen und Downloads. */
private const val PARALLEL = 3
private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,64}")

/**
 * Vorschauen und angesehene Fotos des fremden Space. Liegt nur im Cache-Ordner der App (nie in Sicherungen) und fällt
 * beim Verlassen, Entfernen und Ende des Space weg.
 */
@Singleton
class GuestMediaCache
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val directory = directoryOf(context)
        private val slots = Semaphore(PARALLEL)

        /** Zählt jedes Leeren. Ein Ladevorgang, der darüber hinwegläuft, schreibt nichts zurück. */
        @Volatile
        private var generation = 0

        suspend fun preview(
            content: GuestContent,
            id: String,
        ): File? {
            val limit = MediaBounds.PREVIEW_MAX_BYTES
            return fetch(id, "preview") { content.preview(id, BoundedOutputStream(it, limit)) }
        }

        /** Das Original eines Fotos für die Vollbild-Ansicht. */
        suspend fun original(
            content: GuestContent,
            item: MediaItem,
        ): File? {
            if (!MediaBounds.allows(item)) return null
            return fetch(item.id, "original") { content.download(item.id, BoundedOutputStream(it, item.size)) }
        }

        @Synchronized
        fun clear() {
            generation++
            directory.deleteRecursively()
        }

        private suspend fun fetch(
            id: String,
            suffix: String,
            write: suspend (OutputStream) -> Unit,
        ): File? {
            if (!SAFE_ID.matches(id)) return null
            val target = File(directory, "$id.$suffix")
            val started = generation
            return withContext(Dispatchers.IO) {
                if (target.isFile) return@withContext target
                slots.withPermit {
                    var partial: File? = null
                    try {
                        directory.mkdirs()
                        val file = File.createTempFile("part", null, directory).also { partial = it }
                        file.outputStream().use { write(it) }
                        keep(file, target, started)
                    } catch (failure: IOException) {
                        null
                    } catch (oversized: ResponseTooLargeException) {
                        null
                    } finally {
                        partial?.delete()
                    }
                }
            }
        }

        @Synchronized
        private fun keep(
            file: File,
            target: File,
            started: Int,
        ): File? = if (generation == started && file.renameTo(target)) target else null

        companion object {
            fun directoryOf(context: Context): File = File(context.cacheDir, "guest-space")
        }
    }
