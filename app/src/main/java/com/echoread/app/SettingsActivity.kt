package com.echoread.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.recyclerview.widget.LinearLayoutManager
import com.echoread.app.data.MessageStore
import com.echoread.app.data.Prefs
import com.echoread.app.service.OverlayService
import com.echoread.app.service.ReadAloudService
import com.echoread.app.tts.TtsController
import com.echoread.app.ui.AppAdapter
import com.echoread.app.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: Prefs
    private lateinit var store: MessageStore
    private var voiceTts: TtsController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        binding.toolbar.setNavigationOnClickListener { finish() }

        prefs = Prefs.get(this)
        store = MessageStore.get(this)

        setupTheme()
        setupSpeed()
        setupAutoPlay()
        setupOverlay()
        setupVoices()
        setupApps()
        setupData()
    }

    override fun onResume() {
        super.onResume()
        updateListenerStatus()
        reconcileOverlay()
    }

    // --- theme ----------------------------------------------------------------

    private fun setupTheme() {
        binding.rgTheme.check(
            when (prefs.themeMode) {
                AppCompatDelegate.MODE_NIGHT_NO -> R.id.rb_light
                AppCompatDelegate.MODE_NIGHT_YES -> R.id.rb_dark
                else -> R.id.rb_system
            }
        )
        binding.rgTheme.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rb_light -> AppCompatDelegate.MODE_NIGHT_NO
                R.id.rb_dark -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            prefs.themeMode = mode
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    }

    // --- speed ------------------------------------------------------------------

    private fun setupSpeed() {
        binding.seekSpeed.max = 200
        binding.seekSpeed.min = 50
        binding.seekSpeed.progress = (prefs.speed * 100).toInt().coerceIn(50, 200)
        binding.tvSpeedValue.text = getString(R.string.speed_format, prefs.speed)
        binding.seekSpeed.setOnSeekBarChangeListener(object :
            SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                binding.tvSpeedValue.text = getString(R.string.speed_format, progress / 100.0)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val s = (sb?.progress ?: 100) / 100f
                prefs.speed = s
                toService(ReadAloudService.ACTION_SET_SPEED, ReadAloudService.EXTRA_SPEED, s)
            }
        })
    }

    // --- auto-play ---------------------------------------------------------------

    private fun setupAutoPlay() {
        binding.swAutoPlay.isChecked = prefs.autoPlayNew
        binding.swAutoPlay.setOnCheckedChangeListener { _, v ->
            prefs.autoPlayNew = v
        }
    }

    // --- floating overlay -------------------------------------------------------

    private fun setupOverlay() {
        binding.swOverlay.isChecked = prefs.overlayEnabled
        binding.swOverlay.setOnCheckedChangeListener { _, v ->
            prefs.overlayEnabled = v
            if (v) OverlayService.ensureRunning(this) else OverlayService.stop(this)
            updateOverlayStatus()
        }
        binding.btnOverlayPermission.setOnClickListener {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
        updateOverlayStatus()
    }

    /**
     * Keeps the overlay service and the permission UI in sync — also runs
     * after returning from the system "display over other apps" screen.
     */
    private fun reconcileOverlay() {
        val granted = Settings.canDrawOverlays(this)
        binding.btnOverlayPermission.visibility =
            if (granted) View.GONE else View.VISIBLE
        if (prefs.overlayEnabled) {
            if (granted) OverlayService.ensureRunning(this)
            else OverlayService.stop(this)
        } else if (OverlayService.isRunning) {
            OverlayService.stop(this)
        }
        updateOverlayStatus()
    }

    private fun updateOverlayStatus() {
        val granted = Settings.canDrawOverlays(this)
        binding.tvOverlayStatus.setText(
            if (granted) R.string.overlay_perm_enabled else R.string.overlay_perm_disabled
        )
        binding.tvOverlayStatus.setTextColor(
            getColor(if (granted) R.color.status_ok else R.color.status_warn)
        )
    }

    // --- voices -------------------------------------------------------------------

    private fun setupVoices() {
        // A lightweight TTS instance just to enumerate the installed voices.
        voiceTts = TtsController(this, { }, { ok ->
            if (!ok) {
                binding.tvVoiceHint.setText(R.string.voice_none)
                return@TtsController
            }
            val tts = voiceTts ?: return@TtsController
            val voices = tts.voices()
            if (voices.isEmpty()) {
                binding.tvVoiceHint.setText(R.string.voice_none)
                return@TtsController
            }
            val names = ArrayList<String>()
            val keys = ArrayList<String?>()
            names.add(getString(R.string.voice_default))
            keys.add(null)
            for (v in voices) {
                names.add("${v.name}  (${v.locale.language})")
                keys.add(v.name)
            }
            val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, names)
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            binding.spinnerVoice.adapter = adapter
            val sel = keys.indexOf(prefs.voiceName).let { if (it >= 0) it else 0 }
            binding.spinnerVoice.setSelection(sel)
            binding.spinnerVoice.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?, view: View?, position: Int, id: Long
                    ) {
                        val v = keys[position]
                        prefs.voiceName = v
                        tts.setVoice(v)
                        // Always notify the service — a null selection means
                        // "back to the engine default" and must clear the
                        // stale voice there too (toService omits the extra
                        // when the value is null, which the service reads as
                        // "reset to default").
                        toService(ReadAloudService.ACTION_SET_VOICE, ReadAloudService.EXTRA_VOICE, v)
                    }
                    override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                }
        })
    }

    // --- watched apps ----------------------------------------------------------------

    private fun setupApps() {
        val pm = packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN)
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER)
        val watched = prefs.watchedApps
        val rows = ArrayList<AppAdapter.Row>()

        // Installed, launchable apps (excluding EchoRead itself), keyed by package.
        val installedLabels = HashMap<String, String>()
        val resolveInfos = pm.queryIntentActivities(mainIntent, 0)
        for (i in 0 until resolveInfos.size) {
            val ri = resolveInfos[i]
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == packageName || installedLabels.containsKey(pkg)) continue
            installedLabels[pkg] = ri.loadLabel(pm).toString()
        }

        val knownPkgs = Prefs.KNOWN_MESSAGERS.map { it.pkg }.toSet()

        // Watched apps must never disappear from the list, even if the
        // package-manager query missed them (Android 11+ visibility quirks
        // on some ROMs): resolve them directly and fold any hit into the
        // "Other installed apps" group below.
        for (pkg in watched) {
            if (pkg == packageName || installedLabels.containsKey(pkg)) continue
            if (pkg in knownPkgs) continue
            try {
                val info = pm.getApplicationInfo(pkg, 0)
                installedLabels[pkg] = pm.getApplicationLabel(info).toString()
            } catch (e: Exception) {
                // Not installed (or not resolvable) — nothing to list.
            }
        }

        // Recommended messengers, pinned to the top — listed even when not
        // installed (marked as such) so they stay easy to find and toggle.
        rows.add(AppAdapter.Row.H(AppAdapter.Header(getString(R.string.apps_group_recommended))))
        for (m in Prefs.KNOWN_MESSAGERS) {
            rows.add(
                AppAdapter.Row.A(
                    AppAdapter.AppEntry(
                        label = m.label,
                        pkg = m.pkg,
                        checked = watched.contains(m.pkg),
                        installed = installedLabels.containsKey(m.pkg)
                    )
                )
            )
        }

        // Everything else that is installed, alphabetically.
        rows.add(AppAdapter.Row.H(AppAdapter.Header(getString(R.string.apps_group_other))))
        val others = installedLabels.entries
            .filter { it.key !in knownPkgs }
            .sortedBy { it.value.lowercase() }
        for ((pkg, label) in others) {
            rows.add(
                AppAdapter.Row.A(
                    AppAdapter.AppEntry(
                        label = label,
                        pkg = pkg,
                        checked = watched.contains(pkg),
                        installed = true
                    )
                )
            )
        }

        binding.rvApps.layoutManager = LinearLayoutManager(this)
        binding.rvApps.adapter = AppAdapter(rows) { set ->
            // Save the user's full selection (recommended + others). New
            // defaults never clobber an existing saved selection — they only
            // apply until the first save (see Prefs.DEFAULT_WATCHED).
            // Watched packages that are not in the list at all (e.g. an app
            // that got uninstalled, or one the package query cannot see) are
            // preserved, so toggling anything else never silently drops them.
            val listed = rows
                .filterIsInstance<AppAdapter.Row.A>()
                .map { it.app.pkg }
                .toSet()
            val preserved = prefs.watchedApps.filter { it !in listed }
            prefs.watchedApps = set + preserved
        }
    }

    // --- data / listener --------------------------------------------------------------

    private fun setupData() {
        updateListenerStatus()
        binding.btnListenerSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        binding.btnClearHistory.setOnClickListener {
            store.clear()
            toService(ReadAloudService.ACTION_CLEAR_QUEUE)
            sendBroadcast(
                Intent(ReadAloudService.BROADCAST_LIST).setPackage(packageName)
            )
        }
    }

    private fun updateListenerStatus() {
        val enabled = isListenerEnabled()
        binding.tvListenerStatus.setText(
            if (enabled) R.string.listener_enabled else R.string.listener_disabled
        )
        binding.tvListenerStatus.setTextColor(
            getColor(if (enabled) R.color.status_ok else R.color.status_warn)
        )
    }

    private fun isListenerEnabled(): Boolean {
        val flat = Settings.Secure.getString(
            contentResolver, "enabled_notification_listeners"
        ) ?: return false
        return flat.contains(packageName)
    }

    override fun onDestroy() {
        // The voice-list picker owns a full TextToSpeech instance; release it.
        voiceTts?.shutdown()
        voiceTts = null
        super.onDestroy()
    }

    private fun toService(action: String, key: String? = null, value: Any? = null) {
        if (!ReadAloudService.isRunning) return
        val i = Intent(this, ReadAloudService::class.java).setAction(action)
        if (key != null && value != null) {
            when (value) {
                is Float -> i.putExtra(key, value)
                is String -> i.putExtra(key, value)
            }
        }
        startService(i)
    }
}