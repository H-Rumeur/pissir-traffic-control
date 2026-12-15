// Tratte: viaggi assegnati ai convogli. L'amministratore può crearle, modificarle ed eliminarle.
import { api } from '../api.js';
import { icon } from '../icons.js';
import { store } from '../store.js';
import { cat, chiudiOverlay, conAttesa, conferma, esc, modale, toast, vuoto } from '../ui.js';

const CATEGORIE = [['FR', 'Frecciarossa'], ['IC', 'Intercity'], ['RV', 'Regionale veloce'], ['R', 'Regionale']];
const STATI = { IN_VIAGGIO: 'In viaggio', IN_STAZIONE: 'In stazione', IN_ATTESA: 'Trattenuto', CAPOLINEA: 'Capolinea', SOPPRESSO: 'Soppresso', NON_ATTIVO: 'Non attivo' };

export default {
  titolo: 'Tratte',
  sottotitolo: 'Itinerari dei convogli (andata; il ritorno percorre le fermate in ordine inverso)',

  mount(el) {
    let tratte = null;
    let ultimoCaricamento = 0;
    el.innerHTML = `
      <div class="toolbar">
        <div class="muted" data-conteggio></div><div class="grow"></div>
        ${store.isAdmin ? `<button class="btn btn-primary" data-nuova>${icon('plus', 16)} Nuova tratta</button>` : ''}
      </div>
      <div class="card"><div class="route-list" data-lista><div class="card-body"><div class="skeleton" style="height:180px"></div></div></div></div>`;
    const q = (s) => el.querySelector(s);

    const carica = async () => {
      ultimoCaricamento = Date.now();
      try { tratte = await api.tratte(); disegna(); } catch (e) { toast('Impossibile caricare le tratte', e.message, 'crit'); }
    };

    const disegna = () => {
      q('[data-conteggio]').textContent = `${tratte.length} tratte configurate`;
      q('[data-lista]').innerHTML = tratte.length ? tratte.map(t => `
        <div class="route">
          <div><div class="cell-title">${cat(t.categoria)} ${esc(t.codiceTreno)}</div><div class="cell-sub">${esc(t.nome)}</div></div>
          <div class="route-path">${t.fermate.map((f, i) => `
            ${i > 0 ? `<span class="hop">${icon('chevronRight', 12)}${f.tempoDaPrecedente}′</span>` : ''}
            <span class="stop ${i === 0 || i === t.fermate.length - 1 ? 'terminal' : ''}">${esc(f.nomeVisualizzato)}</span>`).join('')}</div>
          <div><div class="cell-sub">Durata corsa</div><b class="num">${t.durataMinuti} min</b></div>
          <div><div class="cell-sub">Convoglio</div><span>${STATI[t.statoTreno] ?? '—'}</span></div>
          <div style="display:flex;gap:6px;justify-content:flex-end">
            ${store.isAdmin ? `
              <button class="btn btn-sm" data-modifica="${t.id}">${icon('edit', 14)} Modifica</button>
              <button class="btn btn-sm btn-ghost btn-icon" data-elimina="${t.id}" aria-label="Elimina tratta ${esc(t.codiceTreno)}" title="Elimina">${icon('trash', 15)}</button>` : ''}
          </div>
        </div>`).join('') : vuoto('route', 'Nessuna tratta configurata', store.isAdmin ? 'Creare la prima tratta con "Nuova tratta".' : '');
    };

    el.addEventListener('click', async (e) => {
      if (e.target.closest('[data-nuova]')) editor(null, carica);
      const m = e.target.closest('[data-modifica]');
      if (m) editor(tratte.find(t => t.id == m.dataset.modifica), carica);
      const d = e.target.closest('[data-elimina]');
      if (d) {
        const t = tratte.find(x => x.id == d.dataset.elimina);
        const ok = await conferma({ titolo: `Eliminare la tratta ${t.codiceTreno}?`, testo: `La tratta <b>${esc(t.nome)}</b> e il convoglio associato verranno rimossi. L'operazione non è reversibile.`, etichetta: 'Elimina tratta' });
        if (!ok) return;
        try { await api.eliminaTratta(t.id); toast('Tratta eliminata', t.codiceTreno, 'ok'); carica(); }
        catch (err) { toast('Eliminazione non riuscita', err.message, 'crit'); }
      }
    });

    carica();
    return { update() { if (Date.now() - ultimoCaricamento > 5000 && tratte) carica(); } };
  },
};

