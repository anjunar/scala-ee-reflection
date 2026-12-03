package m1;

/** A Java bean as Jakarta CDI wants it: an injecting constructor and a protected no-argument constructor for proxies. */
public class JavaService {
  private final String name;
  private final StringBuilder log = record("JavaService field initialiser");

  public JavaService(String name) {
    this.name = name;
    JavaWorld.record("JavaService(String) body " + name);
  }

  /** For proxies: Java may skip the injecting constructor's body; field initialisers still run. */
  protected JavaService() {
    this.name = null;
  }

  private static StringBuilder record(String s) {
    JavaWorld.record(s);
    return new StringBuilder();
  }

  public String hello(String who) { return name + " says hello to " + who; }
  public final String finalHello() { return "final " + name; }
  protected String prot() { return "prot " + name; }
  public String callsProt() { return prot(); }
}
