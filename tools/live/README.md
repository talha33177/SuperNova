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
