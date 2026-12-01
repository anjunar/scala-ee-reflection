import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.reflect.AccessFlag;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Build-time oracle of the AP0-R pre-study: checks every JVM reference the TASTy generator derived against the
 * compiled class files, with the JDK Class-File API (JEP 484). Written in Java because calling the API from
 * Scala 3.9.0 crashed the compiler (docs/ap0/runtime-half.md 5.6).
 *
 * <p>Input, one reference per line, tab separated:
 * {@code id owner kind name descriptor strategy extra}. {@code owner} is an internal name, {@code kind} one of
 * {@code virtual interface static ctor field staticfield module}, {@code descriptor} a full method descriptor or a
 * field descriptor. {@code strategy} says which alternatives may be tried when the exact reference does not exist:
 * {@code exact}, {@code expanded} (a name-expanded private member, {@code ...$$name}), {@code outer} (an inner-class
 * constructor with or without the outer parameter given in {@code extra}), {@code optional} (a field that the back
 * end may not emit), {@code absent} (the generator expects the member not to exist, e.g. inline methods).
 *
 * <p>Output, one verdict per reference: {@code id status name descriptor access flags note}, status one of
 * {@code VERIFIED VERIFIED_ALT ABSENT_EXPECTED ABSENT MISMATCH}. A second file lists every method and field of the
 * class files that no verified reference matched, with the compiler mechanism that explains it, or
 * {@code UNCLASSIFIED}.
 *
 * <p>Usage: {@code java Verify.java <classes-dir> <refs.tsv> <verdicts.tsv> <extras.tsv> [owner-prefix ...]}
 */
public final class Verify {

  record Ref(String id, String owner, String kind, String name, String desc, String strategy, String extra) {}

  private final Path classes;
  private final Map<String, ClassModel> cache = new HashMap<>();
  /** owner + "." + name + desc of every class-file member that a reference resolved to */
  private final Set<String> matched = new HashSet<>();

  Verify(Path classes) { this.classes = classes; }

  ClassModel model(String owner) {
    return cache.computeIfAbsent(owner, o -> {
      Path p = classes.resolve(o + ".class");
      if (!Files.exists(p)) return null;
      try { return ClassFile.of().parse(Files.readAllBytes(p)); }
      catch (IOException e) { throw new RuntimeException(e); }
    });
  }

  static String params(String desc) { return desc.substring(0, desc.indexOf(')') + 1); }

  static String access(java.lang.classfile.AccessFlags f) {
    if (f.has(AccessFlag.PUBLIC)) return "public";
    if (f.has(AccessFlag.PRIVATE)) return "private";
    if (f.has(AccessFlag.PROTECTED)) return "protected";
    return "package";
  }

  static String flags(java.lang.classfile.AccessFlags f) {
    List<String> out = new ArrayList<>();
    for (AccessFlag a : f.flags()) {
      if (a == AccessFlag.PUBLIC || a == AccessFlag.PRIVATE || a == AccessFlag.PROTECTED) continue;
      out.add(a.name().toLowerCase());
    }
    return out.isEmpty() ? "-" : String.join(",", out);
  }

  MethodModel findMethod(ClassModel cm, String name, String desc) {
    for (MethodModel m : cm.methods())
      if (m.methodName().stringValue().equals(name) && m.methodType().stringValue().equals(desc)) return m;
    return null;
  }

  FieldModel findField(ClassModel cm, String name, String desc) {
    for (FieldModel f : cm.fields())
      if (f.fieldName().stringValue().equals(name) && (desc.isEmpty() || f.fieldType().stringValue().equals(desc))) return f;
    return null;
  }

  /** Methods with the same name and parameters but another descriptor: the bridge situation of oracle/graal#14824. */
  String sameParams(ClassModel cm, String name, String desc) {
    List<String> others = new ArrayList<>();
    for (MethodModel m : cm.methods()) {
      String d = m.methodType().stringValue();
      if (m.methodName().stringValue().equals(name) && !d.equals(desc) && params(d).equals(params(desc)))
        others.add(d + (m.flags().has(AccessFlag.BRIDGE) ? "[bridge]" : "") + (m.flags().has(AccessFlag.SYNTHETIC) ? "[synthetic]" : ""));
    }
    return others.isEmpty() ? "" : "sameNameAndParams=" + String.join("|", others);
  }

