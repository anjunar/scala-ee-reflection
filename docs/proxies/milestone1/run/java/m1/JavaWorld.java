package m1;

/** The Java side's record of effects; the Scala program drains it into World. */
public final class JavaWorld {
  private static final StringBuilder events = new StringBuilder();
  public static void record(String s) {
    if (events.length() > 0) events.append(" | ");
    events.append(s);
  }
  public static String drain() {
    String s = events.toString();
    events.setLength(0);
    return s;
  }
}
