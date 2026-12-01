#!/usr/bin/env bash
# Question 5 on Scala Native: what the linker reports for the four synthetic programs before the first clang call
# (classes and methods after optimisation, LLVM IR files and bytes, debug mode). Usage: tools/native-reachability.sh
# from spikes/scala-js-native after running each synth*Native/nativeLink (README).
cd "$(dirname "$0")/.." || exit 1
for p in Bare Reach Meta MetaReach; do
  case $p in Bare) log=target/synth-native-link-bare.txt;; *) log=target/link-synth${p}Native.txt;; esac
  dir=target/out/native0.5/scala-3.9.0/synth$(echo $p | tr 'A-Z' 'a-z')native/native/generated
  after=$(grep -h 'after optimization' "$log" | sed 's/.*Discovered //; s/ after optimization//')
  echo -e "$p\t$after\t$(ls $dir/*.ll | wc -l) .ll files\t$(cat $dir/*.ll | wc -c) bytes of LLVM IR"
done
