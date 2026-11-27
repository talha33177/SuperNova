#!/usr/bin/env bash
# How Nova's conversations went, from the phone's lab log, to compare before and after a change.
#
#   adb exec-out run-as com.supernova.assistant cat files/lab-log.txt > lab-log.txt
#   tools/live/conversation-stats.sh lab-log.txt [from-line]
#
# The log has times but no dates and spans several days, so choose the part to measure by line number,
# for example the "[PHONE]" line of the app start after an install:  grep -n '\[PHONE\]' lab-log.txt
#
# Baseline (24-27 Nov 2026, 58 Live conversations, before the 28 Nov turn-taking change): 37 % of your
# turns ended mid-sentence, 37 % were one or two words, Nova was cut off on 32 % of her turns, said
# "say that again" on 11 %, and answered 0.16 s after you stopped (median).
set -euo pipefail
log="$1"
from="${2:-1}"
part=$(tail -n +"$from" "$log")
count() { printf '%s\n' "$part" | grep -cE "$1" || true; }
pct() { if [ "$2" -gt 0 ]; then echo "$(( 100 * $1 / $2 )) %"; else echo "-"; fi; }

sessions=$(count '\[LIVE\] Connected in')
you=$(count '\[LIVE\] You said:')
nova=$(count '\[LIVE\] Nova said:')
said=$(printf '%s\n' "$part" | grep -E '\[LIVE\] You said:' | sed 's/.*You said: "//; s/"$//' || true)
cut=$(printf '%s\n' "$said" | grep -cvE '[.?!]$|^$' || true)
short=$(printf '%s\n' "$said" | awk 'NF > 0 && NF <= 2' | wc -l)
talkedOver=$(count 'You talked over Nova')
again=$(printf '%s\n' "$part" | grep -E '\[LIVE\] Nova said:' | grep -ciE 'say that again|didn.t (quite )?(catch|get) that' || true)
median() { sort -n | awk '{a[NR]=$1} END { if (NR) print a[int((NR+1)/2)] " ms (p90 " a[int(NR*0.9)+1] " ms, n=" NR ")"; else print "-" }'; }

echo "Live conversations:                $sessions"
echo "Your turns / Nova's turns:         $you / $nova"
echo "Your turns ending mid-sentence:    $cut ($(pct "$cut" "$you"))"
echo "Your turns of 1-2 words:           $short ($(pct "$short" "$you"))"
echo "Nova cut off by talking:           $talkedOver ($(pct "$talkedOver" "$nova") of her turns)"
echo "Nova: \"say that again\":            $again ($(pct "$again" "$nova") of her turns)"
echo "Answer starts after you stop:      $(printf '%s\n' "$part" | grep -oE 'Nova started answering [0-9]+ ms' | grep -oE '[0-9]+' | median)"
echo "Instant start, Gemini ready after: $(printf '%s\n' "$part" | grep -oE 'Instant start: Gemini ready [0-9]+ ms' | grep -oE '[0-9]+' | median)"
echo "\"Hey Nova\" heard:                  $(count '\[WAKE\] Heard')   missed attempts saved: $(count 'no "Hey Nova": saved')"
