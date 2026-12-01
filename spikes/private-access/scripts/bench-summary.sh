#!/usr/bin/env bash
# Summarises the benchmark evidence: for every timed-loop workload, the median of each run side by side, and for JMH
# the score and error of each run. Writes docs/ap0r/q10-evidence/q4-summary.txt.
#
#   bash scripts/bench-summary.sh
set -euo pipefail
cd "$(dirname "$0")/../../../docs/ap0r/q10-evidence"
{
  echo "# Question 4: medians in ns per operation of each run (timed loops), JMH score +- error (HotSpot)."
  echo "# Produced by spikes/private-access/scripts/bench-summary.sh from the q4-*.txt files of this directory."
  for platform in native-image js scala-native; do
    files=$(ls q4-bench-$platform-*.txt 2>/dev/null | sort) || true
    [ -n "$files" ] || continue
    echo
    echo "## timed loops, $platform: $(echo $files | tr '\n' ' ')"
    for f in $files; do echo "#   $f: $(grep -m1 '^# machine before the run' "$f" | tr -d '\r' || echo '# machine before the run: not recorded')"; done
    labels=$(grep -h "ns/op" $files | tr -d '\r' | sed 's/ \{2,\}[0-9.]* ns\/op.*//' | awk '!seen[$0]++')
    while IFS= read -r label; do
      [ -n "$label" ] || continue
      line=$(printf '%-52s' "$label")
      for f in $files; do
        v=$(grep -F "$label " "$f" | tr -d '\r' | sed -n 's/.* \([0-9.]*\) ns\/op (range \([0-9.]*\) to \([0-9.]*\)).*/\1 (\2-\3)/p' | head -1)
        line="$line  $(printf '%-22s' "${v:--}")"
      done
      echo "$line"
    done <<< "$labels"
  done
  for compiler in graal c2; do
    files=$(ls q4-jmh-$compiler-*.txt 2>/dev/null | sort) || true
    [ -n "$files" ] || continue
    echo
    echo "## JMH, $compiler: $(echo $files | tr '\n' ' ')"
    for f in $files; do echo "#   $f: $(grep -m1 '^# machine before the run' "$f" | tr -d '\r' || echo '# machine before the run: not recorded')"; done
    # result lines of the forked JMH run, without sbt's [info] prefix: "HydrateBenchmark.b_spi  avgt  5  8,288 ±  2,233  ns/op"
    benches=$(grep -h "^HydrateBenchmark\.[a-z_]* .*avgt" $files | awk '{print $1}' | awk '!seen[$0]++')
    for b in $benches; do
      line=$(printf '%-28s' "$b")
      for f in $files; do
        v=$(grep "^$b .*avgt" "$f" | tr -d '\r' | awk '{print $4 " +- " $6}' | head -1)
        line="$line  $(printf '%-20s' "${v:--}")"
      done
      echo "$line"
    done
  done
} > q4-summary.txt
cat q4-summary.txt
