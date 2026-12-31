package ayx.paste

import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ClipItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val pinned: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Clipboard history, last 200 entries, persisted as JSON.
 * Note: Android 10+ only lets the focused app / IME / accessibility
 * service read the clipboard, so capture works while AyX Paste is in
 * the foreground or its accessibility service is running.
 */
object ClipboardStore {
    private const val MAX_ITEMS = 200
    private lateinit var prefs: SharedPreferences
    private var listenerRegistered = false
    private val _items = MutableStateFlow<List<ClipItem>>(emptyList())
    val items: StateFlow<List<ClipItem>> = _items

    fun init(context: Context) {
        val app = context.applicationContext
        if (!::prefs.isInitialized) {
            prefs = app.getSharedPreferences("ayx_paste_clipboard", Context.MODE_PRIVATE)
            _items.value = parse(prefs.getString("clips_json", null))
        }
        if (!listenerRegistered) {
            listenerRegistered = true
            val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.addPrimaryClipChangedListener { capture(app) }
        }
        capture(app)
    }

    /** Reads the current clipboard (when allowed) and records it. */
    fun capture(context: Context) {
        if (!::prefs.isInitialized) return
        val text = runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()?.trim().orEmpty()
        if (text.isNotEmpty()) add(text)
    }

    fun add(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val existing = _items.value.firstOrNull { it.text == trimmed }
        val rest = _items.value.filterNot { it.text == trimmed }
        val head = existing?.copy(createdAt = System.currentTimeMillis())
            ?: ClipItem(text = trimmed)
        save((listOf(head) + rest).take(MAX_ITEMS))
    }

    fun delete(id: String) = save(_items.value.filterNot { it.id == id })

    fun togglePin(id: String) = save(_items.value.map {
        if (it.id == id) it.copy(pinned = !it.pinned) else it
    })

    fun clearUnpinned() = save(_items.value.filter { it.pinned })

    private fun parse(raw: String?): List<ClipItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                ClipItem(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    text = o.optString("text"),
                    pinned = o.optBoolean("pinned"),
                    createdAt = o.optLong("created"),
                )
            }.filter { it.text.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun save(list: List<ClipItem>) {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(JSONObject().put("id", c.id).put("text", c.text)
                .put("pinned", c.pinned).put("created", c.createdAt))
        }
        prefs.edit().putString("clips_json", arr.toString()).apply()
        _items.value = list
    }
}
