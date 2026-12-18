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
 * SQLite persistence for captured chat messages. Messages are kept in
 * insertion (chronological) order; `id` grows monotonically, which the
 * native player relies on for playlist slicing.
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
     * Inserts a message. Duplicate notifications (same app, time, text)
     * are ignored. Returns the row id, or -1 when ignored.
     */
    fun insert(app: String, appName: String, sender: String, text: String, ts: Long): Long {
        val dupKey = "$app|$ts|${text.hashCode()}"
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
        if (id != -1L) prune()
        return id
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

    fun markRead(id: Long) {
        writableDatabase.execSQL(
            "UPDATE messages SET read = 1 WHERE id = ?", arrayOf(id.toString())
        )
    }

    /**
     * Marks the newest unread message matching app+sender+text as read.
     * Returns its id (so the caller can sync the native queue), or -1 when
     * there is no match. Queries the id first and marks exactly that row —
     * duplicate sender+text can no longer mark the wrong message.
     */
    fun markReadMatching(app: String, sender: String, text: String): Long {
        var id = -1L
        readableDatabase.rawQuery(
            """SELECT id FROM messages
               WHERE app = ? AND sender = ? AND text = ? AND read = 0
               ORDER BY id DESC LIMIT 1""",
            arrayOf(app, sender, text)
        ).use { c ->
            if (c.moveToFirst()) id = c.getLong(0)
        }
        if (id > 0) markRead(id)
        return id
    }

    fun markReadFrom(id: Long) {
        writableDatabase.execSQL(
            "UPDATE messages SET read = 1 WHERE id >= ?", arrayOf(id.toString())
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

    /** Oldest unread message id, or null when everything is read. */
    fun firstUnreadId(): Long? {
        readableDatabase.rawQuery(
            "SELECT id FROM messages WHERE read = 0 ORDER BY id ASC LIMIT 1", null
        ).use { c -> return if (c.moveToFirst()) c.getLong(0) else null }
    }

    fun unreadCount(): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM messages WHERE read = 0", null
        ).use { c -> return if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun clear() {
        writableDatabase.execSQL("DELETE FROM messages")
    }
}