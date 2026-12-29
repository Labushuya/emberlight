package io.github.labushuya.emberlight.share.space.guest

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.labushuya.emberlight.share.space.participants.InviteSecretCipher
import io.github.labushuya.emberlight.share.space.participants.InviteSecretUnreadableException
import io.github.labushuya.emberlight.share.space.participants.SealedInvite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Dreht die Bytes um, damit der Klartext nicht in der Ablage steht. */
private class ReversingCipher : InviteSecretCipher {
    var broken = false

    override fun seal(plaintext: String): SealedInvite =
        SealedInvite(plaintext.toByteArray().reversedArray(), ByteArray(12))

    override fun open(sealed: SealedInvite): String {
        if (broken) throw InviteSecretUnreadableException()
        return String(sealed.ciphertext.reversedArray())
    }
}

/** Was ein Gast behält, und wann es verschwindet (ADR 0032). */
@RunWith(RobolectricTestRunner::class)
class GuestAccessStoreTest {
    private val preferences =
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("guest-test", Context.MODE_PRIVATE)
    private val cipher = ReversingCipher()
    private var now = 1_000_000L
    private val store = GuestAccessStore(preferences, cipher) { now * 1_000 }

    private fun access(endsAt: Long = now + 3_600) =
        GuestAccess("abcd", "space-1", "Grillabend", "geheimer-token", endsAt)

    @Test
    fun theAccessSurvivesAndTheTokenIsNeverStoredInClearText() {
        store.save(access())

        val loaded = checkNotNull(GuestAccessStore(preferences, cipher) { now * 1_000 }.load())

        assertEquals("geheimer-token", loaded.token)
        assertEquals("space-1", loaded.spaceId)
        assertEquals("Grillabend", store.spaceName())
        assertTrue(preferences.all.values.none { "geheimer-token" in it.toString() })
    }

    @Test
    fun onlyTheseValuesAreStored() {
        store.save(access())

        assertEquals(
            setOf("fingerprint", "space-id", "space-name", "token", "token-iv", "ends-at"),
            preferences.all.keys,
        )
    }

    @Test
    fun itExpiresAfterTheEndOfTheSpaceWithSomeToleranceAndCanBeExtended() {
        store.save(access(endsAt = now + 60))
        now += 60 + 300
        assertEquals("Grillabend", store.spaceName())
        store.extend(now + 100)
        now += 400
        assertEquals("Grillabend", store.spaceName())

        now += 1

        assertNull(store.spaceName())
        assertNull(store.load())
        // Für einen neuen Scan bleibt der Zugang gemerkt: Der Gastgeber kann verlängert haben.
        assertEquals("geheimer-token", store.remembered()?.token)

        now += 7L * 86_400

        assertNull(store.remembered())
        assertTrue(preferences.all.isEmpty())
    }

    @Test
    fun clearKeepsOnlyTheOwnName() {
        store.displayName = "Anna"
        store.save(access())

        store.clear()

        assertNull(store.load())
        assertEquals("Anna", store.displayName)
    }

    @Test
    fun anUnreadableTokenIsDiscarded() {
        store.save(access())
        cipher.broken = true

        assertNull(store.load())
        assertNull(store.spaceName())
    }
}
