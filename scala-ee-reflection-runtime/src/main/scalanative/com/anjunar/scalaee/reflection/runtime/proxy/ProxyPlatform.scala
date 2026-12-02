package com.anjunar.scalaee.reflection.runtime.proxy

import com.anjunar.scalaee.reflection.intercept.ProxyFactory
import com.anjunar.scalaee.reflection.runtime.Registry

/** The proxy factory of this platform (scalanative): no JDK proxies (11.1, 13.7). Shapes are listed and looked up from the
  * module indexes; creating a proxy raises `UnsupportedOperationException`. The JVM's variant, in `src/main/scalajvm`,
  * is the only code that names `java.lang.reflect` (docs/platforms/spike.md, section 7).
  */
private[runtime] object ProxyPlatform:
  def factory(registry: Registry, shapes: ProxyShapes): ProxyFactory = new ListingProxyFactory(shapes)
