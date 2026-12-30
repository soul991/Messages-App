package com.messages.protection

import org.junit.Assert.*
import org.junit.Test

/** Invented regression cases. Group and ordinal are stable audit identifiers. */
class BasicV3Test {
    private val engine = TestEngine.engine()
    private val families = engine.familiesByPatternId
    private val banks = listOf("hdfc", "sbi", "icici", "axis", "pnb", "canarabank",
        "bankofbaroda", "unionbankofindia", "kotak")
    private val cases = mapOf(
        "bank" to banks.map { "AX-BANKXX-T" to "Account credited Rs 42 today. Statement https://net.$it.bank.in/info" } + listOf(
            "VM-HDFCBK-S" to "Your account credited Rs 55. Never share your OTP.",
            "AX-SBIINB-T" to "You won Rs 25 cashback. Refund processed.",
            "AX-BANKXX-S" to "You won Rs 30 cashback on your last payment.",
            "SBIINB" to "Your account debited Rs 48. Available balance Rs 19.",
            "AX-AIRTEL-S" to "Airtel wallet credited Rs 82. Click to claim https://www.airtel.in/pay",
            "AX-NEWBNK-T" to "Rs 50 debited from your account. Not you? Call 9000000000 to block card.",
            "AX-HDFCBK-S" to "Account credited Rs 55. Visit https://hdfc.bank.in/account?tag=a@b.com",
            "SBIUPI" to "Account debited Rs 90.",
            "AX-BANKXX-T" to "Your account was credited. Never share your PIN.",
            "AX-BANKXX-T" to "Account debited. Never share your screen.",
            "AX-BANKXX-S" to "Your account credited Rs 15. You won Rs 15 cashback.",
            "AX-HDFCBK-T" to "Account credited. Do not share OTP or PIN with anyone.",
            "AX-AIRTEL-S" to "Airtel wallet credited Rs 82. Click to claim https://www.airtelpayments.bank.in/pay",
        ),
        "otp" to listOf(
            "AX-HDFCBK-T" to "Your OTP is 421586. Never share your OTP.",
            "AX-SAMPLE-P" to "[SPAM] OTP 462318 for login",
            "SAMPLE" to "Your verification code is 531246",
            "AX-HDFCBK-S" to "OTP 421586 for login. Visit https://hdfc.bank.in@outsider.com",
        ),
        "gov" to listOf(
            "AX-DEPTXX-G" to "Your income tax return has been processed. Visit incometax.gov.in",
            "AX-DEPTXX-G" to "Your passport application is approved.",
            "AX-DEPTXX-G" to "Your Aadhaar update request is complete.",
        ),
        "promo" to listOf(
            "AX-HDFCBK-P" to "Special offer! Get 20% off on your next card purchase.",
            "AX-HDFCBK-S" to "Special offer! Get 20% off on your next card purchase.",
            "AX-HDFCBK-P" to "Save Rs 50 today. Offer at https://hdfc.bank.in/sale",
            "AX-OFFERS-P" to "Invite your friends and earn Rs 20",
            "AX-OTHERX-S" to "Your recharge expires today. Get 10% off next recharge",
            "AX-HDFCBK-P" to "Claim 10% off with your credit card at https://hdfc.bank.in/offer",
            "AX-SHOPXX-P" to "Join our rewards program for discounts on shirts",
        ),
        "scam" to listOf(
            "AX-HDFCBK-S" to "Pay Rs 55 immediately https://unrelated.com",
            "AX-SBIINB-T" to "Your account will be blocked. Update KYC https://unrelated.com",
            "AX-DEPTXX-G" to "Your card will be suspended. Call 9000000000",
            "AX-HDFCBK-T" to "Account credited Rs 44. Send your PIN to confirm.",
            "AX-SBIINB-T" to "Account credited Rs 44. Install AnyDesk for refund.",
            "AX-COINSX-S" to "Join and get USDT",
            "AX-SBIINB-T" to "Join our new team, get a reward on Telegram t.me/demo",
            "AX-AIRTEL-S" to "Airtel wallet credited Rs 45. Claim https://airtel.router.com",
            "AX-AIRTEL-S" to "Airtel wallet credited Rs 45. Claim https://rewards.com/airtel",
            "AX-AIRTEL-S" to "Airtel wallet credited Rs 45. Claim https://paytm.com",
            "AX-CREDIT-P" to "Account credited Rs 45. Click to claim https://unrelated.com",
            "AX-HDFCBK-T" to "HDFC account credited Rs 88. Claim https://hdfc.bank.in:pw@outsider.com",
            "AX-OTHERX-T" to "Your wallet is credited. Withdraw https://airtel.in",
            "AX-SAMPLE-P" to "You won Rs 5000. Send a fee to claim your prize",
            "AX-SBIINB-S" to "Your account is blocked, share your OTP to verify",
            "AX-OTHERX-T" to "Wallet credited. Claim https://airtel.in and https://elsewhere.com",
            "AX-OTHERX-S" to "Your account credited Rs 20. Claim https://hdfc.bank.in.evil.com",
            "AX-BANKXX-T" to "Share your screen to receive a refund",
            "AX-SBIUPI-T" to "Join the new play club to get 25 coins",
            "AX-NEWXXX-S" to "Join and get 200 tokens",
            "AX-AIRTEL-S" to "Airtel wallet credited. Claim at https://аirtel.in",
            "AX-BANKXX-S" to "Never share your OTP. Wallet credited. Claim https://demo.com",
            "AX-OTHERX-S" to "Wallet credited. Claim https://airtel.in",
            "AX-OTHERX-S" to "Update KYC to avoid account block. Click https://demo.com",
            "AX-SBIUPI-S" to "SBI wallet credited. Claim https://sbi.bank.in.fake.org",
            "AX-BANKXX-S" to "Pay a processing fee to receive your refund",
            "AX-SBIUPI-T" to "Account credited. Reply with your password to verify.",
            "AX-OTHERX-S" to "Claim your bonus on WhatsApp 9000000000",
        ),
        "review" to listOf(
            "MYSTERY" to "Rs 40 credited to your account.",
            "AX-SBIINB-T" to "See https://sbi.bank.in@elsewhere.com",
            "AX-HDFCBK-S" to "Bitcoin market news and research.",
        )
    )

