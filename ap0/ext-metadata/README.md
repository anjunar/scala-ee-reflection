# ap0/ext-metadata: golden oracle of the generator (ABI 3, private access)

The generated metadata of the extension corpus `ap0/ext` and its decoded model (docs/phase1/annotations-and-private-
access.md, milestone 3; architecture document 10.6, ADR-027). This directory is no sbt project and is on no classpath.
`Vault`, `OrderRecord` (`derives PrivateAccess`) and `Box` (the `val` form) show the delegation to the class
author's accessor: the field `access` with the compile-time check `PrivateAccess.checked`, `accessorLayout`, the
delegating cases, the `privateAccess` layout and the members' visibility in `model.txt`, and a module of ABI 3.

`sbt ap0GoldenTest` compares two command-line runs of the generator and the build's own output with these files byte
for byte; `sbt ap0GoldenUpdate` rewrites them after a deliberate change (review the diff). Line endings are LF on
every platform (.gitattributes).
