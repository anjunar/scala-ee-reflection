package p4

// Phase 6 (docs/phase6/types.md; milestone 6 of phase 4): top-level definitions. The wrapper the compiler writes around
// them, `p4.TopLevel$package`, is described as an object; TopLevelMore.scala adds a second wrapper to the package, and
// TopLevelTypes.scala declares only types, so it has none.

val topAnswer: Int = 42

var topCounter: Int = 0

def twice(x: Int): Int = 2 * x

/** An F-bounded top-level method: through a generic helper. */
def firstOf[T <: Comparable[T]](a: T, b: T): T = if a.compareTo(b) <= 0 then a else b

def greet(name: String, greeting: String = "Hello"): String = greeting + ", " + name

extension (s: String) def shout: String = s.toUpperCase + "!"

private def hidden(): Int = 1
