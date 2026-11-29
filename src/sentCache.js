/**
 * Guarda as últimas mensagens enviadas para o Baileys conseguir reenviar
 * quando o destinatário pede retry (getMessage). O objeto guardado mantém o
 * marcador do áudio, então o reenvio também sai como figurinha com som.
 */
const MAX = 500
const cache = new Map()

export function rememberSent (msg) {
  if (!msg?.key?.id) return
  cache.set(msg.key.id, msg.message)
  markOwn(msg)
  if (cache.size > MAX) cache.delete(cache.keys().next().value)
}

/** IDs de tudo que o bot enviou (respostas, reações, figurinhas), para não responder a si mesmo. */
const own = new Set()
export function markOwn (msg) {
  const id = msg?.key?.id
  if (!id) return
  own.add(id)
  if (own.size > MAX) own.delete(own.values().next().value)
}
export function isOwn (id) {
  return own.has(id)
}

export function getSent (id) {
  return cache.get(id)
}
