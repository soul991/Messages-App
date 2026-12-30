package com.messages.core.mms

/** Conservative participants for routing before any system-provider access. */
internal object IncomingMmsParticipants {
    data class Known(val sender: String, val threadAddress: String)

    /** A null own-number list retains all recipients for conservative lock matching. */
    fun resolve(from: String?, fallbackFrom: String?, recipients: List<String>, ownNumbers: List<String>?): Known? {
        val sender = (from?.takeIf { it.isNotBlank() } ?: fallbackFrom)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (!validAddress(sender)) return null
        val own = ownNumbers.orEmpty().map { number(it) ?: return null }
        val others = mutableListOf<String>()
        for (raw in recipients) {
            val recipient = raw.trim()
            if (!validAddress(recipient)) return null
            val digits = number(recipient)
            if (digits != null && own.any { it == digits }) continue
            // A country-code or truncated-number match is not proof that the
            // recipient is our own SIM rather than a group participant.
            if (digits != null && own.any { couldBeSameNumber(it, digits) }) return null
            if (sameAddress(recipient, sender)) continue
            if (others.any { sameAddress(it, recipient) }) continue
            others += recipient
        }
        return Known(sender, (listOf(sender) + others).joinToString(";"))
    }

    private fun validAddress(address: String) =
        ';' !in address && MmsLockResolver.resolve(address, emptyList(), true) == MmsLockResolver.Decision.NORMAL

    private fun number(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.any { !it.isDigit() && it !in "+-(). " }) return null
        return trimmed.filter(Char::isDigit).takeIf { it.length in 3..18 }
    }

    private fun sameAddress(a: String, b: String): Boolean {
        val left = number(a)
        val right = number(b)
        return if (left != null && right != null) left == right else a.equals(b, ignoreCase = true)
    }

    private fun couldBeSameNumber(a: String, b: String): Boolean =
        a != b && minOf(a.length, b.length) >= 7 &&
            (a.endsWith(b) || b.endsWith(a) || a.takeLast(10) == b.takeLast(10))
}
