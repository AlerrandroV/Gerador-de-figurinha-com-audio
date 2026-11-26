/**
 * Estado do bot exposto ao painel de administração:
 * conexão, QR code, estatísticas, figurinhas recentes e logs.
 */
import { existsSync, readFileSync, writeFileSync } from 'node:fs'
import path from 'node:path'
import { Writable } from 'node:stream'
import { config } from './config.js'

const statsFile = path.join(path.dirname(config.settingsFile), 'stats.json')

function loadStats () {
  const empty = { total: 0, withAudio: 0, animated: 0, static: 0, errors: 0 }
  try {
    return existsSync(statsFile) ? { ...empty, ...JSON.parse(readFileSync(statsFile, 'utf8')) } : empty
  } catch {
    return empty
  }
}

export const state = {
  /** connecting | qr | open | closed */
  connection: 'connecting',
  qr: null,
  pairingCode: null,
  me: null,
  startedAt: Date.now(),
  connectedAt: null,
  paused: false,
  stats: loadStats(),
  /** @type {{ ts: number, chat: string, group: boolean, kind: string, animated: boolean, audio: string, ok: boolean }[]} */
  recent: [],
  /** socket atual (preenchido pelo index.js) */
  sock: null
}

let saveTimer
function saveStats () {
  clearTimeout(saveTimer)
  saveTimer = setTimeout(() => {
    try { writeFileSync(statsFile, JSON.stringify(state.stats)) } catch {}
  }, 1000)
  saveTimer.unref?.()
}

/** Esconde parte do número para não expor contatos no painel. */
export function maskJid (jid = '') {
  const [user] = jid.split('@')
  const digits = user.split(':')[0]
  if (jid.endsWith('@g.us')) return 'Grupo'
  if (digits.length <= 6) return digits
  return `${digits.slice(0, 4)}•••${digits.slice(-3)}`
}

export function recordSticker ({ jid, kind, animated, audio, ok }) {
  if (ok) {
    state.stats.total++
    if (audio !== 'none') state.stats.withAudio++
    if (animated) state.stats.animated++
    else state.stats.static++
  } else {
    state.stats.errors++
  }
  state.recent.unshift({ ts: Date.now(), chat: maskJid(jid), group: jid.endsWith('@g.us'), kind, animated, audio, ok })
  state.recent.length = Math.min(state.recent.length, 50)
  saveStats()
}

// ---------------------------------------------------------------- logs

const LOG_MAX = 300
let seq = 0
export const logs = []
const LEVELS = { 10: 'trace', 20: 'debug', 30: 'info', 40: 'warn', 50: 'error', 60: 'fatal' }

/** Stream para o pino que guarda as últimas linhas de log em memória. */
export const logBuffer = new Writable({
  write (chunk, _enc, cb) {
    for (const line of chunk.toString().split('\n')) {
      if (!line) continue
      try {
        const o = JSON.parse(line)
        const err = o.err?.message ? `: ${o.err.message}` : ''
        logs.push({ seq: ++seq, ts: o.time, level: LEVELS[o.level] || String(o.level), msg: `${o.msg || ''}${err}` })
      } catch {
        logs.push({ seq: ++seq, ts: Date.now(), level: 'info', msg: line })
      }
      if (logs.length > LOG_MAX) logs.shift()
    }
    cb()
  }
})

export function logsSince (after = 0) {
  return logs.filter(l => l.seq > after)
}
