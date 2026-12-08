// A synthetic build at the shape of the Anjunar stack's JVM side (the Anjunar stack plan's A-R5 and CDI's A-C5):
// 58 sbt modules, platform-jvm and platform-lexical, the domain and REST module of each of the 27 features, the
// adventure feature's narrative module and the server, with the stack's dependencies between the domain modules and
// as many classes per module as the stack has main source files there (1,603 in all; IdeaProjects/_stack/anjunar-stack,
// commit 4402d10f, `find <module> -path '*src/main*' -name '*.scala'`).
//
// Each class is one file. A domain module holds entities (half: `@Entity`, Scala EE Property's holders, a reference to
// an entity of a module it depends on), services (three tenths: two thirds `@ApplicationScoped`, one third
// `@Singleton`, each injecting the module's previous service and one of a module it depends on; stateless, so that
// their classes get client proxies) and plain helper objects; a REST module holds `@RequestScoped` resources
// injecting their domain's services, `@Dto` classes and helpers; the server holds services injecting resources and the
// program `stack.server.Main`, which bootstraps the container.
// Everything is deterministic.
//
//   node generate.mjs <out-dir> [--plain | --fork] [--reflection <version>]
//
// --plain: the same sources without sbt-scala-ee-cdi (and so without Reflection's plug-in): the APIs as libraries, for a
// compilation without generator. --fork: the generator in a forked JVM per module (`reflectionFork := true`) instead
// of the cached class loader, whose runs are serialised. --reflection: also name sbt-scala-ee-reflection at this
// version, which sbt then takes over the version CDI's plug-in brings.

import fs from 'node:fs'
import path from 'node:path'

const args = process.argv.slice(2)
const out = args[0]
if (!out) { console.error('usage: node generate.mjs <out-dir> [--plain | --fork] [--reflection <version>]'); process.exit(2) }
const plain = args.includes('--plain')
const fork = args.includes('--fork')
if (plain && fork) { console.error('--plain and --fork exclude each other'); process.exit(2) }
const ri = args.indexOf('--reflection')
const reflectionV = ri >= 0 ? args[ri + 1] : null

const cdiV = '1.1.0-SNAPSHOT'
const propertyV = '1.0.0'

// [feature, domain files, rest files, domain dependencies]
const features = [
  ['media', 18, 2, ['platform-jvm']],
  ['mail', 29, 6, ['platform-jvm']],
  ['user', 115, 67, ['media-domain', 'mail-domain']],
  ['content', 77, 25, ['user-domain']],
  ['audio', 15, 6, ['platform-jvm', 'content-domain']],
  ['video', 22, 10, ['media-domain', 'user-domain', 'content-domain']],
  ['offerings', 22, 7, ['user-domain', 'content-domain']],
  ['shop', 33, 11, ['user-domain', 'media-domain', 'content-domain']],
  ['adventure', 160, 23, ['user-domain', 'adventure-narrative-domain']],
  ['blog', 51, 14, ['user-domain', 'platform-lexical', 'content-domain']],
  ['calendar', 34, 11, ['user-domain', 'content-domain']],
  ['commission', 22, 6, ['user-domain', 'shop-domain']],
  ['courses', 31, 11, ['offerings-domain', 'video-domain', 'content-domain']],
  ['dashboard', 9, 4, ['user-domain']],
  ['ebook', 11, 6, ['platform-jvm', 'content-domain']],
  ['gallery', 19, 7, ['user-domain', 'content-domain']],
  ['google', 28, 36, ['user-domain', 'content-domain', 'user-rest']],
  ['group', 41, 8, ['user-domain', 'shop-domain', 'content-domain']],
  ['inquiry', 13, 5, ['user-domain', 'content-domain']],
  ['mcp', 19, 29, ['user-domain']],
  ['monitoring', 37, 11, ['user-domain']],
  ['music', 37, 22, ['user-domain', 'audio-domain', 'content-domain']],
  ['newsletter', 54, 14, ['user-domain', 'mail-domain', 'content-domain']],
  ['payments', 23, 10, ['user-domain']],
  ['profile', 25, 8, ['user-domain', 'content-domain']],
  ['schedule', 40, 20, ['user-domain', 'content-domain', 'user-rest']],
  ['support', 35, 10, ['platform-lexical', 'user-domain']],
]

const pascal = s => s.split('-').map(w => w[0].toUpperCase() + w.slice(1)).join('')
const camel = s => { const p = pascal(s); return p[0].toLowerCase() + p.slice(1) }

