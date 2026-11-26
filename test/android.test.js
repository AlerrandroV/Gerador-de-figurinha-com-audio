// Simula o ambiente do app Android: FFmpeg via ponte (socket) + encoder Opus nativo + API do painel.
import assert from 'node:assert/strict'
import { spawn, execFileSync } from 'node:child_process'
import { mkdtempSync, rmSync } from 'node:fs'
import net from 'node:net'
import { tmpdir } from 'node:os'
import path from 'node:path'
import { after, test } from 'node:test'

const dir = mkdtempSync(path.join(tmpdir(), 'fig-android-'))
after(() => rmSync(dir, { recursive: true, force: true }))

// Ponte fake: executa o ffmpeg/ffprobe do sistema, como o FFmpegKit faria no app
const calls = []
const bridge = net.createServer(sock => {
  let buf = ''
  sock.on('data', d => {
    buf += d
    if (!buf.includes('\n')) return
    const req = JSON.parse(buf)
    calls.push(req.tool)
    if (req.token !== 'segredo') return sock.end(JSON.stringify({ code: 1, log: 'token' }) + '\n')
    const p = spawn(req.tool, req.args)
    let log = ''
    p.stderr.on('data', x => { log += x })
    p.on('close', code => sock.end(JSON.stringify({ code, log }) + '\n'))
  })
})
await new Promise(resolve => bridge.listen(0, '127.0.0.1', resolve))
after(() => bridge.close())

Object.assign(process.env, {
  FFMPEG_BRIDGE_PORT: String(bridge.address().port),
  FFMPEG_BRIDGE_TOKEN: 'segredo',
  OPUS_ENCODER: 'opus',
  SETTINGS_FILE: path.join(dir, 'settings.json'),
  TMP_DIR: path.join(dir, 'tmp')
})
const { probe, toOpus, videoToWebp, withTmp } = await import('../src/media.js')

test('ffmpeg/ffprobe pela ponte + Opus nativo', () => withTmp(async d => {
  execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', '-f', 'lavfi', '-i', 'testsrc2=size=320x240:rate=20',
    '-f', 'lavfi', '-i', 'sine', '-t', '2', '-c:v', 'libx264', '-pix_fmt', 'yuv420p', '-c:a', 'aac', '-shortest', `${d}/v.mp4`])
  assert.equal((await probe(`${d}/v.mp4`)).hasAudio, true)
  await videoToWebp(`${d}/v.mp4`, d)
  const audio = await toOpus(`${d}/v.mp4`, d)
  assert.equal(audio.buffer.subarray(0, 4).toString(), 'OggS')
  assert.equal(audio.seconds, 2)
  assert.ok(calls.includes('ffprobe') && calls.includes('ffmpeg'))
}))

test('API do painel: auth, status, config e pausa', async () => {
  const { config, updateConfig } = await import('../src/config.js')
  const { createAdminServer } = await import('../src/admin.js')
  config.adminToken = 'tok'
  const server = createAdminServer({ requestPairing: async n => `CODE-${n.slice(-4)}`, logout: async () => {}, restart: async () => {} })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  const base = `http://127.0.0.1:${server.address().port}`
  const call = (method, p, body, token = 'tok') => fetch(base + p, {
    method, headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' }, body: body && JSON.stringify(body)
  }).then(async r => ({ status: r.status, body: await r.json() }))

  assert.equal((await call('GET', '/api/status', null, 'errado')).status, 401)
  const st = await call('GET', '/api/status')
  assert.equal(st.status, 200)
  assert.equal(st.body.connection, 'connecting')

  const cfg = await call('PUT', '/api/config', { packName: 'Meu pacote', maxVideoSeconds: 8, fit: 'cover' })
  assert.equal(cfg.body.values.packName, 'Meu pacote')
  assert.equal(config.maxVideoSeconds, 8)
  assert.equal((await call('PUT', '/api/config', { fit: 'zoom' })).status, 400)
  assert.equal((await call('PUT', '/api/config', { adminToken: 'x' })).status, 400)

  assert.equal((await call('POST', '/api/pause', { paused: true })).body.paused, true)
  assert.equal((await call('POST', '/api/pairing', { number: '+55 11 99999-1234' })).body.code, 'CODE-1234')
  server.close()
  updateConfig({ fit: 'contain', maxVideoSeconds: 10 }, { save: false })
})
