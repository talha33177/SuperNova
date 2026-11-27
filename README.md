# SuperNova

A free, hands-free voice assistant for Android, built for riding a motorbike with a Bluetooth
helmet headset. Call her **Nova**: "Hey Nova, call Ammu", "what's the weather?", "read my
messages", "take me home". She works with the phone locked in your pocket, with a helmet,
ordinary earbuds, or no Bluetooth at all.

Everything runs on free services: no paid APIs, no server, no hosting.

## What Nova can do

- **Wake by voice or button**: "Hey Nova" (offline wake-word detection on the phone), or two
  presses of the headset button (the headset's redial is caught and turned into Nova's button).
- **Talk naturally**: Gemini Live (Google's real-time voice AI) for fast, human-sounding
  conversation, with the normal speech recognizer + AI + voice engine as an automatic fallback.
- **Calls**: by name, family word ("call my mother") or relationship you taught her ("my boss");
  asks which SIM on dual-SIM phones and remembers it. Says who's calling, offers to call back or
  text your busy message after a missed call, and answers "who called?".
- **Chat**: type to Nova on the phone; conversations are saved on the phone, so she remembers them.
- **Music**: play, pause, next, previous, from the top, volume, "what's playing".
- **Messages**: announces new WhatsApp, Messenger, SMS, Telegram, imo, Viber and Signal messages
  while a headset is connected, reads them (Bangla and Banglish with a Bangla voice), replies by
  voice, and can send a polite "I'm riding, will text back soon" message. Nothing is sent until
  you clearly say yes to what she read out.
- **Texts and location**: "text Karim I'm late" (SMS), "send my location to Ammu" (a Maps link).
- **Everyday helpers**: weather, reminders and timers (real alarms), notes, time, date, battery.
- **Directions and traffic**: starts Google Maps navigation and stops it again; compares routes
  with live traffic (TomTom).
- **Memory**: remembers your name, places and facts you tell her, kept only on the phone.
- **SOS**: "emergency" texts your location to your emergency contacts and calls the first one.

## How it's built

- **Android app** (`app/`): Kotlin, Jetpack Compose, a microphone foreground service ("Nova mode")
  so she keeps working with the screen off.
- **Brain** (`brain/`): plain Kotlin, no Android. Understands commands offline, matches contacts,
  talks to the AI services, and is covered by unit tests.
- **Wake word**: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) keyword spotting
  (`app/libs`, `app/src/main/assets/kws`).
- **AI**: Gemini Live for voice conversations; Groq, Gemini and OpenRouter (OpenAI-compatible
  chat with tools) for the normal mode, with automatic switching when one is busy or out of quota.
- **Free data**: Open-Meteo (weather), TomTom (traffic, free key), Google Maps (navigation).

`IMPLEMENTATION_PLAN.md` has the full design, the decisions behind it, and a progress log of
every real-world test.

## Build

Requirements: JDK 17 and the Android SDK (command-line tools are enough).

```
./gradlew :brain:test          # run the brain's unit tests
./gradlew :app:assembleDebug   # build the app
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Create `local.properties` with your SDK path (`sdk.dir=...`) if Gradle can't find it.

## Setup on the phone

1. Open SuperNova and grant the permissions on the home screen.
2. Allow notification access (music and messages) and unrestricted battery.
3. In **Settings → AI answers**, paste free keys for Groq and/or Gemini. Keys are stored
   encrypted on the phone and never leave it except to call that service.
4. Optional: a free TomTom key for traffic, "Display over other apps" for hands-free Maps.
5. Tap **Turn Nova on**, connect your helmet or earbuds, and say "Hey Nova".

## Privacy

- Wake-word detection runs fully offline on the phone.
- Messages, notes, memory and reminders are stored only on the phone.
- Speech is sent to Google's recognizer or to Gemini Live while you talk to Nova. On Google's
  free tier, Gemini conversations may be used by Google to improve its products.
