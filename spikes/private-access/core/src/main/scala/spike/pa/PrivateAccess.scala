package spike.pa

/** Index-based access to the private and protected members of one class `T`, created by [[PrivateAccess.derived]]
  * inside the companion object of `T`, where the language grants access to them (Q-10 of the architecture document).
  *
  * The shape follows the generated-code SPI (`ClassMetadata` of ABI 2): an abstract class, one method per operation,
  * one index space per operation, every method throwing by default. The indices are positions in [[layout]], which
  * [[Layout.render]] computes from the class's symbols, the same function on both sides: inside the macro at expansion
  * time and inside the generator from TASTy.
  *
  * Nothing here or in the expanded code is reflective; the expansion is an ordinary anonymous class in the companion.
  */
abstract class PrivateAccess[T]:

  /** The members this accessor dispatches, in index order: the text of [[Layout.render]] at expansion time. */
  def layout: String

  def construct(index: Int, args: Array[Any]): T = PrivateAccess.noSuchMember(layout, index)

  def get(index: Int, target: T): Any = PrivateAccess.noSuchMember(layout, index)

  def set(index: Int, target: T, value: Any): Unit = PrivateAccess.noSuchMember(layout, index)

  def invoke(index: Int, target: T, args: Array[Any]): Any = PrivateAccess.noSuchMember(layout, index)

object PrivateAccess:

  /** Expands, in the companion object of `T`, to an accessor of `T`'s own private and protected members. Fails at
    * compile time anywhere else. Used by `derives PrivateAccess` or by an explicit `given`/`val` in the companion.
    */
  inline def derived[T]: PrivateAccess[T] = ${ PrivateAccessMacro.derive[T] }

  /** Probe only (question 1 of the spike): the same expansion without the expansion-site check and with the members
    * the language does not let the companion reach (`private[this]`, parameters without accessor, private members of
    * superclasses). Shows what the compiler itself checks in macro output.
    */
  inline def uncheckedDerived[T]: PrivateAccess[T] = ${ PrivateAccessMacro.deriveUnchecked[T] }

  /** Called by generated code (the second pass): `expected` is the layout the generator computed from TASTy. Expands
    * to `expected` if the class, as compiled in the first pass, still has that layout, and fails compilation otherwise.
    */
  inline def checkedLayout[T](inline expected: String): String = ${ PrivateAccessMacro.checkLayout[T]('expected) }

  /** Called by generated code at run time (`ClassMetadata.verifyPrivateAccess`): fails if the accessor compiled into
    * the companion was expanded for a different layout than the one the generator recorded.
    */
  def verify(className: String, expected: String, accessor: PrivateAccess[?]): Unit =
    val actual = accessor.layout
    if actual != expected then
      throw new StaleAccessorException(
        "stale private accessor for " + className + ": the generated metadata expects the layout [" + expected +
          "], the accessor in the companion was expanded for [" + actual + "]; compile again"
      )

  /** Default case of every dispatch method of an accessor. Framework code: string concatenation is allowed here. */
  def noSuchMember(layout: String, index: Int): Nothing =
    throw new IndexOutOfBoundsException("no private member with index " + index + " in layout [" + layout + "]")

  /** Thrown by the runtime stand-in when the accessor compiled into the companion and the generated metadata disagree. */
  final class StaleAccessorException(message: String) extends RuntimeException(message)
