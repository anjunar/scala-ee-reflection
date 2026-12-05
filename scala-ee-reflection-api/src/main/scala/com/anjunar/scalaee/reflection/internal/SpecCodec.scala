package com.anjunar.scalaee.reflection.internal

import scala.collection.immutable.ArraySeq
import scala.collection.mutable

import com.anjunar.scalaee.reflection.*

/** The codec of ABI 2 (architecture document 10.9, ADR-024): writes and reads the encoded class specifications and
  * the encoded module index. The generator writes with it, the runtime reads with it; there is no second
  * implementation of the format. Hand-written: no regular expressions, no reflection, no lazy vals, no arrays through
  * a `ClassTag` (13.1).
  *
  * =Lexical structure (both formats)=
  *
  *  - The text is ASCII: every character is in `0x21`-`0x7E`, a single space (field separator) or `\n` (end of
  *    record). Every record, the last one included, ends with `\n`. Fields are separated by exactly one space.
  *  - The first line is the header with the format version: `anjunar-spec 2` or `anjunar-index 2`.
  *  - The last line is the end record `z XXXXXXXX`: eight upper-case hex digits of the 32-bit polynomial hash of
  *    `String.hashCode` over all text before it. The reader checks it before it reads any other record, so a text that
  *    was truncated, partly lost, duplicated, reordered or changed in a single character never yields a model.
  *  - Every further line is one record: a tag, then fields. Tags are one character. The tag `x` marks an extension
  *    record; it may stand wherever a member record or an index record may stand, and between the declarations of the
  *    type-information document, and this reader skips it, so that additions an older reader can ignore do not change
  *    the version (10.9). Any other unknown tag is an error.
  *  - Forward compatibility (1.0, review finding F2 of docs/phase6/freeze.md): this reader skips `x` records with a
  *    sub-tag it does not know in all three documents and ignores modifier words (`x m`, and `m` of the type
  *    information) it does not know, so that the generator of a later 1.x release can add both. What a later reader
  *    must understand goes into the index record `x r` (the release the module needs), which this reader reads.
  *  - ''str'': a string field. Characters `0x21`-`0x7E` stand for themselves, except `%`, `"`, `\` and a leading `~`;
  *    those and every other character are escaped as `%XX` (two hex digits, code below `0x100`) or `%uXXXX` (one UTF-16
  *    code unit). The field `%` alone is the empty string.
  *  - ''sym'': a `SymbolId`, written like ''str''. In a class specification a leading unescaped `~` stands for the id
  *    of the described class: `~greet(+1).` in the specification of `com/acme/User#` is `com/acme/User#greet(+1).`,
  *    and `~` alone is the class id itself.
  *  - ''nat'': a decimal number without sign; ''idx'': a ''nat'' or `-` for "none" (`-1` in the model).
  *  - ''t'': a ''nat'' referring to an entry of the type table; ''c'': a ''nat'' referring to a position in the
  *    class-token array of the generated class ([[com.anjunar.scalaee.reflection.spi.ClassMetadata.classes]]).
  *
  * =Class specification=
  *
  * {{{
  * anjunar-spec 2
  * c sym:id str:fullName str:binaryName kind c:runtimeClass      the class; kind is a ClassKind name
  * <type record>*                                                 the type table, numbered from 0
  * g str:name variance t:lower t:upper                            type parameter of the class (repeated)
  * p t*                                                           parents
  * b t*                                                           base types
  * a sym:type idx:instance (str:name value)*                      annotation of the class
  * k sym:id idx:index primary [str:reason]                        constructor (primary: 1 or 0), then its block
  * v sym:id str:name kind t:type c:class nat:getter idx:setter    property (kind: a PropertyKind name), then its block
  * m sym:id str:name idx:index t:result [str:reason]              method, then its block
  * }}}
  *
  * A constructor or method whose index is `-` (not invocable) carries the reason as its last field; an invocable one
  * carries none.
  *
  * Constructors come first, then properties, then methods, each in model order. A constructor's block is its
  * annotations (`a`), then its clauses; a method's block is its type parameters (`g`), its annotations, then its
  * clauses; a property's block is its annotations. A clause is `l kind` (kind `p` plain, `u` using, `i` implicit)
  * followed by its parameters `q str:name t:type c:class`, each followed by its annotations.
  *
  * Type records (an entry refers only to earlier entries):
  *
  * {{{
  * C sym             Type.Class            A t t*          Type.Applied (constructor, arguments)
  * P sym nat         Type.Param            W t t           Type.Wildcard (lower, upper)
  * U t*              Type.Union            I t*            Type.Intersection
  * S sym             Type.Singleton        K const         Type.Constant
  * O sym t*          Type.Opaque           M t str         Type.Member (prefix, name)
  * B t               Type.ByName           R t             Type.Repeated
  * X str             Type.Unsupported      N t n data*     Type.Annotated: n times (sym:type n (str:name value)*)
  * L t n (str:name variance t:lower t:upper)*              Type.Lambda (body, parameters)
  * D nat:level nat:index                                    Type.Bound (format 3 only)
  * }}}
  *
  * A lambda's bounds and body refer to its parameters through `D` records. `D` is the one record format 3 adds to
  * format 2 (phase 4, milestone 3): a specification is written with the header `anjunar-spec 3` exactly when its type
  * table holds a `D` record, and with `anjunar-spec 2` otherwise, so that every specification without one is
  * byte-identical to format 2. The reader accepts both headers and rejects `D` under `anjunar-spec 2`.
  *
  * ''variance'' is `=`, `+` or `-`. ''const'' is a tag and a value: `z 1`/`z 0` (Boolean), `b`, `h`, `c`, `i`, `j`
  * followed by a decimal number (Byte, Short, Char as its code, Int, Long), `f` and `d` followed by the decimal form
  * of `Float.toString`/`Double.toString` (Float, Double), `s str` (String).
  *
  * ''value'' (annotation arguments, [[AnnotationValue]]): `s str` (Str), `z 1`/`z 0` (Bool), `b`/`h`/`c`/`i`/`j`
  * followed by a decimal number (Integral with its width), `f`/`d` followed by `Double.toString` of the value
  * (Floating; `f` if it was a Float), `y t` (ClassRef), `e sym str` (EnumCase), `r n value*` (Arr),
  * `n sym n (str:name value)*` (Nested), `u str` (Unevaluated).
  *
  * =Extension records of format 2: effective annotations (8.7, ADR-025)=
  *
  * Additions that a reader of format 2 without them skips, so the format version stays 2 (10.9). The first field of
  * an `x` record is a sub-tag; this reader skips sub-tags it does not know.
  *
  * {{{
  * x c sym:source idx:instance (str:name value)*                  annotation copied into the class from base class
  *                                                                 `source`, which has no descriptor (before the first
  *                                                                 member record)
  * x o sym*                                                        the members the preceding property or method
  *                                                                 overrides, in the compiler's override order
  * x d sym:source idx:instance (str:name value)*                  annotation copied into the preceding property or
  *                                                                 method from overridden member `source`
  * x e sym:source nat:clause nat:index idx:instance (str:name value)*
  *                                                                 annotation copied into parameter `index` of clause
  *                                                                 `clause` of the preceding method from the same
  *                                                                 position of overridden method `source`
  * }}}
  *
  * The records of a member follow its block; `x c` records follow the class annotations. Declared annotations (`a`)
  * are written in source order.
  *
  * =Extension records of format 2: private access (ADR-027)=
  *
  * {{{
  * x a str:layout                                                  the layout of the class author's private accessor
  *                                                                 (before the first member record and any `x c`)
  * x v private|protected                                           visibility of the preceding constructor, property or
  *                                                                 method; public members have none
  * }}}
  *
  * A reader without them would take private members for public ones and could not compare the layout, so a module with
  * such a class needed ABI 3 ([[Abi]]; since Q-23 every module declares the release's ABI); the format version stays 2.
  *
  * =Extension records of format 2: update, defaults, arrays (10.1, docs/phase1/completion.md, milestone 1)=
  *
  * {{{
  * x y                                                             the metadata class implements `newArray` (before the
  *                                                                 first member record, after any `x c`)
  * x n str:name idx:index sym?:caseClass                           a case of the enum, in declaration order (before the
  *                                                                 first member record): a singleton case with its
  *                                                                 `enumCase` index (its position among the singleton
  *                                                                 cases) and no class, or a case with parameters with
  *                                                                 `-` and its class (milestone 3d)
  * x f idx:index nat*                                              the parameters of the preceding constructor or method
  *                                                                 that have a default, by flattened position
  *                                                                 (ascending), and the index of its `…WithDefaults`
  *                                                                 case: the member's own index, or `-` for none
  * x u nat:index                                                   the preceding property is updatable through `copy`;
  *                                                                 its update index (its own position)
  * x i sym:ancestor                                                the preceding property or method is a member of this
  *                                                                 ancestor without descriptor, flattened into the class
  *                                                                 (7.4, ADR-012; milestone 3b)
  * x m word*                                                      modifiers of the class (abstract final sealed case open
  *                                                                 value; before the first member) or of the preceding
  *                                                                 method (abstract final override inline extension infix)
  * x r str:reason                                                  the generated class has no getter case for the
  *                                                                 preceding property (milestone 8): why
  * }}}
  *
  * Each follows the other records of its member. A reader without them sees no defaults, no update and no array
  * creation, and calls none of the new entry points: generated code with them runs on such a reader's runtime with
  * exactly the operations it had before, so neither the format version nor `abiVersion` changes.
  *
  * =Extension records of format 2: fields, constructor parameters, sealed children (7.2, 7.3; phase 1b)=
  *
  * {{{
  * x h sym*                                                        the described direct children of the sealed class
  *                                                                 (before the first member record)
  * x l -                                                           the preceding property of kind val, var or lazy val
  *                                                                 has no storage (abstract or inline): no field
  * x l nat:static nat*                                             the preceding property's field: static (1) or not
  *                                                                 (0), and the positions of its own annotations among
  *                                                                 the property's
  * x p idx:parameter                                               the preceding property is the val or var of this
  *                                                                 parameter of the primary constructor (flattened
  *                                                                 position), or of none (`-`)
  * }}}
  *
  * `x l` and `x p` are written only where the model differs from a rule this codec derives from the rest of the
  * specification, so that the text of a class whose members follow the rule is the text of before:
  *
  *  - a property of kind `Val`, `Var` or `LazyVal` has a field, not static; one of kind `Def` has none;
  *  - a property with a field that is not flattened from an ancestor (`x i`) is the val or var of the parameter of the
  *    primary constructor that has its name, if there is one (Scala allows no other member of that name);
  *  - the field of a constructor val or var carries none of the property's annotations (an annotation written on the
  *    parameter stays on the parameter, 8.4), the field of any other property all of them.
  *
  * A reader without these records sees no fields, no constructor parameters and no sealed children; nothing it does
  * changes, so neither the format version nor `abiVersion` changes.
  *
  * =Extension records of format 2: the annotation model and Java classes (8.1 to 8.6, 7.4; phase 2)=
  *
  * {{{
  * x s word*                                                       the sites of the preceding property's annotations,
  *                                                                 one AnnotationSite name per annotation
  * x t nat:position sym*                                           the declared target meta-annotations of annotation
  *                                                                 `position` of the class (before the first member) or
  *                                                                 of the preceding constructor, property or method
  * x q nat:clause nat:index nat:position sym*                      the same for an annotation of parameter `index` of
  *                                                                 clause `clause` of the preceding constructor or method
  * x g nat:typeParameter sym:type idx:instance (str:name value)*   an annotation of a type parameter of the class (before
  *                                                                 the first member) or of the preceding method
  * x w nat:position value                                          the default of parameter `position` (flattened) of
  *                                                                 the preceding constructor as a value (annotation
  *                                                                 classes only)
  * x k sym:source sym:type idx:instance (str:name value)*          a meta-annotation of annotation class `source`, which
  *                                                                 has no descriptor, carried by this class for its
  *                                                                 module (before the first member)
  * x j                                                             the class is the companion holding the static members
  *                                                                 of a Java class (kind Object; before the first member)
  * }}}
  *
  * Sites are not written where the decoder derives them: annotations of the class, of constructors, of constructor
  * parameters, of methods, of method parameters and of type parameters have the site of their place (`Class`,
  * `Constructor`, `ConstructorParameter`, `Method`, `Parameter`, `TypeParameter`), carried meta-annotations `Class`,
  * copies the kind of element they were copied into (`Class`; `Getter` for a property; `Method`; `Parameter`). A
  * property's annotation at position `i` is `Field` if the property's field carries position `i`, else
  * `ConstructorParameter` if the property is a constructor parameter's `val` or `var`, else `Getter`; `x s` states the
  * sites of a property where one differs. A reader without these records sees sites, targets, type-parameter
  * annotations, defaults and meta-annotations of annotation classes without descriptor as absent, and a Java statics
  * companion as an object; nothing it dispatches changes, so neither the format version nor `abiVersion` changes.
  *
  * The `x b` record of phase 5 (the JVM keys of a JDK proxy, 11.3) is gone with the JDK proxies: a reader skips it as an
  * unknown extension.
  *
  * =Extension records of format 2: value-class parameters (10.3; phase 6)=
  *
  * {{{
  * x N nat*                                                        after a constructor's or method's block: the
  *                                                                 parameters (flattened positions, ascending) whose type
  *                                                                 is a value class, so that `null` is rejected for them
  * x N                                                             after a property's records: its type is a value class
  * }}}
  *
  * A reader without them accepts `null` for a value-class parameter, which the generated unboxing then rejects with a
  * `NullPointerException`, as before; nothing it dispatches changes, so neither the format version nor `abiVersion`
  * changes.
  *
  * =Extension records of format 2: the constructor an annotation occurrence calls (8.1; P8 of phase 2, phase 6)=
  *
  * {{{
  * x K (nat:occurrence sym:constructor)+                           after the last member: the occurrences, by ascending
  *                                                                 position in the order of `AnnotationSpec.instance`
  *                                                                 (every occurrence counts, with or without instance),
  *                                                                 that call a constructor other than the primary one
  * }}}
  *
  * Written only for a class with such an occurrence. A reader without it merges the primary constructor's defaults into
  * such an occurrence, as before; nothing it dispatches changes, so neither the format version nor `abiVersion` changes.
  *
  * =Module index=
  *
  * {{{
  * anjunar-index 2
  * x r str:release                                             the module needs a reader of this release or later,
  *                                                             `major.minor` (1.0; the first record after the header,
  *                                                             optional; review finding F2 of docs/phase6/freeze.md)
  * s sym                                                       symbol table, numbered from 0 (before any entry)
  * x n nat*                                                    annotation symbols whose class is `@notInherited`
  *                                                             (extension of format 2; before the first entry)
  * e kind nat:id str:fullName str:binaryName n nat* nat*       one entry per slot: n annotation symbols, then the
  *                                                             base class symbols to the end of the record
  * x c nat*                                                    annotation symbols copied into the preceding entry's
  *                                                             class from base classes without descriptor (extension)
  * x a str:fingerprint                                         the preceding entry's class is adopted, not the
  *                                                             module's own, with its structural fingerprint (9.6;
  *                                                             extension of the phase-3 follow-up, after `x c`)
  * x m nat:type nat:carrier nat*                               an annotation class without descriptor, the slot whose
  *                                                             specification carries its meta-annotations (`x k`) and
  *                                                             their annotation classes (extension of phase 2; before
  *                                                             the first entry)
  * x s nat*                                                    a proxy shape the module registers: its interfaces in
  *                                                             canonical order (extension of phase 5, 11.4; before the
  *                                                             first entry); shape n is the n-th such record
  * x i nat:class                                               a class with an intercepted subclass (S4; generated
  *                                                             proxies, milestone 3); after the shapes, before the
  *                                                             first entry; entry n is the n-th such record
  * x t (nat:owner nat:kind str:member)*                        the members of the preceding shape's generated proxy
  *                                                             class, or of the preceding intercepted subclass, in the
  *                                                             order of their index (generated proxies): the described
  *                                                             class or trait whose specification lists the member,
  *                                                             kind 0 a method, 1 a property read, 2 a property write,
  *                                                             and the id of the method or property
  * x w                                                         the entries record the annotation classes on their
  *                                                             members with `x M` (phase 6a; before the first entry)
  * x M nat*                                                   the annotation classes on the preceding entry's
  *                                                             constructors, properties, methods and parameters, each
  *                                                             once, sorted (phase 6a, CDI RR-24; after `x c`)
  * x I str:constructor                                         the preceding intercepted subclass calls this
  *                                                             constructor of its class, not the primary one (phase 6a,
  *                                                             CDI RR-28; after its `x t`). A reader of before skips
  *                                                             it and validates against the primary constructor
  * x p                                                         the preceding entry's trait or Java interface is
  *                                                             proxyable (extension of phase 5, after `x a`)
  * x q str:reason                                              the preceding entry's trait or Java interface is not
  *                                                             proxyable, and why (extension of phase 5, after `x a`)
  * x u str:reason                                              the preceding entry's class requests a proxy but has no
  *                                                             delegating class proxy (S5), and why (milestone 3)
  * x v str:reason                                              the preceding entry's class requests a proxy but has no
  *                                                             intercepted subclass (S4), and why (milestone 3)
  * x Q nat:reason, x U nat:reason, x V nat:reason              as `x q`, `x u`, `x v`, the reason a symbol of the
  *                                                             table (phase 6a): each reason text is stored once, after
  *                                                             every other symbol. The generator writes these since
  *                                                             phase 6a; a reader accepts both forms. A reader of
  *                                                             before skips them and finds no reason recorded
  * }}}
  *
  * =Chunks=
  *
  * Generated code stores the text as an array of string constants. [[chunks]] splits it after a `\n` so that every
  * chunk stays within the class-file limit of a string constant (65,535 bytes of modified UTF-8; the text is ASCII);
  * the reader joins them.
  *
  * =Guarantees=
  *
  * The writer is deterministic: the same model gives the same text. Decoding the text of a model gives an equal model.
  * The reader checks the header, the end record, every tag, every field, every reference and the record order, and
  * fails with a `MetadataAbiException` that names the source, the line and the problem; it never returns a model for
  * malformed text. A header with another format version fails with a message that names both versions. An index whose
  * `x r` record names a later release than this reader's ([[ReleaseInfo.Version]]) fails with a message that names
  * both releases.
  */
