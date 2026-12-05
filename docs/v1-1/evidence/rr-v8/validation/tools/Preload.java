/** Loads and initialises the six Scala collection classes that revision 13's SpecCodec.decodeClass loaded during the
  * first class (its Set of modifier words), then calls Validation's bench.Cold directly. A measuring harness only. */
public final class Preload {
  public static void main(String[] args) throws Exception {
    String[] classes = {
      "scala.collection.immutable.ListSet", "scala.collection.immutable.Set$Set3", "scala.collection.immutable.Set$Set4",
      "scala.collection.immutable.MapOps$LazyImmutableKeySet", "scala.collection.immutable.HashMap$HashKeySet",
      "scala.collection.immutable.SetBuilderImpl"
    };
    ClassLoader loader = Preload.class.getClassLoader();
    for (String c : classes) Class.forName(c, true, loader);
    com.anjunar.scalaee.validation.bench.Cold.main(args);
  }
}
