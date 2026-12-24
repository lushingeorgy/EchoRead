package com.echoread.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.echoread.app.MainActivity
import com.echoread.app.NativeBridge
import com.echoread.app.R
import com.echoread.app.data.MessageStore
import com.echoread.app.data.Prefs
import com.echoread.app.tts.TtsController
import org.json.JSONObject

/**
 * Foreground service that owns the native player + TTS engine.
 * Runs in the background; all playback commands arrive as service intents
 * (from the UI, the notification, or the chat listener). State changes are
 * broadcast on [BROADCAST_STATE] with a JSON payload.
 */
class ReadAloudService : Service() {

    companion object {
        private const val TAG = "ReadAloudService"
        private const val CHANNEL_ID = "echoread_playback"
        private const val NOTIF_ID = 1001

        const val ACTION_PLAY_UNREAD = "com.echoread.PLAY_UNREAD"
        const val ACTION_PLAY_MESSAGE = "com.echoread.PLAY_MESSAGE"
        const val ACTION_READ_FROM = "com.echoread.READ_FROM"
        const val ACTION_PAUSE = "com.echoread.PAUSE"
        const val ACTION_RESUME = "com.echoread.RESUME"
        const val ACTION_STOP = "com.echoread.STOP"
        const val ACTION_NEXT_SENTENCE = "com.echoread.NEXT_SENTENCE"
        const val ACTION_PREV_SENTENCE = "com.echoread.PREV_SENTENCE"
        const val ACTION_NEXT_MESSAGE = "com.echoread.NEXT_MESSAGE"
        const val ACTION_PREV_MESSAGE = "com.echoread.PREV_MESSAGE"
        const val ACTION_SET_SPEED = "com.echoread.SET_SPEED"
        const val ACTION_SET_VOICE = "com.echoread.SET_VOICE"
        const val ACTION_ENQUEUE = "com.echoread.ENQUEUE"
        const val ACTION_SHUTDOWN = "com.echoread.SHUTDOWN"
        const val ACTION_REQUEST_STATE = "com.echoread.REQUEST_STATE"
        const val ACTION_CLEAR_QUEUE = "com.echoread.CLEAR_QUEUE"
        const val ACTION_MARK_READ = "com.echoread.MARK_READ"

        const val EXTRA_ID = "id"
        const val EXTRA_APP = "app"
        const val EXTRA_APP_NAME = "app_name"
        const val EXTRA_SENDER = "sender"
        const val EXTRA_TEXT = "text"
        const val EXTRA_TS = "ts"
        const val EXTRA_READ = "read"
        const val EXTRA_SPEED = "speed"
        const val EXTRA_VOICE = "voice"

        const val BROADCAST_STATE = "com.echoread.STATE_CHANGED"
        const val BROADCAST_LIST = "com.echoread.LIST_CHANGED"
        const val EXTRA_STATE_JSON = "state_json"

        @Volatile
        var isRunning = false
            private set
    }

