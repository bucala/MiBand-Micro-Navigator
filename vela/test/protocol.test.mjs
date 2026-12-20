// Spustenie: node --experimental-default-type=module vela/test/protocol.test.mjs  (overenie, že náramok poskladá to, čo pošle Kotlin FrameChunker)
import assert from 'node:assert/strict'
import { zlib } from './_zlib.mjs'
import { b64decode, crc32, FrameAssembler, remapDrag } from '../src/common/protocol.js'

const data = new Uint8Array(2500).map((_, i) => (i * 7) & 0xff)
assert.deepEqual(b64decode(Buffer.from(data).toString('base64')), data)
assert.equal(crc32(data), zlib.crc32(data) >>> 0)

const a = new FrameAssembler()
const n = 3, size = 1000
a.begin({ id: 5, n, len: data.length, crc: crc32(data), w: 192, h: 318, fmt: 'jpg' })
a.chunk({ id: 5, i: 0, d: Buffer.from(data.subarray(0, 1000)).toString('base64') })
a.chunk({ id: 5, i: 2, d: Buffer.from(data.subarray(2000)).toString('base64') })
assert.deepEqual(a.end({ id: 5 }).missing, [1])
a.chunk({ id: 5, i: 1, d: Buffer.from(data.subarray(size, 2 * size)).toString('base64') })
const r = a.end({ id: 5 })
assert.ok(r.ok); assert.deepEqual(r.bytes, data)

// ťah prsta smerom nadol na portrait displeji (dY>0) = doprava v landscape pohľade otočenom o 90°
assert.deepEqual(remapDrag(0, 40, 90), { dx: 40, dy: -0 })
console.log('vela protocol: OK')
