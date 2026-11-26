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
  logLevel: process.env.LOG_LEVEL || 'info'
}
