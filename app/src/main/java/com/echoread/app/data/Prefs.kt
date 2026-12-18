package com.echoread.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate

class Prefs private constructor(private val sp: SharedPreferences) {

    companion object {
        @Volatile
        private var instance: Prefs? = null

        fun get(context: Context): Prefs = instance ?: synchronized(this) {
            instance ?: Prefs(
                context.applicationContext
                    .getSharedPreferences("echoread_prefs", Context.MODE_PRIVATE)
            ).also { instance = it }
        }

        /** Chat apps listened to by default.
         *  Note: regular WhatsApp only (com.whatsapp) — WhatsApp Business
         *  (com.whatsapp.w4b) is deliberately not included.
         *  These defaults apply to fresh installs only; once the user saves a
         *  watched-apps selection in Settings, that saved set wins. */
        val DEFAULT_WATCHED = setOf(
            "com.whatsapp",
            "org.telegram.messenger",
            "org.thoughtcrime.securesms",
            "com.facebook.orca",
            "com.instagram.android",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.viber.voip",
            "jp.naver.line.android",
            "com.imo.android.imoim",
            "com.snapchat.android",
            "com.skype.raider",
            "org.threema.threema",
            "com.discord"
        )

        /** A recommended messenger: display label + package name. */
        data class Messenger(val label: String, val pkg: String)

        /**
         * Registry of widely used messengers shown as a pinned "Recommended"
         * group at the top of Settings → Watched apps. Entries are listed even
         * when the app is not installed (and marked as such there).
         * WhatsApp Business (com.whatsapp.w4b) is intentionally absent.
         */
        val KNOWN_MESSAGERS = listOf(
            Messenger("WhatsApp", "com.whatsapp"),
            Messenger("Telegram", "org.telegram.messenger"),
            Messenger("Signal", "org.thoughtcrime.securesms"),
            Messenger("Messenger", "com.facebook.orca"),
            Messenger("Instagram", "com.instagram.android"),
            Messenger("IMO", "com.imo.android.imoim"),
            Messenger("Snapchat", "com.snapchat.android"),
            Messenger("Skype", "com.skype.raider"),
            Messenger("Threema", "org.threema.threema"),
            Messenger("Discord", "com.discord"),
            Messenger("Viber", "com.viber.voip"),
            Messenger("Line", "jp.naver.line.android")
        )
    }

    var themeMode: Int
        get() = sp.getInt("theme_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        set(v) { sp.edit().putInt("theme_mode", v).apply() }

    /** Playback speed. UI offers 0.5..2.0 (what TTS engines support);
     *  the native core clamps to 0.5..3.0 as an engine-agnostic bound. */
    var speed: Float
        get() = sp.getFloat("speed", 1.0f)
        set(v) { sp.edit().putFloat("speed", v).apply() }

    /** Selected TTS voice name; null = engine default. */
    var voiceName: String?
        get() = if (sp.contains("voice")) sp.getString("voice", null) else null
        set(v) {
            sp.edit().apply {
                if (v == null) remove("voice") else putString("voice", v)
            }.apply()
        }

    /** Automatically start reading when a new message arrives. */
    var autoPlayNew: Boolean
        get() = sp.getBoolean("auto_play_new", false)
        set(v) { sp.edit().putBoolean("auto_play_new", v).apply() }

    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) { sp.edit().putBoolean("onboarding_done", v).apply() }

    /** Floating overlay controls shown on top of other apps. */
    var overlayEnabled: Boolean
        get() = sp.getBoolean("overlay_enabled", false)
        set(v) { sp.edit().putBoolean("overlay_enabled", v).apply() }

    /** Saved overlay window position (px); -1 = not placed yet. */
    var overlayX: Int
        get() = sp.getInt("overlay_x", -1)
        set(v) { sp.edit().putInt("overlay_x", v).apply() }

    var overlayY: Int
        get() = sp.getInt("overlay_y", -1)
        set(v) { sp.edit().putInt("overlay_y", v).apply() }

    /** Whether the overlay starts expanded (panel) or as a bubble. */
    var overlayExpanded: Boolean
        get() = sp.getBoolean("overlay_expanded", false)
        set(v) { sp.edit().putBoolean("overlay_expanded", v).apply() }

    /** Package names the notification listener should capture. */
    var watchedApps: Set<String>
        get() = sp.getStringSet("watched_apps", null) ?: DEFAULT_WATCHED
        set(v) { sp.edit().putStringSet("watched_apps", HashSet(v)).apply() }

    fun isWatched(pkg: String): Boolean = watchedApps.contains(pkg)
}