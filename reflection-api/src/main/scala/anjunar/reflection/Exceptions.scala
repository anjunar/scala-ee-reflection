package anjunar.reflection

/** Base of all failures raised by the framework (architecture document 7.5). Exceptions thrown by invoked user code
  * are never wrapped (ADR-014).
  */
class ReflectionException(message: String) extends RuntimeException(message)

/** The requested type is not in the registry. */
final class UnknownTypeException(message: String) extends ReflectionException(message)

/** `set` on a property that has no setter. */
final class ReadOnlyPropertyException(message: String) extends ReflectionException(message)

/** Wrong number of arguments for a constructor or method. */
final class ArgumentCountException(message: String) extends ReflectionException(message)

/** An argument, target or value does not fit the run-time class of its parameter, or is `null` for a primitive. */
final class ArgumentTypeException(message: String) extends ReflectionException(message)

/** The annotation is present, but the build could not generate a typed instance for it. */
final class AnnotationInstanceUnavailable(message: String) extends ReflectionException(message)

/** A metadata module was generated for an ABI version this runtime does not support, or is inconsistent. */
final class MetadataAbiException(message: String) extends ReflectionException(message)

/** Two modules describe the same class, or two providers are on the classpath. */
final class RegistryConflictException(message: String) extends ReflectionException(message)

/** The constructor or method is described, but the build could not generate a dispatch case for it: its signature is
  * outside the renderable subset, it is an inline method, it takes a by-name parameter, or it belongs to an abstract
  * class. The generator reports the reason as a build diagnostic and records it in the specification (ABI 2); the
  * message names the member and that reason.
  */
final class NotInvocableException(message: String) extends ReflectionException(message)
