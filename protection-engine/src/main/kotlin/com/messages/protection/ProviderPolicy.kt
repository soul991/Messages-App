package com.messages.protection

/** Positive clues only. See docs/handoff_engine_v3.md for primary sources and dates. */
internal object ProviderPolicy {
    // Intersection of the June 2020 CSV and SBI's own published examples.
    private val sbiHeaders = setOf("SBIINB", "SBIBNK", "SBYONO", "SBIUPI", "ATMSBI")
    fun bankHeader(sender: SenderInfo): Boolean =
        sender.rawAddress.uppercase() in sbiHeaders ||
            (SenderAnalyzer.isDltFormattedHeader(sender.rawAddress) &&
                SenderAnalyzer.extractEntity(sender.rawAddress) in sbiHeaders)

    private val banks = mapOf(
        "hdfc" to "hdfc.bank.in", "sbi" to "sbi.bank.in", "icici" to "icici.bank.in",
        "axis" to "axis.bank.in", "kotak" to "kotak.bank.in", "pnb" to "pnb.bank.in",
        "canara" to "canarabank.bank.in", "bob" to "bankofbaroda.bank.in",
        "union" to "unionbankofindia.bank.in",
    )
    val bankDomains = banks.values.toSet() + "airtelpayments.bank.in"
    private val providers = banks.mapValues { setOf(it.value) } + mapOf(
        "airtel" to setOf("airtel.in", "airtelpayments.bank.in", "airtelbank.com"),
        "paytm" to setOf("paytm.com"),
        "phonepe" to setOf("phonepe.com"),
        "hdfc" to setOf("hdfcbank.com", "hdfc.bank.in"),
    )
    private val providerName = Regex("""(?i)\b(airtel|paytm|phonepe|hdfc|sbi|icici|axis|kotak|pnb|canara|bob|union)(?:\s*bank)?\b""")
    private val linkToken = Regex("""(?<!\S)(?:https?://|www\.|\S+\.\w)\S*""")
    private val credit = Regex("""\b(wallet|credited|credit(?!\s+card)|deposited|cashback|refund|balance|reward[s]?)\b""")
    private val redeem = Regex("""\b(claim|redeem|withdraw|collect|activate|click to (?:get|receive|allow))\b""")

    fun owns(host: String, root: String) = host == root || host.endsWith(".$root")

    /** Never infer the provider from the link, a redirector or the SMS header. */
    fun suspectClaim(msg: NormalizedMessage): Boolean {
        if (msg.urls.isEmpty()) return false
        val prose = linkToken.replace(msg.original, " ").lowercase()
        if (!credit.containsMatchIn(prose) || !redeem.containsMatchIn(prose)) return false
        val provider = providerName.findAll(prose).map { it.groupValues[1] }.distinct().singleOrNull()
        val allowed = providers[provider] ?: return true
        return msg.urls.any { url ->
            val parts = LinkStructure.parse(url)
            parts == null || parts.hasUserInfo || (parts.port != null && parts.port != "443") ||
                url.startsWith("http://", true) || allowed.none { owns(parts.host, it) }
        }
    }
}
