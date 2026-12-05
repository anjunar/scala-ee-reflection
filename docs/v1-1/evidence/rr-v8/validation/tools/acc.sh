#!/bin/bash
# acc.sh <name> [invert]: Validation's scripted test validation/diagnostics against the Reflection candidate <name>
# (bisect/<name>/src, published into bisect/<name>/ivy by setup.sh). Publishes the Scala.js rows of the api and the
# runtime first (Validation's scriptedDependencies publish core.js). With "invert", the scratch copy's two v201a lines
# are inverted for 1.1, where RR-V1 describes Plain: `-> v201a/validationCheck` becomes `> ...` (the check passes) and
# `> expect v201a error V201` becomes `-> ...` (no V201). The run of 1.1 in acceptance-diagnostics.txt inverted the
# second line first only, stopped at the first ("Command succeeded but failure was expected") and was repeated so.
# Counts by `\b<code>\b` also match file names (V112.scala, V206.scala) in R101 and R110 lines.
set -e
NAME=$1
B=<bisect>
D=$B/$NAME
export SBT_OPTS="-Xmx6g -Xss4M"
IVY="-Dsbt.ivy.home=$D/ivy"
cd $D/src
sbt --server -batch "$IVY" scalaEeReflectionApiJS/publishLocal scalaEeReflectionRuntimeJS/publishLocal > $D/publish-js.log 2>&1 \
  || { echo "$NAME JS publish FAILED, see $D/publish-js.log"; exit 1; }
echo "$NAME JS published"
T=$D/val/sbt-scala-ee-validation/src/sbt-test/validation/diagnostics/test
if [ "$2" = "invert" ]; then
  sed -i -e 's/^-> v201a\/validationCheck/> v201a\/validationCheck/' -e 's/^> expect v201a error V201/-> expect v201a error V201/' $T
fi
grep -n "v201a" $T
cd $D/val
start=$(date +%s)
sbt --server -batch "$IVY" "plugin/scripted validation/diagnostics" > $D/scripted-diagnostics.log 2>&1 && rc=0 || rc=$?
echo "$NAME scripted exit $rc in $(( $(date +%s) - start )) s"
for c in V201 R101 R110 V112 V206; do echo "$c: $(grep -c "\b$c\b" $D/scripted-diagnostics.log)"; done
