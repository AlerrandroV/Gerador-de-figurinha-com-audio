/**
 * Ponto de entrada usado pelo app Android (Node.js embutido via nodejs-mobile).
 * O nodejs-mobile oficial usa Node 18, que não expõe globalThis.crypto
 * (o Baileys precisa dele para o código de pareamento).
 */
import { webcrypto } from 'node:crypto'
import { installTextDecoderFallback } from './noIcu.js'
import { forceTmpdir } from './tmpdir.js'

if (!globalThis.crypto) globalThis.crypto = webcrypto
const tmp = process.env.TMP_DIR || process.env.TMPDIR
if (forceTmpdir(tmp)) console.log(`Pasta temporária: ${tmp}`)
if (installTextDecoderFallback()) console.log('Node.js sem ICU: usando TextDecoder compatível')

console.log(`Node.js ${process.version} (${process.arch}) iniciado, carregando o bot…`)

process.on('uncaughtException', (err) => {
  console.error('Erro não tratado:', err?.stack || err)
})
process.on('unhandledRejection', (err) => {
  console.error('Promessa rejeitada sem tratamento:', err?.stack || err)
})

const t0 = Date.now()
try {
  await import('./index.js')
  console.log(`Bot carregado em ${Date.now() - t0} ms`)
} catch (err) {
  console.error('Falha ao carregar o bot:', err?.stack || err)
  process.exit(1)
}
