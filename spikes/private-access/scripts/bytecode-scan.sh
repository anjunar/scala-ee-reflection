#!/usr/bin/env bash
# Question 2: does the macro's output pass the coding rules of architecture 13.1? Scans the JVM class files of the
# fixture (first pass: classes, companions, and the anonymous accessor classes the macro expanded) and of meta (the
# generated-class stand-ins) with javap, and counts per class file:
#   indy      invokedynamic instructions (rule 8: none in generated code)
#   lazy      lazy-val machinery: fields or methods named *$lzy*, VarHandle (rule 2)
#   classtag  references to scala.reflect.ClassTag (rule 3)
#   reflect   references to java.lang.reflect or MethodHandles (ADR-007)
# The macro's output is the `$$anon` classes and the given's initialiser in the companion (`C$`).
#
#   bash scripts/bytecode-scan.sh > ../../docs/ap0r/q10-evidence/q2-bytecode-scan.txt
set -euo pipefail
cd "$(dirname "$0")/.."
JAVAP="${JAVA_HOME}/bin/javap"
[ -x "$JAVAP" ] || JAVAP="${JAVA_HOME}/bin/javap.exe"
printf '%-52s %5s %5s %9s %8s\n' "class file" indy lazy classtag reflect
for dir in target/out/jvm/scala-3.9.0/fixture/classes target/out/jvm/scala-3.9.0/meta/classes target/out/jvm/scala-3.9.0/annotuse/classes; do
  [ -d "$dir" ] || continue
  echo "# $dir"
  find "$dir" -name '*.class' | sort | while read -r f; do
    code=$("$JAVAP" -c -p -v "$f" 2>/dev/null)
    indy=$(grep -c 'invokedynamic' <<<"$code" || true)
    lazy=$(grep -cE '\$lzy|java/lang/invoke/VarHandle' <<<"$code" || true)
    ctag=$(grep -c 'scala/reflect/ClassTag' <<<"$code" || true)
    refl=$(grep -cE 'java/lang/reflect/|java/lang/invoke/MethodHandles' <<<"$code" || true)
    printf '%-52s %5s %5s %9s %8s\n' "${f#$dir/}" "$indy" "$lazy" "$ctag" "$refl"
  done
done
echo
echo "# invokedynamic sites, with the method that contains them"
for f in $(find target/out/jvm/scala-3.9.0/fixture/classes target/out/jvm/scala-3.9.0/meta/classes -name '*.class' | sort); do
  "$JAVAP" -c -p "$f" 2>/dev/null | awk -v file="${f##*/classes/}" '
    /^  [a-z].*\(.*\);$/ || /^  [a-z].*\(.*\) throws/ { method = $0 }
    /invokedynamic/ { sub(/^ +/, "", method); print file ": " method " -> " $0 }'
done
echo
echo "# The lazy given of a companion (javap -p), as an example"
"$JAVAP" -p 'target/out/jvm/scala-3.9.0/fixture/classes/ext/OrderRecord$.class'
echo
echo "# Members of a class after the expansion (javap -p): what the accessor made public"
"$JAVAP" -p 'target/out/jvm/scala-3.9.0/fixture/classes/ext/OrderRecord.class' 'target/out/jvm/scala-3.9.0/fixture/classes/ext/Vault.class' 'target/out/jvm/scala-3.9.0/fixture/classes/ext/Lonely.class'
