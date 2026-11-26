# Gerador de figurinha com áudio 🔊

Bot de WhatsApp que transforma **fotos, vídeos, GIFs e figurinhas** em figurinhas,
**com ou sem áudio**:

| Você manda | Sai |
|---|---|
| Foto | Figurinha **estática** |
| Vídeo / GIF | Figurinha **animada** (até 10 s, em loop) |
| Figurinha | A mesma figurinha, agora com áudio |

Áudio: **sem áudio**, **o áudio do próprio vídeo**, ou **outro áudio** que você manda
(arquivo de áudio ou mensagem de voz gravada na hora).

## Como usar (no WhatsApp)

1. Mande uma foto, vídeo, GIF ou figurinha para o número do bot.
2. Ele responde com um menu:
   ```
   1 – Figurinha sem áudio
   2 – Com o áudio do próprio vídeo      (só aparece se o vídeo tiver som)
   3 – Trocar o áudio (mande outro áudio depois)
   ```
3. Responda com o número. Na opção 3 é só mandar o áudio em seguida.

Também funciona mandando **o áudio primeiro** e a mídia depois.

Atalhos (na legenda da mídia ou respondendo a uma mídia com o comando):

| Comando | Faz |
|---|---|
| `!fig` | figurinha sem áudio |
| `!som` | figurinha com o áudio do vídeo |
| `!audio` | figurinha com outro áudio (o bot pede o áudio) |
| `!cancelar` | descarta o que foi enviado |
| `!ajuda` | mostra a ajuda |

Em grupos o bot só responde a comandos (ou a quem já começou uma conversa com ele).

## Rodando

Requisitos: **Node.js 20+** e **FFmpeg** com `libwebp` e `libopus`
(`apt install ffmpeg` no Debian/Ubuntu já vem com os dois).

```bash
npm install
npm start
```

Escaneie o QR code que aparece no terminal em **WhatsApp › Aparelhos conectados ›
Conectar aparelho**. A sessão fica salva na pasta `auth/`.

Prefere código de pareamento? Defina `PAIRING_NUMBER=5511999999999` no `.env`.

Com Docker:

```bash
docker build -t figurinha-audio .
docker run -it -v $PWD/auth:/app/auth figurinha-audio
```

### Configuração

Copie `.env.example` para `.env`. Principais opções:

| Variável | Padrão | Descrição |
|---|---|---|
| `MAX_VIDEO_SECONDS` | 10 | Duração máxima da figurinha animada |
| `MAX_AUDIO_SECONDS` | 10 | Duração máxima do áudio |
| `MAX_WEBP_KB` | 500 | Tamanho máximo do webp (o bot reduz qualidade/fps até caber) |
| `STICKER_FIT` | contain | `contain` encaixa com fundo transparente, `cover` corta em quadrado |
| `STICKER_PACK` / `STICKER_AUTHOR` | — | Nome do pacote e autor exibidos na figurinha |
| `SOUND_STICKER_FORMAT` | wrapped | Formato do protobuf (veja abaixo) |
| `ALLOW_GROUPS` | true | Responder em grupos |

## Testes

```bash
npm test
```

Cobrem a conversão com FFmpeg, o formato do protobuf e o fluxo da conversa.

## ⚠️ Sobre o formato das figurinhas com som

As figurinhas com som ainda estão **em beta** no WhatsApp (nov/2026) e o formato
**não é oficial nem documentado**. O Baileys também não tem esses campos. Este bot
usa o formato levantado por engenharia reversa pela comunidade, que foi reportado
funcionando no Android e iOS:

```
Message
 └─ 134 audioStickerMessage (FutureProofMessage)
      └─ 1 message
           └─ 26 stickerMessage
                └─ 26 audioMessage   (Ogg/Opus)
```

A codificação é feita em `src/soundSticker.js`, que envolve `proto.Message.encode`
sem alterar o `node_modules`. Se o WhatsApp mudar algo e o som parar de chegar,
teste `SOUND_STICKER_FORMAT=flat` (`Message.stickerMessage.audioMessage`, sem o
campo 134).

Quem recebe precisa de uma versão do WhatsApp com suporte a figurinhas com som;
nas outras aparece só a imagem. Como todo bot não oficial, use um número que você
aceite arriscar: o WhatsApp pode banir contas que usam clientes não oficiais.
