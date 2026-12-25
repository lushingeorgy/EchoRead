package com.echoread.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class StoredMessage(
    val id: Long,
    val app: String,
    val appName: String,
    val sender: String,
    val text: String,
    val read: Boolean,
    val ts: Long
)

/**
 * SQLite persistence for messages captured by the accessibility reader
 * (local history, spec §5.6/invariant 3). Messages are kept in insertion
 * (chronological) order; `id` grows monotonically, which the native player
 * relies on for playlist slicing. The read flag is local bookkeeping only
 * (spec §5.3: a message is marked read when fully read aloud) — there is no
 * unread concept (spec §7).
 */
class MessageStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "echoread.db"
        private const val DB_VERSION = 1
        const val MAX_MESSAGES = 1000

        @Volatile
        private var instance: MessageStore? = null

        fun get(context: Context): MessageStore = instance ?: synchronized(this) {
            instance ?: MessageStore(context).also { instance = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE messages (
                   id       INTEGER PRIMARY KEY AUTOINCREMENT,
                   app      TEXT NOT NULL,
                   app_name TEXT,
                   sender   TEXT,
                   text     TEXT NOT NULL,
                   read     INTEGER NOT NULL DEFAULT 0,
                   ts       INTEGER NOT NULL,
                   dup_key  TEXT NOT NULL UNIQUE
               )"""
        )
        db.execSQL("CREATE INDEX idx_messages_read ON messages(read)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS messages")
        onCreate(db)
    }

    /**
     * Stores a message captured from the screen. Content-based dedup
     * (app + sender + text): repeated "Read chat" taps on the same screen
     * do not pile up duplicates in the history — the existing row's id is
     * returned instead. Trade-off (documented): two genuinely identical
     * messages from the same sender collapse into one history row.
     * Returns the row id, or -1 when the row could not be written.
     */
    fun insert(app: String, appName: String, sender: String, text: String, ts: Long): Long {
        val dupKey = "$app|$sender|${text.hashCode()}"
        val cv = ContentValues().apply {
            put("app", app)
            put("app_name", appName)
            put("sender", sender)
            put("text", text)
            put("read", 0)
            put("ts", ts)
            put("dup_key", dupKey)
        }
        val id = writableDatabase.insertWithOnConflict(
            "messages", null, cv, SQLiteDatabase.CONFLICT_IGNORE
        )
        if (id != -1L) {
            prune()
            return id
        }
        // Already stored: hand back the existing row's id.
        readableDatabase.rawQuery(
            "SELECT id FROM messages WHERE dup_key = ?", arrayOf(dupKey)
        ).use { c -> return if (c.moveToFirst()) c.getLong(0) else -1L }
    }

    private fun prune() {
        writableDatabase.execSQL(
            "DELETE FROM messages WHERE id NOT IN " +
                "(SELECT id FROM messages ORDER BY id DESC LIMIT ?)",
            arrayOf(MAX_MESSAGES.toString())
        )
    }

    private fun map(c: Cursor) = StoredMessage(
        c.getLong(0),
        c.getString(1) ?: "",
        c.getString(2) ?: "",
        c.getString(3) ?: "",
        c.getString(4) ?: "",
        c.getInt(5) == 1,
        c.getLong(6)
    )

    private val cols = "id, app, app_name, sender, text, read, ts"

    /** Newest first — for the message list UI. */
    fun listNewestFirst(limit: Int = 500): List<StoredMessage> {
        readableDatabase.query(
            "messages", cols.split(",").toTypedArray(), null, null, null, null,
            "id DESC", limit.toString()
        ).use { c ->
            val out = ArrayList<StoredMessage>(c.count)
            while (c.moveToNext()) out.add(map(c))
            return out
        }
    }

    /** Oldest first — for syncing into the native queue. */
    fun listOldestFirst(limit: Int = MAX_MESSAGES): List<StoredMessage> {
        readableDatabase.query(
            "messages", cols.split(",").toTypedArray(), null, null, null, null,
            "id ASC", limit.toString()
        ).use { c ->
            val out = ArrayList<StoredMessage>(c.count)
            while (c.moveToNext()) out.add(map(c))
            return out
        }
    }

    /** Records that a message has been fully read aloud (spec §5.3). */
    fun markRead(id: Long) {
        writableDatabase.execSQL(
            "UPDATE messages SET read = 1 WHERE id = ?", arrayOf(id.toString())
        )
    }

    /** Single message by id (overlay preview of the current message). */
    fun byId(id: Long): StoredMessage? {
        if (id <= 0) return null
        readableDatabase.query(
            "messages", cols.split(",").toTypedArray(),
            "id = ?", arrayOf(id.toString()), null, null, null
        ).use { c ->
            return if (c.moveToFirst()) map(c) else null
        }
    }

    fun clear() {
        writableDatabase.execSQL("DELETE FROM messages")
    }
}
