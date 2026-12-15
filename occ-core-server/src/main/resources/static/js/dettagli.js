// Pannelli di dettaglio (drawer) per treni e stazioni, aggiornati in tempo reale mentre sono aperti.
import { api } from './api.js';
import { icon } from './icons.js';
import { store, aggiorna } from './store.js';
import { cat, chipGuasto, chipStazione, chipTreno, conAttesa, conferma, dataOra, drawer, esc, fa, modale, ora, ritardo, toast, tra } from './ui.js';

function periodico(o, fn) {
  fn();
  const t = setInterval(() => { if (!o.el.isConnected) clearInterval(t); else fn(); }, 2500);
}

// =====================================================================================  treno

export function apriTreno(codice) {
  const o = drawer({ titolo: esc(codice), sottotitolo: 'Caricamento…', corpo: '<div class="skeleton" style="height:320px"></div>' });
  const corpo = o.el.querySelector('[data-corpo]');
  const piede = o.el.querySelector('[data-piede]');

  periodico(o, async () => {
    let d;
    try { d = await api.treno(codice); } catch (e) { corpo.innerHTML = `<div class="form-error">${esc(e.message)}</div>`; return; }
    const t = d.treno;
    o.el.querySelector('[data-titolo]').innerHTML = `${cat(t.categoria)} ${esc(t.codice)} ${chipTreno(t)}`;
    o.el.querySelector('[data-sottotitolo]').textContent = `${t.nomeTratta ?? 'Nessuna tratta assegnata'} · corsa di ${t.direzione?.toLowerCase() ?? '—'}`;

    const posizione = t.stato === 'IN_VIAGGIO'
      ? `${store.nomeStazione(t.stazionePrecedente)} → ${store.nomeStazione(t.prossimaStazione)}`
      : t.stazioneAttuale ? store.nomeStazione(t.stazioneAttuale) : '—';

    corpo.innerHTML = `
      ${t.inAllarme ? `<div class="form-error">${icon('alert', 16)}<span>${esc(t.messaggio ?? 'Treno in allarme')}</span></div>` : ''}
      <div class="stat-row">
        <div class="stat"><div class="l">Ritardo</div><div class="v">${ritardo(t.ritardoMinuti)}</div></div>
        <div class="stat"><div class="l">Arrivo al capolinea</div><div class="v">${ora(t.arrivoPrevistoDestinazione, false)}</div></div>
        <div class="stat"><div class="l">Ultimo segnale</div><div class="v" style="font-size:14px">${fa(t.ultimaTelemetria)}</div></div>
      </div>
      <div>
        <div class="section-title">Posizione</div>
        <div class="mini-list"><div class="mini-row">${icon('radio', 16)}<span>${esc(posizione)}</span>
          <span class="r muted">${esc(t.messaggio ?? '')}</span></div>
          ${t.stato === 'IN_VIAGGIO' ? `<div class="mini-row"><div class="progress ${t.statoTelemetria === 'FERMO_IN_LINEA' ? 'crit' : ''}"><span style="width:${Math.round(t.progresso * 100)}%"></span></div>
            <span class="r num">${Math.round(t.progresso * 100)}%</span></div>` : ''}
        </div>
      </div>
      <div>
        <div class="section-title">Itinerario ${t.origine ? `· ${esc(store.nomeStazione(t.origine))} → ${esc(store.nomeStazione(t.destinazione))}` : ''}</div>
        ${d.itinerario.length ? `<div class="timeline">${d.itinerario.map(f => `
          <div class="tl-item ${f.stato}">
            <div class="tl-dot">${f.stato === 'PASSATA' ? icon('check', 13) : ''}</div>
            <div><div class="tl-name">${esc(f.nomeVisualizzato)}</div>
              <div class="tl-sub">${f.tempoDaPrecedente ? `${f.tempoDaPrecedente} min dalla fermata precedente` : 'Origine'}</div></div>
            <div class="tl-time">${f.orarioEffettivo ? `<b>${ora(f.orarioEffettivo)}</b><div class="p">effettivo</div>`
              : f.orarioPrevisto ? `${ora(f.orarioPrevisto)}<div class="p">previsto ${tra(f.orarioPrevisto)}</div>` : '<span class="muted">—</span>'}</div>
          </div>`).join('')}</div>` : '<div class="mini-empty">Nessuna tratta configurata per questo convoglio.</div>'}
      </div>
      <div>
        <div class="section-title">Ultimi transiti</div>
        <div class="mini-list">${d.transiti.slice(0, 8).map(x => `
          <div class="mini-row">${x.tipo === 'INGRESSO' ? icon('arrowDown', 15) : icon('arrowUp', 15)}
            <span>${x.tipo === 'INGRESSO' ? 'Arrivo a' : 'Partenza da'} <b>${esc(x.nomeStazione)}</b></span>
            ${x.differito ? '<span class="chip warn" title="Consegnato dal buffer locale della stazione">differito</span>' : ''}
            <span class="r num muted">${ora(x.timestamp)}</span></div>`).join('') || '<div class="mini-empty">Nessun transito registrato.</div>'}
        </div>
      </div>`;

    if (store.isAdmin) {
      piede.classList.remove('hidden');
      piede.innerHTML = t.stato === 'SOPPRESSO'
        ? `<button class="btn btn-primary" data-riattiva>${icon('refresh', 16)} Riattiva treno</button>`
        : `<button class="btn btn-danger" data-sopprimi ${t.stato === 'IN_VIAGGIO' ? 'disabled title="Si può sopprimere solo un treno fermo in stazione"' : ''}>${icon('x', 16)} Sopprimi treno</button>`;
      piede.querySelector('[data-sopprimi]')?.addEventListener('click', async (e) => {
        const ok = await conferma({ titolo: `Sopprimere il treno ${codice}?`, testo: 'Il convoglio verrà fermato nella stazione in cui si trova e non proseguirà la corsa. L\'operazione è annullabile riattivando il treno.', etichetta: 'Sopprimi treno' });
        if (!ok) return;
        try { await api.sopprimi(codice); toast('Treno soppresso', `${codice} non proseguirà la corsa.`, 'warn'); aggiorna(); apriTreno(codice); }
        catch (err) { toast('Operazione non riuscita', err.message, 'crit'); }
      });
      piede.querySelector('[data-riattiva]')?.addEventListener('click', (e) => conAttesa(e.currentTarget, async () => {
        try { await api.riattiva(codice); toast('Treno riattivato', `${codice} rientrerà in servizio dalla stazione di origine.`, 'ok'); aggiorna(); }
        catch (err) { toast('Operazione non riuscita', err.message, 'crit'); }
      }));
    }
  });
}

