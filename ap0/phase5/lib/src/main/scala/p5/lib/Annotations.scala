package p5.lib

import com.anjunar.scalaee.reflection.annotation.proxied

/** Requests a proxy shape directly (11.4): a stand-in for a downstream framework's scope meta-annotation. */
@proxied
final class Scoped extends scala.annotation.StaticAnnotation

/** Requests a proxy shape through `@Scoped`, one level further (transitive requests, CDI requirement RR-2). */
@Scoped
final class RequestScoped extends scala.annotation.StaticAnnotation

/** An interceptor binding: requests the shape of the class whose member carries it (11.4). */
@proxied
final class Logged extends scala.annotation.StaticAnnotation

/** On a trait: a target-less shape of its own (11.4), as a downstream `@RestClient`. */
@proxied
final class Remote extends scala.annotation.StaticAnnotation
