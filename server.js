// Eco — mensageiro efêmero. Nada persiste.
//
// Modelo de privacidade do servidor:
//   - Nao ha banco de dados. Tudo vive em RAM e morre com o processo.
//   - As "salas" sao identificadas apenas pelo SHA-256 da frase-sala
//     (o cliente envia o hash, nunca a frase). O servidor nao consegue
//     abrir a sala mesmo que queira.
//   - O corpo das mensagens chega cifrado (AES-256-GCM, chave derivada
//     da frase no aparelho). O servidor so repassa o ciphertext.
//   - Nenhum log de conteudo, nenhuma analytics, nenhum numero de telefone.

const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { WebSocketServer } = require('ws');

const PORT = process.env.PORT || 8080;
const MAX_MSG_BYTES = 20000;   // ciphertext maximo por mensagem
const IDLE_ROOM_MS = 30 * 60 * 1000; // sala sem gente e esquecida da memoria

const rooms = new Map(); // roomId -> { clients:Set<ws>, createdAt }

function getRoom(id) {
  let r = rooms.get(id);
  if (!r) {
    r = { clients: new Set(), createdAt: Date.now(), lastActivity: Date.now() };
    rooms.set(id, r);
  }
  return r;
}

function membersOf(r) {
  return [...r.clients].map((c) => ({ alias: c.alias, uid: c.uid }));
}

function broadcast(r, data, except) {
  const s = JSON.stringify(data);
  for (const c of r.clients) {
    if (c !== except && c.readyState === 1) c.send(s);
  }
}

function send(c, data) {
  if (c.readyState === 1) c.send(JSON.stringify(data));
}

// ---- HTTP: serve o PWA (estatico, sem cache) ----
const server = http.createServer((req, res) => {
  if (req.method !== 'GET') { res.writeHead(405).end(); return; }
  let p = req.url.split('?')[0];
  if (p === '/') p = '/index.html';
  const f = path.join(__dirname, 'public', path.normalize(p).replace(/^(\.\.[/\\])+/, ''));
  if (!f.startsWith(path.join(__dirname, 'public'))) { res.writeHead(403).end(); return; }
  fs.readFile(f, (err, buf) => {
    if (err) { res.writeHead(404).end(); return; }
    const types = {
      '.html': 'text/html; charset=utf-8',
      '.js': 'text/javascript; charset=utf-8',
      '.css': 'text/css; charset=utf-8',
      '.webmanifest': 'application/manifest+json',
      '.svg': 'image/svg+xml',
      '.png': 'image/png',
    };
    res.writeHead(200, {
      'Content-Type': types[path.extname(f)] || 'application/octet-stream',
      'Cache-Control': 'no-store',
      'X-Content-Type-Options': 'nosniff',
    });
    res.end(buf);
  });
});

// ---- WebSocket: o relogio de sala ----
const wss = new WebSocketServer({ server });

wss.on('connection', (ws) => {
  ws.uid = crypto.randomBytes(8).toString('hex');
  ws.isAlive = true;
  ws.on('pong', () => { ws.isAlive = true; });

  ws.on('message', (raw) => {
    if (raw.length > MAX_MSG_BYTES + 512) return;
    let m;
    try { m = JSON.parse(raw); } catch { return; }
    if (!m || typeof m.t !== 'string') return;

    if (m.t === 'join') {
      // O cliente envia roomId = SHA-256(frase-sala) truncado. A frase nunca sai do aparelho.
      if (typeof m.room !== 'string' || !/^[a-f0-9]{32}$/.test(m.room)) return;
      if (rooms.size > 500) return; // limite de salas simultaneas
      const alias = String(m.alias || '').slice(0, 24).trim() || 'anonimo';
      ws.room = m.room;
      ws.alias = alias;
      const r = getRoom(m.room);
      r.clients.add(ws);
      send(ws, { t: 'joined', uid: ws.uid, members: membersOf(r) });
      broadcast(r, { t: 'presence', members: membersOf(r) });

    } else if (m.t === 'msg') {
      if (!ws.room) return;
      if (typeof m.iv !== 'string' || typeof m.ct !== 'string') return;
      if (m.iv.length > 64 || m.ct.length > MAX_MSG_BYTES) return;
      const r = rooms.get(ws.room);
      if (!r) return;
      r.lastActivity = Date.now();
      // O servidor ve so {iv, ct}: nao sabe o que foi dito, nem para quem.
      broadcast(r, { t: 'msg', from: ws.alias, uid: ws.uid, iv: m.iv, ct: m.ct, ts: Date.now() }, ws);

    } else if (m.t === 'typing') {
      if (!ws.room) return;
      const r = rooms.get(ws.room);
      if (r) broadcast(r, { t: 'typing', alias: ws.alias }, ws);

    } else if (m.t === 'burn') {
      if (!ws.room) return;
      const r = rooms.get(ws.room);
      if (!r) return;
      broadcast(r, { t: 'burned', by: ws.alias });
      for (const c of r.clients) c.room = null;
      rooms.delete(ws.room);
    }
  });

  ws.on('close', () => {
    if (ws.room && rooms.has(ws.room)) {
      const r = rooms.get(ws.room);
      r.clients.delete(ws);
      if (r.clients.size === 0) rooms.delete(ws.room);
      else broadcast(r, { t: 'presence', members: membersOf(r) });
    }
  });
});

// limpeza: salas vazias ou adormecidas saem da memoria
setInterval(() => {
  const now = Date.now();
  for (const [id, r] of rooms) {
    if (r.clients.size === 0 || now - r.lastActivity > IDLE_ROOM_MS) {
      rooms.delete(id);
    }
  }
}, 60 * 1000);

// keepalive dos websockets
setInterval(() => {
  wss.clients.forEach((ws) => {
    if (!ws.isAlive) { ws.terminate(); return; }
    ws.isAlive = false;
    ws.ping();
  });
}, 30000);

server.listen(PORT, () => console.log(`eco no ar :${PORT} — nada persiste`));
