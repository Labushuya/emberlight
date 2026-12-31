package io.github.labushuya.emberlight.feature.space

import androidx.compose.ui.window.DialogProperties

/**
 * Für Rückfragen mit eigenem Abbrechen-Knopf: Ein Tipp neben den Dialog schließt ihn nicht. Sonst schlösse der zweite
 * Tipp eines Doppeltipps die Rückfrage, die der erste gerade geöffnet hat. Zurück und Abbrechen schließen weiterhin.
 */
internal val ConfirmDialogProperties = DialogProperties(dismissOnClickOutside = false)
