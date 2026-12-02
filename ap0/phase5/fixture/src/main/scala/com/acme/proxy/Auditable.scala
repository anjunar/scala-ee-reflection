package com.acme.proxy

/** Shares `find(Int)` with [[UserRepo]]: one method of the proxy class of shape [Auditable, UserRepo]. */
trait Auditable:
  def find(id: Int): String
  def audit(): String
