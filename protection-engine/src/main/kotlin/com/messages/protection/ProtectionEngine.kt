package com.messages.protection

/**
 * The deterministic protection pipeline (§3). First decisive stage wins.
 *
 * Pure Kotlin, no Android dependencies — fully unit-testable on the JVM.
 */
class ProtectionEngine(
    private var matcher: PatternMatcher,
    private var sensitivity: Sensitivity = Sensitivity.DEFAULT,
) {

    /** Tunable thresholds behind the Sensitivity slider (§3 Stage 5). */
    data class Sensitivity(
        val dangerousAt: Int = 15,
        val spamAt: Int = 10,
        val reviewAt: Int = 5,
    ) {
        companion object {
            val DEFAULT = Sensitivity()
            val RELAXED = Sensitivity(dangerousAt = 18, spamAt = 13, reviewAt = 7)
            val STRICT = Sensitivity(dangerousAt = 12, spamAt = 8, reviewAt = 4)
        }
    }

    /** Stage 1 user rules, evaluated in user-defined order. */
    data class UserRule(
        val id: Long,
        /** Regex applied to sender OR normalized text depending on [target]. */
        val pattern: String,
        val target: Target,
        val category: Category,
    ) {
        enum class Target { SENDER, TEXT }
        val compiled: Regex by lazy { Regex(pattern, RegexOption.IGNORE_CASE) }
    }

    data class Input(
        val body: String,
        val sender: SenderInfo,
        val allowListed: Boolean = false,
        val blockListed: Boolean = false,
        val userRules: List<UserRule> = emptyList(),
    )

    /** Hot-reload on pattern-pack import. */
    fun updateLibrary(newMatcher: PatternMatcher) {
        matcher = newMatcher
    }

    /** Hot-apply the Sensitivity slider (§3 Stage 5). */
    fun updateSensitivity(newSensitivity: Sensitivity) {
        sensitivity = newSensitivity
    }

    val libraryVersion: Int get() = matcher.library.version
    val patternCount: Int get() = matcher.library.patterns.size

    /** Pattern id → family, for stats grouping (protection dashboard §8.2). */
    val familiesByPatternId: Map<String, String>
        get() = matcher.library.patterns.associate { it.id to it.family }

    fun classify(input: Input): Verdict {
        // Stage 0 — normalization (always)
        val msg = Normalizer.normalize(input.body)
        val sender = input.sender

        // Stage 1 — user rules (absolute, top priority)
        if (input.allowListed) {
            return Verdict(Category.INBOX, explanations = listOf("Sender is on your allow list"), notify = true)
        }
        if (input.blockListed) {
            return Verdict(Category.BLOCKED, explanations = listOf("Sender is on your block list"), notify = false)
        }
        for (rule in input.userRules) {
            val target = if (rule.target == UserRule.Target.SENDER) sender.rawAddress else msg.normalizedText
            // R-21: budgeted match — a user rule is untrusted input too.
            val compiled = try {
                rule.compiled
            } catch (_: IllegalArgumentException) {
                continue // One malformed restored expression must not disable the remaining rules.
            }
            if (compiled.containsMatchWithin(target)) {
                return Verdict(
                    rule.category,
                    explanations = listOf("Matched your custom rule"),
                    notify = rule.category == Category.INBOX || rule.category == Category.TRANSACTIONS,
                )
            }
        }

        // Rule 4: Carrier spam warnings (e.g. "[SPAM]" or "[FRAUD]" prepended by carrier) -> directly to Spam
        val isCarrierSpam = CARRIER_SPAM_REGEX.containsMatchIn(input.body) ||
            CARRIER_SPAM_REGEX.containsMatchIn(msg.normalizedText)
        val patternMatches = matcher.matchAll(msg)
        // A "never share" footer alone is not an issued code.
        val otp = patternMatches.filter { it.pattern.family == Families.PROTECTED_OTP && !it.pattern.id.endsWith("-noshare") }
        if (isCarrierSpam && otp.isEmpty()) {
            return Verdict(
                Category.SPAM,
                dangerous = true,
                score = 15,
                matchedPatternIds = listOf("carrier-spam-warning"),
                explanations = listOf("Carrier marked as spam/fraud"),
                notify = false,
            )
        }

        val linkSignals = LinkAnalyzer.analyze(msg)
        val combos = ComboRules.evaluate(msg, sender, patternMatches, linkSignals)
        val fraudCombos = combos.filter { it.dangerous }

        if (otp.isNotEmpty()) {
            val warning = isCarrierSpam || fraudCombos.isNotEmpty() || linkSignals.any { it.isPhishy }
            return Verdict(Category.INBOX, protectedLabel = ProtectedLabel.OTP, fraudWarningBanner = warning,
                matchedPatternIds = otp.map { it.pattern.id } + linkSignals.map { it.id } +
                    if (isCarrierSpam) listOf("carrier-spam-warning") else emptyList(),
                matchedComboIds = fraudCombos.map { it.id },
                explanations = otp.map { it.pattern.description } + fraudCombos.map { it.description } +
                    linkSignals.map { it.description } + if (isCarrierSpam) listOf("Carrier marked as spam/fraud") else emptyList())
        }

        // Rule 2: Any message from a saved contact or with user reply history MUST stay in Personal
        // unless a critical fraud combo (e.g. compromised account sending UPI drain) matches
        if ((sender.isContact || sender.hasUserReplyHistory) && fraudCombos.isEmpty()) {
            val expl = if (sender.isContact) "From a saved contact" else "From a conversation with your reply history"
            return Verdict(Category.INBOX, explanations = listOf(expl), notify = true)
        }

        // Stage 2 — Non-code alerts require sender context and no fraud evidence.
        // §5.7: OTP protection is absolute; bank/delivery/bill/travel protection
        // applies from registered headers or contacts — a random number saying
        // "your parcel shipped, pay fee" must not ride the protected lane.
        // Protected patterns are checked before unknown spam heuristics so legitimate
        // bank alerts and OTPs mentioning crypto exchanges or trading platforms remain strictly protected.
        val registeredOrContact = SenderAnalyzer.isRegisteredHeader(sender) ||
            sender.isContact || sender.type == SenderType.SHORT_CODE || ProviderPolicy.bankHeader(sender)
        val protectedMatches = patternMatches.filter {
            it.pattern.family != Families.PROTECTED_OTP &&
                it.pattern.family in Families.PROTECTED && registeredOrContact
        }
        val protectedOverridden = protectedMatches.isNotEmpty() && fraudCombos.isNotEmpty()
        val phishy = linkSignals.any { it.isPhishy }
        val text = msg.normalizedText
        if (fraudCombos.isEmpty()) {
            if (protectedMatches.isNotEmpty() && !phishy) {
                return protectedVerdict(protectedMatches)
            }
            if (registeredOrContact && ComboRules.rebate(text) && WON_REBATE.containsMatchIn(text) && !phishy) {
                return Verdict(Category.INBOX, explanations = listOf("Cashback or refund without a prize request"))
            }
            if (registeredOrContact && !phishy && msg.amounts.isNotEmpty() && isCompletedBankAlert(text)) {
                return Verdict(
                    Category.TRANSACTIONS,
                    protectedLabel = ProtectedLabel.BANK,
                    matchedPatternIds = patternMatches.map { it.pattern.id },
                    explanations = listOf("Banking or card transaction alert from a recognized sender"),
                )
            }
            // Marketing terms can exceed the Spam score on their own. A percentage
            // discount is not a lottery payout, even if advertised as "win up to".
            val discount = DISCOUNT.containsMatchIn(text)
            val ad = EXPLICIT_OFFER_SIGNAL_REGEX.containsMatchIn(text) || discount ||
                combos.any { it.id == "C10" }
            val scamPattern = patternMatches.any {
                it.pattern.family in Families.SCAM &&
                    !(discount && it.pattern.id == "lottery-win-upto" && msg.amounts.isEmpty() &&
                        msg.phoneNumbers.isEmpty() && msg.urls.isEmpty())
            }
            if (registeredOrContact && !phishy && ad && !scamPattern &&
                !TRANSACTIONAL_GUARD_REGEX.containsMatchIn(text)) {
                return Verdict(Category.PROMOTIONS, explanations = listOf("Commercial offer without a transaction"),
                    matchedPatternIds = patternMatches.map { it.pattern.id })
            }
        }

        val isUnknownSender = !sender.isContact && !sender.hasUserReplyHistory

        // Rule 5: Crypto/NFT/trading solicitations/lottery keywords from unknown senders must route to Spam
        val crypto = CRYPTO_NFT_TRADING_REGEX.containsMatchIn(text)
        val isCryptoOrNftOrTrading = crypto && (SOLICITATION.containsMatchIn(text) || phishy)
        val walletClaimLure = isCryptoOrNftOrTrading && WALLET_CONNECT_CLAIM.containsMatchIn(text) &&
            msg.urls.isNotEmpty() && msg.urls.none { LinkAnalyzer.official(it) }
        val isLottery = LOTTERY_REGEX.containsMatchIn(text) && !ComboRules.rebate(text)
        if (isUnknownSender && fraudCombos.isEmpty() && (isCryptoOrNftOrTrading || isLottery)) {
            val reason = if (isCryptoOrNftOrTrading) "Crypto/NFT/Trading solicitation from unknown sender" else "Lottery/prize solicitation from unknown sender"
            val isDangerous = isLottery || phishy || linkSignals.any { it.isShortener } || walletClaimLure
            val allPatternIds = (patternMatches.map { it.pattern.id } + linkSignals.map { it.id } +
                listOf(if (isCryptoOrNftOrTrading) "crypto-nft-trading-unknown" else "lottery-unknown")).distinct()
            val allExplanations = patternMatches.map { it.pattern.description } + linkSignals.map { it.description } + reason
            return Verdict(
                Category.SPAM,
                dangerous = isDangerous,
                score = 15,
                matchedPatternIds = allPatternIds,
                explanations = allExplanations,
                notify = false,
            )
        }

        // Rule 3: Messages with urgency + links/phone numbers from unknown 10-digit numbers must route to Review or Spam, not Personal
        val isUnknown10Digit = isUnknownSender &&
            (sender.type == SenderType.PERSONAL_NUMBER || sender.type == SenderType.INTERNATIONAL_NUMBER ||
             sender.rawAddress.filter { it.isDigit() }.length >= 10)
        val hasUrgency = URGENCY_REGEX.containsMatchIn(msg.normalizedText)
        val hasLink = msg.urls.isNotEmpty() || linkSignals.isNotEmpty()
        val hasPhoneAction = PHONE_ACTION_REGEX.containsMatchIn(msg.normalizedText)

        if (isUnknown10Digit && hasUrgency && (hasLink || hasPhoneAction)) {
            val isSeverePhishing = linkSignals.any { it.isShortener || it.isPhishy } ||
                fraudCombos.isNotEmpty() ||
                patternMatches.any { it.pattern.family in Families.SCAM }
            if (fraudCombos.isEmpty() || isSeverePhishing) {
                val allPatternIds = (patternMatches.map { it.pattern.id } + linkSignals.map { it.id } +
                    listOf(if (isSeverePhishing) "urgent-link-numeric-spam" else "urgent-link-numeric-review")).distinct()
                val allExplanations = patternMatches.map { it.pattern.description } + linkSignals.map { it.description } +
                    fraudCombos.map { it.description } + if (isSeverePhishing) {
                    "Urgent request with suspicious link from unknown 10-digit number"
                } else {
                    "Urgent request with link/phone from unknown 10-digit number"
                }
                return if (isSeverePhishing) {
                    Verdict(
                        Category.SPAM,
                        dangerous = true,
                        score = 15,
                        matchedPatternIds = allPatternIds,
                        matchedComboIds = fraudCombos.map { it.id },
                        explanations = allExplanations,
                        notify = false,
                    )
                } else {
                    Verdict(
                        Category.REVIEW,
                        score = 8,
                        matchedPatternIds = allPatternIds,
                        explanations = allExplanations,
                        notify = false,
                    )
                }
            }
        }

        // Rule 1 check: Transactional patterns from verified sender formats MUST file under Personal, NEVER under Promo
        val hasTransactionalPattern = patternMatches.any {
            it.pattern.family == Families.PROTECTED_OTP || it.pattern.family == Families.PROTECTED_BANK
        } || (registeredOrContact && TRANSACTIONAL_KEYWORDS_REGEX.containsMatchIn(msg.normalizedText))

        // Stage 4 — pattern scoring with sender-context multipliers
        var score = 0.0
        val explanations = mutableListOf<String>()
        val matchedIds = mutableListOf<String>()
        var firstContactApplied = false
        for (m in patternMatches) {
            val w = m.pattern.weight * SenderAnalyzer.spamMultiplier(sender, m.pattern.family)
            score += w
            matchedIds += m.pattern.id
            explanations += m.pattern.description
            if (SenderAnalyzer.firstContactMultiplier(sender, m.pattern.family) > 1.0) {
                firstContactApplied = true
            }
        }
        // Phase 4 item 21 (rec B3): surface the first-contact bump once, plainly.
        if (firstContactApplied) {
            matchedIds += "first-contact"
            explanations += "First message from this sender"
        }
        if (protectedOverridden) {
            matchedIds += "protected-lane-override"
            explanations += "Worded like a transaction alert, but scam signals outweigh it"
        }
        for (s in linkSignals) {
            score += s.weight
            matchedIds += s.id
            explanations += s.description
        }
        // Registered promotional header → Promotions by default (India mandates -P marking)
        if (sender.type == SenderType.REGISTERED_PROMOTIONAL) {
            score += 5.0
            matchedIds += "sender-dlt-p"
            explanations += "Sender uses a registered promotional (-P) header"
        } else if (sender.type == SenderType.COMMERCIAL_PROMOTIONAL) {
            score += 2.0
            matchedIds += "sender-commercial"
            explanations += "Sender is an identified commercial entity"
        }
        // "dear customer" from a numeric sender + threat/link (§5.4 last row)
        if (DEAR_CUSTOMER_REGEX.containsMatchIn(msg.normalizedText) &&
            (sender.type == SenderType.PERSONAL_NUMBER || sender.type == SenderType.INTERNATIONAL_NUMBER) &&
            (msg.urls.isNotEmpty() || DEAR_CUSTOMER_THREAT_REGEX.containsMatchIn(msg.normalizedText))
        ) {
            score += 4.0
            matchedIds += "dear-customer-numeric"
            explanations += "\"Dear customer\" from a personal number — banks use registered headers"
        }

        val comboIds = combos.map { it.id }
        combos.forEach { explanations += it.description }
        val finalScore = score.toInt()

        // Stage 5 — verdict thresholds
        // Fraud combo triggered OR score ≥ dangerous threshold
        if (fraudCombos.isNotEmpty() || finalScore >= sensitivity.dangerousAt) {
            return Verdict(
                Category.SPAM, dangerous = true, score = finalScore,
                matchedPatternIds = matchedIds, matchedComboIds = comboIds,
                explanations = explanations, notify = false,
            )
        }

        if ((crypto && isUnknownSender) || linkSignals.any { it.id == "link-userinfo" } ||
            (patternMatches.any { it.pattern.family == Families.PROTECTED_BANK } && (!registeredOrContact || phishy))) {
            return Verdict(Category.REVIEW, score = finalScore, matchedPatternIds = matchedIds,
                matchedComboIds = comboIds, fraudWarningBanner = phishy,
                explanations = explanations + "Sender or link does not establish a genuine alert")
        }

        // Promotional routing: messages matching promo patterns from commercial DLT senders route to PROMOTIONS
        // Guard 1: Must be a DLT-formatted header (XX-NAME) or known suffix; plain alphanumeric names (e.g. "AIRTEL")
        // do not take this direct lane.
        // Guard 2: Shortener/phishy links disqualify from direct promo lane.
        // Guard 3: Rule 1 — Transactional patterns from verified senders MUST file under Personal, NEVER under Promo.
        val promoPatternIds = setOf("promo-offer-words", "promo-discount", "promo-sale", "promo-generic-offer")
        val matchesPromoPattern = patternMatches.any { it.pattern.id in promoPatternIds || it.pattern.family == Families.PROMO } ||
            PROMO_KEYWORDS_REGEX.containsMatchIn(msg.normalizedText)
        val isDltCommercial = SenderAnalyzer.isDltCommercialHeader(sender)
        val hasShortenerOrPhishyLink = linkSignals.any { it.isShortener || it.isPhishy }

        if (hasTransactionalPattern && registeredOrContact && !hasShortenerOrPhishyLink) {
            return Verdict(
                Category.INBOX, score = finalScore, matchedPatternIds = matchedIds,
                matchedComboIds = comboIds, explanations = explanations + "Transactional message from a recognized sender format — filed under Personal", notify = true,
            )
        }

        val isTransactionalBody = TRANSACTIONAL_GUARD_REGEX.containsMatchIn(msg.normalizedText)
        val hasExplicitOffer = EXPLICIT_OFFER_SIGNAL_REGEX.containsMatchIn(msg.normalizedText)

        if (matchesPromoPattern && isDltCommercial && !hasShortenerOrPhishyLink) {
            // If the body reads like a transactional notification (recharge success, order
            // delivered, trip receipt…), it must stay in INBOX and notify — unless it also
            // carries an explicit offer/discount/coupon, in which case it is still a promo.
            if (isTransactionalBody && !hasExplicitOffer) {
                return Verdict(
                    Category.INBOX, score = finalScore, matchedPatternIds = matchedIds,
                    matchedComboIds = comboIds, explanations = explanations + "Transactional message from commercial sender — not a promotion", notify = true,
                )
            }
            return Verdict(
                Category.PROMOTIONS, score = finalScore, matchedPatternIds = matchedIds,
                matchedComboIds = comboIds, explanations = explanations, notify = false,
            )
        }

        // Non-dangerous combos can still force a category (C5 → Spam, C10 → Promotions)
        combos.firstOrNull { it.category == Category.SPAM }?.let {
            return Verdict(
                Category.SPAM, score = finalScore, matchedPatternIds = matchedIds,
                matchedComboIds = comboIds, explanations = explanations, notify = false,
            )
        }
        if (finalScore >= sensitivity.spamAt) {
            return Verdict(
                Category.SPAM, score = finalScore, matchedPatternIds = matchedIds,
                matchedComboIds = comboIds, explanations = explanations, notify = false,
            )
        }

        val hasPromo = matchesPromoPattern ||
            combos.any { it.id == "C10" } || sender.type == SenderType.REGISTERED_PROMOTIONAL ||
            sender.type == SenderType.COMMERCIAL_PROMOTIONAL
        if (finalScore >= sensitivity.reviewAt) {
            return if (hasPromo && !hasShortenerOrPhishyLink) {
                Verdict(
                    Category.PROMOTIONS, score = finalScore, matchedPatternIds = matchedIds,
                    matchedComboIds = comboIds, explanations = explanations, notify = false,
                )
            } else {
                Verdict(
                    Category.REVIEW, score = finalScore, matchedPatternIds = matchedIds,
                    matchedComboIds = comboIds, explanations = explanations, notify = false,
                )
            }
        }
        // C10 fires even when the raw score stays under the review threshold
        if (combos.any { it.id == "C10" } && !hasShortenerOrPhishyLink) {
            return Verdict(
                Category.PROMOTIONS, score = finalScore, matchedPatternIds = matchedIds,
                matchedComboIds = comboIds, explanations = explanations, notify = false,
            )
        }

        // Transactional patterns → Transactions folder
        val transactional = patternMatches.filter { it.pattern.family == Families.PROTECTED_BANK }
        if (transactional.isNotEmpty()) {
            return Verdict(
                Category.TRANSACTIONS, protectedLabel = ProtectedLabel.BANK, score = finalScore,
                matchedPatternIds = matchedIds, explanations = explanations, notify = true,
            )
        }

        return Verdict(
            Category.INBOX, score = finalScore, matchedPatternIds = matchedIds,
            matchedComboIds = comboIds, explanations = explanations, notify = true,
        )
    }

    private fun protectedVerdict(protectedMatches: List<PatternMatcher.Match>): Verdict {
        val label = when (protectedMatches.first().pattern.family) {
            Families.PROTECTED_OTP -> ProtectedLabel.OTP
            Families.PROTECTED_BANK -> ProtectedLabel.BANK
            Families.PROTECTED_DELIVERY -> ProtectedLabel.DELIVERY
            Families.PROTECTED_TRAVEL -> ProtectedLabel.TRAVEL
            Families.PROTECTED_GOV -> ProtectedLabel.GOVERNMENT
            Families.PROTECTED_BILL -> ProtectedLabel.BILL
            else -> ProtectedLabel.NONE
        }
        val category = when (label) {
            ProtectedLabel.BANK, ProtectedLabel.BILL -> Category.TRANSACTIONS
            else -> Category.INBOX
        }
        return Verdict(category, protectedLabel = label, matchedPatternIds = protectedMatches.map { it.pattern.id },
            explanations = protectedMatches.map { it.pattern.description })
    }
    private fun isCompletedBankAlert(text: String): Boolean =
        !PROMO_DISQUALIFIER_REGEX.containsMatchIn(text) &&
            (COMPLETED_REBATE_CREDIT_REGEX.containsMatchIn(text) || BANK_TRANSFER_OR_MANDATE_REGEX.containsMatchIn(text))

    companion object {
        private val CARRIER_SPAM_REGEX = Regex("""(?i)^\s*(\[(?:SPAM|POSSIBLE\s+SPAM|SUSPECTED\s+SPAM|FRAUD)\]|\((?:SPAM|FRAUD)\)|SPAM:\s*)""")
        private val DISCOUNT = Regex("""\b\d+%\s*off\b""")
        private val WON_REBATE = Regex("""\bwon\b""")
        private val PROMO_DISQUALIFIER_REGEX = Regex("""\b(\d+%\s*off|coupon|promo\s*code|voucher|limited\s+time|sale|use\s+code|flat\s+\d+)\b""")
        private val COMPLETED_REBATE_CREDIT_REGEX = Regex(
            """\b(?:cashback|refund)\b.{0,40}\b(?:posted|credited|processed|initiated|deposited)\b.{0,30}\b(?:to|into|in)\b.{0,24}\b(?:card|a/c|acct|account|wallet|upi|bank)\b"""
        )
        private val BANK_TRANSFER_OR_MANDATE_REGEX = Regex(
            """\b(?:debited|credited|withdrawn|spent|deducted)\b.{0,24}\b(?:via|by|through)\s+(?:neft|rtgs|imps|upi|nach|ach|ecs|atm|pos)\b|\bmandate\s+(?:renewed|created|executed|debited|auto-?debited)\b"""
        )
        private val SOLICITATION = Regex(
            """\b(join|invest\w*|trad(?:e|es|ed|ing)|profit|earn\w*|buy|bought|offer|free|airdrop|staking|multibagger|tips?|calls?|claim|bonus|rewards?|withdraw|guaranteed)\b|कमाएं|कमाएँ|कमाओ|जुड़ें|जुड़ें|टेलीग्राम"""
        )
        private val WALLET_CONNECT_CLAIM = Regex(
            """\b(?:connect\s+(?:your\s+)?wallet|claim\b.{0,24}\b(?:airdrop|staking|tokens?|eth|sol|btc|usdt)|(?:airdrop|staking(?:\s+rewards?)?).{0,24}\b(?:unlocked|claim|connect))\b"""
        )
        private val CRYPTO_NFT_TRADING_REGEX = Regex(
            """(?i)\b(crypto|bitcoin|btc|eth|ethereum|usdt|binance|airdrop|nft|web3|solana|coinbase|trust\s*wallet|metamask|trading\s*platform|trading\s*bot|trading\s*signals?|stock\s*tips?|share\s*market\s*(?:tips?|calls?)|intraday\s*(?:tips?|calls?)|multibagger|sure\s*shot\s*(?:calls?|profit)|bought\s+[a-z0-9]+\s+(?:nft|trading|platform)|forex\s*trading|binary\s*options?)\b|बिटकॉइन|क्रिप्टो"""
        )
        private val LOTTERY_REGEX = Regex(
            """(?i)\b(lottery|lucky\s*draw|bumper\s*prize|cash\s*prize|kbc\s*(?:lottery|prize|winner)|won\s+(?:Rs\.?|INR|₹|\$)\s*[\d,]+|congratulations.*won.*(?:prize|cash|car|draw))\b"""
        )
        private val URGENCY_REGEX = Regex(
            """(?i)\b(urgent|urgently|immediately|action\s*required|account\s*(?:blocked|suspended|deactivated|restricted)|verify\s*(?:now|immediately|kyc|pan)|update\s*(?:kyc|pan|aadhaar)|within\s*\d+\s*(?:hours?|mins?|days?)|today\s*only|last\s*chance|final\s*notice|threat|expire[ds]?|suspended|terminate[d]?)\b"""
        )
        private val PHONE_ACTION_REGEX = Regex("""(?i)\b(?:call|contact|reach|helpline|whatsapp)[:\s]*(\+?\d[\d\s-]{7,}\d)""")
        private val TRANSACTIONAL_KEYWORDS_REGEX = Regex(
            """(?i)\b(debited|credited|otp\b|one[\s-]*time\s*password|verification\s*code|ac\s*bal|account\s*balance|avail(?:able)?\s*bal(?:ance)?|bal:\s*(?:inr|rs\.?|₹)|order\s+placed|(?:order|booking|ticket|txn|transaction)\s*(?:of|for|id|#)?\s*(?:inr|rs\.?|₹|\d+)|\b(?:a/c|account)\b.*?\b(?:debited|credited|balance)\b|\b(?:debited|credited)\b.*?\b(?:inr|rs\.?|₹)\b|\b(?:inr|rs\.?|₹)\b[\d,]+.*?\b(?:debited|credited)\b)\b"""
        )
        private val DEAR_CUSTOMER_REGEX = Regex("""(?i)dear (customer|user|consumer)""")
        private val DEAR_CUSTOMER_THREAT_REGEX = Regex("""(?i)(block|suspend|expir|verify|urgent)""")
        private val PROMO_KEYWORDS_REGEX = Regex("""(?i)\b(offers?|discounts?|flat\s+\d+|cashbacks?|deals?|sales?|recharge|coupons?|vouchers?|save\s+\d+%?)\b""")
        private val TRANSACTIONAL_GUARD_REGEX = Regex(
            """(?i)\b(recharge\s+(successful|done|confirmed|completed|processed)|payment\s+(successful|received|done|confirmed|processed)|order\s+(delivered|confirmed|shipped|dispatched|placed|cancelled)|booking\s+(confirmed|cancelled)|refund\s+(processed|initiated|credited|successful)|delivery\s+(confirmed|completed|scheduled|arriving|delivered|attempted)|pnr|ticket\s+(booked|confirmed|cancelled)|trip\s+(completed|receipt|summary)|successful(ly)?|credited|debited|confirmed)\b"""
        )
        private val EXPLICIT_OFFER_SIGNAL_REGEX = Regex(
            """(?i)\b(offers?|discounts?|cashbacks?|coupons?|sales?|flat\s+\d+\s*%?\s*off|save\s+\d+%?|deal|promo\s*code|voucher|free(?:bie)?|buy\s+\d+\s+get)\b"""
        )
    }
}
