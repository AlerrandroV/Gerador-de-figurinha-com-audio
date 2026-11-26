import makeWASocket, {
  Browsers,
  DisconnectReason,
  fetchLatestBaileysVersion,
  makeCacheableSignalKeyStore,
  useMultiFileAuthState
} from '@whiskeysockets/baileys'
import pino from 'pino'
import qrcode from 'qrcode-terminal'
import { config } from './config.js'
import { handleMessage } from './handler.js'
import { getSent } from './sentCache.js'
import { installSoundStickerEncoder } from './soundSticker.js'

const logger = pino({ level: config.logLevel })
const baileysLogger = logger.child({ module: 'baileys' })
baileysLogger.level = config.logLevel === 'debug' ? 'debug' : 'warn'

installSoundStickerEncoder()

async function start () {
  const { state, saveCreds } = await useMultiFileAuthState(config.authDir)
  const { version } = await fetchLatestBaileysVersion().catch(() => ({ version: undefined }))

  const sock = makeWASocket({
    version,
    logger: baileysLogger,
    auth: { creds: state.creds, keys: makeCacheableSignalKeyStore(state.keys, baileysLogger) },
    browser: Browsers.ubuntu('Chrome'),
    markOnlineOnConnect: false,
    syncFullHistory: false,
    getMessage: async key => getSent(key.id)
  })
  sock.logger = logger

  sock.ev.on('creds.update', saveCreds)

  let pairingRequested = false
  sock.ev.on('connection.update', async ({ connection, lastDisconnect, qr }) => {
    if (qr) {
      if (config.pairingNumber && !state.creds.registered) {
        if (!pairingRequested) {
          pairingRequested = true
          const code = await sock.requestPairingCode(config.pairingNumber)
          logger.info(`Código de pareamento: ${code}  (WhatsApp > Aparelhos conectados > Conectar com número de telefone)`)
        }
      } else {
        logger.info('Escaneie o QR code abaixo em WhatsApp > Aparelhos conectados:')
        qrcode.generate(qr, { small: true })
      }
    }
    if (connection === 'open') logger.info('✅ Bot conectado!')
    if (connection === 'close') {
      const code = lastDisconnect?.error?.output?.statusCode
      if (code === DisconnectReason.loggedOut) {
        logger.error(`Sessão encerrada no celular. Apague a pasta "${config.authDir}" e conecte de novo.`)
        process.exit(1)
      }
      logger.warn({ code }, 'Conexão caiu, reconectando...')
      setTimeout(start, code === DisconnectReason.restartRequired ? 0 : 3000)
    }
  })

  sock.ev.on('messages.upsert', ({ messages, type }) => {
    if (type !== 'notify') return
    for (const m of messages) {
      handleMessage(sock, m).catch(err => logger.error({ err }, 'erro no handler'))
    }
  })
}

process.on('unhandledRejection', err => logger.error({ err }, 'unhandledRejection'))
start()
