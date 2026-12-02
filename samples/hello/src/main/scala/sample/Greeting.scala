package sample

final class Greeting(val language: String, var text: String):
  def greet(name: String): String = text + ", " + name + "!"
