package com.messages.core.audit

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong

/**
 * Diagnostic Receive Audit: traces every incoming message at each hop in the receive pipeline:
 * 1. RECEIVED: Intent / broadcast received from system
 * 2. PARSED: PDUs extracted and reassembled into address & body
 * 3. STORED: Written to Telephony provider and local Room database
 * 4. CLASSIFIED: Processed by protection engine with category verdict
 * 5. DISPLAYED: Conversation summary updated, notifications dispatched / UI updated
 */
object ReceiveAudit {
    private const val MAX_LOG_ENTRIES = 200

    val receivedCount = AtomicLong(0)
    val parsedCount = AtomicLong(0)
    val storedCount = AtomicLong(0)
    val classifiedCount = AtomicLong(0)
    val displayedCount = AtomicLong(0)
    val droppedCount = AtomicLong(0)

    data class AuditEntry(
        val timestamp: Long = System.currentTimeMillis(),
        val stage: Stage,
    )

    enum class Stage {
        RECEIVED,
        PARSED,
        STORED,
        CLASSIFIED,
        DISPLAYED,
        DROPPED,
    }

    private val auditLog = ConcurrentLinkedQueue<AuditEntry>()

    // Runs before locked-space routing. Do not accept any user-derived strings.
    fun record(stage: Stage) {
        when (stage) {
            Stage.RECEIVED -> receivedCount.incrementAndGet()
            Stage.PARSED -> parsedCount.incrementAndGet()
            Stage.STORED -> storedCount.incrementAndGet()
            Stage.CLASSIFIED -> classifiedCount.incrementAndGet()
            Stage.DISPLAYED -> displayedCount.incrementAndGet()
            Stage.DROPPED -> droppedCount.incrementAndGet()
        }

        auditLog.offer(AuditEntry(stage = stage))
        while (auditLog.size > MAX_LOG_ENTRIES) auditLog.poll()
    }

    fun getCounts(): Map<String, Long> = mapOf(
        "received" to receivedCount.get(),
        "parsed" to parsedCount.get(),
        "stored" to storedCount.get(),
        "classified" to classifiedCount.get(),
        "displayed" to displayedCount.get(),
        "dropped" to droppedCount.get(),
    )

    fun getRecentLog(): List<AuditEntry> = auditLog.toList()

    fun resetForTests() {
        receivedCount.set(0)
        parsedCount.set(0)
        storedCount.set(0)
        classifiedCount.set(0)
        displayedCount.set(0)
        droppedCount.set(0)
        auditLog.clear()
    }
}
