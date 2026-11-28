import test from 'node:test'
import assert from 'node:assert/strict'
import { installTextDecoderFallback } from '../src/noIcu.js'

// Simula o TextDecoder de um Node compilado sem ICU
class NoIcuDecoder extends TextDecoder {
  constructor(label, options = {}) {
    if (options.fatal) {
      const err = new TypeError('"fatal" option is not supported on Node.js compiled without ICU')
      err.code = 'ERR_NO_ICU'
      throw err
    }
    super(label, options)
  }
}

test('não mexe no TextDecoder quando há ICU', () => {
  const before = globalThis.TextDecoder
  assert.equal(installTextDecoderFallback(), false)
  assert.equal(globalThis.TextDecoder, before)
})

test('sem ICU, aceita fatal e valida UTF-8', (t) => {
  const original = globalThis.TextDecoder
  t.after(() => { globalThis.TextDecoder = original })
  assert.equal(installTextDecoderFallback(NoIcuDecoder), true)

  // mesma chamada do whatsapp-rust-bridge
  const dec = new TextDecoder('utf-8', { ignoreBOM: true, fatal: true })
  assert.equal(dec.decode(), '')
  assert.equal(dec.fatal, true)
  assert.equal(dec.decode(new TextEncoder().encode('olá 🎵')), 'olá 🎵')
  const view = new Uint8Array([0, 0x61, 0x62, 0]).subarray(1, 3)
  assert.equal(dec.decode(view), 'ab')
  assert.throws(() => dec.decode(new Uint8Array([0xff, 0xfe])), { code: 'ERR_ENCODING_INVALID_ENCODED_DATA' })

  // sem fatal continua substituindo bytes inválidos
  assert.equal(new TextDecoder().decode(new Uint8Array([0xff])), '�')
  assert.equal(new TextDecoder('utf-16le').decode(new Uint8Array([0x61, 0])), 'a')
})
