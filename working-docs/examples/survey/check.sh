#!/bin/sh
# Compiles every example here and prints its diagnostics.
# A file named *-refused* is expected to fail. A file named *-accepted* passes validation
# although the Reference does not admit what it says; see README.md. The rest pass.
# Run `./gradlew :compiler:jar` first: it builds compiler/build/libs/compiler.jar and writes the
# classpath beside it (JavaSMT, Z3's Java bindings, the Kotlin standard library) to compiler-classpath.txt.
# Exits 3, as skills/velle-design/scripts/velle does, when this machine cannot run the compiler.
cd "$(dirname "$0")/out" || exit 1
LIBS=/Users/daveclay/code/velle/compiler/build/libs
[ -f "$LIBS/compiler-classpath.txt" ] || { echo "run ./gradlew :compiler:jar first: $LIBS/compiler-classpath.txt is missing" >&2; exit 3; }
CP="$LIBS/compiler.jar:$(cat "$LIBS/compiler-classpath.txt")"
OUTPUT=$(mktemp)
for f in ../*.velle; do
    name=$(basename "$f" .velle)
    printf '== %s\n' "$name"
    java -cp "$CP" velle.GenerateKt "$f" Ex > "$OUTPUT" 2>&1
    status=$?
    grep -v '^\s*at ' "$OUTPUT" | grep -v '^wrote' | sed 's/^Exception in thread "main" //'
    if [ "$status" -eq 3 ]; then rm -f "$OUTPUT"; exit 3; fi
done
rm -f "$OUTPUT"
