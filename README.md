# Eco — mensageiro efêmero

**As mensagens vivem pouco. A sala é a senha. Sem número, sem cadastro, sem histórico.**

Eco é um mensageiro de tempo real parecido com o WhatsApp por fora — bolhas, "digitando…", PWA instalável no celular — mas com um modelo de privacidade invertido em relação aos grandes:

| | WhatsApp | **Eco** |
|---|---|---|
| Identidade | seu número de telefone | **um apelido** (nada mais) |
| Histórico | guardado para sempre | **não existe** — nada toca disco |
| Quem lê as mensagens | o destinatário (E2E) | **o destinatário (E2E) — e o servidor não vê nem o nome da sala** |
| Convidar alguém | seu contato exposto | **compartilhe só a frase da sala** |
| Quando as mensagens morrem | você configura (e esquece) | **por padrão: 1 ou 5 minutos, com contagem regressiva visível** |
| Banco de dados | central | **nenhum — o servidor é um relógio de RAM** |

## Como funciona (o modelo de privacidade)

1. **A sala é a frase.** Quem sabe a frase entra; quem não sabe nem sabe que a sala existe. O cliente calcula `SHA-256(frase)` e envia **só o hash** — o servidor nunca vê a frase e não poderia "abrir" a sala.
2. **A chave nasce no seu aparelho.** Do par *frase + hash* o cliente deriva (PBKDF2, 150 mil iterações) uma chave AES-256-GCM. Toda mensagem é cifrada **antes** de sair do celular.
3. **O servidor é surdo.** Ele só vê `{iv, ciphertext}` e repassa. Não há banco de dados, não há log de conteúdo, não há analytics.
4. **Mensagens com relógio.** Cada bolha mostra "✦ some em Xs" e se desintegra sozinha — nem o servidor sabe quando, porque nem sabe o que é.
5. **🔥 Queimar sala.** Um toque apaga tudo, para todos, agora.

## Rodar

```bash
npm install
npm start           # http://localhost:8080
```

No celular, o cliente exige **HTTPS** (WebCrypto não roda em HTTP simples) — use um túnel:

```bash
npx localtunnel --port 8080    # ou cloudflared tunnel --url http://localhost:8080
```

Abra no navegador do celular → "Adicionar à tela inicial" → vira um app.

## Site + APK (tudo automático pelo GitHub)

| O que | Como | Onde |
|---|---|---|
| **Site (PWA)** | workflow `🌐 Site` publica `web/` no branch `gh-pages` | `https://sistemrh.github.io/gravador/` |
| **Servidor ao vivo** | workflow `🟢 Eco ao vivo` sobe o servidor no Actions + túnel e publica a URL em `servidor.json` no site — **o site e o app acham o servidor sozinhos** | link aparece no Summary do run |
| **APK Android** | workflow `📦 APK` compila o wrapper (`android/`) e publica em `download/eco.apk` no site | `https://sistemrh.github.io/gravador/download/eco.apk` |

Ativar o Pages uma única vez: **Settings → Pages → Source: Deploy from branch → `gh-pages` / `/ (root)`**.

## Estrutura

```
server.js          relógio de salas em RAM (Node + ws)
web/               PWA: index.html, app.js (WebCrypto), style.css, manifest, sw.js
android/           app Android nativo (WebView) que abre o site
.github/workflows/ eco-live (servidor + túnel), deploy-site (Pages), build-apk
```

## Roadmap

- [x] **Fase 1 — núcleo privado:** salas por frase, E2E AES-GCM, efemeridade com contagem, presença, "digitando…", PWA
- [ ] **Fase 2 — agentes IA como participantes:** convide um agente (ex.: Adner) para a sala
- [ ] **Fase 3 — identidade com chaves persistentes:** par de chaves no dispositivo, "me siga pelo alias"
- [ ] **Fase 4 — modo rede viva:** o servidor sobe em janelas gratuitas e o cliente reconecta quando a rede acorda
- [ ] **Fase 5 — mesh offline:** Bluetooth/WiFi Direct quando não há internet

## Limitações honestas (fase 1)

- Quem tem a frase pode copiar/colar o conteúdo manualmente — como em qualquer mensageiro.
- O apelido é visível na sala (texto plano). Não é anonimato contra quem está dentro.
- Sem verificação de chave fora da banda (fase 3) — a frase forte é a segurança hoje.
- Sem histórico: saiu da sala, perdeu o que rolou. **É proposital.**
