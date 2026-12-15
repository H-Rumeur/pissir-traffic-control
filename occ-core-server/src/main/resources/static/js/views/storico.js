// Storico transiti: consultazione filtrata ed esportazione CSV.
import { api } from '../api.js';
import { icon } from '../icons.js';
import { apriTreno } from '../dettagli.js';
import { store } from '../store.js';
import { dataOra, esc, toast, vuoto } from '../ui.js';

export default {
  titolo: 'Storico transiti',
  sottotitolo: 'Passaggi registrati dai sensori di stazione',

  mount(el) {
    let righe = [];
    const st = store.stato;
    el.innerHTML = `
      <div class="toolbar">
        <select class="select" data-treno style="width:180px" aria-label="Treno"><option value="">Tutti i treni</option>
          ${(st?.treni ?? []).map(t => `<option>${esc(t.codice)}</option>`).join('')}</select>
        <select class="select" data-stazione style="width:220px" aria-label="Stazione"><option value="">Tutte le stazioni</option>
          ${(st?.stazioni ?? []).map(s => `<option value="${esc(s.nome)}">${esc(s.nomeVisualizzato)}</option>`).join('')}</select>
        <select class="select" data-tipo style="width:160px" aria-label="Tipo"><option value="">Arrivi e partenze</option>
          <option value="INGRESSO">Solo arrivi</option><option value="USCITA">Solo partenze</option></select>
        <div class="grow"></div>
        <button class="btn" data-csv>${icon('download', 16)} Esporta CSV</button>
      </div>
      <div class="card"><div class="table-wrap" data-tabella></div></div>`;
    const q = (s) => el.querySelector(s);

    const carica = async () => {
      try {
        righe = await api.transiti({ treno: q('[data-treno]').value, stazione: q('[data-stazione]').value, tipo: q('[data-tipo]').value, limite: 300 });
        disegna();
      } catch (e) { toast('Impossibile caricare lo storico', e.message, 'crit'); }
    };

    const disegna = () => {
      q('[data-tabella]').innerHTML = righe.length ? `
        <table class="data"><thead><tr><th>Orario</th><th>Treno</th><th>Stazione</th><th>Evento</th><th>Direzione</th><th>Ritardo</th><th>Consegna</th></tr></thead>
        <tbody>${righe.map(r => `
          <tr class="clickable" data-tr="${esc(r.codiceTreno)}">
            <td class="num">${dataOra(r.timestamp)}</td>
            <td style="font-weight:600">${esc(r.codiceTreno)}</td>
            <td>${esc(r.nomeStazione)}</td>
            <td>${r.tipo === 'INGRESSO' ? `<span class="chip ok">${icon('arrowDown', 12)} Arrivo</span>` : `<span class="chip info">${icon('arrowUp', 12)} Partenza</span>`}</td>
            <td class="cell-sub">${esc(r.direzione?.toLowerCase() ?? '')}</td>
            <td class="num">${r.ritardoMinuti > 0 ? `<span class="delay late">+${r.ritardoMinuti} min</span>` : '<span class="delay on-time">0</span>'}</td>
            <td>${r.differito ? '<span class="chip warn" title="Reinviato dal buffer locale dopo una disconnessione">Differita</span>' : '<span class="cell-sub">Tempo reale</span>'}</td>
          </tr>`).join('')}</tbody></table>`
        : vuoto('history', 'Nessun transito', 'Modificare i filtri o attendere il passaggio dei treni.');
      q('[data-tabella]').querySelectorAll('[data-tr]').forEach(r => r.addEventListener('click', () => apriTreno(r.dataset.tr)));
    };

    el.querySelectorAll('select').forEach(s => s.addEventListener('change', carica));
    q('[data-csv]').addEventListener('click', () => {
      const intest = ['timestamp', 'treno', 'stazione', 'evento', 'direzione', 'ritardo_min', 'differito'];
      const csv = [intest.join(';'), ...righe.map(r => [new Date(r.timestamp).toISOString(), r.codiceTreno, r.stazione, r.tipo, r.direzione, r.ritardoMinuti, r.differito].join(';'))].join('\n');
      const a = document.createElement('a');
      a.href = URL.createObjectURL(new Blob([csv], { type: 'text/csv' }));
      a.download = `transiti-${new Date().toISOString().slice(0, 10)}.csv`;
      a.click();
      URL.revokeObjectURL(a.href);
    });

    carica();
    let ultimo = Date.now();
    return { update() { if (Date.now() - ultimo > 5000) { ultimo = Date.now(); carica(); } } };
  },
};
