package fx.meta

/** Opt-in of a class author: private members of this class get registrations and may be accessed (architecture Q-10). */
final class privateAccess extends scala.annotation.StaticAnnotation

/** Requests a JDK proxy shape for this trait (architecture 11.4). */
final class proxied extends scala.annotation.StaticAnnotation

/** Discovery scope: a member carrying this annotation is not described and not registered (closed-world check). */
final class ignore extends scala.annotation.StaticAnnotation
