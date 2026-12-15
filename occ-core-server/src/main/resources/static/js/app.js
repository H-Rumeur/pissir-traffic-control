// Avvio della web app: autenticazione, layout, routing (hash) e notifiche in tempo reale.
import { api, onNonAutenticato } from './api.js';
import { icon } from './icons.js';
import { store, subscribe, onEvento, avvia, ferma, aggiorna } from './store.js';
import { chiudiOverlay, esc, toast } from './ui.js';
import panoramica from './views/panoramica.js';
import treni from './views/treni.js';
import stazioni from './views/stazioni.js';
import tratte from './views/tratte.js';
import guasti from './views/guasti.js';
import allarmi from './views/allarmi.js';
import storico from './views/storico.js';

const ROTTE = {
  panoramica: { vista: panoramica, ico: 'dashboard', nome: 'Panoramica' },
  treni: { vista: treni, ico: 'train', nome: 'Treni' },
  stazioni: { vista: stazioni, ico: 'station', nome: 'Stazioni' },
  tratte: { vista: tratte, ico: 'route', nome: 'Tratte' },
  guasti: { vista: guasti, ico: 'wrench', nome: 'Guasti', badge: (s) => s.kpi.guastiAperti },
  allarmi: { vista: allarmi, ico: 'bell', nome: 'Allarmi', badge: (s) => s.kpi.allarmiAttivi, critico: (s) => s.kpi.allarmiCritici > 0 },
  storico: { vista: storico, ico: 'history', nome: 'Storico transiti' },
};

const app = document.getElementById('app');
let vistaCorrente = null;
let rottaCorrente = null;
let annullaIscrizione = null;
let timerOrologio = null;

// =====================================================================================  tema

function tema() { return document.documentElement.dataset.theme; }
function cambiaTema() {
  const nuovo = tema() === 'dark' ? 'light' : 'dark';
  document.documentElement.dataset.theme = nuovo;
  try { localStorage.setItem('occ.tema', nuovo); } catch (e) { /* preferenza non salvabile */ }
  document.querySelectorAll('[data-tema]').forEach(b => { b.innerHTML = icon(nuovo === 'dark' ? 'sun' : 'moon', 18); });
}

// =====================================================================================  login

function mostraLogin(messaggio = '') {
  ferma();
  annullaIscrizione?.();
  clearInterval(timerOrologio);
  chiudiOverlay();
  vistaCorrente?.destroy?.();
  vistaCorrente = null;
  rottaCorrente = null;
  document.title = 'Accesso · OCC Centrale Operativa';
  app.innerHTML = `
    <div class="login">
      <section class="login-art" aria-hidden="true">
        <svg class="rails" viewBox="0 0 800 900" preserveAspectRatio="xMidYMid slice">
          <defs><linearGradient id="lg" x1="0" x2="1"><stop offset="0" stop-color="#3b82f6" stop-opacity=".0"/><stop offset=".5" stop-color="#3b82f6" stop-opacity=".55"/><stop offset="1" stop-color="#6366f1" stop-opacity=".0"/></linearGradient></defs>
          <g fill="none" stroke="#2a3b58" stroke-width="2">
            <path d="M-50 700 C 200 640, 320 520, 480 470 S 760 380, 900 300"/><path d="M-50 560 C 150 560, 300 470, 470 470"/>
            <path d="M120 950 C 180 780, 300 640, 480 470"/><path d="M480 470 C 560 560, 640 700, 700 950"/><path d="M480 470 C 520 330, 600 220, 850 120"/>
          </g>
          <g fill="none" stroke="url(#lg)" stroke-width="3"><path d="M-50 700 C 200 640, 320 520, 480 470 S 760 380, 900 300"><animate attributeName="stroke-dasharray" values="0 1600;1600 0" dur="6s" repeatCount="indefinite"/></path></g>
          <g fill="#0b1220" stroke="#60a5fa" stroke-width="3"><circle cx="480" cy="470" r="9"/><circle cx="262" cy="585" r="7"/><circle cx="690" cy="392" r="7"/><circle cx="600" cy="245" r="7"/><circle cx="215" cy="760" r="7"/></g>
        </svg>
        <div class="brand"><div class="brand-mark">${icon('train', 20)}</div><div><div class="brand-title">OCC Ferrovia</div><div class="brand-sub">Centrale Operativa</div></div></div>
        <div class="login-claim">
          <h2>Il traffico ferroviario, in tempo reale.</h2>
          <p>Posizione dei convogli, stato delle stazioni, ritardi e guasti in un'unica console operativa.</p>
        </div>
        <div class="login-feats">
          <span>${icon('radio', 16)} Telemetria MQTT</span><span>${icon('shield', 16)} Canali cifrati TLS</span><span>${icon('bell', 16)} Allarmi automatici</span>
        </div>
      </section>
      <section class="login-form-side">
        <div class="login-card">
          <div><h1>Accedi alla console</h1><p class="lead">Utilizzare le credenziali assegnate dalla centrale.</p></div>
          <form novalidate>
            <div class="field"><label for="u">Nome utente</label>
              <div class="input-icon">${icon('user', 16)}<input id="u" class="input" autocomplete="username" required autofocus></div></div>
            <div class="field"><label for="p">Password</label>
              <div class="input-icon" style="position:relative">${icon('lock', 16)}<input id="p" class="input" type="password" autocomplete="current-password" required style="padding-right:44px">
                <button type="button" class="btn btn-ghost btn-icon btn-sm pwd-toggle" data-mostra aria-label="Mostra password">${icon('eye', 16)}</button></div></div>
            <div data-errore>${messaggio ? `<div class="form-error">${icon('info', 16)}<span>${esc(messaggio)}</span></div>` : ''}</div>
            <button class="btn btn-primary" type="submit">Accedi ${icon('arrowRight', 16)}</button>
          </form>
          <div class="login-foot">${icon('shield', 14)} Accesso riservato al personale autorizzato. Le operazioni sono registrate.</div>
        </div>
      </section>
    </div>`;

  const form = app.querySelector('form');
  const pwd = app.querySelector('#p');
  app.querySelector('[data-mostra]').addEventListener('click', (e) => {
    const vis = pwd.type === 'password';
    pwd.type = vis ? 'text' : 'password';
    e.currentTarget.innerHTML = icon(vis ? 'eyeOff' : 'eye', 16);
  });
  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    const u = app.querySelector('#u').value.trim(), p = pwd.value;
    const errore = app.querySelector('[data-errore]');
    if (!u || !p) { errore.innerHTML = `<div class="form-error">${icon('alert', 16)}<span>Inserire nome utente e password.</span></div>`; return; }
    const btn = form.querySelector('button[type=submit]');
    btn.disabled = true;
    try {
      store.utente = await api.login(u, p);
      mostraConsole();
    } catch (err) {
      errore.innerHTML = `<div class="form-error">${icon('alert', 16)}<span>${esc(err.message)}</span></div>`;
      pwd.select();
    } finally { btn.disabled = false; }
  });
}

