package neg;

/** A Java sealed interface: the JDK refuses to proxy it (11.4); declared with --proxy-shapes, it gets R131. */
public sealed interface JSealed permits JSealedImpl {
    int value();
}
