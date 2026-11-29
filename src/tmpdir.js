/**
 * No Android não existe /tmp, mas o Node do nodejs-mobile devolve '/tmp' em
 * os.tmpdir() mesmo com TMPDIR definido. O Baileys grava ali a mídia criptografada
 * antes de enviar, então apontamos os.tmpdir() para a pasta temporária do app.
 */
import { mkdirSync } from 'node:fs'
import os from 'node:os'
import { syncBuiltinESMExports } from 'node:module'

export function forceTmpdir (dir) {
  if (!dir || os.tmpdir() === dir) return false
  mkdirSync(dir, { recursive: true })
  os.tmpdir = () => dir
  // atualiza também quem usa `import { tmpdir } from 'os'`
  syncBuiltinESMExports()
  return true
}
