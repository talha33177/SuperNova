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
