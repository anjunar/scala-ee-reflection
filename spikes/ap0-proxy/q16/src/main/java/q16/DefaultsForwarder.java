package q16;

/**
 * Q-16 experiment: calls the static forwarder {@code greet$} that Scala 3 emits for the concrete trait method
 * {@code Defaults.greet}. The forwarder executes the trait body with {@code this} = the argument (here: the proxy), by
 * {@code invokespecial}, without reflection. Scala source cannot call it: the forwarder does not exist in TASTy.
 */
public final class DefaultsForwarder {
    private DefaultsForwarder() {}

    public static String greet(Defaults self) {
        return Defaults.greet$(self);
    }
}
