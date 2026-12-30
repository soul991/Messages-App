package com.messages.app.ui.common

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageBidiTest {
    @Test fun isolatesWholeTokensAndPreservesOriginalOffsets() {
        for (token in listOf("+91 555-0100", "-₹1,234.56", "+$42.75", "****1234", "XX-7788", "••٩٨٧٦", "−٢٣٫٥٠")) {
            val raw = "رصيد $token الآن"
            val formatted = MessageBidi.format(raw, rtl = false)
            assertEquals("رصيد \u2066$token\u2069 الآن", formatted.text)
            for (index in 0..raw.length) {
                assertEquals(index, formatted.sourceOffset(formatted.displayOffset(index)))
            }
        }
    }

    @Test fun plainLatinTextStaysIntactUnlessLayoutIsRtl() {
        val raw = "Call +12345"
        assertEquals(raw, MessageBidi.format(raw, false).text)
        assertEquals("Call \u2066+12345\u2069", MessageBidi.format(raw, true).text)
    }

    @Test fun highlightsAndClickableRangesStayAlignedAfterOtherNumbers() {
        val raw = "حساب **321\n +1234567"
        val start = raw.indexOf('+')
        val formatted = MessageBidi.format(raw, true)
        val annotated = formatted.annotate(buildAnnotatedString {
            append(raw)
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, raw.length)
            addLink(LinkAnnotation.Clickable("phone") {}, start, raw.length)
        })
        val link = annotated.getLinkAnnotations(0, annotated.length).single()
        assertEquals("+1234567", annotated.text.substring(link.start, link.end))
        assertEquals(link.start, annotated.spanStyles.single().start)
        assertEquals(link.end, annotated.spanStyles.single().end)
    }
}
