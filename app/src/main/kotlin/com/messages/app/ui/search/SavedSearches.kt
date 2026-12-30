package com.messages.app.ui.search

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * §8.5.2 saved searches: the user's frequently used keyword-chip combos,
 * persisted locally and offered as one-tap chip-sets when the search bar is
 * empty. Recorded automatically whenever a search result is opened.
 */
object SavedSearches {

    private const val PREFS = "saved_searches"
    private const val KEY = "combos"
    private const val MAX_STORED = 20
    private const val CLEAR_GENERATION = "clear_generation"

    internal data class Entry(val terms: List<String>, val count: Int, val lastUsed: Long)
    internal data class RemovedSearch(val entries: List<Entry>, val clearGeneration: Long)

    @Synchronized
    fun record(context: Context, terms: List<String>) {
        val clean = terms.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (clean.isEmpty()) return
        val key = clean.sorted().joinToString("")
        val all = load(context).toMutableList()
        val existing = all.indexOfFirst { it.key == key }
        val now = System.currentTimeMillis()
        if (existing >= 0) {
            val e = all[existing]
            all[existing] = e.copy(count = e.count + 1, lastUsed = now)
        } else {
            all += Combo(clean, key, 1, now)
        }
        save(context, all.sortedWith(comparator).take(MAX_STORED))
    }

    /** Best combos first: frequency, then recency. */
    fun top(context: Context, n: Int = 6): List<List<String>> =
        load(context).sortedWith(comparator).take(n).map { it.terms }

    /** Clears all saved search history. */
    @Synchronized
    fun clear(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY).putLong(CLEAR_GENERATION, prefs.getLong(CLEAR_GENERATION, 0L) + 1L).apply()
    }

    /** Remove only the requested combination and retain its ranking metadata for undo. */
    @Synchronized
    internal fun remove(context: Context, terms: List<String>): RemovedSearch? {
        val clean = terms.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.sorted()
        if (clean.isEmpty()) return null
        val all = load(context)
        val removed = all.filter { it.terms.map { term -> term.trim().lowercase() }.sorted() == clean }
        if (removed.isEmpty()) return null
        val generation = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(CLEAR_GENERATION, 0L)
        save(context, all - removed.toSet())
        return RemovedSearch(removed.map { Entry(it.terms, it.count, it.lastUsed) }, generation)
    }

    /** Restore without overwriting newly recorded searches or undoing a later clear. */
    @Synchronized
    internal fun restore(context: Context, removed: RemovedSearch): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(CLEAR_GENERATION, 0L) != removed.clearGeneration) return false
        val all = load(context)
        val restored = removed.entries.map { entry ->
            Combo(entry.terms, entry.terms.sorted().joinToString("\u0001"), entry.count, entry.lastUsed)
        }
        if (all.size + restored.size > MAX_STORED || restored.any { saved -> all.any { it.key == saved.key } }) {
            return false
        }
        save(context, (all + restored).sortedWith(comparator))
        return true
    }

    private val comparator =
        compareByDescending<Combo> { it.count }.thenByDescending { it.lastUsed }

    private data class Combo(
        val terms: List<String>,
        val key: String,
        val count: Int,
        val lastUsed: Long,
    )

    private fun load(context: Context): List<Combo> = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        val arr = JSONArray(raw)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val termsArr = o.getJSONArray("terms")
            val terms = (0 until termsArr.length()).map { termsArr.getString(it) }
            Combo(terms, terms.sorted().joinToString(""), o.getInt("count"), o.getLong("last"))
        }
    }.getOrDefault(emptyList())

    private fun save(context: Context, combos: List<Combo>) {
        val arr = JSONArray()
        combos.forEach { c ->
            arr.put(
                JSONObject()
                    .put("terms", JSONArray(c.terms))
                    .put("count", c.count)
                    .put("last", c.lastUsed)
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }
}
