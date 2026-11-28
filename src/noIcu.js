/**
 * O Node.js do nodejs-mobile é compilado sem ICU. Nele, `new TextDecoder(..., { fatal: true })`
 * lança ERR_NO_ICU, e o whatsapp-rust-bridge (usado pelo Baileys) faz exatamente isso ao carregar.
 * Aqui trocamos o TextDecoder global por uma versão que aceita `fatal` e valida o UTF-8 com
 * buffer.isUtf8 (que não depende de ICU).
 */
import { isUtf8 } from 'node:buffer'

export function installTextDecoderFallback(Native = globalThis.TextDecoder) {
  try {
    new Native('utf-8', { fatal: true })
    return false
  } catch (err) {
    if (err?.code !== 'ERR_NO_ICU') throw err
  }

  class TextDecoderNoIcu extends Native {
    #fatal

    constructor(label = 'utf-8', options = {}) {
      const { fatal, ...rest } = options ?? {}
      super(label, rest)
      this.#fatal = Boolean(fatal)
    }

    get fatal() {
      return this.#fatal
    }

    decode(input, options) {
      if (this.#fatal && input != null && !options?.stream && this.encoding === 'utf-8') {
        const bytes = ArrayBuffer.isView(input)
          ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength)
          : new Uint8Array(input)
        if (!isUtf8(bytes)) {
          const err = new TypeError('The encoded data was not valid for encoding utf-8')
          err.code = 'ERR_ENCODING_INVALID_ENCODED_DATA'
          throw err
        }
      }
      return super.decode(input, options)
    }
  }

  globalThis.TextDecoder = TextDecoderNoIcu
  return true
}
