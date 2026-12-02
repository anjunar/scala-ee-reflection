package com.acme.proxy

import scala.concurrent.Future

/** Target-less proxy shape: every call, including the concrete `describe`, is answered by a ProxyHandler. */
@p5.lib.Remote
trait RemoteCatalog:
  def lookup(sku: String): Int
  def describe(sku: String): String = "local:" + sku + "=" + lookup(sku)
  def fetch(sku: String): Future[Int]
  val region: String
