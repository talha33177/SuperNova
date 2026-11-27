# Gemini Live checks

Measure how Gemini Live behaves with your own key, on the PC, before a change goes on the phone.

```
java tools/live/LiveCheck.java blocking   # Nova's send actions marked BLOCKING (what the app does)
java tools/live/LiveCheck.java default    # the model's default behaviour
```

It asks Gemini by text to send your location, holds the phone's answer back for 4 seconds, and reports
whether Gemini kept talking meanwhile, then what it said once the answer came. Nothing is sent to
anyone: the action is only pretended.

Needs `gemini.key=...` in `nova-keys.properties` (gitignored; the key is never printed).

## Measuring conversations

`conversation-stats.sh` reads the phone's lab log and prints how the Live conversations went: turns that
ended mid-sentence, one- or two-word turns, how often Nova was cut off or said "say that again", how soon
she answered, and how fast the instant start got Gemini ready. Run it on the part of the log after a
change (by line number, since the log has no dates) and compare with the baseline in the script.
