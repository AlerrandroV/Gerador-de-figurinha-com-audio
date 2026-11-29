import { areJidsSameUser, downloadMediaMessage, getContentType, normalizeMessageContent } from '@whiskeysockets/baileys'
import { config } from './config.js'
import { addExif, isAnimatedWebp } from './exif.js'
import { imageToWebp, probe, saveTmp, toOpus, videoToWebp, withTmp } from './media.js'
import { isOwn, markOwn, rememberSent } from './sentCache.js'
import { sendSticker } from './soundSticker.js'
import { recordSticker } from './state.js'

const sessions = new Map()

// ---------------------------------------------------------------- textos

const help = (P = config.prefix) => `🎨 *Gerador de figurinhas com áudio*

*Como usar*
1. Mande uma *foto*, *vídeo*, *GIF* ou *figurinha*.
2. Escolha uma opção:
   *1* – figurinha sem áudio
   *2* – com o áudio do próprio vídeo
   *3* – com outro áudio (depois mande um áudio ou grave um)

Também dá para mandar o *áudio primeiro* e a foto/vídeo depois.

*Atalhos* (na legenda, ou respondendo a uma mídia)
${P}fig – figurinha sem áudio
${P}som – figurinha com o áudio do vídeo
${P}audio – figurinha com outro áudio
${P}cancelar – descarta o que você mandou
${P}ajuda – esta mensagem

Foto ⇒ figurinha estática · Vídeo/GIF ⇒ figurinha animada (até ${config.maxVideoSeconds}s)
Áudio: até ${config.maxAudioSeconds}s

🔊 O som toca quando a pessoa toca no ícone de áudio da figurinha. Quem ainda não tem a versão do WhatsApp com figurinhas com som vê só a imagem.`

const COMMANDS = {
  fig: 'none', f: 'none', s: 'none', sticker: 'none', figurinha: 'none',
  som: 'own', figsom: 'own',
  audio: 'replace', áudio: 'replace', trocar: 'replace',
  ajuda: 'help', help: 'help', menu: 'help',
  cancelar: 'cancel', cancel: 'cancel'
}

// ---------------------------------------------------------------- limitador

const MAX_JOBS = 2
let running = 0
const waiting = []
async function limit (fn) {
  if (running >= MAX_JOBS) await new Promise(resolve => waiting.push(resolve))
  running++
  try { return await fn() } finally { running--; waiting.shift()?.() }
}

// ---------------------------------------------------------------- sessão

function sessionKey (m) {
  // As mensagens do dono têm sessão própria, separada da de quem conversa com ele no mesmo chat
  return `${m.key.remoteJid}|${m.key.fromMe ? 'me' : m.key.participant || ''}`
}

/** Chat do dono do número consigo mesmo ("Mensagem para mim"). */
function isSelfChat (sock, m) {
  const me = sock.user
  if (!me) return false
  const jids = [m.key.remoteJid, m.key.remoteJidAlt].filter(Boolean)
  return [me.id, me.lid].filter(Boolean).some(u => jids.some(j => areJidsSameUser(u, j)))
}

function getSession (key) {
  const s = sessions.get(key)
  if (s && s.expires < Date.now()) { sessions.delete(key); return undefined }
  return s
}

function touch (key, patch) {
  const s = { ...getSession(key), ...patch, expires: Date.now() + config.sessionMinutes * 60_000 }
  sessions.set(key, s)
  return s
}

setInterval(() => {
  const now = Date.now()
  for (const [k, s] of sessions) if (s.expires < now) sessions.delete(k)
}, 60_000).unref()

// ---------------------------------------------------------------- leitura da mensagem

function textOf (c) {
  return c?.conversation || c?.extendedTextMessage?.text ||
    c?.imageMessage?.caption || c?.videoMessage?.caption || c?.documentMessage?.caption || ''
}

/** Classifica o conteúdo: { kind: image|video|sticker|audio, node, type } */
function classify (content) {
  const c = normalizeMessageContent(content)
  const type = c && getContentType(c)
  if (!type) return null
  const node = c[type]
  const mime = node?.mimetype || ''
  switch (type) {
    case 'imageMessage': return { kind: 'image', type, node, content: c }
    case 'videoMessage':
    case 'ptvMessage': return { kind: 'video', type, node, content: c }
    case 'stickerMessage': return { kind: 'sticker', type, node, content: c }
    case 'audioMessage': return { kind: 'audio', type, node, content: c }
    case 'documentMessage':
    case 'documentWithCaptionMessage': {
      const doc = c.documentMessage || c.documentWithCaptionMessage?.message?.documentMessage
      const dm = doc?.mimetype || mime
      const kind = dm.startsWith('image/gif') ? 'video'
        : dm.startsWith('image/') ? 'image'
          : dm.startsWith('video/') ? 'video'
            : dm.startsWith('audio/') ? 'audio' : null
      return kind ? { kind, type: 'documentMessage', node: doc, content: { documentMessage: doc } } : null
    }
    default: return null
  }
}

