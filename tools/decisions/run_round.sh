#!/usr/bin/env bash
# Runs one Decisions lab round on a phone, unattended, and brings the raw scores back.
# usage: bash tools/decisions/run_round.sh <adb serial> <round> [<round>.json to push]
# It only touches com.lattice.debug: it opens the lab, waits, and copies one results file.
set -euo pipefail
export MSYS_NO_PATHCONV=1
serial="$1"; round="$2"; push="${3:-}"
[[ "$round" =~ ^[A-Za-z0-9_-]{1,40}$ ]] || { echo "bad round name"; exit 2; }
dir=/sdcard/Android/data/com.lattice.debug/files/decisions
here="$(cd "$(dirname "$0")" && pwd)"; out="$here/$round.results.jsonl"
adb -s "$serial" shell pm path com.lattice.debug >/dev/null || { echo "Lattice debug is not installed"; exit 1; }
if [ -n "$push" ]; then adb -s "$serial" shell mkdir -p "$dir"; adb -s "$serial" exec-in "cat > $dir/$round.json" < "$push"; fi
adb -s "$serial" shell rm -f "$dir/$round.results.jsonl"
adb -s "$serial" shell am start -S -n com.lattice.debug/com.lattice.debug.DecisionLabActivity --es round "$round" >/dev/null
for _ in $(seq 1 120); do
  sleep 5
  last=$(adb -s "$serial" exec-out "tail -n 1 $dir/$round.results.jsonl 2>/dev/null" || true)
  if grep -q '"end"' <<<"$last"; then
    adb -s "$serial" exec-out cat "$dir/$round.results.jsonl" > "$out"
    echo "$last"; echo "saved $(wc -l < "$out") lines"; grep -q '"done"' <<<"$last"; exit $?
  fi
done
echo "no end after 10 minutes"; exit 1
