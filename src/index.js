import './quietSignal.js'
import makeWASocket, {
  Browsers,
  DisconnectReason,
  fetchLatestBaileysVersion,
  makeCacheableSignalKeyStore,
  useMultiFileAuthState
} from '@whiskeysockets/baileys'
import { rm } from 'node:fs/promises'
import pino from 'pino'
import qrcode from 'qrcode-terminal'
import { startAdmin } from './admin.js'
import { config } from './config.js'
import { handleMessage } from './handler.js'
import { getSent, markOwn } from './sentCache.js'
import { installSoundStickerEncoder } from './soundSticker.js'
import { logBuffer, state } from './state.js'

const logger = pino(
  { level: config.logLevel },
  pino.multistream([{ stream: process.stdout }, { stream: logBuffer }])
)
const baileysLogger = logger.child({ module: 'baileys' })
baileysLogger.level = config.logLevel === 'debug' ? 'debug' : 'warn'

installSoundStickerEncoder()

let sock
let generation = 0

async function start () {
  const gen = ++generation
  state.connection = 'connecting'
  state.qr = null
  const { state: auth, saveCreds } = await useMultiFileAuthState(config.authDir)
  const { version } = await fetchLatestBaileysVersion().catch(() => ({ version: undefined }))

  sock = makeWASocket({
    version,
    logger: baileysLogger,
    auth: { creds: auth.creds, keys: makeCacheableSignalKeyStore(auth.keys, baileysLogger) },
    browser: Browsers.ubuntu('Chrome'),
    markOnlineOnConnect: false,
    syncFullHistory: false,
    getMessage: async key => getSent(key.id)
  })
  sock.logger = logger
  state.sock = sock
  const current = sock
  // Marca tudo que o bot envia, para o handler nunca responder às próprias mensagens
  const sendMessage = current.sendMessage.bind(current)
  current.sendMessage = async (...args) => {
    const sent = await sendMessage(...args)
    markOwn(sent)
    return sent
  }

  current.ev.on('creds.update', saveCreds)

  let pairingRequested = false
  current.ev.on('connection.update', async ({ connection, lastDisconnect, qr }) => {
    if (gen !== generation) return
    if (qr) {
      state.connection = 'qr'
      state.qr = qr
      if (config.pairingNumber && !auth.creds.registered) {
        if (!pairingRequested) {
          pairingRequested = true
          const code = await current.requestPairingCode(config.pairingNumber)
          state.pairingCode = code
          logger.info(`Código de pareamento: ${code}  (WhatsApp > Aparelhos conectados > Conectar com número de telefone)`)
        }
      } else if (process.stdout.isTTY) {
        logger.info('Escaneie o QR code abaixo em WhatsApp > Aparelhos conectados:')
        qrcode.generate(qr, { small: true })
      } else {
        logger.info('QR code novo disponível (escaneie pelo painel ou rode em um terminal)')
      }
    }
    if (connection === 'open') {
      state.connection = 'open'
      state.qr = null
      state.pairingCode = null
      state.connectedAt = Date.now()
      state.me = { id: current.user?.id?.split(':')[0], name: current.user?.name || null }
      logger.info('✅ Bot conectado!')
    }
    if (connection === 'close') {
      state.connection = 'closed'
      state.connectedAt = null
      const code = lastDisconnect?.error?.output?.statusCode
      if (code === DisconnectReason.loggedOut) {
        logger.warn('Sessão encerrada no celular. Gerando um QR code novo...')
        await rm(config.authDir, { recursive: true, force: true })
        state.me = null
        return setTimeout(start, 1000)
      }
      logger.warn({ code }, 'Conexão caiu, reconectando...')
      setTimeout(start, code === DisconnectReason.restartRequired ? 0 : 3000)
    }
  })

  current.ev.on('messages.upsert', ({ messages, type }) => {
    if (type !== 'notify' || state.paused) return
    for (const m of messages) {
      handleMessage(current, m).catch(err => logger.error({ err }, 'erro no handler'))
    }
  })
}

startAdmin({
  async requestPairing (number) {
    if (state.connection === 'open') throw new Error('O bot já está conectado')
    const code = await sock.requestPairingCode(number)
    state.pairingCode = code
    return code
  },
  async logout () {
    // logout() dispara connection.close com loggedOut, que limpa a sessão e reinicia
    await sock.logout().catch(async () => {
      await rm(config.authDir, { recursive: true, force: true })
      sock.end(undefined)
    })
  },
  async restart () {
    sock.end(undefined)
  }
}, logger)

process.on('unhandledRejection', err => logger.error({ err }, 'unhandledRejection'))
start()