    private var handle: Long = 0
    private lateinit var store: MessageStore
    private lateinit var prefs: Prefs
    private var tts: TtsController? = null
    private var ttsReady = false
    private var pendingSpeak: Pair<String, String>? = null
    /** Utterance id we most recently handed to the TTS engine (stale-callback guard). */
    private var lastSpokenUid: String? = null
    private val handler = Handler(Looper.getMainLooper())

    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        store = MessageStore.get(this)
        prefs = Prefs.get(this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager

        handle = NativeBridge.nativeInit()
        NativeBridge.nativeSetSpeed(handle, prefs.speed)
        prefs.voiceName?.let { NativeBridge.nativeSetVoice(handle, it) }
        syncQueueFromStore()

        tts = TtsController(this, ::onUtteranceFinished) { ok -> onTtsInit(ok) }

        createChannel()
        startForeground(NOTIF_ID, buildNotification())
        broadcastState()
        // Bring up the floating overlay when the user enabled it.
        OverlayService.ensureRunning(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_UNREAD -> playUnread()
            ACTION_PLAY_MESSAGE -> {
                val ok = NativeBridge.nativePlayMessage(handle, intent.getLongExtra(EXTRA_ID, 0))
                if (!ok) {
                    Toast.makeText(this, R.string.message_unavailable, Toast.LENGTH_SHORT).show()
                }
                afterCommand()
            }
            ACTION_READ_FROM -> {
                val ok = NativeBridge.nativeReadFrom(
                    handle,
                    intent.getLongExtra(EXTRA_ID, 0),
                    intent.getStringExtra(EXTRA_APP) ?: ""
                )
                if (!ok) {
                    Toast.makeText(this, R.string.message_unavailable, Toast.LENGTH_SHORT).show()
                }
                afterCommand()
            }
            ACTION_PAUSE -> {
                tts?.stop()
                pendingSpeak = null
                lastSpokenUid = null
                abandonAudioFocus()
                NativeBridge.nativePause(handle)
                afterCommand()
            }
            ACTION_RESUME -> {
                NativeBridge.nativeResume(handle)
                afterCommand()
            }
            ACTION_STOP -> {
                tts?.stop()
                pendingSpeak = null
                lastSpokenUid = null
                abandonAudioFocus()
                NativeBridge.nativeStop(handle)
                NativeBridge.nativeTakeEvent(handle) // discard the Done event
                afterCommand()
            }
            ACTION_NEXT_SENTENCE -> {
                NativeBridge.nativeSkipSentence(handle, 1); afterCommand()
            }
            ACTION_PREV_SENTENCE -> {
                NativeBridge.nativeSkipSentence(handle, -1); afterCommand()
            }
            ACTION_NEXT_MESSAGE -> {
                NativeBridge.nativeSkipMessage(handle, 1); afterCommand()
            }
            ACTION_PREV_MESSAGE -> {
                NativeBridge.nativeSkipMessage(handle, -1); afterCommand()
            }
            ACTION_SET_SPEED -> {
                val s = intent.getFloatExtra(EXTRA_SPEED, 1.0f)
                prefs.speed = s
                NativeBridge.nativeSetSpeed(handle, s)
                tts?.setRate(s)
                broadcastState()
            }
            ACTION_SET_VOICE -> {
                val v = intent.getStringExtra(EXTRA_VOICE)
                prefs.voiceName = v
                // Empty string = engine default; the state JSON shows it as
                // "Default voice" in the UI.
                NativeBridge.nativeSetVoice(handle, v ?: "")
                tts?.setVoice(v)
                broadcastState()
            }
            ACTION_ENQUEUE -> enqueueFromIntent(intent)
            ACTION_REQUEST_STATE -> broadcastState()
            ACTION_MARK_READ -> {
                NativeBridge.nativeMarkRead(handle, intent.getLongExtra(EXTRA_ID, 0))
                updateNotification()
            }
            ACTION_CLEAR_QUEUE -> {
                tts?.stop()
                NativeBridge.nativeClearQueue(handle)
                NativeBridge.nativeTakeEvent(handle) // discard Done if any
                afterCommand()
            }
            ACTION_SHUTDOWN -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    // --- commands ----------------------------------------------------------

    private fun playUnread() {
        var ok = NativeBridge.nativeReadFromFirstUnread(handle)
        if (!ok) {
            // Native queue may be stale (service was restarted); resync.
            syncQueueFromStore()
            ok = NativeBridge.nativeReadFromFirstUnread(handle)
        }
        if (!ok) {
            Toast.makeText(this, R.string.no_unread_messages, Toast.LENGTH_SHORT).show()
        }
        afterCommand()
    }

    private fun afterCommand() {
        if (isPlaying()) {
            drainEvents()
        } else {
            // Drop any stale pending event (e.g. emitted while paused).
            NativeBridge.nativeTakeEvent(handle)
        }
        persistReadUpdates()
        broadcastState()
        updateNotification()
    }

    private fun drainEvents() {
        var guard = 0
        while (guard++ < 200) {
            val json = NativeBridge.nativeTakeEvent(handle) ?: break
            val ev = JSONObject(json)
            when (ev.optString("type")) {
                "speak" -> {
                    val text = ev.getString("text")
                    val uid = "echo_${ev.optLong("messageId")}_${ev.optInt("sentence")}"
                    speakOrHold(text, uid)
                }
                "done" -> {
                    // Playback finished naturally: release the audio focus.
                    abandonAudioFocus()
                }
            }
        }
        persistReadUpdates()
    }

    /**
     * Persists read-state transitions made by the native player (message
     * fully read aloud / skipped past) into SQLite, so a service restart
     * does not replay already-read messages.
     */
    private fun persistReadUpdates() {
        val json = NativeBridge.nativeTakeReadUpdates(handle) ?: return
        val arr = org.json.JSONArray(json)
        for (i in 0 until arr.length()) {
            store.markRead(arr.getLong(i))
        }
        // Refresh open UIs (unread dots / "read from first unread" count).
        sendBroadcast(Intent(BROADCAST_LIST).setPackage(packageName))
    }

    private fun speakOrHold(text: String, uid: String) {
        requestAudioFocus()
        val t = tts
        if (ttsReady && t != null) {
            pendingSpeak = null
            lastSpokenUid = uid
            t.speak(text, uid)
        } else {
            // Engine still initializing: hold the chunk and speak it on init.
            pendingSpeak = text to uid
        }
    }

    private fun onUtteranceFinished(utteranceId: String) {
        if (!isRunning) return
        // Stale-callback guard: if the user skipped/paused while this
        // utterance's completion was in flight, the id no longer matches
        // what we are speaking — advancing would skip a sentence unheard.
        if (utteranceId != lastSpokenUid) return
        lastSpokenUid = null
        NativeBridge.nativeOnChunkDone(handle)
        drainEvents()
        broadcastState()
        updateNotification()
    }

    private fun onTtsInit(ok: Boolean) {
        ttsReady = ok
        if (!ok) {
            Log.w(TAG, "TTS engine unavailable")
            pendingSpeak = null
            Toast.makeText(
                this, R.string.tts_unavailable, Toast.LENGTH_LONG
            ).show()
            // Don't leave the player stuck in "playing" holding audio focus.
            if (isPlaying()) {
                NativeBridge.nativeStop(handle)
                NativeBridge.nativeTakeEvent(handle)
                abandonAudioFocus()
            }
            broadcastState()
            updateNotification()
            return
        }
        tts?.setRate(prefs.speed)
        prefs.voiceName?.let { tts?.setVoice(it) }
        pendingSpeak?.let { (text, uid) ->
            pendingSpeak = null
            lastSpokenUid = uid
            tts?.speak(text, uid)
        }
        updateNotification()
    }

    // --- queue sync ----------------------------------------------------------

    private fun syncQueueFromStore() {
        for (m in store.listOldestFirst()) {
            NativeBridge.nativeEnqueue(
                handle, m.id, m.app, m.appName, m.sender, m.text, m.read, m.ts
            )
        }
    }

    private fun enqueueFromIntent(intent: Intent) {
        val readSync = intent.getBooleanExtra(EXTRA_READ, false)
        val id = NativeBridge.nativeEnqueue(
            handle,
            intent.getLongExtra(EXTRA_ID, 0),
            intent.getStringExtra(EXTRA_APP) ?: "",
            intent.getStringExtra(EXTRA_APP_NAME) ?: "",
            intent.getStringExtra(EXTRA_SENDER) ?: "",
            intent.getStringExtra(EXTRA_TEXT) ?: "",
            readSync,
            intent.getLongExtra(EXTRA_TS, 0)
        )
        // Auto-play only for genuinely NEW messages while idle: never for
        // read-flag syncs, and never yanking a paused session.
        val state = JSONObject(stateJson()).optString("state", "idle")
        if (id != 0L && !readSync && prefs.autoPlayNew && state == "idle") {
            playUnread()
        } else {
            updateNotification()
        }
    }

    // --- state / notification ------------------------------------------------

    private fun isPlaying(): Boolean {
        val j = NativeBridge.nativeStateJson(handle) ?: return false
        return JSONObject(j).optString("state") == "playing"
    }

    private fun stateJson(): String =
        NativeBridge.nativeStateJson(handle) ?: "{}"

    private fun broadcastState() {
        sendBroadcast(
            Intent(BROADCAST_STATE)
                .setPackage(packageName)
                .putExtra(EXTRA_STATE_JSON, stateJson())
        )
        // Keep the floating overlay alive: if its service was killed while we
        // keep running, bring it back. No-op when the overlay is disabled,
        // the permission is missing, or it is already running.
        if (prefs.overlayEnabled && !OverlayService.isRunning) {
            OverlayService.ensureRunning(this)
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_playback),
                NotificationManager.IMPORTANCE_LOW
            )
            channel.setDescription(getString(R.string.channel_playback_desc))
            channel.setShowBadge(false)
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification() {
        if (!isRunning) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val st = JSONObject(stateJson())
        val state = st.optString("state", "idle")
        val playing = state == "playing"
        val paused = state == "paused"
        val unread = store.unreadCount()

        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                if (playing) getString(R.string.notif_reading)
                else getString(R.string.notif_listening)
            )
            .setContentText(
                if (playing) {
                    val s = st.optInt("sentence", -1)
                    val n = st.optInt("sentenceCount", 0)
                    if (s >= 0 && n > 0) getString(R.string.notif_sentence_of, s + 1, n)
                    else getString(R.string.notif_reading)
                } else {
                    resources.getQuantityString(R.plurals.unread_count, unread, unread)
                }
            )
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setColorized(true)

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        fun action(iconRes: Int, titleRes: Int, actionName: String): NotificationCompat.Action =
            NotificationCompat.Action(
                iconRes,
                getString(titleRes),
                servicePendingIntent(actionName, flags)
            )

        builder.addAction(
            action(R.drawable.ic_skip_previous, R.string.action_prev_sentence, ACTION_PREV_SENTENCE)
        )
        builder.addAction(
            when {
                playing -> action(R.drawable.ic_pause, R.string.action_pause, ACTION_PAUSE)
                paused -> action(R.drawable.ic_play, R.string.action_resume, ACTION_RESUME)
                else -> action(R.drawable.ic_play, R.string.action_play, ACTION_PLAY_UNREAD)
            }
        )
        builder.addAction(
            action(R.drawable.ic_skip_next, R.string.action_next_sentence, ACTION_NEXT_SENTENCE)
        )
        builder.addAction(
            action(R.drawable.ic_stop, R.string.action_stop, ACTION_STOP)
        )
        return builder.build()
    }

    private fun servicePendingIntent(actionName: String, flags: Int): PendingIntent {
        val i = Intent(this, ReadAloudService::class.java).setAction(actionName)
        return PendingIntent.getService(this, actionName.hashCode(), i, flags)
    }

    // --- audio focus -----------------------------------------------------------

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        if (hasAudioFocus) return
        val granted = if (Build.VERSION.SDK_INT >= 26) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { }
                .build()
            audioFocusRequest = req
            am.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        hasAudioFocus = granted
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        if (!hasAudioFocus) return
        if (Build.VERSION.SDK_INT >= 26) {
            audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(null)
        }
        hasAudioFocus = false
    }

    // --- lifecycle -------------------------------------------------------------

    override fun onDestroy() {
        isRunning = false
        tts?.shutdown()
        abandonAudioFocus()
        if (handle != 0L) {
            NativeBridge.nativeDestroy(handle)
            handle = 0
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}