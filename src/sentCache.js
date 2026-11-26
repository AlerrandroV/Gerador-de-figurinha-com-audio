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
  if (cache.size > MAX) cache.delete(cache.keys().next().value)
}

export function getSent (id) {
  return cache.get(id)
}
