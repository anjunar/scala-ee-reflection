package anjunar.reflection.compiler;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Build-time oracle of the dynamic backend (AP0-R prototype, docs/ap0r/prototype.md; rule 1 of the pre-study):
 * checks every JVM member reference the generator derived from TASTy against the compiled class files, with the JDK
 * Class-File API (JEP 484). Taken from the pre-study's {@code spikes/java-reflection/verifier/Verify.java} and reduced
 * to what the production generator derives.
 *
 * <p>Written in Java because the Scala 3.9.0 compiler crashes on the Class-File API (docs/ap0/runtime-half.md 5.6):
 * it fails to resolve an inner class of {@code jdk.internal.classfile.impl} as soon as it loads any
 * {@code java.lang.classfile} type. In a mixed project the Scala compiler reads the imports and signatures of Java
 * sources, so that package appears here only inside method bodies, fully qualified, never in an import or a signature.
 *
 * <p>Class files are looked up in the given roots (class directories and JARs, in order) and then in the JDK's boot
 * layer.
 */
public final class ClassFileCheck implements AutoCloseable {

    private final List<Path> roots = new ArrayList<>();
    private final List<ZipFile> jars = new ArrayList<>();
    /** internal name to parsed class model (a {@code java.lang.classfile.ClassModel}), or to {@link #MISSING} */
    private final Map<String, Object> cache = new HashMap<>();
    private static final Object MISSING = new Object();

    public ClassFileCheck(List<String> classPath) throws IOException {
        for (String entry : classPath) {
            Path p = Path.of(entry);
            if (Files.isDirectory(p)) roots.add(p);
            else if (Files.isRegularFile(p) && entry.endsWith(".jar")) jars.add(new ZipFile(p.toFile()));
        }
    }

    @Override
    public void close() throws IOException {
        for (ZipFile z : jars) z.close();
    }

    private byte[] bytes(String internal) throws IOException {
        String file = internal + ".class";
        for (Path r : roots) {
            Path p = r.resolve(file);
            if (Files.isRegularFile(p)) return Files.readAllBytes(p);
        }
        for (ZipFile z : jars) {
            ZipEntry e = z.getEntry(file);
            if (e != null) try (InputStream in = z.getInputStream(e)) { return in.readAllBytes(); }
        }
        int slash = internal.lastIndexOf('/');
        String pkg = slash < 0 ? "" : internal.substring(0, slash).replace('/', '.');
        for (Module m : ModuleLayer.boot().modules()) {
            if (m.getPackages().contains(pkg)) {
                try (InputStream in = m.getResourceAsStream(file)) { if (in != null) return in.readAllBytes(); }
            }
        }
        return null;
    }

    private Object model(String internal) {
        return cache.computeIfAbsent(internal, n -> {
            try {
                byte[] b = bytes(n);
                return b == null ? MISSING : java.lang.classfile.ClassFile.of().parse(b);
            } catch (IOException e) {
                throw new RuntimeException("cannot read class file of " + n, e);
            }
        });
    }

    /** True if a class file for the internal name exists in the roots or the JDK. */
    public boolean classExists(String internal) {
        return model(internal) != MISSING;
    }

    private static String access(Object flags) {
        java.lang.classfile.AccessFlags f = (java.lang.classfile.AccessFlags) flags;
        if (f.has(java.lang.reflect.AccessFlag.PUBLIC)) return "public";
        if (f.has(java.lang.reflect.AccessFlag.PRIVATE)) return "private";
        if (f.has(java.lang.reflect.AccessFlag.PROTECTED)) return "protected";
        return "package";
    }

    private static boolean has(Object flags, String flag) {
        return ((java.lang.classfile.AccessFlags) flags).has(java.lang.reflect.AccessFlag.valueOf(flag));
    }

