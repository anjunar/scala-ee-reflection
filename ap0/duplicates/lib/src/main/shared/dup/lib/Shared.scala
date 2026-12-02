package dup.lib

/** A class that its owning module (ap0-dup-owner) describes, and that two other modules adopt from a plain copy in
  * ap0-dup-lib (9.6).
  */
class Shared(val value: Int):
  def twice: Int = value * 2