// =====================================================================================  editor

function editor(tratta, dopo) {
  const stato = store.stato;
  const nomi = Object.fromEntries(stato.stazioni.map(s => [s.nome, s.nomeVisualizzato]));
  const tempo = (a, b) => stato.collegamenti.find(c => (c.da === a && c.a === b) || (c.da === b && c.a === a))?.tempoMinuti;
  const vicini = (n) => stato.collegamenti.flatMap(c => c.da === n ? [c.a] : c.a === n ? [c.da] : []);
  let fermate = tratta ? tratta.fermate.map(f => f.stazione) : [];

  const m = modale({
    titolo: tratta ? `Modifica tratta ${tratta.codiceTreno}` : 'Nuova tratta',
    testo: tratta ? 'Le modifiche hanno effetto dalla prossima fermata del convoglio.' : 'Definire il convoglio e la sequenza delle fermate all\'andata.',
    ico: 'route', largo: true,
    corpo: `
      <div class="form-grid">
        <div class="field"><label for="f-codice">Codice convoglio</label>
          <input id="f-codice" class="input mono" maxlength="9" placeholder="es. RV2231" value="${esc(tratta?.codiceTreno ?? '')}" ${tratta ? 'disabled' : ''}>
          <span class="hint">Sigla di categoria seguita dal numero.</span></div>
        <div class="field"><label for="f-categoria">Categoria</label>
          <select id="f-categoria" class="select">${CATEGORIE.map(([c, n]) => `<option value="${c}" ${tratta?.categoria === c ? 'selected' : ''}>${c} · ${n}</option>`).join('')}</select></div>
        <div class="field full"><label for="f-nome">Nome della tratta</label>
          <input id="f-nome" class="input" maxlength="80" placeholder="es. Regionale Veloce Torino – Genova" value="${esc(tratta?.nome ?? '')}"></div>
      </div>
      <div class="field"><label>Fermate</label><div class="stops-editor" data-fermate></div></div>
      <div class="route-summary" data-riepilogo></div>
      <div data-errore></div>`,
    azioni: `<button class="btn" data-close>Annulla</button><button class="btn btn-primary" data-salva>${icon('check', 16)} ${tratta ? 'Salva modifiche' : 'Crea tratta'}</button>`,
  });
  const q = (s) => m.el.querySelector(s);

  function disegna() {
    const righe = [];
    fermate.forEach((f, i) => {
      if (i > 0) {
        const t = tempo(fermate[i - 1], f);
        righe.push(`<div class="stop-link ${t ? '' : 'bad'}">${t ? `${icon('arrowDown', 13)} ${t} min` : `${icon('alert', 13)} nessun collegamento diretto`}</div>`);
      }
      righe.push(`
        <div class="stop-row ${i > 0 && !tempo(fermate[i - 1], f) ? 'bad' : ''}">
          <span class="idx">${i + 1}</span>
          <div><b>${esc(nomi[f])}</b> <span class="t">${i === 0 ? 'origine' : i === fermate.length - 1 ? 'capolinea' : 'fermata intermedia'}</span></div>
          <div style="display:flex;gap:4px">
            <button class="btn btn-ghost btn-icon btn-sm" data-su="${i}" ${i === 0 ? 'disabled' : ''} aria-label="Sposta su">${icon('arrowUp', 14)}</button>
            <button class="btn btn-ghost btn-icon btn-sm" data-giu="${i}" ${i === fermate.length - 1 ? 'disabled' : ''} aria-label="Sposta giù">${icon('arrowDown', 14)}</button>
            <button class="btn btn-ghost btn-icon btn-sm" data-rimuovi="${i}" aria-label="Rimuovi">${icon('x', 14)}</button>
          </div>
        </div>`);
    });
    const ultima = fermate[fermate.length - 1];
    const candidati = (ultima ? vicini(ultima) : stato.stazioni.map(s => s.nome)).filter(n => !fermate.includes(n));
    righe.push(`
      <div style="display:flex;gap:8px;margin-top:4px">
        <select class="select" data-aggiungi-sel ${candidati.length ? '' : 'disabled'}>
          ${candidati.length ? candidati.map(n => `<option value="${n}">${esc(nomi[n])}${ultima ? ` · ${tempo(ultima, n)} min` : ''}</option>`).join('') : '<option>Nessuna stazione collegata disponibile</option>'}
        </select>
        <button class="btn" data-aggiungi ${candidati.length ? '' : 'disabled'}>${icon('plus', 15)} Aggiungi fermata</button>
      </div>
      <span class="hint" style="font-size:12px;color:var(--muted)">${ultima ? 'Sono proposte solo le stazioni collegate direttamente all\'ultima fermata.' : 'Scegliere la stazione di origine.'}</span>`);
    q('[data-fermate]').innerHTML = righe.join('');

    let durata = 0, valida = fermate.length >= 2;
    for (let i = 1; i < fermate.length; i++) {
      const t = tempo(fermate[i - 1], fermate[i]);
      if (!t) valida = false; else durata += t + (i > 1 ? stato.sostaMinuti : 0);
    }
    q('[data-riepilogo]').innerHTML = `
      <span>Fermate <b>${fermate.length}</b></span>
      <span>Durata stimata <b>${valida ? durata + ' min' : '—'}</b></span>
      <span>${fermate.length >= 2 ? `${esc(nomi[fermate[0]])} ${icon('swap', 13)} ${esc(nomi[ultima])}` : '<span class="muted">Almeno due fermate</span>'}</span>`;
    q('[data-salva]').disabled = !valida;
  }

  q('[data-fermate]').addEventListener('click', (e) => {
    const b = e.target.closest('button');
    if (!b) return;
    if (b.dataset.aggiungi !== undefined) fermate.push(q('[data-aggiungi-sel]').value);
    if (b.dataset.rimuovi !== undefined) fermate.splice(+b.dataset.rimuovi, 1);
    if (b.dataset.su !== undefined) { const i = +b.dataset.su; [fermate[i - 1], fermate[i]] = [fermate[i], fermate[i - 1]]; }
    if (b.dataset.giu !== undefined) { const i = +b.dataset.giu; [fermate[i + 1], fermate[i]] = [fermate[i], fermate[i + 1]]; }
    disegna();
  });

  q('[data-salva]').addEventListener('click', (e) => conAttesa(e.currentTarget, async () => {
    const dati = { codiceTreno: q('#f-codice').value.trim().toUpperCase(), nome: q('#f-nome').value.trim(), categoria: q('#f-categoria').value, fermate };
    try {
      if (tratta) await api.aggiornaTratta(tratta.id, dati); else await api.creaTratta(dati);
      chiudiOverlay();
      toast(tratta ? 'Tratta aggiornata' : 'Tratta creata', `${dati.codiceTreno || tratta.codiceTreno} · ${dati.nome}`, 'ok');
      dopo();
    } catch (err) {
      q('[data-errore]').innerHTML = `<div class="form-error">${icon('alert', 16)}<span>${esc(err.message)}</span></div>`;
    }
  }));

  disegna();
  (tratta ? q('#f-nome') : q('#f-codice')).focus();
}