  String describeName(ClassModel cm, String name) {
    List<String> ds = new ArrayList<>();
    for (MethodModel m : cm.methods()) if (m.methodName().stringValue().equals(name)) ds.add(m.methodType().stringValue());
    for (FieldModel f : cm.fields()) if (f.fieldName().stringValue().equals(name)) ds.add("field:" + f.fieldType().stringValue());
    return ds.isEmpty() ? "no member named " + name : "class file has " + name + " " + String.join(" ", ds);
  }

  String kindProblem(ClassModel cm, String kind, java.lang.classfile.AccessFlags f) {
    boolean isStatic = f.has(AccessFlag.STATIC);
    boolean isInterface = cm.flags().has(AccessFlag.INTERFACE);
    switch (kind) {
      case "virtual": case "ctor": case "field":
        if (isStatic) return "expected instance member, class file has static";
        if (isInterface && !kind.equals("field")) return "expected class member, owner is an interface";
        return null;
      case "interface":
        if (isStatic) return "expected instance member, class file has static";
        if (!isInterface) return "expected interface member, owner is a class";
        return null;
      case "static": case "staticfield": case "module":
        if (!isStatic) return "expected static member, class file has instance member";
        return null;
      default: return "unknown kind " + kind;
    }
  }

  String verify(Ref r) {
    Set<String> st = Set.of(r.strategy.split(","));
    boolean mayBeAbsent = st.contains("optional") || st.contains("absent");
    boolean mustBeAbsent = st.contains("absent") && !st.contains("optional");
    ClassModel cm = model(r.owner);
    if (cm == null) return String.join("\t", r.id, mayBeAbsent ? "ABSENT_EXPECTED" : "MISMATCH", r.name, r.desc, "-", "-", "no class file " + r.owner);
    boolean field = r.kind.equals("field") || r.kind.equals("staticfield") || r.kind.equals("module");
    if (field) {
      FieldModel f = findField(cm, r.name, r.desc);
      String alt = null;
      if (f == null && st.contains("expanded")) {
        for (FieldModel g : cm.fields()) {
          String n = g.fieldName().stringValue();
          if (n.endsWith("$$" + r.name) && g.fieldType().stringValue().equals(r.desc)) { f = g; alt = "name-expanded field"; break; }
        }
      }
      if (f == null) {
        if (mayBeAbsent) return String.join("\t", r.id, "ABSENT_EXPECTED", r.name, r.desc, "-", "-", describeName(cm, r.name));
        return String.join("\t", r.id, "MISMATCH", r.name, r.desc, "-", "-", describeName(cm, r.name));
      }
      String fname = f.fieldName().stringValue();
      matched.add(r.owner + "." + fname + ":" + f.fieldType().stringValue());
      if (r.kind.equals("field") && f.flags().has(AccessFlag.STATIC))
        return String.join("\t", r.id, "VERIFIED_ALT", fname, f.fieldType().stringValue(), access(f.flags()), flags(f.flags()),
            (alt == null ? "" : alt + "; ") + "static field");
      String kp = kindProblem(cm, r.kind, f.flags());
      if (kp != null) return String.join("\t", r.id, "MISMATCH", fname, r.desc, access(f.flags()), flags(f.flags()), kp);
      return String.join("\t", r.id, alt == null ? "VERIFIED" : "VERIFIED_ALT", fname, f.fieldType().stringValue(), access(f.flags()), flags(f.flags()), alt == null ? "" : alt);
    }
    MethodModel m = findMethod(cm, r.name, r.desc);
    String alt = null;
    if (m == null && st.contains("expanded")) {
      for (MethodModel x : cm.methods()) {
        String n = x.methodName().stringValue();
        if (n.endsWith("$$" + r.name) && x.methodType().stringValue().equals(r.desc)) { m = x; alt = "name-expanded private member"; break; }
      }
    }
    if (m == null && st.contains("altdesc") && !r.extra.isEmpty()) {
      m = findMethod(cm, r.name, r.extra);
      if (m != null) alt = "alternative descriptor " + r.extra;
    }
    if (m == null) {
      if (mayBeAbsent) return String.join("\t", r.id, "ABSENT_EXPECTED", r.name, r.desc, "-", "-", describeName(cm, r.name));
      return String.join("\t", r.id, "MISMATCH", r.name, r.desc, "-", "-", describeName(cm, r.name));
    }
    String name = m.methodName().stringValue();
    String desc = m.methodType().stringValue();
    matched.add(r.owner + "." + name + desc);
    String kp = kindProblem(cm, r.kind, m.flags());
    if (kp != null) return String.join("\t", r.id, "MISMATCH", name, desc, access(m.flags()), flags(m.flags()), kp);
    if (mustBeAbsent)
      return String.join("\t", r.id, "MISMATCH", name, desc, access(m.flags()), flags(m.flags()), "expected absent, class file has it");
    String note = sameParams(cm, name, desc);
    if (alt != null) note = alt + (note.isEmpty() ? "" : "; " + note);
    return String.join("\t", r.id, alt != null ? "VERIFIED_ALT" : "VERIFIED", name, desc, access(m.flags()), flags(m.flags()), note);
  }

