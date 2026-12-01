#!/usr/bin/env bash
# Question 5 on Scala Native: sizes of the four synthetic executables (docs/platforms/spike.md 6.3).
# Usage, from spikes/scala-js-native after the four nativeLink runs of the README:
#   bash tools/native-sizes.sh <label>        copies the executables to target/measure/native-<label>/, runs each once,
#                                              and prints the sizes and the derived per-class numbers (divisor 1,112)
label=${1:?label, for example debug or release-fast}
cd "$(dirname "$0")/.." || exit 1
dir=target/measure/native-$label
mkdir -p "$dir"
declare -A size
for p in bare reach meta metareach; do
  exe=target/out/native0.5/scala-3.9.0/synth${p}native/synth${p}native.exe
  cp "$exe" "$dir/$p.exe"
  size[$p]=$(stat -c %s "$dir/$p.exe")
  echo -e "$p\t${size[$p]} bytes\t$("$dir/$p.exe" 2>/dev/null | head -1)"
done
n=1112
b=${size[bare]}; r=${size[reach]}; m=${size[meta]}; mr=${size[metareach]}
own=$((mr - m)); app=$((r - b - own)); meta=$((m - b - app))
awk -v b=$b -v r=$r -v m=$m -v mr=$mr -v own=$own -v app=$app -v meta=$meta -v n=$n 'BEGIN {
  printf "growth with metadata (meta - bare): %d bytes = %.1f per class\n", m - b, (m - b) / n
  printf "reach main own code (meta+reach - meta): %d bytes\n", own
  printf "application code made reachable (reach - bare - own): %d bytes = %.1f per class\n", app, app / n
  printf "metadata (growth - application): %d bytes = %.1f per class\n", meta, meta / n
}'
