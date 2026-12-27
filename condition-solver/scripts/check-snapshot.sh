#!/bin/sh
# Writes the full `--check` output of every example spec into one file per spec, so that two builds can be compared line by line.
# The comparison shows changed explanations as well as changed verdicts, which a comparison of verdicts alone misses.
#
# Usage: scripts/check-snapshot.sh <installed binary> <output folder>
# Example, comparing the last commit with the working tree:
#   git worktree add ../base HEAD && base=../base/condition-solver && (cd ../base && ./gradlew -q :condition-solver:installDist)
#   scripts/check-snapshot.sh $base/build/install/condition-solver/bin/condition-solver /tmp/before
#   ../gradlew -q :condition-solver:installDist
#   scripts/check-snapshot.sh build/install/condition-solver/bin/condition-solver /tmp/after
#   diff -r /tmp/before /tmp/after
set -eu
bin=$1
out=$2
root=$(cd "$(dirname "$0")/.." && pwd)
velle=$(cd "$root/.." && pwd)
mkdir -p "$out"
for spec in "$root"/examples/*.velle "$root"/examples/z3-parity/*.velle "$root"/mutants/*/*.velle "$velle"/examples/*/*.velle; do
    [ -f "$spec" ] || continue
    name=$(echo "$spec" | sed "s|^$root/||; s|^$velle/|velle/|; s|/|__|g")
    # Lines that hold a time in milliseconds change from run to run, so they are left out.
    "$bin" --check "$spec" 2>&1 | grep -v -E '[0-9]+ ?ms\b' > "$out/$name.txt" || true
done
