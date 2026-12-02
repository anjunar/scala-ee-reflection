import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.InvokeDynamicEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.MethodTypeEntry;
import java.lang.classfile.constantpool.NameAndTypeEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.instruction.ArrayStoreInstruction;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LoadInstruction;
import java.lang.classfile.instruction.NewReferenceArrayInstruction;
import java.lang.classfile.instruction.StackInstruction;
import java.lang.classfile.instruction.TypeCheckInstruction;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Reads the references of one class file with the JDK Class-File API (build-time code, ADR-016); since phase 5 also the
 * interface arrays of {@code Proxy.newProxyInstance} calls ({@link #proxyCreations}, from the AP0-P spike).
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

    /**
     * One entry per call of {@code java.lang.reflect.Proxy.newProxyInstance}: {@code "<method>: constant [A, B]"} if the
     * interface array is an array literal of class constants built immediately before the call (the form the
     * native-image builder recognises, ADR-007), {@code "<method>: NON-CONSTANT"} otherwise.
     */
    public static List<String> proxyCreations(byte[] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        List<String> out = new ArrayList<>();
        for (MethodModel m : model.methods()) {
            Optional<CodeModel> code = m.code();
            if (code.isEmpty()) continue;
            List<Instruction> ins = new ArrayList<>();
            for (CodeElement e : code.get()) if (e instanceof Instruction i) ins.add(i);
            for (int i = 0; i < ins.size(); i++) {
                if (ins.get(i) instanceof InvokeInstruction inv
                        && inv.owner().asInternalName().equals("java/lang/reflect/Proxy")
                        && inv.name().stringValue().equals("newProxyInstance")) {
                    String constant = constantArray(ins, i);
                    out.add(m.methodName().stringValue() + ": " + (constant == null ? "NON-CONSTANT" : "constant " + constant));
                }
            }
        }
        return out;
    }

    /** The class constants of the interface array if it is a literal, else null. */
    private static String constantArray(List<Instruction> ins, int call) {
        int j = call - 1;
        if (j < 0 || !(ins.get(j) instanceof LoadInstruction)) return null; // the handler
        j--;
        if (j >= 0 && ins.get(j) instanceof TypeCheckInstruction t && t.opcode() == Opcode.CHECKCAST) j--; // Scala's cast
        List<String> classes = new ArrayList<>();
        while (j >= 0) {
            Instruction x = ins.get(j);
            if (x instanceof NewReferenceArrayInstruction na) {
                if (!na.componentType().asInternalName().equals("java/lang/Class")) return null;
                if (j == 0 || !(ins.get(j - 1) instanceof ConstantInstruction)) return null;
                java.util.Collections.reverse(classes);
                return classes.toString();
            }
            if (x instanceof ConstantInstruction c) {
                Object v = c.constantValue();
                if (v instanceof java.lang.constant.ClassDesc cd) classes.add(cd.displayName());
            } else if (!(x instanceof ArrayStoreInstruction) && !(x instanceof StackInstruction s && s.opcode() == Opcode.DUP)) {
                return null;
            }
            j--;
        }
        return null;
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
