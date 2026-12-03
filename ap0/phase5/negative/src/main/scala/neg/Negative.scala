package neg

import p5.lib.{Logged, Remote, RequestScoped}

// Every case of 11.4 and 11.5 that the generator diagnoses (phase 5). The generator runs over this class directory in
// `ap0Phase5Negative/phase5NegativeCheck`; the expected diagnostics are listed there.

/** A Scala sealed trait requests a target-less shape: not proxyable (R131). */
@Remote
sealed trait Sealed:
  def x(): Int
final class SealedImpl extends Sealed:
  def x(): Int = 1

/** A class without trait requests a proxy (R130). */
@RequestScoped
final class Plain:
  def x(): Int = 1

/** A value class without descriptor in a signature: not proxyable (R131), so its implementation has no shape (R130). */
trait UsesCm:
  def f(c: neglib.Cm): neglib.Cm
@RequestScoped
final class UsesCmImpl extends UsesCm:
  def f(c: neglib.Cm): neglib.Cm = c

/** A generic member fixed to a primitive: `get()I` beside `get()Ljava/lang/Object;`, which the JDK refuses (R131). */
trait Box[T]:
  def get(): T
trait IntBox extends Box[Int]:
  override def get(): Int
@RequestScoped
final class IntBoxImpl extends IntBox:
  def get(): Int = 1

/** An interceptor binding on a method no proxied trait declares (R133). */
trait Svc:
  def api(): Int
@RequestScoped
final class SvcImpl extends Svc:
  def api(): Int = 1
  @Logged
  def extra(): Int = 2

/** An implementation that declares a checked exception its trait method lacks (R134). */
trait Io:
  def read(): String
@RequestScoped
final class IoImpl extends Io:
  @throws[java.io.IOException]
  def read(): String = "x"

/** A member outside the renderable subset, a context function: not proxyable (R131). */
trait Ctx:
  def c: Int ?=> Int
@RequestScoped
final class CtxImpl extends Ctx:
  def c: Int ?=> Int = summon[Int]

/** A trait without descriptor (a library without the plugin): no proxyable trait (R130 names it). */
@RequestScoped
final class UsesLib extends neglib.LibTrait:
  def lib(): Int = 1

/** Two traits with the same key and incompatible return types: the shape [A1, B1] that `--proxy-shapes` declares is
  * refused (R132).
  */
trait A1:
  def id(): Int
trait B1:
  def id(): Long

/** A proxyable trait that requests its own target-less shape: registered, no diagnostic. */
@Remote
trait Fine:
  def ok(): Int

object Units:
  opaque type Celsius = Double
  def celsius(d: Double): Celsius = d

/** A member with an opaque type in its signature is outside the renderable subset until phase 4 (16.6), so it is not
  * invocable, and its trait is not proxyable (11.4, R131): the AP0-P fixture's `Exotic.temp`, moved here.
  */
trait Thermo:
  def temp(c: Units.Celsius): Double
@p5.lib.Scoped
final class ThermoImpl extends Thermo:
  def temp(c: Units.Celsius): Double = 1.0

/** A value class over a reference type. */
final class Name(val value: String) extends AnyVal

trait GBox[T]:
  def get(): T

/** A value-class result that shares its JVM key with a generic member: the proxy class of `[NameBox]` has
  * `get()Ljava/lang/String;` (expects the underlying `String`) and `get()Ljava/lang/Object;` (of `GBox`, expects the boxed
  * `Name`), and the JDK passes the same `Method`, `NameBox.get()String`, to both, so no handler can tell them apart, not
  * even through `Method.getReturnType` (phase-5 follow-up, `KeyTableSuite`): not proxyable (R131).
  */
trait NameBox extends GBox[Name]:
  override def get(): Name
@p5.lib.Scoped
final class NameBoxImpl extends NameBox:
  def get(): Name = new Name("n")

/** Phase-5 follow-up: result and parameter requests that find no proxyable trait (R136, R137). */
object NegProducers:
  @p5.lib.Produced def plain: Plain             = new Plain
  @p5.lib.Produced def number: Int              = 1
  @p5.lib.Produced def sealedOne: Sealed        = new SealedImpl
  @p5.lib.Produced def generic[T](t: T): T      = t

final class NegDecorator(@p5.lib.Delegate val plain: Plain, @p5.lib.Delegate val sealedOne: Sealed):
  def handle(@p5.lib.Delegate cm: UsesCm): Int = 1

/** Phase-5 follow-up, decision 4: classes without proxyable trait that request optionally (R130 as an info) and not. */
@p5.lib.OptionalScoped
final class PlainOptional:
  def x(): Int = 1

@p5.lib.OptionalStereotype
final class PlainStereotyped:
  def x(): Int = 1

/** An optional scope and an interceptor binding: the binding is not optional, so R130 stays a warning. */
@p5.lib.OptionalScoped
final class PlainOptionalBound:
  @Logged
  def x(): Int = 1

@p5.lib.MixedScope
final class PlainMixed:
  def x(): Int = 1
