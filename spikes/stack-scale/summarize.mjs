// Summarises the logs of measure.ps1 (or one sbt log): per log, sbt's elapsed time, the modules compiled in the first
// pass (classes) and in the second (reflect-classes, the generated sources), and Reflection's generator per module.
//
//   node summarize.mjs <out-dir | log> [--modules]
//
// --modules: also one line per module that the generator ran for.

import fs from 'node:fs'
import path from 'node:path'

const arg = process.argv[2]
const perModule = process.argv.includes('--modules')
const logs = fs.statSync(arg).isDirectory()
  ? fs.readdirSync(arg).filter(f => f.endsWith('.log')).sort().map(f => path.join(arg, f))
  : [arg]

const sum = xs => xs.reduce((a, b) => a + b, 0)

for (const log of logs) {
  const text = fs.readFileSync(log, 'utf8').replace(/\x1b\[[0-9;]*m/g, '')
  const lines = text.split(/\r?\n/)
  const first = [], second = []
  const gen = new Map()
  let elapsed = null, cdi = null, summary = null
  const rounds = []
  for (const l of lines) {
    let m
    if ((m = /\[([\w-]+)\] compiling (\d+) Scala sources? to .*[\\/](classes|reflect-classes) /.exec(l)))
      (m[3] === 'classes' ? first : second).push([m[1], +m[2]])
    else if ((m = /reflectionGenerate\[(\w+)\]: classes=(\d+) written=(\d+) unchanged=(\d+).* generator-ms=(\d+).* in (\d+) ms/.exec(l)))
      gen.set(m[1], { classes: +m[2], written: +m[3], unchanged: +m[4], generator: +m[5], total: +m[6] })
    else if ((m = /reflectionGenerate\[(\w+)\]: declared the output archive .*; body (\d+) ms/.exec(l))) {
      const g = gen.get(m[1]) ?? {}
      g.body = +m[2]
      gen.set(m[1], g)
    } else if ((m = /elapsed time: (\d+) s/.exec(l))) elapsed = +m[1]
    else if ((m = /cdiValidate\[[\w-]+\]: forked JVM in (\d+) ms/.exec(l))) cdi = +m[1]
    else if ((m = /summary level=application beans=(\d+) .*bootstrap-ms=(\d+)/.exec(l))) summary = { beans: +m[1], bootstrap: +m[2] }
    else if ((m = /^round (\d+): initialize ([\d.,]+) ms, beans (\d+), .* request ([\d.,]+) ms/.exec(l)))
      rounds.push({ init: +m[2].replace(',', '.'), beans: +m[3], call: +m[4].replace(',', '.') })
  }
  const gs = [...gen.values()]
  const out = [`${path.basename(log)}: elapsed ${elapsed ?? '?'} s`]
  out.push(`first pass ${first.length} modules ${sum(first.map(x => x[1]))} sources, second pass ${second.length} modules ${sum(second.map(x => x[1]))} sources`)
  if (gs.length)
    out.push(`generator ${gs.length} modules, classes ${sum(gs.map(g => g.classes ?? 0))}, generator-ms ${sum(gs.map(g => g.generator ?? 0))}, in-ms ${sum(gs.map(g => g.total ?? 0))}, body-ms ${sum(gs.map(g => g.body ?? 0))}`)
  if (cdi != null) out.push(`cdiValidate forked JVM ${cdi} ms${summary ? `, beans ${summary.beans}, bootstrap-ms ${summary.bootstrap}` : ''}`)
  if (rounds.length) out.push(`initialize ${rounds.map(r => r.init).join(' / ')} ms, beans ${rounds[0].beans}, calls ${rounds.map(r => r.call).join(' / ')} ms`)
  console.log(out.join('; '))
  if (perModule)
    for (const [k, g] of gen) console.log(`  ${k}: classes ${g.classes} written ${g.written} unchanged ${g.unchanged} generator ${g.generator} in ${g.total} body ${g.body}`)
}
