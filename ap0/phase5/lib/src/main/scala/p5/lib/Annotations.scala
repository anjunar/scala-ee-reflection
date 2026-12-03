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

/** A producer's scope (phase-5 follow-up, CDI RR-3): on a member it requests the shape of the member's result type. */
@com.anjunar.scalaee.reflection.annotation.proxiedResult
final class Produced extends scala.annotation.StaticAnnotation

/** A decorator's delegate (phase-5 follow-up, CDI RR-22): on a parameter it requests the shape of the parameter's type. */
@com.anjunar.scalaee.reflection.annotation.proxiedParameter
final class Delegate extends scala.annotation.StaticAnnotation

/** A scope as CDI's normal scopes would be marked: on a class it requests the class's shape (`@proxied`), on a member the
  * result type's (`@proxiedResult` takes precedence there), and `@Session` reaches `@proxiedResult` through `@Produced`,
  * one meta-annotation further.
  */
@proxied
@Produced
final class Session extends scala.annotation.StaticAnnotation

/** An optional request (phase-5 follow-up, decision 4; CDI RR-21): a class without proxyable trait gets R130 as an info. */
@proxied(optional = true)
final class OptionalScoped extends scala.annotation.StaticAnnotation

/** Optional through a meta-annotation: every route to `@proxied` is optional. */
@OptionalScoped
final class OptionalStereotype extends scala.annotation.StaticAnnotation

/** One optional and one required route: not optional. */
@OptionalScoped
@Scoped
final class MixedScope extends scala.annotation.StaticAnnotation

/** Phase 6a (CDI RR-30): a normal scope as CDI marks it, the delegating form only, optional. The named arguments are out
  * of order on purpose: the typer binds them in a block, which the generator reads through.
  */
@proxied(intercepted = false, optional = true)
final class NormalScoped extends scala.annotation.StaticAnnotation

/** Phase 6a (CDI RR-30): an interceptor binding as CDI marks it, the intercepted form only. */
@proxied(delegating = false)
final class Traced extends scala.annotation.StaticAnnotation

/** Phase 6a (Q-45, CDI RR-21): an optional request of a result type's proxy. */
@com.anjunar.scalaee.reflection.annotation.proxiedResult(optional = true)
final class OptionalProduced extends scala.annotation.StaticAnnotation

/** Phase 6a (Q-45, CDI RR-21): an optional request of a parameter type's proxy. */
@com.anjunar.scalaee.reflection.annotation.proxiedParameter(optional = true)
final class OptionalDelegate extends scala.annotation.StaticAnnotation

/** Phase 6a (CDI RR-28): a constructor-injection annotation as CDI's `@Inject` marks it: the class proxies call the
  * constructor that carries it.
  */
@com.anjunar.scalaee.reflection.annotation.proxiedConstructor
final class Inject extends scala.annotation.StaticAnnotation
