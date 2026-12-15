// Accesso alle API REST della centrale. Il cookie di sessione (HttpOnly) viaggia automaticamente.

export class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

let suNonAutenticato = () => {};
export function onNonAutenticato(fn) { suNonAutenticato = fn; }

async function richiesta(metodo, url, corpo) {
  const opzioni = { method: metodo, headers: { Accept: 'application/json' }, credentials: 'same-origin' };
  if (corpo !== undefined) {
    opzioni.headers['Content-Type'] = 'application/json';
    opzioni.body = JSON.stringify(corpo);
  }
  let risposta;
  try {
    risposta = await fetch(url, opzioni);
  } catch (e) {
    throw new ApiError(0, 'Centrale operativa non raggiungibile. Verificare la connessione.');
  }
  if (risposta.status === 204 || risposta.status === 202) return null;
  const testo = await risposta.text();
  let dati = null;
  try { dati = testo ? JSON.parse(testo) : null; } catch (e) { dati = null; }
  if (!risposta.ok) {
    if (risposta.status === 401 && !url.endsWith('/auth/login')) suNonAutenticato();
    throw new ApiError(risposta.status, (dati && dati.errore) || `Errore ${risposta.status}`);
  }
  return dati;
}

export const api = {
  login: (username, password) => richiesta('POST', '/api/auth/login', { username, password }),
  logout: () => richiesta('POST', '/api/auth/logout'),
  me: () => richiesta('GET', '/api/auth/me'),

  stato: () => richiesta('GET', '/api/stato'),
  treno: (codice) => richiesta('GET', `/api/treni/${encodeURIComponent(codice)}`),
  sopprimi: (codice) => richiesta('POST', `/api/treni/${encodeURIComponent(codice)}/sopprimi`),
  riattiva: (codice) => richiesta('POST', `/api/treni/${encodeURIComponent(codice)}/riattiva`),

  stazione: (nome) => richiesta('GET', `/api/stazioni/${encodeURIComponent(nome)}`),
  simulaGuasto: (nome, tipo, descrizione) => richiesta('POST', `/api/stazioni/${encodeURIComponent(nome)}/simula-guasto`, { tipo, descrizione }),

  tratte: () => richiesta('GET', '/api/tratte'),
  creaTratta: (dati) => richiesta('POST', '/api/tratte', dati),
  aggiornaTratta: (id, dati) => richiesta('PUT', `/api/tratte/${id}`, dati),
  eliminaTratta: (id) => richiesta('DELETE', `/api/tratte/${id}`),

  guasti: () => richiesta('GET', '/api/guasti'),
  inviaSquadra: (id, squadra, note) => richiesta('POST', `/api/guasti/${id}/intervento`, { squadra, note }),

  allarmi: (attivi = false) => richiesta('GET', `/api/allarmi?attivi=${attivi}`),
  prendiInCarico: (id) => richiesta('POST', `/api/allarmi/${id}/presa-in-carico`),

  transiti: ({ treno = '', stazione = '', tipo = '', limite = 200 } = {}) => {
    const q = new URLSearchParams({ limite });
    if (treno) q.set('treno', treno);
    if (stazione) q.set('stazione', stazione);
    if (tipo) q.set('tipo', tipo);
    return richiesta('GET', `/api/transiti?${q}`);
  },
};
