/**
 * Ponto de entrada usado pelo app Android (Node.js embutido via nodejs-mobile).
 * O nodejs-mobile oficial usa Node 18, que não expõe globalThis.crypto
 * (o Baileys precisa dele para o código de pareamento).
 */
import { webcrypto } from 'node:crypto'

if (!globalThis.crypto) globalThis.crypto = webcrypto

await import('./index.js')
