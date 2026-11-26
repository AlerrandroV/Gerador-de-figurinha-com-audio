/**
 * API HTTP do painel de administração (usada pelo app Android).
 * Só sobe se ADMIN_PORT estiver definido. Todas as rotas exigem
 * "Authorization: Bearer <ADMIN_TOKEN>".
 */
import { timingSafeEqual } from 'node:crypto'
import http from 'node:http'
import { config, EDITABLE, editableConfig, updateConfig } from './config.js'
import { logsSince, state } from './state.js'

let actions = {}

function json (res, status, body) {
  const data = JSON.stringify(body)
  res.writeHead(status, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' })
  res.end(data)
}

function authorized (req) {
  if (!config.adminToken) return false
  const given = Buffer.from((req.headers.authorization || '').replace(/^Bearer\s+/i, ''))
  const expected = Buffer.from(config.adminToken)
  return given.length === expected.length && timingSafeEqual(given, expected)
}

async function readJson (req) {
  let size = 0
  const chunks = []
  for await (const c of req) {
    size += c.length
    if (size > 64 * 1024) throw new Error('corpo muito grande')
    chunks.push(c)
  }
  const text = Buffer.concat(chunks).toString() || '{}'
  return JSON.parse(text)
}

function status () {
  return {
    connection: state.connection,
    qr: state.connection === 'qr' ? state.qr : null,
    pairingCode: state.connection !== 'open' ? state.pairingCode : null,
    me: state.me,
    paused: state.paused,
    startedAt: state.startedAt,
    connectedAt: state.connectedAt,
    uptimeSeconds: Math.round(process.uptime()),
    nodeVersion: process.version,
    stats: state.stats
  }
}

const routes = {
  'GET /api/status': () => status(),
  'GET /api/recent': () => ({ items: state.recent }),
  'GET /api/logs': (_req, url) => ({ items: logsSince(Number(url.searchParams.get('after')) || 0) }),
  'GET /api/config': () => ({ values: editableConfig(), schema: EDITABLE }),
  'PUT /api/config': async req => ({ values: updateConfig(await readJson(req)) }),
  'POST /api/pause': async req => {
    const { paused } = await readJson(req)
    state.paused = !!paused
    return status()
  },
  'POST /api/pairing': async req => {
    const { number } = await readJson(req)
    const digits = String(number || '').replace(/\D/g, '')
    if (digits.length < 10) throw Object.assign(new Error('Número inválido. Use DDI + DDD + número.'), { status: 400 })
    if (!actions.requestPairing) throw new Error('Bot não iniciado')
    return { code: await actions.requestPairing(digits) }
  },
  'POST /api/logout': async () => {
    if (!actions.logout) throw new Error('Bot não iniciado')
    await actions.logout()
    return { ok: true }
  },
  'POST /api/restart': async () => {
    if (!actions.restart) throw new Error('Bot não iniciado')
    await actions.restart()
    return { ok: true }
  }
}

/**
 * @param {{ requestPairing: (n: string) => Promise<string>, logout: () => Promise<void>, restart: () => Promise<void> }} handlers
 */
export function startAdmin (handlers, logger) {
  if (!config.adminPort) return null
  if (!config.adminToken) {
    logger.warn('ADMIN_PORT definido sem ADMIN_TOKEN: painel desativado')
    return null
  }
  const server = createAdminServer(handlers)
  server.listen(config.adminPort, config.adminHost, () => {
    logger.info(`Painel de administração em http://${config.adminHost}:${config.adminPort}`)
  })
  return server
}

/** Cria o servidor HTTP do painel (sem iniciar). */
export function createAdminServer (handlers) {
  actions = handlers
  return http.createServer(async (req, res) => {
    const url = new URL(req.url, 'http://localhost')
    if (url.pathname === '/health') return json(res, 200, { ok: true })
    if (!authorized(req)) return json(res, 401, { error: 'não autorizado' })
    const route = routes[`${req.method} ${url.pathname}`]
    if (!route) return json(res, 404, { error: 'rota não encontrada' })
    try {
      json(res, 200, await route(req, url))
    } catch (err) {
      json(res, err.status || 400, { error: err.message })
    }
  })
}