    private fun classify(pair: Pair<String, String>): Verdict {
        val base = engine.classify(ProtectionEngine.Input(pair.second, SenderAnalyzer.analyze(pair.first, false)))
        return EvidenceAxis.apply(base, EvidenceAxis.evaluate(base, families))
    }

    @Test fun inventedRouting() {
        val failures = mutableListOf<String>()
        for ((group, rows) in cases) rows.forEachIndexed { i, pair ->
            val v = classify(pair)
            val ok = when (group) {
                "scam" -> v.category == Category.SPAM && v.dangerous
                "promo" -> v.category == Category.PROMOTIONS && !v.notify
                "review" -> v.category == Category.REVIEW
                "otp" -> v.notify && v.protectedLabel == ProtectedLabel.OTP && (i == 0 || i == 2 || v.fraudWarningBanner)
                else -> v.notify && !v.dangerous && !v.fraudWarningBanner &&
                    v.category in setOf(Category.INBOX, Category.TRANSACTIONS)
            }
            if (!ok) failures += "$group${i+1} ${v.category} ${v.matchedPatternIds} ${v.matchedComboIds}"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun promoWeightAloneMustNotImplyDanger() {
        val promos = cases.getValue("promo")
        assertTrue(promos.isNotEmpty())
        for ((index, row) in promos.withIndex()) {
            val verdict = classify(row)
            assertEquals("Promo $index", Category.PROMOTIONS, verdict.category)
            assertFalse("Promo $index", verdict.dangerous)
        }
    }

    @Test fun genuineBankHeaderAsClueOnly() {
        for (header in listOf("SBIUPI", "SBIINB", "SBYONO", "ATMSBI", "SBIBNK")) {
            assertEquals(Category.TRANSACTIONS, classify(header to "Account debited Rs 90.").category)
            assertTrue(classify(header to "Account credited Rs 90. Send your PIN now").dangerous)
        }
    }

    @Test fun domainsAndWordBoundaries() {
        assertEquals("outside.com", LinkAnalyzer.extractDomain("https://sbi.bank.in:abc@outside.com:8080/p"))
        assertEquals("hdfc", LinkStructure.parse("https://net.hdfc.bank.in/?q=@b")?.registrable)
        for (name in listOf("bobby", "axisymmetric", "reunion", "rasbika", "ajio")) {
            assertFalse(LinkAnalyzer.analyze(Normalizer.normalize("https://$name.com")).any { it.isBrandImpersonation })
        }
        for (name in listOf("sbi-login.com", "sbi.bank.in.fake.com", "payments-hdfc.co.in", "sbikyc.com")) {
            assertTrue(name, LinkAnalyzer.analyze(Normalizer.normalize("https://$name")).any { it.isBrandImpersonation })
        }
    }

    @Test fun messengerHooks() {
        for (word in listOf("reward", "bonus", "USDT", "withdraw")) for (host in listOf("t.me", "wa.me", "chat.whatsapp.com")) {
            assertTrue("$host $word", LinkAnalyzer.analyze(Normalizer.normalize("$word https://$host/demo"))
                .any { it.id == "link-messenger-redirect" })
        }
    }

    @Test fun brokenUserRegexCannotDisableFollowingRules() {
        val rules = listOf("[", "hello").mapIndexed { i, pattern ->
            ProtectionEngine.UserRule(i.toLong(), pattern, ProtectionEngine.UserRule.Target.TEXT, Category.REVIEW)
        }
        assertEquals(Category.REVIEW, engine.classify(ProtectionEngine.Input("hello",
            SenderAnalyzer.analyze("AX-SAMPLE", false), userRules = rules)).category)
    }

    /** Opt-in replay for the handoff. Emits IDs and decisions only. */
    @Test fun audit() {
        if (!java.lang.Boolean.getBoolean("basic.audit")) return
        for ((group, rows) in cases) rows.forEachIndexed { i, row ->
            val v = classify(row)
            println("\nROW $group ${i+1} ${v.category} ${v.dangerous} ${v.fraudWarningBanner} ${v.protectedLabel} ${v.notify}")
        }
        val batch = cases.values.flatten()
        repeat(10) { batch.forEach { classify(it) } }
        val ns = List(40) { batch.map { kotlin.system.measureNanoTime { classify(it) } } }.flatten().sorted()
        println("BENCH ${ns.size} ${ns[ns.size / 2]} ${ns[ns.size * 95 / 100]}")
    }
}
