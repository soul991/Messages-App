package com.messages.app.mms

import android.content.Context
import org.json.JSONObject

/** Durable reset intent. Receive and reset must share an external serialization lock. */
internal class PendingMmsResetJournal(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pending_mms_reset", Context.MODE_PRIVATE)

    internal data class Plan(val sealed: Boolean, val wiped: Boolean, val dispositions: Map<String, String>)

    // A malformed record throws: treating it as no reset could resurrect deleted messages.
    fun read(): Plan? = synchronized(lock) {
        val raw = prefs.getString(KEY, null) ?: return@synchronized null
        val json = JSONObject(raw)
        require(json.getInt("version") == 1)
        val items = json.getJSONObject("items")
        val dispositions = mutableMapOf<String, String>()
        val keys = items.keys()
        while (keys.hasNext()) {
            val token = keys.next()
            require(validToken(token))
            val disposition = items.getString(token)
            require(disposition in setOf(PENDING, KEEP, DELETE, DELETED))
            dispositions[token] = disposition
        }
        val sealed = json.getBoolean("sealed")
        val wiped = json.getBoolean("wiped")
        require(!sealed || PENDING !in dispositions.values)
        require(!wiped || (sealed && DELETE !in dispositions.values))
        Plan(sealed, wiped, dispositions)
    }

    fun begin(tokens: Set<String>): Boolean = synchronized(lock) {
        require(tokens.all(::validToken))
        val existing = read()
        if (existing != null) return@synchronized true
        write(Plan(false, false, tokens.associateWith { PENDING }))
    }

    /** Late registrations after sealing are unknown and must be discarded before finishing. */
    fun include(tokens: Set<String>): Boolean = synchronized(lock) {
        require(tokens.all(::validToken))
        val plan = read() ?: return@synchronized false
        val newTokens = tokens.filterNot { it in plan.dispositions }
        if (newTokens.isEmpty()) return@synchronized true
        val disposition = if (plan.sealed) DELETE else PENDING
        write(plan.copy(wiped = false, dispositions = plan.dispositions + newTokens.associateWith { disposition }))
    }

    fun classify(token: String, delete: Boolean): Boolean = synchronized(lock) {
        val plan = read() ?: return@synchronized false
        if (plan.sealed || plan.dispositions[token] != PENDING) return@synchronized false
        write(plan.copy(dispositions = plan.dispositions + (token to if (delete) DELETE else KEEP)))
    }

    /** The caller must hold the receive/reset lock while comparing the current download set. */
    fun seal(currentTokens: Set<String>): Boolean = synchronized(lock) {
        val plan = read() ?: return@synchronized false
        if (plan.sealed) return@synchronized plan.dispositions.keys.containsAll(currentTokens)
        if (!plan.dispositions.keys.containsAll(currentTokens) || PENDING in plan.dispositions.values) return@synchronized false
        write(plan.copy(sealed = true))
    }

    fun deleted(token: String): Boolean = synchronized(lock) {
        val plan = read() ?: return@synchronized false
        if (!plan.sealed || plan.dispositions[token] != DELETE) return@synchronized false
        write(plan.copy(dispositions = plan.dispositions + (token to DELETED)))
    }

    fun wiped(): Boolean = synchronized(lock) {
        val plan = read() ?: return@synchronized false
        if (!plan.sealed || DELETE in plan.dispositions.values) return@synchronized false
        if (plan.wiped) return@synchronized true
        write(plan.copy(wiped = true))
    }

    fun finish(): Boolean = synchronized(lock) {
        val plan = read() ?: return@synchronized false
        if (!plan.wiped || PENDING in plan.dispositions.values || DELETE in plan.dispositions.values) return@synchronized false
        prefs.edit().remove(KEY).commit()
    }

    private fun write(plan: Plan): Boolean {
        val items = JSONObject()
        plan.dispositions.forEach { (token, disposition) -> items.put(token, disposition) }
        val json = JSONObject().put("version", 1).put("sealed", plan.sealed)
            .put("wiped", plan.wiped).put("items", items)
        return prefs.edit().putString(KEY, json.toString()).commit()
    }

    private fun validToken(token: String) = token.matches(Regex("(?:[a-f0-9]{32}|w[a-f0-9]{64})"))

    companion object {
        private val lock = Any()
        private const val KEY = "plan"
        const val PENDING = "pending"
        const val KEEP = "keep"
        const val DELETE = "delete"
        const val DELETED = "deleted"
    }
}
