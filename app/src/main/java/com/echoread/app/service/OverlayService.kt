package com.echoread.app.service

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import com.echoread.app.EchoReadApp
import com.echoread.app.MainActivity
import com.echoread.app.R
import com.echoread.app.SettingsActivity
import com.echoread.app.data.MessageStore
import com.echoread.app.data.Prefs
import org.json.JSONObject
import kotlin.math.hypot

/**
 * Floating playback controls drawn on top of other (watched) apps.
 *
 * Two surfaces share one [WindowManager] window:
 *  - a collapsed 56dp bubble (drag anywhere, tap to expand),
 *  - an expanded panel with the full transport (prev/next message and
 *    sentence, play/pause, stop, speed cycling, "read unread", open app)
 *    and a one-tap × button that closes the overlay entirely.
 *
 * State arrives through the same [ReadAloudService.BROADCAST_STATE] JSON the
 * main UI uses; commands are forwarded to [ReadAloudService] as intents.
 * The overlay hides itself while any EchoRead activity is in the foreground,
 * and self-heals: if the system drops the window (OEM cleanup, memory
 * pressure), the next state/screen event re-attaches it and raises it back
 * on top of any other app's overlay.
 */
class OverlayService : Service() {

    companion object {
        /** Watchdog interval: re-check that the overlay window is still up. */
        private const val HEARTBEAT_MS = 5_000L

        /** How many recent messages the panel's picker lists. */
        private const val RECENT_LIMIT = 7

        @Volatile
        var isRunning = false
            private set

        /** Start the overlay if the user enabled it and granted the permission. */
        fun ensureRunning(context: Context) {
            val prefs = Prefs.get(context)
            if (!prefs.overlayEnabled) return
            if (!Settings.canDrawOverlays(context)) return
            if (isRunning) return
            try {
                context.startService(Intent(context, OverlayService::class.java))
            } catch (e: Exception) {
                // Background-start restriction; the overlay appears the next
                // time EchoRead is opened or the setting is toggled.
            }
        }

        /** Stop the overlay (Settings toggle off). */
        fun stop(context: Context) {
            isRunning = false
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }

    private lateinit var prefs: Prefs
    private lateinit var store: MessageStore
    private lateinit var wm: WindowManager
    private lateinit var uiContext: Context

    private lateinit var root: FrameLayout
    private lateinit var bubble: FrameLayout
    private lateinit var panel: LinearLayout
    private lateinit var dotState: View
    private lateinit var ibPlayPause: ImageButton
    private lateinit var btnSpeed: TextView
    private lateinit var btnReadUnread: TextView
    private lateinit var tvSender: TextView
    private lateinit var tvText: TextView
    private lateinit var tvProgress: TextView
    private lateinit var recentContainer: LinearLayout

    private lateinit var params: WindowManager.LayoutParams
    private var screenW = 0
    private var screenH = 0
    private var expanded = false
    private var windowAdded = false
    private var lastStateJson: String? = null
    private var lastRecentKey: String? = null

    // drag state
    private var initialX = 0
    private var initialY = 0
    private var touchRawX = 0f
    private var touchRawY = 0f
    private var dragging = false
    private var longPressed = false
    private val tapSlop by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private val handler = Handler(Looper.getMainLooper())

    private val speedSteps = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    // --- lifecycle -----------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        if (!prefs.overlayEnabled || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        isRunning = true
        store = MessageStore.get(this)
        uiContext = themedContext()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        val dm = uiContext.resources.displayMetrics
        screenW = dm.widthPixels
        screenH = dm.heightPixels

        root = LayoutInflater.from(uiContext).inflate(
            R.layout.overlay_player, FrameLayout(uiContext), false
        ) as FrameLayout
        bubble = root.findViewById(R.id.overlayBubble)
        panel = root.findViewById(R.id.overlayPanel)
        dotState = root.findViewById(R.id.dotState)
        ibPlayPause = root.findViewById(R.id.ibPlayPause)
        btnSpeed = root.findViewById(R.id.btnSpeed)
        btnReadUnread = root.findViewById(R.id.btnReadUnread)
        tvSender = root.findViewById(R.id.tvOverlaySender)
        tvText = root.findViewById(R.id.tvOverlayText)
        tvProgress = root.findViewById(R.id.tvOverlayProgress)
        recentContainer = root.findViewById(R.id.recentMessages)

        // Icon tints (the service inflates with the plain LayoutInflater, so
        // AppCompat's app:tint does not apply — tint in code instead).
        val primary = uiContext.getColor(R.color.md_primary)
        val onSurface = uiContext.getColor(R.color.overlay_on_surface)
        val onSurfaceVariant = uiContext.getColor(R.color.overlay_on_surface_variant)
        root.findViewById<ImageView>(R.id.ivHeaderIcon)
            .imageTintList = ColorStateList.valueOf(primary)
        root.findViewById<ImageView>(R.id.ivBubbleIcon)
            .imageTintList = ColorStateList.valueOf(onSurface)
        for (id in intArrayOf(
            R.id.btnCloseOverlay, R.id.btnCollapse, R.id.ibPrevMessage,
            R.id.ibPrevSentence, R.id.ibNextSentence, R.id.ibNextMessage,
            R.id.ibStop, R.id.ibOpenApp
        )) {
            root.findViewById<ImageView>(id)
                .imageTintList = ColorStateList.valueOf(onSurfaceVariant)
        }
        ibPlayPause.imageTintList = ColorStateList.valueOf(primary)

        // Narrow screens: keep the panel inside the display. The root is a
        // FrameLayout, so the panel's params are FrameLayout.LayoutParams.
        val panelParams = panel.layoutParams as FrameLayout.LayoutParams
        panelParams.width = minOf(dp(300), screenW - dp(24))
        panel.layoutParams = panelParams

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }

