# ap0/domain-metadata: golden oracle for the generator

These files were written by hand, in the shape the generator emits, during the first piece of AP0
(`docs/ap0/runtime-half.md`). Since the generator exists (`reflection-compiler`, `docs/ap0/report.md`), the build
generates the metadata of `ap0/domain` itself; this directory is **no longer an sbt project and is on no classpath**.

It is kept only as the oracle of the golden test: `sbt ap0GoldenTest` runs the generator through its command line
twice and compares both runs, and the output the build compiled, with `src/main/scala` and `src/main/resources` here,
byte for byte.

The shape and the rules behind it are described in `docs/ap0/runtime-half.md`, section 8, and in the Scaladoc of
`anjunar.reflection.spi`.
