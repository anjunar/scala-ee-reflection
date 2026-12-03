package com.anjunar.scalaee.reflection

/** Base of all failures raised by the framework (architecture document 7.5). Exceptions thrown by invoked user code
  * are never wrapped (ADR-014).
  *
  * The error model has no exception for an inaccessible member (decision on Q-30): a non-public member is described only
  * when its class's author opts in with `derives PrivateAccess` (ADR-027), so every described member can be operated on.
  * The two proxy exceptions of 7.5 came with phase 5.
  */
class ReflectionException(message: String) extends RuntimeException(message)

/** The requested type is not in the registry. */
final class UnknownTypeException(message: String) extends ReflectionException(message)

/** `set` on a property that has no setter. */
final class ReadOnlyPropertyException(message: String) extends ReflectionException(message)

/** A member or parameter that is asked for by name does not exist: no overload of a method accepts the arguments of a
  * dynamic selection (10.4), or a named argument names no parameter (7.3).
  */
final class MemberNotFoundException(message: String) extends ReflectionException(message)

/** Dynamic overload selection (10.4) found more than one candidate and none whose parameter classes are all subclasses
  * of the others'; the message lists the candidates.
  */
final class AmbiguousOverloadException(message: String) extends ReflectionException(message)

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
  * outside the renderable subset, it is an inline method, or it belongs to an abstract class. The generator reports the
  * reason as a build diagnostic and records it in the specification (ABI 2); the message names the member and that
  * reason. Also raised for an operation the metadata does not provide: `updated` on a property that is not updatable,
  * defaults that cannot be filled, `newArray` of an object.
  */
final class NotInvocableException(message: String) extends ReflectionException(message)

/** A proxy was requested for a combination of interfaces that no module registered as a proxy shape (11.4): the closed
  * world holds on the JVM as in a native image. The message names the combination, the registered shapes and how a
  * shape is requested.
  */
final class UnregisteredProxyShapeException(message: String) extends ReflectionException(message)

/** A proxy passed a `java.lang.reflect.Method` that no key table of its shape maps (11.3): a member the compiler adds
  * after TASTy is written, such as the setter that initialises a concrete trait `val`, called reflectively. The message
  * names the shape and the method's JVM key.
  */
final class UnmappedProxyMethodException(message: String) extends ReflectionException(message)
