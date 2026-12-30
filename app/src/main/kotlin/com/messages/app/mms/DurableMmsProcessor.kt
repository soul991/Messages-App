package com.messages.app.mms

import kotlinx.coroutines.CancellationException

/** All methods must be idempotent for a stable token; no cleanup occurs before verification. */
internal interface DurableMmsBackend<P, S> {
    suspend fun load(token: String): P?
    suspend fun route(pdu: P): DurableMmsRoute
    suspend fun saveLocked(token: String, pdu: P): S?
    suspend fun saveNormal(token: String, pdu: P): S?
    suspend fun verify(token: String, pdu: P, saved: S): Boolean
    suspend fun complete(token: String): Boolean
}

internal enum class DurableMmsRoute { LOCKED, NORMAL, UNKNOWN }
internal enum class DurableMmsResult { SAVED, RETRY }

/** Failure, ambiguity and cancellation retain the private source for a later retry. */
internal class DurableMmsProcessor<P, S>(private val backend: DurableMmsBackend<P, S>) {
    suspend fun process(token: String): DurableMmsResult {
        return try {
            val pdu = backend.load(token) ?: return DurableMmsResult.RETRY
            val saved = when (backend.route(pdu)) {
                DurableMmsRoute.LOCKED -> backend.saveLocked(token, pdu)
                DurableMmsRoute.NORMAL -> backend.saveNormal(token, pdu)
                DurableMmsRoute.UNKNOWN -> null
            } ?: return DurableMmsResult.RETRY
            if (!backend.verify(token, pdu, saved)) return DurableMmsResult.RETRY
            if (backend.complete(token)) DurableMmsResult.SAVED else DurableMmsResult.RETRY
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            DurableMmsResult.RETRY
        }
    }
}
