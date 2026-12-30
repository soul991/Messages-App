package com.messages.protection

/**
 * §5.8 — Combination rules. Certain pattern combinations force a verdict
 * regardless of raw score; this is what makes the filter hard to break.
 */
object ComboRules {

    data class ComboResult(
        val id: String,
        val description: String,
        val category: Category,
        val dangerous: Boolean,
    )

    private val URGENCY = Regex(
        """(?i)\b(urgent|urgently|immediately|hurry|expir\w*|today|tonight|midnight|now|last (chance|day)|final(?: notice)?|within \d+ (hours?|min\w*)|asap|jaldi)\b"""
    )
    private val PRIZE_WORDS = Regex("""(?i)\b(won|winner|winning|lottery|prize|jackpot|lucky draw|inaam|jeet)\b""")
    private val ACCOUNT_THREAT = Regex("""(?i)\b(block\w*|suspend\w*|expir\w*|deactivat\w*|freez\w*|disabl\w*|band)\b""")
    private val PIN_ASK = Regex(
        """(?i)\b(enter|share|send|give|provide|reply with|batao|bhejo)\b.{0,25}\b(pin|otp|cvv|password|passcode|mpin|upi pin)\b|\b(pin|otp|cvv|password|mpin)\b.{0,25}\b(enter|share|send|give|provide|batao|bhejo)\b"""
    )
    // "wallet"/"withdraw" added 2026-07-24 from live fake-credit bait
    // ("available in wallet is waiting", "Withdraw before 9PM") — C4 still
    // needs a shortener/suspicious-TLD link on top, so genuine wallet or
    // ATM-withdrawal alerts (official or no links) can't trip it.
    private val SCAM_HOOK = Regex("""(?i)\b(kyc|refund|deposited|credited|prize|won|loan|job|earn|lottery|reward|wallet|withdraw\w*)\b""")
    private val MONEY_JOB_PRIZE_FAMILIES = setOf(
        Families.LOTTERY, Families.FAKE_PAYMENT, Families.LOAN, Families.JOB,
        Families.INVESTMENT, Families.ROMANCE,
    )

    private val FEE_REQUEST = Regex("""\b(?:pay|send|deposit)\b.{0,32}\b(?:fee|charge|tax)\b.{0,32}\b(?:claim|receive|release|unlock|collect)\b.{0,24}\b(?:prize|refund|reward|winnings?|loan|payment)\b""")
    private val MESSENGER = Regex("""\b(?:telegram|whats ?app)\b|टेलीग्राम|व्हाट्सएप|वॉट्सऐप""")
    private val ACCOUNT = Regex("""\b(account|a/c|card|kyc|upi|wallet|sim|number|net ?banking)\b""")
    private val REBATE = Regex("""\b(cashback|refund)\b""")
    private val PRIZE_ACTION = Regex("""\b(claim|send|pay|fee|jackpot|lottery|lucky draw|prize|withdraw|redeem)\b""")
    private val SECURITY_ADVICE = Regex("""\b(?:never|do not|don't|dont|not to|will not|won't|must not)\b.{0,25}?\b(?:share|give|provide|send|enter|disclose|install)\b""")
    private val DOORSTEP_DELIVERY_OTP = Regex(
        """\bshare\s+(?:the\s+|this\s+|your\s+)?(?:delivery\s+)?otp(?:\s+\d{4,8})?\s+(?:only\s+)?with\s+(?:the\s+)?(?:courier|delivery\s+(?:agent|partner|executive|person|boy|associate)|rider)(?:\s+at\s+(?:your\s+)?(?:doorstep|door))?"""
    )
    private val REMOTE_CHANNEL = Regex("""\b(?:on call|over (?:the )?phone|whatsapp|telegram|link|click|reply|sms|email|support|customer care)\b""")
    private val BLOCK_OPTION = Regex("""\b(?:to block|block (?:your )?card if|not you|if not (?:you|done|authori[sz]ed))\b""")
    private val DEVICE_ACCESS = Regex("""\b(?:install|download|open|allow|enable|grant)\b.{0,32}\b(?:any ?desk|team ?viewer|quick ?support|rustdesk|remote access|screen shar\w*)\b|\bshare (?:your )?screen\b""")
    private val REWARD = Regex("""\b(?:bonus|rewards?|usdt|crypto|earn|profit|withdraw\w*|bitcoin|btc|cash|tokens?|coins?|returns?|multibagger|intraday)\b|बिटकॉइन|क्रिप्टो|कमाएं|कमाएँ|कमाओ|मुनाफा|इनाम|बोनस|लाभ""")
    private val LOYALTY = Regex("""\brewards?\s+(?:program(?:me)?|club|membership)\b""")
    private val JOIN = Regex("""\b(?:join|sign up|register|subscribe)\b|जुड़ें|जुड़ें|जुड़ो|जॉइन""")
    private val URGENT_ACTION = Regex("""\b(?:pay|claim|transfer|send|verify|click|update|withdraw|deposit|collect|redeem)\b""")
    private val UPI_PAY_URI = Regex("""(?i)\bupi://(?:pay|collect)\b""")
    private val INBOUND_PAYOUT = Regex("""\b(?:refund|cashback|prize|won|reward|receive|credited|approved|bonus|lottery|reimbursement)\b""")
    private val COLLECT_APPROVE = Regex("""\b(?:approve|accept|confirm|enter)\b.{0,24}\bcollect\b""")
    private val DONATE_ACTION = Regex("""\b(?:donate|contribute|help\s+save|fundraiser)\b""")
    private val PERSONAL_UPI_HANDLE = Regex("""(?i)(?:\bupi\b.{0,30}[\w.\-]+@[a-z]{2,16}|[\w.\-]+@[a-z]{2,16}.{0,20}\bupi\b)""")
    private val URGENT_MEDICAL = Regex("""\b(?:urgent|urgently|today|immediately|surgery|hospital|emergency|critical|icu|blood|accident|life)\b""")

