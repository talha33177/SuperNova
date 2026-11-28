# SuperNova: Implementation Plan

SuperNova, or **Nova** for short, is a personal, hands-free voice assistant for Android. You talk to her through your helmet while riding, your earbuds while walking, or just the phone at home. She works with the phone locked in your pocket, and she costs nothing to build or run.

- **Status:** draft, 2026-11-24 (updated: works with any Bluetooth headset; the app learns each headset's buttons). A few choices depend on your answers in [§15](#15-open-questions).
- **Name:** SuperNova. You call her **Nova** (see [Meet Nova](#meet-nova)).

---

## 1. Key decisions

| Question | Decision | Why |
|---|---|---|
| Backend: Firebase or Supabase? | **Neither. The app has no backend.** | Everything happens on the phone, and the phone calls the AI provider directly with your key. A server would add delay, one more thing that can break, and another set of free-tier limits, without giving anything back. |
| App technology | **Native Android: Kotlin + Jetpack Compose** | Most of this app uses deep Android features: the lock-screen assistant, Bluetooth audio, calls, notifications and a background service. Flutter or React Native would still need native Kotlin code for all of that. |
| Working while locked | **Make it the phone's default digital assistant**, plus a "Nova mode" foreground service | This is the official way assistants run on the lock screen. Android gives the default assistant extra rights to use the mic and show its UI while the phone is locked. |
| How you start it | **Say "Hey Nova"**, or use a short press pattern on the headset's main button (for example 2 or 3 quick presses), learned for each headset by a one-time setup wizard | "Hey Nova" needs no button and works with any headset or the phone's own mic. Through a Bluetooth headset's mic, music plays in phone-call quality while she listens; through the phone's mic it doesn't (§6). The press pattern keeps full music quality. Button functions differ between brands, so the wizard tests what your headset sends instead of assuming, and never uses long holds, which switch some headsets off. |
| Speech → text | Android's built-in recognizer, with Groq Whisper (free, cloud) and Vosk (offline) as backups | Final choice after testing on your phone in Phase 0 |
| Text → speech | Android `TextToSpeech` | Free, works offline, many languages |
| AI | **Any free API that uses the OpenAI request format** (Groq, Gemini, OpenRouter…). You set it in Settings, and the app switches automatically when one hits its limit. | Free tiers change often, so the app isn't tied to one provider |
| Everyday commands | **Handled on the phone without AI** | Instant, work with no signal, and don't use your free quota |
| Storage | Room (database), DataStore (settings), Android Keystore (encrypts API keys) | All on the phone, all free |
| Build and install | VS Code + Android command-line tools (no Android Studio, no emulator) → USB cable → your phone | Light on your PC's disk and memory. No Play Store account and no fee. |

### Meet Nova

- **Name:** SuperNova. You call her **Nova**.
- **Waking her:** "Hey Nova", "Hi Nova", "OK Nova", or a greeting such as "Good morning Nova" (or your headset press pattern). "Nova" on its own doesn't wake her: one short word triggers by mistake too easily, and "nova" also hides inside words like "Casanova".
- **Her greeting:** if you pause after her name, she answers with a short greeting, picked at random and matched to the time of day: "Hey, SuperNova is here. How can I help?", "Nova is here, how can I help?", "Good morning! Nova here. What do you need?" If you say the request in the same breath ("Hey Nova, call Mom"), she skips the greeting and does it straight away, which is faster on the road.
- **Voice:** a female voice, picked from the phone's free voices in Settings, with a preview.
- **Personality:** friendly, warm and brief. She answers in 1–2 short sentences, because she's talking to you while you ride.

---

## 2. Goals and non-goals

**Goals (v1)**
- Start Nova without touching the phone, even when it's locked, through **any** of these: the helmet headset, normal earbuds (TWS), or no Bluetooth at all (the phone's own mic and speaker). Any brand of headset.
- Call contacts by name ("call Mom", "call Rahim on SIM 2").
- Control music: play, pause, next, previous, volume, "what's playing".
- Read incoming messages aloud and reply by voice.
- Answer general questions with AI in 1–2 short spoken sentences.
- Everyday helpers: time, battery, weather, reminders, notes, sharing your location.
- Zero cost. You can change the AI provider and key in Settings.

**Not in v1**
- iPhone (iOS does not allow this kind of app).
- Publishing on Google Play.
- Pressing buttons inside other apps, for example starting a *new* WhatsApp chat while the phone is locked.

---

## 3. Backend: Firebase vs Supabase vs none

Here is what a backend would normally do, and how the app handles each need without one:

| Need | Needs a server? | Free solution on the phone |
|---|---|---|
| Settings, contact nicknames, notes, reminders, history | No | Room + DataStore |
| Your API keys | No | Encrypted with Android Keystore |
| Talking to the AI | No | The phone calls the provider's API directly |
| Speech → text, text → speech | No | Built into Android |
| Backup | No | Export/import a JSON file. Android's automatic Google Drive backup covers everything except the keys. |
| Several devices or a web dashboard | Yes, but not needed | — |

Having no server is **better here, not just cheaper**:
- **Faster:** the request goes phone → AI provider. With a server it would go phone → server → AI provider, one extra hop for every command.
- **More reliable on the road:** fewer things can fail on a weak mobile signal. Free hosting plans (like Render's free tier) sleep when idle and take time to wake up, which is bad when you say "call Mom".
- **Nothing to host, pay for or keep running.**
- **More private:** contacts stay on the phone. Only what you say, and any messages you ask the AI about, goes to the AI provider.

**If we ever need a backend, use Firebase (free Spark plan), not Supabase:**

| | Firebase Spark (free) | Supabase Free |
|---|---|---|
| Fit for an Android-only app | Native Android SDKs with offline sync built in | Good, but built more for web/SQL apps |
| Goes to sleep? | No | **Yes. Free projects are paused after about a week of low activity.** |
| Useful free extras | Crashlytics (crash reports), FCM (push messages) | Postgres, auth |
| Catch | Cloud Functions need the paid Blaze plan | At most 2 active free projects |

Possible later uses: crash reports from the road (Crashlytics), or syncing two phones. v1 needs neither.

---

## 4. Tech stack

| Area | Choice | Notes |
|---|---|---|
| Language | Kotlin | |
| UI | Jetpack Compose + Material 3 | Only for setup and settings; the assistant itself is voice-only |
| Build | VS Code + Android command-line tools, Gradle (Kotlin DSL), version catalog | Android Studio is optional; it adds visual tools |
| Android versions | minSdk 31 (Android 12), target the latest stable SDK | We lower minSdk if your phone is older |
| Background work | Kotlin Coroutines + Flow | |
| Database | Room | Nicknames, history, notes, reminders |
| Settings | DataStore (Preferences) | |
| API keys | Android Keystore (AES-GCM), encrypted text saved in DataStore | Not `EncryptedSharedPreferences`, which is deprecated. Keys are excluded from backup. |
| HTTP | OkHttp + kotlinx.serialization | One client for every AI provider |
| Speech → text | `SpeechRecognizer`, then Groq Whisper, then Vosk (offline) | All behind one `SpeechToText` interface |
| Detecting when you stop talking (when we record audio ourselves) | `android-vad` library (WebRTC / Silero VAD) | Free, offline |
| Text → speech | `TextToSpeech` | Download offline voices for your languages |
| Audio routing | `BluetoothHeadset.startVoiceRecognition()` / `AudioManager.setCommunicationDevice()` + audio focus | Uses the helmet mic and pauses music while you talk |
| Music | `MediaSessionManager` to control any music app; Media3 ExoPlayer for our own local-file player | |
| Calls | `TelecomManager.placeCall()`, Contacts provider | Works with the phone locked |
| Messages | `NotificationListenerService` + notification reply actions, `SmsManager` | Voice replies work while locked |
| Location and weather | Android location + `Geocoder`; Open-Meteo API (free, no key) | |
| Reminders | `AlarmManager` exact alarms | |
| Wake phrase ("Hey Nova") | sherpa-onnx keyword spotting | Offline and open source, no paid key. New phrases can be added without training. |
| Offline AI (optional, later) | Small Gemma model through Google AI Edge (LiteRT-LM) | Only if your phone is powerful enough |
| Dependency injection | A simple hand-written `AppContainer` | One developer doesn't need a framework |
| Tests | JUnit for the parser, name matching and key switching; an in-app text console | |
| Code backup | Git + a free private GitHub repo | Never commit API keys |

---

## 5. Architecture

```
 TRIGGERS                          ONE ASSISTANT "TURN"
 ────────                          ────────────────────
 Headset buttons     ─┐            1. Pause music        (audio focus)
 Wake phrase          ├─► Session  2. Open helmet mic    (Bluetooth SCO)
 Lock-screen assist   │   Manager  3. Beep
 Quick Settings tile ─┘            4. Speech → text
                                   5. Understand:
                                        a) Local parser   (instant, offline)
                                        b) otherwise AI with tools (free API)
                                   6. Do it               (call, music, message…)
                                   7. Speak the result    (TTS)
                                   8. Close mic, resume music
```

### Android components

| Component | Type | Job |
|---|---|---|
| `AssistantInteractionService` (+ session service, recognition service) | `VoiceInteractionService` | Lets you pick the app as **Default digital assistant**, which gives it the lock-screen and background rights |
| `VoiceCommandActivity` | See-through activity, `showWhenLocked` | Receives `VOICE_COMMAND` (helmet button), `VOICE_SEARCH_HANDS_FREE` and `ASSIST`. Shows a small "Listening…" card over the lock screen and starts a turn. |
| `NovaService` | Foreground service (types `microphone`, `mediaPlayback`) | Runs the turns, keeps a MediaSession for media-button triggers, and shows the "Nova mode on" notification |
| `MessageListenerService` | `NotificationListenerService` | Reads and replies to messages; lets the app control other music apps and see when they pause or resume (used to spot press patterns) |
| `HeadsetPresenceService` | `CompanionDeviceService` | Notices when the helmet or earbuds connect or disconnect, and turns Nova mode on or off (Phase 7) |
| `NovaTileService` | `TileService` | One-tap Nova mode from Quick Settings |
| `ReminderReceiver` | `BroadcastReceiver` | Speaks reminders |
| Screens | Compose | Home/status, Setup checklist, Learn my headset, AI providers & keys, Contact nicknames, History & logs, Text console |

### Code layout (one Gradle module)

```
app/src/main/java/.../
  trigger/   VoiceCommandActivity, assistant service, press-pattern detector, headset wizard logic, tile, companion service
  session/   SessionManager (the turn state machine), RideModeService
  audio/     AudioRouter (helmet mic, audio focus), beeps
  stt/       SpeechToText, AndroidStt, GroqWhisperStt, VoskStt
  tts/       Speaker
  brain/     LocalParser, LlmBrain, ProviderClient, KeyRotator, tool definitions
  actions/   PhoneActions, MediaActions, MessageActions, InfoActions, ReminderActions
  data/      Room database, DataStore, SecretStore
  ui/        Compose screens
```

### Turn states

`IDLE → LISTENING → THINKING → ACTING → SPEAKING → (FOLLOW_UP → LISTENING) → IDLE`

On any error, the app says a short message and goes back to `IDLE`. If it heard nothing, it listens once more and then stops.

---

## 6. How it works with the phone locked

Android limits what background apps can do with the microphone and the screen. We stay inside those rules:

1. **Baseline (always works):** start **Nova mode** once with the app button or the Quick Settings tile (for example before you ride). Android lets a microphone foreground service keep using the mic after you lock the phone, as long as it was started while you were using the phone.
2. **Upgrade (no tap needed):** set the app as **Default digital assistant** (Settings → Apps → Default apps → Digital assistant app). Android gives the default assistant extra rights: it can show a small UI over the lock screen, use the mic from a service started in the background, and open screens from the background. This replaces Gemini/Google Assistant as the default, and you can switch back anytime. Phase 0 confirms each of these rights on your phone.

### Triggers: works with any headset

Button functions differ from brand to brand. On your helmet, for example, holding the main button may switch it off, and 4 presses redial the last number. So the app never assumes what a button does. It only uses short press patterns (never long holds), and it learns each headset once.

**Learn my headset (one-time wizard, about a minute).** With the headset connected, the app asks you to try 2 quick presses and then 3 quick presses, once with music playing and once without. It watches what reaches the phone:

| What reaches the phone | Usable? | How the app uses it |
|---|---|---|
| The headset's "voice assistant" signal (Android opens `ACTION_VOICE_COMMAND`) | ✅ Best | Starts the assistant directly, over any music app |
| Separate play/pause presses | ✅ | The app spots the pattern. If no other music app has the media buttons, the presses come straight to the app. If your music app has them, the app sees it pause and resume quickly, starts the assistant, and puts the music back the way it was. |
| A **redial** (common on cheap headsets; your helmet redials on 2, 3 and 4 presses) | ✅ **Proven on your helmet** | Android shows SuperNova every outgoing call before it dials (the "call redirection" role). SuperNova cancels the redial and wakes Nova instead, so nothing dials out. Only for headsets where you turn this on, and only during Nova mode while the phone is locked. |
| A track skip, or another action the headset does by itself | ❌ | Skipped |
| Nothing | ❌ | Skipped |

The app saves the result for each headset by its Bluetooth name, so your helmet and your earbuds can each use a different pattern. The buttons keep their normal jobs: a single press still answers and ends calls and plays/pauses music, and next/previous still skip tracks.

**Calling her by name: "Hey Nova".** Nova also wakes up when you say "Hey Nova", "Hi Nova" or "Good morning Nova". The phrase is detected offline on the phone (sherpa-onnx) and works with any headset that has a mic, so no button is needed. The trade-off: to hear you all the time, the headset's mic link must stay open, and standard Bluetooth then plays music in phone-call quality (mono). It also uses more battery on the phone and the headset. (The phone's own mic in your pocket can't hear you over wind.) So you choose how Nova listens, in Settings:

| Listening mode | "Hey Nova" works | Music quality | Best for |
|---|---|---|---|
| **Always** (headset mic) | Always, even over music | Phone-call quality while Nova mode is on | Riding with voice-only control |
| **Smart** (suggested for the helmet) | Whenever no music is playing; during music, use your press pattern | Full quality | Riding with music |
| **Phone mic** (suggested for earbuds) | Whenever the phone can hear you | Full quality | Walking, home, office |
| **Button only** | No | Full quality | Saving battery |

Each headset keeps its own mode. With no Bluetooth connected, Nova always listens through the phone's mic.

### With earbuds or no Bluetooth

Nova switches automatically to whatever is connected:

| Setup | How you wake Nova | She hears you through | You hear her through |
|---|---|---|---|
| Helmet headset (riding) | "Hey Nova" or the helmet's learned press pattern | Helmet mic | Helmet |
| Earbuds (TWS) | "Hey Nova" or the earbuds' learned tap pattern | Earbud mic, or the phone's mic to keep music at full quality | Earbuds |
| No Bluetooth | "Hey Nova", or holding the power button once Nova is the default assistant | Phone mic | Phone speaker |

- **No Bluetooth means no trade-off:** the phone's mic can listen for "Hey Nova" all the time, like "Hey Google", and nothing happens to your music.
- **The phone's mic also works with earbuds** wherever it's fairly quiet (walking, home). On a motorbike the wind drowns it out, which is why the helmet uses its own mic.
- **Riding settings for the helmet:** when the helmet is connected, Nova keeps answers extra short and announces new messages by herself. With earbuds or the phone, she waits until you ask.

**When parked:** the power-button / lock-screen assist (`ACTION_ASSIST`) and the Quick Settings tile also start the assistant.

### What works with the phone locked

| Works locked ✅ | Needs unlock, or limited ⚠️ |
|---|---|
| Calls: place, answer, reject | Starting a *new* WhatsApp chat or WhatsApp call |
| Music controls for any music app | Opening another app's screen, such as Maps navigation |
| Reading and replying to message notifications | |
| Sending SMS, sharing location | |
| AI questions, time, weather, reminders, notes | |

---

## 7. The voice pipeline step by step

1. **Trigger** arrives.
2. **Audio focus:** request `AUDIOFOCUS_GAIN_TRANSIENT` so the music pauses.
3. **Helmet mic:** `BluetoothHeadset.startVoiceRecognition(helmet)` (the same call Google Assistant uses) or `setCommunicationDevice()`. With no helmet connected, use the phone mic.
4. **Beep**, so you know it's listening.
5. **Speech → text.** It treats about 0.8 s of silence as the end of a command and gives up after 6 s with nothing heard.
6. **Understand:** local parser first (<10 ms). If nothing matches, AI with tools (target <2 s).
7. **Act:** run the action.
8. **Speak** the result. The helmet audio link stays open for the whole turn, because switching audio routes mid-sentence cuts off speech. The voice will sound like a phone call; music comes back at full quality afterwards.
9. **Follow-up** if needed ("Which Rahim: Rahim Uddin or Rahim Khan?"), then back to step 5.
10. **Close** the mic and release audio focus, so the music resumes.

**Speed targets** (from the end of your sentence to the start of the reply): under 1.5 s for local commands, under 3 s with AI.

| Problem | What the assistant does |
|---|---|
| Heard nothing | "I didn't catch that." Listens once more, then stops. |
| No internet | Local commands still work. Otherwise: "No internet. I can still call, play music and tell the time." |
| A key hit its limit (HTTP 429) | Switches to the next key/provider without saying anything |
| Bad key (HTTP 401/403) | Marks the key as broken, switches, and shows a warning in the app |
| All keys used up | "AI limit reached for today. Basic commands still work." |
| AI too slow (>6 s) | Cancels and tries the next provider once |

---

## 8. The brain

### 8.1 Local parser (first, no AI)

Simple patterns matched against what you said. English first; Bangla/Hindi patterns can be added later.

| You say | Action |
|---|---|
| "call mom", "call Rahim on sim 2", "phone Rahim" | `call(contact, sim?)` |
| "play", "pause", "stop", "next", "previous", "louder", "volume down" | `media(…)` |
| "play Arijit Singh", "play my liked songs" | `playFromSearch(query)` |
| "what time is it", "what's the date", "battery" | `info(…)` |
| "read my messages", "any messages" | `readMessages()` |
| "reply …", "tell him …" | `reply(text)`, read back before sending |
| "remind me at 6 to buy milk", "remind me in 20 minutes to…" | `reminder(…)` |
| "send my location to Mom" | `shareLocation(contact)` |
| "cancel", "never mind" | End the turn |

Anything else goes to the AI.

### 8.2 AI with tools (function calling)

- One client for the OpenAI-style `POST /chat/completions` request with `tools`. Most free providers accept this format, so switching providers only means changing the base URL, model and key.
- The tools match the app's actions: `call_contact`, `media_control`, `play_music`, `read_messages`, `reply_to_message`, `send_sms`, `set_reminder`, `get_weather`, `share_location`, `get_time_info`, `save_note`.
- The AI decides *what* to do. The **app** looks up contacts, numbers and messages itself, so your contact list is never sent to the AI.
- System prompt rules: she is Nova (full name SuperNova), friendly, warm and brief. Answer in 1–2 short sentences of plain text (it will be spoken), use the same language as the user, ask one short question when unsure, never invent contacts.
- Memory: the last 6 turns, cleared after 5 minutes of silence, so "call him back" works.
- Each AI request uses roughly 1,000 tokens, and most commands never reach the AI.

### 8.3 Providers and key switching

In Settings you keep an ordered list of entries. Each entry has a name, base URL, model and API key. Built-in presets:

| Preset | Why |
|---|---|
| **Groq** (default) | Very fast, which matters on the road. Free tier with no card. Also has free Whisper speech-to-text. |
| **Google Gemini** (through its OpenAI-compatible endpoint) | Good quality, free tier |
| **OpenRouter** (`:free` models) | Many free models with one key |
| Custom | Any other API that accepts the OpenAI request format |

Facts that shape this design:
- Free limits apply **per model and per account or project**, and they change often. When you hit one, the API returns HTTP 429 and charges nothing. The app reads that error and moves to the next entry.
- **Gemini's limits are per project, not per key**, so two keys from the same project share one limit.
- Check each provider's console for the current numbers. The app does not hard-code them.
- **Spread your keys across different providers** rather than many accounts at one provider. Many providers' terms forbid using extra accounts to get around limits, and doing it can get keys blocked.
- Some free tiers (Gemini's, for example) may use your requests to improve their products. Reading messages aloud happens entirely on the phone; message text only goes to the AI if you ask it to, for example to summarise them.

---

## 9. Data

| Store | What it holds |
|---|---|
| DataStore | Language, voice speed, beep on/off, provider order, confirmation rules, Nova mode auto-start |
| SecretStore (Keystore + DataStore) | API keys: encrypted, never logged, excluded from backup |
| Room `contact_alias` | Nickname → contact, number, SIM ("Mom" → +880…, SIM 1) |
| Room `headset_profile` | Each headset's Bluetooth name → the press pattern that starts the assistant, and how it reaches the phone |
| Room `history` | Time, what you said, what it understood, result, provider, how long it took |
| Room `note`, `reminder` | Notes and reminders |

---

## 10. Permissions and one-time setup

The app has a **Setup checklist** screen that marks each item ✅ or ❌ and has a button to fix it.

| Permission / setting | Why |
|---|---|
| Microphone (`RECORD_AUDIO`) | To hear you |
| Notifications (`POST_NOTIFICATIONS`) | The Nova mode notification |
| Phone (`CALL_PHONE`, `READ_PHONE_STATE`, `ANSWER_PHONE_CALLS`, `READ_CALL_LOG`) | Call, pick the SIM, answer or reject calls, say who's calling, list missed calls |
| Contacts (`READ_CONTACTS`) | Find people by name |
| SMS (`SEND_SMS`) | Send texts and your location (optional; your carrier may charge for SMS) |
| Nearby devices (`BLUETOOTH_CONNECT`) | Use the helmet mic |
| Music and audio (`READ_MEDIA_AUDIO`) | Play your local songs |
| Location | Weather, "where am I", sharing your location |
| Alarms (`SCHEDULE_EXACT_ALARM`) | Reminders on time |
| Foreground service types (`FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`) | Nova mode |
| Companion device (`REQUEST_COMPANION_START_FOREGROUND_SERVICES_FROM_BACKGROUND`) | Turn Nova mode on automatically when a headset connects |
| **Notification access** (special setting) | Read and reply to messages, control music apps |
| **Default digital assistant** (special setting) | The lock-screen trigger |
| **Call redirecting app** (special setting) | Lets a headset's redial wake Nova instead of calling |
| **Battery: Unrestricted**, plus "Autostart" on some brands (special setting) | Stops the phone from killing the app; dontkillmyapp.com has steps for each brand |

If Android says **"Restricted setting"** when you turn on Notification access (this can happen when the app was installed from an APK file), open App info → ⋮ → **Allow restricted settings**, then try again.

---

## 11. Build phases

Each phase ends with something you can test on the bike, **parked first**.

**Progress (2026-11-24):**
- Phase 0 is under way on the Samsung Galaxy M62 (Android 13) with the helmet ("R-01").
  - Test 1 is done. On the helmet, a single press is play/pause, and 2, 3 or 4 presses make the helmet redial by itself; there's no voice-assistant signal. **Catching the redial works:** 2 presses are cancelled before dialling and Nova greets you instead.
  - Tests 2–4 passed together. After 2 presses, Nova greets you, the **helmet mic** hears "what time is it" (Google's speech recognizer), and Nova answers "It's 9:35 PM" in the helmet. The first version took about 8 s from press to listening because it switched audio routes mid-turn; it now uses one call-audio connection for the whole turn.
  - Test 5 (calls while locked) found two problems. The phone has two SIMs and no default ("ask every time"), so Android's SIM picker blocked calls on the locked screen; Nova now asks by voice which SIM to use. And reading a SIM's display name needs an extra permission on Samsung, which crashed the app; it now picks the SIM another way. Still to do: speed. It takes about 7–8 s from press to listening: about 2 s for the helmet's call audio, then about 5 s of greeting.
  - Test 5 passed after the fixes. "Call Ammu GP", then Nova asked which SIM, "SIM one", and the call went out on SIM 1. Lessons: the beep must play only once the recognizer is really listening, or the first word ("call") gets lost. Asking the recognizer for several guesses and hinting it with contact names helps with Bangla names.
  - Also added for desk testing: a "Talk to Nova" button in the app and in the Nova mode notification. It works with earbuds, or with the phone's own mic and speaker.
  - Faster, smarter calls: Nova remembers which SIM you use for each contact (asked once, kept on the phone). She gives the full greeting once an hour and a quick "Yes?" otherwise, with a switch to always get the full greeting. 51 brain tests pass.
  - "Hey Nova", first version: an offline wake-word detector (sherpa-onnx v2.0.3 and its 3.3M-parameter English model, about 14 MB; the standard model, because the "mobile" variant crashes this engine version) listens through the **phone's mic** during Nova mode. It knows 10 phrases ("Hey/Hi/Hello/OK/Okay Nova", "Hey SuperNova", "Good morning/afternoon/evening/night Nova"). The phrases are tokenized with `tools/kws/Tokenize.java`, which matches the model's official examples exactly. Still to do: one-breath commands ("Hey Nova, call mom"), the helmet-mic version (listening modes), and measuring battery use and false wake-ups.
  - "Hey Nova" over music from the phone's speaker works once the wake-word mic uses the call-style audio source (`VOICE_COMMUNICATION`) with Android's echo canceller; it was available on the Galaxy M62. "Play music" with no music app open presses the media "play" key, so Android resumes the last music app.
  - **Phase 1, the real app:** the lab code now lives in `core` (`NovaService`, `HeadsetAudio`, `WakeWordListener`, `RedialCatcherService`, `NovaSettings`, `SecretStore`…) and `ui` (Home, Settings, Diagnostics). Home shows Nova's status, Talk to Nova, anything left to set up, and the recent conversation. Settings has the "Hey Nova" switch, greeting style, the headset button, SIM memory, and AI keys for Groq, Gemini and OpenRouter (stored encrypted with Android Keystore, each with a Test button). With a key saved, Nova answers general questions through the AI. Moving the notification-listener class means notification access must be switched on again once.
  - Continued conversation: after each answer, Nova keeps listening for about 8 s for the next request. She stops by herself after placing a call or starting music, or on "thanks", "no", "that's all", "bye" or "good night", and ends quietly with a double beep when nothing more is said. 56 brain tests pass.
  - **Weather** (from Phase 6, brought forward): free from Open-Meteo, no key. "What's the weather" uses the phone's approximate location, rounded to about 1 km before it's sent. "Weather in Chittagong" looks the place up. Nova gives the temperature, conditions, today's low and high, the chance of rain, and a warning above 30 km/h of wind. Nova mode is now a microphone **and location** foreground service, so this works with the phone locked; location is asked for on the home screen.
  - Fixes from testing: only a plain "no", "nope" or "nothing" ends the conversation ("no, I'm saying what's the weather" no longer does). Groq's model sometimes tacked "Sorry, I can't help with that." onto a real answer; that's now removed, and Nova's AI instructions say she answers how-tos and questions herself and that you ride a motorbike. When an answer takes more than 1.5 s (the AI, or finding your location), Nova says "One moment." first. 65 brain tests pass.
  - On the bike, "Hey Nova" didn't work, because it listened through the phone's mic in a pocket. New setting, on by default: **hear "Hey Nova" through the headset**. While a Bluetooth headset is connected, Nova keeps its mic link open and the wake-word detector listens to the helmet mic. The cost: music in the headset sounds like a phone call, and the headset uses more battery. Her conversation reuses the open link, so she answers faster. She switches back to the phone mic during real phone calls and when the headset disconnects. Then **smart mode**: the headset mic stays open only while no music or video is playing. When music starts, Nova switches to the phone mic within about 0.3 s, so music keeps its full quality; the double press still works. She switches back about 4 s after music stops, so the gap between songs doesn't count. Not yet tested on the bike.
  - **One breath:** after "Hey Nova" (not "Good morning Nova" or the button), Nova skips the greeting, beeps and listens at once, so "Hey Nova … call mom" works without waiting. She greets only if nothing follows.
  - **Wakes with the headset (instead of auto-start):** Android doesn't let an app switch on a microphone service from the background when a headset connects, so Nova stays on and **sleeps** instead (setting, on by default). With no headset connected she doesn't use the mic. When the helmet or earbuds connect, she wakes up, says "SuperNova is ready", and listens. The notification shows whether she's asleep. Still to do: starting by herself after the phone restarts. Neither feature has been tested on the phone yet.
  - **Looser understanding offline:** when the AI can't be reached (no internet or no key), `LooseParser` understands everyday requests by their key words anywhere in the sentence: music (including the new "from the top" / restart), volume, time, date, battery, weather, messages and calls ("I want to call my mom right now"). Online, the AI still handles anything the exact rules don't, and it can also restart a song now. "Play music from the top" is no longer searched for as a song title. 71 brain tests pass.
  - **A more human voice:** the phone's default engine is Samsung's, which sounds robotic. Nova now uses Google's speech engine when it's installed (it is on the M62), with its most natural English female voice that's stored on the phone (so it works offline and without delay). Settings → Nova's voice lists the voices; tapping one plays a sample. Only female voices are listed (Android doesn't label voices, so Nova keeps Google's voice codes known to be female, for US, British, Indian and Australian English). A style setting raises the pitch a little: Natural, Bright (default) or Cute. "Get more voices" opens Google's voice download screen for the other English accents.
  - **Voice engines tried:** a choice of any installed engine, with SherpaTTS (offline Piper voices from F-Droid) suggested, was added and then removed at the user's request: Nova uses Google's voices only. Kokoro was ruled out as too slow on the M62, and Gemini's cloud voices because their free limit is a few requests a day.
  - **Faster, livelier wake-up:** the full greeting (about 4 s of speech) now comes only the first time in 3 hours, or when you say "Good morning Nova". Otherwise Nova half the time just beeps and listens, and half the time says a quick word ("Yeah?", "I'm here!", "Go ahead!"). Greetings are more energetic, there are more of them, and she never repeats the same line twice in a row. She speaks about 8% faster. The voice sample in Settings is now "Hi! SuperNova is here." 72 brain tests pass. If that's still not human enough, the next step is a neural voice that runs on the phone (for example Kokoro through sherpa-onnx, which Nova already uses for "Hey Nova"): much more natural, but about 100 MB bigger and slower to start speaking.
  - **Messages (Phase 5, first part):** Nova reads new WhatsApp, WhatsApp Business, SMS (Google and Samsung Messages), Messenger, Telegram, imo, Viber and Signal messages from their notifications (the notification access she already has). With a headset connected she announces "Message from Rahim on WhatsApp. Shall I read it?"; several messages from the same chat within 90 s get one announcement. "Yes" or "read my messages" reads up to 4, then "Want to reply?": "yes", then the reply, then a read-back and "yes" sends it through the notification's own reply button (as smartwatches do). "Reply I'm on my way" works directly too. Messages stay in memory only. A Settings switch turns announcements off. Still to do: texting someone new ("text Karim…"), and who's calling. 77 brain tests pass. First real test (TWS earbuds, live WhatsApp and Messenger): messages arrive. Fixed from it: WhatsApp's "~" before unknown names and "(25 messages)" after group names, Messenger's "Chat heads active" notice, duplicates from updated notifications. Group chats are no longer announced (a busy work group sent about 27 messages in 40 minutes); they're read on request, after personal chats.
  - **Reminders and timers (Phase 6, first part):** "remind me at 6 to buy fuel", "remind me in 20 minutes to…", "set a timer for 10 minutes", "what are my reminders", "cancel my reminders". They're real alarms (AlarmManager.setAlarmClock with USE_EXACT_ALARM), so they go off on time with the phone locked and even with Nova mode off, and they're set again after a restart. When one goes off there's a notification; with a headset connected Nova also plays a chime and says it (through the call audio if the headset mic is open). 77 brain tests pass; not yet tested on the phone.
  - **Texting and location sharing by SMS:** "text Karim I'm running late" and "send my location to Ammu" (a Google Maps link, so it opens on any phone; precise location is asked for, approximate also works and is labelled so). Both are read back and need a "yes". The SMS goes from the SIM Nova remembers for that contact, else the default SMS SIM, else SIM 1. Not yet tested on the phone.
  - **Memory:** Nova keeps short facts about you on the phone ("my name is…", "remember that my office is in Gulshan", "say my name as …"). With an AI key she also saves lasting facts she notices in conversation (a `remember_fact` tool) while answering normally. The facts go into the AI's instructions, so answers are personal. A newer fact about the same thing replaces the old one. "What do you know about me?", "forget about my office", "forget that", and Settings → What Nova knows about you (delete one or all). She uses your name in some greetings and says words the way you taught her. Nothing personal is built in: a new owner starts with an empty memory. 84 brain tests pass; not yet tested on the phone.
  - **Directions and traffic:** "take me to Gulshan 2", "take me home", "navigate to the office" (home and office come from memory) open Google Maps navigation in two-wheeler mode, which speaks the directions in the headset. Opening Maps from the background (phone locked) needs "Display over other apps" (Settings → Directions and traffic); without it Nova posts a tap-to-start notification. "How's the traffic to Uttara?", "which route is better to …", "how long to …" use TomTom (free key in Settings, kept encrypted like the AI keys): it finds the place near you, gets up to 3 motorbike routes with live traffic, names each by its main road, and Nova says the fastest and how much slower the other is, then offers "Shall I start directions?". Without a TomTom key she offers Google Maps directions instead. 90 brain tests pass; not yet tested on the phone, and TomTom's traffic coverage in Dhaka is still to be checked.
  - **Notes, one-reminder cancel, SOS, auto-start:** "take a note, …", "read my notes" (latest 5, with day and time), "delete my notes". "Cancel the fuel reminder" cancels only matching reminders. Emergency: "add Ammu as my emergency contact" (up to 5, listed in Settings → Emergency); "emergency", "help me", "I've had an accident" → Nova asks once, and on yes, or **no answer** (you may not be able to speak), texts your location (a Maps link, plus your name from memory) to every emergency contact and calls the first one after the conversation. Without contacts she says to call 999. Nova now remembers that you left her on and starts again after a restart or an app update (BOOT_COMPLETED / MY_PACKAGE_REPLACED). Android may start her then without mic access; if the wake-word mic gives 3 s of pure silence, she posts "Tap to finish turning Nova on", and opening the app restarts her with the mic. 96 brain tests pass; not yet tested on the phone.
  - **New look:** a SuperNova theme (night-sky dark, or light with the phone; violet, pink and cyan), a gradient title, and an animated Nova orb on Home (grey when off, breathing when on, pulsing with a spinning ring while listening; tap it to talk). Status chips (Hey Nova, AI, headset button, SOS contacts, traffic, memory), a "Try saying" card, chat bubbles with a small orb for Nova. Settings sections have icons, open and close, and show a one-line summary when closed. Builds; not yet seen on the phone.
  - **First real helmet ride (R-01) found it barely usable; fixes:** (1) "Hey Nova" never triggered through the helmet mic: headset audio now gets automatic gain (up to 6x) and the wake phrases a bigger boost and lower threshold there. (2) Slow turns: no spoken greeting except the first wake of the day (beep and listen otherwise); "One moment." only after 4 s instead of 1.5 s (saying it cost about 1.5 s); listening ends 0.65 s after a complete known command instead of Google's ~2 s silence wait; the AI is told to answer in one short sentence. (3) The AI saved the name again on "what is my name" and said nothing, so Nova said "I'll remember that" each time: "I'm …" and "what's my name" are now handled on the phone, and a fact-only AI reply triggers a second, words-only request. (4) Conversations ended when speech was heard but not recognised: now she asks "Sorry, say that again?" once. (5) Google hears "Hey Nova" through the helmet as "Lenovo", "Renuka" or "Innova": those count as her name. (6) A phone call made the mic-blocked check fire and restart Nova: that check now only runs after a phone restart, and never during a call. 102 brain tests pass; to be retested on the helmet.
  - **Human-sounding waits:** when an answer takes more than 0.6 s (the AI, weather, traffic), Nova says a short filler matched to the question while the answer is on its way: "Hmm, good question…" for why-questions, "Let me check the roads…" for traffic, "Ooh, okay, let me think of a good one…" for jokes, "Aww…" when you sound down. She never repeats a line twice in a row. The AI is told to sound warm and human: contractions, small reactions like "Oh nice!", a bit playful, varied openings.
  - **Second helmet test:** "Hey Nova" through the helmet now works (3 of 3). Fixed from it: after the wake word Nova silently listened 5 s for a one-breath command, so it felt like a 4–5 s delay: she now answers at once (the day's first greeting, otherwise a quick "Yes?"), and the one-breath idea is dropped. No more beeps (one could cut off her last word; she now waits 0.25 s after speaking before listening). Wind and engine noise counted as speech, giving "Sorry, I didn't catch that" when nothing was said: silence or noise now ends the conversation quietly, and she only asks again ("Sorry?") after asking you a question herself. "Tell me about the weather" went to the AI and took 14 s while every service failed (Groq rejected a null in the weather tool, Gemini busy, a 10 s timeout, retired 2.5 models): optional tool values may now be null, the timeout is 5 s, the retired models are gone, and clear requests (weather, battery, date, messages, volume, skip/pause) are handled on the phone before the AI.
  - **Third helmet test, wake word not responding:** measured instead of guessed. Nova now saves the last 10 s the helmet mic heard (`files/wake-last.wav`) and logs the mic level every 20 s. The recording showed a loud, clear, full-quality voice, so the detector was the problem: run on the PC with the same model (`tools/kws/KwsTest.java`), the original settings caught "Hey Nova" and the extra "helmet boost" from the first ride fix (2.5) caught nothing. A boost of 2.0 or more breaks it, so the boost is gone. The helmet mic now records without the phone's call processing (VOICE_RECOGNITION, no echo canceller). Nova also no longer restarts herself after an app update: Android gives that start no microphone (the log showed −96 dB, pure silence); she still restarts after a phone restart, with the tap-to-fix notification if needed.
  - **Earbuds, no Bluetooth and Live (measured):** (1) The HOCO EQ34 earbuds send their mic as narrowband (8 kHz phone-call) audio: 0.016 % of the speech energy above 4 kHz, against 1.36 % for the R-01 helmet. The wake-word model can't recognise narrowband speech: no setting caught any of 3 "Hey Nova"s in the HOCO recording, and cutting a working helmet clip to narrowband broke one of two. Nova now measures each headset's mic quality while listening (`brain/audio/Bandwidth.kt`, tested on both recordings) and, for narrowband ones, listens for "Hey Nova" with the phone's mic instead (remembered per headset); the conversation still uses the earbud mic. (2) Without Bluetooth, "Hey Nova" didn't listen at all because "sleep when no headset is connected" was on by default: it's now off by default (new setting key). (3) Gemini Live (`gemini-3.8-live`) connected in about 1 s, but only after Nova's greeting, so the start of what you said was lost and 3 of 5 sessions heard nothing: it now connects while she says hello. On the phone speaker she heard herself and answered 5 times in 12 s: the mic now sends silence while she speaks (plus 0.35 s). The answer-time log now measures from your last loud word. (4) TomTom place-search failures ("couldn't find Gulshan/Mirpur") now log TomTom's answer. 106 brain tests pass; to be tested on the phone in all three setups.
  - **Gemini Live as the main way to talk:** the user found Live much better. From its transcripts: answers start about 1.3 s after you stop talking; "Hey Nova" through the phone mic caught 3 of 3. Fixed for "respond every time": Gemini called end_conversation on its own (after a joke, after "I can't give news") while the user was still talking, so that tool is gone and only the user ends it ("bye", "thanks", "that's all", detected on the phone) or 15 s of silence counted from when Nova actually finished speaking (it had counted from when her audio arrived, leaving a few seconds after a long answer). Noise was transcribed as Spanish, German and Bangla and she answered in those: English only, Bangla only for a clear Bangla sentence, "Sorry, say that again?" for unclear audio. She asked "which place?" for the weather: the tool says it uses the current location. Turn-taking after 0.6 s of silence. Live can now also send texts, reply, share location, notes, list/cancel reminders and SOS (Gemini reads back and gets a yes; the phone doesn't ask twice). Live is on by default when there's a Gemini key; normal Nova is the automatic fallback. TomTom found "Hostel 1" for "Gulshan 1": it now searches areas and addresses first, tries car routes if there's no motorbike route, and logs the exact failure.
  - **Live, round 2 (from the transcripts):** Spanish came back. Gemini heard fragments ("por", "en", "¿Qué?", "mi estimada invitada") because the mic was muted while Nova spoke, so the start of the user's sentence was cut off. That day the R-01 also connected in phone-call quality once (0.000 % above 4 kHz). Fixes: through a Bluetooth headset the mic now stays open while she speaks (the headset removes echo, and you can talk over her); only the phone speaker still mutes. The language rule is now the first instruction, transcription is limited to en-US and bn-BD, and a tested guard (`brain/LanguageGuard.kt`, checked on the real answers) stops any non-English/Bangla answer at once and asks again in English. If Google refuses the extra settings, Nova retries once with the basic ones. "Stop the Google Map" couldn't be done: Nova now presses the single button ("Exit navigation") on Maps' navigation notification, using the notification access she already has; also "I'm here" and "close Maps". "Call my mother" failed because family words only matched a whole contact name ("Ammu", not "Ammu Gp"): they now match any part, relationships from memory work ("my boss is …"), and an unknown name gets "Did you mean …?" instead of a dead end. Setting a reminder ended the Live conversation: only calls, starting music, directions and SOS end it now. 116 brain tests pass.
  - **Busy message ("tell them I'm riding"):** after Nova reads a personal message (WhatsApp, Messenger, SMS…), "send the busy message", "tell them I'm riding", "send a professional reply" (also "…and I'll call after 6") sends a polite message through the notification's reply button, locked: "Hello! I'm SuperNova, Talha's AI assistant. Talha is riding right now and can't read messages, but will text you back as soon as possible." The wording is editable in Settings → Messages ({name} = the name Nova remembers; without a name it never says "{name}"). It's never sent to group chats. After reading a personal message Nova now asks "Want to reply, or shall I send your busy message?" Works in normal and Live mode (send_busy_reply tool, no confirmation needed). 121 brain tests pass.
  - **Chat, saved history and Bangla (26–27 Nov):** a Chat screen to type to Nova, also with Nova mode off. Conversations are saved on the phone (`files/chat-history.json`, the last 500 lines), and the AI sees the end of the last two weeks, so she remembers what you talked about. Memory changes show in the chat ("Remembered: …"), and the AI can correct or forget a single fact (`forget_fact`). Messages are read 5 at a time with "Shall I read on?", and the unread ones are no longer dropped. Banglish ("ami ashchi") is turned into Bangla script and read with the phone's Bangla voice; Bangla's full stop no longer counts as Hindi. Replies and the busy message are read out with who they go to and need a yes, in Live too. A headset's mic now needs two phone-call-quality results in a row, on separate connections, before "Hey Nova" moves to the phone mic: on 25 Nov one bad R-01 connection had kept it on the pocketed phone mic for two days. 134 brain tests pass.
  - **Sending only after a clear yes (27 Nov):** Live writes your words down late and out of order with its actions, and once wrote Nova's own voice down as yours ("How can I help", which also cut her off three times). So your request itself could have counted as the yes. Now only your answer after her voice finished reading the message out counts, and it must be made only of yes-words ("Yes.", "Okay, that's fine."), because the Live transcripts show you often start with "Okay, so…" or "Yes, I want to…". Normal mode uses the same rule for sends. On gemini-3.8-live, actions don't make Gemini wait for the phone by default, so the send actions and SOS are now marked blocking. `tools/live/LiveCheck.java` can measure this on the PC once `gemini.key` is filled in `nova-keys.properties`. 142 brain tests pass; not yet tried on the phone.
  - **Calls (27 Nov):** with a headset connected, Nova says who's calling over the ring ("Ammu is calling", "WhatsApp call from Ammu"), but only if Android would send her voice to the headset, never from the phone's speaker. She doesn't touch the call: the headset button answers as before. After a call you didn't take: "You missed a call from Ammu. Call back, or send your busy message?" The busy text goes by SMS, worded for a call ("can't take calls, but will call you back"), read out first and sent only after a clear yes. "Who called?" lists the last day's missed calls, and "call them back" calls the number they called from. New permission: Call log, for the caller's number. Every call notification is logged, because the phone app's, WhatsApp's and Messenger's call notifications haven't been seen yet. Setting: Calls → "Tell me who's calling". 153 brain tests pass; not yet tested with a real call.
  - **"Hey Nova" and music on the helmet (27 Nov, from the log):** "Hey Nova" didn't answer through the R-01 because after a phone call, and again after a conversation, its link came back in phone-call quality (0.011 % and 0.006 % above 4 kHz, against 15 % normally), and two such results moved "Hey Nova" to the pocketed phone mic for good, with no way back. On the R-01 recordings, phone-call quality still catches "Hey Nova" 1 of 2 times (full quality 2 of 2), the pocketed phone mic hardly ever. Now a headset that has given full quality once is never moved to the phone mic for good: Nova reopens a bad link (after 3 s, then 10 s) to try for full quality and stays on the headset mic either way. "Play music" did nothing because Android sent play/pause to Nova's own idle lab media session ("Media button session is com.supernova.assistant/SuperNovaLab"), since she now plays her own voice in Live; the helmet's play button went there too. That session is gone, and after "play music" Nova checks that music really started and says so if not.
  - **Ride briefing (27 Nov):** when the helmet or earbuds connect (at most every 2 hours), or Nova is turned on with one connected, she says what matters in a few sentences instead of "SuperNova is ready": the weather, rain coming in the next 3 hours (Open-Meteo hourly, also in the normal weather answer), missed calls, new personal messages ("Shall I read them?"), the next reminder within 2 hours, and a battery under 25 %. Setting: Talking to Nova → "Ride briefing when the headset connects". 160 brain tests pass. On the phone (23:02): "Hi, Talha. It's 21 degrees, clear skies." It's now remembered across restarts: turning Nova off and on gave it 3 times in a minute.
  - **"Hey Nova" on the helmet, for good (27 Nov):** the same "doesn't respond" came back three times from three causes (the helmet boost, one bad measurement saved forever, two saved forever), always because the choice of mic lived in untested phone code and nothing ever corrected a wrong state. Now: (1) the choice is one tested policy in the brain (`brain/audio/WakeMic.kt`, 5 tests, each a real failure): stay on the headset mic unless its mic is proven hopeless on two separate connections, each even after reopening the link; never give up on a headset that has given full quality once; and even a hopeless one is measured again once a day, so a wrong verdict can't stick. (2) A check every 30 s puts right a stopped listener, the wrong mic, or a dead link (all zeros for 10 s; real R-01 and HOCO audio never has more than 0.2 s of zeros). (3) The notification says which mic "Hey Nova" is using and why. (4) Optional: "Keep listening through the headset during music" (music then sounds like a phone call; off by default, so during music the headset button is the way in). Measured on the recordings: the real phone-call-quality R-01 clip still caught "Hey Nova" at every setting; quiet background noise can't tell link quality apart (the HOCO's digital noise looks "full"), so measuring still waits for speech. Also from the 23:02–23:06 test: "Hey Nova" 3 of 3, "play music" starts Samsung Music; a false "the music didn't start" (Nova had paused it herself for the next request) is fixed, and Live now starts the music on a plain "play music" instead of asking what. 165 brain tests pass; to be tested across a phone call.
  - **Why the helmet "struggles to respond" (27 Nov, measured):** after the fixes above the link was fine (full quality) and "Hey Nova" was still missed. Replaying the recordings the way the phone feeds the detector showed the cause: the automatic gain added on the first helmet ride (up to 6x, changing every 100 ms) had never been replayed on a recording, because KwsTest feeds raw audio. With it, a clean R-01 recording was missed at every setting; every fixed gain caught it. Volume jumps inside a word distort it, so detection depended on how each "Hey Nova" started. Headset audio now goes in at a fixed half volume: on the recordings 4 of 5 known "Hey Nova"s are caught (the old gain 2 of 5: R-01 full quality 0→1, R-01 phone-call quality 1→1, HOCO 1→2 of 3), and there were no false wake-ups on speech without the phrase. The R-01 still catches it at a tenth of its volume. `tools/kws/GainTest.java` replays recordings as the phone does. The phone also keeps its last 5 "loud speech but no Hey Nova" clips (`files/wake-miss-HHmmss.wav`) so each miss can be checked. One clip from 23:14 (heard by the small model as "john has") isn't caught by any gain: what was said there is unknown.
  - **"Hey Noba" (27 Nov, measured):** with the fixed gain the user said "Hey Nova" about 8 times without music and Nova answered 3. The saved misses, run through the wake model as a rough recognizer, read "hey noba", "nobod", "over": Bangla has no "v" sound. Each spelling was tested alone and then the whole list as the phone runs it, on the user's clips, the older clips, Windows-voice "Hey Nova"s, and 9 recordings without the phrase (including "nobody", "I know", "a novel", "Lenovo"). Adding `HEY NOBA` raised the user's missed clips caught from 1 to 4 of 4, with no false wake-ups ("A NOVA" was rejected: it woke on "a novel"). The phone now also saves each missed attempt right after it's said, instead of every 20 s (which often cut the words off). A first real WhatsApp call (23:44) was recognised in the log as incoming, with the caller's name; Nova was off, so she didn't announce it.
  - **Conversations that flow (28 Nov, measured):** the user asked for Nova to be properly usable and fun, not just have features. Four days of logs (58 Live conversations, 333 of the user's turns) showed the conversation itself was the weak point, not missing features: 36 % of the user's turns ended mid-sentence, 37 % were one or two words (often noise), Nova was cut off on 32 % of her turns and said "say that again" on 11 %, while her answers already began 0.16 s after the user stopped. So: (1) Live now waits 0.9 s of silence (was 0.6 s) before answering, and a sound must last 0.3 s (was 0.1 s) and start less easily to count as speech; (2) Nova stays quiet on noise and half sentences instead of asking again; (3) instant start: after "Hey Nova" a short chime plays at once instead of the phone's own voice saying a greeting (about 2 s, in a different voice from Gemini's); the mic records from that moment, the "Hey Nova" itself is sent first, and Gemini answers in its own voice, so "Hey Nova, call Ammu" works in one breath. If Gemini isn't ready within 3.5 s, the normal way takes over. `tools/live/conversation-stats.sh` measures the before and after. The diary memory is paused (git stash) until this is right.
  - **The everyday-JARVIS round (28 Nov, built, not yet installed):** (1) fewer questions: for a contact with two SIMs, Nova uses the SIM your call history shows you use for that number, and says which ("Calling Faisal on Robi"); (2) diary memory (unpaused): Nova writes a short diary of each earlier day and can look further back with the `recall` tool; (3) answers fit the moment: one short sentence while riding, a little chattier at the phone, written answers in the chat, and a warmer, quicker personality; (4) heads-ups while riding, at most one per 5-minute check: battery low, rain within the hour, and an event starting within 15 minutes; (5) a light calendar (READ_CALENDAR, Samsung Calendar and any other calendar on the phone): "what's on today/tomorrow/on Monday?", "what's my next meeting?", the `get_calendar` AI tool, and your next event within 3 hours in the ride briefing; (6) a ride recorder, the first step to crash detection: while a headset is connected, one line a second of the phone's motion (peak, mean and lowest pull in g, jerk, fastest turn, and speed when Maps has a fix, never the place) in `files/ride-YYYYMMDD.csv`, kept 7 days. It never alerts anyone: the thresholds for a detector must come from real rides (normal bumps and braking with the phone in a pocket) first. See `tools/ride/README.md`.
  - **A new look (28 Nov, built, not yet installed):** the user found the app looked "cheap, AI generated" (neon violet-pink-cyan gradients, a glowing orb, emoji as icons, a paragraph under every switch). Now: graphite and warm white with one amber accent (like instrument lights), Material Symbols icons, the Barlow typeface (road-sign lettering, OFL), a home screen with a plain status headline, Nova's gauge mark, the main action, a "Ride setup" panel (headset, "Hey Nova", AI, emergency contacts) and the recent conversation; Settings as a list of topics opening short pages with one-line descriptions; a matching launcher and notification icon. Screens are rendered to PNGs on the PC for checking (`ScreenshotTest`, Robolectric + Roborazzi, `app/build/screenshots/`). Diagnostics also gained a one-minute "Hey Nova" test that counts how many of 10 tries she hears. Installed 28 Nov; the user: "the app looks good but the logo doesn't".
  - **Nova's supernova (28 Nov, installed):** the user wanted the logo "round and something like this image, which also moves just like Siri" (the JWST/Chandra picture of the supernova remnant Cassiopeia A). Nova's mark is now that kind of remnant in a dark round window, drawn live by an AGSL shader (`ui/SupernovaOrb.kt`, Android 13+): blue-white threads of hot gas round a lumpy shell, gold threads in patches, red, pink and orange dust outside, a dark centre, a faint teal haze and stars. It drifts and breathes while Nova waits, flows faster in a conversation, and swells and fills its hollow with light with the voice (`core/VoiceLevel.kt`): the mic in Live, the speech recognizer's level, each word of the phone's voice (`onRangeStart`), Nova's Live voice timed to when it's actually heard, and gently the "Hey Nova" mic. Off: grey and still. It only moves while on screen. The first version ran at 28 fps on the M62 (64 % late frames), so the shader now uses fewer noise layers, and the mark runs at 30 fps while waiting in quiet. A version that skipped the pixels outside the circle with an early `return` drew nothing at all on the phone (proved with five test shaders side by side on the phone: only those with the early return were blank); the shader has no early return now. The user then explained "like Siri": when you say "Hey Nova" with the phone unlocked, the supernova appears at the bottom middle of the screen over any app (`core/NovaOverlay.kt`, an "Appear on top" window, the same permission as opening Maps while locked): it grows in with the conversation, moves with the voice, shrinks away at the end, and tapping it ends the conversation. Not on the lock screen or over Nova's own app; Settings → "Hey Nova" and listening → "Show Nova on screen". Seen working on the phone (the user's screenshot over another app); with the lighter shader, frames take 15 ms (median) instead of 36. The user then found the black edge of the circle ugly over a light app, so the dark inside now fades out toward the edge with a faint blue glow at the rim, and the floating one has no shadow.
  - **Wake phrases and a test that records (28 Nov):** the user asked for "Hello Nova", "Hi Nova" and plain "Nova". The first two already existed; "Hello Noba" and "Hi Noba" were added for the user's pronunciation (measured: 21 → 27 test phrases caught, no false wake-ups, the real helmet clips unchanged). Plain "Nova" was left out: it woke up on look-alike words ("a novel", "Lenovo") at every threshold (see `tools/kws/README.md`, `tools/kws/VariantTest.java`). The user also found "Hey Nova" stopped answering for a while on the phone's mic (16:06–16:11: 13 misses after 3 catches), but the saved misses held other people's talk, not the user's tries: misses are only saved for loud speech. So the Diagnostics "Hey Nova" test now records its whole minute (`files/wake-test-HHmmss.wav`) and logs each catch with its time, to find every miss before tuning anything. `tools/logo/SupernovaArt.java` draws the same picture on the PC, line for line, and makes the launcher icon PNGs; the themed and notification icons are a round shell with a centre star. The home headline shrinks a step rather than wrap on narrower screens (the user's display size makes it 384 dp wide). Screenshot tests draw in software, so they show the mark's still picture; the live one is checked on the phone with `adb exec-out screencap`. Also fixed: turning Nova off while Gemini Live was still connecting skipped `live.cancel()`, leaving the mic recording until Android closed the app (seen in the log as Google closing an idle session 2 minutes later).
  - **Blue instead of gold, and a better app icon (28 Nov):** the user didn't like the golden accent and wanted the colours to belong to the logo, so the one accent is now ice-blue, the colour of the supernova's hot gas (#7CC4FF on dark, #1A6AD3 on light). In the app drawer the icon looked like a dark hole among bright icons, so it is now its own variant of the supernova: deep blue space, brighter, bolder threads, and the exploded star glowing at the centre (`SupernovaArt.icon()`; `icon-preview` pastes it into a screenshot of the app drawer to judge it among real icons).
  - **Weather for days ahead, web search, answering calls by voice, and a report button (28 Nov, built, not yet installed):** the user asked for these four after a helmet test in which Nova couldn't say whether tomorrow would be warmer.
    - **Weather:** Open-Meteo's 7-day forecast. "Tomorrow", a weekday or "this week" work in Live (a `day` value on `get_weather`), in the normal AI, and without AI ("will it rain on Friday", "weather for the next 7 days"). A day's answer compares it with today ("A little warmer than today."); the week's names the rainy days.
    - **Web search:** "search for …", "google …", "look up …", and any question Gemini or the AI can't answer from memory (the `web_search` action). It uses Groq's browser search (run by Exa), free on Groq's key. Google's own search isn't on Gemini's free keys for any Flash model (28 Nov 2026), so it isn't used. The answer comes back in at most three sentences, cleaned for speech. It needs a Groq key.
    - **Calls by voice:** with a headset, Nova asks "Ammu is calling. Should I answer, yes or no?", opens the headset mic for up to 7 s and takes or declines the call. Phone calls use Android's call controls (new permission: Answer phone calls); WhatsApp and other app calls press their notification's Answer or Decline button. "No, I'm riding" declines and then offers the busy text, which is still sent only after a clear yes. The question itself holds both "yes" and "no", so if the mic ever caught her own voice it can't answer the call. Settings → Calls → "Answer by voice". Not yet tried with a real call.
    - **Send a report:** Settings and Diagnostics share the event log, plus how Nova is set up, as a text file through WhatsApp or email. The point is friends' phones, which can't be read over USB. It never contains the AI keys.
    - **Helmet sound check:** the line between full and phone-call quality moved from 0.2 % to 0.05 % of the speech energy above 4 kHz. On 28 Nov the user's soft, close voice on a good R-01 link measured 0.14 % and was taken for phone-call quality, and Nova then reopened the link. The reopened link really was phone-call quality (0.001 %), and 5 tries in a row failed. Every real phone-call-quality recording measures 0.016 % or less. A headset that has given full quality is no longer reopened at all: reopening never brought full quality back. 229 tests pass.
- Built early on the PC, while the phone wasn't available: Nova's brain in the `brain` module (most of Phases 3 and 4). It covers wake-phrase handling, greetings, everyday commands, contact matching, confirmations, and the AI with automatic switching between Groq, Gemini and OpenRouter. 40 automatic tests pass. Run `nova-chat.cmd` to chat with Nova in the terminal; AI keys go in `nova-keys.properties`.

### Time estimate

This assumes I write most of the code and you install, test and ride-test it for about 2 hours a day. Full-time work roughly halves these times. Phone and headset quirks are the biggest unknown, and Phase 0 shows early whether anything will take longer. If you're new to Android development, add a few days at the start.

| Phase | Part-time (about 2 h/day) |
|---|---|
| 0. Prove it on your phone and helmet | 3–5 days |
| 1. App skeleton | 2–4 days |
| 2. Voice loop + Learn my headset + "Hey Nova" | 2–3 weeks |
| 3. Core offline commands | about 1 week |
| 4. AI brain | 3–5 days |
| 5. Messages and calls | 1–2 weeks |
| 6. Everyday helpers | 1–2 weeks |
| 7. Automation and polish | 1–3 weeks |

Milestones:
- **About 1 week:** you know whether it works on your phone and helmet (Phase 0).
- **About 5–7 weeks:** a first version you can ride with: say "Hey Nova" or use the button, call people, control music, ask the AI (Phases 0–4).
- **About 2–3 months:** the full first version with messages and everyday helpers (Phases 0–6).
- **About 3–4 months:** plus automatic Nova mode and polish (Phase 7).

### Phase 0: Prove it on your phone and helmet (the most important phase)

A lab screen inside the app (`com.supernova.assistant.lab`) that logs everything. Phone brands and headsets behave differently, so we answer these questions before building the rest. Its button-detection code later grows into the "Learn my headset" wizard.

| # | Question | How we test |
|---|---|---|
| 1 | What do 2 and 3 quick presses of the main button send, with and without music? (No long holds.) | A first version of the "Learn my headset" wizard that logs the voice-assistant signal, media keys, music pause/resume and calls |
| 2 | Can we record from the helmet mic with the phone locked? | Nova mode service + `startVoiceRecognition()`, record 5 s, play it back |
| 3 | Does Android's `SpeechRecognizer` work while locked? | Try it. If it doesn't, test Groq Whisper with our own recording. |
| 4 | Is the spoken reply clear in the helmet, and does music pause and resume? | Speak a sentence while music plays |
| 5 | Can we place a call while locked? | `placeCall()` to a number you own or a friend who knows you're testing |
| 6 | Can we pause and skip in your music app? | Media key + MediaController |
| 7 | Can "Hey Nova" be heard through the helmet mic at riding speed, and is phone-call-quality music OK for you? | Record helmet-mic clips while riding and run the wake-phrase detector on them at your desk; the 30-second mic-link test lets you hear the music quality |

**Done when:** each test works, or we've chosen a backup for it. Repeat tests 1, 2, 4 and 7 with your earbuds and with no Bluetooth, since Nova has to work in all three setups.

### Phase 1: App skeleton

Project setup, Compose app, Setup checklist, AI providers & keys screen (keys encrypted), History/logs screen, Text console (type a command instead of saying it).
**Done when:** you type "what time is it" in the console and see the answer.

### Phase 2: Voice loop

Default-assistant registration, `VoiceCommandActivity`, `NovaService`, the "Learn my headset" wizard and press-pattern detector, the "Hey Nova" wake phrase with its listening modes, Nova's greetings, `AudioRouter`, speech-to-text, text-to-speech, beeps, audio focus, the turn state machine.
**Done when:** with the phone locked in your pocket, you say "Hey Nova" (or use your press pattern), hear "Nova is here, how can I help?", ask "what time is it", hear the answer in the helmet, and the music resumes.

### Phase 3: Core offline commands

Calls (matching names even when slightly misheard, nicknames, choosing the SIM, "which one?" follow-up), music controls, volume, time/date/battery.
**Done when:** a list of 30 test phrases passes in unit tests and in a parked test with the engine running.

### Phase 4: AI brain

The provider client, tools, provider presets, automatic key switching, short spoken answers, follow-up memory.
**Done when:** "call mom" works with mobile data off, "what's 15% of 840?" is answered by the AI, and a simulated limit error (fake 429) switches provider without you noticing.

### Phase 5: Messages and calls

- Announce new messages while riding, with the helmet connected (sender and app; the content only when you ask).
- Read messages; reply by voice (read back, then "send?").
- SMS, missed-calls summary.
- Say who's calling; answer or reject by voice.

**Done when:** you can hear and reply to a WhatsApp message without touching the phone.

### Phase 6: Everyday helpers

Reminders, timers, notes, weather (Open-Meteo), "where am I", sharing your location by SMS, a local music player (Media3), "play X on Spotify/YouTube Music" (best effort), navigation (opens Maps; needs a mounted, unlocked phone).

### Phase 7: Nova mode automation and polish

- Nova mode turns on automatically when the helmet or earbuds connect (Companion Device), with riding settings for the helmet.
- Battery and brand-specific setup guide inside the app.
- AI answers spoken sentence by sentence as they arrive, to cut delay.
- Testing with real noise.
- Bangla/Hindi support, if you want it.
- A custom-trained "Hey Nova" model (openWakeWord, trained free on Google Colab with wind and engine noise), if the built-in detector misses you at speed or wakes up by mistake.

### Phase 8: Optional extras

- Offline AI (Gemma) for areas with no signal.
- SOS command: send your location to emergency contacts and call one of them.
- Crash reports with Firebase Crashlytics, which is free.

### Requested next: memory, and directions with traffic

**Nova's memory: she knows who you are and keeps learning.** Free, and stays on the phone.
- A "memory" file on the phone with facts about you: your name and how to say it, family ("Ammu is my mom"), places ("my office is in Gulshan"), your bike, likes and habits.
- She learns two ways. You tell her ("remember that my office is in Gulshan"). And the AI notices facts in normal conversation and saves them through a `remember_fact` tool.
- The facts go into the AI's instructions on every question, so answers are personal: "how long to the office?" knows where the office is.
- "What do you know about me?", "forget that", and a Memory screen in Settings to see and delete facts.
- Privacy: kept only on the phone. Facts are sent to the AI service (Groq/Gemini) only as part of a question, like the question itself.

**Directions and traffic.**
- **Turn-by-turn directions:** "take me to Gulshan" or "take me to the office" (with memory) opens **Google Maps navigation**, which then speaks directions in the helmet. It's free, its traffic data is the best available, and it chooses the fastest route by live traffic. It needs a mounted phone only to look at the map, not to hear the directions.
- **"Which route is better / how's the traffic to Uttara?"** spoken by Nova herself needs live traffic data in the app. Google's Routes API needs a billing account (card) even within its free monthly credit, so it doesn't meet "completely free". **TomTom's Routing API** has a free daily allowance (about 2,500 requests) with live traffic and alternative routes, with a free key like the AI keys. Nova could then say "Two routes: via Airport Road, 35 minutes with heavy traffic near Banani; via Progoti Sarani, 28 minutes. I'd take Progoti Sarani." Traffic coverage in Dhaka needs checking first.
- Suggested order: Google Maps navigation by voice first (small, free, no key), then TomTom traffic comparison if its Dhaka coverage is good.

---

## 12. Testing

- **Unit tests:** local parser (phrase → action), contact matching ("rahim" vs "Raheem Uddin"), key switching on 429/401 errors (with a mock server).
- **Text console:** test every command without speaking.
- **History screen:** every turn is logged with what it heard, what it did and how long it took. Use it to fix mishearings.
- **Real-world tests, in this order:** at your desk → parked with the helmet on → parked with the engine running → a slow short ride → a normal ride.
- **Safety:** never look at or touch the phone while moving to test something. If something fails on a ride, check the History screen after you stop.

---

## 13. Risks

| Risk | Plan B |
|---|---|
| A headset handles every multi-press by itself, so nothing usable reaches the phone | Use "Hey Nova" (§6) |
| "Nova" sounds like other words (Casanova, bossa nova, song lyrics) and wakes her by mistake | Only two-word phrases ("Hey Nova", "Good morning Nova"), never "Nova" alone; she quietly goes back to sleep if no request follows; custom-trained model in Phase 7 if needed |
| Redial-to-Nova catches a call you really meant to make (for example from a car kit or smartwatch while the phone is locked) | Only for headsets you turn it on for, only redials of the last number, only while locked; "Hey Nova, call back" redials on purpose. Emergency calls never pass through it. |
| Holding a button switches some headsets off | The app never uses long holds |
| `SpeechRecognizer` won't work while locked on your phone | Record the audio ourselves (always allowed in Nova mode) and send it to Groq Whisper; Vosk when offline |
| The phone's brand kills the app (Xiaomi, Oppo, Vivo, Realme, Samsung…) | Unrestricted battery, Autostart, and being the default assistant; steps in the Setup checklist |
| Wind noise causes wrong words | The helmet mic's noise cancelling, short commands, read-back before sending messages, and saying "Calling Mom" before dialling so you can hang up with the helmet button |
| Becoming the default assistant also makes the app the phone's "voice input" for other apps | Our recognition service passes those requests on to Google's recognizer, and our own code asks Google's recognizer directly |
| Free tiers shrink or disappear | Works with any provider, keys from several providers, offline commands, optional offline AI |
| Android updates change the background rules | Target the latest SDK; Phase 0 tests on your actual phone |
| Someone else says "Hey Nova" near your phone | Messages and location always need your "yes"; a setting to accept phone-mic wake-ups only while the phone is unlocked |

---

## 14. Cost check

| Item | Cost |
|---|---|
| Android Studio, Kotlin, all libraries | Free / open source |
| Hosting / backend | None needed |
| Speech → text, text → speech | Free (on the phone; Groq Whisper on its free tier) |
| AI | Free tiers (with limits) |
| Weather | Open-Meteo: free for personal use, no key |
| Installing on your phone | Free, over USB from your PC with adb (no Play Store fee) |
| **Only real costs** | Your mobile data (a few KB per AI request) and any SMS your carrier charges for |

Google is rolling out developer verification for apps installed outside the Play Store: in some countries from September 2026, and more widely from 2027. Installing your own app from your PC over USB (ADB) is still allowed. There is also a free hobbyist account if you ever want to share the app with up to 20 devices.

**Sharing with friends (28 Nov 2026).** `./gradlew :app:assembleRelease` makes `app/build/outputs/apk/release/app-release.apk`. It's signed with the key in `release-key/`, which is gitignored: keep a copy, because without it a new version can't install over your friends' copy (they'd have to uninstall first). Raise `versionCode` for each new APK you send. Your own phone stays on the debug build, so its logs and recordings can still be read over USB. The first one, `SuperNova-0.1.apk`, needs Android 12 or newer on a 64-bit phone. `SuperNova-0.2.apk` (29 Nov) replaced it on the PC. It is signed with the same key, so it installs over 0.1. It adds weather for days ahead, web search (which needs a free Groq key), answering calls by voice and Send a report. Each friend adds their own free Gemini key in Settings → AI services. Nova greets them by the name they tell her, never yours. The September 2026 verification wave covers Brazil, Indonesia, Singapore and Thailand only, so the APK still installs in Bangladesh; check again before the 2027 rollout.

---

## 15. Open questions

1. Phone brand, model and Android version?
2. Helmet headset model. And a quick test with music playing: what happens when you press the main button 2 times quickly? And 3 times? (Music pauses and resumes, a track skips, it calls someone, Gemini opens, or nothing?) If it starts calling someone, press once to hang up.
3. Which languages will you speak commands in: English only, or Bangla/Hindi/mixed too?
4. Which music app do you use: Spotify, YouTube Music, or local files?
5. Which messaging apps: WhatsApp, Messenger, SMS, others?

---

## References

- Groq rate limits: <https://console.groq.com/docs/rate-limits>
- Gemini API rate limits: <https://ai.google.dev/gemini-api/docs/rate-limits>
- Supabase project pausing: <https://supabase.com/docs/guides/platform/free-project-pausing>
- Android developer verification: <https://support.google.com/android-developer-console/answer/16561738> and <https://android-developers.googleblog.com/2026/03/android-developer-verification.html>
- Keeping background apps alive on each brand: <https://dontkillmyapp.com>
