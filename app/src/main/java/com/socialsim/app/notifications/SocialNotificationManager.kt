
package com.socialsim.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.socialsim.app.MainActivity
import com.socialsim.app.data.repository.SocialNotificationMuteStore

/**
 * Central notification manager for SocialSim.
 *
 * The application context is initialized by SocialSimApplication.
 * All notification methods are safe to call when permission is denied.
 *
 * The in-app mute preference is checked before every system notification.
 * Muting does not affect the in-app Notifications screen.
 */
object SocialNotificationManager {

    const val CHANNEL_MESSAGES = "socialsim_messages"
    const val CHANNEL_INVITATIONS = "socialsim_invitations"
    const val CHANNEL_ACTIVITY = "socialsim_character_activity"

    @Volatile
    private var appContext: Context? = null

    fun initialize(context: Context) {
        val safeContext = context.applicationContext
        appContext = safeContext
        createChannels(safeContext)
    }

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager

        val channels = listOf(
            NotificationChannel(
                CHANNEL_MESSAGES,
                "Direct messages",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "New messages and character replies"
            },

            NotificationChannel(
                CHANNEL_INVITATIONS,
                "Character invitations",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Invitation decisions and replies"
            },

            NotificationChannel(
                CHANNEL_ACTIVITY,
                "Character activity",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Important autonomous character activity"
            }
        )

        channels.forEach(manager::createNotificationChannel)
    }

    fun notifyIncomingMessage(
        senderName: String,
        messagePreview: String,
        notificationKey: String
    ) {
        postNotification(
            channelId = CHANNEL_MESSAGES,
            notificationKey = notificationKey,
            title = "New message from $senderName",
            body = messagePreview
        )
    }

    fun notifyInvitationReply(
        characterName: String,
        accepted: Boolean,
        reply: String,
        notificationKey: String
    ) {
        // Only accepted Roleplay invitations generate an external alert.
        if (!accepted) return

        postNotification(
            channelId = CHANNEL_INVITATIONS,
            notificationKey = notificationKey,
            title = "$characterName accepted your invitation",
            body = reply
        )
    }

    fun notifyCharacterActivity(
        characterName: String,
        activityType: String,
        detail: String,
        notificationKey: String
    ) {
        // Android activity pop-ups are reserved for comments on the
        // user's own post or replies to the user's own comment.
        // Posts, likes, reposts, and other timeline activity stay in-app.
        if (!activityType.trim().equals("COMMENT", ignoreCase = true)) {
            return
        }

        postNotification(
            channelId = CHANNEL_ACTIVITY,
            notificationKey = notificationKey,
            title = "New comment from $characterName",
            body = detail
        )
    }

    private fun postNotification(
        channelId: String,
        notificationKey: String,
        title: String,
        body: String
    ) {
        val context = appContext ?: return

        // Respect the user's in-app mute preference.
        // The in-app notification feed remains available.
        if (SocialNotificationMuteStore.isMuted(context)) {
            return
        }

        if (!hasNotificationPermission(context)) return

        val openAppIntent = Intent(
            context,
            MainActivity::class.java
        ).apply {
            flags =
                Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

        val requestCode =
            (channelId + notificationKey).hashCode()

        val pendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val notification =
            NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(body.take(180))
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(body.take(1000))
                )
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(
                    NotificationCompat.VISIBILITY_PRIVATE
                )
                .build()

        val notificationId =
            (channelId + notificationKey).hashCode()

        try {
            NotificationManagerCompat
                .from(context)
                .notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission may have been revoked while the app was running.
        } catch (_: Exception) {
            // A notification failure must never break app functionality.
        }
    }

    private fun hasNotificationPermission(
        context: Context
    ): Boolean {

        if (!NotificationManagerCompat
                .from(context)
                .areNotificationsEnabled()
        ) {
            return false
        }

        if (Build.VERSION.SDK_INT >= 33) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }

        return true
    }
}
