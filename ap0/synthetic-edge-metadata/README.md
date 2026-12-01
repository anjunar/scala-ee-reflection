# ap0/synthetic-edge-metadata: golden oracle of the generator (ABI 2)

The generated metadata of the edge cases of the synthetic module (`ap0/synthetic (package synth.edge only)`) and its decoded model, as the generator of ABI 2 emits them
(docs/phase1/abi2.md, architecture document 10.9 "Inspection"). This directory is no sbt project and is on no classpath.

* `src/main/scala`, `src/main/resources`: the generated sources and the service file.
* `model.txt`: the decoded model, the generator's `--report`: what the runtime reads from the encoded specifications
  and the encoded index, in a readable, stable form.

`sbt ap0GoldenTest` runs the generator through its command line twice and compares both runs, and the output the build
compiled, with these files byte for byte. After a deliberate change of the generator, `sbt ap0GoldenUpdate` rewrites
them; review the diff before committing it.

Until ABI 2 this directory held the hand-written ABI 1 oracle of AP0 (docs/ap0/runtime-half.md, section 8); it is in the
history. That ABI 2 describes the same as ABI 1 is shown by the registry dumps of docs/phase1/evidence, not by these
files. Line endings are LF on every platform (.gitattributes).
