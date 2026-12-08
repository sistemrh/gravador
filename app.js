/* Eco — tudo no aparelho. O servidor nunca vê a frase nem o texto. */
'use strict';

const TTL_LABEL = { 60: '1 min', 300: '5 min', 0: 'sessão' };
let S = null; // estado: { ws, uid, alias, roomHash, key, ttl, room }

const $ = (id) => document.getElementById(id);
const gate = $('gate'), app = $('app');

// ---------- cripto (WebCrypto, local) ----------
const enc = new TextEncoder(), dec = new TextDecoder();
const b64 = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf)));
const unb64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));

async function deriveKeys(passphrase, roomHash) {
  const base = await crypto.subtle.importKey('raw', enc.encode(passphrase), 'PBKDF2', false, ['deriveBits', 'deriveKey']);
  const salt = enc.encode(roomHash);
  const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: 150000 }, base, 256);
  const key = await crypto.subtle.importKey('raw', bits, 'AES-GCM', false, ['encrypt', 'decrypt']);
  const check = b64(await crypto.subtle.digest('SHA-256', bits)).slice(0, 12);
  return { key, check };
}

async function seal(key, text) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, enc.encode(text));
  return { iv: b64(iv), ct: b64(ct) };
}

async function unseal(key, iv, ct) {
  try {
    const pt = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: unb64(iv) }, key, unb64(ct));
    return dec.decode(pt);
  } catch { return null; } // chave errada ou bagunça — descarta
}

// ---------- hash da sala (o que o servidor vê) ----------
async function roomHash(pass) {
  const d = await crypto.subtle.digest('SHA-256', enc.encode('eco:v1:' + pass));
  return b64(d).replace(/[^a-zA-Z0-9]/g, '').slice(0, 32).toLowerCase();
}

// ---------- servidor ----------
// - No servidor próprio (dev): o WS é o mesmo host.
// - No site (Pages): endereço vem de ./servidor.json (publicado pelo workflow).
// - No APK (file://): interface embutida; endereço vem do servidor.json
//   publicado no branch gh-pages (raw.githubusercontent responde com CORS *).
const IS_APK = location.protocol === 'file:';
const ON_PAGES = /github\.io$/.test(location.hostname);
const REMOTE_MODE = IS_APK || ON_PAGES;
let SERVER = '';

async function resolveServer() {
  if (IS_APK) {
    try {
      const j = await fetch('https://raw.githubusercontent.com/sistemrh/gravador/gh-pages/servidor.json', { cache: 'no-store' }).then((r) => r.json());
      if (j && j.url) return String(j.url);
    } catch { /* sem servidor publicado */ }
    return localStorage.getItem('eco.servidor') || '';
  }
  if (ON_PAGES) {
    try {
      const j = await fetch('./servidor.json', { cache: 'no-store' }).then((r) => r.json());
      if (j && j.url) return String(j.url);
    } catch { /* sem servidor publicado */ }
    return localStorage.getItem('eco.servidor') || '';
  }
  return location.origin;
}

// ---------- entrar ----------
$('enter').addEventListener('click', async () => {
  const alias = $('alias').value.trim();
  const pass = $('room').value.trim();
  const err = $('gateErr');
  if (!pass || pass.length < 4) { err.textContent = 'A frase da sala precisa de pelo menos 4 caracteres.'; return; }
  if (REMOTE_MODE) {
    const typed = $('server').value.trim().replace(/\/$/, '');
    if (typed) { SERVER = typed; localStorage.setItem('eco.servidor', typed); }
    if (!SERVER) { err.textContent = 'Nenhum servidor ao vivo. Dispare o workflow “Eco ao vivo” e aguarde, ou digite o endereço.'; return; }
  }
  err.textContent = 'Derivando chaves…';
  try {
    const rh = await roomHash(pass);
    const { key, check } = await deriveKeys(pass, rh);
    openSocket({ alias, roomHash: rh, key, check, ttl: parseInt($('ttl').value, 10) });
  } catch (e) {
    err.textContent = 'Seu navegador não suporta criptografia segura (precisa de HTTPS).';
  }
});
$('room').addEventListener('keydown', (e) => { if (e.key === 'Enter') $('enter').click(); });

function openSocket(cfg) {
  const base = SERVER || location.origin;
  const wsUrl = base.replace(/^http/, 'ws') + '/ws';
  const ws = new WebSocket(wsUrl);
  ws.onopen = () => ws.send(JSON.stringify({ t: 'join', room: cfg.roomHash, alias: cfg.alias }));
  ws.onclose = () => { if (S) note('Conexão perdida. Recarregue a página para reconectar.'); };
  ws.onerror = () => { if (!S) $('gateErr').textContent = 'Não consegui falar com o servidor ' + base; };
  ws.onmessage = (e) => onServer(JSON.parse(e.data));
  S = { ...cfg, ws, server: base };
}

