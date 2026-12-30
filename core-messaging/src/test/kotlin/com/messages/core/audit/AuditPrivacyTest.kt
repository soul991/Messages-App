package com.messages.core.audit

import org.junit.Assert.assertTrue
import org.junit.Test

class AuditPrivacyTest {
    @Test fun noFreeTextCanReachTheReceiveTrace() {
        val record = ReceiveAudit::class.java.declaredMethods.filter { it.name == "record" }
        assertTrue(record.isNotEmpty())
        assertTrue(record.all { it.parameterTypes.toList() == listOf(ReceiveAudit.Stage::class.java) })
        assertTrue(ReceiveAudit.AuditEntry::class.java.declaredFields.none { it.type == String::class.java })
    }
}
