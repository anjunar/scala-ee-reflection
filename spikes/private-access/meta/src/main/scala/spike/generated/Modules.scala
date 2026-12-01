// Stand-in for the module's loader switch (MetadataModule.load, 10.1), as a class with a fixed name, which works on
// every platform (docs/platforms/spike.md 4: the generated module list).
package spike.generated

final class Modules:
  def load(name: _root_.java.lang.String): _root_.spike.spi.ClassMetadata[?] =
    name match
      case "ext.Order"       => (new _root_.ext.`Order$$Reflection`(): _root_.scala.AnyRef).asInstanceOf[_root_.spike.spi.ClassMetadata[?]]
      case "ext.OrderRecord" => (new _root_.ext.`OrderRecord$$Reflection`(): _root_.scala.AnyRef).asInstanceOf[_root_.spike.spi.ClassMetadata[?]]
      case "ext.Vault"       => (new _root_.ext.`Vault$$Reflection`(): _root_.scala.AnyRef).asInstanceOf[_root_.spike.spi.ClassMetadata[?]]
      case "ext.OrderRecord/cached" => (new _root_.ext.`OrderRecordCached$$Reflection`(): _root_.scala.AnyRef).asInstanceOf[_root_.spike.spi.ClassMetadata[?]]
      case _                 => null
