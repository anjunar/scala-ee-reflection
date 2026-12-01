// Scala Native executables store string literals as UTF-16 (docs/platforms/spike.md 6.3). Counts the encoded
// specification and index texts in an executable: from each "anjunar-spec 2\n" / "anjunar-index 2\n" in UTF-16LE to
// the end of its end record "\nz XXXXXXXX\n". Usage: node tools/native-strings.js <exe>
const fs = require('fs');
const b = fs.readFileSync(process.argv[2]);
for (const kind of ['spec', 'index']) {
  const start = Buffer.from(`anjunar-${kind} 2\n`, 'utf16le'), endRec = Buffer.from('\nz ', 'utf16le');
  let n = 0, total = 0, i = 0;
  while ((i = b.indexOf(start, i)) >= 0) {
    const e = b.indexOf(endRec, i);
    total += e + (3 + 8 + 1) * 2 - i; n++; i = e;
  }
  const latin1 = b.indexOf(Buffer.from(`anjunar-${kind} 2\n`, 'latin1')) >= 0;
  console.log(`${kind}: ${n} UTF-16 texts, ${total} bytes (${(total / 1112).toFixed(1)} per described class); one-byte copy present: ${latin1}`);
}
