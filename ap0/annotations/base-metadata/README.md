# ap0/annotations/base-metadata: golden oracle of the generator (ABI 2, effective annotations)

The generated metadata of the annotation fixture module `ap0/annotations/base` and its decoded model
(docs/phase1/annotations-and-private-access.md, milestone 2; architecture document 8.7, 10.9). This directory is no
sbt project and is on no classpath. `model.txt` shows the additions of 8.7 that the encoded specifications carry
as extension records of format 2: `overrides`, annotations `copied from` an ancestor without descriptor, the
module's `notInherited` annotation classes and the index's `copiedAnnotations`.

`sbt ap0GoldenTest` compares two command-line runs of the generator and the build's own output with these files byte
for byte; `sbt ap0GoldenUpdate` rewrites them after a deliberate change (review the diff). Line endings are LF on
every platform (.gitattributes).