// =====================================================================================  stazione

export function apriStazione(nome) {
  const o = drawer({ titolo: esc(store.nomeStazione(nome)), sottotitolo: 'Caricamento…', corpo: '<div class="skeleton" style="height:320px"></div>' });
  const corpo = o.el.querySelector('[data-corpo]');
  const piede = o.el.querySelector('[data-piede]');

  const riga = (x, testoOra) => `
    <div class="mini-row clickable" data-treno="${esc(x.codice)}" style="cursor:pointer">
      ${cat(x.categoria)} <b>${esc(x.codice)}</b>
      <span class="muted">${esc(x.provenienzaODestinazione)}</span>
      <span class="r">${testoOra}<div style="font-size:12px">${ritardo(x.ritardoMinuti)}</div></span>
    </div>`;

  periodico(o, async () => {
    let d;
    try { d = await api.stazione(nome); } catch (e) { corpo.innerHTML = `<div class="form-error">${esc(e.message)}</div>`; return; }
    const s = d.stazione;
    o.el.querySelector('[data-titolo]').innerHTML = `${esc(s.nomeVisualizzato)} ${chipStazione(s.stato)}`;
    o.el.querySelector('[data-sottotitolo]').textContent = `${s.sigla} · ${s.numeroBinari} binari · nodo "${s.nome}"`;
    const sensore = (v) => `<span class="sensor ${v === 'OK' ? 'ok' : v === 'KO' ? 'ko' : ''}"><i></i>${v === 'OK' ? 'Attivo' : v === 'KO' ? 'Guasto' : 'n/d'}</span>`;

    corpo.innerHTML = `
      <div class="stat-row">
        <div class="stat"><div class="l">Sensore ingresso</div><div class="v" style="font-size:14px">${sensore(s.sensoreIn)}</div></div>
        <div class="stat"><div class="l">Sensore uscita</div><div class="v" style="font-size:14px">${sensore(s.sensoreOut)}</div></div>
        <div class="stat"><div class="l">Heartbeat</div><div class="v" style="font-size:14px">${fa(s.ultimoHeartbeat)}</div></div>
      </div>
      ${s.messaggiInBuffer > 0 ? `<div class="form-error" style="background:var(--warn-soft);color:var(--warn-text);border-color:transparent">${icon('database', 16)}<span>${s.messaggiInBuffer} messaggi in attesa nel buffer locale della stazione</span></div>` : ''}
      <div>
        <div class="section-title">${icon('arrowDown', 14)} Treni in arrivo</div>
        <div class="mini-list">${d.inArrivo.map(x => riga(x, `<b class="num">${ora(x.orarioPrevisto)}</b>`)).join('') || '<div class="mini-empty">Nessun treno in avvicinamento.</div>'}</div>
      </div>
      <div>
        <div class="section-title">${icon('station', 14)} In stazione</div>
        <div class="mini-list">${d.inSosta.map(x => riga(x, x.stato === 'IN_ATTESA' ? '<span class="chip warn">trattenuto</span>' : x.orarioPrevisto ? `partenza <b class="num">${ora(x.orarioPrevisto)}</b>` : '<span class="chip accent">capolinea</span>')).join('') || '<div class="mini-empty">Nessun treno in sosta.</div>'}</div>
      </div>
      <div>
        <div class="section-title">${icon('clock', 14)} Transiti previsti</div>
        <div class="mini-list">${d.previsti.map(x => riga(x, `<span class="num">${ora(x.orarioPrevisto)}</span>`)).join('') || '<div class="mini-empty">Nessun altro transito previsto.</div>'}</div>
      </div>
      <div>
        <div class="section-title">${icon('wrench', 14)} Guasti</div>
        <div class="mini-list">${d.guasti.slice(0, 5).map(g => `
          <div class="mini-row"><span class="muted num">#${g.id}</span><span>${esc(g.tipoLeggibile)}</span>${chipGuasto(g.stato)}<span class="r muted num">${dataOra(g.apertoIl)}</span></div>`).join('') || '<div class="mini-empty">Nessun guasto registrato.</div>'}</div>
      </div>
      <div>
        <div class="section-title">${icon('history', 14)} Ultimi transiti</div>
        <div class="mini-list">${d.transiti.slice(0, 8).map(x => `
          <div class="mini-row">${x.tipo === 'INGRESSO' ? icon('arrowDown', 15) : icon('arrowUp', 15)}<b>${esc(x.codiceTreno)}</b>
            <span class="muted">${x.tipo === 'INGRESSO' ? 'arrivo' : 'partenza'}</span>
            ${x.differito ? '<span class="chip warn">differito</span>' : ''}
            <span class="r num muted">${ora(x.timestamp)}</span></div>`).join('') || '<div class="mini-empty">Nessun transito registrato.</div>'}</div>
      </div>`;
    corpo.querySelectorAll('[data-treno]').forEach((el) => el.addEventListener('click', () => apriTreno(el.dataset.treno)));

    if (store.isAdmin && ['OPERATIVA', 'DEGRADATA'].includes(s.stato)) {
      piede.classList.remove('hidden');
      piede.innerHTML = `<span class="muted" style="margin-right:auto;font-size:12px;align-self:center">Strumento di dimostrazione</span>
        <button class="btn" data-simula>${icon('zap', 16)} Simula guasto</button>`;
      piede.querySelector('[data-simula]').addEventListener('click', () => simulaGuasto(s));
    } else {
      piede.classList.add('hidden');
    }
  });
}

function simulaGuasto(s) {
  const m = modale({
    titolo: `Simula un guasto a ${s.nomeVisualizzato}`,
    testo: 'Il nodo stazione riceverà il comando e segnalerà il guasto alla centrale come farebbe il personale di stazione.',
    ico: 'zap', tono: 'crit',
    corpo: `
      <div class="field"><label for="tipo-g">Tipo di guasto</label>
        <select id="tipo-g" class="select">
          <option value="GUASTO_BINARIO">Rottura di un binario</option>
          <option value="DERAGLIAMENTO">Treno deragliato</option>
          <option value="GUASTO_LINEA">Guasto alla linea elettrica</option>
        </select></div>
      <div class="field"><label for="descr-g">Descrizione</label>
        <input id="descr-g" class="input" value="Segnalazione dal personale di stazione"></div>`,
    azioni: `<button class="btn" data-close>Annulla</button><button class="btn btn-danger" data-ok>${icon('zap', 16)} Invia guasto</button>`,
  });
  m.el.querySelector('[data-ok]').addEventListener('click', (e) => conAttesa(e.currentTarget, async () => {
    try {
      await api.simulaGuasto(s.nome, m.el.querySelector('#tipo-g').value, m.el.querySelector('#descr-g').value);
      m.chiudi();
      toast('Comando inviato', `Il nodo ${s.nomeVisualizzato} segnalerà il guasto.`, 'warn');
    } catch (err) { toast('Operazione non riuscita', err.message, 'crit'); }
  }));
}
