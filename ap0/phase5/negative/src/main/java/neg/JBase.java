package neg;

/** A Java superclass: its constructor cannot be read from TASTy, so a class that extends it is not known to be inert
  * (generated proxies, milestone 3, decision D4).
  */
public class JBase {
    public int j() {
        return 1;
    }
}
