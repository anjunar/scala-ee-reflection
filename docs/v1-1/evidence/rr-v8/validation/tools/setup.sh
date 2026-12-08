#!/bin/bash
# setup.sh <name> <commit>: Reflection at <commit>, published (JVM only) into bisect/<name>/ivy; a copy of Scala EE
# Validation (without target, docs, ap0, spikes) built against it; writes bisect/<name>/bench-cp.txt.
set -e
NAME=$1; COMMIT=$2
B=<bisect>
R=<projects>/scala-ee-reflection/.claude/worktrees/loving-faraday-6fc495
V=<projects>/scala-ee-validation
D=$B/$NAME
rm -rf $D; mkdir -p $D/src $D/val $D/ivy
export SBT_OPTS="-Xmx6g -Xss4M"
IVY="-Dsbt.ivy.home=$D/ivy"
git -C $R archive --format=tar $COMMIT | tar -x -C $D/src
VER=$(tr -d '\r' < $D/src/version.sbt | grep -o '"[^"]*"' | tr -d '"')
echo "# $NAME: $COMMIT ($(git -C $R log -1 --format='%h %s' $COMMIT)), version $VER" | tee $D/info.txt
cd $D/src
sbt --server -batch "$IVY" scalaEeReflectionApi/publishLocal scalaEeReflectionRuntime/publishLocal \
  scalaEeReflectionCompiler/publishLocal sbtScalaEeReflection/publishLocal > $D/publish.log 2>&1 \
  || { echo "$NAME publish FAILED, see $D/publish.log"; exit 1; }
echo "$NAME published"
tar -C $V --exclude=./target --exclude=./docs --exclude=./ap0 --exclude=./spikes --exclude=./.git --exclude=./.bsp \
  --exclude=./.idea --exclude='*/target' -cf - . | tar -C $D/val -xf -
sed -i "s/^lazy val reflectionV = \"[^\"]*\"/lazy val reflectionV = \"$VER\"/" $D/val/build.sbt
sed -i "s/\"sbt-scala-ee-reflection\" % \"[^\"]*\"/\"sbt-scala-ee-reflection\" % \"$VER\"/" $D/val/project/plugins.sbt
grep -n "reflectionV = \|sbt-scala-ee-reflection\" %" $D/val/build.sbt $D/val/project/plugins.sbt | tee -a $D/info.txt
cd $D/val
sbt --server -batch "$IVY" writeClasspath bench/Compile/packageBin > $D/val.log 2>&1 \
  || { echo "$NAME validation build FAILED, see $D/val.log"; exit 1; }
cp $D/val/target/bench-cp.txt $D/bench-cp.txt
echo "$NAME built: $(tr ';' '\n' < $D/bench-cp.txt | grep -c . ) class-path entries; reflection: $(tr ';' '\n' < $D/bench-cp.txt | grep -o 'scala-ee-reflection-[a-z]*_3[^\\/]*' | sort -u | tr '\n' ' ')"