        val savedX = prefs.overlayX
        val savedY = prefs.overlayY
        if (savedX >= 0 && savedY >= 0) {
            params.x = savedX
            params.y = savedY
        } else {
            params.x = screenW - bubble.width - dp(16)
            params.y = (screenH * 0.42f).toInt()
        }

        expanded = prefs.overlayExpanded
        applyExpanded()
        attachDragListeners()

        root.findViewById<ImageButton>(R.id.btnCloseOverlay)
            .setOnClickListener { closeOverlay() }
        root.findViewById<ImageButton>(R.id.btnCollapse).setOnClickListener { collapse() }
        root.findViewById<ImageButton>(R.id.ibPrevMessage).setOnClickListener {
            send(ReadAloudService.ACTION_PREV_MESSAGE)
        }
        root.findViewById<ImageButton>(R.id.ibPrevSentence).setOnClickListener {
            send(ReadAloudService.ACTION_PREV_SENTENCE)
        }
        ibPlayPause.setOnClickListener { onPlayPauseClicked() }
        root.findViewById<ImageButton>(R.id.ibNextSentence).setOnClickListener {
            send(ReadAloudService.ACTION_NEXT_SENTENCE)
        }
        root.findViewById<ImageButton>(R.id.ibNextMessage).setOnClickListener {
            send(ReadAloudService.ACTION_NEXT_MESSAGE)
        }
        root.findViewById<ImageButton>(R.id.ibStop).setOnClickListener {
            send(ReadAloudService.ACTION_STOP)
        }
        btnSpeed.setOnClickListener { cycleSpeed() }
        btnReadUnread.setOnClickListener {
            send(ReadAloudService.ACTION_PLAY_UNREAD)
        }
        root.findViewById<ImageButton>(R.id.ibOpenApp).setOnClickListener { openApp() }

        try {
            wm.addView(root, params)
            windowAdded = true
        } catch (e: Exception) {
            stopSelf()
            return
        }

        // Never draw over EchoRead's own UI if it is already in the foreground
        // (the service can be started while an activity is mid-lifecycle).
        root.visibility =
            if (EchoReadApp.resumedActivities > 0) View.GONE else View.VISIBLE

        // Periodic self-healing watchdog (see `heartbeat`).
        handler.postDelayed(heartbeat, HEARTBEAT_MS)

