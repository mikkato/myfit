#!/usr/bin/env bash
# fetch.sh — перекачать исходные SVG пачки ui3_* (см. manifest.json).
# Самоделки (selfmade_*.svg) в downloads/ лежат руками — они не качаются.
# Запуск из tools/icons: bash fetch.sh
set -u
cd "$(dirname "$0")/downloads" || exit 1
L="https://raw.githubusercontent.com/lucide-icons/lucide/main/icons"
T="https://unpkg.com/@tabler/icons@latest/icons/outline"
TF="https://raw.githubusercontent.com/tabler/tabler-icons/main/icons/filled"
ok=0; fail=""

pull() { # pull <out-имя> <url>
  if curl -sfL -o "$1" "$2"; then ok=$((ok+1)); else fail="$fail $1"; fi
}

# --- Lucide (ISC): базовый stroke-стек ---
for n in scan-barcode circle-user egg salad beef apple plus footprints weight cpu \
         sparkles moon glass-water flame target chart-line chart-column heart \
         heart-pulse person-running camera calendar-days bell timer battery-medium \
         trophy droplet map-pin mountain dumbbell bike person-swimming croissant \
         fish avocado carrot banana chart-pie pizza; do
  pull "lucide_$n.svg" "$L/$n.svg"
done
# lucide main ветка переименовала/переехала bike — берём из pinned lucide-static
pull "lucide_bike.svg" "https://unpkg.com/lucide-static@latest/icons/bike.svg"

# --- Tabler (MIT): outline ---
for n in bowl message settings stopwatch device-watch coffee; do
  pull "tabler_$n.svg" "$T/$n.svg"
done
# --- Tabler filled: дуум трёх табов ---
for n in bowl message settings; do
  pull "tabler_$n-filled.svg" "$TF/$n.svg"
done

echo "downloaded: $ok"
[ -n "${fail// /}" ] && { echo "FAILED:${fail}"; exit 1; } || echo "all ok"
