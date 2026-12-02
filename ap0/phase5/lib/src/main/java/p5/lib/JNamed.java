package p5.lib;

/**
 * A Java interface as a member of proxy shapes (A-19): a bean property with getter and setter, a method, a default
 * method (concrete: dispatched to the target like a concrete trait method).
 */
public interface JNamed {
    String getName();

    void setName(String name);

    int count(String prefix);

    default String greet() {
        return "hi " + getName();
    }
}
