// Treni: elenco filtrabile dei convogli con posizione, ritardo e previsioni.
import { icon } from '../icons.js';
import { apriTreno } from '../dettagli.js';
import { store } from '../store.js';
import { cat, chipTreno, esc, fa, ora, ritardo, vuoto } from '../ui.js';
import { posizione } from './panoramica.js';

const FILTRI = [
  ['tutti', 'Tutti', () => true],
  ['viaggio', 'In viaggio', (t) => t.stato === 'IN_VIAGGIO'],
  ['stazione', 'In stazione', (t) => ['IN_STAZIONE', 'CAPOLINEA'].includes(t.stato)],
  ['anomalie', 'Anomalie', (t) => t.inAllarme || t.stato === 'IN_ATTESA' || t.statoTelemetria === 'FERMO_IN_LINEA' || t.ritardoMinuti >= 10],
  ['fuori', 'Fuori servizio', (t) => ['SOPPRESSO', 'NON_ATTIVO'].includes(t.stato)],
];

export default {
  titolo: 'Treni',
  sottotitolo: 'Convogli, posizione e previsioni di arrivo',

  mount(el) {
    let filtro = 'tutti';
    let testo = '';
    el.innerHTML = `
      <div class="toolbar">
        <div class="segmented" data-filtri></div>
        <div class="grow"></div>
        <div class="input-icon" style="width:260px">${icon('search', 16)}
          <input class="input" data-cerca placeholder="Cerca treno o tratta…" aria-label="Cerca"></div>
      </div>
      <div class="card"><div class="table-wrap" data-tabella></div></div>`;
    const q = (s) => el.querySelector(s);
    q('[data-cerca]').addEventListener('input', (e) => { testo = e.target.value.trim().toLowerCase(); this_.update(store); });
    q('[data-filtri]').addEventListener('click', (e) => {
      const b = e.target.closest('button');
      if (b) { filtro = b.dataset.f; this_.update(store); }
    });

    const this_ = {
      update(s) {
        if (!s.stato) return;
        const treni = s.stato.treni;
        q('[data-filtri]').innerHTML = FILTRI.map(([id, nome, fn]) =>
          `<button data-f="${id}" class="${filtro === id ? 'active' : ''}">${nome}<span class="count">${treni.filter(fn).length}</span></button>`).join('');
        const fn = FILTRI.find(f => f[0] === filtro)[2];
        const lista = treni.filter(fn).filter(t => !testo || t.codice.toLowerCase().includes(testo) || (t.nomeTratta ?? '').toLowerCase().includes(testo));
        q('[data-tabella]').innerHTML = lista.length ? `
          <table class="data"><thead><tr>
            <th>Treno</th><th>Stato</th><th>Posizione</th><th>Destinazione</th><th>Ritardo</th><th>Prossimo arrivo</th><th class="right">Capolinea</th><th>Segnale</th><th></th>
          </tr></thead><tbody>${lista.map(t => `
            <tr class="clickable" data-treno="${esc(t.codice)}">
              <td><div class="cell-title">${cat(t.categoria)} ${esc(t.codice)}</div><div class="cell-sub">${esc(t.nomeTratta ?? 'Nessuna tratta')}</div></td>
              <td>${chipTreno(t)}</td>
              <td style="min-width:200px">${posizione(t)}</td>
              <td>${t.origine ? `<div style="font-weight:550">${esc(store.nomeStazione(t.destinazione))}</div><div class="cell-sub">corsa di ${esc(t.direzione.toLowerCase())}</div>` : '—'}</td>
              <td>${['IN_VIAGGIO', 'IN_STAZIONE', 'IN_ATTESA'].includes(t.stato) ? ritardo(t.ritardoMinuti) : '<span class="muted">—</span>'}</td>
              <td class="num">${t.stato === 'IN_VIAGGIO' ? ora(t.arrivoPrevisto) : '<span class="muted">—</span>'}</td>
              <td class="right num">${ora(t.arrivoPrevistoDestinazione, false)}</td>
              <td class="cell-sub">${fa(t.ultimaTelemetria)}</td>
              <td>${icon('chevronRight', 16, 'class="muted"')}</td>
            </tr>`).join('')}</tbody></table>`
          : vuoto('train', 'Nessun treno corrisponde ai filtri');
        q('[data-tabella]').querySelectorAll('[data-treno]').forEach(r => r.addEventListener('click', () => apriTreno(r.dataset.treno)));
      },
    };
    return this_;
  },
};
