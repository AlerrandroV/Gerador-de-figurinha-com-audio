import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { readFileSync, mkdtempSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { mock, test } from 'node:test'
process.env.SETTINGS_FILE = path.join(tmpdir(), 'fig-flow-settings.json')
import * as baileys from '@whiskeysockets/baileys'

// Fixtures geradas com ffmpeg
const dir = mkdtempSync(path.join(tmpdir(), 'fig-'))
const ff = (...a) => execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...a])
ff('-f', 'lavfi', '-i', 'testsrc2=size=640x360:rate=24', '-f', 'lavfi', '-i', 'sine', '-t', '3',
  '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-c:a', 'aac', '-shortest', `${dir}/v.mp4`)
ff('-f', 'lavfi', '-i', 'testsrc', '-frames:v', '1', `${dir}/i.jpg`)
ff('-f', 'lavfi', '-i', 'sine=duration=2', '-c:a', 'libopus', `${dir}/a.ogg`)
ff('-f', 'lavfi', '-i', 'testsrc=size=512x512', '-frames:v', '1', '-c:v', 'libwebp', `${dir}/s.webp`)
const files = { videoMessage: 'v.mp4', imageMessage: 'i.jpg', audioMessage: 'a.ogg', stickerMessage: 's.webp' }

mock.module('@whiskeysockets/baileys', {
  namedExports: {
    ...Object.fromEntries(Object.entries(baileys).filter(([k]) => k !== 'default')),
    downloadMediaMessage: async msg => readFileSync(path.join(dir, files[Object.keys(msg.message)[0]]))
  }
})
const sent = []
mock.module('../src/soundSticker.js', {
  namedExports: {
    sendSticker: async (_s, jid, opts) => { sent.push(opts); return { key: { id: 'X' }, message: {} } },
    installSoundStickerEncoder () {}
  }
})
const { handleMessage } = await import('../src/handler.js')
const { markOwn } = await import('../src/sentCache.js')

const replies = []
const sock = {
  user: { id: '5511888888888:7@s.whatsapp.net', lid: '987654321:7@lid' },
  sendMessage: async (jid, c) => {
    if (c.text) replies.push(c.text)
    return { key: { remoteJid: jid, id: `BOT${++n}`, fromMe: true }, message: c.text ? { conversation: c.text } : {} }
  },
  logger: undefined
}
let n = 0
const msg = (jid, message, fromMe = false) => ({ key: { remoteJid: jid, id: String(++n), fromMe }, message })
const U = '5511999999999@s.whatsapp.net'
const ME = '5511888888888@s.whatsapp.net'
const ME_LID = '987654321@lid'

test.after(() => rmSync(dir, { recursive: true, force: true }))

test('vídeo -> menu -> 2 (áudio do vídeo)', async () => {
  await handleMessage(sock, msg(U, { videoMessage: { mimetype: 'video/mp4' } }))
  assert.match(replies.at(-1), /\*3\* – Trocar o áudio/)
  await handleMessage(sock, msg(U, { conversation: '2' }))
  assert.equal(sent.at(-1).animated, true)
  assert.ok(sent.at(-1).audio.buffer.length > 0)
})

test('vídeo -> 3 -> áudio novo', async () => {
  await handleMessage(sock, msg(U, { videoMessage: { mimetype: 'video/mp4' } }))
  await handleMessage(sock, msg(U, { conversation: '3' }))
  assert.match(replies.at(-1), /Manda o áudio/)
  await handleMessage(sock, msg(U, { audioMessage: { mimetype: 'audio/ogg', ptt: true } }))
  assert.equal(sent.at(-1).audio.seconds, 2)
})

test('áudio primeiro, foto depois -> figurinha estática com som', async () => {
  await handleMessage(sock, msg(U, { audioMessage: { mimetype: 'audio/ogg' } }))
  assert.match(replies.at(-1), /Áudio recebido/)
  await handleMessage(sock, msg(U, { imageMessage: { mimetype: 'image/jpeg' } }))
  assert.equal(sent.at(-1).animated, false)
  assert.ok(sent.at(-1).audio)
})

