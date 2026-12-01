package anjunar.reflection.spi

/** AP0-P stand-in for the proxy members that architecture section 10.1 puts into [[ClassMetadata]].
  *
  * The published SPI (`reflection-api` 0.1.0-SNAPSHOT) has no proxy members. In 10.1 `proxyKeys` and `proxyIndices` are
  * members of `ClassMetadata` itself; here a proxyable trait's metadata class extends this class instead, and nothing
  * else changes in the generated text. Only metadata of proxyable traits extends it; the runtime recognises proxyable
  * traits by that (see the report for the corresponding proposal to 10.1).
  *
  * ==Keys (11.3)==
  *
  * One entry per JVM method that a JDK proxy over this trait can pass for a member the trait '''declares''':
  *
  *  - the member's own erased signature, `name(descriptor)`: JVM name (operators and other symbolic names encoded,
  *    `++` is `$plus$plus`, `note_=` is `note_$eq`) followed by the JVM descriptors of all parameters of all parameter
  *    lists, without the return type: `find(JZ)`, `nested(Lcom/acme/proxy/Outer$Inner;)`;
  *  - the erased signatures of all members it overrides (`Symbol.allOverriddenSymbols`), mapped to the same member.
  *
  * Inherited members are not listed: they are dispatched through the metadata of the trait that declares them, as for
  * every descriptor (ADR-012). The runtime merges the tables of a shape's interfaces and their base traits.
  *
  * ==Member references==
  *
  * `proxyIndices(i)` refers to the member that `proxyKeys(i)` reaches:
  *
  *  - `n >= 0`: method `n`, called through [[ClassMetadata.invoke]];
  *  - `n < 0`: property `~n` (that is `-n - 1`); a key without parameters reads it through [[ClassMetadata.get]], a key
  *    with one parameter (the setter `x_$eq`) writes it through [[ClassMetadata.set]].
  *
  * Arrays are sorted by key in `String` order.
  */
abstract class ProxyClassMetadata[T] extends ClassMetadata[T]:

  /** JVM keys, see above. */
  def proxyKeys: Array[String]

  /** Member references parallel to [[proxyKeys]], see above. */
  def proxyIndices: Array[Int]

/** AP0-P stand-in for the proxy members that 10.1 puts into [[MetadataModule]]. */
abstract class ProxyMetadataModule extends MetadataModule:

  /** The proxy shapes of this module, in canonical order (11.4): by the joined binary names of their interfaces. */
  def proxyShapes: Array[ProxyShapeSpec] = new Array[ProxyShapeSpec](0)

  /** Creates a proxy instance of shape `shape` (an index into [[proxyShapes]]).
    *
    * Generated as `(shape: @switch) match` with one `java.lang.reflect.Proxy.newProxyInstance` call per shape whose
    * interface array is a constant array literal, which lets the native-image builder register the shape (13.2).
    */
  def newProxyInstance(shape: Int, handler: java.lang.reflect.InvocationHandler): AnyRef = noSuchShape(shape)

  /** Default case of [[newProxyInstance]]. */
  protected final def noSuchShape(shape: Int): Nothing =
    throw new IndexOutOfBoundsException("Metadata module '" + id + "' has no proxy shape " + shape)

/** One proxy shape: the `SymbolId`s of its interfaces, sorted by binary name (11.4). */
final class ProxyShapeSpec(val interfaces: Array[String])

/** Passes one by-name argument through to the application method without a closure in generated code.
  *
  * A by-name argument reaches a dispatcher as a `scala.Function0` (that is its JVM representation, and what a JDK proxy
  * passes). Scala source cannot pass a `Function0` to a by-name parameter without wrapping it in a new closure, which
  * compiles to `invokedynamic` (forbidden in generated code, ADR-006). Generated code instead subclasses this class
  * anonymously and passes its own by-name parameter on, which the compiler forwards without a closure:
  *
  * {{{
  * case 2 =>
  *   new _root_.anjunar.reflection.spi.ByNameCall[_root_.scala.Int, _root_.scala.Any]:
  *     def call(argument: => _root_.scala.Int): _root_.scala.Any = target.lazily(argument)
  *   .apply(args(0).asInstanceOf[_root_.scala.Function0[_root_.scala.Int]])
  * }}}
  *
  * The one closure is created here, in framework code. Evaluation stays lazy: the application method evaluates the
  * original thunk as often as it reads its parameter.
  */
abstract class ByNameCall[A, R]:
  def call(argument: => A): R
  final def apply(thunk: Function0[A]): R = call(thunk.apply())