// module id -> { id, dir, pkg, prefix, kind, files, deps, entities, services, resources, dtos }
const modules = new Map()
function add(id, dir, pkg, prefix, kind, files, deps) {
  modules.set(id, { id, dir, pkg, prefix, kind, files, deps, entities: [], services: [], resources: [], dtos: [] })
}
add('platform-jvm', 'platform/jvm', 'stack.platform.jvm', 'Platform', 'domain', 124, [])
add('platform-lexical', 'platform/lexical', 'stack.platform.lexical', 'Lexical', 'domain', 7, ['platform-jvm'])
add('adventure-narrative-domain', 'features/adventure/narrative', 'stack.adventure.narrative', 'Narrative', 'domain', 5, ['platform-jvm'])
for (const [f, d, r, deps] of features) {
  add(`${f}-domain`, `features/${f}/domain`, `stack.${f}.domain`, pascal(f), 'domain', d, deps)
  add(`${f}-rest`, `features/${f}/rest`, `stack.${f}.rest`, pascal(f) + 'Rest', 'rest', r, [`${f}-domain`])
}
add('stack-server', 'application/backend', 'stack.server', 'Server', 'server', 58, features.map(([f]) => `${f}-rest`))

// Order: dependencies first (the declaration order above is already topological except for the narrative module).
const order = []
const seen = new Set()
function visit(id) { if (seen.has(id)) return; seen.add(id); for (const d of modules.get(id).deps) visit(d); order.push(id) }
for (const id of modules.keys()) visit(id)

// Pick deterministically from a list.
const pick = (xs, i) => xs[i % xs.length]
// The nearest dependency that has services (or entities), searching transitively.
function upstream(m, field) {
  const q = [...m.deps]
  const done = new Set()
  while (q.length) {
    const id = q.shift()
    if (done.has(id)) continue
    done.add(id)
    const u = modules.get(id)
    if (u[field].length) return u
    q.push(...u.deps)
  }
  return null
}

function write(file, text) {
  fs.mkdirSync(path.dirname(file), { recursive: true })
  fs.writeFileSync(file, text)
}

const srcDir = m => path.join(out, m.dir, 'src/main/scala', ...m.pkg.split('.'))
let classes = 0

