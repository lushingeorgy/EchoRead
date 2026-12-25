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

        /** Chat apps read by default (spec §5.4): WhatsApp, Telegram,
         *  Signal, IMO and the SMS apps. Note: regular WhatsApp only
         *  (com.whatsapp) — WhatsApp Business (com.whatsapp.w4b) is
         *  deliberately not included. These defaults apply to fresh
         *  installs only; once the user saves a watched-apps selection in
         *  Settings, that saved set wins. */
        val DEFAULT_WATCHED = setOf(
            "com.whatsapp",
            "org.telegram.messenger",
            "org.thoughtcrime.securesms",
            "com.imo.android.imoim",
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging"
        )

        /** A recommended messenger: display label + package name. */
        data class Messenger(val label: String, val pkg: String)

        /**
         * Registry of the §5.4 recommended messengers shown as a pinned
         * "Recommended" group at the top of Settings → Watched apps
         * (design/settings.md). Entries are listed even when the app is not
         * installed (and marked as such there). WhatsApp Business
         * (com.whatsapp.w4b) is intentionally absent.
         */
        val KNOWN_MESSAGERS = listOf(
            Messenger("WhatsApp", "com.whatsapp"),
            Messenger("Telegram", "org.telegram.messenger"),
            Messenger("Signal", "org.thoughtcrime.securesms"),
            Messenger("IMO", "com.imo.android.imoim"),
            Messenger("Snapchat", "com.snapchat.android"),
            Messenger("Skype", "com.skype.raider"),
            Messenger("Threema", "org.threema.threema"),
            Messenger("Discord", "com.discord"),
            Messenger("Viber", "com.viber.voip"),
            Messenger("Line", "jp.naver.line.android"),
            Messenger("Google Messages", "com.google.android.apps.messaging"),
            Messenger("Samsung Messages", "com.samsung.android.messaging")
        )
    }

    var themeMode: Int
        get() = sp.getInt("theme_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        set(v) { sp.edit().putInt("theme_mode", v).apply() }

    /** Playback speed. UI offers 0.5..2.0; the native core clamps to the
     *  same range (spec §5.5). */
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

    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) { sp.edit().putBoolean("onboarding_done", v).apply() }

    /** Floating overlay controls shown on top of other apps (default on,
     *  design/settings.md §3). */
    var overlayEnabled: Boolean
        get() = sp.getBoolean("overlay_enabled", true)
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

    /** Package names the accessibility reader may read (spec §5.4). */
    var watchedApps: Set<String>
        get() = sp.getStringSet("watched_apps", null) ?: DEFAULT_WATCHED
        set(v) { sp.edit().putStringSet("watched_apps", HashSet(v)).apply() }

    fun isWatched(pkg: String): Boolean = watchedApps.contains(pkg)
}
