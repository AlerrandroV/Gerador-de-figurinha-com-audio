/**
 * Envio de figurinhas (com ou sem áudio) via Baileys.
 *
 * O WhatsApp ainda não documentou o formato das "figurinhas com som" e o
 * Baileys não tem esses campos no WAProto. Pelo que a comunidade levantou
 * (engenharia reversa do app, nov/2026), o áudio vai como um AudioMessage
 * dentro do StickerMessage (campo 26), e o app envia isso embrulhado em
 * Message.audioStickerMessage (campo 134, um FutureProofMessage):
 *
 *   Message
 *    └─ 134 audioStickerMessage (FutureProofMessage)
 *         └─ 1 message (Message)
 *              └─ 26 stickerMessage (StickerMessage)
 *                   └─ 26 audioMessage (AudioMessage)
 *
 * Como não dá para declarar esses campos sem alterar o node_modules, este
 * módulo envolve proto.Message.encode: quando o stickerMessage carrega o
 * marcador AUDIO, ele é codificado à mão no formato acima. O stickerMessage
 * continua no objeto da mensagem só para o Baileys colocar mediatype="sticker"
 * no stanza; ele não é serializado no formato "wrapped".
 *
 * SOUND_STICKER_FORMAT=flat (ou o ajuste no painel) envia a variante sem o campo 134
 * (Message.stickerMessage.audioMessage), caso a outra pare de funcionar.
 */
import { generateWAMessageFromContent, prepareWAMessageMedia, proto } from '@whiskeysockets/baileys'
import { config } from './config.js'

export const AUDIO = Symbol.for('figurinha-com-audio.audio')

const FIELD_STICKER = 26 // Message.stickerMessage
const FIELD_STICKER_AUDIO = 26 // StickerMessage.audioMessage
const FIELD_AUDIO_STICKER = 134 // Message.audioStickerMessage
const FIELD_FUTURE_PROOF_MESSAGE = 1 // FutureProofMessage.message

const tag = field => (field << 3) | 2 // wire type 2 = length-delimited

function varint (n) {
  const out = []
  while (n > 0x7f) { out.push((n & 0x7f) | 0x80); n >>>= 7 }
  out.push(n)
  return Buffer.from(out)
}

/** Codifica um campo length-delimited (tag + tamanho + bytes). */
export function lenField (field, bytes) {
  return Buffer.concat([varint(tag(field)), varint(bytes.length), bytes])
}

/** Bytes de um StickerMessage com o AudioMessage anexado no campo 26. */
export function encodeStickerWithAudio (stickerMessage, audioMessage) {
  const sticker = proto.Message.StickerMessage.encode(stickerMessage).finish()
  const audio = proto.Message.AudioMessage.encode(audioMessage).finish()
  return Buffer.concat([sticker, lenField(FIELD_STICKER_AUDIO, audio)])
}

let installed = false

/** Instala (uma vez) o wrapper em proto.Message.encode. */
export function installSoundStickerEncoder () {
  if (installed) return
  installed = true
  const original = proto.Message.encode

  proto.Message.encode = function encode (message, writer) {
    const audio = message?.stickerMessage?.[AUDIO]
    if (!audio) return original.call(this, message, writer)

    const { stickerMessage, ...rest } = message
    const stickerBytes = encodeStickerWithAudio(stickerMessage, audio)
    const w = original.call(this, rest, writer)

    if (config.soundStickerFormat === 'flat') {
      w.uint32(tag(FIELD_STICKER)).bytes(stickerBytes)
    } else {
      const inner = lenField(FIELD_STICKER, stickerBytes) // Message { stickerMessage }
      w.uint32(tag(FIELD_AUDIO_STICKER)).bytes(lenField(FIELD_FUTURE_PROOF_MESSAGE, inner))
    }
    return w
  }
}

/**
 * Faz upload e envia uma figurinha.
 * @param {import('@whiskeysockets/baileys').WASocket} sock
 * @param {string} jid
 * @param {{ webp: Buffer, animated: boolean, audio?: { buffer: Buffer, seconds: number, waveform?: Uint8Array }, quoted?: any }} opts
 */
export async function sendSticker (sock, jid, { webp, animated, audio, quoted }) {
  installSoundStickerEncoder()
  const uploadOpts = { upload: sock.waUploadToServer, mediaUploadTimeoutMs: 120_000 }

  const { stickerMessage } = await prepareWAMessageMedia({ sticker: webp }, uploadOpts)
  stickerMessage.isAnimated = animated
  stickerMessage.width = 512
  stickerMessage.height = 512

  const msg = generateWAMessageFromContent(jid, { stickerMessage }, { userJid: sock.user.id, quoted })

  if (audio) {
    const { audioMessage } = await prepareWAMessageMedia({
      audio: audio.buffer,
      mimetype: 'audio/ogg; codecs=opus',
      seconds: audio.seconds,
      ptt: config.audioPtt,
      waveform: audio.waveform
    }, uploadOpts)
    msg.message.stickerMessage[AUDIO] = audioMessage
  }

  await sock.relayMessage(jid, msg.message, { messageId: msg.key.id })
  return msg
}
