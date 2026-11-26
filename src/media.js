import { spawn } from 'node:child_process'
import net from 'node:net'
import { mkdir, mkdtemp, readFile, rm, stat, writeFile } from 'node:fs/promises'
import path from 'node:path'
import { config } from './config.js'

const SIZE = 512

/** Executa um binário e devolve stdout (Buffer). Rejeita com o stderr em caso de erro. */
function run (cmd, args) {
  return new Promise((resolve, reject) => {
    const p = spawn(cmd, args, { stdio: ['ignore', 'pipe', 'pipe'] })
    const out = []
    let err = ''
    p.stdout.on('data', d => out.push(d))
    p.stderr.on('data', d => { err = (err + d).slice(-4000) })
    p.on('error', reject)
    p.on('close', code => {
      if (code === 0) resolve(Buffer.concat(out))
      else reject(new Error(`${cmd} saiu com código ${code}: ${err.trim()}`))
    })
  })
}

/**
 * No Android não existe binário do ffmpeg: o app expõe o FFmpegKit por um
 * socket local (FFMPEG_BRIDGE_PORT). Protocolo: uma linha JSON
 * { token, tool, args } -> uma linha JSON { code, log }.
 */
function bridge (tool, args) {
  return new Promise((resolve, reject) => {
    const socket = net.connect(Number(process.env.FFMPEG_BRIDGE_PORT), '127.0.0.1')
    let data = ''
    socket.setEncoding('utf8')
    socket.on('connect', () => {
      socket.write(JSON.stringify({ token: process.env.FFMPEG_BRIDGE_TOKEN, tool, args }) + '\n')
    })
    socket.on('data', d => { data += d })
    socket.on('error', reject)
    socket.on('close', () => {
      try {
        const { code, log } = JSON.parse(data)
        if (code === 0) resolve()
        else reject(new Error(`${tool} saiu com código ${code}: ${String(log || '').slice(-2000)}`))
      } catch {
        reject(new Error(`${tool}: resposta inválida da ponte do FFmpeg`))
      }
    })
  })
}

/** Executa ffmpeg/ffprobe. As saídas sempre vão para arquivos (não usamos stdout). */
const exec = (tool, args) => process.env.FFMPEG_BRIDGE_PORT ? bridge(tool, args) : run(tool, args)
const ffmpeg = args => exec('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', ...args])

/** Cria uma pasta temporária, executa fn(dir) e apaga a pasta no final. */
export async function withTmp (fn) {
  await mkdir(config.tmpDir, { recursive: true })
  const dir = await mkdtemp(path.join(config.tmpDir, 'job-'))
  try {
    return await fn(dir)
  } finally {
    await rm(dir, { recursive: true, force: true })
  }
}

/** Informações básicas de um arquivo de mídia. */
export async function probe (file) {
  const out = `${file}.probe.json`
  await exec('ffprobe', ['-v', 'error', '-print_format', 'json', '-show_format', '-show_streams', '-o', out, file])
  const json = JSON.parse(await readFile(out, 'utf8'))
  await rm(out, { force: true })
  const streams = json.streams || []
  const video = streams.find(s => s.codec_type === 'video')
  const audio = streams.find(s => s.codec_type === 'audio')
  const duration = Number(json.format?.duration) || Number(video?.duration) || Number(audio?.duration) || 0
  return { hasVideo: !!video, hasAudio: !!audio, duration }
}

function scaleFilter () {
  return config.fit === 'cover'
    ? `scale=${SIZE}:${SIZE}:force_original_aspect_ratio=increase,crop=${SIZE}:${SIZE}`
    : `scale=${SIZE}:${SIZE}:force_original_aspect_ratio=decrease,format=rgba,` +
      `pad=${SIZE}:${SIZE}:(ow-iw)/2:(oh-ih)/2:color=0x00000000`
}

/** Imagem -> webp estático 512x512. */
export async function imageToWebp (input, dir) {
  const out = path.join(dir, 'static.webp')
  for (const q of [90, 75, 60, 40]) {
    await ffmpeg(['-i', input, '-vf', scaleFilter(), '-frames:v', '1',
      '-c:v', 'libwebp', '-lossless', '0', '-q:v', String(q), '-compression_level', '6', out])
    if ((await stat(out)).size <= 100 * 1024) break
  }
  return readFile(out)
}