function onServer(m) {
  if (m.t === 'joined') {
    S.uid = m.uid;
    gate.classList.add('hidden');
    app.classList.remove('hidden');
    $('roomLabel').textContent = 'sala ' + S.roomHash.slice(0, 6) + '… · ' + (TTL_LABEL[S.ttl] || '');
    renderPresence(m.members);
  } else if (m.t === 'presence') {
    renderPresence(m.members);
  } else if (m.t === 'msg') {
    renderIncoming(m);
  } else if (m.t === 'typing') {
    flashTyping(m.alias);
  } else if (m.t === 'burned') {
    wipe('🔥 ' + (m.by || 'alguém') + ' queimou a sala. Nada restou.');
  }
}

// ---------- envio ----------
$('send').addEventListener('click', sendMsg);
$('text').addEventListener('keydown', (e) => { if (e.key === 'Enter') sendMsg(); });
$('text').addEventListener('input', () => {
  if (S && S.ws.readyState === 1) S.ws.send(JSON.stringify({ t: 'typing' }));
});

async function sendMsg() {
  const text = $('text').value.trim();
  if (!text || !S) return;
  const { iv, ct } = await seal(S.key, text);
  S.ws.send(JSON.stringify({ t: 'msg', iv, ct }));
  addBubble({ mine: true, from: S.alias, text, ts: Date.now(), ttl: S.ttl });
  $('text').value = '';
}

$('burn').addEventListener('click', () => {
  if (confirm('Queimar a sala apaga TUDO para TODOS agora. Confirmar?')) {
    S.ws.send(JSON.stringify({ t: 'burn' }));
  }
});

// ---------- render ----------
function renderPresence(members) {
  $('presence').textContent = members.length + ' presente(s): ' + members.map((x) => x.alias).join(', ');
}

async function renderIncoming(m) {
  const text = await unseal(S.key, m.iv, m.ct);
  if (text == null) return; // veio de quem tem outra frase
  $('keyOk').classList.remove('hidden');
  addBubble({ mine: false, from: m.from, text, ts: m.ts, ttl: S.ttl });
}

function addBubble({ mine, from, text, ts, ttl }) {
  const el = document.createElement('div');
  el.className = 'bubble ' + (mine ? 'mine' : 'theirs');
  const meta = document.createElement('div');
  meta.className = 'meta';
  meta.textContent = (mine ? 'você' : from) + ' · ' + new Date(ts).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
  const body = document.createElement('div');
  body.className = 'body';
  body.textContent = text; // nunca innerHTML — zero XSS
  el.append(meta, body);

  if (ttl > 0) {
    const burnAt = ts + ttl * 1000;
    const timer = document.createElement('div');
    timer.className = 'timer';
    el.append(timer);
    const tick = () => {
      const left = burnAt - Date.now();
      if (left <= 0) { el.classList.add('dying'); setTimeout(() => el.remove(), 600); return; }
      timer.textContent = '✦ some em ' + Math.ceil(left / 1000) + 's';
    };
    tick();
    el.dataset.timer = setInterval(tick, 1000);
  }
  $('msgs').append(el);
  $('msgs').scrollTop = $('msgs').scrollHeight;
}

let typingTimer = null;
function flashTyping(alias) {
  const old = $('typingNote'); if (old) old.remove();
  const n = document.createElement('div');
  n.id = 'typingNote'; n.className = 'typing';
  n.textContent = alias + ' está digitando…';
  $('msgs').append(n);
  clearTimeout(typingTimer);
  typingTimer = setTimeout(() => n.remove(), 2000);
}

function note(text) {
  const n = document.createElement('div');
  n.className = 'system';
  n.textContent = text;
  $('msgs').append(n);
  $('msgs').scrollTop = $('msgs').scrollHeight;
}

function wipe(text) {
  for (const el of document.querySelectorAll('.bubble')) clearInterval(el.dataset.timer);
  $('msgs').innerHTML = '';
  note(text);
  $('presence').textContent = 'sala queimada — entre com a frase novamente ou recarregue';
}

// ---------- inicialização ----------
(async () => {
  if (REMOTE_MODE) {
    $('serverRow').classList.remove('hidden');
    const s = await resolveServer();
    SERVER = s;
    if (s) $('server').value = s;
    if (ON_PAGES && !IS_APK) $('apkLink').hidden = false;
  }
})();
