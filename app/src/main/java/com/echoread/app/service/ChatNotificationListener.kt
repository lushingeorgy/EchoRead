package com.echoread.app.service

import android.app.Notification
import android.content.Intent
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.echoread.app.data.MessageStore
import com.echoread.app.data.Prefs

/**
 * Captures incoming chat messages from other apps via the notification
 * stream. This is the "companion" part: nothing inside WhatsApp/Telegram
 * is touched — the system hands us their notifications and we store the
 * sender + text for reading aloud.
 */
class ChatNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return // ignore ourselves

        val prefs = Prefs.get(this)
        if (!prefs.isWatched(pkg)) return

        val notification = sbn.notification ?: return
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.trim() ?: return
        val text = parseMessageText(extras) ?: return

        val appName = try {
            packageManager
                .getApplicationLabel(
                    packageManager.getApplicationInfo(pkg, 0)
                ).toString()
        } catch (e: Exception) {
            pkg
        }

        val ts = sbn.postTime / 1000
        val id = MessageStore.get(this).insert(pkg, appName, title, text, ts)
        if (id <= 0) return // duplicate notification

        // Push into the live native queue if the player service is running.
        if (ReadAloudService.isRunning) {
            val i = Intent(this, ReadAloudService::class.java).apply {
                action = ReadAloudService.ACTION_ENQUEUE
                putExtra(ReadAloudService.EXTRA_ID, id)
                putExtra(ReadAloudService.EXTRA_APP, pkg)
                putExtra(ReadAloudService.EXTRA_APP_NAME, appName)
                putExtra(ReadAloudService.EXTRA_SENDER, title)
                putExtra(ReadAloudService.EXTRA_TEXT, text)
                putExtra(ReadAloudService.EXTRA_TS, ts)
                putExtra(ReadAloudService.EXTRA_READ, false)
            }
            try {
                if (Build.VERSION.SDK_INT >= 26) {
                    ContextCompat.startForegroundService(this, i)
                } else {
                    startService(i)
                }
            } catch (e: Exception) {
                // Android 12+ can refuse background foreground-service starts
                // (race with the service's onDestroy). The queue re-syncs
                // from SQLite whenever the service (re)starts — no data lost.
            }
        }

        // Refresh any open UI.
        sendBroadcast(
            Intent(ReadAloudService.BROADCAST_LIST).setPackage(packageName)
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // The user saw the notification (opened the chat, dismissed it, ...)
        // -> treat the captured message as read.
        val store = MessageStore.get(this)
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()?.trim() ?: return
        val text = parseMessageText(extras) ?: return
        val id = store.markReadMatching(sbn.packageName ?: return, title, text)
        if (id <= 0) return
        // Sync the read flag into the live native queue so "read from first
        // unread" skips messages the user already saw in the chat app.
        if (ReadAloudService.isRunning) {
            val i = Intent(this, ReadAloudService::class.java).apply {
                action = ReadAloudService.ACTION_MARK_READ
                putExtra(ReadAloudService.EXTRA_ID, id)
            }
            try {
                startService(i)
            } catch (e: Exception) {
                // Service may have died meanwhile; SQLite state is authoritative.
            }
        }
        sendBroadcast(
            Intent(ReadAloudService.BROADCAST_LIST).setPackage(packageName)
        )
    }

    /**
     * MessagingStyle notifications (WhatsApp, Telegram & co.) carry the
     * message bodies in EXTRA_MESSAGES; plain notifications use EXTRA_TEXT /
     * EXTRA_BIG_TEXT. Returns the newest usable body text, or null.
     */
    private fun parseMessageText(extras: android.os.Bundle): String? {
        @Suppress("DEPRECATION")
        val msgs = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (msgs != null && msgs.isNotEmpty()) {
            val last = msgs.last()
            if (last is Notification.MessagingStyle.Message) {
                val t = last.text?.toString()?.trim()
                if (!t.isNullOrEmpty()) return t
            }
        }
        val t = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
            ?.toString()?.trim()
        return if (t.isNullOrEmpty()) null else t
    }
}