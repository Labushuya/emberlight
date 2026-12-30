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
    private val invites = AddressSlots(INVITE_LIMIT, INVITES_PER_ADDRESS)

    /** Belegt einen Anfrage-Platz. `false`, wenn alle belegt sind. Jeder Erfolg braucht ein [leaveRequest]. */
    fun tryEnterRequest(): Boolean = requests.tryAcquire()

    fun leaveRequest() {
        requests.release()
    }

    /**
     * Belegt einen Platz für einen Download (ADR 0019). Zusätzlich zu [tryEnterRequest], nicht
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
    fun tryEnterInvite(address: String): Boolean = invites.tryEnter(address)

    fun leaveInvite(address: String) = invites.leave(address)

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

        /** Gleichzeitige Beitritts-Anfragen (Anfrage, Stand, Zurückziehen), gesamt und je Adresse. */
        const val INVITE_LIMIT = 8
        const val INVITES_PER_ADDRESS = 2

        /** Gleichzeitige Downloads (ADR 0019). Vorschauen sind nicht begrenzt hier. */
        const val MEDIA_LIMIT = 4
    }
}

/** Plätze mit Gesamtgrenze und Grenze je Absenderadresse. */
private class AddressSlots(
    private val limit: Int,
    private val perAddress: Int,
) {
    private val byAddress = HashMap<String, Int>()
    private var running = 0

    @Synchronized
    fun tryEnter(address: String): Boolean {
        val own = byAddress[address] ?: 0
        if (running >= limit || own >= perAddress) return false
        running++
        byAddress[address] = own + 1
        return true
    }

    @Synchronized
    fun leave(address: String) {
        val own = byAddress[address] ?: return
        running--
        if (own <= 1) byAddress.remove(address) else byAddress[address] = own - 1
    }
}