async function download (sock, m, item) {
  const size = Number(item.node?.fileLength || 0)
  if (size > config.maxInputMb * 1024 * 1024) {
    throw new UserError(`Arquivo muito grande (máx. ${config.maxInputMb} MB).`)
  }
  return downloadMediaMessage(
    { key: m.key, message: item.content },
    'buffer', {},
    { reuploadRequest: sock.updateMediaMessage, logger: sock.logger }
  )
}

/** Baixa a mídia visual e descobre se tem áudio. */
async function loadVisual (sock, m, item) {
  const buffer = await download(sock, m, item)
  let hasAudio = false
  if (item.kind === 'video') {
    hasAudio = await withTmp(async dir => (await probe(await saveTmp(dir, 'in', buffer))).hasAudio)
      .catch(() => false)
    if (item.node?.gifPlayback) hasAudio = false
  }
  return { kind: item.kind, buffer, hasAudio }
}

class UserError extends Error {}

// ---------------------------------------------------------------- respostas

const reply = async (sock, m, text) => {
  const sent = await sock.sendMessage(m.key.remoteJid, { text }, { quoted: m })
  markOwn(sent)
  return sent
}
const react = (sock, m, text) => sock.sendMessage(m.key.remoteJid, { react: { text, key: m.key } })
  .then(markOwn).catch(() => {})

function menuFor (visual) {
  const label = { image: 'Foto', video: 'Vídeo', sticker: 'Figurinha' }[visual.kind]
  const options = visual.hasAudio ? ['none', 'own', 'replace'] : ['none', 'replace']
  const names = {
    none: 'Figurinha sem áudio',
    own: 'Com o áudio do próprio vídeo',
    replace: visual.hasAudio ? 'Trocar o áudio (mande outro áudio depois)' : 'Com áudio (mande um áudio ou grave um depois)'
  }
  const kindText = visual.kind === 'image' ? 'estática' : visual.kind === 'video' ? 'animada' : ''
  const text = `${label} recebid${visual.kind === 'image' ? 'a' : 'o'}! ✅ ${kindText ? `(figurinha ${kindText})` : ''}\n\n` +
    options.map((o, i) => `*${i + 1}* – ${names[o]}`).join('\n') +
    `\n\nResponda com o número. Ou mande um áudio agora para usar ele.`
  return { text, options }
}

// ---------------------------------------------------------------- geração

const audioKind = src => src === 'own' ? 'own' : src ? 'custom' : 'none'

async function generate (sock, m, key, visual, audioSource) {
  await react(sock, m, '⏳')
  try {
    const { webp, animated, audio } = await limit(() => withTmp(async dir => {
      let webp, animated
      let input
      if (visual.kind === 'sticker') {
        webp = visual.buffer
        animated = await isAnimatedWebp(webp)
      } else {
        input = await saveTmp(dir, 'visual', visual.buffer)
        animated = visual.kind === 'video'
        webp = animated ? await videoToWebp(input, dir) : await imageToWebp(input, dir)
      }

      let audio
      if (audioSource === 'own') {
        audio = await toOpus(input, dir)
      } else if (audioSource?.buffer) {
        audio = await toOpus(await saveTmp(dir, 'audio', audioSource.buffer), dir)
      }
      return { webp: await addExif(webp), animated, audio }
    }))

    const sent = await sendSticker(sock, m.key.remoteJid, { webp, animated, audio, quoted: m })
    rememberSent(sent)
    sessions.delete(key)
    recordSticker({ jid: m.key.remoteJid, kind: visual.kind, animated, audio: audioKind(audioSource), ok: true })
    await react(sock, m, audio ? '🔊' : '✅')
  } catch (err) {
    sock.logger?.error({ err }, 'falha ao gerar figurinha')
    recordSticker({ jid: m.key.remoteJid, kind: visual.kind, animated: visual.kind === 'video', audio: audioKind(audioSource), ok: false })
    await react(sock, m, '❌')
    const msg = err instanceof UserError ? err.message
      : /não tem áudio/.test(err.message) ? 'Esse arquivo não tem áudio. 🤔'
        : 'Não consegui gerar a figurinha. Tente outro arquivo. 😕'
    await reply(sock, m, msg)
  }
}

// ---------------------------------------------------------------- entrada principal

