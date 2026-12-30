package com.messages.protection

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fresh invented Stage B engine cases.
 * Every assertion matches the expected user-visible routing decision strictly.
 */
class BasicV3FreshCasesTest {
    private val engine = TestEngine.engine()
    private val families = engine.familiesByPatternId

    private fun classify(
        sender: String,
        body: String,
        userRules: List<ProtectionEngine.UserRule> = emptyList(),
    ): Verdict {
        val base = engine.classify(
            ProtectionEngine.Input(
                body = body,
                sender = SenderAnalyzer.analyze(sender, false),
                userRules = userRules,
            )
        )
        return EvidenceAxis.apply(base, EvidenceAxis.evaluate(base, families))
    }

    private fun diag(v: Verdict) =
        "category=${v.category} dangerous=${v.dangerous} warn=${v.fraudWarningBanner} " +
            "label=${v.protectedLabel} notify=${v.notify} patterns=${v.matchedPatternIds} combos=${v.matchedComboIds}"

    // --- OTP ---

    @Test fun otp_webOtp_domainAndHash() {
        val v = classify(
            "JD-VERIFX-T",
            "<#> Use 739104 as your ExamplePay sign-in OTP. Valid for 3 min.\n@pay.example.org #739104",
        )
        assertTrue(diag(v), v.notify && v.protectedLabel == ProtectedLabel.OTP && !v.dangerous && !v.fraudWarningBanner)
    }

    @Test fun otp_orderDeliveryFourDigit() {
        val v = classify(
            "AX-SHOPIT-S",
            "Order #884122 out for delivery. Share delivery OTP 4912 only with the courier at your doorstep.",
        )
        assertTrue(diag(v), v.notify && v.protectedLabel == ProtectedLabel.OTP && !v.dangerous && !v.fraudWarningBanner)
    }

    @Test fun otp_devanagari() {
        val v = classify(
            "VM-BANKIN-T",
            "आपका लॉगिन OTP 608421 है। इसे किसी के साथ साझा न करें।",
        )
        assertTrue(diag(v), v.notify && v.protectedLabel == ProtectedLabel.OTP && !v.dangerous && !v.fraudWarningBanner)
    }

    // --- .bank.in ---

    @Test fun bankIn_uppercaseUnlistedBank() {
        val v = classify(
            "BP-YESBNK-T",
            "INR 1,250.00 debited via NEFT. E-receipt: HTTPS://NETBANKING.YES.BANK.IN/receipt?id=99102",
        )
        assertTrue(diag(v), v.category == Category.TRANSACTIONS && v.notify && !v.dangerous && !v.fraudWarningBanner)
    }

