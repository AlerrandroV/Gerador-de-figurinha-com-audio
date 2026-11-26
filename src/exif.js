import { randomUUID } from 'node:crypto'
import webp from 'node-webpmux'
import { config } from './config.js'

/** Monta o bloco EXIF que o WhatsApp lê para mostrar nome do pacote/autor. */
function buildExif () {
  const json = Buffer.from(JSON.stringify({
    'sticker-pack-id': randomUUID(),
    'sticker-pack-name': config.packName,
    'sticker-pack-publisher': config.packAuthor,
    emojis: ['🔊']
  }), 'utf8')
  const header = Buffer.from([
    0x49, 0x49, 0x2a, 0x00, 0x08, 0x00, 0x00, 0x00,
    0x01, 0x00, 0x41, 0x57, 0x07, 0x00, 0x00, 0x00,
    0x00, 0x00, 0x16, 0x00, 0x00, 0x00
  ])
  header.writeUInt32LE(json.length, 14)
  return Buffer.concat([header, json])
}

/** Adiciona os metadados ao webp. Se falhar, devolve o original. */
export async function addExif (buffer) {
  try {
    const img = new webp.Image()
    await img.load(buffer)
    img.exif = buildExif()
    return await img.save(null)
  } catch {
    return buffer
  }
}

/** Indica se um webp é animado. */
export async function isAnimatedWebp (buffer) {
  try {
    const img = new webp.Image()
    await img.load(buffer)
    return !!img.hasAnim
  } catch {
    return false
  }
}
