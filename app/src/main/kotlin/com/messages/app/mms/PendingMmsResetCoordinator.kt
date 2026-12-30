package com.messages.app.mms

import kotlinx.coroutines.CancellationException

/** Persistent implementation must serialize incoming processing while a reset plan is active. */
internal interface PendingMmsResetBackend {
    suspend fun beginOrResume(): Boolean
    suspend fun unclassified(): List<String>
    suspend fun route(token: String): DurableMmsRoute
    suspend fun recordDisposition(token: String, delete: Boolean): Boolean
    /** Must fail if new unclassified items appeared while the plan was being sealed. */
    suspend fun sealPlan(): Boolean
    suspend fun nextDeletion(): String?
    /** Idempotently deletes the PDU, private copy and recovery authority for this token. */
    suspend fun deleteMarked(token: String): Boolean
    suspend fun wipeLockedSpace(): Boolean
    suspend fun finish(): Boolean
}

internal enum class PendingResetResult { CANCELLED, COMPLETE, RETRY }

/** Called only after the user has seen and confirmed the destructive warning. */
internal class PendingMmsResetCoordinator(private val backend: PendingMmsResetBackend) {
    suspend fun run(confirmed: Boolean): PendingResetResult {
        if (!confirmed) return PendingResetResult.CANCELLED
        return try {
            if (!backend.beginOrResume()) return PendingResetResult.RETRY
            while (true) {
                val pending = backend.unclassified()
                for (token in pending) {
                    val route = try { backend.route(token) } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) { DurableMmsRoute.UNKNOWN }
                    if (!backend.recordDisposition(token, route != DurableMmsRoute.NORMAL)) return PendingResetResult.RETRY
                }
                if (backend.sealPlan()) break
                if (pending.isEmpty()) return PendingResetResult.RETRY
            }
            while (true) {
                val token = backend.nextDeletion() ?: break
                if (!backend.deleteMarked(token)) return PendingResetResult.RETRY
            }
            if (!backend.wipeLockedSpace()) return PendingResetResult.RETRY
            if (backend.finish()) PendingResetResult.COMPLETE else PendingResetResult.RETRY
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PendingResetResult.RETRY
        }
    }
}
