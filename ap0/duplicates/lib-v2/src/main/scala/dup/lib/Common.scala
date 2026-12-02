package dup.lib

/** Version 2 of dup.lib.Common: one member more, so a module that adopts it has another structural fingerprint (9.6). */
class Common(val name: String):
  def greet(prefix: String): String = prefix + " " + name
  def shout: String = name.toUpperCase