    fun rebate(text: String) = REBATE.containsMatchIn(text) && !PRIZE_ACTION.containsMatchIn(text)

    fun evaluate(
        msg: NormalizedMessage,
        sender: SenderInfo,
        patternMatches: List<PatternMatcher.Match>,
        linkSignals: List<LinkAnalyzer.LinkSignal>,
    ): List<ComboResult> {
        val results = mutableListOf<ComboResult>()
        val text = msg.normalizedText
        val families = patternMatches.map { it.pattern.family }.toSet()
        val hasLink = msg.urls.isNotEmpty()
        val hasAmount = msg.amounts.isNotEmpty()
        val registered = SenderAnalyzer.isRegisteredHeader(sender)
        val external = msg.urls.any { !LinkAnalyzer.official(it) }
        val suspicious = linkSignals.any { it.isPhishy }
        val instructions = SECURITY_ADVICE.replace(text, " ")
        val pinText = if (msg.urls.isEmpty() && msg.phoneNumbers.isEmpty() && !REMOTE_CHANNEL.containsMatchIn(text)) {
            DOORSTEP_DELIVERY_OTP.replace(instructions, " ")
        } else {
            instructions
        }

        // With a plausible header require a risky destination and an action, not just "today".
        if (hasAmount && hasLink && URGENCY.containsMatchIn(text) &&
            ((!registered && !sender.isContact && !ProviderPolicy.bankHeader(sender)) ||
                ((external || suspicious) && URGENT_ACTION.containsMatchIn(text)))) {
            results += ComboResult("C1", "Urgent payment or action with an amount and a link", Category.SPAM, dangerous = true)
        }
        // C2: won/prize/lottery + amount (link not even needed)
        if (PRIZE_WORDS.containsMatchIn(text) && hasAmount && !rebate(text)) {
            results += ComboResult("C2", "Prize/lottery claim with a money amount", Category.SPAM, dangerous = true)
        }
        // C3: a threat is different from a genuine option to block a card.
        if (ACCOUNT_THREAT.containsMatchIn(text) &&
            ACCOUNT.containsMatchIn(text) &&
            (external || suspicious || msg.phoneNumbers.isNotEmpty()) &&
            (!sender.isContact || suspicious || URGENT_ACTION.containsMatchIn(text)) &&
            (!BLOCK_OPTION.containsMatchIn(text) || external || suspicious)
        ) {
            results += ComboResult("C3", "Account threat with a link or callback", Category.SPAM, dangerous = true)
        }
        // C4: shortener or suspicious-TLD link + KYC/refund/deposited/prize/loan/job hook
        if (linkSignals.any { it.isShortener || it.isSuspiciousTld } && SCAM_HOOK.containsMatchIn(text)) {
            results += ComboResult("C4", "Suspicious link + scam hook word (KYC/refund/prize/loan/job)", Category.SPAM, dangerous = true)
        }
        // C5: 10-digit personal number sender + promo match + link
        if (sender.type == SenderType.PERSONAL_NUMBER && Families.PROMO in families && hasLink) {
            results += ComboResult("C5", "Promotional content with link from a personal mobile number", Category.SPAM, dangerous = false)
        }
        // C6: brand name in text + non-official domain link
        if (linkSignals.any { it.isBrandImpersonation }) {
            results += ComboResult("C6", "Brand impersonation link", Category.SPAM, dangerous = true)
        }
        // C7: enter/share PIN|OTP|CVV|password + anything (excluding doorstep courier OTP with no link/phone)
        if (PIN_ASK.containsMatchIn(pinText)) {
            results += ComboResult("C7", "Asks you to share a PIN/OTP/CVV/password — always fraud", Category.SPAM, dangerous = true)
        }
        // C8: international sender + money/job/prize family
        if (sender.type == SenderType.INTERNATIONAL_NUMBER &&
            (families.any { it in MONEY_JOB_PRIZE_FAMILIES } || (hasAmount && SCAM_HOOK.containsMatchIn(text)))
        ) {
            results += ComboResult("C8", "International number pushing money/job/prize content", Category.SPAM, dangerous = true)
        }
        // C9: APK link + anything
        if (linkSignals.any { it.isApk }) {
            results += ComboResult("C9", "Direct APK download link — malware distribution", Category.SPAM, dangerous = true)
        }
        // C10: ≥3 distinct promo matches, no protected match → Promotions minimum
        val promoCount = patternMatches.count { it.pattern.family == Families.PROMO }
        if (promoCount >= 3 && families.none { it in Families.PROTECTED }) {
            results += ComboResult("C10", "Multiple promotional patterns", Category.PROMOTIONS, dangerous = false)
        }
        if (ProviderPolicy.suspectClaim(msg)) {
            results += ComboResult("C11", "Credit claim link does not match a named provider", Category.SPAM, true)
        }
        // A loyalty program is not a payout. Independent cash/token offers still count.
        if (REWARD.containsMatchIn(LOYALTY.replace(text, " ")) &&
            (JOIN.containsMatchIn(text) || linkSignals.any { it.id == "link-messenger-redirect" } ||
                (MESSENGER.containsMatchIn(text) && msg.phoneNumbers.isNotEmpty() && URGENT_ACTION.containsMatchIn(text)))) {
            val reason = if (ProviderPolicy.bankHeader(sender) || sender.type == SenderType.REGISTERED_GOVERNMENT)
                "Joining for a reward is unrelated to a bank or government alert"
            else "Reward or money lure to join or contact a messenger account"
            results += ComboResult("C12", reason, Category.SPAM, true)
        }
        if (DEVICE_ACCESS.containsMatchIn(instructions)) {
            results += ComboResult("C13", "Requests screen sharing or remote access", Category.SPAM, true)
        }
        if (FEE_REQUEST.containsMatchIn(instructions)) {
            results += ComboResult("C14", "Requests an advance fee to release money or a prize", Category.SPAM, true)
        }
        // C15: upi://pay or collect link pretending to issue a refund, cashback, prize or reward
        // Check normalizedText too so zero-width chars or homoglyphs inside the scheme cannot bypass C15.
        if ((UPI_PAY_URI.containsMatchIn(msg.original) || UPI_PAY_URI.containsMatchIn(text)) &&
            (INBOUND_PAYOUT.containsMatchIn(text) || COLLECT_APPROVE.containsMatchIn(text))
        ) {
            results += ComboResult("C15", "UPI payment/collect link claiming to send you money or a refund", Category.SPAM, true)
        }
        // C16: urgent charity/medical appeal asking unknown recipient to donate to a personal UPI handle
        if (!sender.isContact && !registered && !ProviderPolicy.bankHeader(sender) &&
            DONATE_ACTION.containsMatchIn(text) && URGENT_MEDICAL.containsMatchIn(text) &&
            PERSONAL_UPI_HANDLE.containsMatchIn(msg.original)
        ) {
            results += ComboResult("C16", "Urgent charity appeal routed to a personal UPI handle", Category.SPAM, true)
        }
        return results
    }
}