// =====================================================================================  console

function mostraConsole() {
  const u = store.utente;
  const iniziali = u.nome.split(/\s+/).map(p => p[0]).slice(0, 2).join('').toUpperCase();
  app.innerHTML = `
    <div class="shell">
      <aside class="sidebar" aria-label="Navigazione principale">
        <div class="brand"><div class="brand-mark">${icon('train', 20)}</div><div><div class="brand-title">OCC Ferrovia</div><div class="brand-sub">Centrale Operativa</div></div></div>
        <nav class="nav">
          <div class="nav-label">Monitoraggio</div>
          ${['panoramica', 'treni', 'stazioni', 'storico'].map(voce).join('')}
          <div class="nav-label">Operazioni</div>
          ${['allarmi', 'guasti', 'tratte'].map(voce).join('')}
        </nav>
        <div class="sidebar-foot">
          <div class="sys-status" data-sys></div>
          <div class="user-card">
            <div class="avatar">${esc(iniziali)}</div>
            <div style="flex:1;min-width:0"><div class="user-name">${esc(u.nome)}</div><div class="user-role">${u.ruolo === 'ADMIN' ? 'Amministratore' : 'Tecnico'} · ${esc(u.username)}</div></div>
            <button class="btn btn-ghost btn-icon btn-sm" data-logout title="Esci" aria-label="Esci">${icon('logout', 17)}</button>
          </div>
        </div>
      </aside>
      <div class="main">
        <header class="topbar">
          <button class="btn btn-ghost btn-icon menu-btn" data-menu aria-label="Menu">${icon('menu')}</button>
          <div><h1 data-titolo></h1><div class="subtitle" data-sottotitolo></div></div>
          <div class="topbar-right">
            <span class="live" data-live><span class="live-dot"></span><span class="txt">Tempo reale</span></span>
            <span class="clock" data-orologio></span>
            <button class="btn btn-ghost btn-icon" data-tema aria-label="Cambia tema">${icon(tema() === 'dark' ? 'sun' : 'moon', 18)}</button>
          </div>
        </header>
        <main class="content" data-contenuto></main>
      </div>
    </div>`;

  const shell = app.querySelector('.shell');
  app.querySelector('[data-menu]').addEventListener('click', () => shell.classList.toggle('nav-open'));
  app.querySelector('.nav').addEventListener('click', () => shell.classList.remove('nav-open'));
  app.querySelector('[data-tema]').addEventListener('click', cambiaTema);
  app.querySelector('[data-logout]').addEventListener('click', async () => {
    try { await api.logout(); } catch (e) { /* sessione già chiusa */ }
    store.utente = null;
    mostraLogin('Disconnessione effettuata.');
  });

  const orologio = app.querySelector('[data-orologio]');
  const tick = () => { orologio.textContent = new Date(store.ora()).toLocaleTimeString('it-IT'); };
  tick();
  timerOrologio = setInterval(tick, 1000);

  annullaIscrizione = subscribe(aggiornaShell);
  avvia();
  naviga();
}

