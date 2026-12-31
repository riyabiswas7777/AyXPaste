package ayx.paste

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Bg = Color(0xFF000000)
private val CardBg = Color(0xFF0D0D0F)
private val CardBg2 = Color(0xFF16161A)
private val Border = Color(0xFF26262C)
private val TextMain = Color(0xFFF5F5F7)
private val TextMuted = Color(0xFF9A9AA3)
private val Accent = Color(0xFF8B7CFF)
private val Good = Color(0xFF3DD68C)

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SnippetStore.init(this)
        ClipboardStore.init(this)
        ApiSettings.init(this)
        WatchTimeManager.init(this)
        runCatching {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                CoroutineScope(Dispatchers.IO).launch { WatchTimeManager.updateFcmToken(token) }
            }
        }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = Bg, surface = CardBg, primary = Accent,
                    onBackground = TextMain, onSurface = TextMain,
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = Bg) {
                    AyXPasteApp(resumeTick)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        ClipboardStore.capture(this)
        CoroutineScope(Dispatchers.IO).launch { WatchTimeManager.sync() }
    }
}

// ---------- shared bits ----------

/** Press-scale spring on every tappable surface. */
@Composable
private fun Modifier.pressClickable(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "pressScale",
    )
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
}

@Composable
private fun PillButton(
    text: String,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> CardBg2
        filled -> Accent
        else -> CardBg2
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, if (filled && enabled) Accent else Border, RoundedCornerShape(50))
            .pressClickable { if (enabled) onClick() }
            .padding(horizontal = 20.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (filled && enabled) Color.White else TextMain,
            fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
        )
    }
}

@Composable
private fun PasteCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var m = modifier
        .clip(RoundedCornerShape(24.dp))
        .background(CardBg)
        .border(1.dp, Border, RoundedCornerShape(24.dp))
    if (onClick != null) m = m.pressClickable(onClick)
    Box(modifier = m.padding(16.dp)) { content() }
}

@Composable
private fun StaggerItem(index: Int, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index.coerceAtMost(10) * 35).toLong())
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
            slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 3 },
    ) { content() }
}

@Composable
private fun PasteField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    password: Boolean = false,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { if (placeholder.isNotEmpty()) Text(placeholder) },
        singleLine = singleLine,
        minLines = minLines,
        visualTransformation = if (password) PasswordVisualTransformation()
            else VisualTransformation.None,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TextMain, unfocusedTextColor = TextMain,
            focusedBorderColor = Accent, unfocusedBorderColor = Border,
            cursorColor = Accent,
            focusedContainerColor = CardBg, unfocusedContainerColor = CardBg,
            focusedLabelColor = TextMuted, unfocusedLabelColor = TextMuted,
            focusedPlaceholderColor = TextMuted, unfocusedPlaceholderColor = TextMuted,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) Accent else CardBg2, label = "chip")
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, if (selected) Accent else Border, RoundedCornerShape(50))
            .pressClickable(onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, color = if (selected) Color.White else TextMuted,
            fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
    ).orEmpty()
    return enabled.split(':').any {
        it.equals("${context.packageName}/${PasteAccessibilityService::class.java.name}", true) ||
            it.equals("${context.packageName}/.PasteAccessibilityService", true)
    }
}

// ---------- app shell ----------

private enum class Tab(val label: String) {
    SNIPPETS("Snippets"), CLIPBOARD("Clipboard"), AI("AI / API"), SETTINGS("Settings")
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun AyXPasteApp(resumeTick: Int) {
    val context = LocalContext.current
    val watch by WatchTimeManager.state.collectAsState()
    var tab by remember { mutableStateOf(Tab.SNIPPETS) }
    val scope = rememberCoroutineScope()
    var watchBusy by remember { mutableStateOf(false) }
    var watchMsg by remember { mutableStateOf("") }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        WatchTimeManager.sync()
    }
    // 60s server sync + 1s countdown tick (server offset, no clock spoof).
    LaunchedEffect(Unit) { while (true) { delay(60_000); WatchTimeManager.sync() } }
    LaunchedEffect(Unit) { while (true) { delay(1_000); WatchTimeManager.tick() } }

