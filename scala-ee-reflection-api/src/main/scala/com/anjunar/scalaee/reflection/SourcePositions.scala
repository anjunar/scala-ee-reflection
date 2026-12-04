package com.anjunar.scalaee.reflection

/** Where a described class or member is declared (phase 6a, CDI requirement RR-12).
  *
  * @param file   the source file as the compiler names it: relative to the build's source root where one is set (sbt
  *               sets it), with `/`; for a Java class its class file, relative to the class directory
  * @param line   1-based line, `0` where only the file is known (Java classes)
  * @param column 1-based column, `0` where only the file is known
  */
final case class SourcePosition(file: String, line: Int, column: Int):

  /** `file:line:column`, as the generator's diagnostics name positions (12.5), or the file alone. */
  override def toString: String = if line == 0 then file else file + ":" + line + ":" + column

/** The source positions of a module's described classes and their constructors, properties and methods, for build-time
  * tools such as a validation run that wants to report positions as the generator does (phase 6a, CDI requirement
  * RR-12).
  *
  * The generator writes them as a resource next to the module's build manifest, at [[resource]]. Nothing reads them at
  * run time: a native image does not contain them (the resource is not registered), a Scala.js or Scala Native program
  * neither. A tool on the JVM reads the resource of each module the registry lists:
  * {{{
  * val positions = Reflection.registry.modules.flatMap { m =>
  *   Option(loader.getResourceAsStream(SourcePositions.resource(m.id)))
  *     .map(in => SourcePositions.parse(new String(in.readAllBytes(), "UTF-8"), m.id))
  * }.foldLeft(Map.empty[SymbolId, SourcePosition])(_ ++ _)
  * }}}
  * A module generated before phase 6a has no such resource.
  */
object SourcePositions:

  /** The class-path resource of the positions of module `moduleId`. */
  def resource(moduleId: String): String = "META-INF/com/anjunar/scalaee/reflection/" + moduleId + ".positions"

  /** The positions in `text`, the content of a [[resource]], by `SymbolId`; `source` names it in messages.
    * @throws MetadataAbiException if the text is not a positions resource or is damaged
    */
  def parse(text: String, source: String): Map[SymbolId, SourcePosition] =
    // Through `Iterable.iterator`, a call the api already pins (collectionUsageCheck), not `Vector.iterator`.
    (spi.SpecCodec.decodePositions(text, source): Iterable[spi.PositionSpec]).iterator.map(p => SymbolId(p.id) -> SourcePosition(p.file, p.line, p.column)).toMap
