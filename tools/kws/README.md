# Wake phrases for "Hey Nova"

The wake-word engine (sherpa-onnx) doesn't read plain words. Each phrase in
`app/src/main/assets/kws/keywords.txt` is written as the model's tokens, for example:

```
▁HE Y ▁NO V A @HEY_NOVA
```

`Tokenize.java` turns plain phrases into those tokens. It reads the model's `bpe.model` directly,
so Python isn't needed, and it reproduces the model's official examples exactly.

## Add or change a wake phrase

1. Get `bpe.model` from the model download
   (`sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2` on the sherpa-onnx GitHub
   releases page, tag `kws-models`). Use the standard model, not the `-mobile` one: the mobile
   variant crashes sherpa-onnx v2.0.3 with a frame-size mismatch.
2. Run (Java 17 is enough):

   ```
   javac -encoding UTF-8 -d out Tokenize.java
   java -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -cp out Tokenize path/to/bpe.model "HEY NOVA" "GOOD MORNING NOVA"
   ```

3. Copy each output line's tokens into `keywords.txt` and add ` @NAME_WITH_UNDERSCORES` at the end.
   The name is what the app receives when the phrase is heard.

Optional per line: ` :2.0` makes a phrase easier to trigger (boost), and ` #0.3` changes how sure the
engine must be before triggering (threshold, default 0.25: higher means fewer false wake-ups).

## Testing the detector on a real recording (PC)

Nova saves the last 10 seconds the helmet mic heard as `files/wake-last.wav` when the wake listener stops
(for example when you press the headset button after a missed "Hey Nova"). Copy it off the phone:

    adb exec-out run-as com.supernova.assistant cat files/wake-last.wav > wake-last.wav

Then run the same detector on the PC. It needs sherpa-onnx's JVM jars from the v2.0.3 release:
`sherpa-onnx-jvm-2.0.3.jar` and `sherpa-onnx-native-lib-win-x64-2.0.3.jar`.

    javac -cp "sherpa-onnx-jvm-2.0.3.jar;sherpa-onnx-native-lib-win-x64-2.0.3.jar" -d out KwsTest.java
    java -cp "sherpa-onnx-jvm-2.0.3.jar;sherpa-onnx-native-lib-win-x64-2.0.3.jar;out" KwsTest ../../app/src/main/assets/kws wake-last.wav

It prints which settings (volume, per-phrase boost and threshold) catch which "Hey Nova".
`WavCheck.java` prints the recording's loudness and how much of it is above 4 kHz (full-quality speech).

Lesson from the first helmet test (25 Nov 2026): a per-phrase boost of 2.0 or more made the detector miss
"Hey Nova" completely. Always check a change here before putting it in the app.

## Replay it the way the phone hears it

