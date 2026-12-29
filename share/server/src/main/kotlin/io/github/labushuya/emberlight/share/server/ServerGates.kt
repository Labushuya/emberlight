package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.ParticipantId
import java.util.concurrent.Semaphore

/**
 * Parallelitätsgrenzen (ADR 0013, Startwerte): Anfragen insgesamt, Uploads insgesamt und Uploads je Teilnehmer.
 * Ein Überschreiten wird sofort abgelehnt, nicht gewartet: Anfragen mit `503`, Uploads mit `429`.
 */
class ServerGates(
    private val requestLimit: Int = REQUEST_LIMIT,
    private val uploadLimit: Int = UPLOAD_LIMIT,
    private val uploadsPerParticipant: Int = UPLOADS_PER_PARTICIPANT,
    private val mediaLimit: Int = MEDIA_LIMIT,
) {
    init {
        require(requestLimit > 0 && uploadLimit > 0 && uploadsPerParticipant > 0 && mediaLimit > 0)
    }

    private val requests = Semaphore(requestLimit)
    private val media = Semaphore(mediaLimit)
    private val uploadsByParticipant = HashMap<ParticipantId, Int>()
    private var uploadsRunning = 0
    private val invitesByAddress = HashMap<String, Int>()
    private var invitesRunning = 0

    /** Belegt einen Anfrage-Platz. `false`, wenn alle belegt sind. Jeder Erfolg braucht ein [leaveRequest]. */
    fun tryEnterRequest(): Boolean = requests.tryAcquire()

    fun leaveRequest() {
        requests.release()
    }

    /**
     * Belegt einen Platz für einen Medien-Stream oder Download (ADR 0019). Zusätzlich zu [tryEnterRequest], nicht
     * darin enthalten. Vorschauen zählen nicht dazu. Jeder Erfolg braucht ein [leaveMedia].
     */
    fun tryEnterMedia(): Boolean = media.tryAcquire()

    fun leaveMedia() {
        media.release()
    }

    /**
     * Belegt einen Platz für eine Beitritts-Anfrage von [address]. Zusätzlich zu [tryEnterRequest]. Diese Anfragen
     * brauchen keinen Schlüssel, deshalb dürfen sie weder je Adresse noch zusammen alle Anfrage-Plätze belegen. Jeder
     * Erfolg braucht ein [leaveInvite].
     */
    @Synchronized
    fun tryEnterInvite(address: String): Boolean {
        val own = invitesByAddress[address] ?: 0
        if (invitesRunning >= INVITE_LIMIT || own >= INVITES_PER_ADDRESS) return false
        invitesRunning++
        invitesByAddress[address] = own + 1
        return true
    }

    @Synchronized
    fun leaveInvite(address: String) {
        val own = invitesByAddress[address] ?: return
        invitesRunning--
        if (own <= 1) invitesByAddress.remove(address) else invitesByAddress[address] = own - 1
    }

    /** Belegt einen Upload-Platz für [participant]. `false`, wenn die Gesamt- oder die eigene Grenze erreicht ist. */
    @Synchronized
    fun tryEnterUpload(participant: ParticipantId): Boolean {
        val own = uploadsByParticipant[participant] ?: 0
        if (uploadsRunning >= uploadLimit || own >= uploadsPerParticipant) return false
        uploadsRunning++
        uploadsByParticipant[participant] = own + 1
        return true
    }

    @Synchronized
    fun leaveUpload(participant: ParticipantId) {
        val own = uploadsByParticipant[participant] ?: return
        uploadsRunning--
        if (own <= 1) uploadsByParticipant.remove(participant) else uploadsByParticipant[participant] = own - 1
    }

    companion object {
        const val REQUEST_LIMIT = 16
        const val UPLOAD_LIMIT = 4
        const val UPLOADS_PER_PARTICIPANT = 2

        /** Gleichzeitige Beitritts-Anfragen (Beitritt und Vorschau), gesamt und je Adresse. */
        const val INVITE_LIMIT = 8
        const val INVITES_PER_ADDRESS = 2

        /** Gleichzeitige Medien-Streams und Downloads (ADR 0019). Vorschauen sind nicht begrenzt hier. */
        const val MEDIA_LIMIT = 4
    }
}