for (const id of order) {
  const m = modules.get(id)
  const dir = srcDir(m)
  let n = m.files
  const P = m.prefix
  if (id === 'platform-jvm') {
    write(path.join(dir, 'Annotations.scala'), `package stack.platform.jvm

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.annotation.reflect

/** Marks a persistent class of the model, as a framework marks its root concept once. */
@reflect final class Entity extends StaticAnnotation

/** Marks a class the REST layer writes and reads. */
@reflect final class Dto extends StaticAnnotation
`)
    n -= 1
    classes += 2
  }
  if (m.kind === 'domain') {
    const e = Math.ceil(n * 0.5), s = Math.floor(n * 0.3), h = n - e - s
    const upE = upstream(m, 'entities'), upS = upstream(m, 'services')
    for (let i = 1; i <= e; i++) {
      const name = `${P}Entity${i}`
      const ref = i > 1 ? `${P}Entity${Math.max(1, i - 1)}` : (upE ? `${upE.pkg}.${pick(upE.entities, i)}` : null)
      write(path.join(dir, name + '.scala'), `package ${m.pkg}

import com.anjunar.scalaee.property.{ListProperty, Property}
import stack.platform.jvm.Entity

@Entity final class ${name}:
  val id        = Property(0L)
  val name      = Property("")
  val createdAt = Property(0L)
  val score     = Property(0)
  val tags      = ListProperty[String]()
${ref ? `  val parent    = Property[${ref}](null)\n` : ''}
  def label: String = name.get + "#" + id.get

  def touch(at: Long): Unit =
    createdAt.set(at)
    score.set(score.get + 1)

  def tagged(tag: String): Boolean = tags.snapshot.contains(tag)
`)
      m.entities.push(name)
      classes++
    }
    for (let i = 1; i <= s; i++) {
      const name = `${P}Service${i}`
      const scope = i % 3 === 0 ? 'Singleton' : 'ApplicationScoped'
      const imp = scope === 'Singleton' ? 'com.anjunar.scalaee.cdi.inject.Singleton' : 'com.anjunar.scalaee.cdi.context.ApplicationScoped'
      const params = []
      if (i > 1) params.push(`previous: ${P}Service${i - 1}`)
      if (upS) params.push(`upstream: ${upS.pkg}.${pick(upS.services, i)}`)
      const entity = pick(m.entities, i)
      const calls = params.map(p => p.split(':')[0]).map(p => ` + "/" + ${p}.ping()`).join('')
      write(path.join(dir, name + '.scala'), `package ${m.pkg}

import ${imp}

@${scope} class ${name}(${params.join(', ')}):
  def find(id: Long): ${entity} =
    val e = ${entity}()
    e.id.set(id)
    e.name.set("${name}-" + id)
    e

  def ping(): Int = ${i}

  def describe(id: Long): String = "${name}:" + ping() + ":" + find(id).label${calls}
`)
      m.services.push(name)
      classes++
    }
    for (let i = 1; i <= h; i++) {
      const name = `${P}Helper${i}`
      write(path.join(dir, name + '.scala'), `package ${m.pkg}

object ${name}:
  def normalize(s: String): String = s.trim.toLowerCase

  def score(xs: Seq[Int]): Int = xs.foldLeft(${i})((a, x) => a * 31 + x)

  def slug(s: String): String = normalize(s).replace(' ', '-').filter(c => c.isLetterOrDigit || c == '-')
`)
      classes++
    }
  } else if (m.kind === 'rest') {
    const r = Math.ceil(n * 0.4), d = Math.ceil(n * 0.4), h = Math.max(0, n - r - d)
    const dom = modules.get(m.deps[0])
    for (let i = 1; i <= d; i++) {
      const name = `${P}Dto${i}`
      write(path.join(dir, name + '.scala'), `package ${m.pkg}

import stack.platform.jvm.Dto

@Dto final class ${name}(val id: Long, val text: String, val tags: Seq[String]):
  def size: Int = text.length
`)
      m.dtos.push(name)
      classes++
    }
    for (let i = 1; i <= r; i++) {
      const name = `${P}Resource${i}`
      const svc = dom.services.length ? `${dom.pkg}.${pick(dom.services, i)}` : null
      const dto = pick(m.dtos, i)
      write(path.join(dir, name + '.scala'), `package ${m.pkg}

import com.anjunar.scalaee.cdi.context.RequestScoped

@RequestScoped class ${name}(${svc ? `service: ${svc}` : ''}):
  def read(id: Long): ${dto} = ${dto}(id, ${svc ? 'service.describe(id)' : '"' + name + '"'}, Seq("${name}"))

  def list(n: Int): Seq[${dto}] = (1 to n).map(i => read(i.toLong))

  def describe(id: Long): String = read(id).text
`)
      m.resources.push(name)
      classes++
    }
    for (let i = 1; i <= h; i++) {
      const name = `${P}Helper${i}`
      write(path.join(dir, name + '.scala'), `package ${m.pkg}

object ${name}:
  def page(total: Int, size: Int): Int = if size <= 0 then 0 else (total + size - 1) / size

  def query(params: Map[String, String]): String = params.toSeq.sorted.map((k, v) => k + "=" + v).mkString("&")
`)
      classes++
    }
  } else {
    // the server: services injecting the features' resources, helpers, and the program
    const s = Math.ceil((n - 1) * 0.6), h = n - 1 - s
    const rests = m.deps.map(d => modules.get(d)).filter(u => u.resources.length)
    for (let i = 1; i <= s; i++) {
      const name = `${P}Service${i}`
      const res = pick(rests, i)
      const params = [`resource: ${res.pkg}.${pick(res.resources, i)}`]
      if (i > 1) params.push(`previous: ${P}Service${i - 1}`)
      write(path.join(dir, name + '.scala'), `package ${m.pkg}

import com.anjunar.scalaee.cdi.context.ApplicationScoped

@ApplicationScoped class ${name}(${params.join(', ')}):
  def ping(): Int = ${i}

  def describe(id: Long): String = "${name}/" + resource.describe(id)${i > 1 ? ' + "/" + previous.ping()' : ''}
`)
      m.services.push(name)
      classes++
    }
    for (let i = 1; i <= h; i++) {
      const name = `${P}Helper${i}`
      write(path.join(dir, name + '.scala'), `package ${m.pkg}

object ${name}:
  def header(name: String, value: String): String = name.trim + ": " + value.trim
`)
      classes++
    }
    const all = m.services.map(s => `container.select[${s}].get.describe(7)`).join(',\n              ')
    write(path.join(dir, 'Main.scala'), `package stack.server

import com.anjunar.scalaee.cdi.context.RequestContextController
import com.anjunar.scalaee.cdi.inject.Qualifiers
import com.anjunar.scalaee.cdi.se.SeContainerInitializer
import com.anjunar.scalaee.reflection.Reflection

/** Bootstraps the container over every module's beans, \`rounds\` times in one JVM (the first is cold: class loading and
  * Reflection's registry), then calls every service of the server in one request: each its resource, the resource its
  * domain service, which pings the services it injects.
  */
object Main:
  def main(args: Array[String]): Unit =
    val rounds = args.headOption.map(_.toInt).getOrElse(5)
    val start  = System.nanoTime()
    for r <- 1 to rounds do
      val t0        = System.nanoTime()
      val container = SeContainerInitializer().initialize()
      val t1        = System.nanoTime()
      try
        val bm    = container.beanManager
        val beans = bm.getBeans(Reflection.typeOf[Any], Qualifiers.Any()).size
        val requests = container.select[RequestContextController].get
        val t2       = System.nanoTime()
        requests.activate()
        val text =
          try
            Seq(
              ${all}
            ).map(_.length).sum
          finally requests.deactivate()
        val t3 = System.nanoTime()
        println(f"round $r: initialize \${(t1 - t0) / 1e6}%.1f ms, beans $beans, every server service called in a request \${(t3 - t2) / 1e6}%.1f ms ($text chars)")
      finally container.close()
    println(f"process: \${(System.nanoTime() - start) / 1e6}%.1f ms for $rounds rounds after main started")
`)
    classes++
  }
}

