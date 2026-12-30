package io.github.labushuya.emberlight.feature.space.media

import android.util.Log
import io.github.labushuya.emberlight.share.space.MediaId
import io.github.labushuya.emberlight.share.space.SpaceId
import io.github.labushuya.emberlight.share.space.SpaceVault
import io.github.labushuya.emberlight.share.space.SpaceVaults
import io.github.labushuya.emberlight.share.space.participants.InviteSecretCipher
import io.github.labushuya.emberlight.share.space.preview.PreviewLookup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dateien für die Medienansicht des Gastgebers (Paket 3.5c): Vorschau, HEIC-Ansicht und Original aus dem Space-Speicher. Nie
 * aus dem MediaStore, die Galerie bleibt getrennt (ADR 0014, KONZEPT Spaces). Die Dateien liefert die Vault, wie auch die
 * Medienrouten des Servers.
 */
@Singleton
class HostMediaStore
    @Inject
    constructor(
        private val vaults: SpaceVaults,
        private val cipher: InviteSecretCipher,
    ) {
        /**
         * Original für den Rückfall, wenn die Vorschau fehlgeschlagen ist (Hotfix 2). Die Oberfläche verkleinert es beim
         * Laden. Der Pfad liegt im Space-Speicher, nie im MediaStore.
         */
        suspend fun originalFile(
            spaceId: SpaceId,
            id: MediaId,
        ): File? = fromSpace(spaceId) { it.contentOf(id)?.path?.toFile() }

        /** Vorschau (320 px) für die Kachel. `null`, solange sie nicht bereit ist. */
        suspend fun previewFile(
            spaceId: SpaceId,
            id: MediaId,
        ): File? = fromSpace(spaceId) { (it.previewOf(id) as? PreviewLookup.Ready)?.path?.toFile() }

        /** Datei für die Detailansicht. HEIC/HEIF zeigt die 1600-px-Ansicht, andere Medien das Original. */
        suspend fun detailFile(
            spaceId: SpaceId,
            id: MediaId,
            heic: Boolean,
        ): File? =
            fromSpace(spaceId) {
                if (heic) {
                    (it.viewOf(id) as? PreviewLookup.Ready)?.path?.toFile()
                } else {
                    it.contentOf(id)?.path?.toFile()
                }
            }

        /**
         * Die Aufrufer sind Ansichten: Eine Ausnahme liefe bis zum Haupt-Thread und beendete den Gastgeber samt Space.
         * Ein Lesefehler im Space-Speicher gilt deshalb als „nicht vorhanden“ und wird nur mit seiner Art protokolliert.
         */
        private suspend fun fromSpace(
            spaceId: SpaceId,
            read: suspend (SpaceVault) -> File?,
        ): File? =
            withContext(Dispatchers.IO) {
                try {
                    vaults.vaultOf(spaceId, cipher)?.let { read(it) }
                } catch (failure: IOException) {
                    Log.w(TAG, "Space-Datei nicht lesbar: ${failure.javaClass.simpleName}")
                    null
                }
            }

        private companion object {
            const val TAG = "EmberlightSpaceMedia"
        }
    }
