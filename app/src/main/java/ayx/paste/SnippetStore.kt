package ayx.paste

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class Snippet(
    val id: String = UUID.randomUUID().toString(),
    val trigger: String,
    val expansion: String,
    val category: String = "General",
    val pinned: Boolean = false,
    val usageCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Snippets persisted as JSON in SharedPreferences. Triggers use a leading
 * '.' or ',' (e.g. .upi and ,upi are separate triggers). When several
 * triggers match the end of the typed text, the longest one wins.
 */
object SnippetStore {
    private lateinit var prefs: SharedPreferences
    private val _snippets = MutableStateFlow<List<Snippet>>(emptyList())
    val snippets: StateFlow<List<Snippet>> = _snippets

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext
            .getSharedPreferences("ayx_paste_snippets", Context.MODE_PRIVATE)
        val raw = prefs.getString("snippets_json", null)
        _snippets.value = if (raw.isNullOrBlank()) defaults().also { save(it) } else parse(raw)
    }

    private fun defaults(): List<Snippet> = listOf(
        Snippet(trigger = ".upi", expansion = "yourname@upi", category = "Payment", pinned = true),
        Snippet(trigger = ",upi", expansion = "yourname@upi", category = "Payment"),
        Snippet(trigger = ".name", expansion = "Your Name", category = "Personal"),
        Snippet(trigger = ".addr", expansion = "Your full address here", category = "Personal"),
        Snippet(trigger = ".thanks", expansion = "Thank you so much!", category = "Replies"),
        Snippet(trigger = ".today", expansion = "Today is {day}, {date}. Time: {time}", category = "General"),
    )

    private fun parse(raw: String): List<Snippet> = runCatching {
        val arr = JSONArray(raw)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Snippet(
                id = o.optString("id", UUID.randomUUID().toString()),
                trigger = o.optString("trigger"),
                expansion = o.optString("expansion"),
                category = o.optString("category", "General").ifBlank { "General" },
                pinned = o.optBoolean("pinned"),
                usageCount = o.optInt("usage"),
                updatedAt = o.optLong("updated"),
            )
        }.filter { it.trigger.isNotBlank() }
    }.getOrDefault(emptyList())

    private fun save(list: List<Snippet>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject()
                .put("id", s.id).put("trigger", s.trigger).put("expansion", s.expansion)
                .put("category", s.category).put("pinned", s.pinned)
                .put("usage", s.usageCount).put("updated", s.updatedAt))
        }
        prefs.edit().putString("snippets_json", arr.toString()).apply()
        _snippets.value = list
    }

    /** Normalises a user-typed trigger: adds '.' prefix if missing, no spaces. */
    fun normalizeTrigger(raw: String): String {
        val t = raw.trim().lowercase(Locale.ROOT).replace(" ", "")
        if (t.isEmpty()) return ""
        return if (t.startsWith(".") || t.startsWith(",")) t else ".$t"
    }

    fun upsert(snippet: Snippet) {
        val clean = snippet.copy(
            trigger = normalizeTrigger(snippet.trigger),
            category = snippet.category.trim().ifBlank { "General" },
            updatedAt = System.currentTimeMillis(),
        )
        val list = _snippets.value.toMutableList()
        val idx = list.indexOfFirst { it.id == clean.id }
        if (idx >= 0) list[idx] = clean else list.add(0, clean)
        save(list)
    }

    fun delete(id: String) = save(_snippets.value.filterNot { it.id == id })

    fun togglePin(id: String) = save(_snippets.value.map {
        if (it.id == id) it.copy(pinned = !it.pinned) else it
    })

    fun recordUse(id: String) = save(_snippets.value.map {
        if (it.id == id) it.copy(usageCount = it.usageCount + 1) else it
    })

    /**
     * Finds the longest snippet trigger the text ends with (optionally
     * followed by one trailing space). Returns snippet + trailing suffix.
     */
    fun matchSuffix(text: String): Pair<Snippet, String>? {
        val lower = text.lowercase(Locale.ROOT)
        return _snippets.value
            .mapNotNull { s ->
                when {
                    lower.endsWith(s.trigger) -> s to ""
                    lower.endsWith(s.trigger + " ") -> s to " "
                    else -> null
                }
            }
            .maxByOrNull { it.first.trigger.length }
    }

    /** Expands {date} {time} {day} {clipboard} variables. */
    fun expandVariables(context: Context, text: String): String {
        val now = Date()
        var out = text
            .replace("{date}", SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(now))
            .replace("{time}", SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now))
            .replace("{day}", SimpleDateFormat("EEEE", Locale.getDefault()).format(now))
        if (out.contains("{clipboard}")) {
            val clip = runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            }.getOrDefault("")
            out = out.replace("{clipboard}", clip)
        }
        return out
    }

    fun copyToClipboard(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("AyX Paste", text))
    }
}
