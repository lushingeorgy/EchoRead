package com.echoread.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.echoread.app.data.MessageStore
import com.echoread.app.data.Prefs
import com.echoread.app.data.StoredMessage
import com.echoread.app.databinding.ActivityMainBinding
import com.echoread.app.service.OverlayService
import com.echoread.app.service.ReadAloudService
import com.echoread.app.ui.MessageAdapter
import org.json.JSONObject

/**
 * The app hub (spec §9.1): settings entry, voice/speed/theme controls and
 * the read-only message history with tap-to-replay. No live capture list,
 * no "read from first unread" — reading a live chat is triggered from the
 * overlay ("Read chat", §5.1).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: MessageStore
    private lateinit var prefs: Prefs
    private lateinit var adapter: MessageAdapter

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent?.getStringExtra(ReadAloudService.EXTRA_STATE_JSON)
                ?.let { updatePlayerUi(it) }
        }
    }

    private val listReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            reload()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        store = MessageStore.get(this)
        prefs = Prefs.get(this)

        setSupportActionBar(binding.toolbar)

        if (!prefs.onboardingDone) {
            // Show the guide first; a fresh MainActivity instance is started
            // when the guide finishes (singleTask prevents stacking).
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }

        // Read-only history: tapping a row (or its replay button) replays
        // from that message onward (§5.6).
        adapter = MessageAdapter { msg -> replay(msg) }
        binding.listMessages.layoutManager = LinearLayoutManager(this)
        binding.listMessages.adapter = adapter

        binding.ibPlayPause.setOnClickListener { onPlayPauseClicked() }
        binding.ibPrevSentence.setOnClickListener {
            sendCommand(ReadAloudService.ACTION_PREV_SENTENCE)
        }
        binding.ibNextSentence.setOnClickListener {
            sendCommand(ReadAloudService.ACTION_NEXT_SENTENCE)
        }
        binding.ibPrevMessage.setOnClickListener {
            sendCommand(ReadAloudService.ACTION_PREV_MESSAGE)
        }
        binding.ibNextMessage.setOnClickListener {
            sendCommand(ReadAloudService.ACTION_NEXT_MESSAGE)
        }
        binding.btnSpeed.setOnClickListener { showSpeedDialog() }
        binding.btnVoice.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        reload()
        requestNotificationPermission()
    }

    override fun onStart() {
        super.onStart()
        ContextCompat.registerReceiver(
            this, stateReceiver, IntentFilter(ReadAloudService.BROADCAST_STATE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this, listReceiver, IntentFilter(ReadAloudService.BROADCAST_LIST),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ensureServiceRunning()
        // Keep the floating overlay alive across service restarts.
        OverlayService.ensureRunning(this)
    }

    override fun onResume() {
        super.onResume()
        reload()
        // Ask the service to re-broadcast its state (fresh UI after config
        // changes or when the service started before we registered).
        if (ReadAloudService.isRunning) {
            sendCommand(ReadAloudService.ACTION_REQUEST_STATE)
        }
    }

    override fun onStop() {
        super.onStop()
        runCatching { unregisterReceiver(stateReceiver) }
        runCatching { unregisterReceiver(listReceiver) }
    }

    // --- history ----------------------------------------------------------------

    private fun reload() {
        val items = store.listNewestFirst(500)
        adapter.submit(items)
        binding.tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    /** Replay from this message onward (§5.6). */
    private fun replay(msg: StoredMessage) {
        sendCommand(
            ReadAloudService.ACTION_READ_FROM,
            ReadAloudService.EXTRA_ID to msg.id,
            ReadAloudService.EXTRA_APP to msg.app
        )
    }

    // --- player bar ----------------------------------------------------------

    private fun onPlayPauseClicked() {
        val state = lastState?.optString("state", "idle") ?: "idle"
        when (state) {
            "playing" -> sendCommand(ReadAloudService.ACTION_PAUSE)
            "paused" -> sendCommand(ReadAloudService.ACTION_RESUME)
            // Idle: playback starts from the overlay ("Read chat") or from
            // a history tap (§5.1); there is nothing to resume here.
        }
    }

    private var lastState: JSONObject? = null

    private fun updatePlayerUi(json: String) {
        val st = try {
            JSONObject(json)
        } catch (e: Exception) {
            return
        }
        lastState = st
        val state = st.optString("state", "idle")
        binding.ibPlayPause.setImageResource(
            if (state == "playing") R.drawable.ic_pause else R.drawable.ic_play
        )
        val s = st.optInt("sentence", -1)
        val n = st.optInt("sentenceCount", 0)
        val pos = st.optInt("position", -1)
        val size = st.optInt("size", 0)
        binding.tvProgress.text = when {
            state == "idle" -> getString(R.string.player_idle)
            s >= 0 && n > 0 ->
                getString(R.string.player_progress, s + 1, n, pos + 1, size)
            else -> ""
        }
        val speed = st.optDouble("speed", 1.0)
        binding.btnSpeed.text = getString(R.string.speed_format, speed)
        val voice = st.optString("voice", "")
        binding.btnVoice.text =
            if (voice.isEmpty()) getString(R.string.voice_default) else voice
    }

    private fun showSpeedDialog() {
        val current = lastState?.optDouble("speed", prefs.speed.toDouble())
            ?: prefs.speed.toDouble()
        val view = layoutInflater.inflate(R.layout.dialog_speed, null)
        val seek = view.findViewById<android.widget.SeekBar>(R.id.seek_speed)
        val label = view.findViewById<android.widget.TextView>(R.id.tv_speed_value)
        seek.max = 200
        seek.min = 50
        seek.progress = (current * 100).toInt().coerceIn(50, 200)
        label.text = getString(R.string.speed_format, seek.progress / 100.0)
        seek.setOnSeekBarChangeListener(object :
            android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, u: Boolean) {
                label.text = getString(R.string.speed_format, p / 100.0)
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) = Unit
        })
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.speed_title)
            .setView(view)
            .setPositiveButton(R.string.action_apply) { _, _ ->
                val s = seek.progress / 100f
                prefs.speed = s
                sendCommand(
                    ReadAloudService.ACTION_SET_SPEED,
                    ReadAloudService.EXTRA_SPEED to s
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // --- service plumbing ------------------------------------------------------

    private fun ensureServiceRunning() {
        if (!ReadAloudService.isRunning) {
            val i = Intent(this, ReadAloudService::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                ContextCompat.startForegroundService(this, i)
            } else {
                startService(i)
            }
        }
    }

    private fun sendCommand(action: String, vararg extras: Pair<String, Any>) {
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
        ensureServiceRunning()
        if (Build.VERSION.SDK_INT >= 26) {
            ContextCompat.startForegroundService(this, i)
        } else {
            startService(i)
        }
    }

    // --- theme / menu ----------------------------------------------------------

    /** Cycle system → light → dark (design/main-hub.md), toast the mode. */
    private fun cycleTheme() {
        val (mode, toastRes) = when (prefs.themeMode) {
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM ->
                AppCompatDelegate.MODE_NIGHT_NO to R.string.theme_toast_light
            AppCompatDelegate.MODE_NIGHT_NO ->
                AppCompatDelegate.MODE_NIGHT_YES to R.string.theme_toast_dark
            else ->
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM to R.string.theme_toast_system
        }
        prefs.themeMode = mode
        AppCompatDelegate.setDefaultNightMode(mode)
        Toast.makeText(this, toastRes, Toast.LENGTH_SHORT).show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_theme -> {
                cycleTheme()
                true
            }
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101
            )
        }
    }
}