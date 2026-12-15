// Stazioni: stato dei nodi, dei sensori e dei treni presenti.
import { icon } from '../icons.js';
import { apriStazione } from '../dettagli.js';
import { chipStazione, esc, fa, vuoto } from '../ui.js';

export default {
  titolo: 'Stazioni',
  sottotitolo: 'Stato dei nodi di stazione e dei sensori',

  mount(el) {
    el.innerHTML = `<div class="station-grid" data-griglia></div>`;
    const griglia = el.querySelector('[data-griglia]');
    griglia.addEventListener('click', (e) => { const c = e.target.closest('[data-st]'); if (c) apriStazione(c.dataset.st); });
    griglia.addEventListener('keydown', (e) => { const c = e.target.closest('[data-st]'); if (c && e.key === 'Enter') apriStazione(c.dataset.st); });

    const sensore = (v, nome) => `<span class="sensor ${v === 'OK' ? 'ok' : v === 'KO' ? 'ko' : ''}"><i></i>${nome}</span>`;
    return {
      update(s) {
        if (!s.stato) return;
        griglia.innerHTML = s.stato.stazioni.map(st => `
          <article class="card station-card st-${st.stato}" data-st="${esc(st.nome)}" tabindex="0" role="button" aria-label="Dettagli ${esc(st.nomeVisualizzato)}">
            <div class="sc-head">
              <div class="sc-sigla">${esc(st.sigla)}</div>
              <div style="flex:1;min-width:0"><div class="sc-name">${esc(st.nomeVisualizzato)}</div>
                <div class="sc-sub">${st.numeroBinari} binari · heartbeat ${fa(st.ultimoHeartbeat)}</div></div>
              ${chipStazione(st.stato)}
            </div>
            <div class="sc-stats">
              <div class="sc-stat"><div class="l">Sensori</div><div class="v">${sensore(st.sensoreIn, 'IN')} ${sensore(st.sensoreOut, 'OUT')}</div></div>
              <div class="sc-stat"><div class="l">Guasti aperti</div><div class="v" style="color:${st.guastiAperti ? 'var(--crit-text)' : 'inherit'}">${st.guastiAperti}</div></div>
              <div class="sc-stat"><div class="l">Buffer locale</div><div class="v" style="color:${st.messaggiInBuffer ? 'var(--warn-text)' : 'inherit'}">${st.messaggiInBuffer}</div></div>
            </div>
            <div class="sc-trains">${icon('train', 14)} ${st.treniPresenti.length
              ? st.treniPresenti.map(c => `<span class="chip accent">${esc(c)}</span>`).join('')
              : 'Nessun treno in stazione'}</div>
          </article>`).join('') || vuoto('station', 'Nessuna stazione configurata');
      },
    };
  },
};
