package p2j;

import java.util.List;

/** Phase 2 fixture (architecture document 7.4): a Java bean with constructors, bean properties, public fields, statics,
  * overloads, varargs, a generic method, a nested static class and an inner class. */
@Deprecated
public class Bean {
  public static final String CONSTANT = "c";
  public static int counter = 0;
  public String label = "p";
  public final int fixed = 1;
  private String name;
  private boolean active;
  protected int hidden;

  public Bean() { this("anonymous"); }
  public Bean(String name) { this.name = name; }
  public Bean(String name, boolean active) { this.name = name; this.active = active; }
  private Bean(int x) { this("private"); }

  public String getName() { return name; }
  public void setName(String name) { this.name = name; }
  public boolean isActive() { return active; }
  public void setActive(boolean active) { this.active = active; }
  public int getLength() { return name.length(); }
  public String getURL() { return "http://" + name; }

  @Deprecated public String greet(String prefix, int times) { return prefix + name + times; }
  public String greet(String prefix) { return prefix + name; }
  public String join(String... parts) { return name + ":" + String.join(",", parts); }
  public <T extends Comparable<T>> T max(T a, T b) { return a.compareTo(b) >= 0 ? a : b; }
  public <T> List<T> twice(T value) { return List.of(value, value); }
  public void fail(String message) { throw new IllegalStateException(message); }
  protected void notDescribed() {}

  public static String util(List<String> xs) { return String.join("+", xs); }
  public static int next() { return ++counter; }

  public static class Nested {
    public int v = 3;
    public int getV() { return v; }
  }

  public class Inner { }
}
