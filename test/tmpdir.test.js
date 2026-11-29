import test from 'node:test'
import assert from 'node:assert/strict'
import { mkdtempSync, rmSync } from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { syncBuiltinESMExports } from 'node:module'
import { forceTmpdir } from '../src/tmpdir.js'

test('os.tmpdir() aponta para a pasta do app, inclusive em imports nomeados', async (t) => {
  const original = os.tmpdir
  const base = mkdtempSync(path.join(original(), 'fig-tmp-'))
  const dir = path.join(base, 'bot-tmp')
  t.after(() => { os.tmpdir = original; syncBuiltinESMExports(); rmSync(base, { recursive: true, force: true }) })

  assert.equal(forceTmpdir(dir), true)
  const { tmpdir } = await import('os') // como o Baileys importa
  assert.equal(tmpdir(), dir)
  assert.equal(forceTmpdir(dir), false)
})
