package p2j;

/** 1.0.1, RR-V4 (docs/guide/user-guide.md, section 3, "The order of properties"): a record's components come first, in
  * the order of its canonical constructor, whatever order its accessors are declared in; its bean properties follow.
  * Check 26 of the phase-2 checks. */
public record Reading(String unit, double value) {
  public String getLabel() { return value + " " + unit; }
  public double value() { return value; }
}
