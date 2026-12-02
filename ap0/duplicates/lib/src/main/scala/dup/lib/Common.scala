package dup.lib

/** A library class without the plugin that two modules adopt (9.6): version 1. */
class Common(val name: String):
  def greet(prefix: String): String = prefix + " " + name
