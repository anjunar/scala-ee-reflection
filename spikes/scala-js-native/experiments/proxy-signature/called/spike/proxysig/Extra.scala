package spike.proxysig

/** Variant: the runtime's proxy factory calls the entry point (with a null handler; never executed on the platform). */
object Extra:
  def run(m: Module): Unit =
    if System.getProperty("never.set") != null then println(m.newProxyInstance(0, null))
