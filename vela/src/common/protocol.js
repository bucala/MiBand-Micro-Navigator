/**
 * MBN protokol v1 – strana náramku (pozri docs/PROTOCOL.md).
 * Čisté JS bez závislostí na @system.* → testovateľné v Node (vela/test/protocol.test.js).
 */

const B64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'
const B64_LUT = (() => {
  const t = new Uint8Array(128).fill(255)
  for (let i = 0; i < B64.length; i++) t[B64.charCodeAt(i)] = i
  return t
})()

/** Base64 → Uint8Array (na náramku nemusí byť atob/Buffer). */
export function b64decode(s) {
  let len = s.length
  while (len > 0 && s.charCodeAt(len - 1) === 61 /* = */) len--
  const out = new Uint8Array((len * 3) >> 2)
  let o = 0, acc = 0, bits = 0
  for (let i = 0; i < len; i++) {
    const v = B64_LUT[s.charCodeAt(i)]
    if (v === 255) continue
    acc = (acc << 6) | v
    bits += 6
    if (bits >= 8) {
      bits -= 8
      out[o++] = (acc >> bits) & 0xff
    }
  }
  return o === out.length ? out : out.subarray(0, o)
}

let CRC_TABLE = null
export function crc32(bytes) {
  if (!CRC_TABLE) {
    CRC_TABLE = new Int32Array(256)
    for (let n = 0; n < 256; n++) {
      let c = n
      for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1
      CRC_TABLE[n] = c
    }
  }
  let crc = -1
  for (let i = 0; i < bytes.length; i++) crc = CRC_TABLE[(crc ^ bytes[i]) & 0xff] ^ (crc >>> 8)
  return (crc ^ -1) >>> 0
}

/** Skladanie obrázka z fb / fc / fe správ. Vždy drží len jeden (najnovší) snímok. */
export class FrameAssembler {
  constructor() { this.cur = null }

  begin(m) {
    // novší snímok zahodí rozpracovaný starší
    this.cur = { id: m.id, n: m.n, len: m.len, crc: m.crc, w: m.w, h: m.h, fmt: m.fmt, parts: new Array(m.n), got: 0 }
  }

  chunk(m) {
    const c = this.cur
    if (!c || c.id !== m.id || c.parts[m.i]) return
    c.parts[m.i] = b64decode(m.d)
    c.got++
  }

  /** @returns {{ok:boolean, id:number, bytes?:Uint8Array, missing?:number[], meta?:object}} */
  end(m) {
    const c = this.cur
    if (!c || c.id !== m.id) return { ok: false, id: m.id, missing: [] }
    if (c.got < c.n) {
      const missing = []
      for (let i = 0; i < c.n; i++) if (!c.parts[i]) missing.push(i)
      return { ok: false, id: c.id, missing }
    }
    const bytes = new Uint8Array(c.len)
    let o = 0
    for (const p of c.parts) { bytes.set(p, o); o += p.length }
    this.cur = null
    if (o !== c.len || (c.crc !== undefined && crc32(bytes) !== c.crc)) return { ok: false, id: c.id, missing: [] }
    return { ok: true, id: c.id, bytes, meta: { w: c.w, h: c.h, fmt: c.fmt } }
  }
}

/**
 * Prepočet ťahu prsta z fyzických (portrait) súradníc displeja do súradníc
 * landscape pohľadu, ktorý je otočený o `rot` stupňov v smere hodinových ručičiek.
 * Telefón dostane posun tak, ako ho vidí používateľ.
 */
export function remapDrag(dX, dY, rot) {
  switch (((rot % 360) + 360) % 360) {
    case 90: return { dx: dY, dy: -dX }
    case 270: return { dx: -dY, dy: dX }
    case 180: return { dx: -dX, dy: -dY }
    default: return { dx: dX, dy: dY }
  }
}

let seq = 0
export function msg(t, fields) {
  return Object.assign({ v: 1, t, s: ++seq }, fields || {})
}
