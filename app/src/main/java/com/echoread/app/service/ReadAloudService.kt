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
 * Foreground service that owns the native player + TTS engine (spec §5.3,
 * invariant 4). Runs in the background; all playback commands arrive as
 * service intents (from the UI, the overlay, or the notification). State
 * changes are broadcast on [BROADCAST_STATE] with a JSON payload.
 *
 * Reading is driven by the accessibility reader (spec §5.1): the overlay's
 * "Read chat" sends [ACTION_READ_CHAT]; the service captures the displayed
 * conversation through [ChatAccessibilityService], parses it with the C++
 * core, stores it in local history and plays it oldest-first. While a chat
 * session is active the service polls for new messages and keeps reading
 * them; leaving the chat stops playback.
 */
class ReadAloudService : Service() {

    companion object {
        private const val TAG = "ReadAloudService"
        private const val CHANNEL_ID = "echoread_playback"
        private const val NOTIF_ID = 1001

        /** How often an active chat session re-checks the screen (§5.1). */
        private const val SESSION_POLL_MS = 1_500L

        const val ACTION_READ_CHAT = "com.echoread.READ_CHAT"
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
        const val ACTION_SHUTDOWN = "com.echoread.SHUTDOWN"
        const val ACTION_REQUEST_STATE = "com.echoread.REQUEST_STATE"
        const val ACTION_CLEAR_QUEUE = "com.echoread.CLEAR_QUEUE"

        const val EXTRA_ID = "id"
        const val EXTRA_APP = "app"
        const val EXTRA_SPEED = "speed"
        const val EXTRA_VOICE = "voice"

        const val BROADCAST_STATE = "com.echoread.STATE_CHANGED"
        const val BROADCAST_LIST = "com.echoread.LIST_CHANGED"
        const val EXTRA_STATE_JSON = "state_json"
        /** Message ids marked read during playback (local history, §5.3). */
        const val EXTRA_IDS = "ids"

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
    private val appLabels = HashMap<String, String>()

    // --- chat session state (spec §5.1) ------------------------------------
    /** Package of the chat being read, or null when no session is active. */
    private var sessionPkg: String? = null
    private var sessionActive = false
    /** Message ids already captured in this session (continuation dedupe). */
    private val sessionCaptured = HashSet<Long>()
    private var sessionPollRunning = false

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
        // Replay support: the whole local history is available in the native
        // queue, so "read from this message" works even after a restart.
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
            ACTION_READ_CHAT -> readChat()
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
                // Pressing stop also ends the chat session (§5.1).
                endSession(stopPlayback = false)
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
            ACTION_REQUEST_STATE -> broadcastState()
            ACTION_CLEAR_QUEUE -> {
                tts?.stop()
                NativeBridge.nativeClearQueue(handle)
                NativeBridge.nativeTakeEvent(handle) // discard Done if any
                endSession(stopPlayback = false)
                afterCommand()
            }
            ACTION_SHUTDOWN -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    // --- chat reading (spec §5.1) --------------------------------------------

    /**
     * "Read chat": capture the conversation displayed in the foreground
     * watched app, store the messages, and read them oldest-first. Tapping
     * while already reading restarts from the oldest visible message.
     * Nothing auto-reads — this is the only entry point into playback of a
     * live chat.
     */
    private fun readChat() {
        val acc = ChatAccessibilityService.instance
        if (acc == null) {
            // Accessibility service not enabled yet; the overlay shows the
            // hint in that case.
            broadcastState()
            return
        }
        val pkg = acc.foregroundPackage() ?: return
        sessionCaptured.clear()
        val ids = captureChat(pkg, freshOnly = false)
        if (ids.isEmpty()) {
            broadcastState()
            return
        }
        sessionPkg = pkg
        sessionActive = true
        // Sync the native queue with the store, then read the captured
        // screen oldest-first, sentence by sentence.
        syncQueueFromStore()
        NativeBridge.nativeReadFrom(handle, ids.first(), pkg)
        afterCommand()
        startSessionPolling()
    }

    /**
     * Captures the foreground chat through the accessibility service, parses
     * it with the C++ core parser (spec §4.1) and stores the messages in
     * local history. Returns the stored ids in screen order (oldest first);
     * empty when nothing readable was captured. With [freshOnly], only ids
     * not seen yet in the current session are returned.
     */
    private fun captureChat(pkg: String, freshOnly: Boolean): List<Long> {
        val acc = ChatAccessibilityService.instance ?: return emptyList()
        val cells = acc.extractCells()
        if (cells.isEmpty()) return emptyList()
        val appName = appLabel(pkg)
        val json = NativeBridge.nativeParseChatScreen(
            pkg, appName,
            cells.map { it.sender }.toTypedArray(),
            cells.map { it.text }.toTypedArray(),
            cells.map { it.timestampLabel }.toTypedArray()
        ) ?: return emptyList()
        val arr = org.json.JSONArray(json)
        val now = System.currentTimeMillis() / 1000
        val out = ArrayList<Long>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = store.insert(
                pkg, appName,
                o.optString("sender", ""),
                o.optString("text", ""),
                now
            )
            if (id <= 0) continue
            if (freshOnly && sessionCaptured.contains(id)) continue
            sessionCaptured.add(id)
            out.add(id)
        }
        return out
    }

