package com.echoread.app.service

import android.content.Intent
import android.service.accessibility.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.echoread.app.data.Prefs

/**
 * One message cell captured from the accessibility tree of a chat screen:
 * what [ReadAloudService] hands to the native C++ core parser
 * (spec §4.1: screen content → messages goes through the core).
 */
data class ScreenCell(
    val sender: String,
    val text: String,
    val timestampLabel: String
)

/**
 * Accessibility service that reads the chat conversation displayed in
 * watched chat apps (spec §5.1/§5.4).
 *
 * Privacy model (spec §3.1, §5.1): EchoRead never modifies, sends or
 * interacts with anything inside chat apps — this service only *reads* the
 * accessibility tree of the foreground window, and only when the user
 * explicitly taps "Read chat" on the overlay. Nothing auto-reads.
 *
 * The watched-app gate lives in code (not in the static service config)
 * because the watched set is user-editable in Settings.
 */
class ChatAccessibilityService : AccessibilityService() {

    companion object {
        /** Live instance, or null while the user has not enabled the service. */
        @Volatile
        var instance: ChatAccessibilityService? = null
            private set

        /**
         * Time-like timestamp labels: "12:34", "9:05 PM", "12:34:56".
         * Used to tell a message's time label apart from its body text.
         */
        private val TIME_LABEL = Regex(
            """^\d{1,2}:\d{2}(:\d{2})?(\s*([Aa]\.?[Mm]\.?)|[AP]M)?$"""
        )

        fun isTimeLabel(s: String): Boolean = TIME_LABEL.matches(s.trim())

        /** Class-name fragments that mark a scrollable conversation list. */
        private val LIST_CLASS_HINTS = listOf(
            "recyclerview", "listview", "scrollview", "nestedscroll",
            "abslistview", "gridview"
        )
    }

    override fun onServiceConnected() {
        instance = this
    }

    // Polling-driven design: events are not consumed; the reader captures
    // the screen on demand (Read chat) and while a session is active.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    /** Package currently in the foreground, or null when unknown. */
    fun foregroundPackage(): String? = rootInActiveWindow?.packageName?.toString()

    /** True when the foreground app is a watched app. */
    fun isWatchedChatForeground(): Boolean {
        val pkg = foregroundPackage() ?: return false
        return Prefs.get(applicationContext).isWatched(pkg)
    }

    /**
     * Best-effort capture of the displayed conversation: message cells in
     * on-screen order (oldest visible first — the order chat apps render a
     * conversation). Returns empty when the foreground app is not watched,
     * the window cannot be read, or no conversation could be detected.
     *
     * Heuristic (documented, best-effort across chat apps):
     *  1. find the conversation list — the scrollable container holding the
     *     most text (RecyclerView/ScrollView rows in chat apps);
     *  2. each direct child of that container is one message row;
     *  3. within a row: a time-like node is the timestamp label, the
     *     longest remaining node is the message body, and any other short
     *     node is the sender (group chats show the member name).
     *
     * The C++ core parser (task t3) does the real cleaning, normalization
     * and duplicate collapsing on these cells.
     */
    fun extractCells(): List<ScreenCell> {
        val pkg = foregroundPackage() ?: return emptyList()
        if (!Prefs.get(applicationContext).isWatched(pkg)) return emptyList()
        val root = rootInActiveWindow ?: return emptyList()

        val container = findConversationContainer(root) ?: return emptyList()
        val out = ArrayList<ScreenCell>()
        val rowCount = container.childCount
        for (i in 0 until rowCount) {
            val row = container.getChild(i) ?: continue
            val texts = collectTexts(row)
            val cell = rowToCell(texts)
            if (cell != null) out.add(cell)
            row.recycle()
        }
        if (container !== root) container.recycle()
        root.recycle()
        return out
    }

    /**
     * The node that holds the conversation: prefer a scrollable/list-like
     * container with the most text descendants; fall back to the root's
     * child with the most text.
     */
    private fun findConversationContainer(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestScore = -1
        var bestIsList = false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 400) {
            val node = queue.removeFirst()
            visited++
            val textCount = collectTexts(node).size
            val className = node.className?.toString()?.lowercase() ?: ""
            val isList = LIST_CLASS_HINTS.any { className.contains(it) } || node.isScrollable
            // Scrollable/list containers win; among equals, more text wins.
            val score = if (isList) 1_000_000 + textCount else textCount
            if (score > bestScore && textCount > 0) {
                // The root is recycled by the caller; never recycle it here.
                if (best != null && best !== root) best.recycle()
                best = node
                bestScore = score
                bestIsList = isList
                // Keep walking to find a better (list-like) container.
            } else if (best == null || best !== node) {
                if (node !== root) node.recycle()
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        // Drain the queue, recycling everything except the winner and root.
        while (queue.isNotEmpty()) {
            queue.removeFirst().recycle()
        }
        if (best == null || !bestIsList) {
            // No list-like container found: nothing readable as a conversation.
            if (best != null && best !== root) best.recycle()
            return null
        }
        return best
    }

    /** Ordered, de-duplicated, non-empty text nodes under [node] (depth-first). */
    private fun collectTexts(node: AccessibilityNodeInfo): List<String> {
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(node)
        var visited = 0
        while (queue.isNotEmpty() && visited < 200) {
            val n = queue.removeFirst()
            visited++
            val t = n.text?.toString()?.trim()
            if (!t.isNullOrEmpty() && seen.add(t)) out.add(t)
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return out
    }

    /** Maps one row's text nodes to a [ScreenCell]; null when not a message. */
    private fun rowToCell(texts: List<String>): ScreenCell? {
        if (texts.isEmpty()) return null
        val label = texts.firstOrNull { isTimeLabel(it) } ?: ""
        val pool = texts.filter { it != label }
        if (pool.isEmpty()) return null
        // The message body is the longest text in the row in every chat UI.
        val body = pool.maxByOrNull { it.length } ?: return null
        // Group chats show the sender as a separate short node.
        val sender = pool.firstOrNull { it != body && it.length <= 48 } ?: ""
        return ScreenCell(sender, body, label)
    }
}