package p4

// Phase 6 (docs/phase6/types.md; CDI RR-23): an override of a Java method that declares a checked exception. The
// compiler records `@throws[Exception]` on `close` itself; the generator does not report it (R102), while a `@throws`
// written in source keeps its diagnostic.

final class Closer extends AutoCloseable:
  var closed: Boolean = false
  def close(): Unit   = closed = true

final class Thrower:
  @throws[java.io.IOException]
  def read(): Int = 1