export async function handleMessage (sock, m) {
  if (!m.message || isOwn(m.key.id)) return
  const jid = m.key.remoteJid
  if (!jid || jid === 'status@broadcast' || jid.endsWith('@newsletter') || jid.endsWith('@broadcast')) return
  const fromMe = Boolean(m.key.fromMe)
  const selfChat = fromMe && isSelfChat(sock, m)
  if (!fromMe && config.onlyMe) return
  const isGroup = jid.endsWith('@g.us')
  if (isGroup && !config.allowGroups && !fromMe) return

  const P = config.prefix
  const key = sessionKey(m)
  const session = getSession(key)
  const content = normalizeMessageContent(m.message)
  const text = textOf(content).trim()
  const cmdWord = text.startsWith(P) ? text.slice(P.length).split(/\s+/)[0].toLowerCase() : ''
  const cmd = COMMANDS[cmdWord]

  const item = classify(content)
  // mídia citada (responder a uma foto/vídeo/áudio com um comando)
  const ctx = content?.[getContentType(content)]?.contextInfo
  const quotedItem = !item && cmd && ctx?.quotedMessage ? classify(ctx.quotedMessage) : null
  const quotedMsg = quotedItem && {
    key: { remoteJid: jid, id: ctx.stanzaId, participant: ctx.participant, fromMe: false },
    message: ctx.quotedMessage
  }

  // Em grupos só reage a comandos ou a quem já está numa conversa com o bot.
  // O dono do número, fora do chat consigo mesmo, também: assim ele usa os comandos
  // em qualquer conversa sem o bot reagir a tudo que ele manda.
  if ((isGroup || (fromMe && !selfChat)) && !cmd && !session) return

  try {
    if (cmd === 'help') return void await reply(sock, m, help())
    if (cmd === 'cancel') {
      sessions.delete(key)
      return void await reply(sock, m, 'Ok, descartei tudo. Pode mandar outra mídia. 👍')
    }

    const media = item || quotedItem
    const source = item ? m : quotedMsg

    // ---------- chegou foto / vídeo / figurinha
    if (media && media.kind !== 'audio') {
      const visual = await loadVisual(sock, source, media)
      const mode = cmd

      if (mode === 'none') return generate(sock, m, key, visual, null)
      if (mode === 'own') {
        if (visual.hasAudio) return generate(sock, m, key, visual, 'own')
        touch(key, { visual, awaiting: 'audio', audio: undefined })
        return void await reply(sock, m, 'Essa mídia não tem áudio. 🔇 Mande um áudio (ou grave um) para eu colocar na figurinha.')
      }
      if (mode === 'replace') {
        touch(key, { visual, awaiting: 'audio', audio: undefined })
        return void await reply(sock, m, '🎙️ Agora mande o áudio (arquivo ou mensagem de voz).')
      }
      if (session?.audio) return generate(sock, m, key, visual, session.audio)

      const menu = menuFor(visual)
      touch(key, { visual, awaiting: 'choice', options: menu.options, audio: undefined })
      return void await reply(sock, m, menu.text)
    }

    // ---------- chegou áudio
    if (media && media.kind === 'audio') {
      const buffer = await download(sock, source, media)
      if (session?.visual) return generate(sock, m, key, session.visual, { buffer })
      touch(key, { audio: { buffer }, awaiting: 'visual', visual: undefined })
      return void await reply(sock, m, '🎵 Áudio recebido! Agora mande a *foto*, *vídeo*, *GIF* ou *figurinha*.')
    }

    // ---------- resposta ao menu
    if (session?.awaiting === 'choice' && /^\d+$/.test(text)) {
      const option = session.options[Number(text) - 1]
      if (!option) return void await reply(sock, m, `Opção inválida. Responda com um número de 1 a ${session.options.length}.`)
      if (option === 'none') return generate(sock, m, key, session.visual, null)
      if (option === 'own') return generate(sock, m, key, session.visual, 'own')
      touch(key, { awaiting: 'audio' })
      return void await reply(sock, m, '🎙️ Manda o áudio (arquivo ou mensagem de voz).')
    }

    // ---------- comando sem mídia
    if (cmd === 'none' || cmd === 'own' || cmd === 'replace') {
      if (session?.visual) {
        if (cmd === 'none') return generate(sock, m, key, session.visual, null)
        if (cmd === 'own' && session.visual.hasAudio) return generate(sock, m, key, session.visual, 'own')
        touch(key, { awaiting: 'audio' })
        return void await reply(sock, m, '🎙️ Manda o áudio (arquivo ou mensagem de voz).')
      }
      return void await reply(sock, m, `Mande uma foto/vídeo com a legenda *${P}${cmdWord}*, ou responda a uma mídia com esse comando.`)
    }

    if (session?.awaiting === 'audio') {
      return void await reply(sock, m, `Estou esperando um áudio 🎙️ (ou mande *${P}cancelar*).`)
    }
    if (session?.awaiting === 'visual') {
      return void await reply(sock, m, `Estou esperando a foto ou vídeo 🖼️ (ou mande *${P}cancelar*).`)
    }

    // conversa privada sem contexto: mostra a ajuda (no chat consigo mesmo só com !ajuda,
    // para não responder a cada anotação)
    if (!isGroup && !fromMe && text) await reply(sock, m, help())
  } catch (err) {
    sock.logger?.error({ err }, 'erro ao processar mensagem')
    const msg = err instanceof UserError ? err.message : 'Deu um erro ao ler sua mídia. Tente de novo. 😕'
    await reply(sock, m, msg).catch(() => {})
  }
}
