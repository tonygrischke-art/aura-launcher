package com.aetheria.aura.avatar

import android.content.Context
import android.util.Log
import org.json.JSONArray
import java.io.File

/**
 * Chat34: drawer preferences — pinned row, hidden apps, recent launches.
 * Each is a small JSON array of package names under filesDir; reads
 * tolerate missing/corrupt files (empty, never crash); writes atomic.
 */
object DrawerStore {

    private const val TAG = "AURA_DRAWER"
    private const val PINNED = "drawer_pinned.json"
    private const val HIDDEN = "drawer_hidden.json"
    private const val RECENTS = "drawer_recents.json"
    private const val MAX_RECENTS = 6

    private fun file(context: Context, name: String) = File(context.filesDir, name)

    private fun read(context: Context, name: String): List<String> {
        val f = file(context, name)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) out.add(arr.optString(i))
            out.filter { it.isNotBlank() }
        } catch (e: Exception) {
            Log.w(TAG, "$name unreadable: ${e.message}")
            emptyList()
        }
    }

    private fun write(context: Context, name: String, values: List<String>) {
        try {
            val arr = JSONArray()
            values.forEach { arr.put(it) }
            val f = file(context, name)
            val tmp = File(f.parentFile, "$name.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(f)) {
                f.writeText(arr.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "$name save failed: ${e.message}")
        }
    }

    fun pinned(context: Context) = read(context, PINNED)
    fun hidden(context: Context) = read(context, HIDDEN)
    fun recents(context: Context) = read(context, RECENTS)

    fun togglePinned(context: Context, pkg: String): List<String> {
        val next = pinned(context).toMutableList().let { cur ->
            if (pkg in cur) cur.apply { remove(pkg) }
            else if (cur.size < 5) cur.apply { add(pkg) }
            else cur // row capped at 5
        }
        write(context, PINNED, next)
        return next
    }

    /** "show all": forget every hidden app. */
    fun clearHidden(context: Context): List<String> {
        write(context, HIDDEN, emptyList())
        return emptyList()
    }

    fun toggleHidden(context: Context, pkg: String): List<String> {
        val next = hidden(context).toMutableList().let { cur ->
            if (pkg in cur) cur.apply { remove(pkg) } else cur.apply { add(pkg) }
        }
        write(context, HIDDEN, next)
        return next
    }

    /** Record a launch, most-recent first, deduped, capped. */
    fun recordRecent(context: Context, pkg: String): List<String> {
        val next = (listOf(pkg) + recents(context).filter { it != pkg }).take(MAX_RECENTS)
        write(context, RECENTS, next)
        return next
    }
}