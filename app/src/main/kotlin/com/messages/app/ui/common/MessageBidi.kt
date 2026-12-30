package com.messages.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.LayoutDirection

// Limit runs to one line. A leading sign, currency or mask belongs to the number.
private val numericRun = Regex(
    """(?:[+\-−][ \u00a0]?)?(?:(?:\p{Sc}|INR|USD|EUR|Rs\.?)[ \u00a0]?)?""" +
        """(?:[+\-−][ \u00a0]?)?(?:[xX*•●]{2,}[ \u00a0-]?)?\(?\p{Nd}(?:[\p{Nd}().,\u066b\u066c \u00a0\u202f\-]*\p{Nd})?""",
)

/** Display-only isolates. Selection, clipboard and smart actions keep original UTF-16 offsets. */
internal class MessageBidi private constructor(val text: String, private val positions: IntArray?) {
    fun displayOffset(raw: Int): Int = positions?.get(raw) ?: raw

    fun sourceOffset(display: Int): Int {
        val index = positions?.binarySearch(display) ?: return display
        return if (index >= 0) index else (-index - 1).coerceAtMost(positions.lastIndex)
    }

    fun annotate(source: AnnotatedString): AnnotatedString {
        if (positions == null) return source
        return buildAnnotatedString {
            append(this@MessageBidi.text)
            for (span in source.spanStyles) {
                if (span.start == span.end) continue
                addStyle(span.item, displayOffset(span.start), displayOffset(span.end - 1) + 1)
            }
            for (link in source.getLinkAnnotations(0, source.length)) {
                if (link.start == link.end) continue
                val start = displayOffset(link.start)
                val end = displayOffset(link.end - 1) + 1
                when (val item = link.item) {
                    is LinkAnnotation.Clickable -> addLink(item, start, end)
                    is LinkAnnotation.Url -> addLink(item, start, end)
                }
            }
        }
    }

    companion object {
        fun format(raw: String, rtl: Boolean): MessageBidi {
            if (!rtl && raw.none { it in '\u0590'..'\u08ff' }) return MessageBidi(raw, null)
            val matches = numericRun.findAll(raw).iterator()
            if (!matches.hasNext()) return MessageBidi(raw, null)
            val offsets = IntArray(raw.length + 1)
            val out = StringBuilder()
            var cursor = 0
            fun copyUntil(end: Int) {
                while (cursor < end) {
                    offsets[cursor] = out.length
                    out.append(raw[cursor++])
                }
            }
            for (match in matches) {
                copyUntil(match.range.first)
                out.append('\u2066')
                copyUntil(match.range.last + 1)
                out.append('\u2069')
            }
            copyUntil(raw.length)
            offsets[raw.length] = out.length
            return MessageBidi(out.toString(), offsets)
        }
    }
}

@Composable
internal fun displayMessageText(raw: String): String {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(raw, rtl) { MessageBidi.format(raw, rtl).text }
}
