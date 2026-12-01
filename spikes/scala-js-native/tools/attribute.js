// Attribution of a Scala.js output linked with ModuleSplitStyle.SmallestModules (one file per class) to categories
// (docs/platforms/spike.md, question 5). File names are encoded class names with upper case as "-X"
// (synth.p5.-C0500$$-Reflection.js). Usage: node tools/attribute.js <output directory>...
const fs = require('fs'), path = require('path'), zlib = require('zlib');
const categories = [
  ['metadata classes (X$$Reflection)', n => n.includes('$$-Reflection')],
  ['module class and module list (anjunar.reflection.generated.*)', n => n.startsWith('anjunar.reflection.generated.')],
  ['reach main (synth.reach.*, spike.reach.*)', n => n.startsWith('synth.reach.') || n.startsWith('spike.reach.')],
  ['application (synth.*)', n => n.startsWith('synth.')],
  ['reflection api and runtime (anjunar.reflection.*)', n => n.startsWith('anjunar.reflection.')],
  ['Scala library, javalib, Scala.js runtime, shared internals (other)', n => true],
];
for (const dir of process.argv.slice(2)) {
  const sums = categories.map(() => ({ files: 0, bytes: 0, gzip: 0 }));
  let total = 0, files = 0;
  for (const f of fs.readdirSync(dir).filter(f => f.endsWith('.js'))) {
    const buf = fs.readFileSync(path.join(dir, f));
    const i = categories.findIndex(([, test]) => test(f));
    sums[i].files++; sums[i].bytes += buf.length; sums[i].gzip += zlib.gzipSync(buf, { level: 9 }).length;
    total += buf.length; files++;
  }
  console.log(`${dir}: ${files} files, ${total} bytes`);
  categories.forEach(([name], i) => console.log(`  ${String(sums[i].files).padStart(5)} files ${String(sums[i].bytes).padStart(9)} bytes (gzip each ${String(sums[i].gzip).padStart(8)})  ${name}`));
}
