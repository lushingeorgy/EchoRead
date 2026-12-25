package com.echoread.app

object NativeBridge {
    init {
        System.loadLibrary("echocore")
    }

    external fun nativeInit(): Long
    external fun nativeDestroy(handle: Long)

    external fun nativeEnqueue(
        handle: Long, id: Long, app: String, appName: String,
        sender: String, text: String, read: Boolean, ts: Long
    ): Long

    external fun nativePlayMessage(handle: Long, id: Long): Boolean
    external fun nativeReadFrom(handle: Long, id: Long, app: String): Boolean
    external fun nativePause(handle: Long): Boolean
    external fun nativeResume(handle: Long): Boolean
    external fun nativeStop(handle: Long): Boolean
    external fun nativeSkipSentence(handle: Long, direction: Int): Boolean
    external fun nativeSkipMessage(handle: Long, direction: Int): Boolean
    external fun nativeSetSpeed(handle: Long, speed: Float)
    external fun nativeSetVoice(handle: Long, voice: String)
    external fun nativeOnChunkDone(handle: Long)
    external fun nativeClearQueue(handle: Long)
    external fun nativeMarkRead(handle: Long, id: Long): Boolean

    /** JSON array of message ids marked read during playback; null if none. */
    external fun nativeTakeReadUpdates(handle: Long): String?

    /** Returns a JSON event string or null when nothing is pending. */
    external fun nativeTakeEvent(handle: Long): String?

    /** JSON snapshot of the player state. */
    external fun nativeStateJson(handle: Long): String?

    external fun nativeQueuedCount(handle: Long): Long

    /**
     * spec §4.1/§5.1: parse a captured chat screen into ordered messages
     * (oldest visible first, ready for the player queue). Stateless — no
     * player handle needed. The arrays are parallel, one entry per captured
     * cell. Returns a JSON array [{"sender":..,"text":..,"timestamp":..}],
     * or null when the screen holds no readable messages.
     */
    external fun nativeParseChatScreen(
        app: String, appName: String,
        senders: Array<String>, texts: Array<String>, timestampLabels: Array<String>
    ): String?
}