function voce(id) {
  const r = ROTTE[id];
  return `<a href="#/${id}" data-rotta="${id}">${icon(r.ico, 18)}<span>${r.nome}</span>${r.badge ? `<span class="badge hidden" data-badge="${id}"></span>` : ''}</a>`;
}

function aggiornaShell(s) {
  const st = s.stato;
  const live = app.querySelector('[data-live]');
  if (live) live.querySelector('.live-dot').classList.toggle('off', !s.live || !!s.errore);
  if (live) live.querySelector('.txt').textContent = s.errore ? 'Centrale non raggiungibile' : s.live ? 'Tempo reale' : 'Riconnessione…';
  if (!st) return;
  for (const [id, r] of Object.entries(ROTTE)) {
    const b = app.querySelector(`[data-badge="${id}"]`);
    if (!b) continue;
    const n = r.badge(st);
    b.textContent = n;
    b.classList.toggle('hidden', !n);
    b.classList.toggle('crit', !!r.critico?.(st) || (id === 'guasti' && n > 0));
  }
  const sys = app.querySelector('[data-sys]');
  if (sys) {
    const k = st.kpi;
    sys.innerHTML = `
      <div class="sys-row"><span>${icon('radio', 14)} Broker MQTT</span><span class="chip ${k.brokerConnesso ? 'ok' : 'crit'}" style="height:20px"><span class="dot"></span>${k.brokerConnesso ? 'TLS' : 'Offline'}</span></div>
      <div class="sys-row"><span>${icon('station', 14)} Stazioni attive</span><b class="num">${st.stazioni.filter(x => !['NON_CONNESSA', 'NON_RAGGIUNGIBILE'].includes(x.stato)).length}/${k.stazioniTotali}</b></div>`;
  }
  vistaCorrente?.update?.(s);
}

// =====================================================================================  routing

function naviga() {
  if (!store.utente) return;
  const id = (location.hash.replace(/^#\/?/, '') || 'panoramica').split('?')[0];
  const rotta = ROTTE[id] ? id : 'panoramica';
  if (rotta === rottaCorrente) return;
  rottaCorrente = rotta;
  vistaCorrente?.destroy?.();
  chiudiOverlay();
  const r = ROTTE[rotta];
  app.querySelectorAll('[data-rotta]').forEach(a => a.classList.toggle('active', a.dataset.rotta === rotta));
  app.querySelector('[data-titolo]').textContent = r.vista.titolo;
  app.querySelector('[data-sottotitolo]').textContent = r.vista.sottotitolo;
  document.title = `${r.vista.titolo} · OCC Centrale Operativa`;
  const contenuto = app.querySelector('[data-contenuto]');
  contenuto.innerHTML = '';
  contenuto.scrollTop = 0;
  vistaCorrente = r.vista.mount(contenuto);
  if (store.stato) vistaCorrente?.update?.(store);
}

window.addEventListener('hashchange', naviga);

// =====================================================================================  notifiche

onEvento((ev) => {
  if (ev.tipo === 'allarme' && ev.livello === 'CRITICO') toast('Allarme critico', ev.messaggio, 'crit', 9000);
  else if (ev.tipo === 'allarme' && ev.livello === 'ALTO') toast('Allarme', ev.messaggio, 'warn', 7000);
  else if (ev.tipo === 'guasto' && ev.livello === 'ALTO') toast('Nuovo guasto', ev.messaggio, 'warn', 7000);
  else if (ev.tipo === 'allarme-chiuso') toast('Allarme rientrato', ev.messaggio.replace(/^Rientrato: /, ''), 'ok');
});

onNonAutenticato(() => { if (store.utente) { store.utente = null; mostraLogin('Sessione scaduta: effettuare di nuovo l\'accesso.'); } });

// =====================================================================================  avvio

(async function init() {
  try {
    store.utente = await api.me();
    mostraConsole();
  } catch (e) {
    mostraLogin();
  }
})();

// utile in console per il debug
window.occ = { store, aggiorna };
