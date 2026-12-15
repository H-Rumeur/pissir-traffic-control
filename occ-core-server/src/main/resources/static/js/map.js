// Schema della rete in SVG: binari, stazioni colorate per stato e treni animati in tempo reale.
import { store } from './store.js';
import { coloreStazione, esc } from './ui.js';

const NS = 'http://www.w3.org/2000/svg';
const CAT = { FR: 'var(--cat-FR)', IC: 'var(--cat-IC)', RV: 'var(--cat-RV)', R: 'var(--cat-R)' };

export function creaMappa(contenitore, { suStazione, suTreno } = {}) {
  let svg = null;
  let firma = '';
  let evidenziata = [];
  const posizioniVisualizzate = new Map(); // codice -> {x, y}
  let frame = null;

  function costruisci(stato) {
    const xs = stato.stazioni.map((s) => s.posX), ys = stato.stazioni.map((s) => s.posY);
    const minX = Math.min(...xs) - 95, maxX = Math.max(...xs) + 85, minY = Math.min(...ys) - 62, maxY = Math.max(...ys) + 52;
    contenitore.innerHTML = `
      <svg viewBox="${minX} ${minY} ${maxX - minX} ${maxY - minY}" role="img" aria-label="Schema della rete ferroviaria">
        <defs><pattern id="griglia" width="40" height="40" patternUnits="userSpaceOnUse">
          <path d="M40 0H0V40" fill="none" stroke="var(--map-grid)" stroke-width="1"/></pattern></defs>
        <rect x="${minX}" y="${minY}" width="${maxX - minX}" height="${maxY - minY}" fill="url(#griglia)"/>
        <g class="g-tracks"></g><g class="g-stations"></g><g class="g-trains"></g>
      </svg>`;
    svg = contenitore.querySelector('svg');
    const pos = Object.fromEntries(stato.stazioni.map((s) => [s.nome, s]));

    const gT = svg.querySelector('.g-tracks');
    for (const c of stato.collegamenti) {
      const a = pos[c.da], b = pos[c.a];
      if (!a || !b) continue;
      const g = document.createElementNS(NS, 'g');
      g.dataset.tratto = chiave(c.da, c.a);
      const mx = (a.posX + b.posX) / 2, my = (a.posY + b.posY) / 2;
      const dx = b.posX - a.posX, dy = b.posY - a.posY, len = Math.hypot(dx, dy) || 1;
      const nx = -dy / len * 14, ny = dx / len * 14;
      g.innerHTML = `
        <line class="track" x1="${a.posX}" y1="${a.posY}" x2="${b.posX}" y2="${b.posY}"/>
        <line class="track-ties" x1="${a.posX}" y1="${a.posY}" x2="${b.posX}" y2="${b.posY}"/>
        <text class="track-time" x="${mx + nx}" y="${my + ny + 4}" text-anchor="middle">${c.tempoMinuti}′</text>`;
      gT.append(g);
    }

    const gS = svg.querySelector('.g-stations');
    for (const s of stato.stazioni) {
      const g = document.createElementNS(NS, 'g');
      g.classList.add('station');
      g.dataset.nome = s.nome;
      g.setAttribute('tabindex', '0');
      g.setAttribute('role', 'button');
      g.setAttribute('aria-label', `Stazione ${s.nomeVisualizzato}`);
      const sopra = s.posY < 160;
      const ly = sopra ? s.posY - 36 : s.posY + 34;
      g.innerHTML = `
        <circle class="halo" cx="${s.posX}" cy="${s.posY}" r="12" stroke="var(--crit)"/>
        <circle class="ring" cx="${s.posX}" cy="${s.posY}" r="12"/>
        <text class="st-label" x="${s.posX}" y="${ly}" text-anchor="middle">${esc(s.nomeVisualizzato)}</text>
        <text class="st-sub" x="${s.posX}" y="${ly + 15}" text-anchor="middle"></text>`;
      g.addEventListener('click', () => suStazione?.(s.nome));
      g.addEventListener('keydown', (e) => { if (e.key === 'Enter') suStazione?.(s.nome); });
      gS.append(g);
    }
    applicaEvidenza();
  }

  function aggiorna(stato) {
    if (!stato) return;
    const f = stato.stazioni.map((s) => s.nome).join() + '|' + stato.collegamenti.map((c) => c.id).join();
    if (f !== firma) { firma = f; costruisci(stato); }
    for (const s of stato.stazioni) {
      const g = svg.querySelector(`.station[data-nome="${s.nome}"]`);
      if (!g) continue;
      g.querySelector('.ring').setAttribute('stroke', coloreStazione(s.stato));
      g.classList.toggle('alarm', s.stato === 'GUASTA' || s.stato === 'NON_RAGGIUNGIBILE');
      const sub = { GUASTA: 'GUASTO', NON_RAGGIUNGIBILE: 'NON RAGGIUNGIBILE', DEGRADATA: 'SENSORE KO', NON_CONNESSA: 'non connessa' }[s.stato] || s.sigla;
      const t = g.querySelector('.st-sub');
      t.textContent = sub;
      t.setAttribute('fill', s.stato === 'OPERATIVA' ? 'var(--muted)' : coloreStazione(s.stato));
    }
    sincronizzaTreni(stato);
    if (!frame) frame = requestAnimationFrame(anima);
  }

  function sincronizzaTreni(stato) {
    const gTr = svg.querySelector('.g-trains');
    const visibili = stato.treni.filter((t) => ['IN_VIAGGIO', 'IN_STAZIONE', 'IN_ATTESA', 'CAPOLINEA'].includes(t.stato));
    const codici = new Set(visibili.map((t) => t.codice));
    gTr.querySelectorAll('.train').forEach((el) => { if (!codici.has(el.dataset.codice)) { el.remove(); posizioniVisualizzate.delete(el.dataset.codice); } });
    for (const t of visibili) {
      let g = gTr.querySelector(`.train[data-codice="${t.codice}"]`);
      if (!g) {
        g = document.createElementNS(NS, 'g');
        g.classList.add('train');
        g.dataset.codice = t.codice;
        const w = t.codice.length * 8.2 + 14;
        g.innerHTML = `<title></title><rect x="${-w / 2}" y="-11" width="${w}" height="22" rx="6"/><text text-anchor="middle" y="4.5">${esc(t.codice)}</text>`;
        g.addEventListener('click', (e) => { e.stopPropagation(); suTreno?.(t.codice); });
        gTr.append(g);
      }
      g.querySelector('rect').setAttribute('fill', CAT[t.categoria] || 'var(--neutral)');
      g.classList.toggle('alarm', t.inAllarme || t.statoTelemetria === 'FERMO_IN_LINEA');
      g.classList.toggle('dim', t.stato === 'CAPOLINEA' || t.stato === 'IN_ATTESA');
      g.querySelector('title').textContent = `${t.codice} · ${t.nomeTratta ?? ''}`;
      g._treno = t;
    }
  }

  /** Posizione "vera" del treno: interpolazione sulla tratta a partire dall'ultima telemetria. */
  function bersaglio(t, stato, perStazione) {
    const pos = (n) => stato.stazioni.find((s) => s.nome === n);
    if (t.stato === 'IN_VIAGGIO' && t.stazionePrecedente && t.prossimaStazione) {
      const a = pos(t.stazionePrecedente), b = pos(t.prossimaStazione);
      if (!a || !b) return null;
      let p = t.progresso ?? 0;
      if (t.statoTelemetria !== 'FERMO_IN_LINEA' && t.partenzaEffettiva && t.arrivoPrevisto) {
        const durata = Math.max(1, t.arrivoPrevisto - t.partenzaEffettiva);
        const rif = t.ultimaTelemetria ?? t.partenzaEffettiva;
        p = Math.min(0.97, p + Math.max(0, store.ora() - rif) / durata);
      }
      return { x: a.posX + (b.posX - a.posX) * p, y: a.posY + (b.posY - a.posY) * p };
    }
    const s = pos(t.stazioneAttuale);
    if (!s) return null;
    const i = perStazione.get(s.nome) ?? 0;
    perStazione.set(s.nome, i + 1);
    const w = t.codice.length * 8.2 + 14;
    const sinistra = s.posX > 820; // stazioni sul bordo destro: treni a sinistra
    return { x: s.posX + (sinistra ? -1 : 1) * (22 + w / 2), y: s.posY - 12 + i * 25 };
  }

  function anima() {
    frame = null;
    const stato = store.stato;
    if (!svg || !stato || !svg.isConnected) return;
    const perStazione = new Map();
    svg.querySelectorAll('.train').forEach((g) => {
      const b = bersaglio(g._treno, stato, perStazione);
      if (!b) { g.style.display = 'none'; return; }
      g.style.display = '';
      const cur = posizioniVisualizzate.get(g.dataset.codice) || b;
      const salto = Math.hypot(b.x - cur.x, b.y - cur.y) > 250;
      const nx = salto ? b.x : cur.x + (b.x - cur.x) * 0.12, ny = salto ? b.y : cur.y + (b.y - cur.y) * 0.12;
      posizioniVisualizzate.set(g.dataset.codice, { x: nx, y: ny });
      g.setAttribute('transform', `translate(${nx.toFixed(1)} ${ny.toFixed(1)})`);
    });
    frame = requestAnimationFrame(anima);
  }

  function applicaEvidenza() {
    if (!svg) return;
    const coppie = new Set();
    for (let i = 0; i + 1 < evidenziata.length; i++) coppie.add(chiave(evidenziata[i], evidenziata[i + 1]));
    svg.querySelectorAll('[data-tratto]').forEach((g) => g.querySelector('.track').classList.toggle('hl', coppie.has(g.dataset.tratto)));
  }

  return {
    aggiorna,
    evidenzia(fermate) { evidenziata = fermate || []; applicaEvidenza(); },
    distruggi() { if (frame) cancelAnimationFrame(frame); frame = null; },
  };
}

const chiave = (a, b) => [a, b].sort().join('~');
