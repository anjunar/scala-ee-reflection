package com.acme.proxy

/** A value-class id over a primitive. */
final class UserId(val value: Long) extends AnyVal

/** A generic trait: its members take and return the type parameter, erased to `Object`. */
trait Finder[ID]:
  def load(id: ID): String
  def exists(id: ID): Boolean

/** Fixes `ID` to a value class: `load(J)` takes the underlying `long`, its bridge `load(Ljava/lang/Object;)` (another JVM
  * key) the boxed `UserId`; the handler converts by the argument's class (11.2). `exists` is declared by `Finder` only.
  * `first` returns a value class under a key of its own.
  */
trait UserFinder extends Finder[UserId]:
  override def load(id: UserId): String
  def first(): UserId

@p5.lib.Scoped
final class UserFinderImpl extends UserFinder:
  def load(id: UserId): String      = "user " + id.value
  def exists(id: UserId): Boolean   = id.value > 0
  def first(): UserId               = new UserId(7)
