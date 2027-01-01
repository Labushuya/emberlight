package io.github.labushuya.emberlight.share.space.guest

import android.content.Context
import android.content.SharedPreferences
import io.github.labushuya.emberlight.share.space.participants.AndroidKeyStoreInviteSecretCipher
import io.github.labushuya.emberlight.share.space.participants.InviteSecretCipher
import io.github.labushuya.emberlight.share.space.participants.InviteSecretUnreadableException
import io.github.labushuya.emberlight.share.space.participants.SealedInvite
import java.util.Base64

/** Zugang eines Gasts. [token] ist geheim, [toString] nennt keine Werte. */
class GuestAccess(
    val fingerprint: String,
    val spaceId: String,
    val spaceName: String,
    val token: String,
    val endsAtEpochSeconds: Long,
) {
    override fun toString(): String = "GuestAccess(***)"
}

/** Spielraum nach dem Ende, weil die Uhren beider Handys abweichen können. */
private const val CLOCK_TOLERANCE_SECONDS = 300L
private const val MILLIS = 1_000L

/** So lange bleibt ein Zugang nach dem zuletzt bekannten Ende gemerkt, falls der Gastgeber verlängert hat. */
private const val REMEMBER_SECONDS = 7L * 86_400

private const val FINGERPRINT = "fingerprint"
private const val SPACE_ID = "space-id"
private const val SPACE_NAME = "space-name"
private const val TOKEN = "token"
private const val TOKEN_IV = "token-iv"
private const val ENDS_AT = "ends-at"
private const val DISPLAY_NAME = "display-name"

private val ACCESS_KEYS = listOf(FINGERPRINT, SPACE_ID, SPACE_NAME, TOKEN, TOKEN_IV, ENDS_AT)

/**
 * Das Wenige, das ein Gast über das Ende der App hinaus behält: Fingerabdruck des Gastgebers, Space, Ende und der Token,
 * verschlüsselt mit einem Schlüssel aus dem Keystore. Netzname und Passwort des Hotspots und das Einladungsgeheimnis
 * werden nie gespeichert. Der Zugang fällt beim Verlassen, beim Entfernen und beim gemeldeten Ende weg. Nach dem
 * zuletzt bekannten Ende macht er das Handy nicht mehr zum Gast ([spaceName], [load]), bleibt aber sieben Tage gemerkt
 * ([remembered]): Hat der Gastgeber während einer Trennung verlängert, führt ein neuer Scan ohne neue Zulassung zurück.
 * Die App ist von Sicherungen ausgenommen (`allowBackup="false"`).
 */
class GuestAccessStore(
    private val preferences: SharedPreferences,
    private val cipher: InviteSecretCipher,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /** Name des Space, in dem dieses Handy Gast ist, sonst `null`. Entschlüsselt nichts. */
    fun spaceName(): String? {
        if (!preferences.contains(TOKEN)) return null
        if (secondsPastEnd() > CLOCK_TOLERANCE_SECONDS) return null
        return preferences.getString(SPACE_NAME, null)
    }

    /** Der Zugang, solange der Space nach der Uhr läuft. */
    fun load(): GuestAccess? = if (spaceName() == null) null else remembered()

    /** Der Zugang für die Rückkehr, auch kurz nach dem zuletzt bekannten Ende. */
    fun remembered(): GuestAccess? {
        if (!preferences.contains(TOKEN)) return null
        if (secondsPastEnd() > REMEMBER_SECONDS) {
            clear()
            return null
        }
        val spaceName = preferences.getString(SPACE_NAME, null) ?: return null
        return try {
            val sealed =
                SealedInvite(
                    ciphertext = decode(TOKEN),
                    iv = decode(TOKEN_IV),
                )
            GuestAccess(
                fingerprint = preferences.getString(FINGERPRINT, null).orEmpty(),
                spaceId = preferences.getString(SPACE_ID, null).orEmpty(),
                spaceName = spaceName,
                token = cipher.open(sealed),
                endsAtEpochSeconds = preferences.getLong(ENDS_AT, 0),
            )
        } catch (unreadable: InviteSecretUnreadableException) {
            clear()
            null
        } catch (broken: IllegalArgumentException) {
            clear()
            null
        }
    }

    fun save(access: GuestAccess) {
        val sealed = cipher.seal(access.token)
        preferences
            .edit()
            .putString(FINGERPRINT, access.fingerprint)
            .putString(SPACE_ID, access.spaceId)
            .putString(SPACE_NAME, access.spaceName)
            .putString(TOKEN, Base64.getEncoder().encodeToString(sealed.ciphertext))
            .putString(TOKEN_IV, Base64.getEncoder().encodeToString(sealed.iv))
            .putLong(ENDS_AT, access.endsAtEpochSeconds)
            .apply()
    }

    fun extend(endsAtEpochSeconds: Long) {
        if (preferences.contains(TOKEN)) preferences.edit().putLong(ENDS_AT, endsAtEpochSeconds).apply()
    }

    fun clear() {
        val editor = preferences.edit()
        ACCESS_KEYS.forEach { editor.remove(it) }
        editor.apply()
    }

    private fun secondsPastEnd(): Long = nowMillis() / MILLIS - preferences.getLong(ENDS_AT, 0)

    /** Der zuletzt benutzte eigene Name, zum Vorbelegen. */
    var displayName: String
        get() = preferences.getString(DISPLAY_NAME, null).orEmpty()
        set(value) = preferences.edit().putString(DISPLAY_NAME, value).apply()

    private fun decode(key: String): ByteArray = Base64.getDecoder().decode(preferences.getString(key, null).orEmpty())

    companion object {
        private const val PREFERENCES = "emberlight.guest"
        private const val KEY_ALIAS = "emberlight.guest.token.v1"

        fun of(context: Context): GuestAccessStore =
            GuestAccessStore(
                context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE),
                AndroidKeyStoreInviteSecretCipher(KEY_ALIAS),
            )
    }
}
