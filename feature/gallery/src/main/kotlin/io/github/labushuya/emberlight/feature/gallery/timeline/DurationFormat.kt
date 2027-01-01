package io.github.labushuya.emberlight.feature.gallery.timeline

import io.github.labushuya.emberlight.core.design.video.formatVideoTime

/** Dauer eines Videos, Format siehe [formatVideoTime]. */
internal fun formatDuration(millis: Long): String = formatVideoTime(millis)
