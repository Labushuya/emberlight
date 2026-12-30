package io.github.labushuya.emberlight.core.design.video

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import java.util.Locale

/**
 * Zeitleiste zum Ziehen, gemeinsam für Galerie und Space. Sie kennt weder Player noch Medien. Gesprungen wird erst beim
 * Loslassen. [label] und [state] liest die Bedienungshilfe vor.
 */
@Composable
fun VideoSeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    label: String,
    state: String,
    onSeek: (Long) -> Unit,
    inactiveTrackColor: Color,
    modifier: Modifier = Modifier,
) {
    val duration = durationMs.coerceAtLeast(1L)
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    Slider(
        value = fraction,
        onValueChange = { dragFraction = it },
        onValueChangeFinished = {
            dragFraction?.let { onSeek((it * duration).toLong()) }
            dragFraction = null
        },
        enabled = enabled && durationMs > 0L,
        modifier =
            modifier
                .fillMaxWidth()
                .semantics {
                    contentDescription = label
                    stateDescription = state
                },
        colors =
            SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = inactiveTrackColor,
            ),
    )
}

/**
 * Dauer eines Videos als `m:ss` oder ab einer Stunde als `h:mm:ss`. Ziffern sind ASCII, damit das Format in allen
 * Sprachen gleich aussieht. Negative oder unbekannte Werte ergeben `0:00`.
 */
fun formatVideoTime(millis: Long): String {
    val totalSeconds = (millis.coerceAtLeast(0L) + MILLIS_HALF_SECOND) / MILLIS_PER_SECOND
    val hours = totalSeconds / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}

private const val MILLIS_PER_SECOND = 1_000L
private const val MILLIS_HALF_SECOND = 500L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
