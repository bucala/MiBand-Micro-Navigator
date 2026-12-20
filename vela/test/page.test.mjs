// Spustenie: node --experimental-default-type=module vela/test/page.test.mjs
// Testuje logiku stránky pages/index/index.ux mimo náramku: <script> sa vytiahne z .ux,
// @system moduly sa nahradia atrapami a čas beží na falošných hodinách.
import assert from 'node:assert/strict'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { DEMO_SCRIPT, DEMO_MAPS, DEMO_STEP_MS, DEMO_START_DELAY_MS, DemoPlayer } from '../src/common/demo.js'

const here = path.dirname(fileURLToPath(import.meta.url))
const src = path.join(here, '..', 'src')

// ---------- demo.js ----------
const arrows = new Set(fs.readdirSync(path.join(src, 'common/arrows')).map((f) => f.replace('.png', '')))
for (const s of DEMO_SCRIPT) {
  assert.ok(arrows.has(s.dir), 'chýba šípka ' + s.dir)
  assert.ok(s.m === 'arrow' || s.m === 'map')
}
// pokryté všetky smery, ktoré má telefón (TurnDir) + off
for (const d of ['straight', 'slight_left', 'left', 'sharp_left', 'slight_right', 'right', 'sharp_right', 'uturn', 'arrive', 'roundabout', 'off']) {
  assert.ok(DEMO_SCRIPT.some((s) => s.dir === d), 'demo neukáže ' + d)
}
assert.ok(DEMO_SCRIPT.some((s) => s.off) && DEMO_SCRIPT.some((s) => s.m === 'map'))

function jpegSize(buf) { // rozmery z SOF0/SOF2
  for (let i = 2; i < buf.length;) {
    const marker = buf[i + 1], len = buf.readUInt16BE(i + 2)
    if (marker === 0xc0 || marker === 0xc2) return { h: buf.readUInt16BE(i + 5), w: buf.readUInt16BE(i + 7) }
    i += 2 + len
  }
}
for (const m of DEMO_MAPS) {
  const b = fs.readFileSync(path.join(src, m))
  assert.deepEqual(jpegSize(b), { w: 192, h: 319 }, m)          // rovnaký formát ako z telefónu
  assert.ok(b.length <= 12 * 1024, m + ' > 12 KB')             // cieľ pre BLE prenos
}
const pl = new DemoPlayer()
assert.equal(pl.map(), DEMO_MAPS[0])
assert.equal(pl.pan(40), DEMO_MAPS[2]); assert.equal(pl.pan(40), DEMO_MAPS[2])   // na okraji ostane
assert.equal(pl.pan(-40), DEMO_MAPS[0]); assert.equal(pl.pan(-40), DEMO_MAPS[1])
assert.equal(pl.recenter(), DEMO_MAPS[0])
for (let i = 0; i < DEMO_SCRIPT.length; i++) pl.next()
assert.equal(pl.next().dir, DEMO_SCRIPT[0].dir) // ide dokola

// ---------- stránka index.ux ----------
let now = 1000
const timers = []
let tid = 0
globalThis.Date.now = () => now
globalThis.setTimeout = (fn, ms) => { timers.push({ id: ++tid, at: now + ms, fn }); return tid }
globalThis.setInterval = (fn, ms) => { timers.push({ id: ++tid, at: now + ms, fn, every: ms }); return tid }
globalThis.clearTimeout = globalThis.clearInterval = (id) => {
  const i = timers.findIndex((t) => t.id === id); if (i >= 0) timers.splice(i, 1)
}
function advance(ms) {
  const end = now + ms
  for (;;) {
    timers.sort((a, b) => a.at - b.at)
    const t = timers[0]
    if (!t || t.at > end) break
    now = t.at
    if (t.every) t.at += t.every; else timers.shift()
    t.fn()
  }
  now = end
}

