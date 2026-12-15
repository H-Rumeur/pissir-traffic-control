// Panoramica: indicatori chiave, schema della rete in tempo reale, allarmi attivi e registro eventi.
import { icon } from '../icons.js';
import { creaMappa } from '../map.js';
import { apriStazione, apriTreno } from '../dettagli.js';
import { api } from '../api.js';
import { store } from '../store.js';
import { cat, chipTreno, clsLivello, esc, fa, ora, ritardo, toast, vuoto } from '../ui.js';

export default {
  titolo: 'Panoramica',
  sottotitolo: 'Situazione della rete in tempo reale',

  mount(el) {
    el.innerHTML = `
      <section class="kpis" data-kpi></section>
      <div class="dash-grid">
        <div class="card">
          <div class="card-head">
            <h2>Schema della rete</h2>
            <div class="actions map-legend">
              <span><i style="border-color:var(--ok)"></i>Operativa</span>
              <span><i style="border-color:var(--warn)"></i>Degradata</span>
              <span><i style="border-color:var(--crit)"></i>Guasta / non raggiungibile</span>
              <span><i style="border-color:var(--neutral)"></i>Non connessa</span>
            </div>
          </div>
          <div class="map-wrap with-note"><div data-mappa></div></div>
          <div class="map-note">${icon('info', 14)} Tempi di percorrenza in minuti simulati (1 min = <span data-scala>1 s</span>). Selezionare una stazione o un treno per i dettagli.</div>
        </div>
        <div class="dash-side">
          <div class="card">
            <div class="card-head"><h2>Allarmi attivi</h2><span class="badge" data-n-allarmi>0</span>
              <div class="actions"><a class="btn btn-ghost btn-sm" href="#/allarmi">Tutti ${icon('chevronRight', 14)}</a></div></div>
            <div class="list" data-allarmi style="max-height:300px;overflow-y:auto"></div>
          </div>
          <div class="card">
            <div class="card-head"><h2>Registro eventi</h2><span class="chip ok pulse" data-live><span class="dot"></span>Live</span></div>
            <div class="list feed" data-feed></div>
          </div>
        </div>
      </div>
      <div class="card">
        <div class="card-head"><h2>Treni in circolazione</h2><span class="sub" data-sub-treni></span>
          <div class="actions"><a class="btn btn-ghost btn-sm" href="#/treni">Gestione treni ${icon('chevronRight', 14)}</a></div></div>
        <div class="table-wrap" data-treni></div>
      </div>`;

    const mappa = creaMappa(el.querySelector('[data-mappa]'), { suStazione: apriStazione, suTreno: apriTreno });
    const q = (s) => el.querySelector(s);

    const kpi = (ico, etichetta, valore, piede, tono = '') => `
      <div class="card kpi ${tono}"><div class="kpi-top"><span>${etichetta}</span><span class="kpi-ico">${icon(ico, 16)}</span></div>
        <div class="kpi-val">${valore}</div><div class="kpi-foot">${piede}</div></div>`;

    q('[data-allarmi]').addEventListener('click', async (e) => {
      const b = e.target.closest('[data-carico]');
      if (!b) return;
      try { await api.prendiInCarico(b.dataset.carico); toast('Allarme preso in carico', '', 'ok'); } catch (err) { toast('Errore', err.message, 'crit'); }
    });

    return {
      update(s) {
        const st = s.stato;
        if (!st) return;
        const k = st.kpi;
        q('[data-scala]').textContent = st.msPerMinuto >= 1000 ? `${st.msPerMinuto / 1000} s` : `${st.msPerMinuto} ms`;
        q('[data-kpi]').innerHTML = [
          kpi('train', 'Treni in circolazione', `${k.treniInCircolazione}<small>/ ${k.treniTotali}</small>`, 'convogli in servizio', 'accent'),
          kpi('station', 'Stazioni operative', `${k.stazioniOperative}<small>/ ${k.stazioniTotali}</small>`,
            k.stazioniOperative < k.stazioniTotali ? `${k.stazioniTotali - k.stazioniOperative} con anomalie o non connesse` : 'tutte regolari',
            k.stazioniOperative < k.stazioniTotali ? 'warn' : 'good'),
          kpi('clock', 'Ritardo medio', `${k.ritardoMedio}<small>min</small>`, 'treni in circolazione', k.ritardoMedio >= 10 ? 'warn' : 'good'),
          kpi('bell', 'Allarmi attivi', k.allarmiAttivi, k.allarmiCritici ? `${k.allarmiCritici} critici` : 'nessun allarme critico', k.allarmiCritici ? 'alert' : ''),
          kpi('wrench', 'Guasti aperti', k.guastiAperti, k.guastiAperti ? 'in attesa di intervento o riparazione' : 'nessun guasto', k.guastiAperti ? 'warn' : 'good'),
          kpi('activity', 'Transiti ultima ora', k.transitiUltimaOra, k.brokerConnesso ? 'broker MQTT connesso' : 'broker MQTT NON connesso', k.brokerConnesso ? '' : 'alert'),
        ].join('');

        mappa.aggiorna(st);

        q('[data-n-allarmi]').textContent = st.allarmiAttivi.length;
        q('[data-n-allarmi]').className = `badge ${st.allarmiAttivi.some(a => a.livello === 'CRITICO') ? 'crit' : ''}`;
        q('[data-allarmi]').innerHTML = st.allarmiAttivi.length ? st.allarmiAttivi.map(a => `
          <div class="list-item"><div class="li-ico ${clsLivello(a.livello)}">${icon(a.livello === 'INFO' ? 'info' : 'alert', 16)}</div>
            <div class="li-body"><div class="li-title">${esc(a.messaggio)}</div>
              <div class="li-meta"><span>${fa(a.creatoIl)}</span>
                ${a.presoInCaricoDa ? `<span>· in carico a <b>${esc(a.presoInCaricoDa)}</b></span>` : `<button class="btn btn-sm" data-carico="${a.id}">Prendi in carico</button>`}</div></div></div>`).join('')
          : vuoto('checkCircle', 'Nessun allarme attivo', 'La rete funziona regolarmente.');

        q('[data-live]').className = `chip ${s.live ? 'ok pulse' : 'crit'}`;
        q('[data-live]').innerHTML = `<span class="dot"></span>${s.live ? 'Live' : 'Riconnessione…'}`;
        const feed = q('[data-feed]');
        feed.innerHTML = s.eventi.length ? s.eventi.slice(0, 40).map(ev => {
          const ico = { transito: 'arrowRight', allarme: 'alert', guasto: 'wrench', stazione: 'station', treno: 'train', tratta: 'route', 'allarme-chiuso': 'checkCircle' }[ev.tipo] || 'info';
          const tono = ev.tipo === 'allarme-chiuso' ? 'ok' : clsLivello(ev.livello === 'MEDIO' ? 'ALTO' : ev.livello);
          return `<div class="list-item"><div class="li-ico ${tono}">${icon(ico, 15)}</div>
            <div class="li-body"><div class="li-title">${esc(ev.messaggio)}</div><div class="li-meta num">${ora(ev.timestamp)}</div></div></div>`;
        }).join('') : vuoto('activity', 'In attesa di eventi', 'Transiti, guasti e allarmi compariranno qui in tempo reale.');

        const attivi = st.treni.filter(t => ['IN_VIAGGIO', 'IN_STAZIONE', 'IN_ATTESA', 'CAPOLINEA'].includes(t.stato));
        q('[data-sub-treni]').textContent = `${attivi.length} convogli`;
        q('[data-treni]').innerHTML = attivi.length ? `
          <table class="data"><thead><tr><th>Treno</th><th>Stato</th><th>Posizione</th><th>Ritardo</th><th class="right">Arrivo capolinea</th></tr></thead>
          <tbody>${attivi.map(t => `
            <tr class="clickable" data-treno="${esc(t.codice)}">
              <td><div class="cell-title">${cat(t.categoria)} ${esc(t.codice)}</div><div class="cell-sub">${esc(t.nomeTratta ?? '')}</div></td>
              <td>${chipTreno(t)}</td>
              <td>${posizione(t)}</td>
              <td>${ritardo(t.ritardoMinuti)}</td>
              <td class="right num">${ora(t.arrivoPrevistoDestinazione, false)}<div class="cell-sub">${esc(store.nomeStazione(t.destinazione))}</div></td>
            </tr>`).join('')}</tbody></table>`
          : vuoto('train', 'Nessun treno in circolazione', 'Avviare gli agenti treno per iniziare la simulazione.');
        q('[data-treni]').querySelectorAll('[data-treno]').forEach(r => r.addEventListener('click', () => apriTreno(r.dataset.treno)));
      },
      destroy() { mappa.distruggi(); },
    };
  },
};

export function posizione(t) {
  if (t.stato === 'IN_VIAGGIO') {
    return `<div style="display:flex;align-items:center;gap:6px;font-weight:550">${esc(store.nomeStazione(t.stazionePrecedente))}
      ${icon('arrowRight', 14)} ${esc(store.nomeStazione(t.prossimaStazione))}</div>
      <div class="progress ${t.statoTelemetria === 'FERMO_IN_LINEA' ? 'crit' : ''}" style="margin-top:6px;max-width:220px"><span style="width:${Math.round(t.progresso * 100)}%"></span></div>`;
  }
  if (t.stazioneAttuale) return `<span style="font-weight:550">${esc(store.nomeStazione(t.stazioneAttuale))}</span>`;
  return '<span class="muted">—</span>';
}