  /** True if an interface of the class or of a superclass (as far as the class files are in the directory) declares it. */
  boolean declaredByAnInterface(ClassModel cm, String name, String desc) {
    java.util.ArrayDeque<String> todo = new java.util.ArrayDeque<>();
    Set<String> seen = new HashSet<>();
    cm.interfaces().forEach(i -> todo.add(i.asInternalName()));
    cm.superclass().ifPresent(s -> todo.add(s.asInternalName()));
    while (!todo.isEmpty()) {
      String n = todo.poll();
      if (!seen.add(n)) continue;
      ClassModel x = model(n);
      if (x == null) continue;
      if (x.flags().has(AccessFlag.INTERFACE) && findMethod(x, name, desc) != null) return true;
      x.interfaces().forEach(i -> todo.add(i.asInternalName()));
      x.superclass().ifPresent(s -> todo.add(s.asInternalName()));
    }
    return false;
  }

  /** Why a class-file member that no TASTy-derived reference matched exists. */
  String classify(ClassModel cm, String kind, String name, String desc, java.lang.classfile.AccessFlags f) {
    String owner = cm.thisClass().asInternalName();
    boolean isStatic = f.has(AccessFlag.STATIC);
    if (kind.equals("method")) {
      if (name.equals("<clinit>")) return "class initialiser";
      if (f.has(AccessFlag.BRIDGE)) return "bridge";
      if (name.equals("$init$")) return "trait initialiser ($init$)";
      if (name.contains("$_setter_$")) return "trait val initialiser setter";
      if (name.contains("$lzyINIT") || name.contains("$lzy")) return "lazy val internals";
      if (name.equals("$deserializeLambda$") || name.contains("$anonfun$")) return "lambda internals";
      if (name.endsWith("$extension")) return "value-class extension method";
      if (name.equals("$outer") || name.endsWith("$$$outer")) return "outer accessor";
      if (f.has(AccessFlag.VARARGS) && !name.contains("$")) return "@varargs Java forwarder";
      if (isStatic) {
        ClassModel module = model(owner + "$");
        if (module != null && findMethod(module, name, desc) != null) return "static forwarder to the companion object";
        if (cm.flags().has(AccessFlag.INTERFACE) && name.endsWith("$")) return "static trait method body";
      }
      switch (name) {
        case "equals": case "hashCode": case "toString": case "canEqual": case "productArity": case "productPrefix":
        case "productElement": case "productElementName": case "fromProduct": case "ordinal": case "productIterator":
        case "productElementNames":
          return "synthetic member added after TASTy (case class, enum, value class)";
        default:
      }
      if (name.contains("$$super$")) return "super accessor for a stacked trait call";
      if (!isStatic && declaredByAnInterface(cm, name, desc)) return "mixin: trait member implemented or forwarded in the class";
      if (f.has(AccessFlag.PRIVATE) && name.endsWith("_$eq")) return "setter of a private var (not in TASTy)";
      if (name.startsWith("_") && name.substring(1).chars().allMatch(Character::isDigit)) return "case class _N accessor added after TASTy";
      if (name.equals("writeReplace") || name.equals("readResolve")) return "serialization support";
      if (name.startsWith("$values") || name.equals("$new") || name.equals("$fromOrdinal")) return "enum internals";
      return "UNCLASSIFIED";
    } else {
      if (name.equals("MODULE$")) return "module instance field";
      if (name.equals("$outer")) return "outer reference field";
      if (name.contains("$lzy") || name.startsWith("OFFSET$")) return "lazy val internals";
      if (name.equals("serialVersionUID")) return "serialization support";
      if (name.equals("$values")) return "enum internals";
      if (f.has(AccessFlag.ENUM)) return "Java enum constant (static field of the enum class)";
      if (name.contains("bitmap$")) return "initialisation bitmap";
      if (f.has(AccessFlag.PRIVATE) || isStatic && f.has(AccessFlag.FINAL)) return "backing field of a val/var/case/object (accessed through its getter)";
      return "UNCLASSIFIED";
    }
  }

