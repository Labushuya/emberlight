package io.github.labushuya.emberlight.share.server

import android.content.Context
import androidx.core.app.NotificationCompat

/**
 * Für Meldungen, die den Namen eines Space nennen oder nennen können: Verbirgt das Gerät vertrauliche Inhalte auf dem
 * Sperrbildschirm, steht dort nur eine neutrale Fassung.
 */
fun NotificationCompat.Builder.neutralOnLockScreen(
    context: Context,
    channelId: String,
    smallIcon: Int,
): NotificationCompat.Builder =
    setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setPublicVersion(
            NotificationCompat
                .Builder(context, channelId)
                .setSmallIcon(smallIcon)
                .setContentTitle(context.getString(R.string.space_server_public_title))
                .build(),
        )
