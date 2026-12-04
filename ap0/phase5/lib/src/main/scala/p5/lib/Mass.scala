package p5.lib

/** Phase 6a (11.7, after the merge of part T): an opaque type of another module than the fixture's, whose underlying
  * type the fixture cannot see. The fixture's `com.acme.proxy.Scale` takes it as a constructor parameter, so the
  * placeholder of its delegating class proxy (S5) names this module's opaque type (check 24).
  */
object Mass:
  opaque type Grams = Int
  object Grams:
    def apply(g: Int): Grams = g
  extension (g: Grams) def amount: Int = g
