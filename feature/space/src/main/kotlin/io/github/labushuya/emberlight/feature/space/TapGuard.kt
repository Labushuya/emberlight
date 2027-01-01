package io.github.labushuya.emberlight.feature.space

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf

/** So lange nach dem Erscheinen nimmt ein geschützter Knopf keinen Tipp an. */
internal const val TAP_GUARD_MILLIS = 1_000L

/** Die Uhr für [rememberTapGuard], in Tests ersetzbar. */
internal val LocalTapClock = staticCompositionLocalOf<() -> Long> { SystemClock::uptimeMillis }

/**
 * Für Knöpfe, die an die Stelle eines anderen rücken: Der zweite Tipp eines Doppeltipps träfe sonst den neuen Knopf.
 * [action] läuft erst, wenn [TAP_GUARD_MILLIS] seit dem Erscheinen vergangen sind. Ändert sich einer der [keys], steht
 * etwas anderes an dieser Stelle und die Frist beginnt neu. Der Knopf bleibt dabei aktiv und vorlesbar.
 */
@Composable
internal fun rememberTapGuard(
    vararg keys: Any?,
    action: () -> Unit,
): () -> Unit {
    val clock = LocalTapClock.current
    val since = remember(*keys) { clock() }
    return { if (clock() - since >= TAP_GUARD_MILLIS) action() }
}
