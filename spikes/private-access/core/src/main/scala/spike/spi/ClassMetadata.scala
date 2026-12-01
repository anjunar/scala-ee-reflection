package spike.spi

/** Stand-in for `anjunar.reflection.spi.ClassMetadata` (ABI 2, architecture 10.1), reduced to what the spike needs.
  * The spike does not depend on the repository's modules; the dispatch methods have the same signatures.
  *
  * The one addition the spike sketches: [[verifyPrivateAccess]], which the runtime calls when it first materialises a
  * descriptor with private members. It compares the layout the generator recorded with the layout the companion's
  * accessor was expanded with. Everything else about private members is ordinary dispatch: the generated class
  * delegates their cases to the accessor, so the SPI needs no new dispatch entry point.
  */
abstract class ClassMetadata[T]:

  /** The specification, here a few lines of text instead of the codec of ADR-024. */
  def spec: String

  def construct(index: Int, args: Array[Any]): T = noSuchMember(index)
  def get(index: Int, target: T): Any = noSuchMember(index)
  def set(index: Int, target: T, value: Any): Unit = noSuchMember(index)
  def invoke(index: Int, target: T, args: Array[Any]): Any = noSuchMember(index)

  /** Throws `PrivateAccess.StaleAccessorException` if the companion's accessor no longer matches the specification. */
  def verifyPrivateAccess(): Unit = ()

  protected final def noSuchMember(index: Int): Nothing =
    throw new IndexOutOfBoundsException(getClass.getName + " has no member with index " + index)
