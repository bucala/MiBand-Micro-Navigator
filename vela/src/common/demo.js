/**
 * Demo režim: keď náramok nemá spojenie s telefónom (emulátor, prvé testy), prehráva
 * vymyslenú túru v rovnakom formáte, aký posiela telefón (`nav` pakety, docs/PROTOCOL.md).
 * UI sa tak dá odladiť bez telefónu. Čisté JS bez @system modulov → testovateľné v Node.
 */

export const DEMO_STEP_MS = 2500
/** Ako dlho po štarte čakať na telefón, kým sa zapne demo. */
export const DEMO_START_DELAY_MS = 4000

/** Ukážkové mapy (už otočené pre náramok, 192×319) – posun prstom medzi nimi prepína. */
export const DEMO_MAPS = [
  '/common/demo/map0.jpg',
  '/common/demo/map1.jpg',
  '/common/demo/map2.jpg',
]

// Všetky smery, ktoré vie telefón poslať (TurnDir.wire v Kotline) + mimo trasy + cieľ.
export const DEMO_SCRIPT = [
  { m: 'arrow', dir: 'straight', dist: '1,2 km', st: 'Hrebeňová trasa', rem: '8,4 km', eta: '14:35' },
  { m: 'arrow', dir: 'slight_left', dist: '200 m', st: 'Pod Chopkom', rem: '7,9 km', eta: '14:34', vib: true },
  { m: 'arrow', dir: 'slight_left', dist: '50 m', st: 'Pod Chopkom', rem: '7,7 km', eta: '14:34', vib: true },
  { m: 'arrow', dir: 'left', dist: '350 m', st: 'Lesná cesta', rem: '7,2 km', eta: '14:33' },
  { m: 'arrow', dir: 'sharp_right', dist: '120 m', st: 'Serpentíny', rem: '6,8 km', eta: '14:33' },
  { m: 'map', dir: 'right', dist: '80 m', st: 'Chata pod Kosodrevinou', rem: '6,1 km', eta: '14:32' },
  { m: 'map', dir: 'straight', dist: '600 m', st: 'Chata pod Kosodrevinou', rem: '5,5 km', eta: '14:31' },
  { m: 'arrow', dir: 'roundabout', dist: '150 m', st: '2. výjazd', rem: '4,9 km', eta: '14:30' },
  { m: 'arrow', dir: 'sharp_left', dist: '40 m', st: 'Zjazdovka', rem: '4,1 km', eta: '14:29', vib: true },
  { m: 'arrow', dir: 'off', dist: '', st: 'Vráť sa na trasu', rem: '4,1 km', eta: '14:31', off: true, vib: true },
  { m: 'arrow', dir: 'uturn', dist: '30 m', st: 'Otoč sa', rem: '4,2 km', eta: '14:31' },
  { m: 'arrow', dir: 'slight_right', dist: '900 m', st: 'Turistický chodník', rem: '3,0 km', eta: '14:28' },
  { m: 'arrow', dir: 'arrive', dist: '20 m', st: 'Cieľ: Chopok', rem: '20 m', eta: '14:20', vib: true },
]

export class DemoPlayer {
  constructor(script) {
    this.script = script || DEMO_SCRIPT
    this.i = -1
    this.mapIdx = 0
  }

  /** Ďalší `nav` paket (dokola). */
  next() {
    this.i = (this.i + 1) % this.script.length
    return Object.assign({ v: 1, t: 'nav', demo: true }, this.script[this.i])
  }

  /**
   * Posun prstom v mape (dx v landscape pohľade): ťah doprava = pozeráme viac doľava.
   * Výrezy: map2 = vľavo, map0 = stred (poloha), map1 = vpravo.
   */
  pan(dx) {
    if (dx === 0) return DEMO_MAPS[this.mapIdx]
    const order = [2, 0, 1]
    let k = order.indexOf(this.mapIdx) + (dx > 0 ? -1 : 1)
    k = Math.max(0, Math.min(order.length - 1, k))
    this.mapIdx = order[k]
    return DEMO_MAPS[this.mapIdx]
  }

  recenter() {
    this.mapIdx = 0
    return DEMO_MAPS[0]
  }

  map() { return DEMO_MAPS[this.mapIdx] }
}
