package io.github.labushuya.emberlight.feature.space.join

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** Vorn ist die App, solange mindestens eine Activity gestartet ist, egal in welcher Reihenfolge die Aufrufe kommen. */
@RunWith(RobolectricTestRunner::class)
class ForegroundWatcherTest {
    /** Eine Activity mitten in einem Konfigurationswechsel, etwa beim Drehen. */
    class Rotating : Activity() {
        override fun isChangingConfigurations(): Boolean = true
    }

    private var foreground: Boolean? = null
    private val watcher = ForegroundWatcher { foreground = it }

    private fun activity(): Activity = Robolectric.buildActivity(Activity::class.java).get()

    @Test
    fun aNewActivityThatStartsBeforeTheOldOneStopsKeepsTheAppInFront() {
        val old = activity()
        val fresh = activity()
        watcher.onActivityStarted(old)
        watcher.onActivityStarted(fresh)

        watcher.onActivityStopped(old)
        assertEquals(true, foreground)

        watcher.onActivityStopped(fresh)
        assertEquals(false, foreground)
    }

    @Test
    fun aConfigurationChangeDoesNotCountAsLeaving() {
        val before = Robolectric.buildActivity(Rotating::class.java).get()
        val after = activity()
        watcher.onActivityStarted(before)

        watcher.onActivityStopped(before)
        assertEquals(true, foreground)

        watcher.onActivityStarted(after)
        watcher.onActivityStopped(after)
        assertEquals(false, foreground)
    }

    /** Die Sitzung entsteht erst bei Bedarf. Eine vorher gestartete Activity hat der Wächter nicht gesehen. */
    @Test
    fun anActivityStartedBeforeTheWatcherWasRegisteredDoesNotUpsetTheCount() {
        val unseen = activity()
        val fresh = activity()

        watcher.onActivityStarted(fresh)
        watcher.onActivityStopped(unseen)
        assertEquals(true, foreground)

        watcher.onActivityStopped(fresh)
        watcher.onActivityStarted(fresh)
        assertEquals(true, foreground)
    }
}
