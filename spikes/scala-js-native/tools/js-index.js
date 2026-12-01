// The module index in a Scala.js output may span several string literals (chunks; only the first starts with the
// header). Prints the size of the whole array literal of the index and its chunk sizes (docs/platforms/spike.md 6.2).
// Usage: node tools/js-index.js <main.js>
const t = require('fs').readFileSync(process.argv[2], 'utf8');
const BS = String.fromCharCode(92);
const i = t.indexOf('"anjunar-index 2' + BS + 'n');
if (i < 0) { console.log(process.argv[2] + ': no index'); process.exit(0); }
const j = t.indexOf('"]', i);
const arr = t.slice(i, j + 1);
const parts = arr.split(/",\s*"/);
console.log(process.argv[2] + ': index array literal ' + arr.length + ' bytes in ' + parts.length + ' chunks: ' +
  parts.map(p => p.length).join(', '));
