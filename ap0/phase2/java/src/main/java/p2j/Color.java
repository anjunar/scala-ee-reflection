package p2j;

/** A Java enum (phase 2, 7.4): constants, a constructor, a getter, a static method. */
public enum Color {
  RED("r"), GREEN("g"), BLUE("b");
  private final String code;
  Color(String code) { this.code = code; }
  public String getCode() { return code; }
  public static Color parse(String code) { for (Color c : values()) if (c.code.equals(code)) return c; return null; }
}
