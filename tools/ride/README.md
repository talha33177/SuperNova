# Ride recordings

While Nova is on and a headset is connected, the phone writes one line a second of how it moves, for building
crash detection from real rides later (Settings, "Record ride motion"). It never keeps where you are and it never
alerts anyone. Files stay on the phone for 7 days: `files/ride-YYYYMMDD.csv`, one per day.

## Getting the files onto the PC

```
adb exec-out run-as com.supernova.assistant ls files | grep ride-
adb exec-out run-as com.supernova.assistant cat files/ride-20261128.csv > ride-20261128.csv
```

(On Git Bash, put `MSYS_NO_PATHCONV=1` in front of `adb shell` commands that contain paths.)

The lab log also has a `[RIDE]` line when recording starts, one per jolt (at most every 30 s), and a summary when it
stops: `Ride recorded: 42 min, top speed 48 km/h, biggest jolt 4.1 g at 17:23:05, 7 seconds over 3 g.`

## Columns

| Column | Meaning |
|---|---|
| `time` | The second, phone's local time (HH:mm:ss) |
| `samples` | Accelerometer readings in that second (about 50; fewer means the phone held them back) |
| `peak_g` | The strongest pull. 1 g is lying still; potholes and hard braking show up here, a crash would too |
| `mean_g` | The average pull |
| `min_g` | The weakest pull. Near 0 g the phone was falling |
| `jerk_g_per_s` | The sharpest change in pull between two readings |
| `turn_deg_per_s` | The fastest turn (gyroscope); empty without one |
| `speed_kmh` | Speed when another app (Google Maps navigating) had a GPS fix that second; usually empty |

## What to look for before building a detector

Normal rides first: how high `peak_g` and `jerk_g_per_s` go on bad roads, speed bumps and hard braking, with the
phone in the pocket. A crash detector has to stay quiet through all of that, so the thresholds must come from these
files, not from guesses. A dropped phone (high `peak_g` straight after `min_g` near 0, then stillness at 1 g) is the
closest safe thing to a test.
