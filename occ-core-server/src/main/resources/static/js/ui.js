// Utilità di interfaccia: formattazione, etichette di stato, toast, modali, drawer.
import { icon } from './icons.js';

export const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

export function ora(ms, conSecondi = true) {
  if (ms == null) return '—';
  return new Date(ms).toLocaleTimeString('it-IT', { hour: '2-digit', minute: '2-digit', second: conSecondi ? '2-digit' : undefined });
}

export function dataOra(ms) {
  if (ms == null) return '—';
  const d = new Date(ms);
  const oggi = new Date();
  const stessoGiorno = d.toDateString() === oggi.toDateString();
  return stessoGiorno ? ora(ms) : d.toLocaleString('it-IT', { day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit' });
}

export function fa(ms) {
  if (ms == null) return 'mai';
  const s = Math.max(0, Math.round((Date.now() - ms) / 1000));
  if (s < 5) return 'adesso';
  if (s < 60) return `${s} s fa`;
  const m = Math.round(s / 60);
  if (m < 60) return `${m} min fa`;
  return `${Math.round(m / 60)} h fa`;
}

export function tra(ms) {
  if (ms == null) return '';
  const s = Math.round((ms - Date.now()) / 1000);
  if (s <= 0) return 'ora';
  if (s < 60) return `tra ${s} s`;
  return `tra ${Math.round(s / 60)} min`;
}

export function ritardo(min) {
  const cls = min <= 0 ? 'on-time' : min < 10 ? 'late' : 'very-late';
  const txt = min <= 0 ? 'In orario' : `+${min} min`;
  return `<span class="delay ${cls}">${txt}</span>`;
}

// ------------------------------------------------------------------ etichette di stato

const STATI_STAZIONE = {
  OPERATIVA: ['ok', 'Operativa'],
  DEGRADATA: ['warn', 'Degradata'],
  GUASTA: ['crit', 'Guasta'],
  NON_RAGGIUNGIBILE: ['crit', 'Non raggiungibile'],
  NON_CONNESSA: ['', 'Non connessa'],
};
const STATI_TRENO = {
  IN_VIAGGIO: ['info', 'In viaggio'],
  IN_STAZIONE: ['ok', 'In stazione'],
  IN_ATTESA: ['warn', 'Trattenuto'],
  CAPOLINEA: ['accent', 'Capolinea'],
  SOPPRESSO: ['crit', 'Soppresso'],
  NON_ATTIVO: ['', 'Non attivo'],
};
const STATI_GUASTO = {
  SEGNALATO: ['crit', 'Segnalato'],
  IN_RIPARAZIONE: ['warn', 'In riparazione'],
  RISOLTO: ['ok', 'Risolto'],
};
const LIVELLI = { CRITICO: 'crit', ALTO: 'warn', MEDIO: 'warn', INFO: 'info' };

function chip([cls, testo], pulse = false) {
  return `<span class="chip ${cls} ${pulse ? 'pulse' : ''}"><span class="dot"></span>${esc(testo)}</span>`;
}

export const chipStazione = (s) => chip(STATI_STAZIONE[s] || ['', s], s === 'GUASTA' || s === 'NON_RAGGIUNGIBILE');
export const chipTreno = (t) => {
  if (t.statoTelemetria === 'FERMO_IN_LINEA' && t.stato === 'IN_VIAGGIO') return chip(['crit', 'Fermo in linea'], true);
  return chip(STATI_TRENO[t.stato] || ['', t.stato], t.inAllarme);
};
export const chipGuasto = (s) => chip(STATI_GUASTO[s] || ['', s], s === 'SEGNALATO');
export const chipLivello = (l) => chip([LIVELLI[l] || '', l.charAt(0) + l.slice(1).toLowerCase()]);
export const clsLivello = (l) => LIVELLI[l] || 'info';
export const coloreStazione = (s) => ({
  OPERATIVA: 'var(--ok)', DEGRADATA: 'var(--warn)', GUASTA: 'var(--crit)', NON_RAGGIUNGIBILE: 'var(--crit)',
}[s] || 'var(--neutral)');
export const cat = (c) => c ? `<span class="cat cat-${esc(c)}">${esc(c)}</span>` : '';

export function vuoto(ico, titolo, testo = '') {
  return `<div class="empty"><div class="ico">${icon(ico, 22)}</div><strong>${esc(titolo)}</strong>${testo ? `<span>${esc(testo)}</span>` : ''}</div>`;
}

// ------------------------------------------------------------------ toast

export function toast(titolo, messaggio = '', tipo = 'info', durata = 5000) {
  const box = document.getElementById('toasts');
  const el = document.createElement('div');
  el.className = `toast ${tipo}`;
  const ico = { crit: 'alert', warn: 'alert', ok: 'checkCircle', info: 'info' }[tipo] || 'info';
  el.innerHTML = `${icon(ico, 18)}<div><div class="t-title">${esc(titolo)}</div>${messaggio ? `<div class="t-msg">${esc(messaggio)}</div>` : ''}</div>
    <button class="btn btn-ghost btn-icon btn-sm x" aria-label="Chiudi">${icon('x', 15)}</button>`;
  el.querySelector('.x').onclick = () => el.remove();
  box.prepend(el);
  while (box.children.length > 4) box.lastChild.remove();
  setTimeout(() => el.remove(), durata);
}

// ------------------------------------------------------------------ overlay: drawer e modali

const root = () => document.getElementById('overlay-root');
let chiusuraCorrente = null;

function apriOverlay(html, onClose) {
  chiudiOverlay();
  const wrap = document.createElement('div');
  wrap.innerHTML = html;
  root().append(wrap);
  const chiudi = () => { wrap.remove(); document.removeEventListener('keydown', esc_); chiusuraCorrente = null; onClose?.(); };
  const esc_ = (e) => { if (e.key === 'Escape') chiudi(); };
  document.addEventListener('keydown', esc_);
  wrap.querySelectorAll('[data-close]').forEach((b) => b.addEventListener('click', chiudi));
  chiusuraCorrente = chiudi;
  return { el: wrap, chiudi };
}

export function chiudiOverlay() { chiusuraCorrente?.(); }

/** Pannello laterale. `render(corpo)` riempie il contenuto, `aggiorna` viene richiamato periodicamente. */
export function drawer({ titolo, sottotitolo = '', corpo = '', piede = '' }, onClose) {
  const o = apriOverlay(`
    <div class="backdrop" data-close></div>
    <aside class="drawer" role="dialog" aria-modal="true">
      <div class="drawer-head">
        <div style="flex:1;min-width:0"><h2 data-titolo>${titolo}</h2><div class="sub" data-sottotitolo>${sottotitolo}</div></div>
        <button class="btn btn-ghost btn-icon" data-close aria-label="Chiudi">${icon('x')}</button>
      </div>
      <div class="drawer-body" data-corpo>${corpo}</div>
      <div class="drawer-foot ${piede ? '' : 'hidden'}" data-piede>${piede}</div>
    </aside>`, onClose);
  return o;
}

export function modale({ titolo, testo = '', corpo = '', azioni = '', ico = 'info', tono = '', largo = false }) {
  return apriOverlay(`
    <div class="backdrop" data-close></div>
    <div class="modal-wrap"><div class="modal ${largo ? 'wide' : ''}" role="dialog" aria-modal="true">
      <div class="modal-head">
        <div class="modal-ico ${tono}">${icon(ico, 20)}</div>
        <div style="flex:1"><h3>${esc(titolo)}</h3>${testo ? `<p>${testo}</p>` : ''}</div>
        <button class="btn btn-ghost btn-icon btn-sm" data-close aria-label="Chiudi">${icon('x', 16)}</button>
      </div>
      ${corpo ? `<div class="modal-body">${corpo}</div>` : '<div style="height:14px"></div>'}
      <div class="modal-foot">${azioni}</div>
    </div></div>`);
}

/** Conferma di un'azione irreversibile. */
export function conferma({ titolo, testo, etichetta = 'Conferma', pericolo = true }) {
  return new Promise((resolve) => {
    let esito = false;
    const o = apriOverlay('', () => resolve(esito));
    o.el.innerHTML = `
      <div class="backdrop" data-close></div>
      <div class="modal-wrap"><div class="modal" role="alertdialog" aria-modal="true">
        <div class="modal-head">
          <div class="modal-ico ${pericolo ? 'crit' : ''}">${icon(pericolo ? 'alert' : 'info', 20)}</div>
          <div style="flex:1"><h3>${esc(titolo)}</h3><p>${testo}</p></div>
        </div>
        <div style="height:18px"></div>
        <div class="modal-foot">
          <button class="btn" data-close>Annulla</button>
          <button class="btn ${pericolo ? 'btn-danger' : 'btn-primary'}" data-ok>${esc(etichetta)}</button>
        </div>
      </div></div>`;
    o.el.querySelectorAll('[data-close]').forEach((b) => b.addEventListener('click', o.chiudi));
    o.el.querySelector('[data-ok]').addEventListener('click', () => { esito = true; o.chiudi(); });
    o.el.querySelector('[data-ok]').focus();
  });
}

/** Esegue un'azione asincrona su un bottone mostrando lo stato di attesa. */
export async function conAttesa(bottone, azione) {
  const html = bottone.innerHTML;
  bottone.disabled = true;
  bottone.innerHTML = `<svg width="16" height="16" viewBox="0 0 24 24" style="animation:spin 1s linear infinite"><circle cx="12" cy="12" r="9" stroke="currentColor" stroke-width="2.5" fill="none" stroke-dasharray="40 20"/></svg>`;
  try {
    return await azione();
  } finally {
    bottone.disabled = false;
    bottone.innerHTML = html;
  }
}