    /**
     * Continuation polling (§5.1 "continues reading new messages as they
     * arrive while the user stays in that chat"): while a session is active,
     * re-capture the screen now and then; enqueue genuinely new messages and
     * start reading them as soon as the previous batch finished. Leaving the
     * chat (or pressing stop) ends the session and stops playback.
     */
    private fun startSessionPolling() {
        if (sessionPollRunning) return
        sessionPollRunning = true
        handler.postDelayed(sessionPoller, SESSION_POLL_MS)
    }

    private val sessionPoller = object : Runnable {
        override fun run() {
            if (!sessionActive) {
                sessionPollRunning = false
                return
            }
            val acc = ChatAccessibilityService.instance
            val pkg = sessionPkg
            if (acc == null || pkg == null || acc.foregroundPackage() != pkg) {
                // §5.1: the user left the chat — stop reading.
                endSession(stopPlayback = true)
                sessionPollRunning = false
                return
            }
            val newIds = captureChat(pkg, freshOnly = true)
            if (newIds.isNotEmpty()) {
                for (id in newIds) {
                    val m = store.byId(id) ?: continue
                    NativeBridge.nativeEnqueue(
                        handle, m.id, m.app, m.appName, m.sender, m.text, m.read, m.ts
                    )
                }
                sendBroadcast(Intent(BROADCAST_LIST).setPackage(packageName))
                if (stateOf() == "idle") {
                    // Previous batch finished: pick the new messages up.
                    NativeBridge.nativeReadFrom(handle, newIds.first(), pkg)
                    afterCommand()
                }
            }
            handler.postDelayed(this, SESSION_POLL_MS)
        }
    }

    private fun endSession(stopPlayback: Boolean) {
        sessionActive = false
        sessionPkg = null
        sessionCaptured.clear()
        if (stopPlayback) {
            tts?.stop()
            pendingSpeak = null
            lastSpokenUid = null
            abandonAudioFocus()
            NativeBridge.nativeStop(handle)
            NativeBridge.nativeTakeEvent(handle) // discard the Done event
            afterCommand()
        }
    }

    private fun appLabel(pkg: String): String = appLabels.getOrPut(pkg) {
        try {
            packageManager.getApplicationLabel(
                packageManager.getApplicationInfo(pkg, 0)
            ).toString()
        } catch (e: Exception) {
            pkg
        }
    }

    // --- command plumbing ------------------------------------------------------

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
     * fully read aloud / skipped past) into SQLite — local history
     * bookkeeping (spec §5.3), never filtering of playback (§7).
     */
    private fun persistReadUpdates() {
        val json = NativeBridge.nativeTakeReadUpdates(handle) ?: return
        val arr = org.json.JSONArray(json)
        val ids = LongArray(arr.length()) { arr.getLong(it) }
        for (id in ids) store.markRead(id)
        // Refresh open UIs (history list; overlay session list).
        sendBroadcast(
            Intent(BROADCAST_LIST).setPackage(packageName)
                .putExtra(EXTRA_IDS, ids)
        )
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

    // --- state / notification ------------------------------------------------

    private fun stateOf(): String =
        JSONObject(stateJson()).optString("state", "idle")

    private fun isPlaying(): Boolean = stateOf() == "playing"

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

    /**
     * Playback controls stay available from the notification at all times
     * (invariant 4): previous/next sentence, play/pause (while relevant),
     * stop.
     */
    private fun buildNotification(): Notification {
        val st = JSONObject(stateJson())
        val state = st.optString("state", "idle")
        val playing = state == "playing"
        val paused = state == "paused"

        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(
                when {
                    playing -> getString(R.string.notif_reading)
                    paused -> getString(R.string.notif_paused)
                    else -> getString(R.string.app_name)
                }
            )
            .setContentText(
                when {
                    playing -> {
                        val s = st.optInt("sentence", -1)
                        val n = st.optInt("sentenceCount", 0)
                        if (s >= 0 && n > 0) getString(R.string.notif_sentence_of, s + 1, n)
                        else getString(R.string.notif_reading)
                    }
                    paused -> ""
                    else -> getString(R.string.player_idle)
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
        when {
            playing -> builder.addAction(
                action(R.drawable.ic_pause, R.string.action_pause, ACTION_PAUSE)
            )
            paused -> builder.addAction(
                action(R.drawable.ic_play, R.string.action_resume, ACTION_RESUME)
            )
            // Idle: nothing to (re)start from the notification — reading a
            // chat is triggered from the overlay ("Read chat", §5.1).
        }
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
        sessionActive = false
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