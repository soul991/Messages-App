package com.messages.core.mms

/** Conservative route before any operation that could create a shared-provider row or thread. */
internal object MmsLockResolver {
    enum class Decision { LOCKED, NORMAL, UNKNOWN }

    fun resolve(address: String, lockedAddresses: List<String>, lockStateAvailable: Boolean): Decision {
        if (!lockStateAvailable) return Decision.UNKNOWN
        val incoming = tokens(address) ?: return Decision.UNKNOWN
        val candidates = lockedAddresses.map { tokens(it) ?: return Decision.UNKNOWN }
        if (candidates.any { incoming == it }) return Decision.LOCKED
        for (locked in candidates) {
            // A partially matching group, country-code difference, or sender
            // alias is not proof of a normal conversation.
            if (incoming.any { left -> locked.any { right -> couldMatch(left, right) } }) return Decision.UNKNOWN
            if (incoming.any { it.startsWith("A:") } && locked.any { it.startsWith("A:") }) return Decision.UNKNOWN
        }
        return Decision.NORMAL
    }

    fun exactMatch(left: String, right: String): Boolean {
        val a = tokens(left) ?: return false
        return a == tokens(right)
    }

    private fun tokens(address: String): Set<String>? {
        val raw = address.split(';').map(String::trim)
        if (raw.isEmpty() || raw.any(String::isBlank)) return null
        val result = mutableSetOf<String>()
        for (item in raw) {
            val token = if (item.any(Char::isLetter)) {
                val value = item.uppercase(java.util.Locale.ROOT)
                if (!value.matches(Regex("[A-Z0-9_-]{2,64}")) || value == "UNKNOWN") return null
                "A:$value"
            } else {
                if (item.any { !it.isDigit() && it !in "+-(). " }) return null
                val digits = item.filter(Char::isDigit)
                if (digits.length !in 3..18) return null
                "N:$digits"
            }
            if (!result.add(token)) return null
        }
        return result
    }

    private fun couldMatch(left: String, right: String): Boolean {
        if (left == right) return true
        if (!left.startsWith("N:") || !right.startsWith("N:")) return false
        val a = left.removePrefix("N:")
        val b = right.removePrefix("N:")
        return minOf(a.length, b.length) >= 7 && (a.endsWith(b) || b.endsWith(a) || a.takeLast(10) == b.takeLast(10))
    }
}
