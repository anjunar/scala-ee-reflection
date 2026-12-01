// Bytes of the compiler bridges of the generated metadata classes in a Scala.js output (docs/platforms/spike.md,
// question 6): within each class section from "function $c_L...$$Reflection()" to its "var $d_L...$$Reflection",
// the methods that only forward to another method with the same arguments:
//   $p.l = (function(index, args) {\n  return this.bBT(index, args);\n});
// Also reports the bytes of every method of those sections by kind. Usage: node tools/bridges.js <main.js>
const fs = require('fs');
const text = fs.readFileSync(process.argv[2], 'utf8');
const section = /function \$c_L[\w$]*\$\$Reflection\(\) \{[\s\S]*?var \$d_L[\w$]*\$\$Reflection = [\s\S]*?\}\)\);\n/g;
const method = /\$p\.([\w$]+) = \(function\(([^)]*)\) \{\n([\s\S]*?)\n\}\);\n/g;
let classes = 0, sectionBytes = 0, bridges = 0, bridgeBytes = 0, methods = 0, methodBytes = 0, literalBytes = 0;
for (const s of text.matchAll(section)) {
  classes++; sectionBytes += s[0].length;
  for (const m of s[0].matchAll(method)) {
    methods++; methodBytes += m[0].length;
    const body = m[3].trim();
    const args = m[2];
    if (body === `return this.${body.slice(12).split('(')[0]}(${args});` || body === `this.${body.slice(5).split('(')[0]}(${args});`) {
      bridges++; bridgeBytes += m[0].length;
    }
  }
  for (const l of s[0].matchAll(/"anjunar-spec 2(?:[^"\\]|\\.)*"/g)) literalBytes += l[0].length;
}
console.log(`metadata class sections: ${classes}, ${sectionBytes} bytes (${(sectionBytes / classes).toFixed(1)} per class)`);
console.log(`  methods: ${methods}, ${methodBytes} bytes`);
console.log(`  of which bridges (forward only): ${bridges}, ${bridgeBytes} bytes (${(bridgeBytes / classes).toFixed(1)} per class)`);
console.log(`  encoded specification literals inside the sections: ${literalBytes} bytes (${(literalBytes / classes).toFixed(1)} per class)`);
console.log(`  rest (class header, type data, other methods' code): ${sectionBytes - methodBytes} bytes outside methods`);
