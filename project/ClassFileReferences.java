import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.InvokeDynamicEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.MethodTypeEntry;
import java.lang.classfile.constantpool.NameAndTypeEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the references of one class file with the JDK Class-File API (build-time code, ADR-016). (Phase 5 also read the
 * interface arrays of {@code Proxy.newProxyInstance} calls; generated proxies removed those calls, milestone 4.)
 *
 * <p>Written in Java because the Scala 3.9 class-file reader fails on cyclic JDK-internal classes behind
 * {@code ClassModel.methods()}. The rules are applied by {@code ForbiddenApiScan}.
 */
public final class ClassFileReferences {

    private ClassFileReferences() {}

    /** Result of reading one class file. */
    public record Result(String className, List<String> references, int invokeDynamicCount) {}

    /**
     * Every class or member the class refers to, as an internal class name ({@code java/lang/Class}) or as
     * {@code owner.member}: class constants, field and method references, name-and-type and method-type descriptors,
     * and the descriptors of the class's own fields and methods.
     */
    public static Result read(byte[] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        List<String> out = new ArrayList<>();
        int indy = 0;
        for (PoolEntry e : model.constantPool()) {
            if (e instanceof ClassEntry c) {
                String n = c.asInternalName();
                if (n.startsWith("[")) descriptor(n, out); else out.add(n);
            } else if (e instanceof MemberRefEntry m) {
                out.add(m.owner().asInternalName() + "." + m.name().stringValue());
                descriptor(m.type().stringValue(), out);
            } else if (e instanceof NameAndTypeEntry nt) {
                descriptor(nt.type().stringValue(), out);
            } else if (e instanceof MethodTypeEntry mt) {
                descriptor(mt.descriptor().stringValue(), out);
            } else if (e instanceof InvokeDynamicEntry) {
                indy++;
            }
        }
        for (MethodModel m : model.methods()) descriptor(m.methodType().stringValue(), out);
        for (FieldModel f : model.fields()) descriptor(f.fieldType().stringValue(), out);
        return new Result(model.thisClass().asInternalName(), out, indy);
    }

    private static void descriptor(String d, List<String> out) {
        int i = d.indexOf('L');
        while (i >= 0) {
            int end = d.indexOf(';', i);
            if (end < 0) return;
            out.add(d.substring(i + 1, end));
            i = d.indexOf('L', end);
        }
    }
}
