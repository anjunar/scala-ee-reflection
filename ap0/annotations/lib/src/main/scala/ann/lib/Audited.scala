package ann.lib

import ann.base.{Local, Marker, Named}

/** An ancestor without a descriptor: this module is built without the plugin, like a library without metadata. Its
  * annotations reach the effective views of described subclasses only as build-time copies (8.7, R23, Q-20).
  */
@Marker("Audited") @Local("Audited")
trait Audited:
  @Marker("Audited.audit") def audit(@Named("Audited.audit.who") who: String): String
