package com.anjunar.scalaee.reflection.testkit

import com.anjunar.scalaee.reflection.*

/** Hand-built annotations, parameters, methods and properties for tests that need one without a registry: a
  * [[Member]] for [[InterceptorChain.run]], an [[Annotation]] for code that reads interceptor bindings or qualifiers
  * (1.0, review finding F4 of docs/phase6/freeze.md).
  *
  * Use these instead of implementing the API's traits in a test. The traits gain members in minor releases, always with
  * an implementation (docs/guide/compatibility.md), so a hand-written implementation keeps compiling; these stubs also
  * answer the members a later release adds in the way that release documents.
  *
  * {{{
  *   val audited = Stubs.annotation(SymbolId("com/acme/Audited#"))
  *   val greet   = Stubs.method("com.acme.Greeter", "greet", Seq(audited), classOf[String])
  *   InterceptorChain.run(greet, Seq("Ann"), Seq(new AuditInterceptor))(args => "Hello, " + args.head)
  * }}}
  *
  * A stub has no declaring class (`declaringClass` raises `UnsupportedOperationException`) and cannot be invoked or
  * read; [[InterceptorChain.run]] calls the terminal function instead.
  */
object Stubs:

  /** A declared occurrence of the annotation class `annotationType` without arguments, instance or meta-annotations. */
  def annotation(annotationType: SymbolId): Annotation = annotation(annotationType, Map.empty, None, Nil)

  /** A declared occurrence of the annotation class `annotationType`: `values` are the arguments, all written at the use
    * site; `instance` the typed instance, if the test has one; `metaAnnotations` the annotations of the annotation class.
    * Site `Class`, no targets, its source the annotation class itself.
    */
  def annotation(annotationType: SymbolId, values: Map[String, AnnotationValue], instance: Option[Any], metaAnnotations: Seq[Annotation]): Annotation =
    new StubAnnotation(annotationType, values, instance, metaAnnotations)

  /** Parameter `index` named `name` of run-time class `runtimeClass`, without annotations. */
  def parameter(name: String, index: Int, runtimeClass: Class[?]): Parameter = parameter(name, index, runtimeClass, Nil)

  /** Parameter `index` named `name` of run-time class `runtimeClass`, declaring `annotations`. */
  def parameter(name: String, index: Int, runtimeClass: Class[?], annotations: Seq[Annotation]): Parameter =
    new StubParameter(name, index, runtimeClass, annotations)

  /** The public method `name` of the class `owner` (a Scala full name, `com.acme.Greeter`), with one parameter list of
    * the parameters `p0`, `p1`, ... of `parameterClasses`, without annotations.
    */
  def method(owner: String, name: String, parameterClasses: Class[?]*): Method[Any] = method(owner, name, Nil, parameterClasses*)

  /** As the other `method`, the method declaring `annotations`. */
  def method(owner: String, name: String, annotations: Seq[Annotation], parameterClasses: Class[?]*): Method[Any] =
    var i      = -1
    val params = parameterClasses.toVector.map { c => i += 1; parameter("p" + i, i, c) }
    new StubMethod(owner, name, params, annotations)

  /** The public `var` `name` of the class `owner`, of run-time class `runtimeClass`, without annotations. */
  def property(owner: String, name: String, runtimeClass: Class[?]): Property[Any, Any] = property(owner, name, runtimeClass, Nil)

  /** As the other `property`, the property declaring `annotations`. */
  def property(owner: String, name: String, runtimeClass: Class[?], annotations: Seq[Annotation]): Property[Any, Any] =
    new StubProperty(owner, name, runtimeClass, annotations)

  // ---------------------------------------------------------------------------------------------------------------

  /** The type of a run-time class, as a stub reports it: `Type.Class` of its `SymbolId` (`java/lang/String#`). */
  private def typeOf(cls: Class[?]): Type = Type.Class(SymbolId(cls.getName.replace('.', '/') + "#"))

  private def symbolOf(owner: String): String = owner.replace('.', '/') + "#"

  private final class StubAnnotation(
      val annotationType: SymbolId,
      val values: Map[String, AnnotationValue],
      val instance: Option[Any],
      val metaAnnotations: Seq[Annotation]
  ) extends Annotation:
    private val names                     = values.keys.toVector.sorted
    def data: AnnotationData              = AnnotationData(annotationType, names, names.map(values))
    def site: AnnotationSite              = AnnotationSite.Class
    def targets: Seq[SymbolId]            = Nil
    def isExplicit(name: String): Boolean = values.contains(name)
    def source: SymbolId                  = annotationType
    def isInherited: Boolean              = false
    override def equals(other: Any): Boolean = other match
      case a: StubAnnotation => a.annotationType == annotationType && a.values == values
      case _                 => false
    override def hashCode: Int    = 31 * annotationType.hashCode + values.hashCode
    override def toString: String = "@" + annotationType.value + names.map(n => n + " = " + values(n)).mkString("(", ", ", ")")

  /** The annotation queries over declared annotations only: a stub inherits nothing. */
  private trait Annotated extends AnnotatedElement:
    def declaredAnnotations: Seq[Annotation]
    def annotations: Seq[Annotation] = declaredAnnotations
    def findAnnotation[A](using token: TypeToken[A]): Option[Annotation] =
      token.tpe.classSymbol.flatMap(s => declaredAnnotations.find(_.annotationType == s))
    def isAnnotated[A](using TypeToken[A]): Boolean = findAnnotation[A].isDefined
    def annotation[A](using TypeToken[A]): Option[A] = findAnnotation[A].map(instanceOf[A])
    def annotationsOf[A](using token: TypeToken[A]): Seq[A] =
      token.tpe.classSymbol.toVector.flatMap(s => declaredAnnotations.filter(_.annotationType == s)).map(instanceOf[A])
    private def instanceOf[A](a: Annotation): A =
      a.instance
        .getOrElse(throw new AnnotationInstanceUnavailable("The stub annotation " + a.annotationType.value + " has no instance"))
        .asInstanceOf[A]

  private abstract class StubMember(owner: String, val name: String) extends Member, Annotated:
    def id: SymbolId                       = SymbolId(symbolOf(owner) + name + "().")
    def declaringClass: ClassDescriptor[?] = throw new UnsupportedOperationException("a stub member has no declaring class: " + this)
    def isInherited: Boolean               = false
    def visibility: Visibility             = Visibility.Public
    override def toString: String          = owner + "." + name

  private final class StubParameter(val name: String, val index: Int, val runtimeClass: Class[?], val declaredAnnotations: Seq[Annotation])
      extends Parameter, Annotated:
    def tpe: Type             = typeOf(runtimeClass)
    def hasDefault: Boolean   = false
    def isByName: Boolean     = false
    def isRepeated: Boolean   = false
    override def toString: String = name + ": " + runtimeClass.getName

  private final class StubMethod(owner: String, name: String, val parameters: Seq[Parameter], val declaredAnnotations: Seq[Annotation])
      extends StubMember(owner, name), Method[Any]:
    def parameterLists: Seq[ParameterList]          = Vector(new ParameterList(ParameterListKind.Regular, parameters))
    def typeParameters: Seq[TypeParameter]          = Nil
    def invocability: Invocability                  = Invocability.Invocable
    def returnType: Type                            = Type.Class(SymbolId("scala/Any#"))
    def modifiers: MethodModifiers                  = MethodModifiers.Empty
    def overridden: Seq[Method[?]]                  = Nil
    def invoke(target: Any, args: Any*): Any        = throw new UnsupportedOperationException("a stub method cannot be invoked: " + this)
    def invokeWith(target: Any, args: Arguments): Any = throw new UnsupportedOperationException("a stub method cannot be invoked: " + this)

  private final class StubProperty(owner: String, name: String, val runtimeClass: Class[?], val declaredAnnotations: Seq[Annotation])
      extends StubMember(owner, name), Property[Any, Any]:
    override def id: SymbolId                                  = SymbolId(symbolOf(owner) + name + ".")
    def tpe: Type                                              = typeOf(runtimeClass)
    def kind: PropertyKind                                     = PropertyKind.Var
    def isWritable: Boolean                                    = true
    def isReadable: Boolean                                    = true
    def get(target: Any): Any                                  = unsupported
    def set(target: Any, value: Any): Unit                     = unsupported
    def setAny(target: Any, value: Any): Unit                  = unsupported
    def isUpdatable: Boolean                                   = false
    def updated(target: Any, value: Any): Any                  = unsupported
    def updatedAny(target: Any, value: Any): Any               = unsupported
    def constructorParameter: Option[Parameter]                = None
    def typed[W](using TypeToken[W]): Option[Property[Any, W]] = None
    private def unsupported: Nothing = throw new UnsupportedOperationException("a stub property cannot be read or written: " + this)
