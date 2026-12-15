// Guasti: segnalazioni delle stazioni e interventi delle squadre (azione del tecnico).
import { api } from '../api.js';
import { icon } from '../icons.js';
import { apriStazione } from '../dettagli.js';
import { store } from '../store.js';
import { chipGuasto, chiudiOverlay, conAttesa, dataOra, esc, fa, modale, toast, vuoto } from '../ui.js';

const SQUADRE = ['Squadra Alfa · manutenzione binari', 'Squadra Bravo · impianti elettrici', 'Squadra Charlie · segnalamento e sensori', 'Squadra Delta · pronto intervento'];
const ORIGINI = { STAZIONE: 'Segnalato dalla stazione', SENSORE: 'Watchdog sensori', MONITORAGGIO: 'Monitoraggio heartbeat' };

export default {
  titolo: 'Guasti',
  sottotitolo: 'Segnalazioni e interventi di ripristino',

  mount(el) {
    let vista = 'aperti';
    let guasti = null;
    el.innerHTML = `
      <div class="toolbar">
        <div class="segmented" data-filtri></div><div class="grow"></div>
        ${store.isTecnico ? '' : `<span class="muted" style="font-size:12.5px">${icon('info', 14)} L'invio delle squadre è riservato al tecnico di turno.</span>`}
      </div>
      <div class="card"><div class="table-wrap" data-tabella><div class="card-body"><div class="skeleton" style="height:160px"></div></div></div></div>`;
    const q = (s) => el.querySelector(s);

    const carica = async () => {
      try { guasti = await api.guasti(); disegna(); } catch (e) { toast('Impossibile caricare i guasti', e.message, 'crit'); }
    };

    const disegna = () => {
      const aperti = guasti.filter(g => g.stato !== 'RISOLTO');
      q('[data-filtri]').innerHTML = [['aperti', 'Aperti', aperti.length], ['tutti', 'Storico', guasti.length]]
        .map(([id, n, c]) => `<button data-f="${id}" class="${vista === id ? 'active' : ''}">${n}<span class="count">${c}</span></button>`).join('');
      const lista = vista === 'aperti' ? aperti : guasti;
      q('[data-tabella]').innerHTML = lista.length ? `
        <table class="data"><thead><tr><th>#</th><th>Stazione</th><th>Guasto</th><th>Stato</th><th>Aperto</th><th>Intervento</th><th class="right"></th></tr></thead>
        <tbody>${lista.map(g => `
          <tr>
            <td class="num muted">${g.id}</td>
            <td><a href="#" data-st="${esc(g.stazione)}" style="font-weight:600;color:var(--text)">${esc(g.nomeStazione)}</a></td>
            <td><div style="font-weight:600">${esc(g.tipoLeggibile.charAt(0).toUpperCase() + g.tipoLeggibile.slice(1))}</div>
              <div class="cell-sub">${esc(ORIGINI[g.origine] ?? g.origine)} · ${esc(g.descrizione ?? '')}</div></td>
            <td>${chipGuasto(g.stato)}</td>
            <td class="num"><div>${dataOra(g.apertoIl)}</div><div class="cell-sub">${fa(g.apertoIl)}</div></td>
            <td>${g.squadra ? `<div style="font-weight:550">${esc(g.squadra.split(' · ')[0])}</div>
              <div class="cell-sub">inviata da ${esc(g.inviataDa)} ${g.risoltoIl ? `· risolto ${dataOra(g.risoltoIl)}` : `· ${fa(g.interventoIl)}`}</div>
              ${g.note ? `<div class="cell-sub">${esc(g.note)}</div>` : ''}` : '<span class="muted">—</span>'}</td>
            <td class="right">${g.stato === 'SEGNALATO' && store.isTecnico
              ? `<button class="btn btn-primary btn-sm" data-invia="${g.id}">${icon('users', 14)} Invia squadra</button>` : ''}</td>
          </tr>`).join('')}</tbody></table>`
        : vuoto('checkCircle', vista === 'aperti' ? 'Nessun guasto aperto' : 'Nessun guasto registrato', vista === 'aperti' ? 'Tutte le stazioni sono in servizio.' : '');
    };

    el.addEventListener('click', (e) => {
      const f = e.target.closest('[data-f]');
      if (f) { vista = f.dataset.f; disegna(); }
      const s = e.target.closest('[data-st]');
      if (s) { e.preventDefault(); apriStazione(s.dataset.st); }
      const b = e.target.closest('[data-invia]');
      if (b) inviaSquadra(guasti.find(g => g.id == b.dataset.invia), carica);
    });

    carica();
    return { update() { carica(); } };
  },
};

function inviaSquadra(g, dopo) {
  const m = modale({
    titolo: `Intervento sul guasto #${g.id}`,
    testo: `${esc(g.nomeStazione)} · ${esc(g.tipoLeggibile)}. Al termine della riparazione la stazione riceverà il comando di ripristino e rilascerà i treni trattenuti.`,
    ico: 'users',
    corpo: `
      <div class="field"><label for="f-squadra">Squadra da inviare</label>
        <select id="f-squadra" class="select">${SQUADRE.map(s => `<option>${esc(s)}</option>`).join('')}</select></div>
      <div class="field"><label for="f-note">Note per gli operatori <span class="muted">(facoltativo)</span></label>
        <textarea id="f-note" class="input" maxlength="300" placeholder="Indicazioni sul luogo, priorità, materiale necessario…"></textarea></div>
      <div data-errore></div>`,
    azioni: `<button class="btn" data-close>Annulla</button><button class="btn btn-primary" data-ok>${icon('users', 16)} Invia squadra</button>`,
  });
  m.el.querySelector('[data-ok]').addEventListener('click', (e) => conAttesa(e.currentTarget, async () => {
    try {
      await api.inviaSquadra(g.id, m.el.querySelector('#f-squadra').value, m.el.querySelector('#f-note').value.trim());
      chiudiOverlay();
      toast('Squadra inviata', `Intervento in corso a ${g.nomeStazione}.`, 'ok');
      dopo();
    } catch (err) {
      m.el.querySelector('[data-errore]').innerHTML = `<div class="form-error">${icon('alert', 16)}<span>${esc(err.message)}</span></div>`;
    }
  }));
}
