/**
 * A libsignal (usada pelo Baileys) escreve no console as sessões de criptografia
 * inteiras, com chaves privadas. Isso iria parar no log que o usuário compartilha.
 * Aqui essas mensagens são reduzidas ao texto (sem os objetos) ou descartadas.
 */
const SIGNAL = /^(Closing session|Opening session|Migrating session|Removing old closed session|Closing open session|Closing stale open session|Decrypted message with closed session|Session already|Failed to decrypt message with any known session|Session error|Unhandled bucket type|WARNING: Expected pubkey)/

const strip = args => [args[0], ...args.slice(1).filter(a => a instanceof Error).map(e => e.message)]

for (const level of ['log', 'info', 'debug', 'warn', 'error']) {
  const original = console[level].bind(console)
  console[level] = (...args) => {
    if (typeof args[0] === 'string' && SIGNAL.test(args[0])) {
      // abrir/fechar sessão é rotina: não vale uma linha no log
      if (level === 'log' || level === 'info' || level === 'debug') return
      return original(...strip(args))
    }
    return original(...args)
  }
}
