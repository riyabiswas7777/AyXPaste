package ayx.paste

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Text expander + AI triggers in any app's text field.
 *
 * - Snippet triggers (.upi, ,upi, ...) replace themselves with the
 *   expansion. Longest matching trigger wins.
 * - AI triggers ..ai / ..ea / ..ra send the text before the trigger to
 *   the user's own API and replace it with the result.
 * - Password fields are never touched.
 * - When watch time is locked, expansion pauses (open the app to unlock).
 */
class PasteAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())

    // Loop guard: ignore the text-changed event caused by our own replace.
    @Volatile private var lastSetText: String? = null
    @Volatile private var lastSetAt: Long = 0
    @Volatile private var aiBusy = false
    @Volatile private var lastLockedToastAt: Long = 0
    @Volatile private var lastNoKeyToastAt: Long = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        SnippetStore.init(this)
        ClipboardStore.init(this)
        ApiSettings.init(this)
        WatchTimeManager.init(this)
        scope.launch { WatchTimeManager.sync() }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) return
        if (event.packageName?.toString() == packageName) return // our own fields
        val source = event.source ?: return
        if (source.isPassword) return
        val text = source.text?.toString() ?: return
        if (text.isEmpty()) return
        if (text == lastSetText && System.currentTimeMillis() - lastSetAt < 1_500) return

        // Watch-time gate (server expiry + offset; no local credit).
        WatchTimeManager.tick()
        if (WatchTimeManager.state.value.isLocked) {
            val now = System.currentTimeMillis()
            val looksLikeTrigger = AiMode.fromSuffix(text) != null ||
                SnippetStore.matchSuffix(text) != null
            if (looksLikeTrigger && now - lastLockedToastAt > 60_000) {
                lastLockedToastAt = now
                toast("AyX Paste locked - open the app and watch 1 ad to unlock.")
                scope.launch { WatchTimeManager.sync() }
            }
            return
        }

        // AI triggers first (..ai would otherwise look like a snippet).
        val aiMode = AiMode.fromSuffix(text)
        if (aiMode != null) {
            handleAi(source, text, aiMode)
            return
        }

        val match = SnippetStore.matchSuffix(text) ?: return
        val (snippet, trailing) = match
        val prefix = text.dropLast(snippet.trigger.length + trailing.length)
        val expansion = SnippetStore.expandVariables(this, snippet.expansion)
        val newText = prefix + expansion + trailing
        if (setNodeText(source, newText)) {
            SnippetStore.recordUse(snippet.id)
        }
    }

    private fun handleAi(source: AccessibilityNodeInfo, text: String, mode: AiMode) {
        if (aiBusy) return
        val input = text.dropLast(mode.trigger.length).trim()
        if (input.isEmpty()) {
            toast("Type some text first, then ${mode.trigger}")
            return
        }
        if (!ApiSettings.config.value.hasKey) {
            val now = System.currentTimeMillis()
            if (now - lastNoKeyToastAt > 30_000) {
                lastNoKeyToastAt = now
                toast("Add your API key in AyX Paste > AI/API to use ${mode.trigger}")
            }
            return
        }
        aiBusy = true
        toast("AyX Paste: ${mode.label}...")
        val originalText = text
        scope.launch {
            try {
                val result = AiClient.transform(mode, input)
                // Only replace if the field still holds the original text
                // (user may have kept typing / switched apps meanwhile).
                val current = runCatching {
                    source.refresh()
                    source.text?.toString()
                }.getOrNull()
                if (current == originalText) {
                    if (!setNodeText(source, result)) {
                        SnippetStore.copyToClipboard(this@PasteAccessibilityService, result)
                        toast("Could not replace text - result copied to clipboard.")
                    }
                } else {
                    SnippetStore.copyToClipboard(this@PasteAccessibilityService, result)
                    toast("Text changed meanwhile - result copied to clipboard.")
                }
            } catch (e: Exception) {
                toast("AyX Paste AI failed: ${e.message ?: "unknown error"}")
            } finally {
                aiBusy = false
            }
        }
    }

    private fun setNodeText(node: AccessibilityNodeInfo, newText: String): Boolean {
        lastSetText = newText
        lastSetAt = System.currentTimeMillis()
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (ok) {
            val sel = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newText.length)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newText.length)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
        }
        return ok
    }

    private fun toast(message: String) {
        mainHandler.post { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
    }
}