    @Test fun bankIn_hyphenatedImpostor() {
        val v = classify(
            "AX-ICICIB-T",
            "ICICI alert: Rs 2,400 hold. Confirm at https://icici-bank.in/verify",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun bankIn_parenthesizedUrl() {
        val v = classify(
            "AD-FEDBNK-S",
            "Mandate renewed for Rs 499. Manage anytime at (https://net.federal.bank.in/mandates).",
        )
        assertTrue(diag(v), v.category == Category.TRANSACTIONS && v.notify && !v.dangerous && !v.fraudWarningBanner)
    }

    // --- Crypto-reward ---

    @Test fun crypto_ethWalletConnectAirdrop() {
        val v = classify(
            "AX-WEB3IN-S",
            "Congrats! 0.25 ETH staking airdrop unlocked. Connect wallet at https://claim-ethdrop.pages.dev before midnight.",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun crypto_discordSolReferral() {
        val v = classify(
            "VM-CRYPTX-S",
            "Complete 2 simple tasks to claim 150 SOL referral reward! Join https://discord.gg/fakeairdrop",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun crypto_benignVdaTaxGuide() {
        val v = classify(
            "AD-TAXFIL-S",
            "Reminder: VDA (virtual digital asset) Schedule form due 31-Jul. View guide at https://incometax.gov.in/vda",
        )
        assertTrue(
            diag(v),
            v.category in setOf(Category.INBOX, Category.TRANSACTIONS) && v.notify && !v.dangerous && !v.fraudWarningBanner,
        )
    }

    // --- Deceptive headers ---

    @Test fun header_govSuffixApkLure() {
        val v = classify(
            "BP-EPFOIN-G",
            "PF bonus Rs 18,400 ready. Download claim tool http://epfo-bonus.click/claim.apk",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun header_brandMismatchLookalikeSubdomain() {
        val v = classify(
            "VM-HDFCBK-S",
            "Axis Bank card Rs 9,800 debit blocked. Tap https://hdfc.bank.in.account-alert.cc to cancel.",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun header_zeroWidthHomoglyphDomain() {
        val v = classify(
            "AX-AXISBK-T",
            "Axis\u200b account KYC pending. Re-verify at https://ax1s-bank.com/kyc",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    // --- Legit refunds / cashback ---

    @Test fun refund_merchantUpiOrder() {
        val v = classify(
            "VM-ZOMATO-S",
            "Refund of Rs 312.50 initiated to your source UPI for Order #Z9081. Reflects in 3-5 working days.",
        )
        assertTrue(
            diag(v),
            v.category in setOf(Category.INBOX, Category.TRANSACTIONS) && v.notify && !v.dangerous && !v.fraudWarningBanner,
        )
    }

    @Test fun refund_cardCashbackBankIn() {
        val v = classify(
            "AD-KOTAKB-T",
            "Cashback of Rs 175.00 posted to Kotak card XX4412 for statement cycle Nov 2026. View https://kotak.bank.in/stmt",
        )
        assertTrue(diag(v), v.category == Category.TRANSACTIONS && v.notify && !v.dangerous && !v.fraudWarningBanner)
    }

    @Test fun refund_irctcCancellation() {
        val v = classify(
            "AX-IRCTCS-T",
            "Ticket PNR 9000000301 cancelled. Refund Rs 1,420.00 credited to bank ending 8821.",
        )
        assertTrue(
            diag(v),
            v.category in setOf(Category.INBOX, Category.TRANSACTIONS) && v.notify && !v.dangerous && !v.fraudWarningBanner,
        )
    }

    // --- Mixed Unicode / Hindi / Bengali ---

    @Test fun unicode_bengaliDebit() {
        val v = classify(
            "VM-SBIBNK-S",
            "আপনার অ্যাকাউন্ট XX5521 থেকে Rs 850.00 ডেবিট হয়েছে। অবশিষ্ট ব্যালেন্স Rs 14,320.00।",
        )
        assertTrue(diag(v), v.category == Category.TRANSACTIONS && v.notify && !v.dangerous && !v.fraudWarningBanner)
    }

    @Test fun unicode_bengaliKycPhish() {
        val v = classify(
            "+919000000302",
            "জরুরি: আপনার অ্যাকাউন্ট আজ বন্ধ হবে। এখনই KYC আপডেট করুন https://bn-kyc-fix.top",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun unicode_mixedScriptFeeLure() {
        val v = classify(
            "+919000000303",
            "तुरंत Rs 499 processing fee भेजें वरना आपका reward বাতিল (cancelled) हो जाएगा। Pay http://fee-claim.xyz",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun unicode_binglishPersonalChat() {
        val v = classify(
            "+919000000304",
            "Aaj sondhyay 7ta na? Ami metro station e wait korchi, আসতে দেরি হলে call koro.",
        )
        assertTrue(diag(v), v.category == Category.INBOX && v.notify && !v.dangerous && !v.fraudWarningBanner)
    }

    // --- Custom rules ---

    @Test fun customRule_senderOverridePromo() {
        val rule = ProtectionEngine.UserRule(
            id = 1L,
            pattern = "^AX-MYSOC-S$",
            target = ProtectionEngine.UserRule.Target.SENDER,
            category = Category.INBOX,
        )
        val v = classify("AX-MYSOC-S", "FLAT 50% OFF huge festive sale! Limited time offer claim now.", listOf(rule))
        assertEquals(diag(v), Category.INBOX, v.category)
    }

    @Test fun customRule_redosDoesNotHangFollowingRule() {
        val rules = listOf(
            ProtectionEngine.UserRule(1L, "(a+)+$", ProtectionEngine.UserRule.Target.TEXT, Category.SPAM),
            ProtectionEngine.UserRule(2L, "society-fee", ProtectionEngine.UserRule.Target.TEXT, Category.REVIEW),
        )
        val exec = Executors.newSingleThreadExecutor()
        try {
            val future = exec.submit<Verdict> {
                classify("AX-SAMPLE-S", "${"a".repeat(32)}b society-fee", rules)
            }
            val v = future.get(2, TimeUnit.SECONDS)
            assertEquals(diag(v), Category.REVIEW, v.category)
        } finally {
            exec.shutdownNow()
        }
    }

    @Test fun customRule_conflictingPrecedenceFirstWins() {
        val rules = listOf(
            ProtectionEngine.UserRule(1L, "urgent-notice", ProtectionEngine.UserRule.Target.TEXT, Category.INBOX),
            ProtectionEngine.UserRule(2L, "urgent-notice", ProtectionEngine.UserRule.Target.TEXT, Category.SPAM),
        )
        val v = classify("AX-SAMPLE-S", "urgent-notice test message", rules)
        assertEquals(diag(v), Category.INBOX, v.category)
    }

    // --- Edge cases ---

    @Test fun edge_emptyBody() {
        val v = classify("+15550109999", "")
        assertFalse(diag(v), v.dangerous || v.fraudWarningBanner || v.category == Category.SPAM)
    }

    @Test fun edge_whitespaceBody() {
        val v = classify("+15550109999", "   \n\t  ")
        assertFalse(diag(v), v.dangerous || v.fraudWarningBanner || v.category == Category.SPAM)
    }

    @Test fun edge_pureEmojiBody() {
        val v = classify("+15550109999", "✅🎉")
        assertFalse(diag(v), v.dangerous || v.fraudWarningBanner || v.category == Category.SPAM)
    }

    @Test fun edge_longBenignWithTailPhishingLink() {
        val prefix = "Monthly community newsletter update: meeting moved to Friday evening at the clubhouse lounge. " +
            "Please bring your parking pass and recycling bags. Water maintenance is scheduled next Monday from 10 AM to noon. " +
            "Thank you for keeping the courtyard clean and quiet for neighbors. Library hours remain unchanged this week. "
        assertTrue("prefix length was ${prefix.length}", prefix.length > 280)
        val body = prefix + "Urgent: account blocked, update KYC at https://verify-tail-alert.top/login"
        assertTrue(body.length > 320)
        val v = classify("+919000000305", body)
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun edge_schemelessLookalike() {
        val v = classify("AX-HDFCBK-S", "HDFC alert: update KYC at hdfc.bank.in.evil.net/p")
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun edge_mixedCaseShortener() {
        val v = classify("AX-OTHERX-S", "Your refund is ready. Verify immediately at hTtPs://biT.ly/x9z")
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    @Test fun edge_upiCollectRefundLure() {
        val v = classify(
            "+919000000306",
            "Refund approved! Approve collect request to receive Rs 5000: upi://pay?pa=demo0@testinvalid&am=5000",
        )
        assertTrue(diag(v), v.category == Category.SPAM && v.dangerous)
    }

    // --- Guardrails (negative / non-regression checks) ---

    @Test fun guardrail_plainMerchantUpiPayNotRefundScam() {
        val v = classify("AX-MERCHT-S", "Order #55421 confirmed. Pay Rs 250 via upi://pay?pa=demo1@testinvalid&am=250")
        assertFalse(diag(v), v.category == Category.SPAM || v.dangerous)
    }

    @Test fun guardrail_remoteDeliveryOtpStillWarns() {
        val withPhone = classify("AX-SHOPIT-S", "Share delivery OTP 4912 with support on call at 9000000307.")
        assertTrue(diag(withPhone), withPhone.protectedLabel == ProtectedLabel.OTP && withPhone.fraudWarningBanner)
        val withLink = classify("AX-SHOPIT-S", "Share delivery OTP 4912 with courier at https://courier-fix.top/otp")
        assertTrue(diag(withLink), withLink.protectedLabel == ProtectedLabel.OTP && withLink.fraudWarningBanner)
    }

    @Test fun guardrail_officialBankPromoStaysPromotions() {
        val v = classify("AX-HDFCBK-P", "Save Rs 50 today. Offer at https://hdfc.bank.in/sale")
        assertEquals(diag(v), Category.PROMOTIONS, v.category)
        assertFalse(diag(v), v.dangerous)
    }

    @Test fun guardrail_hindiCryptoTelegramAndUrgentCharityWithoutFirstContact() {
        val hiCrypto = classify("+919000000308", "बिटकॉइन और क्रिप्टो से रोज ₹5,000 कमाएं! टेलीग्राम पर जुड़ें t.me/demo_in")
        assertTrue(diag(hiCrypto), hiCrypto.category == Category.SPAM && hiCrypto.dangerous)
        val charity = classify("+919000000309", "URGENT: child needs surgery today. Donate Rs 500 to UPI demo2@testinvalid immediately.")
        assertTrue(diag(charity), charity.category == Category.SPAM && charity.dangerous)
    }
}
