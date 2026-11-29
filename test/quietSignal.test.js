import test from 'node:test'
import assert from 'node:assert/strict'

test('não deixa chaves da libsignal irem para o log', async (t) => {
  const out = []
  const originals = {}
  for (const l of ['info', 'warn', 'log']) {
    originals[l] = console[l]
    console[l] = (...a) => out.push([l, ...a])
  }
  t.after(() => Object.assign(console, originals))
  await import('../src/quietSignal.js')
  const session = { privKey: Buffer.from('segredo') }
  console.info('Closing session:', session)
  console.warn('Closing open session in favor of incoming prekey bundle', session)
  console.log('outra coisa', { a: 1 })
  assert.deepEqual(out, [
    ['warn', 'Closing open session in favor of incoming prekey bundle'],
    ['log', 'outra coisa', { a: 1 }]
  ])
})
