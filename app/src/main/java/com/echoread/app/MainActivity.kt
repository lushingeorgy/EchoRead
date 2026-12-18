package com.echoread.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.PopupMenu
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

        adapter = MessageAdapter { msg, anchor -> showItemMenu(msg, anchor) }
        binding.listMessages.layoutManager = LinearLayoutManager(this)
        binding.listMessages.adapter = adapter

        binding.btnReadUnread.setOnClickListener {
            sendCommand(ReadAloudService.ACTION_PLAY_UNREAD)
        }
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

    // --- list ----------------------------------------------------------------

    private fun reload() {
        val items = store.listNewestFirst(500)
        adapter.submit(items)
        binding.tvEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        val unread = store.unreadCount()
        binding.btnReadUnread.text = if (unread > 0)
            getString(R.string.read_first_unread_with_count, unread)
        else
            getString(R.string.read_first_unread)
    }

    private fun showItemMenu(msg: StoredMessage, anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, R.string.action_read_this)
        popup.menu.add(0, 2, 1, R.string.action_read_from_here)
        popup.menu.add(0, 3, 2, R.string.action_mark_read)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> sendCommand(
                    ReadAloudService.ACTION_PLAY_MESSAGE,
                    ReadAloudService.EXTRA_ID to msg.id
                )
                2 -> sendCommand(
                    ReadAloudService.ACTION_READ_FROM,
                    ReadAloudService.EXTRA_ID to msg.id,
                    ReadAloudService.EXTRA_APP to msg.app
                )
                3 -> markRead(msg)
            }
            true
        }
        popup.show()
    }

    private fun markRead(msg: StoredMessage) {
        store.markRead(msg.id)
        if (ReadAloudService.isRunning) {
            // Keep the native queue's read flags in sync.
            sendCommand(
                ReadAloudService.ACTION_ENQUEUE,
                ReadAloudService.EXTRA_ID to msg.id,
                ReadAloudService.EXTRA_APP to msg.app,
                ReadAloudService.EXTRA_APP_NAME to msg.appName,
                ReadAloudService.EXTRA_SENDER to msg.sender,
                ReadAloudService.EXTRA_TEXT to msg.text,
                ReadAloudService.EXTRA_TS to msg.ts,
                ReadAloudService.EXTRA_READ to true
            )
        }
        reload()
    }

    // --- player bar ----------------------------------------------------------

    private fun onPlayPauseClicked() {
        val state = lastState?.optString("state", "idle") ?: "idle"
        when (state) {
            "playing" -> sendCommand(ReadAloudService.ACTION_PAUSE)
            "paused" -> sendCommand(ReadAloudService.ACTION_RESUME)
            else -> sendCommand(ReadAloudService.ACTION_PLAY_UNREAD)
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

    private fun isNight(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    private fun toggleTheme() {
        val mode = if (isNight()) AppCompatDelegate.MODE_NIGHT_NO
        else AppCompatDelegate.MODE_NIGHT_YES
        prefs.themeMode = mode
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        menu.findItem(R.id.action_theme)?.setIcon(
            if (isNight()) R.drawable.ic_light_mode else R.drawable.ic_dark_mode
        )
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_theme -> {
                toggleTheme()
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