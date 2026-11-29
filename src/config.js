import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import path from 'node:path'

const num = (name, def) => {
  const v = Number(process.env[name])
  return Number.isFinite(v) && v > 0 ? v : def
}
const bool = (name, def) => {
  const v = process.env[name]
  if (v === undefined || v === '') return def
  return ['1', 'true', 'sim', 'yes', 'on'].includes(v.toLowerCase())
}

export const config = {
  /** Prefixo dos comandos (!fig, !som, !ajuda...) */
  prefix: process.env.PREFIX || '!',
  /** Pasta onde a sessão do WhatsApp é salva */
  authDir: process.env.AUTH_DIR || 'auth',
  /** Número (só dígitos, com DDI) para login por código de pareamento em vez de QR */
  pairingNumber: (process.env.PAIRING_NUMBER || '').replace(/\D/g, ''),
  /** Responder em grupos (apenas a comandos ou a quem já iniciou uma conversa) */
  allowGroups: bool('ALLOW_GROUPS', true),
  /** Responder só ao dono do número (chat consigo mesmo e comandos enviados por ele) */
  onlyMe: bool('ONLY_ME', false),

  /** Duração máxima da figurinha animada (s) */
  maxVideoSeconds: num('MAX_VIDEO_SECONDS', 10),
  /** Duração máxima do áudio (s) */
  maxAudioSeconds: num('MAX_AUDIO_SECONDS', 10),
  /** Tamanho máximo do .webp animado (KB). O WhatsApp recusa figurinhas grandes. */
  maxWebpKb: num('MAX_WEBP_KB', 500),
  /** Tamanho máximo do arquivo recebido (MB) */
  maxInputMb: num('MAX_INPUT_MB', 64),
  /** "contain" = encaixa com fundo transparente; "cover" = corta para ficar quadrado */
  fit: process.env.STICKER_FIT === 'cover' ? 'cover' : 'contain',
  /** Bitrate do áudio Opus */
  audioBitrate: process.env.AUDIO_BITRATE || '48k',
  /** Encoder Opus do FFmpeg: "libopus" ou "opus" (nativo, usado no Android) */
  opusEncoder: process.env.OPUS_ENCODER === 'opus' ? 'opus' : 'libopus',
  /** Marcar o áudio como mensagem de voz (ptt) */
  audioPtt: bool('AUDIO_PTT', false),
  /**
   * Formato do protobuf da figurinha com som:
   * "wrapped" -> Message.audioStickerMessage(134).message.stickerMessage.audioMessage(26)  (padrão)
   * "flat"    -> Message.stickerMessage.audioMessage(26)
   */
  soundStickerFormat: process.env.SOUND_STICKER_FORMAT === 'flat' ? 'flat' : 'wrapped',

  /** Metadados da figurinha */
  packName: process.env.STICKER_PACK || 'Figurinhas com Áudio',
  packAuthor: process.env.STICKER_AUTHOR || 'Bot',

  /** Tempo (min) que o bot espera pela próxima mídia/escolha */
  sessionMinutes: num('SESSION_MINUTES', 5),
  tmpDir: process.env.TMP_DIR || 'tmp',
  logLevel: process.env.LOG_LEVEL || 'info',

  /** Painel de administração (HTTP). Desligado se ADMIN_PORT não for definido. */
  adminPort: num('ADMIN_PORT', 0),
  adminHost: process.env.ADMIN_HOST || '127.0.0.1',
  adminToken: process.env.ADMIN_TOKEN || '',
  /** Arquivo onde as alterações feitas pelo painel são salvas */
  settingsFile: process.env.SETTINGS_FILE || path.join(process.env.AUTH_DIR || 'auth', '..', 'settings.json')
}

/** Campos que podem ser alterados pelo painel, com o tipo/valores aceitos. */
export const EDITABLE = {
  prefix: 'string',
  allowGroups: 'boolean',
  onlyMe: 'boolean',
  maxVideoSeconds: { min: 1, max: 30 },
  maxAudioSeconds: { min: 1, max: 60 },
  maxWebpKb: { min: 100, max: 1000 },
  fit: ['contain', 'cover'],
  audioBitrate: ['24k', '32k', '48k', '64k', '96k'],
  audioPtt: 'boolean',
  soundStickerFormat: ['wrapped', 'flat'],
  packName: 'string',
  packAuthor: 'string',
  sessionMinutes: { min: 1, max: 60 }
}

export function editableConfig () {
  return Object.fromEntries(Object.keys(EDITABLE).map(k => [k, config[k]]))
}

/** Valida e aplica alterações. Lança erro com a mensagem do primeiro campo inválido. */
export function updateConfig (patch, { save = true } = {}) {
  const next = {}
  for (const [key, value] of Object.entries(patch || {})) {
    const rule = EDITABLE[key]
    if (!rule) throw new Error(`Campo desconhecido: ${key}`)
    if (rule === 'boolean') {
      if (typeof value !== 'boolean') throw new Error(`${key} deve ser verdadeiro/falso`)
    } else if (rule === 'string') {
      if (typeof value !== 'string' || !value.trim() || value.length > 60) throw new Error(`${key} inválido`)
    } else if (Array.isArray(rule)) {
      if (!rule.includes(value)) throw new Error(`${key} deve ser um de: ${rule.join(', ')}`)
    } else {
      if (typeof value !== 'number' || !Number.isFinite(value) || value < rule.min || value > rule.max) {
        throw new Error(`${key} deve estar entre ${rule.min} e ${rule.max}`)
      }
    }
    next[key] = typeof value === 'string' ? value.trim() : value
  }
  Object.assign(config, next)
  if (save) saveSettings()
  return editableConfig()
}

function saveSettings () {
  mkdirSync(path.dirname(config.settingsFile), { recursive: true })
  writeFileSync(config.settingsFile, JSON.stringify(editableConfig(), null, 2))
}

// Carrega o que foi salvo pelo painel (tem prioridade sobre o .env)
if (existsSync(config.settingsFile)) {
  try {
    updateConfig(JSON.parse(readFileSync(config.settingsFile, 'utf8')), { save: false })
  } catch (err) {
    console.error(`Ignorando ${config.settingsFile}: ${err.message}`)
  }
}
