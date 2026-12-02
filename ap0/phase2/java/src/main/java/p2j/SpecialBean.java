package p2j;

/** A Java class extending a described Java class (phase 2): inherited members resolved at run time. */
@Marker("special")
public class SpecialBean extends Bean {
  public SpecialBean(String name) { super(name); }
  @Override public String greet(String prefix) { return "special " + super.greet(prefix); }
  public String extra() { return "extra"; }
}
