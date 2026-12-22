package com.tabletaide.ide.ui

/** Pure text helpers behind the editor, kept free of Compose so they can be unit tested. */

fun lineStartOffset(text: String, line: Int): Int {
    var offset = 0
    repeat((line - 1).coerceAtLeast(0)) {
        val next = text.indexOf('\n', offset)
        if (next < 0) return offset
        offset = next + 1
    }
    return offset
}

/** Offsets where each logical line begins; always contains 0. */
fun lineStarts(text: String): IntArray {
    var count = 1
    for (c in text) if (c == '\n') count++
    val starts = IntArray(count)
    var line = 1
    for (i in text.indices) if (text[i] == '\n') starts[line++] = i + 1
    return starts
}

data class TextEdit(val text: String, val cursor: Int)

/**
 * If the change from [old] to [new] was just pressing Enter, carries over the indentation of the
 * line above, one level deeper after an opening bracket. Null when nothing should be adjusted.
 */
fun autoIndent(old: String, new: String, cursor: Int): TextEdit? {
    if (new.length != old.length + 1 || cursor < 1 || new[cursor - 1] != '\n') return null
    val insertedAt = cursor - 1
    if (!old.regionMatches(0, new, 0, insertedAt) ||
        !old.regionMatches(insertedAt, new, cursor, old.length - insertedAt)
    ) {
        return null
    }
    val lineStart = old.lastIndexOf('\n', insertedAt - 1) + 1
    val before = old.substring(lineStart, insertedAt)
    val base = before.takeWhile { it == ' ' || it == '\t' }
    val opener = before.trimEnd().lastOrNull()
    val unit = if ('\t' in base) "\t" else INDENT
    val inner = if (opener == '{' || opener == '(' || opener == '[' || opener == ':') base + unit else base
    val closer = old.getOrNull(insertedAt)
    val splitsPair = (opener == '{' && closer == '}') || (opener == '(' && closer == ')') ||
        (opener == '[' && closer == ']')
    if (inner.isEmpty() && !splitsPair) return null
    val inserted = if (splitsPair) "$inner\n$base" else inner
    return TextEdit(
        text = new.substring(0, cursor) + inserted + new.substring(cursor),
        cursor = cursor + inner.length,
    )
}

fun findMatches(text: String, query: String, limit: Int = 5_000): List<Int> {
    if (query.isEmpty()) return emptyList()
    val out = mutableListOf<Int>()
    var at = text.indexOf(query, 0, ignoreCase = true)
    while (at >= 0 && out.size < limit) {
        out += at
        at = text.indexOf(query, at + query.length, ignoreCase = true)
    }
    return out
}

const val INDENT = "    "

data class SelectionEdit(val text: String, val start: Int, val end: Int)

/** Indents, or outdents, every line touched by the selection. */
fun shiftLines(text: String, start: Int, end: Int, outdent: Boolean): SelectionEdit {
    val from = if (start == 0) 0 else text.lastIndexOf('\n', start - 1) + 1
    // A selection ending right after a newline does not include the next line.
    val lastTouched = if (end > start && text[end - 1] == '\n') end - 1 else end
    val to = text.indexOf('\n', lastTouched).let { if (it < 0) text.length else it }
    var firstDelta = 0
    var totalDelta = 0
    val shifted = text.substring(from, to).split('\n').mapIndexed { index, line ->
        val delta = when {
            !outdent -> if (line.isEmpty()) 0 else INDENT.length
            line.startsWith('\t') -> -1
            else -> -line.takeWhile { it == ' ' }.length.coerceAtMost(INDENT.length)
        }
        if (index == 0) firstDelta = delta
        totalDelta += delta
        if (delta >= 0) " ".repeat(delta) + line else line.drop(-delta)
    }.joinToString("\n")
    val newStart = (start + firstDelta).coerceAtLeast(from)
    return SelectionEdit(
        text = text.replaceRange(from, to, shifted),
        start = newStart,
        end = (end + totalDelta).coerceAtLeast(newStart),
    )
}

data class ChatSegment(val text: String, val isCode: Boolean)

/** Splits a reply on ``` fences. An unclosed fence (still streaming) counts as code. */
fun splitCodeFences(text: String): List<ChatSegment> {
    val out = mutableListOf<ChatSegment>()
    val buffer = mutableListOf<String>()
    var inCode = false
    fun flush() {
        val body = buffer.joinToString("\n").let { if (inCode) it.trimEnd() else it.trim() }
        if (body.isNotEmpty()) out += ChatSegment(body, inCode)
        buffer.clear()
    }
    text.lineSequence().forEach { line ->
        if (line.trimStart().startsWith("```")) {
            flush()
            inCode = !inCode
        } else {
            buffer += line
        }
    }
    flush()
    return out
}

enum class SaveDecision { Write, AlreadySaved, Reload, Conflict }

/** What saving a buffer should do. [disk] is null when the file is missing or unreadable. */
fun saveDecision(disk: String?, buffer: String, lastPersisted: String, conflicted: Boolean): SaveDecision = when {
    disk == null -> SaveDecision.Write
    disk == buffer -> SaveDecision.AlreadySaved
    disk == lastPersisted || conflicted -> SaveDecision.Write
    buffer == lastPersisted -> SaveDecision.Reload
    else -> SaveDecision.Conflict
}