const sent = [], vibs = []
const conn = { send: (o) => sent.push(JSON.parse(o.data)), getReadyState: (o) => o.success({ status: 0 }) }
globalThis.__mocks = {
  interconnect: { instance: () => conn },
  file: { writeArrayBuffer: (o) => o.success() },
  vibrator: { vibrate: (o) => vibs.push(o.mode) },
  device: { getInfo: (o) => o.success({ screenWidth: 192, screenHeight: 490 }) },
  brightness: { setKeepScreenOn: () => {} },
}

const ux = fs.readFileSync(path.join(src, 'pages/index/index.ux'), 'utf8')
let script = ux.match(/<script>([\s\S]*?)<\/script>/)[1]
script = script
  .replace(/import (\w+) from '@system\.(\w+)'/g, (_, name, mod) => `const ${name} = globalThis.__mocks.${mod}`)
  .replace(/from '\.\.\/\.\.\/common\/([\w.]+)'/g, (_, f) => `from '${pathToFileURL(path.join(src, 'common', f)).href}'`)
const tmp = path.join(os.tmpdir(), 'mbn-index-' + process.pid + '.mjs')
fs.writeFileSync(tmp, script)
const def = (await import(pathToFileURL(tmp).href)).default
fs.unlinkSync(tmp)

const page = Object.assign({}, def, def.private)
delete page.private

page.onInit()
page.onShow()
assert.equal(page.demo, false)
advance(DEMO_START_DELAY_MS - 1)
assert.equal(page.demo, false, 'demo sa nemá zapnúť skôr')
advance(1)
assert.equal(page.demo, true, 'bez telefónu sa zapne demo')
assert.equal(page.dir, DEMO_SCRIPT[0].dir); assert.equal(page.dist, DEMO_SCRIPT[0].dist)

// prejde celý scenár: šípky, mapa (s ukážkovou mapou), mimo trasy, vibrácie
const seen = new Set(); let sawMap = false, sawOff = false
for (let i = 1; i < DEMO_SCRIPT.length; i++) {
  advance(DEMO_STEP_MS)
  seen.add(page.dir)
  assert.equal(page.mode, DEMO_SCRIPT[i].m)
  if (page.mode === 'map') { sawMap = true; assert.ok(DEMO_MAPS.includes(page.mapSrc), 'mapa v deme') }
  if (page.off) sawOff = true
}
assert.ok(sawMap && sawOff && seen.has('arrive') && seen.has('roundabout'))
assert.ok(vibs.includes('long') && vibs.includes('short'))

// gesto: swipe hore v šípkovom režime → mapa; demo 10 s nemení režim
advance(DEMO_STEP_MS) // znova začiatok scenára (arrow)
assert.equal(page.mode, 'arrow')
page.onTouchStart({ touches: [{ clientX: 96, clientY: 400 }] })
page.onTouchEnd({ changedTouches: [{ clientX: 96, clientY: 200 }] })
assert.equal(page.mode, 'map'); assert.equal(page.mapSrc, DEMO_MAPS[0])
advance(DEMO_STEP_MS)
assert.equal(page.mode, 'map', 'demo nesmie prepnúť režim hneď po geste')

// ťah prstom v mape → iný výrez (bez posielania do telefónu)
const before = sent.length
page.onTouchStart({ touches: [{ clientX: 96, clientY: 200 }] })
page.onTouchEnd({ changedTouches: [{ clientX: 96, clientY: 260 }] }) // nadol = doprava v landscape
assert.equal(page.mapSrc, DEMO_MAPS[2])
assert.equal(sent.filter((m) => m.t === 'pan').length, sent.slice(0, before).filter((m) => m.t === 'pan').length)
// dvojklik → späť na polohu
page.onTap(); now += 100; page.onTap()
assert.equal(page.mapSrc, DEMO_MAPS[0])

// skryté → demo stojí; znova zobrazené → beží
page.onHide()
const dirHidden = page.dir; advance(DEMO_STEP_MS * 3); assert.equal(page.dir, dirHidden)
page.onShow(); advance(DEMO_STEP_MS * 3)

