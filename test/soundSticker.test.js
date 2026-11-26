import assert from 'node:assert/strict'
import { test } from 'node:test'
import { proto } from '@whiskeysockets/baileys'

process.env.SOUND_STICKER_FORMAT = 'wrapped'
const { AUDIO, installSoundStickerEncoder } = await import('../src/soundSticker.js')
installSoundStickerEncoder()

/** Lê um campo length-delimited de uma mensagem protobuf. */
function getField (buf, field) {
  let i = 0
  const varint = () => { let n = 0; let s = 0; let b; do { b = buf[i++]; n += (b & 0x7f) * 2 ** s; s += 7 } while (b & 0x80); return n }
  while (i < buf.length) {
    const key = varint(); const f = Math.floor(key / 8); const wt = key & 7
    if (wt === 0) varint()
    else if (wt === 2) { const len = varint(); const val = buf.subarray(i, i + len); i += len; if (f === field) return val }
    else if (wt === 1) i += 8
    else if (wt === 5) i += 4
    else throw new Error('wire type ' + wt)
  }
  return null
}

const sticker = () => proto.Message.StickerMessage.create({
  url: 'https://mmg.whatsapp.net/x', mimetype: 'image/webp', isAnimated: true, width: 512, height: 512
})
const audio = proto.Message.AudioMessage.create({ url: 'https://mmg.whatsapp.net/a', mimetype: 'audio/ogg; codecs=opus', seconds: 4 })

test('mensagem sem áudio é codificada normalmente', () => {
  const msg = proto.Message.create({ stickerMessage: sticker() })
  const decoded = proto.Message.decode(proto.Message.encode(msg).finish())
  assert.equal(decoded.stickerMessage.url, 'https://mmg.whatsapp.net/x')
})

test('figurinha com áudio vai em audioStickerMessage(134).message.stickerMessage.audioMessage(26)', () => {
  const s = sticker(); s[AUDIO] = audio
  const msg = { stickerMessage: s, messageContextInfo: { messageSecret: Buffer.alloc(32, 1) } }
  const bytes = Buffer.from(proto.Message.encode(msg).finish())

  // stickerMessage não aparece no nível de cima
  assert.equal(getField(bytes, 26), null)
  assert.ok(getField(bytes, 35), 'messageContextInfo preservado')
  assert.equal(bytes[bytes.indexOf(Buffer.from([0xb2, 0x08]))], 0xb2)

  const futureProof = getField(bytes, 134)
  const inner = getField(futureProof, 1)
  const stickerBytes = getField(inner, 26)
  const decodedSticker = proto.Message.StickerMessage.decode(stickerBytes)
  assert.equal(decodedSticker.url, 'https://mmg.whatsapp.net/x')
  assert.equal(decodedSticker.isAnimated, true)
  const decodedAudio = proto.Message.AudioMessage.decode(getField(stickerBytes, 26))
  assert.equal(decodedAudio.seconds, 4)
  assert.equal(decodedAudio.mimetype, 'audio/ogg; codecs=opus')
})

test('funciona aninhado (deviceSentMessage para os próprios aparelhos)', () => {
  const s = sticker(); s[AUDIO] = audio
  const bytes = Buffer.from(proto.Message.encode({ deviceSentMessage: { destinationJid: 'x@s.whatsapp.net', message: { stickerMessage: s } } }).finish())
  const dsm = getField(bytes, 31)
  const inner = getField(dsm, 2)
  assert.ok(getField(inner, 134), 'campo 134 dentro do deviceSentMessage')
})
