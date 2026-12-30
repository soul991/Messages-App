package com.messages.app.ui.secret

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockedConsentTest {
    @Test fun unmeasuredAndPartiallyReadDisclaimersCannotEnableConsent() {
        assertFalse(consentEndMeasured(0, 0, 0))
        assertFalse(consentEndMeasured(400, 0, Int.MAX_VALUE))
        assertFalse(consentEndMeasured(400, 0, 900))
        assertFalse(consentEndMeasured(400, 899, 900))
        assertTrue(consentEndMeasured(400, 900, 900))
        assertTrue(consentEndMeasured(900, 0, 0))
    }
}
