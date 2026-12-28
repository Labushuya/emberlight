package io.github.labushuya.emberlight.share.server

import android.content.Context
import androidx.core.content.edit
import io.github.labushuya.emberlight.share.space.SpaceId

/**
 * Merkt je Space nur die Netzart, nie Netzname oder Passwort. So setzt ein Neustart nie still in einem anderen Netz fort.
 */
internal class HostModeStore(
    context: Context,
) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun save(
        spaceId: SpaceId,
        mode: HostMode,
    ) {
        prefs.edit { putString(spaceId.value, mode.name) }
    }

    fun load(spaceId: SpaceId): HostMode = parse(prefs.getString(spaceId.value, null))

    companion object {
        private const val FILE = "emberlight.host-mode"

        fun parse(name: String?): HostMode = HostMode.entries.firstOrNull { it.name == name } ?: HostMode.EXISTING_WIFI
    }
}
