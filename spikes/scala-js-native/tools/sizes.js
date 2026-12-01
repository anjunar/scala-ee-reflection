// Sizes of Scala.js outputs (docs/platforms/spike.md, question 5): raw bytes, gzip -9, brotli (quality 11), and the
// bytes of the encoded specification and index literals ("anjunar-spec 2..." and "anjunar-index 2..." string
// literals, quotes included). Encoded symbols contain backquotes and apostrophes, so a literal ends only at an
// unescaped double quote. Usage: node tools/sizes.js <file>...
const fs = require('fs'), zlib = require('zlib');
console.log(['file', 'raw', 'gzip9', 'brotli11', 'spec_literals', 'spec_bytes', 'index_literals', 'index_bytes'].join('\t'));
for (const f of process.argv.slice(2)) {
  const buf = fs.readFileSync(f), text = buf.toString('utf8');
  const gz = zlib.gzipSync(buf, { level: 9 }).length;
  const br = zlib.brotliCompressSync(buf, { params: { [zlib.constants.BROTLI_PARAM_QUALITY]: 11 } }).length;
  let spec = 0, specCount = 0, index = 0, indexCount = 0;
  for (const m of text.matchAll(/"anjunar-(spec|index) 2(?:[^"\\]|\\.)*"/g)) {
    if (m[1] === 'spec') { spec += m[0].length; specCount++ } else { index += m[0].length; indexCount++ }
  }
  console.log([f.split(/[\\/]/).pop(), buf.length, gz, br, specCount, spec, indexCount, index].join('\t'));
}