KwsTest feeds the raw recording, but the phone feeds headset audio to the detector at a fixed half
volume (`WakeWordListener.HEADSET_GAIN`). `GainTest.java` replays recordings exactly as the phone does
(100 ms chunks, the app's gain) and compares other gains, counting the phrases caught:

    javac -cp "<the two sherpa jars>" -d out GainTest.java
    java -cp "<the two sherpa jars>;out" GainTest ../../app/src/main/assets/kws wake-last.wav

Lesson from 27 Nov 2026: the automatic gain the app used since the first helmet ride (up to 6x, changing
every 100 ms) was never replayed on a recording. It made the detector miss "Hey Nova" on a clean R-01
recording at every setting, while every fixed gain caught it. Any processing the phone does before the
detector must be reproduced in these tests, or they measure something the phone doesn't hear.

When the phone hears loud speech but no "Hey Nova", it keeps the last 10 seconds as
`files/wake-miss-HHmmss.wav` (the last 5). Copy one off with
`adb exec-out run-as com.supernova.assistant cat files/wake-miss-HHmmss.wav > miss.wav` and replay it.

## "Hey Noba" (27 Nov 2026)

Bangla has no "v" sound, so "Nova" often comes out closer to "Noba". The wake model itself, used as a rough
recognizer on the user's missed clips, heard "hey noba", "nobod" and "over". Each candidate spelling was
tested on its own, then the whole list as the phone runs it (one stream, half volume, 1.5 / 0.25):

| List | user's missed clips caught (of 4) | all real + test clips | false wake-ups (9 clips without the phrase) |
|---|---|---|---|
| before | 1 | 12 | 0 |
| plus `▁HE Y ▁NO B A @HEY_NOBA` | 4 | 15 | 0 |

The clips without the phrase include "nobody", "I know", "a novel", "over and over" and "Lenovo" spoken by
the Windows voices (made with System.Speech at 16 kHz mono). "A NOVA" was rejected: it woke up on "a novel".

## "Hello Noba", "Hi Noba", and why not plain "Nova" (28 Nov 2026)

The user asked for "Hi Nova", "Hello Nova" and plain "Nova". The first two were already in the list; the
Noba spellings (the user's pronunciation) were not. Clips: the Windows voices (David, Zira) saying each
phrase three times, look-alike words ("nobody", "November", "innovation", "renovation", "Casanova", "a novel",
"Lenovo", ...), Bangla-like words ("nobo", "noboborsho", "nobab", ...), and 11 real recordings of other people's
talk near the user's phone. Phone mic, so full volume (`VariantTest -Dgain=1.0`, in this folder), the app's 1.5 / 0.25:

| List | phrases caught (TTS) | false wake-ups |
|---|---|---|
| before | 21 | 0 |
| plus `▁HI ▁NO B A @HI_NOBA` and `▁HE LL O ▁NO B A @HELLO_NOBA` | 27 (all six "Hello Noba"s) | 0 |
| plus plain `▁NO V A` | catches "Nova" | 6 (look-alikes such as "a novel", "Lenovo") |
| plain `▁NO V A`, threshold 0.35 / 0.45 / 0.55 / 0.65 | 11 / 7 / 6 / 5 of 12 | 3 / 2 / 1 / 1 |
| plus plain `▁NO B A` | some | 3 (incl. Bangla "nobo") |

So "Hello Noba" and "Hi Noba" were added and plain "Nova" was not: at no threshold does it stay quiet on
everyday words while still hearing "Nova". The user's real helmet clips are caught exactly as before.

Measurement trap: `spotter.createStream(keywords)` *adds* the given phrases to the ones in the spotter's
keywords file, so a "phrase on its own" row in VariantProbe is really "the app's list plus that phrase".
Compare rows against the list's own row, or build the spotter on an empty keywords file to test a phrase alone.

## The "Hey Nova" test records its whole minute

The one-minute test in Diagnostics saves everything the mic gave the detector as `files/wake-test-HHmmss.wav`
(the last 3), and logs each catch as `heard N at S s` from the start of the recording (gaps while the listener
restarts are silent, so the times line up). Daily-use misses (`wake-miss-*`) are only saved for loud speech:
on 28 Nov the user's quiet tries on the phone's mic never reached them. To find each missed try:

    adb exec-out run-as com.supernova.assistant cat files/wake-test-HHmmss.wav > test.wav

## Phone mic: call processing or plain? (28 Nov 2026, to be measured)

On the phone's own mic, "Hey Nova" listens through Android's call-style processing (VOICE_COMMUNICATION, so
the echo canceller can remove music from the phone's speaker). Twice on 28 Nov it caught the user's tries
for a few minutes and then none for 5+ minutes after a conversation, in a quiet room too, while the saved
misses held only other people's talk (the PC finds no wake phrase in them at any setting, and they are not
narrowband: up to 19 % of their energy is above 4 kHz). Two tools to find out:

- Diagnostics has a second test, "The same with the phone's plain mic" (VOICE_RECOGNITION, no call
  processing, no echo canceller). Run both in the same place and compare the counts and the recordings.
- Starting Nova by hand while "Hey Nova" was listening keeps the last 10 s as `files/wake-manual-HHmmss.wav`
  (the last 5): the moment the user gives up and presses the button is right after the missed tries.