  public static void main(String[] args) throws IOException {
    Path classes = Path.of(args[0]);
    List<Ref> refs = new ArrayList<>();
    for (String line : Files.readAllLines(Path.of(args[1]), StandardCharsets.UTF_8)) {
      if (line.isBlank() || line.startsWith("#")) continue;
      String[] c = line.split("\t", -1);
      refs.add(new Ref(c[0], c[1], c[2], c[3], c[4], c[5], c.length > 6 ? c[6] : ""));
    }
    Verify v = new Verify(classes);
    List<String> out = new ArrayList<>();
    Map<String, Integer> counts = new TreeMap<>();
    for (Ref r : refs) {
      String line = v.verify(r);
      out.add(line);
      counts.merge(line.split("\t")[1], 1, Integer::sum);
    }
    Files.write(Path.of(args[2]), out, StandardCharsets.UTF_8);
    // reverse check over the described owners
    Set<String> owners = new java.util.TreeSet<>();
    for (Ref r : refs) owners.add(r.owner);
    List<String> extras = new ArrayList<>();
    Map<String, Integer> extraCounts = new TreeMap<>();
    for (String owner : owners) {
      ClassModel cm = v.model(owner);
      if (cm == null) continue;
      for (MethodModel m : cm.methods()) {
        String key = owner + "." + m.methodName().stringValue() + m.methodType().stringValue();
        if (v.matched.contains(key)) continue;
        String why = v.classify(cm, "method", m.methodName().stringValue(), m.methodType().stringValue(), m.flags());
        extras.add(String.join("\t", owner, "method", m.methodName().stringValue(), m.methodType().stringValue(), access(m.flags()), flags(m.flags()), why));
        extraCounts.merge(why, 1, Integer::sum);
      }
      for (FieldModel f : cm.fields()) {
        String key = owner + "." + f.fieldName().stringValue() + ":" + f.fieldType().stringValue();
        if (v.matched.contains(key)) continue;
        String why = v.classify(cm, "field", f.fieldName().stringValue(), f.fieldType().stringValue(), f.flags());
        extras.add(String.join("\t", owner, "field", f.fieldName().stringValue(), f.fieldType().stringValue(), access(f.flags()), flags(f.flags()), why));
        extraCounts.merge(why, 1, Integer::sum);
      }
    }
    Files.write(Path.of(args[3]), extras, StandardCharsets.UTF_8);
    System.out.println("verifier: " + refs.size() + " references, " + counts + "; class-file members without a TASTy reference: " + extraCounts);
  }
}