        ContextCompat.registerReceiver(
            this, stateReceiver, IntentFilter(ReadAloudService.BROADCAST_STATE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this, listReceiver, IntentFilter(ReadAloudService.BROADCAST_LIST),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        application.registerActivityLifecycleCallbacks(lifecycleCallbacks)

        // Pull the current playback state (or render the idle default).
        if (ReadAloudService.isRunning) {
            send(ReadAloudService.ACTION_REQUEST_STATE)
        } else {
            renderIdle()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Sticky: if the system kills us, come back (onCreate re-checks the
        // setting and the overlay permission).
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(heartbeat)
        runCatching { unregisterReceiver(stateReceiver) }
        runCatching { unregisterReceiver(listReceiver) }
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { application.unregisterActivityLifecycleCallbacks(lifecycleCallbacks) }
        if (windowAdded) {
            runCatching { wm.removeView(root) }
            windowAdded = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // --- window state ---------------------------------------------------------

    /** Follow the app's theme setting (system / light / dark) for the overlay. */
    private fun themedContext(): Context {
        val base = resources.configuration
        val cfg = Configuration(base)
        cfg.uiMode = when (prefs.themeMode) {
            AppCompatDelegate.MODE_NIGHT_NO ->
                (base.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    Configuration.UI_MODE_NIGHT_NO
            AppCompatDelegate.MODE_NIGHT_YES ->
                (base.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    Configuration.UI_MODE_NIGHT_YES
            else -> base.uiMode
        }
        return createConfigurationContext(cfg)
    }

    private fun applyExpanded() {
        bubble.visibility = if (expanded) View.GONE else View.VISIBLE
        panel.visibility = if (expanded) View.VISIBLE else View.GONE
        bubble.contentDescription = getString(
            if (expanded) R.string.overlay_collapse else R.string.overlay_expand
        )
        // Re-clamp once the window has re-laid out at the new size.
        root.post { clampToScreen() }
    }

    private fun expand() {
        if (expanded) return
        expanded = true
        prefs.overlayExpanded = true
        applyExpanded()
    }

    private fun collapse() {
        if (!expanded) return
        expanded = false
        prefs.overlayExpanded = false
        applyExpanded()
    }

    /** One-tap ×: the overlay is off until re-enabled in Settings. */
    private fun closeOverlay() {
        prefs.overlayEnabled = false
        Toast.makeText(this, R.string.overlay_closed, Toast.LENGTH_SHORT).show()
        stopSelf()
    }

    private fun clampToScreen() {
        if (!windowAdded) return
        val w = if (root.width > 0) root.width else return
        val h = if (root.height > 0) root.height else return
        params.x = params.x.coerceIn(0, (screenW - w).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (screenH - h).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(root, params) }
    }

    /**
     * Self-healing: some devices/ROMs drop third-party overlay windows when
     * the foreground app changes or under memory pressure. Any state/screen
     * event re-checks attachment and re-adds the window if it went away.
     */
    private fun ensureWindowAttached() {
        if (!windowAdded || root.isAttachedToWindow) return
        runCatching { wm.addView(root, params) }
        root.post { clampToScreen() }
    }

    /**
     * Re-add the window to climb to the top of the overlay stack — used when
     * the overlay becomes visible again, so another app's overlay (added
     * while we were hidden) cannot sit on top of it.
     */
    private fun raiseOverlayWindow() {
        if (!windowAdded || !root.isAttachedToWindow) return
        runCatching {
            wm.removeViewImmediate(root)
            wm.addView(root, params)
        }
        root.post { clampToScreen() }
    }

    /**
     * Periodic watchdog: re-attach the window if the system dropped it while
     * idle (no state broadcast would otherwise trigger the event-driven
     * checks), and stop for good if the overlay permission went away.
     */
    private val heartbeat = object : Runnable {
        override fun run() {
            if (!Settings.canDrawOverlays(this@OverlayService)) {
                stopSelf()
                return
            }
            ensureWindowAttached()
            handler.postDelayed(this, HEARTBEAT_MS)
        }
    }

    /**
     * Recent captured messages, newest first — tap one to read from it.
     * ACTION_READ_FROM ignores the read flag (the native core only filters
     * by read status for "read from first unread"), so messages already
     * marked as seen in their chat app are readable too. Rebuilt only when
     * the message set actually changes.
     */
    private fun refreshRecentMessages() {
        val msgs = store.listNewestFirst(RECENT_LIMIT)
        val key = msgs.joinToString(",") { "${it.id}:${it.read}" }
        if (key == lastRecentKey) return
        lastRecentKey = key
        recentContainer.removeAllViews()
        if (msgs.isEmpty()) {
            val hint = TextView(uiContext).apply {
                setText(R.string.overlay_no_messages)
                setPadding(dp(6), dp(4), dp(6), dp(4))
                setTextColor(uiContext.getColor(R.color.overlay_on_surface_variant))
                textSize = 12f
            }
            recentContainer.addView(hint)
            return
        }
        val inflater = LayoutInflater.from(uiContext)
        for (m in msgs) {
            val row = inflater.inflate(
                R.layout.item_overlay_message, recentContainer, false
            )
            val tv = row.findViewById<TextView>(R.id.tvMessage)
            val sender = m.sender.ifEmpty { m.appName.ifEmpty { m.app } }
            val sb = SpannableStringBuilder(sender)
            sb.setSpan(
                StyleSpan(Typeface.BOLD), 0, sender.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            sb.append(" · ")
            sb.append(m.text)
            tv.text = sb
            tv.contentDescription =
                getString(R.string.overlay_read_from_format, sender)
            row.setOnClickListener {
                send(
                    ReadAloudService.ACTION_READ_FROM,
                    ReadAloudService.EXTRA_ID to m.id,
                    ReadAloudService.EXTRA_APP to m.app
                )
                collapse()
            }
            recentContainer.addView(row)
        }
    }

    // --- drag / tap -------------------------------------------------------------

    // Tap gestures call performClick() inside dragListener for accessibility;
    // lint cannot trace the listener through the factory, hence the suppression.
    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListeners() {
        bubble.setOnTouchListener(
            dragListener(
                onTap = { if (!expanded) expand() },
                onLongPress = {
                    startActivity(
                        Intent(this, SettingsActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            )
        )
        panel.setOnTouchListener(dragListener(null))
    }

    private fun dragListener(onTap: (() -> Unit)?, onLongPress: (() -> Unit)? = null) =
        object : View.OnTouchListener {
            private val longPressRunnable = Runnable {
                longPressed = true
                onLongPress?.invoke()
            }

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        touchRawX = event.rawX
                        touchRawY = event.rawY
                        dragging = false
                        longPressed = false
                        if (onLongPress != null) {
                            handler.postDelayed(
                                longPressRunnable,
                                ViewConfiguration.getLongPressTimeout().toLong()
                            )
                        }
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - touchRawX
                        val dy = event.rawY - touchRawY
                        if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > tapSlop) {
                            dragging = true
                            handler.removeCallbacks(longPressRunnable)
                        }
                        if (dragging) {
                            params.x = (initialX + dx).toInt()
                                .coerceIn(0, (screenW - v.width).coerceAtLeast(0))
                            params.y = (initialY + dy).toInt()
                                .coerceIn(0, (screenH - v.height).coerceAtLeast(0))
                            runCatching { wm.updateViewLayout(root, params) }
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        handler.removeCallbacks(longPressRunnable)
                        when {
                            dragging -> persistPosition()
                            !longPressed -> {
                                v.performClick() // accessibility: announce the tap
                                onTap?.invoke()
                            }
                        }
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(longPressRunnable)
                        if (dragging) persistPosition()
                    }
                }
                return true
            }
        }

    private fun persistPosition() {
        prefs.overlayX = params.x
        prefs.overlayY = params.y
    }

    // --- state rendering ----------------------------------------------------------

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!Settings.canDrawOverlays(this@OverlayService)) {
                // Permission revoked while running — get out of the way.
                stopSelf()
                return
            }
            ensureWindowAttached()
            intent?.getStringExtra(ReadAloudService.EXTRA_STATE_JSON)?.let { render(it) }
        }
    }

    private val listReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            ensureWindowAttached()
            val json = lastStateJson
            if (json != null) render(json) else renderIdle()
        }
    }

    /** Screen unlocked / user present: re-check the window (watchdog). */
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            ensureWindowAttached()
        }
    }

    private fun renderIdle() {
        val st = JSONObject()
            .put("state", "idle")
            .put("speed", prefs.speed.toDouble())
        render(st.toString())
    }

    private fun render(json: String) {
        lastStateJson = json
        val st = try {
            JSONObject(json)
        } catch (e: Exception) {
            return
        }
        val state = st.optString("state", "idle")
        val unread = store.unreadCount()

        // Bubble ring + state dot.
        setBubbleRing(
            when (state) {
                "playing" -> uiContext.getColor(R.color.dot_active)
                "paused" -> uiContext.getColor(R.color.status_warn)
                else -> uiContext.getColor(R.color.overlay_ring_idle)
            }
        )
        dotState.backgroundTintList = ColorStateList.valueOf(
            when (state) {
                "playing" -> uiContext.getColor(R.color.dot_active)
                "paused" -> uiContext.getColor(R.color.status_warn)
                else -> uiContext.getColor(R.color.dot_inactive)
            }
        )

        ibPlayPause.setImageResource(
            if (state == "playing") R.drawable.ic_pause else R.drawable.ic_play
        )

        val speed = st.optDouble("speed", prefs.speed.toDouble())
        btnSpeed.text = getString(R.string.speed_format, speed)
        btnReadUnread.text = if (unread > 0)
            getString(R.string.overlay_read_unread_with_count, unread)
        else
            getString(R.string.overlay_read_unread)

        if (state == "idle") {
            tvSender.text = getString(R.string.overlay_idle)
            tvText.text = if (unread > 0)
                resources.getQuantityString(R.plurals.overlay_unread, unread, unread)
            else ""
            tvProgress.text = ""
        } else {
            val msg = store.byId(st.optLong("messageId", 0))
            tvSender.text = if (msg != null) {
                if (msg.appName.isNotEmpty()) "${msg.sender} · ${msg.appName}"
                else msg.sender
            } else {
                getString(R.string.overlay_reading)
            }
            tvText.text = msg?.text ?: ""
            val s = st.optInt("sentence", -1)
            val n = st.optInt("sentenceCount", 0)
            val p = st.optInt("position", -1)
            val size = st.optInt("size", 0)
            tvProgress.text = when {
                s >= 0 && n > 0 && p >= 0 && size > 0 ->
                    getString(R.string.player_progress, s + 1, n, p + 1, size)
                s >= 0 && n > 0 ->
                    getString(R.string.notif_sentence_of, s + 1, n)
                else -> ""
            }
        }
        refreshRecentMessages()
    }

    private fun setBubbleRing(color: Int) {
        val bg = bubble.background?.mutate() as? GradientDrawable ?: return
        bg.setStroke((1.5f * resources.displayMetrics.density).toInt().coerceAtLeast(1), color)
        bubble.background = bg
    }

    // --- commands ------------------------------------------------------------------

    private fun onPlayPauseClicked() {
        val state = lastStateJson
            ?.let { JSONObject(it).optString("state", "idle") }
            ?: "idle"
        when (state) {
            "playing" -> send(ReadAloudService.ACTION_PAUSE)
            "paused" -> send(ReadAloudService.ACTION_RESUME)
            else -> send(ReadAloudService.ACTION_PLAY_UNREAD)
        }
    }

    private fun cycleSpeed() {
        val current = lastStateJson
            ?.let { JSONObject(it).optDouble("speed", prefs.speed.toDouble()) }
            ?: prefs.speed.toDouble()
        val next = speedSteps.firstOrNull { it > current + 0.001 } ?: speedSteps.first()
        prefs.speed = next
        send(ReadAloudService.ACTION_SET_SPEED, ReadAloudService.EXTRA_SPEED to next)
    }

    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun send(action: String, vararg extras: Pair<String, Any>) {
        val i = Intent(this, ReadAloudService::class.java).setAction(action)
        for ((k, v) in extras) {
            when (v) {
                is Long -> i.putExtra(k, v)
                is Int -> i.putExtra(k, v)
                is Boolean -> i.putExtra(k, v)
                is Float -> i.putExtra(k, v)
                is String -> i.putExtra(k, v)
            }
        }
        try {
            if (ReadAloudService.isRunning) {
                startService(i)
            } else {
                ContextCompat.startForegroundService(this, i)
            }
        } catch (e: Exception) {
            Toast.makeText(
                this, R.string.overlay_playback_start_failed, Toast.LENGTH_SHORT
            ).show()
        }
    }

    // --- hide while EchoRead itself is in the foreground ---------------------------

    private val ourActivities = HashSet<Activity>()
    private val lifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
        override fun onActivityStarted(a: Activity) = Unit
        override fun onActivityResumed(a: Activity) {
            if (a.packageName != packageName) return
            ourActivities.add(a)
            root.visibility = View.GONE
        }
        override fun onActivityPaused(a: Activity) {
            if (a.packageName != packageName) return
            ourActivities.remove(a)
            if (ourActivities.isEmpty()) {
                root.visibility = View.VISIBLE
                // Another app's overlay may have been added while we were
                // hidden — climb back on top of it.
                raiseOverlayWindow()
            }
        }
        override fun onActivityStopped(a: Activity) = Unit
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
        override fun onActivityDestroyed(a: Activity) = Unit
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}