object SpecCodec:

  /** Version of both formats; part of the ABI (5.4). */
  final val FormatVersion = 2

  final val ClassHeader = "anjunar-spec 2"

  /** Format 3 (phase 4): format 2 plus the type record `D` ([[Type.Bound]]), used only by specifications that need it. */
  final val LambdaFormatVersion = 3
  final val LambdaClassHeader   = "anjunar-spec 3"
  final val IndexHeader = "anjunar-index 2"

  /** The type-information document of a module (phase 4, [[encodeTypes]]); its type records are those of format 3. */
  final val TypesHeader = "anjunar-types 1"

  /** Class-file limit of a string constant, in bytes of modified UTF-8 (one byte per character of this ASCII text). */
  final val MaxChunk = 65535

  /** `(major, minor)` of a release such as `1.0.0`, `1.2` or `1.0.0-SNAPSHOT`; `None` if it does not start with two
    * decimal numbers separated by a dot.
    */
  private[reflection] def majorMinor(release: String): Option[(Int, Int)] =
    def digits(from: Int): Int =
      var i = from
      while i < release.length && release.charAt(i) >= '0' && release.charAt(i) <= '9' do i += 1
      i
    val majorEnd = digits(0)
    if majorEnd == 0 || majorEnd > 6 || majorEnd >= release.length || release.charAt(majorEnd) != '.' then None
    else
      val minorEnd = digits(majorEnd + 1)
      if minorEnd == majorEnd + 1 || minorEnd - majorEnd > 7 then None
      else if minorEnd < release.length && release.charAt(minorEnd) != '.' && release.charAt(minorEnd) != '-' then None
      else Some((release.substring(0, majorEnd).toInt, release.substring(majorEnd + 1, minorEnd).toInt))

  // ===============================================================================================================
  // Writing

  /** The encoded specification of `spec`. */
  def encodeClass(spec: ClassSpec): String =
    val types = new TypeTable
    types.collectClass(spec)
    val w = new Writer(spec.id)
    w.header(if types.entries.exists(_.isInstanceOf[Type.Bound]) then LambdaClassHeader else ClassHeader)
    w.tag('c'); w.str(spec.id); w.str(spec.fullName); w.str(spec.binaryName); w.word(spec.kind.toString); w.nat(spec.runtimeClass); w.end()
    types.entries.foreach(t => writeType(w, t, types))
    spec.typeParameters.foreach(tp => typeParameter(w, tp, types))
    w.tag('p'); spec.parents.foreach(t => w.nat(types(t))); w.end()
    w.tag('b'); spec.baseTypes.foreach(t => w.nat(types(t))); w.end()
    spec.annotations.foreach(a => annotation(w, a, types))
    spec.accessorLayout.foreach { l => w.tag('x'); w.word("a"); w.str(l); w.end() }
    spec.copiedAnnotations.foreach(a => copied(w, 'c', a, types))
    if spec.newArray then
      w.tag('x'); w.word("y"); w.end()
    words(w, Seq(spec.modifiers.isAbstract -> "abstract", spec.modifiers.isFinal -> "final", spec.modifiers.isSealed -> "sealed",
      spec.modifiers.isCase -> "case", spec.modifiers.isOpen -> "open", spec.modifiers.isValueClass -> "value"))
    // x n: the cases of an enum, in declaration order; singleton cases numbered for `enumCase` (milestone 3d).
    var singleton = 0
    spec.enumCases.foreach { c =>
      if (c.index >= 0) == c.caseClass.isDefined then throw new IllegalArgumentException(spec.id + ": enum case " + c.name + " needs exactly one of a value index and a case class")
      if c.index >= 0 && c.index != singleton then throw new IllegalArgumentException(spec.id + ": enum case " + c.name + ": the value index is the position among the singleton cases")
      if c.index >= 0 then singleton += 1
      w.tag('x'); w.word("n"); w.str(c.name); w.idx(c.index); c.caseClass.foreach(w.sym); w.end()
    }
    // x h: the described children of a sealed class (phase 1b).
    if spec.sealedChildren.nonEmpty then
      w.tag('x'); w.word("h"); spec.sealedChildren.foreach(w.sym); w.end()
    // Phase 2: targets of the class annotations, annotations of the class's type parameters, the meta-annotations the
    // class carries for its module, the Java statics flag.
    targets(w, spec.annotations, -1, -1)
    typeParameterAnnotations(w, spec.typeParameters, types)
    spec.carriedMetaAnnotations.foreach(a => copied(w, 'k', a, types))
    if spec.javaStatics then
      if spec.kind != ClassKind.Object then throw new IllegalArgumentException(spec.id + ": only a companion of kind Object holds the statics of a Java class")
      w.tag('x'); w.word("j"); w.end()
    val primary = primaryNames(spec.constructors)
    spec.constructors.foreach { k =>
      w.tag('k'); w.sym(k.id); w.idx(k.index); w.word(if k.primary then "1" else "0"); reason(w, k.id, k.index, k.notInvocable); w.end()
      k.annotations.foreach(a => annotation(w, a, types))
      k.clauses.foreach(c => clause(w, c, types))
      visibility(w, k.visibility)
      defaults(w, k.id, k.index, k.defaultsIndex, k.parameters)
      nullRejecting(w, k.parameters)
      targets(w, k.annotations, -1, -1)
      parameterTargets(w, k.clauses)
      // x w: the known defaults of an annotation class's constructor parameters (phase 2).
      var i = 0
      val ps = k.parameters
      while i < ps.size do
        ps(i).defaultValue.foreach { v =>
          if !ps(i).hasDefault then throw new IllegalArgumentException(k.id + ": parameter " + ps(i).name + " has a default value but no default")
          w.tag('x'); w.word("w"); w.nat(i); value(w, v, types); w.end()
        }
        i += 1
    }
    spec.properties.foreach { p =>
      w.tag('v'); w.sym(p.id); w.str(p.name); w.word(p.kind.toString); w.nat(types(p.tpe)); w.nat(p.runtimeClass); w.nat(p.getter); w.idx(p.setter); w.end()
      p.annotations.foreach(a => annotation(w, a, types))
      inheritance(w, p.overrides, p.copiedAnnotations, Nil, types)
      visibility(w, p.visibility)
      if p.updater >= 0 then
        if p.updater != p.getter then throw new IllegalArgumentException(p.id + ": the update index is the property's position")
        w.tag('x'); w.word("u"); w.nat(p.updater); w.end()
      p.notReadable.foreach { r =>
        if r.isEmpty then throw new IllegalArgumentException(p.id + ": an unreadable property needs a reason")
        if p.setter >= 0 || p.updater >= 0 then throw new IllegalArgumentException(p.id + ": an unreadable property is neither writable nor updatable")
        w.tag('x'); w.word("r"); w.str(r); w.end()
      }
      p.inheritedFrom.foreach { a => w.tag('x'); w.word("i"); w.sym(a); w.end() }
      if p.rejectsNull then
        w.tag('x'); w.word("N"); w.end()
      storage(w, p, primary)
      // x s: the sites of the property's annotations, where they differ from the derived rule (phase 2).
      if p.annotations.nonEmpty then
        var differs = false
        var i       = 0
        while i < p.annotations.size do
          if p.annotations(i).site != derivedPropertySite(p, i) then differs = true
          i += 1
        if differs then
          w.tag('x'); w.word("s"); p.annotations.foreach(a => w.word(a.site.toString)); w.end()
      targets(w, p.annotations, -1, -1)
    }
    spec.methods.foreach { m =>
      w.tag('m'); w.sym(m.id); w.str(m.name); w.idx(m.index); w.nat(types(m.returnType)); reason(w, m.id, m.index, m.notInvocable); w.end()
      m.typeParameters.foreach(tp => typeParameter(w, tp, types))
      m.annotations.foreach(a => annotation(w, a, types))
      m.clauses.foreach(c => clause(w, c, types))
      inheritance(w, m.overrides, m.copiedAnnotations, m.clauses, types)
      visibility(w, m.visibility)
      defaults(w, m.id, m.index, m.defaultsIndex, m.parameters)
      nullRejecting(w, m.parameters)
      words(w, Seq(m.modifiers.isAbstract -> "abstract", m.modifiers.isFinal -> "final", m.modifiers.isOverride -> "override",
        m.modifiers.isInline -> "inline", m.modifiers.isExtension -> "extension", m.modifiers.isInfix -> "infix"))
      m.inheritedFrom.foreach { a => w.tag('x'); w.word("i"); w.sym(a); w.end() }
      targets(w, m.annotations, -1, -1)
      parameterTargets(w, m.clauses)
      typeParameterAnnotations(w, m.typeParameters, types)
    }
    // x K: the occurrences that call a constructor other than the annotation class's primary one (phase 6, P8).
    var calls = false
    mapAnnotationOccurrences(spec) { (a, n) =>
      if a.constructor.nonEmpty then
        if !calls then
          w.tag('x'); w.word("K")
          calls = true
        w.nat(n); w.sym(a.constructor)
      a
    }
    if calls then w.end()
    w.result

  /** The site a property's annotation at `position` has unless an `x s` record says otherwise (phase 2): `Field` if
    * the property's field carries it, else `ConstructorParameter` if the property is the `val` or `var` of a primary
    * constructor parameter (an annotation written there stays there, 8.4), else `Getter`.
    */
  private def derivedPropertySite(p: PropertySpec, position: Int): AnnotationSite =
    // No `exists` or `contains` (whose implementation is `exists` with a closure): the runtime derives sites on a class's
    // first read (1.1.0, RR-V8).
    if p.field.isDefined && holds(p.field.get.annotations, position) then AnnotationSite.Field
    else if p.constructorParameter >= 0 then AnnotationSite.ConstructorParameter
    else AnnotationSite.Getter

  /** Whether `positions` holds `n`. */
  private def holds(positions: Seq[Int], n: Int): Boolean =
    var i = 0
    while i < positions.length && positions(i) != n do i += 1
    i < positions.length

  /** `x t` (of the preceding element, or the class before its first member) or, with a clause, `x q` (of a parameter
    * of the preceding constructor or method): the declared targets of each annotation that has some (phase 2).
    */
  private def targets(w: Writer, as: Seq[AnnotationSpec], clause: Int, index: Int): Unit =
    var i = 0
    while i < as.size do
      val ts = as(i).targets
      if ts.nonEmpty then
        if clause < 0 then
          w.tag('x'); w.word("t")
        else
          w.tag('x'); w.word("q"); w.nat(clause); w.nat(index)
        w.nat(i); ts.foreach(w.sym); w.end()
      i += 1

  private def parameterTargets(w: Writer, clauses: Seq[ParameterClause]): Unit =
    var c = 0
    while c < clauses.size do
      val ps = clauses(c).parameters
      var i  = 0
      while i < ps.size do
        targets(w, ps(i).annotations, c, i)
        i += 1
      c += 1

  /** `x g`: the annotations of type parameters, of the class (before its first member) or of the preceding method. */
  private def typeParameterAnnotations(w: Writer, tps: Seq[TypeParameterSpec], types: TypeTable): Unit =
    var i = 0
    while i < tps.size do
      tps(i).annotations.foreach { a =>
        if a.source.nonEmpty then throw new IllegalArgumentException("a type parameter annotation has no source: " + a.annotationType)
        w.tag('x'); w.word("g"); w.nat(i); annotationFields(w, a, types); w.end()
      }
      i += 1

  /** `x l` and `x p` of a property, each only where the model differs from the derived rule (phase 1b). */
  private def storage(w: Writer, p: PropertySpec, primary: Array[String]): Unit =
    val stored = storageKind(p.kind)
    p.field match
      case None =>
        if stored then
          w.tag('x'); w.word("l"); w.word("-"); w.end()
      case Some(f) =>
        if !stored then throw new IllegalArgumentException(p.id + ": a field needs a property of kind Val, Var, LazyVal or JavaField, not " + p.kind)
        var last = -1
        f.annotations.foreach { a =>
          if a <= last || a >= p.annotations.size then throw new IllegalArgumentException(p.id + ": field annotation positions must ascend within the property's " + p.annotations.size)
          last = a
        }
        if f.isStatic || f.annotations != derivedFieldAnnotations(p, p.constructorParameter) then
          w.tag('x'); w.word("l"); w.nat(if f.isStatic then 1 else 0); f.annotations.foreach(w.nat); w.end()
    if p.constructorParameter < -1 || p.constructorParameter >= primary.length then
      throw new IllegalArgumentException(p.id + ": constructor parameter " + p.constructorParameter + " outside the " + primary.length + " parameters of the primary constructor")
    if p.constructorParameter != derivedConstructorParameter(p, p.field.isDefined, primary) then
      w.tag('x'); w.word("p"); w.idx(p.constructorParameter); w.end()

  /** The kinds of property that have storage unless an `x l -` says otherwise (phase 1b); a public Java field (phase 2). */
  private def storageKind(k: PropertyKind): Boolean = k == PropertyKind.Val || k == PropertyKind.Var || k == PropertyKind.LazyVal || k == PropertyKind.JavaField

  /** The names of the flattened parameters of the primary constructor; none if it is not described. Loops, not collection
    * operations, here and in the two functions below: the runtime runs them (see `derivedFieldAnnotations`).
    */
  private def primaryNames(constructors: collection.Seq[ConstructorSpec]): Array[String] =
    var k = 0
    while k < constructors.length && !constructors(k).primary do k += 1
    if k == constructors.length then NoNames
    else
      val clauses = constructors(k).clauses
      var n       = 0
      var c       = 0
      while c < clauses.length do
        n += clauses(c).parameters.length
        c += 1
      val names = new Array[String](n)
      var i     = 0
      c = 0
      while c < clauses.length do
        val ps = clauses(c).parameters
        var j  = 0
        while j < ps.length do
          names(i) = ps(j).name
          i += 1
          j += 1
        c += 1
      names

  private val NoNames = new Array[String](0)

  /** The constructor parameter of a property without `x p`: for a declared property with a field, the parameter of the
    * primary constructor with its name.
    */
  private def derivedConstructorParameter(p: PropertySpec, hasField: Boolean, primary: Array[String]): Int =
    if !hasField || p.inheritedFrom.isDefined then -1
    else
      var i = 0
      while i < primary.length && primary(i) != p.name do i += 1
      if i < primary.length then i else -1

  /** The positions of a field's own annotations without `x l`: none for a constructor val or var, all otherwise.
    *
    * Built with a loop, not `Vector.range`: that one goes through `NumericRange`, and a collection type that the runtime
    * instantiates becomes a possible receiver of every collection call in application code. In a native image the
    * dispatchers inline such calls (`weights.sum` of the synthetic classes), and `Vector.range` alone added about 1.2 KB
    * to every class of the synthetic module (docs/phase1/phase1b.md, milestone 1).
    */
  private def derivedFieldAnnotations(p: PropertySpec, constructorParameter: Int): Seq[Int] =
    val n = p.annotations.size
    if constructorParameter >= 0 || n == 0 then Vector.empty
    else
      val b = Vector.newBuilder[Int]
      var i = 0
      while i < n do
        b += i
        i += 1
      b.result()

  /** `spec` with the field and constructor parameter of every property replaced by what the rule derives: the model whose
    * text has no `x l` and no `x p` record. For tests that build models by hand.
    */
  /** `spec` with `f` applied to every annotation occurrence, with its position in the order documented on
    * [[AnnotationSpec.instance]]: class annotations; for each constructor its annotations, then those of its parameters;
    * for each property its annotations; for each method its annotations, then those of its parameters; the copies of
    * the class; for each property its copies; for each method its copies, then those of its parameters; the annotations
    * of the class's type parameters; for each method those of its type parameters; the carried meta-annotations. The
    * generator numbers the typed instances in this order, `x K` names occurrences by their position in it (phase 6).
    */
  private[reflection] def mapAnnotationOccurrences(spec: ClassSpec)(f: (AnnotationSpec, Int) => AnnotationSpec): ClassSpec =
    var n = 0
    def each(as: Seq[AnnotationSpec]): Seq[AnnotationSpec] =
      if as.isEmpty then as
      else
        as.map { a =>
          val b = f(a, n)
          n += 1
          b
        }
    def own(cs: Seq[ParameterClause]): Seq[ParameterClause] =
      cs.map(c => c.copy(parameters = c.parameters.map(p => p.copy(annotations = each(p.annotations)))))
    def copies(cs: Seq[ParameterClause]): Seq[ParameterClause] =
      cs.map(c => c.copy(parameters = c.parameters.map(p => p.copy(copiedAnnotations = each(p.copiedAnnotations)))))
    val classAnnotations = each(spec.annotations)
    val constructors = spec.constructors.map { k =>
      val as = each(k.annotations)
      k.copy(annotations = as, clauses = own(k.clauses))
    }
    val properties = spec.properties.map(p => p.copy(annotations = each(p.annotations)))
    val methods = spec.methods.map { m =>
      val as = each(m.annotations)
      m.copy(annotations = as, clauses = own(m.clauses))
    }
    val classCopies    = each(spec.copiedAnnotations)
    val propertyCopies = properties.map(p => p.copy(copiedAnnotations = each(p.copiedAnnotations)))
    val methodCopies = methods.map { m =>
      val as = each(m.copiedAnnotations)
      m.copy(copiedAnnotations = as, clauses = copies(m.clauses))
    }
    val classTypeParameters  = spec.typeParameters.map(tp => tp.copy(annotations = each(tp.annotations)))
    val methodTypeParameters = methodCopies.map(m => m.copy(typeParameters = m.typeParameters.map(tp => tp.copy(annotations = each(tp.annotations)))))
    val carried              = each(spec.carriedMetaAnnotations)
    spec.copy(annotations = classAnnotations, constructors = constructors, properties = propertyCopies, methods = methodTypeParameters,
      copiedAnnotations = classCopies, typeParameters = classTypeParameters, carriedMetaAnnotations = carried)

  private[internal] def derivedStorage(spec: ClassSpec): ClassSpec =
    val primary = primaryNames(spec.constructors)
    derivedSites(spec.copy(properties = spec.properties.map { p =>
      val stored = storageKind(p.kind)
      val ctor   = derivedConstructorParameter(p, stored, primary)
      p.copy(field = if stored then Some(FieldSpec(false, derivedFieldAnnotations(p, ctor))) else None, constructorParameter = ctor)
    }))

  /** `spec` with every annotation's site set as the decoder derives it where no `x s` record states one (phase 2); for
    * tests, which build models by hand.
    */
  private[internal] def derivedSites(spec: ClassSpec): ClassSpec =
    def at(as: Seq[AnnotationSpec], site: AnnotationSite): Seq[AnnotationSpec] = as.map(_.copy(site = site))
    def clauses(cs: Seq[ParameterClause], site: AnnotationSite): Seq[ParameterClause] =
      cs.map(c => c.copy(parameters = c.parameters.map(p => p.copy(annotations = at(p.annotations, site), copiedAnnotations = at(p.copiedAnnotations, site)))))
    def typeParameters(tps: Seq[TypeParameterSpec]): Seq[TypeParameterSpec] = tps.map(tp => tp.copy(annotations = at(tp.annotations, AnnotationSite.TypeParameter)))
    spec.copy(
      typeParameters = typeParameters(spec.typeParameters),
      annotations = at(spec.annotations, AnnotationSite.Class),
      copiedAnnotations = at(spec.copiedAnnotations, AnnotationSite.Class),
      carriedMetaAnnotations = at(spec.carriedMetaAnnotations, AnnotationSite.Class),
      constructors = spec.constructors.map(k => k.copy(annotations = at(k.annotations, AnnotationSite.Constructor), clauses = clauses(k.clauses, AnnotationSite.ConstructorParameter))),
      properties = spec.properties.map(p =>
        p.copy(annotations = p.annotations.indices.map(i => p.annotations(i).copy(site = derivedPropertySite(p, i))), copiedAnnotations = at(p.copiedAnnotations, AnnotationSite.Getter))
      ),
      methods = spec.methods.map(m =>
        m.copy(
          typeParameters = typeParameters(m.typeParameters),
          annotations = at(m.annotations, AnnotationSite.Method),
          copiedAnnotations = at(m.copiedAnnotations, AnnotationSite.Method),
          clauses = clauses(m.clauses, AnnotationSite.Parameter)
        )
      )
    )

  /** `x m word*`: the modifiers that are set, of the class (before the first member) or of the preceding method; nothing
    * when none is set (milestone 3a).
    */
  private def words(w: Writer, flags: Seq[(Boolean, String)]): Unit =
    val set = flags.collect { case (true, word) => word }
    if set.nonEmpty then
      w.tag('x'); w.word("m"); set.foreach(w.word); w.end()

  /** `x N`: the parameters of the preceding constructor or method that reject `null` (their type is a value class), by
    * flattened position (10.3; phase 6). Nothing where none does.
    */
  private def nullRejecting(w: Writer, parameters: Seq[ParameterSpec]): Unit =
    var any = false
    var i   = 0
    while i < parameters.size do
      if parameters(i).rejectsNull then
        if !any then
          w.tag('x'); w.word("N")
          any = true
        w.nat(i)
      i += 1
    if any then w.end()

  /** `x f`: the parameters of the preceding constructor or method that have a default, by flattened position, and the
    * index of its `…WithDefaults` case (10.1, 10.3): its own index, or `-` where the generated class has none.
    */
  private def defaults(w: Writer, id: String, index: Int, defaultsIndex: Int, parameters: Seq[ParameterSpec]): Unit =
    if defaultsIndex >= 0 && defaultsIndex != index then
      throw new IllegalArgumentException(id + ": the index of a …WithDefaults case is the member's own index")
    val positions = parameters.indices.filter(i => parameters(i).hasDefault)
    if positions.nonEmpty then
      w.tag('x'); w.word("f"); w.idx(defaultsIndex); positions.foreach(w.nat); w.end()
    else if defaultsIndex >= 0 then throw new IllegalArgumentException(id + ": a …WithDefaults case without a parameter that has a default")

  /** The extension records of a member (8.7): its override chain, the annotations copied into it and into its
    * parameters.
    */
  private def inheritance(w: Writer, overrides: Seq[String], copies: Seq[AnnotationSpec], clauses: Seq[ParameterClause], types: TypeTable): Unit =
    if overrides.nonEmpty then
      w.tag('x'); w.word("o"); overrides.foreach(w.sym); w.end()
    copies.foreach(a => copied(w, 'd', a, types))
    var c = 0
    while c < clauses.size do
      val ps = clauses(c).parameters
      var i  = 0
      while i < ps.size do
        ps(i).copiedAnnotations.foreach { a =>
          if a.source.isEmpty then throw new IllegalArgumentException("a copied annotation needs its source: " + a.annotationType)
          w.tag('x'); w.word("e"); w.sym(a.source); w.nat(c); w.nat(i); annotationFields(w, a, types); w.end()
        }
        i += 1
      c += 1

  /** `x v`: the visibility of the preceding member, for a private or protected one (ADR-027). */
  private def visibility(w: Writer, v: Visibility): Unit = v match
    case Visibility.Public    => ()
    case Visibility.Private   => w.tag('x'); w.word("v"); w.word("private"); w.end()
    case Visibility.Protected => w.tag('x'); w.word("v"); w.word("protected"); w.end()

  /** `x c` or `x d`: a copied annotation with its source. */
  private def copied(w: Writer, sub: Char, a: AnnotationSpec, types: TypeTable): Unit =
    if a.source.isEmpty then throw new IllegalArgumentException("a copied annotation needs its source: " + a.annotationType)
    w.tag('x'); w.word(sub.toString); w.sym(a.source); annotationFields(w, a, types); w.end()

  /** The encoded module index of `entries`, in slot order; `notInherited` lists the annotation classes marked
    * `@notInherited` that the module's specifications use (8.7). `requiresRelease`, if not empty, is written as the
    * `x r` record: the earliest release, `major.minor`, whose reader the module needs. The 1.0 generator writes none.
    */
  def encodeIndex(
      entries: Seq[IndexEntry],
      notInherited: Seq[String] = Nil,
      metaAnnotations: Seq[MetaAnnotationEntry] = Nil,
      proxyShapes: Seq[ProxyShapeSpec] = Nil,
      intercepted: Seq[InterceptedSpec] = Nil,
      membersIndexed: Boolean = false,
      requiresRelease: String = ""
  ): String =
    if requiresRelease.nonEmpty &&
      (majorMinor(requiresRelease).isEmpty || requiresRelease.indexOf('.') != requiresRelease.lastIndexOf('.') || requiresRelease.indexOf('-') >= 0)
    then
      throw new IllegalArgumentException("a required release is major.minor: " + requiresRelease)
    val symbols = mutable.LinkedHashMap.empty[String, Int]
    def symbol(s: String): Unit = if !symbols.contains(s) then symbols(s) = symbols.size
    entries.foreach { e =>
      symbol(e.id); e.annotations.foreach(symbol); e.baseClasses.foreach(symbol); e.copiedAnnotations.foreach(symbol)
    }
    notInherited.foreach(symbol)
    metaAnnotations.foreach { m => symbol(m.annotationType); m.metaTypes.foreach(symbol) }
    proxyShapes.foreach { s => s.interfaces.foreach(symbol); s.members.foreach(m => symbol(m.owner)) }
    intercepted.foreach { s => symbol(s.cls); s.members.foreach(m => symbol(m.owner)) }
    // Phase 6a (RR-24): the member annotation classes after the symbols of before, so that their numbers do not move.
    entries.foreach(_.memberAnnotations.foreach(symbol))
    // Phase 6a: each reason text once, as a symbol after every other one (existing numbers do not move), referenced by
    // x Q, x U and x V: a module of final classes that request proxies repeats "it is final: ..." twice per class.
    entries.foreach { e => e.notProxyable.foreach(symbol); e.notDelegable.foreach(symbol); e.notInterceptable.foreach(symbol) }
    if intercepted.map(_.cls).distinct.size != intercepted.size then throw new IllegalArgumentException("a class with two intercepted subclasses")
    def memberList(members: Seq[ProxyMemberSpec], w: Writer): Unit =
      if members.nonEmpty then
        w.tag('x'); w.word("t")
        members.foreach { m =>
          if m.kind < ProxyMemberSpec.Invoke || m.kind > ProxyMemberSpec.Set then throw new IllegalArgumentException("a proxy member of kind " + m.kind)
          if m.member.isEmpty then throw new IllegalArgumentException("a proxy member without id")
          w.nat(symbols(m.owner)); w.nat(m.kind); w.str(m.member)
        }
        w.end()
    val w = new Writer("")
    w.header(IndexHeader)
    // x r first, so that an older reader meets it before any record it might not understand (review finding F2).
    if requiresRelease.nonEmpty then
      w.tag('x'); w.word("r"); w.str(requiresRelease); w.end()
    symbols.keys.foreach { s => w.tag('s'); w.str(s); w.end() }
    if notInherited.nonEmpty then
      w.tag('x'); w.word("n"); notInherited.foreach(a => w.nat(symbols(a))); w.end()
    // x m: the meta-annotation classes of an annotation class without descriptor and the slot that carries their data
    // (phase 2).
    metaAnnotations.foreach { m =>
      if m.carrier < 0 || m.carrier >= entries.size then throw new IllegalArgumentException("meta-annotations of " + m.annotationType + ": no slot " + m.carrier)
      w.tag('x'); w.word("m"); w.nat(symbols(m.annotationType)); w.nat(m.carrier); m.metaTypes.foreach(t => w.nat(symbols(t))); w.end()
    }
    // x s: the proxy shapes the module registers, interfaces in canonical order (phase 5).
    proxyShapes.foreach { s =>
      if s.interfaces.isEmpty then throw new IllegalArgumentException("a proxy shape without interfaces")
      if s.interfaces.distinct.size != s.interfaces.size then throw new IllegalArgumentException("a proxy shape names an interface twice: " + s.interfaces.mkString(", "))
      w.tag('x'); w.word("s"); s.interfaces.foreach(i => w.nat(symbols(i))); w.end()
      // x t: the members of the shape's generated proxy class (generated proxies).
      memberList(s.members, w)
    }
    // x i: the classes with an intercepted subclass, each followed by its members (milestone 3).
    intercepted.foreach { s =>
      w.tag('x'); w.word("i"); w.nat(symbols(s.cls)); w.end()
      memberList(s.members, w)
      // x I: the constructor the subclass calls, where it is not the primary one (phase 6a, RR-28).
      s.constructor.foreach { k =>
        if k.isEmpty then throw new IllegalArgumentException("an empty constructor id for the intercepted subclass of " + s.cls)
        w.tag('x'); w.word("I"); w.str(k); w.end()
      }
    }
    // x w: the entries record the annotation classes on their members (phase 6a, RR-24).
    if membersIndexed then
      w.tag('x'); w.word("w"); w.end()
    else if entries.exists(_.memberAnnotations.nonEmpty) then
      throw new IllegalArgumentException("member annotation classes in an index that does not declare them recorded (x w)")
    entries.foreach { e =>
      w.tag('e'); w.word(e.kind.toString); w.nat(symbols(e.id)); w.str(e.fullName); w.str(e.binaryName); w.nat(e.annotations.size)
      e.annotations.foreach(a => w.nat(symbols(a)))
      e.baseClasses.foreach(b => w.nat(symbols(b)))
      w.end()
      if e.copiedAnnotations.nonEmpty then
        w.tag('x'); w.word("c"); e.copiedAnnotations.foreach(a => w.nat(symbols(a))); w.end()
      // x M: the annotation classes on the class's members and their parameters (phase 6a, RR-24).
      if e.memberAnnotations.nonEmpty then
        w.tag('x'); w.word("M"); e.memberAnnotations.foreach(a => w.nat(symbols(a))); w.end()
      // x a: an adopted class and its structural fingerprint (9.6; phase 3 follow-up).
      if e.adopted then
        if e.fingerprint.isEmpty then throw new IllegalArgumentException("adopted entry " + e.id + " without a fingerprint")
        w.tag('x'); w.word("a"); w.str(e.fingerprint); w.end()
      else if e.fingerprint.nonEmpty then throw new IllegalArgumentException("fingerprint of " + e.id + ", which is not adopted")
      // x p, x Q: a proxyable trait, or why a trait is not (phase 5; the reason a symbol since phase 6a).
      if e.proxyable then
        if e.notProxyable.isDefined then throw new IllegalArgumentException(e.id + " is proxyable and not proxyable")
        w.tag('x'); w.word("p"); w.end()
      e.notProxyable.foreach { reason =>
        if reason.isEmpty then throw new IllegalArgumentException(e.id + ": not proxyable without a reason")
        w.tag('x'); w.word("Q"); w.nat(symbols(reason)); w.end()
      }
      // x U, x V: why a class that requests a proxy has no delegating class proxy, no intercepted subclass (milestone 3; the
      // reason a symbol since phase 6a).
      e.notDelegable.foreach { reason =>
        if reason.isEmpty then throw new IllegalArgumentException(e.id + ": not delegable without a reason")
        w.tag('x'); w.word("U"); w.nat(symbols(reason)); w.end()
      }
      e.notInterceptable.foreach { reason =>
        if reason.isEmpty then throw new IllegalArgumentException(e.id + ": not interceptable without a reason")
        w.tag('x'); w.word("V"); w.nat(symbols(reason)); w.end()
      }
    }
    w.result

  // ===============================================================================================================
  // Source positions (phase 6a, CDI requirement RR-12)

  /** The source positions of a module (phase 6a, CDI requirement RR-12): a side file next to the build manifest for
    * build-time tools, never read at run time.
    */
  final val PositionsHeader = "anjunar-positions 1"

  /** Encodes the positions of a module's classes and members in `SymbolId` order:
    *
    * {{{
    * anjunar-positions 1
    * f ap0/x/src/main/scala/p/A.scala     a source file; numbered from 0 in order of first use
    * p p/A# 0 3 1                         SymbolId, file number, line, column (both 0: the file only)
    * z 1A2B3C4D                           end record, as in the index
    * }}}
    *
    * A reader skips records with another tag.
    */
  def encodePositions(positions: Seq[PositionSpec]): String =
    // Through `SeqOps.sortBy`, a call the api already pins (collectionUsageCheck), not `Seq.sortBy` or `Vector.sortBy`.
    val sorted = (positions: scala.collection.SeqOps[PositionSpec, Seq, Seq[PositionSpec]]).sortBy(_.id)
    if sorted.map(_.id).distinct.size != sorted.size then throw new IllegalArgumentException("a symbol with two positions")
    val files = mutable.LinkedHashMap.empty[String, Int]
    sorted.foreach(p => if !files.contains(p.file) then files(p.file) = files.size)
    val w = new Writer("")
    w.header(PositionsHeader)
    files.keys.foreach { f => w.tag('f'); w.str(f); w.end() }
    sorted.foreach { p =>
      if p.id.isEmpty || p.file.isEmpty then throw new IllegalArgumentException("a position without symbol or file: " + p)
      w.tag('p'); w.str(p.id); w.nat(files(p.file)); w.nat(p.line); w.nat(p.column); w.end()
    }
    w.result

  /** Decodes [[encodePositions]]; `source` names the text in messages. */
  def decodePositions(text: String, source: String): Vector[PositionSpec] =
    val r     = new Reader(text, "source positions of " + source)
    r.header(PositionsHeader)
    val files = mutable.ArrayBuffer.empty[String]
    val out   = Vector.newBuilder[PositionSpec]
    while !r.atEnd do
      r.peek match
        case 'f' =>
          r.record()
          files += r.str()
          r.end()
        case 'p' =>
          r.record()
          val id = r.str()
          val f  = r.nat()
          if f >= files.size then r.fail("file " + f + " is not defined (" + files.size + " files)")
          out += PositionSpec(id, files(f), r.nat(), r.nat())
          r.end()
        case _ => r.skip()
    out.result()

  /** Splits encoded text after line ends into chunks of at most `limit` characters (at most [[MaxChunk]]). */
  def chunks(text: String, limit: Int = MaxChunk): Vector[String] =
    require(limit > 0 && limit <= MaxChunk, "chunk limit must be in 1 to " + MaxChunk + ": " + limit)
    val out   = Vector.newBuilder[String]
    var start = 0
    while start < text.length do
      if text.length - start <= limit then
        out += text.substring(start)
        start = text.length
      else
        val cut = text.lastIndexOf('\n', start + limit - 1)
        if cut < start then
          throw new IllegalArgumentException("a record of " + (text.indexOf('\n', start) - start + 1) + " characters does not fit into a chunk of " + limit)
        out += text.substring(start, cut + 1)
        start = cut + 1
    out.result()

  /** The type-information document of a module (phase 4; 6.5, 9.4; [[com.anjunar.scalaee.reflection.spi.MetadataModule.types]]): what the registry knows
    * about declarations without descriptor that the module's classes need for conformance, as [[TypeInfo]]s in
    * `SymbolId` order, each symbol once. One type table for the whole document (type records as in a class
    * specification, `D` included), then per declaration:
    *
    *  - `c symbol kind`: a skeleton class (6.5), followed by its type parameters (`g`), its declared parents (`p`, only
    *    where known), its base types (`b`) and its modifiers (`m`, only where one is set);
    *  - `o symbol upper underlying`: an opaque type alias, followed by its type parameters (`g`);
    *  - `a symbol alias`: a transparent type alias, followed by its type parameters (`g`);
    *  - `v symbol widened`: a stable value whose singleton type a signature uses.
    *
    * Only skeletons: a class with a descriptor gets its [[TypeInfo]] from the descriptor.
    */
  def encodeTypes(infos: Seq[TypeInfo]): String =
    val types = new TypeTable
    def params(ps: Seq[TypeParameterInfo]): Unit = ps.foreach { p => types.add(p.lowerBound); types.add(p.upperBound) }
    var last = ""
    infos.foreach { i =>
      val s = i.symbol.value
      if s.isEmpty then throw new IllegalArgumentException("type information without a symbol")
      if s <= last then throw new IllegalArgumentException("type information out of SymbolId order or twice: " + s)
      last = s
      i match
        case c: TypeInfo.ClassInfo =>
          if c.level != TypeInfoLevel.Skeleton then throw new IllegalArgumentException(s + ": the type information of a module holds skeletons only")
          params(c.typeParameters); c.parents.foreach(types.add); c.baseTypes.foreach(types.add)
        case o: TypeInfo.OpaqueInfo => params(o.typeParameters); types.add(o.upperBound); types.add(o.underlying)
        case a: TypeInfo.AliasInfo  => params(a.typeParameters); types.add(a.alias)
        case v: TypeInfo.ValueInfo  => types.add(v.widened)
    }
    val w = new Writer("")
    w.header(TypesHeader)
    types.entries.foreach(t => writeType(w, t, types))
    def typeParameters(ps: Seq[TypeParameterInfo]): Unit =
      ps.foreach(p => { w.tag('g'); w.str(p.name); w.word(variance(p.variance)); w.nat(types(p.lowerBound)); w.nat(types(p.upperBound)); w.end() })
    infos.foreach {
      case c: TypeInfo.ClassInfo =>
        w.tag('c'); w.str(c.symbol.value); w.word(c.kind.toString); w.end()
        typeParameters(c.typeParameters)
        if c.parents.nonEmpty then
          w.tag('p'); c.parents.foreach(t => w.nat(types(t))); w.end()
        w.tag('b'); c.baseTypes.foreach(t => w.nat(types(t))); w.end()
        val m   = c.modifiers
        val set = Seq(m.isAbstract -> "abstract", m.isFinal -> "final", m.isSealed -> "sealed", m.isCase -> "case", m.isOpen -> "open", m.isValueClass -> "value")
          .collect { case (true, word) => word }
        if set.nonEmpty then
          w.tag('m'); set.foreach(w.word); w.end()
      case o: TypeInfo.OpaqueInfo =>
        w.tag('o'); w.str(o.symbol.value); w.nat(types(o.upperBound)); w.nat(types(o.underlying)); w.end()
        typeParameters(o.typeParameters)
      case a: TypeInfo.AliasInfo =>
        w.tag('a'); w.str(a.symbol.value); w.nat(types(a.alias)); w.end()
        typeParameters(a.typeParameters)
      case v: TypeInfo.ValueInfo =>
        w.tag('v'); w.str(v.symbol.value); w.nat(types(v.widened)); w.end()
    }
    w.result

  private def typeParameter(w: Writer, tp: TypeParameterSpec, types: TypeTable): Unit =
    w.tag('g'); w.str(tp.name); w.word(variance(tp.variance)); w.nat(types(tp.lowerBound)); w.nat(types(tp.upperBound)); w.end()

  /** The reason field of a constructor or method: present exactly when it is not invocable (index `-1`). */
  private def reason(w: Writer, id: String, index: Int, reason: Option[String]): Unit =
    if (index == -1) != reason.exists(_.nonEmpty) then
      throw new IllegalArgumentException(id + ": a member has dispatch index -1 exactly when it has a non-empty reason why it is not invocable")
    reason.foreach(w.str)

  private def clause(w: Writer, c: ParameterClause, types: TypeTable): Unit =
    w.tag('l')
    w.word(c.kind match
      case ClauseKind.Plain    => "p"
      case ClauseKind.Using    => "u"
      case ClauseKind.Implicit => "i"
    )
    w.end()
    c.parameters.foreach { p =>
      w.tag('q'); w.str(p.name); w.nat(types(p.tpe)); w.nat(p.runtimeClass); w.end()
      p.annotations.foreach(a => annotation(w, a, types))
    }

  private def annotation(w: Writer, a: AnnotationSpec, types: TypeTable): Unit =
    if a.source.nonEmpty then throw new IllegalArgumentException("a declared annotation has no source: " + a.annotationType + " from " + a.source)
    w.tag('a'); annotationFields(w, a, types); w.end()

  private def annotationFields(w: Writer, a: AnnotationSpec, types: TypeTable): Unit =
    if a.names.size != a.values.size then throw new IllegalArgumentException("annotation " + a.annotationType + ": names and values differ in length")
    w.sym(a.annotationType); w.idx(a.instance)
    var i = 0
    while i < a.names.size do
      w.str(a.names(i)); value(w, a.values(i), types)
      i += 1

  private def value(w: Writer, v: AnnotationValue, types: TypeTable): Unit = v match
    case AnnotationValue.Str(s)                => w.word("s"); w.str(s)
    case AnnotationValue.Bool(b)               => w.word("z"); w.word(if b then "1" else "0")
    case AnnotationValue.Integral(n, width)    => w.word(integralTag(width)); w.word(java.lang.Long.toString(n))
    case AnnotationValue.Floating(d, isFloat)  => w.word(if isFloat then "f" else "d"); w.word(java.lang.Double.toString(d))
    case AnnotationValue.ClassRef(t)           => w.word("y"); w.nat(types(t))
    case AnnotationValue.EnumCase(enumType, n) => w.word("e"); w.sym(enumType.value); w.str(n)
    case AnnotationValue.Arr(elements)         => w.word("r"); w.nat(elements.size); elements.foreach(value(w, _, types))
    case AnnotationValue.Nested(data)          => w.word("n"); annotationData(w, data, types)
    case AnnotationValue.Unevaluated(source)   => w.word("u"); w.str(source)

  private def annotationData(w: Writer, data: AnnotationData, types: TypeTable): Unit =
    if data.names.size != data.values.size then throw new IllegalArgumentException("annotation " + data.annotationType.value + ": names and values differ in length")
    w.sym(data.annotationType.value); w.nat(data.names.size)
    var i = 0
    while i < data.names.size do
      w.str(data.names(i)); value(w, data.values(i), types)
      i += 1

  private def integralTag(width: IntegralWidth): String = width match
    case IntegralWidth.Byte  => "b"
    case IntegralWidth.Short => "h"
    case IntegralWidth.Char  => "c"
    case IntegralWidth.Int   => "i"
    case IntegralWidth.Long  => "j"

  private def variance(v: Variance): String = v match
    case Variance.Invariant     => "="
    case Variance.Covariant     => "+"
    case Variance.Contravariant => "-"

  private def writeType(w: Writer, t: Type, types: TypeTable): Unit =
    t match
      case Type.Class(s)            => w.tag('C'); w.sym(s.value)
      case Type.Applied(c, args)    => w.tag('A'); w.nat(types(c)); args.foreach(a => w.nat(types(a)))
      case Type.Param(o, i)         => w.tag('P'); w.sym(o.value); w.nat(i)
      case Type.Wildcard(lo, hi)    => w.tag('W'); w.nat(types(lo)); w.nat(types(hi))
      case Type.Union(ms)           => w.tag('U'); ms.foreach(m => w.nat(types(m)))
      case Type.Intersection(ms)    => w.tag('I'); ms.foreach(m => w.nat(types(m)))
      case Type.Singleton(p)        => w.tag('S'); w.sym(p.value)
      case Type.Constant(v, k)      => w.tag('K'); constant(w, v, k)
      case Type.Opaque(s, args)     => w.tag('O'); w.sym(s.value); args.foreach(a => w.nat(types(a)))
      case Type.Member(p, n)        => w.tag('M'); w.nat(types(p)); w.str(n)
      case Type.Lambda(ps, body)    =>
        w.tag('L'); w.nat(types(body)); w.nat(ps.size)
        ps.foreach(p => { w.str(p.name); w.word(variance(p.variance)); w.nat(types(p.lowerBound)); w.nat(types(p.upperBound)) })
      case Type.Bound(l, i)         => w.tag('D'); w.nat(l); w.nat(i)
      case Type.ByName(u)           => w.tag('B'); w.nat(types(u))
      case Type.Repeated(e)         => w.tag('R'); w.nat(types(e))
      case Type.Annotated(u, as)    => w.tag('N'); w.nat(types(u)); w.nat(as.size); as.foreach(a => annotationData(w, a, types))
      case Type.Unsupported(d)      => w.tag('X'); w.str(d)
    w.end()

  /** The tag comes from the constant's kind, never from the run-time class of the boxed value (docs/platforms/spike.md,
    * P18). On the JVM a value not boxed as its kind's class fails here with a `ClassCastException`.
    */
  private def constant(w: Writer, v: Any, kind: ConstantKind): Unit = kind match
    case ConstantKind.Boolean => w.word("z"); w.word(if v.asInstanceOf[Boolean] then "1" else "0")
    case ConstantKind.Byte    => w.word("b"); w.word(java.lang.Byte.toString(v.asInstanceOf[Byte]))
    case ConstantKind.Short   => w.word("h"); w.word(java.lang.Short.toString(v.asInstanceOf[Short]))
    case ConstantKind.Char    => w.word("c"); w.word(Integer.toString(v.asInstanceOf[Char].toInt))
    case ConstantKind.Int     => w.word("i"); w.word(Integer.toString(v.asInstanceOf[Int]))
    case ConstantKind.Long    => w.word("j"); w.word(java.lang.Long.toString(v.asInstanceOf[Long]))
    case ConstantKind.Float   => w.word("f"); w.word(java.lang.Float.toString(v.asInstanceOf[Float]))
    case ConstantKind.Double  => w.word("d"); w.word(java.lang.Double.toString(v.asInstanceOf[Double]))
    case ConstantKind.String  => w.word("s"); w.str(v.asInstanceOf[String])

  /** The type table of one class: every distinct type in order of first use while walking the records in writing
    * order, children before the types that contain them.
    */
  private final class TypeTable:
    private val index = new java.util.HashMap[Type, Integer]()
    private val order = Vector.newBuilder[Type]

    def entries: Vector[Type] = order.result()

    def apply(t: Type): Int =
      val i = index.get(t)
      if i == null then throw new IllegalStateException("type not collected: " + t)
      i.intValue

    def add(t: Type): Unit =
      if !index.containsKey(t) then
        t match
          case Type.Applied(c, args)  => add(c); args.foreach(add)
          case Type.Wildcard(lo, hi)  => add(lo); add(hi)
          case Type.Union(ms)         => ms.foreach(add)
          case Type.Intersection(ms)  => ms.foreach(add)
          case Type.Opaque(_, args)   => args.foreach(add)
          case Type.Member(p, _)      => add(p)
          case Type.Lambda(ps, body)  => add(body); ps.foreach(p => { add(p.lowerBound); add(p.upperBound) })
          case Type.ByName(u)         => add(u)
          case Type.Repeated(e)       => add(e)
          case Type.Annotated(u, as)  => add(u); as.foreach(data)
          case _                      => ()
        if !index.containsKey(t) then
          index.put(t, Integer.valueOf(index.size))
          order += t

    private def data(d: AnnotationData): Unit = d.values.foreach(value)

    private def value(v: AnnotationValue): Unit = v match
      case AnnotationValue.ClassRef(t) => add(t)
      case AnnotationValue.Arr(es)     => es.foreach(value)
      case AnnotationValue.Nested(d)   => data(d)
      case _                           => ()

    private def annotations(as: Seq[AnnotationSpec]): Unit = as.foreach(_.values.foreach(value))

    private def clauses(cs: Seq[ParameterClause]): Unit =
      cs.foreach(_.parameters.foreach { p => add(p.tpe); annotations(p.annotations) })

    def collectClass(spec: ClassSpec): Unit =
      spec.typeParameters.foreach { tp => add(tp.lowerBound); add(tp.upperBound) }
      spec.parents.foreach(add)
      spec.baseTypes.foreach(add)
      annotations(spec.annotations)
      spec.constructors.foreach { k => annotations(k.annotations); clauses(k.clauses) }
      spec.properties.foreach { p => add(p.tpe); annotations(p.annotations) }
      spec.methods.foreach { m =>
        add(m.returnType)
        m.typeParameters.foreach { tp => add(tp.lowerBound); add(tp.upperBound) }
        annotations(m.annotations)
        clauses(m.clauses)
      }
      // Copied annotations last, so that the table of a class without copies is the one of before (8.7).
      annotations(spec.copiedAnnotations)
      spec.properties.foreach(p => annotations(p.copiedAnnotations))
      spec.methods.foreach { m =>
        annotations(m.copiedAnnotations)
        m.clauses.foreach(_.parameters.foreach(p => annotations(p.copiedAnnotations)))
      }
      // Phase 2, after everything of before, so that a class without these has the table of before.
      spec.typeParameters.foreach(tp => annotations(tp.annotations))
      spec.methods.foreach(_.typeParameters.foreach(tp => annotations(tp.annotations)))
      annotations(spec.carriedMetaAnnotations)
      spec.constructors.foreach(_.clauses.foreach(_.parameters.foreach(_.defaultValue.foreach(value))))

  /** Builds the text. `base` is the class id that a leading `~` abbreviates in ''sym'' fields (empty: none). */
  private final class Writer(base: String):
    private val sb = new java.lang.StringBuilder(1024)

    /** The text with its end record. */
    def result: String =
      val h = checksum(sb, 0, sb.length)
      sb.append("z ")
      var shift = 28
      while shift >= 0 do
        sb.append(Hex.charAt((h >>> shift) & 15))
        shift -= 4
      sb.append('\n')
      sb.toString

    def header(h: String): Unit = sb.append(h).append('\n')

    def tag(t: Char): Unit = sb.append(t)

    def end(): Unit = sb.append('\n')

    /** A field known to need no escaping (keywords, numbers). */
    def word(s: String): Unit = sb.append(' ').append(s)

    def nat(n: Int): Unit =
      if n < 0 then throw new IllegalArgumentException("negative number where none is allowed: " + n)
      sb.append(' ').append(n)

    def idx(n: Int): Unit =
      if n == -1 then sb.append(" -")
      else nat(n)

    def str(s: String): Unit =
      sb.append(' ')
      if s.isEmpty then sb.append('%') else escape(s, 0)

    def sym(s: String): Unit =
      if base.nonEmpty && s.startsWith(base) then
        sb.append(" ~")
        if s.length > base.length then escape(s, base.length)
      else str(s)

    private def escape(s: String, from: Int): Unit =
      var i = from
      while i < s.length do
        val c = s.charAt(i)
        val plain = c >= '!' && c <= '~' && c != '%' && c != '"' && c != '\\' && !(c == '~' && i == 0)
        if plain then sb.append(c)
        else if c < 0x100 then sb.append('%').append(Hex.charAt(c >> 4)).append(Hex.charAt(c & 15))
        else
          sb.append("%u").append(Hex.charAt(c >> 12)).append(Hex.charAt((c >> 8) & 15)).append(Hex.charAt((c >> 4) & 15)).append(Hex.charAt(c & 15))
        i += 1

  private val Hex = "0123456789ABCDEF"

  /** `body` (header and records, each ending with `\n`) with its end record; for tests that build texts by hand. */
  private[internal] def seal(body: String): String =
    val h = checksum(body, 0, body.length)
    val sb = new java.lang.StringBuilder(body).append("z ")
    var shift = 28
    while shift >= 0 do
      sb.append(Hex.charAt((h >>> shift) & 15))
      shift -= 4
    sb.append('\n').toString

  /** The polynomial hash of `String.hashCode` over `text[from, until)`. Detects every single changed character. */
  private def checksum(text: CharSequence, from: Int, until: Int): Int =
    var h = 0
    var i = from
    while i < until do
      h = 31 * h + text.charAt(i)
      i += 1
    h

  private def checksum(chars: Array[Char], until: Int): Int =
    var h = 0
    var i = 0
    while i < until do
      h = 31 * h + chars(i)
      i += 1
    h

  // ===============================================================================================================
  // Reading

  /** Decodes the specification in `chunks`.
    *
    * @param types      creates (and, in the runtime, interns) every type
    * @param classCount length of the class-token array of the generated class; every ''c'' field must be below it.
    *                   Negative: not checked.
    * @param source     names the specification in error messages, for example the module and slot
    */
  def decodeClass(chunks: Array[String], types: TypeFactory, classCount: Int, source: String): ClassSpec =
    // `concat`, not `+`: a string `+` is an invokedynamic call site that a cold JVM links on first use (1.1.0, RR-V8).
    val r = new Reader(join(chunks), "class specification of ".concat(source))
    val format = r.header(ClassHeader, LambdaClassHeader)
    if r.peek != 'c' then r.fail("the first record must be the class record 'c'")
    r.record()
    val id = r.str()
    if id.isEmpty then r.fail("empty class id")
    r.base = id
    val fullName     = r.str()
    val binaryName   = r.str()
    val kind         = classKind(r, r.word())
    val runtimeClass = r.cls(classCount)
    r.end()

    val table = new TypeReader(r, types, format)
    while isTypeTag(r.peek) do table.read()

    val classTypeParametersBuilder = Vector.newBuilder[TypeParameterSpec]
    while r.peek == 'g' do classTypeParametersBuilder += typeParameter(r, table)
    var classTypeParameters = classTypeParametersBuilder.result()
    r.expect('p')
    val parents = Vector.newBuilder[Type]
    while r.more do parents += table.ref()
    r.end()
    r.expect('b')
    val bases = Vector.newBuilder[Type]
    while r.more do bases += table.ref()
    r.end()
    val classAnnotationsBuilder = Vector.newBuilder[AnnotationSpec]
    while r.peek == 'a' do classAnnotationsBuilder += annotation(r, table)
    var classAnnotations = classAnnotationsBuilder.result()
    // Phase 2: the meta-annotations the class carries for its module (`x k`), the Java statics flag (`x j`).
    val carried      = Vector.newBuilder[AnnotationSpec]
    var javaStatics  = false

    val constructors = mutable.ArrayBuffer.empty[ConstructorSpec]
    val properties   = mutable.ArrayBuffer.empty[PropertySpec]
    val methods      = mutable.ArrayBuffer.empty[MethodSpec]
    val classCopies  = Vector.newBuilder[AnnotationSpec]
    var section      = 0 // 0 constructors, 1 properties, 2 methods
    var last         = ' ' // the member record whose block was read last: ' ' none, 'k', 'v', 'm'
    var overridesSet = false
    var visibilitySet = false
    var defaultsSet   = false
    var updaterSet    = false
    var newArray      = false
    var classModifiersSet = false
    var classModifiers    = Modifiers.Empty
    val enumCases         = scala.collection.mutable.ArrayBuffer.empty[EnumCaseSpec]
    var sealedChildren: Vector[String] = Vector.empty
    // Phase 1b: per property, whether the text states its field (`x l`, bit 1) or its constructor parameter (`x p`, bit
    // 2); the others follow the derived rule, applied once every record is read. A byte array rather than a collection
    // such as `mutable.BitSet`, for the reason given at `derivedFieldAnnotations` (36 KB in the synthetic image).
    var stated = new Array[Byte](8)
    def state(i: Int): Int = if i < stated.length then stated(i) else 0
    def mark(i: Int, bit: Int): Unit =
      if i >= stated.length then stated = java.util.Arrays.copyOf(stated, math.max(i + 1, stated.length * 2))
      stated(i) = (stated(i) | bit).toByte
    var accessorLayout: Option[String] = None
    // Phase 6 (P8): `x K`, the occurrences that call a constructor other than the primary one; applied once every
    // record is read, null without the record.
    var calledPositions: mutable.ArrayBuffer[Int]     = null
    var calledConstructors: mutable.ArrayBuffer[String] = null
    while !r.atEnd do
      r.peek match
        case 'k' =>
          if section > 0 then r.fail("constructor after properties or methods")
          last = 'k'
          r.record()
          val kid     = r.sym()
          val index   = r.idx()
          val primary = r.word() match
            case "1" => true
            case "0" => false
            case w   => r.fail("primary flag must be 1 or 0, not '" + w + "'")
          val reason = notInvocable(r, index)
          r.end()
          val annotations = Vector.newBuilder[AnnotationSpec]
          while r.peek == 'a' do annotations += annotation(r, table).copy(site = AnnotationSite.Constructor)
          constructors += ConstructorSpec(kid, index, primary, clauses(r, table, classCount, AnnotationSite.ConstructorParameter), annotations.result(), reason)
          visibilitySet = false
          defaultsSet = false
        case 'v' =>
          if section > 1 then r.fail("property after methods")
          section = 1
          last = 'v'
          overridesSet = false
          visibilitySet = false
          updaterSet = false
          r.record()
          val pid    = r.sym()
          val name   = r.str()
          val pkind  = propertyKind(r, r.word())
          val tpe    = table.ref()
          val cls    = r.cls(classCount)
          val getter = r.nat()
          val setter = r.idx()
          r.end()
          val annotations = Vector.newBuilder[AnnotationSpec]
          while r.peek == 'a' do annotations += annotation(r, table)
          properties += PropertySpec(pid, name, pkind, tpe, cls, getter, setter, annotations.result())
        case 'm' =>
          section = 2
          last = 'm'
          overridesSet = false
          visibilitySet = false
          defaultsSet = false
          r.record()
          val mid    = r.sym()
          val name   = r.str()
          val index  = r.idx()
          val result = table.ref()
          val reason = notInvocable(r, index)
          r.end()
          val typeParameters = Vector.newBuilder[TypeParameterSpec]
          while r.peek == 'g' do typeParameters += typeParameter(r, table)
          val annotations = Vector.newBuilder[AnnotationSpec]
          while r.peek == 'a' do annotations += annotation(r, table).copy(site = AnnotationSite.Method)
          methods += MethodSpec(mid, name, index, typeParameters.result(), clauses(r, table, classCount, AnnotationSite.Parameter), result, annotations.result(), reason)
        case 'x' =>
          r.record()
          r.word() match
            case "c" =>
              if last != ' ' then r.fail("an annotation copied into the class after a member")
              classCopies += copiedAnnotation(r, table)
              r.end()
            // ---- Phase 2 (8.1, 8.4, 8.5, 7.4) ----
            case "s" =>
              if last != 'v' then r.fail("annotation sites without a preceding property")
              val i = properties.length - 1
              if (state(i) & 4) != 0 then r.fail("a second list of annotation sites for one property")
              mark(i, 4)
              val p     = properties(i)
              val sites = Vector.newBuilder[AnnotationSpec]
              var n     = 0
              while r.more do
                if n >= p.annotations.size then r.fail("more annotation sites than the property's " + p.annotations.size + " annotations")
                sites += p.annotations(n).copy(site = annotationSite(r, r.word()))
                n += 1
              if n != p.annotations.size then r.fail(n.toString + " annotation sites for the property's " + p.annotations.size + " annotations")
              properties(i) = p.copy(annotations = sites.result())
              r.end()
            case "t" =>
              val position = r.nat()
              val ts       = targetList(r)
              last match
                case ' ' => classAnnotations = withTargets(r, classAnnotations, position, ts)
                case 'k' =>
                  val k = constructors.last
                  constructors(constructors.length - 1) = k.copy(annotations = withTargets(r, k.annotations, position, ts))
                case 'v' =>
                  val p = properties.last
                  properties(properties.length - 1) = p.copy(annotations = withTargets(r, p.annotations, position, ts))
                case _ =>
                  val m = methods.last
                  methods(methods.length - 1) = m.copy(annotations = withTargets(r, m.annotations, position, ts))
              r.end()
            case "q" =>
              if last != 'k' && last != 'm' then r.fail("parameter annotation targets without a preceding constructor or method")
              val c        = r.nat()
              val i        = r.nat()
              val position = r.nat()
              val ts       = targetList(r)
              val cs       = if last == 'k' then constructors.last.clauses else methods.last.clauses
              if c >= cs.size || i >= cs(c).parameters.size then r.fail("no parameter " + i + " in clause " + c)
              val p       = cs(c).parameters(i)
              val updated = cs.updated(c, cs(c).copy(parameters = cs(c).parameters.updated(i, p.copy(annotations = withTargets(r, p.annotations, position, ts)))))
              if last == 'k' then constructors(constructors.length - 1) = constructors.last.copy(clauses = updated)
              else methods(methods.length - 1) = methods.last.copy(clauses = updated)
              r.end()
            case "g" =>
              if last != ' ' && last != 'm' then r.fail("a type parameter annotation without the class or a preceding method")
              val i = r.nat()
              val a = annotationFields(r, table).copy(site = AnnotationSite.TypeParameter)
              if last == ' ' then
                if i >= classTypeParameters.size then r.fail("no type parameter " + i + " of the class")
                classTypeParameters = classTypeParameters.updated(i, classTypeParameters(i).copy(annotations = classTypeParameters(i).annotations :+ a))
              else
                val m = methods.last
                if i >= m.typeParameters.size then r.fail("no type parameter " + i + " of " + m.id)
                val tp = m.typeParameters(i)
                methods(methods.length - 1) = m.copy(typeParameters = m.typeParameters.updated(i, tp.copy(annotations = tp.annotations :+ a)))
              r.end()
            case "w" =>
              if last != 'k' then r.fail("a default value without a preceding constructor")
              val position = r.nat()
              val v        = annotationValue(r, table)
              val k        = constructors.last
              var flat     = 0
              var found    = false
              // Loops, not `map` with closures (1.1.0, RR-V8): the runtime decodes this on a class's first read.
              val updated = Vector.newBuilder[ParameterClause]
              var c       = 0
              while c < k.clauses.length do
                val cl = k.clauses(c)
                val ps = Vector.newBuilder[ParameterSpec]
                var j  = 0
                while j < cl.parameters.length do
                  val p = cl.parameters(j)
                  if flat == position then
                    found = true
                    if !p.hasDefault then r.fail("a default value for parameter " + p.name + ", which has no default")
                    if p.defaultValue.isDefined then r.fail("a second default value for parameter " + p.name)
                    ps += p.copy(defaultValue = Some(v))
                  else ps += p
                  flat += 1
                  j += 1
                updated += cl.copy(parameters = ps.result())
                c += 1
              if !found then r.fail("default value for parameter " + position + " beyond the " + flat + " parameters")
              constructors(constructors.length - 1) = k.copy(clauses = updated.result())
              r.end()
            case "k" =>
              if last != ' ' then r.fail("a carried meta-annotation after a member")
              carried += copiedAnnotation(r, table)
              r.end()
            case "j" =>
              if last != ' ' then r.fail("the Java statics flag after a member")
              if javaStatics then r.fail("a second Java statics flag")
              if kind != ClassKind.Object then r.fail("the Java statics flag on a class of kind " + kind)
              javaStatics = true
              r.end()
            case "o" =>
              if last != 'v' && last != 'm' then r.fail("overridden members without a preceding property or method")
              if overridesSet then r.fail("a second list of overridden members for one member")
              overridesSet = true
              val refs = Vector.newBuilder[String]
              while r.more do refs += r.sym()
              val list = refs.result()
              if list.isEmpty then r.fail("empty list of overridden members")
              if last == 'v' then properties(properties.length - 1) = properties.last.copy(overrides = list)
              else methods(methods.length - 1) = methods.last.copy(overrides = list)
              r.end()
            case "d" =>
              if last != 'v' && last != 'm' then r.fail("a copied member annotation without a preceding property or method")
              val a = copiedAnnotation(r, table).copy(site = if last == 'v' then AnnotationSite.Getter else AnnotationSite.Method)
              if last == 'v' then
                val p = properties.last
                properties(properties.length - 1) = p.copy(copiedAnnotations = p.copiedAnnotations :+ a)
              else
                val m = methods.last
                methods(methods.length - 1) = m.copy(copiedAnnotations = m.copiedAnnotations :+ a)
              r.end()
            case "e" =>
              if last != 'm' then r.fail("a copied parameter annotation without a preceding method")
              val source = r.sym()
              val c      = r.nat()
              val i      = r.nat()
              val a      = annotationFields(r, table).copy(source = source, site = AnnotationSite.Parameter)
              val m      = methods.last
              if c >= m.clauses.size || i >= m.clauses(c).parameters.size then r.fail("no parameter " + i + " in clause " + c + " of " + m.id)
              val cl = m.clauses(c)
              val p  = cl.parameters(i)
              val updated = cl.copy(parameters = cl.parameters.updated(i, p.copy(copiedAnnotations = p.copiedAnnotations :+ a)))
              methods(methods.length - 1) = m.copy(clauses = m.clauses.updated(c, updated))
              r.end()
            case "v" =>
              if last == ' ' then r.fail("a visibility without a preceding member")
              if visibilitySet then r.fail("a second visibility for one member")
              visibilitySet = true
              val v = r.word() match
                case "private"   => Visibility.Private
                case "protected" => Visibility.Protected
                case w           => r.fail("visibility must be private or protected, not '" + w + "'")
              last match
                case 'k' => constructors(constructors.length - 1) = constructors.last.copy(visibility = v)
                case 'v' => properties(properties.length - 1) = properties.last.copy(visibility = v)
                case _   => methods(methods.length - 1) = methods.last.copy(visibility = v)
              r.end()
            case "a" =>
              if last != ' ' then r.fail("the accessor layout after a member")
              if accessorLayout.isDefined then r.fail("a second accessor layout")
              accessorLayout = Some(r.str())
              r.end()
            case "n" =>
              if last != ' ' then r.fail("an enum case after a member")
              val name  = r.str()
              val index = r.idx()
              val cls   = if r.more then Some(r.sym()) else None
              if index >= 0 && cls.isDefined then r.fail("an enum case with both a value index and a case class")
              if index < 0 && cls.isEmpty then r.fail("an enum case with neither a value index nor a case class")
              if index >= 0 then
                var values = 0
                var e      = 0
                while e < enumCases.length do
                  if enumCases(e).index >= 0 then values += 1
                  e += 1
                if index != values then r.fail("enum case index " + index + " out of order")
              enumCases += EnumCaseSpec(name, index, cls)
              r.end()
            case "y" =>
              if last != ' ' then r.fail("the array flag after a member")
              if newArray then r.fail("a second array flag")
              newArray = true
              r.end()
            case "f" =>
              if last != 'k' && last != 'm' then r.fail("defaults without a preceding constructor or method")
              if defaultsSet then r.fail("a second defaults record for one member")
              defaultsSet = true
              val defaultsIndex = r.idx()
              val positions     = mutable.ArrayBuffer.empty[Int]
              while r.more do
                val p = r.nat()
                if positions.nonEmpty && p <= positions.last then r.fail("default positions must ascend")
                positions += p
              if positions.isEmpty then r.fail("defaults record without a position")
              if last == 'k' then
                val k = constructors.last
                if defaultsIndex >= 0 && defaultsIndex != k.index then r.fail("defaults index " + defaultsIndex + " is not the constructor's index " + k.index)
                constructors(constructors.length - 1) = k.copy(clauses = withDefaults(r, k.clauses, positions), defaultsIndex = defaultsIndex)
              else
                val m = methods.last
                if defaultsIndex >= 0 && defaultsIndex != m.index then r.fail("defaults index " + defaultsIndex + " is not the method's index " + m.index)
                methods(methods.length - 1) = m.copy(clauses = withDefaults(r, m.clauses, positions), defaultsIndex = defaultsIndex)
              r.end()
            case "m" =>
              val set = mutable.LinkedHashSet.empty[String]
              while r.more do
                val word = r.word()
                if !set.add(word) then r.fail("modifier '" + word + "' twice")
              if set.isEmpty then r.fail("a modifiers record without a modifier")
              last match
                case ' ' =>
                  if classModifiersSet then r.fail("a second modifiers record for the class")
                  classModifiersSet = true
                  // A word this reader does not know is a modifier of a later release: ignored (review finding F2).
                  classModifiers = Modifiers.of(set("abstract"), set("final"), set("sealed"), set("case"), set("open"), set("value"))
                case 'm' =>
                  val m = methods.last
                  if m.modifiers != MethodModifiers.Empty then r.fail("a second modifiers record for one method")
                  methods(methods.length - 1) = m.copy(modifiers = MethodModifiers.of(set("abstract"), set("final"), set("override"), set("inline"), set("extension"), set("infix")))
                case _ => r.fail("modifiers after a constructor or property")
              r.end()
            case "i" =>
              val ancestor = r.sym()
              last match
                case 'v' =>
                  val p = properties.last
                  if p.inheritedFrom.isDefined then r.fail("a second ancestor for one property")
                  properties(properties.length - 1) = p.copy(inheritedFrom = Some(ancestor))
                case 'm' =>
                  val m = methods.last
                  if m.inheritedFrom.isDefined then r.fail("a second ancestor for one method")
                  methods(methods.length - 1) = m.copy(inheritedFrom = Some(ancestor))
                case _ => r.fail("an ancestor without a preceding property or method")
              r.end()
            case "r" =>
              if last != 'v' then r.fail("a reason for an unreadable property without a preceding property")
              val p = properties.last
              if p.notReadable.isDefined then r.fail("a second reason for one unreadable property")
              val reason = r.str()
              if reason.isEmpty then r.fail("empty reason for an unreadable property")
              properties(properties.length - 1) = p.copy(notReadable = Some(reason))
              r.end()
            case "N" =>
              last match
                case 'v' =>
                  val p = properties.last
                  if p.rejectsNull then r.fail("a second null rejection for one property")
                  if r.more then r.fail("positions in the null rejection of a property")
                  properties(properties.length - 1) = p.copy(rejectsNull = true)
                case 'k' | 'm' =>
                  val positions = mutable.ArrayBuffer.empty[Int]
                  while r.more do
                    val p = r.nat()
                    if positions.nonEmpty && p <= positions.last then r.fail("null rejection positions must ascend")
                    positions += p
                  if positions.isEmpty then r.fail("a null rejection record without a position")
                  if last == 'k' then
                    val k = constructors.last
                    if rejectsAnyNull(k.clauses) then r.fail("a second null rejection record for " + k.id)
                    constructors(constructors.length - 1) = k.copy(clauses = withNullRejected(r, k.clauses, positions))
                  else
                    val m = methods.last
                    if rejectsAnyNull(m.clauses) then r.fail("a second null rejection record for " + m.id)
                    methods(methods.length - 1) = m.copy(clauses = withNullRejected(r, m.clauses, positions))
                case _ => r.fail("a null rejection without a preceding constructor, property or method")
              r.end()
            case "u" =>
              if last != 'v' then r.fail("an update index without a preceding property")
              if updaterSet then r.fail("a second update index for one property")
              updaterSet = true
              val u = r.nat()
              val p = properties.last
              if u != p.getter then r.fail("update index " + u + " is not the property's position " + p.getter)
              properties(properties.length - 1) = p.copy(updater = u)
              r.end()
            case "h" =>
              if last != ' ' then r.fail("sealed children after a member")
              if sealedChildren.nonEmpty then r.fail("a second list of sealed children")
              val children = Vector.newBuilder[String]
              while r.more do children += r.sym()
              sealedChildren = children.result()
              if sealedChildren.isEmpty then r.fail("empty list of sealed children")
              r.end()
            case "l" =>
              if last != 'v' then r.fail("a field without a preceding property")
              val i = properties.length - 1
              if (state(i) & 1) != 0 then r.fail("a second field record for one property")
              mark(i, 1)
              val p = properties(i)
              if !storageKind(p.kind) then r.fail("a field record for a property of kind " + p.kind)
              val static = r.idx()
              if static == -1 then properties(i) = p.copy(field = None)
              else
                if static > 1 then r.fail("the static flag of a field must be 0 or 1, not " + static)
                val positions = Vector.newBuilder[Int]
                var previous  = -1
                while r.more do
                  val a = r.nat()
                  if a <= previous then r.fail("field annotation positions must ascend")
                  if a >= p.annotations.size then r.fail("field annotation position " + a + " beyond the property's " + p.annotations.size + " annotations")
                  positions += a
                  previous = a
                properties(i) = p.copy(field = Some(FieldSpec(static == 1, positions.result())))
              r.end()
            case "p" =>
              if last != 'v' then r.fail("a constructor parameter without a preceding property")
              val i = properties.length - 1
              if (state(i) & 2) != 0 then r.fail("a second constructor parameter for one property")
              mark(i, 2)
              val n       = r.idx()
              val primary = primaryNames(constructors)
              if n >= primary.length then r.fail("constructor parameter " + n + " beyond the " + primary.length + " parameters of the primary constructor")
              properties(i) = properties(i).copy(constructorParameter = n)
              r.end()
            case "K" =>
              if calledPositions ne null then r.fail("a second list of called constructors")
              calledPositions = mutable.ArrayBuffer.empty[Int]
              calledConstructors = mutable.ArrayBuffer.empty[String]
              while r.more do
                val n = r.nat()
                if calledPositions.nonEmpty && n <= calledPositions.last then r.fail("annotation positions of called constructors must ascend")
                calledPositions += n
                calledConstructors += r.sym()
              if calledPositions.isEmpty then r.fail("an empty list of called constructors")
              r.end()
            case _ => r.skip() // an extension this reader does not know
        case 0   => r.fail("unexpected end of text")
        case t   => r.fail("unexpected record '" + t + "' (expected a constructor 'k', property 'v' or method 'm')")
    // Phase 1b: fields and constructor parameters the text does not state follow the derived rule (see the format above).
    val primary = primaryNames(constructors)
    var i = 0
    while i < properties.length do
      val p        = properties(i)
      val hasField = if (state(i) & 1) != 0 then p.field.isDefined else storageKind(p.kind)
      val ctor     = if (state(i) & 2) != 0 then p.constructorParameter else derivedConstructorParameter(p, hasField, primary)
      val field    = if (state(i) & 1) != 0 || !hasField then p.field else Some(FieldSpec(false, derivedFieldAnnotations(p, ctor)))
      if (field ne p.field) || ctor != p.constructorParameter then properties(i) = p.copy(field = field, constructorParameter = ctor)
      // Phase 2: the sites of the property's annotations that no `x s` states, by the rule of `derivedPropertySite`.
      if (state(i) & 4) == 0 && p.annotations.nonEmpty then
        val q = properties(i)
        var n = 0
        val sited = Vector.newBuilder[AnnotationSpec]
        while n < q.annotations.size do
          sited += q.annotations(n).copy(site = derivedPropertySite(q, n))
          n += 1
        properties(i) = q.copy(annotations = sited.result())
      i += 1
    val decoded = ClassSpec(id, fullName, binaryName, kind, runtimeClass, classTypeParameters, parents.result(), bases.result(),
      classAnnotations, constructors.toVector, properties.toVector, methods.toVector, classCopies.result(), accessorLayout, newArray, classModifiers,
      enumCases.toVector, sealedChildren, carried.result(), javaStatics)
    if calledPositions eq null then decoded
    else
      // Read as a collection.Seq, as `marked` reads its positions: an ArrayBuffer[Int] read directly compiles to the
      // specialized ArrayBuffer.apply$mcII$sp, one more collection method on the runtime path (collectionUsageCheck, R7).
      val positions: collection.Seq[Int] = calledPositions
      var next = 0
      var count = 0
      val withCalls = mapAnnotationOccurrences(decoded) { (a, n) =>
        count = n + 1
        if next < positions.length && positions(next) == n then
          val c = calledConstructors(next)
          next += 1
          a.copy(constructor = c)
        else a
      }
      if next < positions.length then
        r.fail("called constructor for annotation " + positions(next) + " of " + count)
      withCalls

  /** The site named by a word of an `x s` record (phase 2). */
  private def annotationSite(r: Reader, w: String): AnnotationSite = w match
    case "Class"                => AnnotationSite.Class
    case "Constructor"          => AnnotationSite.Constructor
    case "ConstructorParameter" => AnnotationSite.ConstructorParameter
    case "Field"                => AnnotationSite.Field
    case "Getter"               => AnnotationSite.Getter
    case "Setter"               => AnnotationSite.Setter
    case "Method"               => AnnotationSite.Method
    case "Parameter"            => AnnotationSite.Parameter
    case "Type"                 => AnnotationSite.Type
    case "TypeParameter"        => AnnotationSite.TypeParameter
    case _                      => r.fail("unknown annotation site '" + w + "'")

  /** The `sym*` of an `x t` or `x q` record; at least one. */
  private def targetList(r: Reader): Vector[String] =
    val b = Vector.newBuilder[String]
    while r.more do b += r.sym()
    val ts = b.result()
    if ts.isEmpty then r.fail("annotation targets without a target")
    ts

  /** `as` with the targets of the annotation at `position` set; it must have none yet. */
  private def withTargets(r: Reader, as: Seq[AnnotationSpec], position: Int, ts: Vector[String]): Vector[AnnotationSpec] =
    if position >= as.size then r.fail("annotation targets for annotation " + position + " of " + as.size)
    if as(position).targets.nonEmpty then r.fail("a second list of targets for annotation " + position)
    as.toVector.updated(position, as(position).copy(targets = ts))

  /** `clauses` with `hasDefault` set on the parameters at the given flattened positions (ascending). */
  private def withDefaults(r: Reader, clauses: Seq[ParameterClause], positions: collection.Seq[Int]): Vector[ParameterClause] =
    marked(r, clauses, positions, "default", nullRejection = false)

  /** `clauses` with `rejectsNull` set on the parameters at the given flattened positions (ascending; `x N`, phase 6). */
  private def withNullRejected(r: Reader, clauses: Seq[ParameterClause], positions: collection.Seq[Int]): Vector[ParameterClause] =
    marked(r, clauses, positions, "null rejection", nullRejection = true)

  /** Loops and a flag rather than iterators and a function (1.1.0, RR-V8): the runtime runs this on a class's first read,
    * in a cold JVM, where each closure's call site is linked on first use.
    */
  private def marked(r: Reader, clauses: Seq[ParameterClause], positions: collection.Seq[Int], what: String, nullRejection: Boolean): Vector[ParameterClause] =
    var flat = 0
    var next = 0
    val out  = Vector.newBuilder[ParameterClause]
    var c    = 0
    while c < clauses.length do
      val cl = clauses(c)
      val ps = Vector.newBuilder[ParameterSpec]
      var j  = 0
      while j < cl.parameters.length do
        val p      = cl.parameters(j)
        val marked = next < positions.length && positions(next) == flat
        if marked then next += 1
        flat += 1
        ps += (if !marked then p else if nullRejection then p.copy(rejectsNull = true) else p.copy(hasDefault = true))
        j += 1
      out += cl.copy(parameters = ps.result())
      c += 1
    if next < positions.length then r.fail(what + " position " + positions(next) + " beyond the " + flat + " parameters")
    out.result()

  /** Whether a parameter of `clauses` rejects `null` already (`x N` read before). */
  private def rejectsAnyNull(clauses: Seq[ParameterClause]): Boolean =
    var c = 0
    while c < clauses.length do
      val ps = clauses(c).parameters
      var j  = 0
      while j < ps.length do
        if ps(j).rejectsNull then return true
        j += 1
      c += 1
    false

  /** The fields of a copied annotation after its sub-tag: `sym:source` and the annotation. */
  private def copiedAnnotation(r: Reader, table: TypeReader): AnnotationSpec =
    val source = r.sym()
    annotationFields(r, table).copy(source = source)

  /** Decodes the module index in `chunks`; the entries in slot order. */
  /** Decodes a module's type-information document ([[encodeTypes]]): the declarations in `SymbolId` order.
    *
    * @param types  creates (and, in the runtime, interns) every type
    * @param source names the document in error messages, for example the module id
    */
  def decodeTypes(chunks: Array[String], types: TypeFactory, source: String): Vector[TypeInfo] =
    val r = new Reader(join(chunks), "type information of " + source)
    r.header(TypesHeader)
    val table = new TypeReader(r, types, LambdaFormatVersion)
    while isTypeTag(r.peek) do table.read()
    def typeParameters(): Vector[TypeParameterInfo] =
      val b = Vector.newBuilder[TypeParameterInfo]
      while r.peek == 'g' do
        val tp = typeParameter(r, table)
        b += TypeParameterInfo(tp.name, tp.variance, tp.lowerBound, tp.upperBound)
      b.result()
    def refs(): Vector[Type] =
      val b = Vector.newBuilder[Type]
      while r.more do b += table.ref()
      r.end()
      b.result()
    val out  = Vector.newBuilder[TypeInfo]
    var last = ""
    def symbol(): SymbolId =
      val s = r.str()
      if s <= last then r.fail("declarations out of SymbolId order or twice: " + s)
      last = s
      SymbolId(s)
    while !r.atEnd do
      r.peek match
        case 'c' =>
          r.record()
          val s    = symbol()
          val kind = classKind(r, r.word())
          r.end()
          val tps = typeParameters()
          val parents =
            if r.peek == 'p' then
              r.record()
              refs()
            else Vector.empty
          r.expect('b')
          val bases = refs()
          var bits  = 0
          if r.peek == 'm' then
            r.record()
            while r.more do
              r.word() match
                case "abstract" => bits |= Modifiers.AbstractBit
                case "final"    => bits |= Modifiers.FinalBit
                case "sealed"   => bits |= Modifiers.SealedBit
                case "case"     => bits |= Modifiers.CaseBit
                case "open"     => bits |= Modifiers.OpenBit
                case "value"    => bits |= Modifiers.ValueClassBit
                case _          => () // a modifier of a later release (review finding F2)
            r.end()
          out += new TypeInfo.ClassInfo(s, kind, TypeInfoLevel.Skeleton, tps, parents, bases, Modifiers.fromBits(bits))
        case 'o' =>
          r.record()
          val s          = symbol()
          val upper      = table.ref()
          val underlying = table.ref()
          r.end()
          out += TypeInfo.OpaqueInfo(s, typeParameters(), upper, underlying)
        case 'a' =>
          r.record()
          val s     = symbol()
          val alias = table.ref()
          r.end()
          out += TypeInfo.AliasInfo(s, typeParameters(), alias)
        case 'v' =>
          r.record()
          val s       = symbol()
          val widened = table.ref()
          r.end()
          out += TypeInfo.ValueInfo(s, widened)
        case 'x' =>
          // An extension record of a later release, between declarations (review finding F2): skipped.
          r.record()
          r.skip()
        case t => r.fail("unknown record '" + t + "'")
    out.result()

  def decodeIndex(chunks: Array[String], source: String): Vector[IndexEntry] = decodeModuleIndex(chunks, source).entries

  /** Decodes the module index in `chunks`: the entries in slot order and the module's `@notInherited` annotation
    * classes (8.7).
    * @throws com.anjunar.scalaee.reflection.MetadataAbiException also if the index's `x r` record names a release later
    *         than this reader's ([[ReleaseInfo.Version]]): the module needs a newer runtime
    */
  def decodeModuleIndex(chunks: Array[String], source: String): ModuleIndex =
    decodeModuleIndex(chunks, source, ReleaseInfo.Version)

  /** [[decodeModuleIndex]] as a reader of release `reader` (tests). */
  private[reflection] def decodeModuleIndex(chunks: Array[String], source: String, reader: String): ModuleIndex =
    val r = new Reader(join(chunks), "module index of " + source)
    r.header(IndexHeader)
    val symbols = new mutable.ArrayBuffer[String](64)
    def symbol(): String =
      val n = r.nat()
      if n >= symbols.size then r.fail("symbol " + n + " is not defined (" + symbols.size + " symbols)")
      symbols(n)
    def symbolList(): Vector[String] =
      val b = Vector.newBuilder[String]
      while r.more do b += symbol()
      b.result()
    val entries      = mutable.ArrayBuffer.empty[IndexEntry]
    var notInherited = Vector.empty[String]
    val metas        = Vector.newBuilder[MetaAnnotationEntry]
    val shapes       = mutable.ArrayBuffer.empty[ProxyShapeSpec]
    val intercepted  = mutable.ArrayBuffer.empty[InterceptedSpec]
    // The record the next `x t` belongs to: 's' a shape, 'i' an intercepted class, ' ' none (or its list was read).
    var memberOwner  = ' '
    var seenEntry    = false
    var copiesSet    = false
    var adoptedSet   = false
    var membersIndexed = false
    var requires     = ""
    while !r.atEnd do
      r.peek match
        case 's' =>
          if seenEntry then r.fail("symbol after the first entry")
          r.record()
          symbols += r.str()
          r.end()
        case 'e' =>
          seenEntry = true
          copiesSet = false
          adoptedSet = false
          r.record()
          val kind       = classKind(r, r.word())
          val id         = symbol()
          val fullName   = r.str()
          val binaryName = r.str()
          val count      = r.nat()
          val annotations = new Array[String](count)
          var i = 0
          while i < count do
            if !r.more then r.fail("expected " + count + " annotation symbols, found " + i)
            annotations(i) = symbol()
            i += 1
          val bases = new mutable.ArrayBuffer[String](8)
          while r.more do bases += symbol()
          r.end()
          val baseArray = new Array[String](bases.size)
          var j = 0
          while j < baseArray.length do
            baseArray(j) = bases(j)
            j += 1
          entries += IndexEntry(id, fullName, binaryName, kind, ArraySeq.unsafeWrapArray(annotations), ArraySeq.unsafeWrapArray(baseArray))
        case 'x' =>
          r.record()
          r.word() match
            // ---- 1.0 (review finding F2): the release whose reader the module needs ----
            case "r" =>
              if requires.nonEmpty then r.fail("a second required release")
              val release = r.str()
              val needed  = majorMinor(release).getOrElse(r.fail("a required release is major.minor: '" + release + "'"))
              val own     = majorMinor(reader).getOrElse((0, 0))
              if needed._1 > own._1 || (needed._1 == own._1 && needed._2 > own._2) then
                throw new MetadataAbiException(
                  "The module index of " + source + " needs Scala EE Reflection " + release + " or later; this runtime is " + reader +
                    ". Use scala-ee-reflection-api and -runtime of release " + release + " or later (one release, docs/guide/compatibility.md)."
                )
              requires = release
              r.end()
            case "n" =>
              if seenEntry then r.fail("the not-inherited annotation classes after the first entry")
              if notInherited.nonEmpty then r.fail("a second list of not-inherited annotation classes")
              notInherited = symbolList()
              r.end()
            case "c" =>
              if !seenEntry then r.fail("copied annotation classes without a preceding entry")
              if copiesSet then r.fail("a second list of copied annotation classes for one entry")
              copiesSet = true
              entries(entries.length - 1) = entries.last.copy(copiedAnnotations = symbolList())
              r.end()
            case "w" => // phase 6a (RR-24): the entries record their member annotation classes
              if seenEntry then r.fail("the member-annotation flag after the first entry")
              membersIndexed = true
              r.end()
            case "M" => // phase 6a (RR-24): the annotation classes on the entry's members
              if !seenEntry then r.fail("member annotation classes without a preceding entry")
              if !membersIndexed then r.fail("member annotation classes in an index without the x w record")
              if entries.last.memberAnnotations.nonEmpty then r.fail("a second list of member annotation classes for one entry")
              val list = symbolList()
              if list.isEmpty then r.fail("an empty list of member annotation classes")
              entries(entries.length - 1) = entries.last.copy(memberAnnotations = list)
              r.end()
            case "a" =>
              if !seenEntry then r.fail("an adopted class without a preceding entry")
              if adoptedSet then r.fail("a second adoption record for one entry")
              adoptedSet = true
              val fingerprint = r.str()
              if fingerprint.isEmpty then r.fail("an adoption record without a fingerprint")
              entries(entries.length - 1) = entries.last.copy(adopted = true, fingerprint = fingerprint)
              r.end()
            case "m" =>
              if seenEntry then r.fail("meta-annotations after the first entry")
              val tpe     = symbol()
              val carrier = r.nat()
              metas += MetaAnnotationEntry(tpe, carrier, symbolList())
              r.end()
            // ---- Phase 5 (11.4) ----
            case "s" =>
              if seenEntry then r.fail("a proxy shape after the first entry")
              if intercepted.nonEmpty then r.fail("a proxy shape after an intercepted class")
              val interfaces = symbolList()
              if interfaces.isEmpty then r.fail("a proxy shape without interfaces")
              if interfaces.distinct.size != interfaces.size then r.fail("a proxy shape names an interface twice")
              shapes += ProxyShapeSpec(interfaces)
              memberOwner = 's'
              r.end()
            case "i" =>
              if seenEntry then r.fail("an intercepted class after the first entry")
              val cls = symbol()
              if intercepted.exists(_.cls == cls) then r.fail("a second intercepted subclass of " + cls)
              intercepted += InterceptedSpec(cls)
              memberOwner = 'i'
              r.end()
            case "t" =>
              if seenEntry then r.fail("proxy members after the first entry")
              if memberOwner == ' ' then
                r.fail(if shapes.isEmpty && intercepted.isEmpty then "proxy members without a preceding shape" else "a second member list for one proxy shape or intercepted class")
              val owner = memberOwner
              memberOwner = ' '
              val members = Vector.newBuilder[ProxyMemberSpec]
              while r.more do
                val owner = symbol()
                if !r.more then r.fail("a proxy member without kind")
                val kind = r.nat()
                if kind > ProxyMemberSpec.Set then r.fail("a proxy member of kind " + kind)
                if !r.more then r.fail("a proxy member without id")
                val member = r.str()
                if member.isEmpty then r.fail("a proxy member without id")
                members += ProxyMemberSpec(owner, kind, member)
              val list = members.result()
              if list.isEmpty then r.fail("an empty member list")
              if owner == 's' then shapes(shapes.length - 1) = shapes.last.copy(members = list)
              else intercepted(intercepted.length - 1) = intercepted.last.copy(members = list)
              r.end()
            case "I" => // phase 6a (RR-28): the constructor an intercepted subclass calls
              if seenEntry then r.fail("an intercepted subclass's constructor after the first entry")
              if intercepted.isEmpty then r.fail("a constructor without a preceding intercepted class")
              if intercepted.last.constructor.isDefined then r.fail("a second constructor for one intercepted subclass")
              val k = r.str()
              if k.isEmpty then r.fail("an empty constructor id")
              intercepted(intercepted.length - 1) = intercepted.last.copy(constructor = Some(k))
              r.end()
            case "p" =>
              if !seenEntry then r.fail("a proxyable flag without a preceding entry")
              val e = entries.last
              if e.proxyable || e.notProxyable.isDefined then r.fail("a second proxyability record for one entry")
              entries(entries.length - 1) = e.copy(proxyable = true)
              r.end()
            case w @ ("q" | "Q") => // Q (phase 6a): the reason a symbol
              if !seenEntry then r.fail("a reason against proxying without a preceding entry")
              val e = entries.last
              if e.proxyable || e.notProxyable.isDefined then r.fail("a second proxyability record for one entry")
              val reason = if w == "q" then r.str() else symbol()
              if reason.isEmpty then r.fail("an empty reason against proxying")
              entries(entries.length - 1) = e.copy(notProxyable = Some(reason))
              r.end()
            // ---- Generated proxies, milestone 3 ----
            case w @ ("u" | "U") =>
              if !seenEntry then r.fail("a reason against a delegating class proxy without a preceding entry")
              val e = entries.last
              if e.notDelegable.isDefined then r.fail("a second reason against a delegating class proxy for one entry")
              val reason = if w == "u" then r.str() else symbol()
              if reason.isEmpty then r.fail("an empty reason against a delegating class proxy")
              entries(entries.length - 1) = e.copy(notDelegable = Some(reason))
              r.end()
            case w @ ("v" | "V") =>
              if !seenEntry then r.fail("a reason against an intercepted subclass without a preceding entry")
              val e = entries.last
              if e.notInterceptable.isDefined then r.fail("a second reason against an intercepted subclass for one entry")
              val reason = if w == "v" then r.str() else symbol()
              if reason.isEmpty then r.fail("an empty reason against an intercepted subclass")
              entries(entries.length - 1) = e.copy(notInterceptable = Some(reason))
              r.end()
            case _ => r.skip() // an extension this reader does not know
        case t   => r.fail("unexpected record '" + t + "' (expected a symbol 's' or an entry 'e')")
    val metaList = metas.result()
    metaList.foreach(m => if m.carrier >= entries.size then r.fail("meta-annotations of " + m.annotationType + " carried by slot " + m.carrier + " of " + entries.size))
    ModuleIndex(entries.toVector, notInherited, metaList, shapes.toVector, intercepted.toVector, membersIndexed, requires)

  private def join(chunks: Array[String]): String =
    if chunks == null then throw new MetadataAbiException("encoded text is missing (null)")
    if chunks.length == 1 then chunks(0)
    else
      val sb = new java.lang.StringBuilder
      var i  = 0
      while i < chunks.length do
        if chunks(i) == null then throw new MetadataAbiException("chunk " + i + " of the encoded text is null")
        sb.append(chunks(i))
        i += 1
      sb.toString

  private def isTypeTag(c: Char): Boolean = c match
    case 'C' | 'A' | 'P' | 'W' | 'U' | 'I' | 'S' | 'K' | 'O' | 'M' | 'L' | 'D' | 'B' | 'R' | 'N' | 'X' => true
    case _                                                                                             => false

  private def typeParameter(r: Reader, table: TypeReader): TypeParameterSpec =
    r.expect('g')
    val name     = r.str()
    val v        = varianceOf(r, r.word())
    val lower    = table.ref()
    val upper    = table.ref()
    r.end()
    TypeParameterSpec(name, v, lower, upper)

  private def clauses(r: Reader, table: TypeReader, classCount: Int, site: AnnotationSite): Vector[ParameterClause] =
    val out = Vector.newBuilder[ParameterClause]
    while r.peek == 'l' do
      r.record()
      val kind = r.word() match
        case "p" => ClauseKind.Plain
        case "u" => ClauseKind.Using
        case "i" => ClauseKind.Implicit
        case w   => r.fail("clause kind must be p, u or i, not '" + w + "'")
      r.end()
      val parameters = Vector.newBuilder[ParameterSpec]
      while r.peek == 'q' do
        r.record()
        val name = r.str()
        val tpe  = table.ref()
        val cls  = r.cls(classCount)
        r.end()
        val annotations = Vector.newBuilder[AnnotationSpec]
        while r.peek == 'a' do annotations += annotation(r, table).copy(site = site)
        parameters += ParameterSpec(name, tpe, cls, annotations.result())
      out += ParameterClause(kind, parameters.result())
    if r.peek == 'q' || r.peek == 'a' then r.fail("parameter or annotation outside a clause")
    out.result()

  private def annotation(r: Reader, table: TypeReader): AnnotationSpec =
    r.expect('a')
    val a = annotationFields(r, table)
    r.end()
    a

  /** `sym:type idx:instance (str:name value)*` to the end of the record (the line end is not consumed). */
  private def annotationFields(r: Reader, table: TypeReader): AnnotationSpec =
    val tpe      = r.sym()
    val instance = r.idx()
    val names    = Vector.newBuilder[String]
    val values   = Vector.newBuilder[AnnotationValue]
    while r.more do
      names += r.str()
      if !r.more then r.fail("annotation argument without value")
      values += annotationValue(r, table)
    AnnotationSpec(tpe, names.result(), values.result(), instance)

  private def annotationValue(r: Reader, table: TypeReader): AnnotationValue =
    r.word() match
      case "s" => AnnotationValue.Str(r.str())
      case "z" => AnnotationValue.Bool(bool(r))
      case "b" => AnnotationValue.Integral(r.long(), IntegralWidth.Byte)
      case "h" => AnnotationValue.Integral(r.long(), IntegralWidth.Short)
      case "c" => AnnotationValue.Integral(r.long(), IntegralWidth.Char)
      case "i" => AnnotationValue.Integral(r.long(), IntegralWidth.Int)
      case "j" => AnnotationValue.Integral(r.long(), IntegralWidth.Long)
      case "f" => AnnotationValue.Floating(r.double(), true)
      case "d" => AnnotationValue.Floating(r.double(), false)
      case "y" => AnnotationValue.ClassRef(table.ref())
      case "e" => AnnotationValue.EnumCase(SymbolId(r.sym()), r.str())
      case "r" =>
        val n  = r.nat()
        val es = Vector.newBuilder[AnnotationValue]
        var i  = 0
        while i < n do
          es += annotationValue(r, table)
          i += 1
        AnnotationValue.Arr(es.result())
      case "n" => AnnotationValue.Nested(annotationData(r, table))
      case "u" => AnnotationValue.Unevaluated(r.str())
      case w   => r.fail("unknown annotation value tag '" + w + "'")

  private def annotationData(r: Reader, table: TypeReader): AnnotationData =
    val tpe    = r.sym()
    val n      = r.nat()
    val names  = Vector.newBuilder[String]
    val values = Vector.newBuilder[AnnotationValue]
    var i      = 0
    while i < n do
      names += r.str()
      values += annotationValue(r, table)
      i += 1
    AnnotationData(SymbolId(tpe), names.result(), values.result())

  /** The reason field after the index of a constructor or method: required for index `-`, absent otherwise. */
  private def notInvocable(r: Reader, index: Int): Option[String] =
    if index >= 0 then None
    else if !r.more then r.fail("a member that is not invocable needs the reason")
    else
      val reason = r.str()
      if reason.isEmpty then r.fail("empty reason") else Some(reason)

  private def bool(r: Reader): Boolean = r.word() match
    case "1" => true
    case "0" => false
    case w   => r.fail("boolean must be 1 or 0, not '" + w + "'")

  private def classKind(r: Reader, w: String): ClassKind = w match
    case "Class"          => ClassKind.Class
    case "Trait"          => ClassKind.Trait
    case "Object"         => ClassKind.Object
    case "Enum"           => ClassKind.Enum
    case "EnumCase"       => ClassKind.EnumCase
    case "JavaClass"      => ClassKind.JavaClass
    case "JavaInterface"  => ClassKind.JavaInterface
    case "JavaEnum"       => ClassKind.JavaEnum
    case "JavaRecord"     => ClassKind.JavaRecord
    // `JavaAnnotation` was a kind no generator ever wrote (ADR-022); removed at the 1.0 freeze (Q-36), so it is an
    // unknown kind like any other word.
    case _                => r.fail("unknown class kind '" + w + "'")

  private def propertyKind(r: Reader, w: String): PropertyKind = w match
    case "Val"                 => PropertyKind.Val
    case "Var"                 => PropertyKind.Var
    case "LazyVal"             => PropertyKind.LazyVal
    case "Def"                 => PropertyKind.Def
    case "JavaBean"            => PropertyKind.JavaBean
    case "JavaRecordComponent" => PropertyKind.JavaRecordComponent
    case "JavaField"           => PropertyKind.JavaField
    case _                     => r.fail("unknown property kind '" + w + "'")

  private def varianceOf(r: Reader, w: String): Variance = w match
    case "=" => Variance.Invariant
    case "+" => Variance.Covariant
    case "-" => Variance.Contravariant
    case _   => r.fail("variance must be =, + or -, not '" + w + "'")

  /** The type table being read: entry `n` is the `n`-th type record; a reference must name an earlier entry. */
  private final class TypeReader(r: Reader, types: TypeFactory, format: Int = FormatVersion):
    private var table = new Array[Type](32)
    private var size  = 0

    def ref(): Type =
      val n = r.nat()
      if n >= size then r.fail("type " + n + " is not defined before its use (" + size + " types so far)")
      table(n)

    private def refs(): Array[Type] =
      var buffer = new Array[Type](4)
      var n      = 0
      while r.more do
        if n == buffer.length then buffer = grow(buffer)
        buffer(n) = ref()
        n += 1
      val out = new Array[Type](n)
      System.arraycopy(buffer, 0, out, 0, n)
      out

    private def grow(a: Array[Type]): Array[Type] =
      val b = new Array[Type](a.length * 2)
      System.arraycopy(a, 0, b, 0, a.length)
      b

    def read(): Unit =
      val tag = r.peek
      r.record()
      val t: Type = tag match
        case 'C' => types.cls(r.sym())
        case 'A' =>
          val constructor = ref()
          val arguments   = refs()
          if arguments.length == 0 then r.fail("applied type without arguments")
          types.applied(constructor, arguments*)
        case 'P' => types.param(r.sym(), r.nat())
        case 'W' =>
          val lower = ref()
          types.wildcard(lower, ref())
        case 'U' => types.union(refs()*)
        case 'I' => types.intersection(refs()*)
        case 'S' => types.singleton(r.sym())
        case 'K' => constant()
        case 'O' =>
          val id = r.sym()
          types.opaque(id, refs()*)
        case 'M' =>
          val prefix = ref()
          types.member(prefix, r.str())
        case 'L' =>
          val body = ref()
          val n    = r.nat()
          val ps   = Vector.newBuilder[TypeParameterInfo]
          var i    = 0
          while i < n do
            val name  = r.str()
            val v     = varianceOf(r, r.word())
            val lower = ref()
            ps += TypeParameterInfo(name, v, lower, ref())
            i += 1
          types.lambda(ps.result(), body)
        case 'D' =>
          if format < LambdaFormatVersion then r.fail("type record 'D' (a type lambda's parameter) needs format " + LambdaFormatVersion)
          val level = r.nat()
          types.bound(level, r.nat())
        case 'B' => types.byName(ref())
        case 'R' => types.repeated(ref())
        case 'N' =>
          val underlying = ref()
          val n          = r.nat()
          val as         = Vector.newBuilder[AnnotationData]
          var i          = 0
          while i < n do
            as += annotationData(r, this)
            i += 1
          types.annotated(underlying, as.result())
        case _ => types.unsupported(r.str()) // 'X'
      r.end()
      if size == table.length then table = grow(table)
      table(size) = t
      size += 1

    /** A constant type: the tag is its kind. */
    private def constant(): Type =
      r.word() match
        case "z" => types.constant(bool(r), ConstantKind.Boolean)
        case "b" => types.constant(r.long(java.lang.Byte.MIN_VALUE, java.lang.Byte.MAX_VALUE).toByte, ConstantKind.Byte)
        case "h" => types.constant(r.long(java.lang.Short.MIN_VALUE, java.lang.Short.MAX_VALUE).toShort, ConstantKind.Short)
        case "c" => types.constant(r.long(0, Char.MaxValue.toLong).toChar, ConstantKind.Char)
        case "i" => types.constant(r.long(Int.MinValue, Int.MaxValue).toInt, ConstantKind.Int)
        case "j" => types.constant(r.long(), ConstantKind.Long)
        case "f" => types.constant(r.float(), ConstantKind.Float)
        case "d" => types.constant(r.double(), ConstantKind.Double)
        case "s" => types.constant(r.str(), ConstantKind.String)
        case w   => r.fail("unknown constant tag '" + w + "'")

  /** A strict cursor over the text. Every method that reads a field first consumes the separating space. */
  private final class Reader(text: String, what: String):
    private var pos       = 0

    /** The text as an array: the cold path of registry assembly runs interpreted, and an array access is one bytecode. */
    private val chars: Array[Char] = text.toCharArray

    /** End of the records: the start of the end record once [[header]] has verified it, the whole text before. */
    private var limit     = text.length
    private var lineStart = 0
    private var line      = 1

    /** The class id a leading `~` abbreviates; set after the class record has been read. */
    var base: String = ""

    def fail(message: String): Nothing =
      val end     = { val e = text.indexOf('\n', lineStart); if e < 0 then text.length else e }
      val excerpt = text.substring(lineStart, math.min(end, lineStart + 200))
      throw new MetadataAbiException("Malformed " + what + " (format " + FormatVersion + "), line " + line + ": " + message + ": '" + excerpt + "'")

    def atEnd: Boolean = pos >= limit

    /** Checks the header, which must be `expected` or `alternative`, and the end record; the format version read. */
    def header(expected: String, alternative: String = ""): Int =
      def matches(h: String) = h.nonEmpty && text.startsWith(h) && limit > h.length && chars(h.length) == '\n'
      val found = if matches(expected) then expected else if matches(alternative) then alternative else ""
      if found.isEmpty then
        val first = { val e = text.indexOf('\n'); if e < 0 then text else text.substring(0, e) }
        val reads = if alternative.isEmpty then "'" + expected + "'" else "'" + expected + "' and '" + alternative + "'"
        if first.startsWith("anjunar-") then
          throw new MetadataAbiException("Unsupported " + what + ": header '" + first.take(80) + "', this runtime reads " + reads)
        fail("missing header '" + expected + "'")
      // The end record: everything before it must hash to the value it carries. Checked before any record is read,
      // so that a truncated, reordered, partially lost or altered text never yields a model.
      def broken(message: String): Nothing =
        throw new MetadataAbiException("Malformed " + what + " (format " + FormatVersion + "): " + message)
      if chars(text.length - 1) != '\n' then broken("the text does not end with a line end (truncated?)")
      val last = text.lastIndexOf('\n', text.length - 2) + 1
      if text.length - last != 11 || chars(last) != 'z' || chars(last + 1) != ' ' then
        broken("the end record 'z' is missing (the text is truncated or chunks are missing)")
      var stored = 0
      var i      = last + 2
      while i < last + 10 do
        val c = chars(i)
        val d =
          if c >= '0' && c <= '9' then c - '0'
          else if c >= 'A' && c <= 'F' then c - 'A' + 10
          else broken("the end record carries no checksum")
        stored = (stored << 4) | d
        i += 1
      if checksum(chars, last) != stored then
        broken("checksum mismatch: the text was changed, or chunks were lost, duplicated or reordered")
      limit = last
      pos = found.length + 1
      lineStart = pos
      line = 2
      found.substring(found.lastIndexOf(' ') + 1).toInt

    /** The tag of the next record without consuming it; `0` at the end of the text. */
    def peek: Char =
      if pos >= limit then 0
      else
        val c = chars(pos)
        if pos + 1 < limit && chars(pos + 1) != ' ' && chars(pos + 1) != '\n' then fail("a tag is one character")
        c

    /** Consumes the tag of the next record. */
    def record(): Unit =
      if pos >= limit then fail("unexpected end of text")
      if pos + 1 >= limit then fail("record without end of line")
      pos += 1

    def expect(tag: Char): Unit =
      if peek != tag then fail("expected record '" + tag + "'")
      record()

    def more: Boolean = pos < limit && chars(pos) == ' '

    def end(): Unit =
      if pos >= limit then fail("missing end of line after the last record")
      if chars(pos) != '\n' then fail("unexpected field at column " + (pos - lineStart + 1))
      pos += 1
      lineStart = pos
      line += 1

    def skip(): Unit =
      val e = text.indexOf('\n', pos)
      if e < 0 then fail("missing end of line after the last record")
      pos = e + 1
      lineStart = pos
      line += 1

    /** Start and end of the next field; consumes it. */
    private def field(): Int =
      if pos >= limit || chars(pos) != ' ' then fail("missing field at column " + (pos - lineStart + 1))
      pos += 1
      val start = pos
      fieldEscapes = false
      // One pass over the field checks every character, so that unescape need not scan it again.
      while pos < limit && chars(pos) != ' ' && chars(pos) != '\n' do
        val c = chars(pos)
        if c < '!' || c > '~' then fail("character 0x" + Integer.toHexString(c) + " outside printable ASCII")
        if c == '%' then fieldEscapes = true
        else if c == '"' || c == '\\' then fail("character '" + c + "' must be escaped")
        pos += 1
      if pos == start then fail("empty field at column " + (start - lineStart + 1))
      start

    /** Whether the field read last contains an escape (`%`); set by [[field]]. */
    private var fieldEscapes = false

    def word(): String =
      val start = field()
      text.substring(start, pos)

    def str(): String =
      val start = field()
      unescape(start, pos, tildeAtStart = false)

    def sym(): String =
      val start = field()
      if chars(start) == '~' then
        if base.isEmpty then fail("relative symbol '~' outside a class specification")
        if start + 1 == pos then base else base.concat(unescape(start + 1, pos, tildeAtStart = true))
      else unescape(start, pos, tildeAtStart = false)

    def nat(): Int =
      val start = field()
      var n     = 0L
      var i     = start
      while i < pos do
        val c = chars(i)
        if c < '0' || c > '9' then fail("'" + text.substring(start, pos) + "' is not a number")
        n = n * 10 + (c - '0')
        if n > Int.MaxValue then fail("number out of range: " + text.substring(start, pos))
        i += 1
      n.toInt

    def idx(): Int =
      if pos + 2 <= limit && chars(pos) == ' ' && chars(pos + 1) == '-' &&
        (pos + 2 == limit || chars(pos + 2) == ' ' || chars(pos + 2) == '\n')
      then
        pos += 2
        -1
      else nat()

    def cls(classCount: Int): Int =
      val n = nat()
      if classCount >= 0 && n >= classCount then fail("class token " + n + " is outside the class-token array of length " + classCount)
      n

    def long(): Long =
      val s = word()
      try java.lang.Long.parseLong(s)
      catch case _: NumberFormatException => fail("'" + s + "' is not an integral number")

    def long(min: Long, max: Long): Long =
      val n = long()
      if n < min || n > max then fail("" + n + " is out of range")
      n

    def double(): Double =
      val s = word()
      if !numeric(s) then fail("'" + s + "' is not a floating-point number")
      try java.lang.Double.parseDouble(s)
      catch case _: NumberFormatException => fail("'" + s + "' is not a floating-point number")

    def float(): Float =
      val s = word()
      if !numeric(s) then fail("'" + s + "' is not a floating-point number")
      try java.lang.Float.parseFloat(s)
      catch case _: NumberFormatException => fail("'" + s + "' is not a floating-point number")

    /** What `Double.toString` and `Float.toString` produce; rejects the suffixes and hex forms `parseDouble` accepts. */
    private def numeric(s: String): Boolean =
      s == "NaN" || s == "Infinity" || s == "-Infinity" || {
        var ok = s.nonEmpty
        var i  = 0
        while ok && i < s.length do
          val c = s.charAt(i)
          ok = (c >= '0' && c <= '9') || c == '.' || c == '-' || c == 'E'
          i += 1
        ok
      }

    /** Decodes the escapes of the field `[start, end)`. A leading unescaped `~` is an error unless `tildeAtStart` (the
      * rest of a relative symbol, where the marker has already been consumed).
      */
    private def unescape(start: Int, end: Int, tildeAtStart: Boolean): String =
      if end - start == 1 && chars(start) == '%' then ""
      else
        if !tildeAtStart && chars(start) == '~' then fail("unescaped '~' at the start of a field")
        // `field` has checked the characters and noted whether there is an escape.
        if !fieldEscapes then new String(chars, start, end - start)
        else
          val sb = new java.lang.StringBuilder(end - start)
          var i  = start
          while i < end do
            val c = chars(i)
            if c == '%' then
              if i + 1 < end && chars(i + 1) == 'u' then
                if i + 6 > end then fail("incomplete escape")
                sb.append(hex(i + 2, 4).toChar)
                i += 6
              else
                if i + 3 > end then fail("incomplete escape")
                sb.append(hex(i + 1, 2).toChar)
                i += 3
            else
              sb.append(c)
              i += 1
          sb.toString

    private def hex(from: Int, digits: Int): Int =
      var v = 0
      var i = 0
      while i < digits do
        val c = chars(from + i)
        val d =
          if c >= '0' && c <= '9' then c - '0'
          else if c >= 'A' && c <= 'F' then c - 'A' + 10
          else if c >= 'a' && c <= 'f' then c - 'a' + 10
          else fail("invalid escape '%" + text.substring(from, from + digits) + "'")
        v = v * 16 + d
        i += 1
      v