// build.sbt
const lines = []
lines.push(`// Generated by scala-ee-reflection/spikes/stack-scale/generate.mjs${plain ? ' --plain' : ''}${fork ? ' --fork' : ''}${reflectionV ? ' --reflection ' + reflectionV : ''}: ${modules.size} modules, ${classes} classes.`)
lines.push(`ThisBuild / scalaVersion := "3.9.0"`)
lines.push(`ThisBuild / organization := "stack.scale"`)
lines.push(`ThisBuild / version := "0.1.0-SNAPSHOT"`)
if (fork) lines.push(`reflectionFork := true`)
lines.push('')
lines.push(`lazy val propertyDep = "com.anjunar" %% "scala-ee-property" % "${propertyV}"`)
if (plain) {
  lines.push(`lazy val apiDeps = Seq(propertyDep, "com.anjunar" %% "scala-ee-cdi-api" % "${cdiV}", "com.anjunar" %% "scala-ee-reflection-api" % "1.0.1")`)
}
lines.push('')
for (const id of order) {
  const m = modules.get(id)
  const deps = m.deps.map(camel)
  let s = `lazy val ${camel(id)} = Project("${id}", file("${m.dir}"))`
  if (!plain) s += `\n  .enablePlugins(ScalaEeCdiPlugin)\n  .settings(reflectionScope := ReflectionScope.Annotated)`
  if (deps.length) s += `\n  .dependsOn(${deps.join(', ')})`
  if (plain) s += `\n  .settings(libraryDependencies ++= apiDeps${id === 'stack-server' ? ` :+ ("com.anjunar" %% "scala-ee-cdi-runtime" % "${cdiV}")` : ''})`
  else s += `\n  .settings(libraryDependencies += propertyDep)`
  if (id === 'stack-server') {
    if (!plain) s += `\n  .settings(cdiApplication := true)`
    s += `\n  .settings(run / fork := true, Compile / mainClass := Some("stack.server.Main"))`
  }
  lines.push(s)
  lines.push('')
}
lines.push(`lazy val root = Project("stack-scale", file("."))\n  .aggregate(${order.map(camel).join(', ')})\n  .settings(publish / skip := true)`)
write(path.join(out, 'build.sbt'), lines.join('\n') + '\n')
write(path.join(out, 'project/build.properties'), 'sbt.version=2.1.2\n')
const plugins = []
if (!plain) plugins.push(`addSbtPlugin("com.anjunar" % "sbt-scala-ee-cdi" % "${cdiV}")`)
if (!plain && reflectionV) plugins.push(`addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % "${reflectionV}")`)
write(path.join(out, 'project/plugins.sbt'), plugins.join('\n') + '\n')
console.log(`${modules.size} modules, ${classes} classes${plain ? ' (plain)' : fork ? ' (fork)' : ''} in ${out}`)
console.log(`order: ${order.join(' ')}`)
