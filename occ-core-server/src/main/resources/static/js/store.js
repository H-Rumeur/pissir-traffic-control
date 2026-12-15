// Stato condiviso della web app: istantanea della rete (polling + Server-Sent Events) e registro eventi.
import { api } from './api.js';

const ascoltatori = new Set();
const ascoltatoriEventi = new Set();

export const store = {
  utente: null,
  stato: null,            // risposta di /api/stato
  eventi: [],             // ultimi eventi live (più recente in testa)
  live: false,            // connessione SSE attiva
  errore: null,
  offsetServer: 0,        // differenza orologio server - client

  get isAdmin() { return this.utente?.ruolo === 'ADMIN'; },
  get isTecnico() { return this.utente?.ruolo === 'TECNICO'; },
  ora() { return Date.now() + this.offsetServer; },
  stazione(nome) { return this.stato?.stazioni.find((s) => s.nome === nome); },
  nomeStazione(nome) { return this.stazione(nome)?.nomeVisualizzato ?? nome ?? '—'; },
};

export function subscribe(fn) { ascoltatori.add(fn); return () => ascoltatori.delete(fn); }
export function onEvento(fn) { ascoltatoriEventi.add(fn); return () => ascoltatoriEventi.delete(fn); }
const notifica = () => ascoltatori.forEach((fn) => { try { fn(store); } catch (e) { console.error(e); } });

let timerPolling = null;
let timerDebounce = null;
let sorgente = null;

export async function aggiorna() {
  try {
    const t0 = Date.now();
    const s = await api.stato();
    store.offsetServer = s.oraServer - Math.round((t0 + Date.now()) / 2);
    store.stato = s;
    store.errore = null;
  } catch (e) {
    store.errore = e.message;
  }
  notifica();
}

/** Aggiornamento ravvicinato dopo un evento (più eventi vicini producono una sola richiesta). */
export function aggiornaPresto() {
  clearTimeout(timerDebounce);
  timerDebounce = setTimeout(aggiorna, 250);
}

export function avvia() {
  aggiorna();
  timerPolling = setInterval(aggiorna, 2500);
  connettiEventi();
}

export function ferma() {
  clearInterval(timerPolling);
  sorgente?.close();
  sorgente = null;
  store.stato = null;
  store.eventi = [];
}

function connettiEventi() {
  sorgente?.close();
  sorgente = new EventSource('/api/eventi');
  sorgente.onopen = () => { store.live = true; notifica(); };
  sorgente.onerror = () => { store.live = false; notifica(); }; // EventSource ritenta da solo
  sorgente.addEventListener('evento', (e) => {
    const ev = JSON.parse(e.data);
    store.eventi.unshift(ev);
    store.eventi.length = Math.min(store.eventi.length, 80);
    ascoltatoriEventi.forEach((fn) => fn(ev));
    aggiornaPresto();
  });
}
