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
const files = { videoMessage: 'v.mp4', imageMessage: 'i.jpg', audioMessage: 'a.ogg' }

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

const replies = []
const sock = { sendMessage: async (jid, c) => { if (c.text) replies.push(c.text) }, logger: undefined }
let n = 0
const msg = (jid, message) => ({ key: { remoteJid: jid, id: String(++n), fromMe: false }, message })
const U = '5511999999999@s.whatsapp.net'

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
