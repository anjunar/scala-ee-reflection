package com.acme.proxy

/** Generic trait: `T` erases to `Object`; [[UserRepo]] fixes it and overrides (11.3, keys of overridden members). */
trait Base[T]:
  def save(item: T): String
  def saveAll(items: Array[T]): Int
  /** Concrete trait method: dispatched to `target.describe()`, so the trait body runs on the target. */
  def describe(): String = "Base.describe(" + kind() + ")"
  def kind(): String
