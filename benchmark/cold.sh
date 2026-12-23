#!/bin/sh
# cold.sh <ime-package> [times] : CPU time the keyboard's main thread spends starting up in a fresh process.
P=$1; I=$P/com.parakey.keyboard.ParakeyImeService
OTHER=com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME
for i in $(seq 1 ${2:-3}); do
  adb shell ime set $OTHER >/dev/null; sleep 1
  adb shell "kill \$(pidof $P) 2>/dev/null"; sleep 1
  adb shell "simpleperf record --app $P -e cpu-clock -f 4000 -g --duration 5 -o /data/local/tmp/cold.data >/dev/null 2>&1" &
  sleep 1.5; adb shell ime set $I >/dev/null; wait
  T=$(adb shell "simpleperf report -i /data/local/tmp/cold.data --sort comm,tid 2>/dev/null" | awk '/%/{print $3; exit}')
  PID=$(adb shell pidof $P | tr -d '\r')
  adb shell "simpleperf report -i /data/local/tmp/cold.data --tids $PID --children --sort symbol 2>/dev/null" > /tmp/parakey-cold.txt
  N=$(awk '/^Event count/{print $3; exit}' /tmp/parakey-cold.txt)
  awk -v n="$N" -v i="$i" '/SuggestionEngine.initialize$/&&!a{a=$1} /ParakeyImeService.onCreate$/&&!b{b=$1} /handleBindApplication$/&&!c{c=$1} END{printf "run %s: main thread %.0f ms, onCreate %.0f ms, dictionary load %.0f ms\n", i, n/1e6, n/1e8*b, n/1e8*a}' /tmp/parakey-cold.txt
done
