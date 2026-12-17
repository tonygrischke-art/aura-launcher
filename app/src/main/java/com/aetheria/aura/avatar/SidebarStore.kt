package com.aetheria.aura.avatar

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Chat34: the right-hand rail is data, not code.
 *
 * Each slot is a [SidebarSlot] persisted to filesDir/sidebar.json, so
 * customizations survive restarts and offline use. Slots are either an
 * installed app (launched by package) or a built-in action (handled by
 * the shell). Reads tolerate a missing/corrupt file (defaults, never a
 * crash); writes are atomic (tmp + rename).
 */

data class SidebarSlot(
    val id: String,
    val label: String,
    val kind: String, // KIND_APP or KIND_ACTION
    val packageName: String? = null,
    val className: String? = null,
    /** For actions: NEW_CHAT, CHATS, VOICE, TERMUX. */
    val actionId: String? = null
) {
    companion object {
        const val KIND_APP = "INSTALLED_APP"
        const val KIND_ACTION = "BUILTIN_ACTION"

        const val ACTION_NEW_CHAT = "NEW_CHAT"
        const val ACTION_CHATS = "CHATS"
        const val ACTION_VOICE = "VOICE"
        const val ACTION_TERMUX = "TERMUX"
    }
}

object SidebarStore {

    private const val TAG = "AURA_SIDEBAR"
    const val FILE_NAME = "sidebar.json"

    /** The rail's own slot cap (plus the always-present Edit trigger). */
    const val MAX_SLOTS = 6

    /**
     * Defaults — exactly the user's design spec sheet (Screen 1):
     * Phone, Text, Web, Camera, Termux, Voice. The first four are app
     * slots with no package: they launch by the implicit intents the
     * hard-coded dock used (see defaultIntents in AuraHomeScreen).
     */
    fun defaults(): List<SidebarSlot> = listOf(
        SidebarSlot("phone", "Phone", SidebarSlot.KIND_APP),
        SidebarSlot("text", "Text", SidebarSlot.KIND_APP),
        SidebarSlot("web", "Web", SidebarSlot.KIND_APP),
        SidebarSlot("camera", "Camera", SidebarSlot.KIND_APP),
        SidebarSlot("termux", "Termux", SidebarSlot.KIND_ACTION,
            actionId = SidebarSlot.ACTION_TERMUX),
        SidebarSlot("voice", "Voice", SidebarSlot.KIND_ACTION,
            actionId = SidebarSlot.ACTION_VOICE)
    )

    /** Built-in actions offered in the picker's action list. */
    val builtinActions: List<SidebarSlot> = listOf(
        SidebarSlot("act_chat", "New Chat", SidebarSlot.KIND_ACTION,
            actionId = SidebarSlot.ACTION_NEW_CHAT),
        SidebarSlot("act_chats", "Chats", SidebarSlot.KIND_ACTION,
            actionId = SidebarSlot.ACTION_CHATS),
        SidebarSlot("act_voice", "Voice", SidebarSlot.KIND_ACTION,
            actionId = SidebarSlot.ACTION_VOICE),
        SidebarSlot("act_termux", "Termux", SidebarSlot.KIND_ACTION,
            actionId = SidebarSlot.ACTION_TERMUX)
    )

    fun load(context: Context): List<SidebarSlot> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return defaults()
        return try {
            val arr = JSONArray(file.readText())
            val out = mutableListOf<SidebarSlot>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val kind = o.optString("kind", SidebarSlot.KIND_APP)
                val slot = SidebarSlot(
                    id = o.optString("id", "slot$i"),
                    label = o.optString("label", "Slot"),
                    kind = kind,
                    packageName = o.optString("packageName", "").ifBlank { null },
                    className = o.optString("className", "").ifBlank { null },
                    actionId = o.optString("actionId", "").ifBlank { null }
                )
                // An app slot without a package is meaningless — skip it.
                if (slot.kind == SidebarSlot.KIND_APP && slot.packageName == null) continue
                out.add(slot)
                if (out.size >= MAX_SLOTS) break
            }
            if (out.isEmpty()) defaults() else out
        } catch (e: Exception) {
            Log.w(TAG, "sidebar unreadable, using defaults: ${e.message}")
            defaults()
        }
    }

    fun save(context: Context, slots: List<SidebarSlot>) {
        try {
            val arr = JSONArray()
            slots.forEach { s ->
                arr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("label", s.label)
                        .put("kind", s.kind)
                        .put("packageName", s.packageName ?: "")
                        .put("className", s.className ?: "")
                        .put("actionId", s.actionId ?: "")
                )
            }
            val file = File(context.filesDir, FILE_NAME)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(arr.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "sidebar save failed: ${e.message}")
        }
    }

    fun reset(context: Context) {
        save(context, defaults())
    }
}

/**
 * Slot launch resolution: a slot with a package launches that package
 * (with NEW_TASK + optional explicit class); the four default slots keep
 * the implicit intents the hard-coded dock used, keyed by slot id.
 */
fun SidebarSlot.launchIntentFor(defaults: Map<String, android.content.Intent>): android.content.Intent? {
    if (packageName != null) {
        return android.content.Intent(
            android.content.Intent.ACTION_MAIN
        ).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            .setPackage(packageName)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            .also { i -> className?.let { i.setClassName(packageName, it) } }
    }
    return defaults[id]
}