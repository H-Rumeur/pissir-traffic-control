// Allarmi: anomalie generate automaticamente dalla centrale.
import { api } from '../api.js';
import { icon } from '../icons.js';
import { apriStazione, apriTreno } from '../dettagli.js';
import { store } from '../store.js';
import { chipLivello, clsLivello, dataOra, esc, fa, toast, vuoto } from '../ui.js';

const TIPI = {
  TRENO_FERMO: 'Treno fermo in linea', STAZIONE_NON_RAGGIUNGIBILE: 'Stazione non raggiungibile', GUASTO_STAZIONE: 'Guasto di stazione',
  SENSORE_GUASTO: 'Sensore guasto', INTERVENTO_IN_CORSO: 'Intervento in corso',
};

export default {
  titolo: 'Allarmi',
  sottotitolo: 'Anomalie rilevate automaticamente',

  mount(el) {
    let vista = 'attivi';
    let allarmi = null;
    el.innerHTML = `
      <div class="toolbar"><div class="segmented" data-filtri></div></div>
      <div class="card"><div class="list" data-lista><div class="card-body"><div class="skeleton" style="height:160px"></div></div></div></div>`;
    const q = (s) => el.querySelector(s);

    const carica = async () => {
      try { allarmi = await api.allarmi(false); disegna(); } catch (e) { toast('Impossibile caricare gli allarmi', e.message, 'crit'); }
    };

    const disegna = () => {
      const attivi = allarmi.filter(a => a.attivo);
      q('[data-filtri]').innerHTML = [['attivi', 'Attivi', attivi.length], ['tutti', 'Storico', allarmi.length]]
        .map(([id, n, c]) => `<button data-f="${id}" class="${vista === id ? 'active' : ''}">${n}<span class="count">${c}</span></button>`).join('');
      const lista = vista === 'attivi' ? attivi : allarmi;
      q('[data-lista]').innerHTML = lista.length ? lista.map(a => `
        <div class="list-item" style="padding:14px 18px;${a.attivo ? '' : 'opacity:.72'}">
          <div class="li-ico ${a.attivo ? clsLivello(a.livello) : 'ok'}">${icon(a.attivo ? (a.livello === 'INFO' ? 'info' : 'alert') : 'checkCircle', 16)}</div>
          <div class="li-body">
            <div style="display:flex;gap:8px;align-items:center;flex-wrap:wrap;margin-bottom:3px">
              ${chipLivello(a.livello)}<span class="muted" style="font-size:12px;font-weight:600">${esc(TIPI[a.tipo] ?? a.tipo)}</span>
              ${a.attivo ? '' : '<span class="chip ok">Rientrato</span>'}
            </div>
            <div class="li-title">${esc(a.messaggio)}</div>
            <div class="li-meta">
              <span class="num">${dataOra(a.creatoIl)} · ${fa(a.creatoIl)}</span>
              ${a.chiusoIl ? `<span>· chiuso ${dataOra(a.chiusoIl)}</span>` : ''}
              ${a.presoInCaricoDa ? `<span>· in carico a <b>${esc(a.presoInCaricoDa)}</b></span>` : ''}
              ${a.stazione ? `<a href="#" data-st="${esc(a.stazione)}">${icon('station', 13)} ${esc(store.nomeStazione(a.stazione))}</a>` : ''}
              ${a.codiceTreno ? `<a href="#" data-tr="${esc(a.codiceTreno)}">${icon('train', 13)} ${esc(a.codiceTreno)}</a>` : ''}
            </div>
          </div>
          ${a.attivo && !a.presoInCaricoDa ? `<button class="btn btn-sm" data-carico="${a.id}">${icon('check', 14)} Prendi in carico</button>` : ''}
        </div>`).join('')
        : vuoto('checkCircle', vista === 'attivi' ? 'Nessun allarme attivo' : 'Nessun allarme registrato');
    };

    el.addEventListener('click', async (e) => {
      const f = e.target.closest('[data-f]');
      if (f) { vista = f.dataset.f; disegna(); }
      const s = e.target.closest('[data-st]');
      if (s) { e.preventDefault(); apriStazione(s.dataset.st); }
      const t = e.target.closest('[data-tr]');
      if (t) { e.preventDefault(); apriTreno(t.dataset.tr); }
      const c = e.target.closest('[data-carico]');
      if (c) {
        try { await api.prendiInCarico(c.dataset.carico); toast('Allarme preso in carico', '', 'ok'); carica(); }
        catch (err) { toast('Errore', err.message, 'crit'); }
      }
    });

    carica();
    return { update() { carica(); } };
  },
};