    /**
     * Checks one reference.
     *
     * @param owner    internal name of the declaring class
     * @param kind     {@code virtual}, {@code interface}, {@code ctor}, {@code field}, {@code staticfield}
     * @param name     JVM name ({@code <init>} for constructors)
     * @param desc     full method descriptor, or field descriptor
     * @param strategy comma-separated: {@code exact}, {@code expanded} (a private member whose name the back end may
     *                 have expanded to {@code ...$$name}), {@code optional} (may be absent)
     * @return {@code {status, name, descriptor, access, final, note}}: status {@code VERIFIED}, {@code VERIFIED_ALT}
     *     (found under an expanded name), {@code ABSENT} (optional and not there) or {@code MISMATCH}; access
     *     {@code public}, {@code protected}, {@code private} or {@code package}; final {@code final} or {@code -}
     */
    public String[] check(String owner, String kind, String name, String desc, String strategy) {
        List<String> st = List.of(strategy.split(","));
        boolean optional = st.contains("optional");
        boolean expanded = st.contains("expanded");
        Object o = model(owner);
        if (o == MISSING) return new String[] {"MISMATCH", name, desc, "-", "-", "no class file " + owner};
        java.lang.classfile.ClassModel cm = (java.lang.classfile.ClassModel) o;
        boolean field = kind.equals("field") || kind.equals("staticfield");
        if (field) {
            java.lang.classfile.FieldModel f = null;
            String alt = null;
            for (java.lang.classfile.FieldModel g : cm.fields())
                if (g.fieldName().stringValue().equals(name) && g.fieldType().stringValue().equals(desc)) { f = g; break; }
            if (f == null && expanded)
                for (java.lang.classfile.FieldModel g : cm.fields())
                    if (g.fieldName().stringValue().endsWith("$$" + name) && g.fieldType().stringValue().equals(desc)) { f = g; alt = "name-expanded field"; break; }
            if (f == null) return new String[] {optional ? "ABSENT" : "MISMATCH", name, desc, "-", "-", describe(cm, name)};
            boolean isStatic = has(f.flags(), "STATIC");
            if (isStatic != kind.equals("staticfield"))
                return new String[] {"MISMATCH", name, desc, access(f.flags()), "-", isStatic ? "field is static" : "field is not static"};
            return new String[] {alt == null ? "VERIFIED" : "VERIFIED_ALT", f.fieldName().stringValue(), desc, access(f.flags()),
                has(f.flags(), "FINAL") ? "final" : "-", alt == null ? "" : alt};
        }
        java.lang.classfile.MethodModel m = null;
        for (java.lang.classfile.MethodModel x : cm.methods())
            if (x.methodName().stringValue().equals(name) && x.methodType().stringValue().equals(desc)) { m = x; break; }
        String alt = null;
        if (m == null && expanded)
            for (java.lang.classfile.MethodModel x : cm.methods())
                if (x.methodName().stringValue().endsWith("$$" + name) && x.methodType().stringValue().equals(desc)) { m = x; alt = "name-expanded method"; break; }
        if (m == null) return new String[] {optional ? "ABSENT" : "MISMATCH", name, desc, "-", "-", describe(cm, name)};
        boolean isStatic = has(m.flags(), "STATIC");
        boolean isInterface = has(cm.flags(), "INTERFACE");
        String problem = null;
        if (isStatic) problem = "expected an instance member, the class file has a static one";
        else if (kind.equals("interface") && !isInterface) problem = "expected an interface member, the owner is a class";
        else if (!kind.equals("interface") && isInterface) problem = "expected a class member, the owner is an interface";
        else if (has(m.flags(), "BRIDGE")) problem = "the matching method is a bridge";
        if (problem != null) return new String[] {"MISMATCH", m.methodName().stringValue(), desc, access(m.flags()), "-", problem};
        return new String[] {alt == null ? "VERIFIED" : "VERIFIED_ALT", m.methodName().stringValue(), desc, access(m.flags()),
            has(m.flags(), "FINAL") ? "final" : "-", alt == null ? "" : alt};
    }

    private static String describe(Object model, String name) {
        java.lang.classfile.ClassModel cm = (java.lang.classfile.ClassModel) model;
        List<String> ds = new ArrayList<>();
        for (java.lang.classfile.MethodModel m : cm.methods()) if (m.methodName().stringValue().equals(name)) ds.add(m.methodType().stringValue());
        for (java.lang.classfile.FieldModel f : cm.fields()) if (f.fieldName().stringValue().equals(name)) ds.add("field:" + f.fieldType().stringValue());
        return ds.isEmpty() ? "no member named " + name : "the class file has " + name + " " + String.join(" ", ds);
    }
}
