# AyX Paste

Text expander + clipboard history + AI rewrite triggers for Android.
AMOLED black, by **imayx**. Package `ayx.paste`, version 1.0.0 (code 1).

## Features

- **Text expander** — AccessibilityService watches text fields in any app.
  Type a trigger like `.upi` or `,upi` and it is replaced by your snippet.
  Longest matching trigger wins. Password fields are never touched.
  Variables inside expansions: `{date}` `{time}` `{day}` `{clipboard}`.
  Snippets persist as JSON in SharedPreferences; sample snippets are
  seeded on first launch (generic placeholders only — edit them).
- **AI triggers** — type text, then add a trigger at the end:
  - `..ai` improve (grammar/clarity, same language)
  - `..ea` rewrite in English
  - `..ra` rewrite in Roman Hinglish

  The text before the trigger is sent to the API and replaced by the
  result. If the field changed meanwhile, the result is copied to the
  clipboard instead.
- **Snippet manager** — list, add/edit/delete, search, pin, usage count,
  simple categories.
- **Clipboard history** — last 200 copies, search, pin/delete, tap to
  copy. Note: Android 10+ only lets the focused app / keyboard /
  accessibility service read the clipboard, so capture works while
  AyX Paste is in the foreground or its accessibility service is on.
- **Watch-time unlock (ads)** — server-verified, same backend as ReelX
  (`https://imayx.in/api/v1`: `device/register`, `watch/status`,
  `ads/start`, poll unlock). The client never credits time locally;
  countdown uses server expiry + server-clock offset, so changing the
  phone clock does not unlock. Sync every 60s and on resume.
  - First install: **1 hr 30 min free** (`free_trial_minutes = 90`)
  - Per ad: **2 hours** (`reward_minutes_per_ad = 120`)
  - Locked: AMOLED lock screen, "Watch 1 ad to unlock 2 hr"
    (label comes from the backend reward value), remaining-time pill
    in the header. Expansion pauses while locked.

## Backend settings — action needed

Client defaults/display fallbacks are 90 / 120, but the server is the
source of truth. If the backend still has the ReelX values (60/60),
set in the admin panel (ReelX watch-time settings) for AyX Paste:

- `free_trial_minutes = 90`
- `reward_minutes_per_ad = 120`

The register call sends `"app": "ayx_paste"` so a separate settings row
per app can be added later; until then both apps share the settings.

## Ad SDK — TODO

Rewarded-ad SDK is not wired yet. The exact spot is marked
`TODO(ad-sdk)` in `MainActivity.kt` (`startWatch()`): show the rewarded
ad for `session.adUnitId` / `session.provider`, pass
`session.adSessionId` + `session.nonce` as SSV custom data, then the
existing `awaitUnlock()` poll picks up the server credit. Until then,
if the backend returns a `campaignUrl`, it opens in the browser as the
fallback.

## API key guide (user's own key, zero cost to us)

AI/API tab → pick provider → paste key → Save → Test.

- **Groq (default)** — key from console.groq.com → API Keys.
  Base URL `https://api.groq.com/openai/v1`, model
  `llama-3.3-70b-versatile`.
- **OpenAI** — key from platform.openai.com → API keys.
  Base URL `https://api.openai.com/v1`, model `gpt-4o-mini`.
- **Custom** — any OpenAI-compatible base URL + model.

The key is stored in EncryptedSharedPreferences on the phone only.
No key → AI triggers show a toast pointing to AI/API settings.

## Setup

1. Build/install (Android Studio or `./gradlew assembleDebug`).
2. Open the app once (registers device, starts the free trial).
3. Enable the expander: Settings → Accessibility → Installed apps →
   **AyX Paste Expander** → On.
4. Edit the sample snippets (`.upi`, `.name`, `.addr`, ...).
5. Optional: add an API key in the AI/API tab for `..ai` / `..ea` / `..ra`.

## Build baseline

- Gradle 8.9 wrapper, AGP 8.7.3, Kotlin 1.9.24, Compose Compiler 1.5.14
  (`kotlinCompilerExtensionVersion`), Compose BOM 2024.09.00,
  `com.google.android.material:material:1.12.0`
- `.kts` build files only; compileSdk/targetSdk 34, minSdk 24
- `values/themes.xml` + `values-night/themes.xml`, `AppTheme` parent
  `android:Theme.Material.Light.NoActionBar`, manifest `@style/AppTheme`
- FCM (`PasteMessagingService`, "Watch Time Unlocked" notification)
  compiles without `google-services.json`; push delivery needs the
  google-services plugin + json from the real Firebase project.
  Unlock works via poll-after-ad-close without FCM.

## Known limits

- Some apps use custom text fields that accessibility cannot set text
  on; AI results then fall back to clipboard copy.
- Clipboard capture is limited by Android 10+ background rules (above).
- Kotlin compile was not run on the authoring machine (no Java/Android
  SDK there); XML and brace-balance checks were run instead.