/**
 * Vídeo/GIF -> webp animado 512x512, em loop, dentro do limite de tamanho.
 * Vai reduzindo qualidade e fps até caber em MAX_WEBP_KB.
 */
export async function videoToWebp (input, dir, { start = 0, duration } = {}) {
  const out = path.join(dir, 'anim.webp')
  const maxBytes = config.maxWebpKb * 1024
  const t = Math.min(duration || config.maxVideoSeconds, config.maxVideoSeconds)
  const attempts = [
    { fps: 15, q: 70 }, { fps: 15, q: 50 }, { fps: 12, q: 40 },
    { fps: 10, q: 30 }, { fps: 10, q: 20 }, { fps: 8, q: 15 }, { fps: 6, q: 10 }
  ]
  let last
  for (const { fps, q } of attempts) {
    await ffmpeg(['-ss', String(start), '-t', String(t), '-i', input, '-an',
      '-vf', `fps=${fps},${scaleFilter()}`,
      '-c:v', 'libwebp_anim', '-lossless', '0', '-q:v', String(q),
      '-compression_level', '4', '-loop', '0', '-preset', 'default', out])
    last = (await stat(out)).size
    if (last <= maxBytes) return readFile(out)
  }
  // Última tentativa: corta a duração pela metade
  await ffmpeg(['-ss', String(start), '-t', String(t / 2), '-i', input, '-an',
    '-vf', `fps=6,${scaleFilter()}`, '-c:v', 'libwebp_anim', '-q:v', '10',
    '-compression_level', '6', '-loop', '0', out])
  last = (await stat(out)).size
  if (last <= maxBytes) return readFile(out)
  throw new Error(`Não consegui deixar a figurinha abaixo de ${config.maxWebpKb} KB (${Math.round(last / 1024)} KB)`)
}

/** Extrai/converte áudio para Ogg/Opus mono 48 kHz, com fade curto nas pontas. */
export async function toOpus (input, dir, { start = 0, duration } = {}) {
  const out = path.join(dir, 'audio.ogg')
  const info = await probe(input)
  if (!info.hasAudio) throw new Error('Esse arquivo não tem áudio')
  const total = Math.max(0, (info.duration || config.maxAudioSeconds) - start)
  const t = Math.min(duration || total || config.maxAudioSeconds, config.maxAudioSeconds, total || Infinity)
  const fadeOut = Math.max(0, t - 0.12)
  await ffmpeg(['-ss', String(start), '-t', String(t), '-i', input, '-vn', '-map', '0:a:0',
    '-af', `afade=t=in:d=0.02,afade=t=out:st=${fadeOut.toFixed(3)}:d=0.12`,
    '-ac', '1', '-ar', '48000', ...opusArgs(), '-b:a', config.audioBitrate, '-f', 'ogg', out])
  const seconds = Math.max(1, Math.round((await probe(out)).duration || t))
  return { buffer: await readFile(out), seconds, waveform: await waveform(out) }
}

function opusArgs () {
  // O encoder nativo do FFmpeg ("opus") é experimental e não aceita -application
  return config.opusEncoder === 'opus'
    ? ['-c:a', 'opus', '-strict', '-2']
    : ['-c:a', 'libopus', '-application', 'audio']
}

/** Waveform de 64 amostras (0-100), no formato usado pelo WhatsApp. */
export async function waveform (file, samples = 64) {
  const raw = `${file}.pcm`
  await ffmpeg(['-i', file, '-ac', '1', '-ar', '8000', '-f', 's16le', raw])
  const pcm = await readFile(raw)
  await rm(raw, { force: true })
  const count = Math.floor(pcm.length / 2)
  const bars = new Uint8Array(samples)
  if (!count) return bars
  const block = Math.max(1, Math.floor(count / samples))
  const avgs = []
  for (let i = 0; i < samples; i++) {
    let sum = 0
    for (let j = 0; j < block && (i * block + j) < count; j++) {
      sum += Math.abs(pcm.readInt16LE((i * block + j) * 2))
    }
    avgs.push(sum / block)
  }
  const max = Math.max(...avgs) || 1
  avgs.forEach((v, i) => { bars[i] = Math.round((v / max) * 100) })
  return bars
}

/** Grava um buffer num arquivo da pasta temporária. */
export async function saveTmp (dir, name, buffer) {
  const file = path.join(dir, name)
  await writeFile(file, buffer)
  return file
}