test('legenda !fig gera direto sem áudio', async () => {
  const before = sent.length
  await handleMessage(sock, msg(U, { imageMessage: { mimetype: 'image/jpeg', caption: '!fig' } }))
  assert.equal(sent.length, before + 1)
  assert.equal(sent.at(-1).audio, undefined)
})

test('em grupo ignora mídia sem comando', async () => {
  const before = sent.length + replies.length
  await handleMessage(sock, { ...msg('123@g.us', { imageMessage: {} }), key: { remoteJid: '123@g.us', participant: U, id: 'g' } })
  assert.equal(sent.length + replies.length, before)
})

test('figurinha existente + áudio', async () => {
  await handleMessage(sock, msg(U, { stickerMessage: { mimetype: 'image/webp' } }))
  assert.match(replies.at(-1), /Figurinha recebido/)
  await handleMessage(sock, msg(U, { audioMessage: { mimetype: 'audio/ogg', ptt: true } }))
  assert.equal(sent.at(-1).animated, false)
  assert.equal(sent.at(-1).audio.seconds, 2)
})

test('chat consigo mesmo (número e LID) funciona como chat com o bot', async () => {
  for (const self of [ME, ME_LID]) {
    await handleMessage(sock, msg(self, { imageMessage: { mimetype: 'image/jpeg' } }, true))
    assert.match(replies.at(-1), /Foto recebida/)
    await handleMessage(sock, msg(self, { conversation: '2' }, true))
    assert.match(replies.at(-1), /Manda o áudio/)
    const before = sent.length
    await handleMessage(sock, msg(self, { audioMessage: { mimetype: 'audio/ogg', ptt: true } }, true))
    assert.equal(sent.length, before + 1)
    assert.ok(sent.at(-1).audio)
  }
})

test('não responde às próprias mensagens nem a anotações no chat consigo mesmo', async () => {
  const before = sent.length + replies.length
  await handleMessage(sock, msg(ME, { conversation: 'lembrar de comprar pão' }, true))
  // eco de uma resposta do próprio bot
  const echo = await sock.sendMessage(ME, { text: 'Foto recebida!' })
  markOwn(echo) // no app, o index.js marca tudo que o socket envia
  const count = sent.length + replies.length
  await handleMessage(sock, { ...echo, message: { conversation: '!fig' } })
  assert.equal(replies.length + sent.length, count)
  assert.equal(count, before + 1)
})

test('dono usa comandos em outras conversas; sem comando o bot fica quieto', async () => {
  const sentBefore = sent.length
  const repliesBefore = replies.length
  await handleMessage(sock, msg(U, { imageMessage: { mimetype: 'image/jpeg' } }, true))
  await handleMessage(sock, msg(U, { conversation: 'kkkk' }, true))
  assert.equal(sent.length, sentBefore)
  assert.equal(replies.length, repliesBefore)
  await handleMessage(sock, msg(U, { imageMessage: { mimetype: 'image/jpeg', caption: '!fig' } }, true))
  assert.equal(sent.length, sentBefore + 1)
})

test('"só eu" ignora os outros', async (t) => {
  const { updateConfig } = await import('../src/config.js')
  updateConfig({ onlyMe: true }, { save: false })
  t.after(() => updateConfig({ onlyMe: false }, { save: false }))
  const before = sent.length + replies.length
  await handleMessage(sock, msg(U, { imageMessage: { mimetype: 'image/jpeg', caption: '!fig' } }))
  assert.equal(sent.length + replies.length, before)
  await handleMessage(sock, msg(ME, { imageMessage: { mimetype: 'image/jpeg', caption: '!fig' } }, true))
  assert.equal(sent.length + replies.length, before + 1)
})
