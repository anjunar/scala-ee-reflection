package com.anjunar.scalaee.reflection

import com.anjunar.scalaee.reflection.internal.quoted.PrivateAccessMacro

/** Index-based access to the private and protected members of one class `T` (architecture document 10.6, ADR-027),
  * created by [[PrivateAccess.derived]] inside the companion object of `T`, where the language grants access to them.
  * The class author opts in per class:
  *
  * {{{
  * final class OrderRecord private () derives PrivateAccess:
  *   private var id: Long = 0L
  *   ...
  *
  * // a generic class, or an author who prefers a plain val (no lazy val in the companion): the accessor of the class
  * // applied to the upper bounds of its type parameters
  * object Box:
  *   val access: PrivateAccess[Box[Any]] = PrivateAccess.derived
  * }}}
  *
  * `derives` compiles to a lazy given in the companion, whose initialiser uses the compiler's lazy-val support
  * (`VarHandle`, `MethodHandles.lookup`). That is compiler output in the author's companion, not framework or generated
  * code, and ADR-027 accepts it; the `val` form avoids it. The macro's own expansion follows 13.1: an anonymous class
  * with one `match` on literal indices per operation, no lambdas, no string concatenation, no lazy val, no reflection.
  *
  * The generator finds the accessor in TASTy by its type, gives the class's private and protected members ordinary
  * dispatch indices, and the generated class delegates those cases to the accessor, which it holds in a field. The
  * member indices of both sides come from one function, [[internal.quoted.PrivateLayout]]; the specification records
  * the [[layout]] the generator computed, the runtime compares it with the accessor's once per class, and the generated
  * class compares it with the class as compiled at compile time ([[PrivateAccess.checked]]). A stale pair fails with a
  * message, never with a wrong value.
  *
  * The dispatch methods take the target as `AnyRef` and return `Any`, as the generated-code SPI does
  * (`ClassMetadata`, docs/phase1/spi-finalisation.md milestone 3), so that the expansion has no bridge methods.
  * Reached: private and protected constructors, private `val`s (read only), private `var`s (read and written), private
  * and protected methods and parameterless `def`s, private `lazy val`s. Not reached: constructor parameters without
  * `val` or `var`, private members of a superclass (use the superclass's own accessor). Final fields are never written.
  */
abstract class PrivateAccess[T]:

  /** The members this accessor dispatches, in index order: the text of `PrivateLayout.render` at expansion time. */
  def layout: String

  /** Calls the private or protected constructor with that index. Called by generated code only. */
  def construct(index: Int, args: Array[Any]): Any = PrivateAccess.noSuchMember(layout, index)

  /** Reads the private member with that index of `target`. Called by generated code only. */
  def get(index: Int, target: AnyRef): Any = PrivateAccess.noSuchMember(layout, index)

  /** Writes the private `var` with that index of `target`. Called by generated code only. */
  def set(index: Int, target: AnyRef, value: Any): Unit = PrivateAccess.noSuchMember(layout, index)

  /** Calls the private or protected method with that index on `target`. Called by generated code only. */
  def invoke(index: Int, target: AnyRef, args: Array[Any]): Any = PrivateAccess.noSuchMember(layout, index)

/** Derivation of [[PrivateAccess]] (`derives PrivateAccess`) and the check generated code makes. */
object PrivateAccess:

  /** Expands, in the companion object of `T`, to an accessor of `T`'s own private and protected members. Fails at
    * compile time anywhere else, for traits, and for a generic class without type arguments.
    */
  inline def derived[T]: PrivateAccess[T] = ${ PrivateAccessMacro.derive[T] }

  /** Called by generated code (the second pass) with the accessor and the layout the generator recorded: expands to
    * `accessor` if `T`, as compiled in the first pass, still has that layout, and fails compilation otherwise.
    */
  inline def checked[T](accessor: PrivateAccess[T], inline expected: String): PrivateAccess[T] =
    ${ PrivateAccessMacro.checked[T]('accessor, 'expected) }

  /** Default case of every dispatch method of an accessor. Framework code: string concatenation is allowed here. */
  def noSuchMember(layout: String, index: Int): Nothing =
    throw new IndexOutOfBoundsException("no private member with index " + index + " in layout [" + layout + "]")