    fun startWatch() {
        if (watchBusy) return
        watchBusy = true
        watchMsg = "Starting ad session..."
        scope.launch {
            val previousExpiry = watch.expiresAtMs
            val session = WatchTimeManager.startAd()
            if (session == null) {
                watchMsg = "Could not start ad. Check internet and try again."
                watchBusy = false
                return@launch
            }
            // TODO(ad-sdk): wire the rewarded ad SDK here. Show the rewarded
            // ad for session.adUnitId / session.provider, pass
            // session.adSessionId + session.nonce as the SSV custom data so
            // the server callback can credit rewardMinutes. On ad close,
            // fall through to awaitUnlock() below. Until the SDK is wired,
            // a campaign URL (if the backend sends one) opens in the browser
            // as the fallback.
            if (session.campaignUrl.isNotBlank()) {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(session.campaignUrl))
                    )
                }
                watchMsg = "Ad opened. Waiting for verification..."
            } else {
                watchMsg = "Waiting for ad verification..."
            }
            val unlocked = WatchTimeManager.awaitUnlock(previousExpiry)
            watchMsg = if (unlocked) {
                "Unlocked. +${WatchTimeManager.formatMinutes(session.rewardMinutes)} added."
            } else {
                "Verification pending. If you finished the ad, tap Sync in a moment."
            }
            watchBusy = false
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Bg)) {
        Header(watch)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                !watch.synced && watch.isLocked -> SyncScreen(
                    busy = watchBusy,
                    onRetry = { scope.launch { WatchTimeManager.sync() } },
                )
                watch.isLocked -> LockScreen(
                    watch = watch, busy = watchBusy, message = watchMsg,
                    onWatch = { startWatch() },
                    onSync = { scope.launch { WatchTimeManager.sync() } },
                )
                else -> AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                            slideInHorizontally(
                                spring(stiffness = Spring.StiffnessMediumLow)
                            ) { it / 6 }) togetherWith
                            (fadeOut(spring(stiffness = Spring.StiffnessMediumLow)) +
                                slideOutHorizontally(
                                    spring(stiffness = Spring.StiffnessMediumLow)
                                ) { -it / 6 })
                    },
                    label = "tab",
                ) { current ->
                    when (current) {
                        Tab.SNIPPETS -> SnippetsScreen(resumeTick)
                        Tab.CLIPBOARD -> ClipboardScreen()
                        Tab.AI -> AiScreen()
                        Tab.SETTINGS -> SettingsScreen(
                            resumeTick = resumeTick, watch = watch,
                            watchBusy = watchBusy, watchMsg = watchMsg,
                            onWatch = { startWatch() },
                            onSync = { scope.launch { WatchTimeManager.sync() } },
                        )
                    }
                }
            }
        }
        if (watch.synced && !watch.isLocked) {
            BottomNav(tab) { tab = it }
        }
    }
}

