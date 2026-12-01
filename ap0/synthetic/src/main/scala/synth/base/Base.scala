package synth.base

abstract class Base[K](val key: K):
  def describe(prefix: String): String = prefix + key