// pripojí sa telefón → demo končí, skutočné dáta majú prednosť
conn.onopen()
assert.equal(page.demo, false); assert.equal(page.linkOk, true); assert.equal(page.mapSrc, '')
assert.ok(sent.some((m) => m.t === 'hi'))
conn.onmessage({ data: JSON.stringify({ v: 1, t: 'nav', m: 'arrow', dir: 'left', dist: '80 m', st: 'Hlavná' }) })
advance(DEMO_STEP_MS * 5)
assert.equal(page.dir, 'left'); assert.equal(page.dist, '80 m')

// zvýraznenie vzdialenosti: blízky manéver žltý, cieľ zelený, ďaleký/mimo trasy neutrálny
conn.onmessage({ data: JSON.stringify({ v: 1, t: 'nav', dir: 'left', dist: '30 m' }) })
assert.equal(page.near, true); assert.equal(page.arrived, false)
conn.onmessage({ data: JSON.stringify({ v: 1, t: 'nav', dir: 'straight', dist: '1,2 km' }) })
assert.equal(page.near, false)
conn.onmessage({ data: JSON.stringify({ v: 1, t: 'nav', dir: 'left', dist: '120 m' }) })
assert.equal(page.near, false, '120 m ešte nie je blízko')
conn.onmessage({ data: JSON.stringify({ v: 1, t: 'nav', dir: 'arrive', dist: '10 m' }) })
assert.equal(page.arrived, true); assert.equal(page.near, false)
conn.onmessage({ data: JSON.stringify({ v: 1, t: 'nav', dir: 'left', dist: '20 m', off: true }) })
assert.equal(page.near, false, 'mimo trasy nie je near'); assert.equal(page.arrived, false)

// ak telefón pošle dáta skôr, než sa demo zapne, demo sa nespustí
const p2 = Object.assign({}, def, def.private)
p2.onInit()
conn.onmessage({ data: JSON.stringify({ v: 1, t: 'nav', m: 'arrow', dir: 'right', dist: '1 km' }) })
conn.onopen()
advance(DEMO_START_DELAY_MS * 2)
assert.equal(p2.demo, false)

// demo beží a príde nav bez onopen (spojenie bolo otvorené už pred stránkou) → demo končí
const p3 = Object.assign({}, def, def.private)
p3.onInit(); advance(DEMO_START_DELAY_MS + 1)
assert.equal(p3.demo, true)
conn.onmessage({ data: JSON.stringify({ v: 1, t: 'nav', m: 'arrow', dir: 'uturn', dist: '5 m' }) })
assert.equal(p3.demo, false)
advance(DEMO_STEP_MS * 3)
assert.equal(p3.dir, 'uturn', 'demo nesmie prepísať skutočné dáta')

// emulátor bez interconnectu: instance() hodí výnimku → stránka žije a demo aj tak naskočí
const realInstance = globalThis.__mocks.interconnect.instance
globalThis.__mocks.interconnect.instance = () => { throw new Error('not supported') }
const origErr = console.error; console.error = () => {}
const p4 = Object.assign({}, def, def.private)
p4.onInit(); p4.onShow()
advance(DEMO_START_DELAY_MS + 1)
assert.equal(p4.demo, true, 'demo musí bežať aj bez interconnectu')
p4.onTouchStart({ touches: [{ clientX: 96, clientY: 400 }] })
p4.onTouchEnd({ changedTouches: [{ clientX: 96, clientY: 200 }] }) // swipe hore bez spojenia nesmie spadnúť
assert.equal(p4.mode, 'map')
p4.onHide()
console.error = origErr
globalThis.__mocks.interconnect.instance = realInstance

page.onDestroy(); p2.onDestroy(); p3.onDestroy(); p4.onDestroy()
console.log('vela page + demo: OK')