@Composable
private fun Header(watch: WatchState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .height(50.dp)
            .clip(RoundedCornerShape(25.dp))
            .background(CardBg)
            .border(1.dp, Border, RoundedCornerShape(25.dp))
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(10.dp).clip(CircleShape)
                .background(if (watch.isLocked) Color(0xFFFF5C5C) else Good)
        )
        Spacer(Modifier.width(10.dp))
        Text("AyX Paste", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier.clip(RoundedCornerShape(50)).background(CardBg2)
                .border(1.dp, Border, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                if (!watch.synced && watch.isLocked) "Checking..."
                else WatchTimeManager.formatRemaining(watch.remainingSeconds),
                color = if (watch.isLocked) Color(0xFFFF5C5C) else Good,
                fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun BottomNav(current: Tab, onSelect: (Tab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(CardBg)
            .border(1.dp, Border, RoundedCornerShape(28.dp))
            .padding(6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Tab.values().forEach { t ->
            val selected = t == current
            val bg by animateColorAsState(if (selected) Accent else Color.Transparent, label = "nav")
            Box(
                modifier = Modifier.weight(1f)
                    .clip(RoundedCornerShape(22.dp))
                    .background(bg)
                    .pressClickable { onSelect(t) }
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(t.label, color = if (selected) Color.White else TextMuted,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SyncScreen(busy: Boolean, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Checking watch time...", color = TextMain,
            fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text(
            "First install gets ${WatchTimeManager.formatMinutes(WatchTimeManager.DEFAULT_FREE_TRIAL_MINUTES)} free. " +
                "Internet is needed once to activate.",
            color = TextMuted, fontSize = 14.sp,
        )
        Spacer(Modifier.height(22.dp))
        PillButton(if (busy) "Please wait..." else "Retry", enabled = !busy, onClick = onRetry)
    }
}

@Composable
private fun LockScreen(
    watch: WatchState, busy: Boolean, message: String,
    onWatch: () -> Unit, onSync: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("AyX Paste", color = TextMain, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("by imayx", color = TextMuted, fontSize = 14.sp)
        Spacer(Modifier.height(34.dp))
        PasteCard(modifier = Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Watch 1 ad to unlock ${WatchTimeManager.formatMinutes(watch.rewardMinutesPerAd)}",
                    color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Snippets, clipboard history and AI triggers unlock " +
                        "after the ad is verified.",
                    color = TextMuted, fontSize = 14.sp,
                )
                if (message.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(message, color = Accent, fontSize = 14.sp)
                }
                Spacer(Modifier.height(20.dp))
                PillButton(
                    if (busy) "Waiting for verification..." else "Watch Ad",
                    modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = onWatch,
                )
                Spacer(Modifier.height(10.dp))
                PillButton("Sync", modifier = Modifier.fillMaxWidth(),
                    filled = false, enabled = !busy, onClick = onSync)
            }
        }
    }
}

// ---------- Snippets ----------

@Composable
private fun SnippetsScreen(resumeTick: Int) {
    val context = LocalContext.current
    val snippets by SnippetStore.snippets.collectAsState()
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("All") }
    var editing by remember { mutableStateOf<Snippet?>(null) }
    val accessibilityOn = remember(resumeTick) { isAccessibilityEnabled(context) }

    val categories = listOf("All") + snippets.map { it.category }.distinct().sorted()
    val filtered = snippets
        .filter { category == "All" || it.category == category }
        .filter {
            query.isBlank() || it.trigger.contains(query, true) ||
                it.expansion.contains(query, true) || it.category.contains(query, true)
        }
        .sortedWith(compareByDescending<Snippet> { it.pinned }
            .thenByDescending { it.usageCount }.thenByDescending { it.updatedAt })

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!accessibilityOn) {
                item {
                    PasteCard(modifier = Modifier.fillMaxWidth()) {
                        Column {
                            Text("Turn on the expander", color = TextMain,
                                fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Enable AyX Paste in Accessibility settings so " +
                                    ".upi style triggers work in every app.",
                                color = TextMuted, fontSize = 14.sp,
                            )
                            Spacer(Modifier.height(14.dp))
                            PillButton("Open Accessibility Settings") {
                                context.startActivity(
                                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                )
                            }
                        }
                    }
                }
            }
            item {
                PasteField("Search snippets", query, { query = it },
                    placeholder = "trigger, text or category")
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories) { c ->
                        Chip(c, category == c) { category = c }
                    }
                }
            }
            item {
                PillButton("+ New Snippet", modifier = Modifier.fillMaxWidth()) {
                    editing = Snippet(trigger = "", expansion = "")
                }
            }
            if (filtered.isEmpty()) {
                item {
                    Text("No snippets found.", color = TextMuted,
                        modifier = Modifier.padding(vertical = 20.dp))
                }
            }
            itemsIndexed(filtered, key = { _, s -> s.id }) { index, snippet ->
                StaggerItem(index) {
                    PasteCard(modifier = Modifier.fillMaxWidth(),
                        onClick = { editing = snippet }) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.clip(RoundedCornerShape(50))
                                        .background(CardBg2)
                                        .border(1.dp, Border, RoundedCornerShape(50))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(snippet.trigger, color = Accent,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                                Spacer(Modifier.width(10.dp))
                                Text(snippet.category, color = TextMuted, fontSize = 12.sp)
                                Spacer(Modifier.weight(1f))
                                Text(if (snippet.pinned) "Pinned" else "Pin",
                                    color = if (snippet.pinned) Accent else TextMuted,
                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.pressClickable {
                                        SnippetStore.togglePin(snippet.id)
                                    }.padding(6.dp))
                                Text("Delete", color = Color(0xFFFF5C5C), fontSize = 13.sp,
                                    modifier = Modifier.pressClickable {
                                        SnippetStore.delete(snippet.id)
                                        toast(context, "Deleted ${snippet.trigger}")
                                    }.padding(6.dp))
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(snippet.expansion, color = TextMain, fontSize = 15.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            Text("Used ${snippet.usageCount} times  •  tap to edit",
                                color = TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }

        AnimatedVisibility(
            visible = editing != null,
            enter = fadeIn() + slideInVertically(
                spring(stiffness = Spring.StiffnessMediumLow)) { it },
            exit = fadeOut() + slideOutVertically(
                spring(stiffness = Spring.StiffnessMediumLow)) { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            editing?.let { snippet ->
                SnippetEditor(
                    initial = snippet,
                    onDismiss = { editing = null },
                    onSave = { saved ->
                        val trigger = SnippetStore.normalizeTrigger(saved.trigger)
                        when {
                            trigger.length < 2 ->
                                toast(context, "Trigger too short, e.g. .upi")
                            saved.expansion.isBlank() ->
                                toast(context, "Expansion text is empty")
                            snippets.any { it.id != saved.id && it.trigger == trigger } ->
                                toast(context, "$trigger already exists")
                            else -> {
                                SnippetStore.upsert(saved)
                                editing = null
                                toast(context, "Saved $trigger")
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun SnippetEditor(
    initial: Snippet, onDismiss: () -> Unit, onSave: (Snippet) -> Unit,
) {
    var trigger by remember(initial.id) { mutableStateOf(initial.trigger) }
    var expansion by remember(initial.id) { mutableStateOf(initial.expansion) }
    var category by remember(initial.id) { mutableStateOf(initial.category) }
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xAA000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(CardBg)
                .border(1.dp, Border, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null, onClick = {},
                )
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(if (initial.trigger.isEmpty()) "New Snippet" else "Edit Snippet",
                color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            PasteField("Trigger", trigger, { trigger = it }, placeholder = ".upi or ,upi")
            Spacer(Modifier.height(12.dp))
            PasteField("Expansion", expansion, { expansion = it },
                placeholder = "Text that replaces the trigger",
                singleLine = false, minLines = 3)
            Spacer(Modifier.height(8.dp))
            Text("Variables: {date}  {time}  {day}  {clipboard}",
                color = TextMuted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            PasteField("Category", category, { category = it }, placeholder = "General")
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Cancel", modifier = Modifier.weight(1f),
                    filled = false, onClick = onDismiss)
                PillButton("Save", modifier = Modifier.weight(1f)) {
                    onSave(initial.copy(trigger = trigger, expansion = expansion,
                        category = category))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------- Clipboard ----------

@Composable
private fun ClipboardScreen() {
    val context = LocalContext.current
    val clips by ClipboardStore.items.collectAsState()
    var query by remember { mutableStateOf("") }
    val filtered = clips
        .filter { query.isBlank() || it.text.contains(query, true) }
        .sortedWith(compareByDescending<ClipItem> { it.pinned }
            .thenByDescending { it.createdAt })
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            PasteField("Search clipboard", query, { query = it },
                placeholder = "Search copied text")
        }
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("${clips.size} saved  •  tap to copy", color = TextMuted, fontSize = 13.sp)
                Text("Clear unpinned", color = Color(0xFFFF5C5C), fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.pressClickable {
                        ClipboardStore.clearUnpinned()
                        toast(context, "Cleared")
                    }.padding(6.dp))
            }
        }
        if (filtered.isEmpty()) {
            item {
                PasteCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Nothing here yet. Copy text in any app while the " +
                            "AyX Paste accessibility service is on, or copy " +
                            "something and open this tab.",
                        color = TextMuted, fontSize = 14.sp,
                    )
                }
            }
        }
        itemsIndexed(filtered, key = { _, c -> c.id }) { index, clip ->
            StaggerItem(index) {
                PasteCard(modifier = Modifier.fillMaxWidth(), onClick = {
                    SnippetStore.copyToClipboard(context, clip.text)
                    toast(context, "Copied")
                }) {
                    Column {
                        Text(clip.text, color = TextMain, fontSize = 15.sp,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(fmt.format(Date(clip.createdAt)),
                                color = TextMuted, fontSize = 12.sp)
                            Spacer(Modifier.weight(1f))
                            Text(if (clip.pinned) "Pinned" else "Pin",
                                color = if (clip.pinned) Accent else TextMuted,
                                fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.pressClickable {
                                    ClipboardStore.togglePin(clip.id)
                                }.padding(6.dp))
                            Text("Delete", color = Color(0xFFFF5C5C), fontSize = 13.sp,
                                modifier = Modifier.pressClickable {
                                    ClipboardStore.delete(clip.id)
                                }.padding(6.dp))
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

// ---------- AI / API ----------

@Composable
private fun AiScreen() {
    val context = LocalContext.current
    val saved by ApiSettings.config.collectAsState()
    var provider by remember(saved.provider) { mutableStateOf(saved.provider) }
    var apiKey by remember(saved.apiKey) { mutableStateOf(saved.apiKey) }
    var baseUrl by remember(saved.baseUrl) { mutableStateOf(saved.baseUrl) }
    var model by remember(saved.model) { mutableStateOf(saved.model) }
    var showKey by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PasteCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("AI triggers", color = TextMain,
                    fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.height(10.dp))
                AiMode.values().forEach { mode ->
                    Row(modifier = Modifier.padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(mode.trigger, color = Accent,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Spacer(Modifier.width(14.dp))
                        Text(
                            when (mode) {
                                AiMode.IMPROVE -> "Improve the text before it"
                                AiMode.ENGLISH -> "Rewrite in English"
                                AiMode.ROMAN_HINGLISH -> "Rewrite in Roman Hinglish"
                            },
                            color = TextMain, fontSize = 14.sp,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Type your text in any app, then add the trigger at the " +
                        "end. Example: kal meeting hai ..ea",
                    color = TextMuted, fontSize = 13.sp,
                )
            }
        }

        PasteCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("Your API key", color = TextMain,
                    fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "AI runs on your own key, so it costs you only your " +
                        "provider usage. The key is stored encrypted on this phone.",
                    color = TextMuted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Groq", provider == "Groq") {
                        provider = "Groq"
                        baseUrl = ApiSettings.GROQ_BASE
                        model = ApiSettings.GROQ_MODEL
                    }
                    Chip("OpenAI", provider == "OpenAI") {
                        provider = "OpenAI"
                        baseUrl = ApiSettings.OPENAI_BASE
                        model = ApiSettings.OPENAI_MODEL
                    }
                    Chip("Custom", provider == "Custom") { provider = "Custom" }
                }
                Spacer(Modifier.height(14.dp))
                PasteField("API key", apiKey, { apiKey = it },
                    placeholder = "Paste your key", password = !showKey)
                Text(if (showKey) "Hide key" else "Show key", color = Accent,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.pressClickable { showKey = !showKey }
                        .padding(vertical = 8.dp))
                PasteField("Base URL (OpenAI-compatible)", baseUrl, { baseUrl = it },
                    placeholder = ApiSettings.GROQ_BASE)
                Spacer(Modifier.height(12.dp))
                PasteField("Model", model, { model = it },
                    placeholder = ApiSettings.GROQ_MODEL)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Save", modifier = Modifier.weight(1f)) {
                        ApiSettings.save(ApiConfig(apiKey, baseUrl, model, provider))
                        toast(context, "API settings saved")
                    }
                    PillButton(if (testing) "Testing..." else "Test",
                        modifier = Modifier.weight(1f), filled = false,
                        enabled = !testing) {
                        ApiSettings.save(ApiConfig(apiKey, baseUrl, model, provider))
                        testing = true
                        testResult = ""
                        scope.launch {
                            testResult = runCatching {
                                AiClient.transform(AiMode.ENGLISH, "kal meeting hai, time par aa jana")
                            }.getOrElse { "Failed: ${it.message ?: "unknown error"}" }
                            testing = false
                        }
                    }
                }
                if (testResult.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text(testResult, color = TextMain, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Groq key: console.groq.com > API Keys. " +
                        "OpenAI key: platform.openai.com > API keys.",
                    color = TextMuted, fontSize = 12.sp,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ---------- Settings / About ----------

@Composable
private fun SettingsScreen(
    resumeTick: Int, watch: WatchState, watchBusy: Boolean, watchMsg: String,
    onWatch: () -> Unit, onSync: () -> Unit,
) {
    val context = LocalContext.current
    val accessibilityOn = remember(resumeTick) { isAccessibilityEnabled(context) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PasteCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Expander service", color = TextMain,
                        fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.weight(1f))
                    Text(if (accessibilityOn) "ON" else "OFF",
                        color = if (accessibilityOn) Good else Color(0xFFFF5C5C),
                        fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Accessibility > Installed apps > AyX Paste Expander > On. " +
                        "Password fields are never read or changed.",
                    color = TextMuted, fontSize = 14.sp,
                )
                Spacer(Modifier.height(14.dp))
                PillButton("Open Accessibility Settings",
                    modifier = Modifier.fillMaxWidth(), filled = !accessibilityOn) {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                Spacer(Modifier.height(10.dp))
                PillButton("Notification Permission",
                    modifier = Modifier.fillMaxWidth(), filled = false) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    } else {
                        toast(context, "Not needed on this Android version")
                    }
                }
            }
        }

        PasteCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("Watch time", color = TextMain,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Remaining: ${WatchTimeManager.formatRemaining(watch.remainingSeconds)}\n" +
                        "1 ad = ${WatchTimeManager.formatMinutes(watch.rewardMinutesPerAd)}  •  " +
                        "First install free: ${WatchTimeManager.formatMinutes(watch.freeTrialMinutes)}",
                    color = TextMuted, fontSize = 14.sp,
                )
                if (watchMsg.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(watchMsg, color = Accent, fontSize = 14.sp)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton(
                        if (watchBusy) "Waiting..." else
                            "Watch Ad (+${WatchTimeManager.formatMinutes(watch.rewardMinutesPerAd)})",
                        modifier = Modifier.weight(1f), enabled = !watchBusy,
                        onClick = onWatch,
                    )
                    PillButton("Sync", modifier = Modifier.weight(1f),
                        filled = false, enabled = !watchBusy, onClick = onSync)
                }
            }
        }

        PasteCard(modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("How triggers work", color = TextMain,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    ".upi / ,upi - your snippets, longest trigger wins\n" +
                        "..ai - improve text   ..ea - English   ..ra - Roman Hinglish\n" +
                        "Variables: {date} {time} {day} {clipboard}",
                    color = TextMuted, fontSize = 14.sp,
                )
            }
        }

        PasteCard(modifier = Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()) {
                Text("AyX Paste", color = TextMain,
                    fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("by imayx", color = TextMuted, fontSize = 14.sp)
                Text("Version 1.0.0", color = TextMuted, fontSize = 13.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
