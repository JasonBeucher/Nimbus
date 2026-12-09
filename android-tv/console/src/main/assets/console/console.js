'use strict';
// Console. ConsoleActivity provides window.Console (the games in Console/, the emulators installed, starting a game);
// this page draws the shelves and moves the focus: left/right along a row, up/down between rows, OK (A) to play,
// Back (B) to come back to the start, L1/R1 to jump a row.

(function start() {
  if (window.Console) return main(window.Console);
  // Outside the app (a desktop browser, while designing): ?dev=<file> loads a stand-in bridge first.
  const dev = new URLSearchParams(location.search).get('dev');
  if (!dev) return;
  const s = document.createElement('script');
  s.src = dev;
  s.onload = () => main(window.Console);
  document.head.append(s);
})();

function main(C) {
  // Consoles: their name, a short badge, and the two colours a box without a cover is made of.
  const SYSTEMS = {
    nes: { name: 'NES', short: 'NES', k: ['215, 38, 61', '92, 15, 27'] },
    snes: { name: 'Super Nintendo', short: 'SNES', k: ['108, 92, 231', '45, 31, 110'] },
    n64: { name: 'Nintendo 64', short: 'N64', k: ['31, 157, 85', '12, 61, 34'] },
    gb: { name: 'Game Boy', short: 'GB', k: ['139, 172, 15', '48, 98, 48'] },
    gbc: { name: 'Game Boy Color', short: 'GBC', k: ['142, 68, 236', '59, 20, 112'] },
    gba: { name: 'Game Boy Advance', short: 'GBA', k: ['74, 74, 224', '27, 27, 107'] },
    nds: { name: 'Nintendo DS', short: 'DS', k: ['134, 144, 164', '50, 56, 68'] },
    md: { name: 'Mega Drive', short: 'MD', k: ['43, 107, 224', '13, 31, 79'] },
    sms: { name: 'Master System', short: 'SMS', k: ['224, 53, 43', '79, 15, 11'] },
    gg: { name: 'Game Gear', short: 'GG', k: ['82, 88, 104', '24, 27, 34'] },
    psx: { name: 'PlayStation', short: 'PS1', k: ['91, 110, 225', '30, 37, 87'] },
    psp: { name: 'PSP', short: 'PSP', k: ['72, 80, 96', '16, 19, 25'] },
    gc: { name: 'GameCube', short: 'GC', k: ['112, 86, 199', '42, 29, 92'] },
    pce: { name: 'PC Engine', short: 'PCE', k: ['239, 108, 53', '92, 35, 11'] },
    a2600: { name: 'Atari 2600', short: '2600', k: ['196, 87, 44', '61, 26, 12'] },
  };
  const EMU = { retroarch: 'RetroArch', ppsspp: 'PPSSPP', drastic: 'DraStic', dolphin: 'Dolphin' };
  const CORES = {
    fceumm: 'FCEUmm', snes9x: 'Snes9x', gambatte: 'Gambatte', mgba: 'mGBA', genesis_plus_gx: 'Genesis Plus GX',
    mupen64plus_next_gles3: 'Mupen64Plus-Next', swanstation: 'SwanStation', mednafen_pce_fast: 'Beetle PCE Fast',
    stella2014: 'Stella 2014',
  };
  const NIGHT = ['146, 170, 255', '30, 37, 87'];
  const PLAY = '<svg viewBox="0 0 24 24" width="1.15vw" height="1.15vw" aria-hidden="true"><path d="M7 4.8v14.4a1 1 0 0 0 1.5.86l11.6-7.2a1 1 0 0 0 0-1.72L8.5 3.94A1 1 0 0 0 7 4.8Z" fill="currentColor"/></svg>';

  const $ = (s, el = document) => el.querySelector(s);
  const body = document.body;
  const rowsEl = $('#rows');
  const hero = $('#hero');
  const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);

  // ---- The bridge's asynchronous answers ----
  let seq = 0;
  const waiting = new Map();
  window.consoleReply = (id, ok, text) => {
    const w = waiting.get(id);
    if (!w) return;
    waiting.delete(id);
    ok ? w.resolve(text) : w.reject(new Error(text));
  };
  const ask = (method, ...args) => new Promise((resolve, reject) => {
    const id = ++seq;
    waiting.set(id, { resolve, reject });
    C[method](id, ...args);
  });

  // ---- Library ----
  let lib = { access: true, games: [], root: '' };
  let emus = {};
  let rows = []; // [{key, title, count, items: [{type: 'game'|'emu'|'access', ...}]}]
  let ri = 0; // focused row
  const ci = {}; // focused card, per row
  const recent = () => { try { return JSON.parse(localStorage.getItem('console.recent')) || []; } catch { return []; } };
  function remember(path) {
    localStorage.setItem('console.recent', JSON.stringify([path, ...recent().filter((p) => p !== path)].slice(0, 12)));
  }
  // RetroArch cores already used from here: their download hint is no longer worth the room
  const usedCores = () => { try { return JSON.parse(localStorage.getItem('console.cores')) || []; } catch { return []; } };
  function useCore(core) {
    if (core && !usedCores().includes(core)) localStorage.setItem('console.cores', JSON.stringify([...usedCores(), core]));
  }

  function load() {
    try { lib = JSON.parse(C.library()); } catch { lib = { access: false, games: [], root: '' }; }
    try { emus = JSON.parse(C.emulators()); } catch { emus = {}; }
    heroKey = ''; // fresh data (an emulator just installed, a core now used): redraw even if the focus stays put
    build();
  }

  // The emulators the consoles need, each once, with the consoles it plays.
  function emulatorItems() {
    const seen = new Map();
    for (const [sys, e] of Object.entries(emus)) {
      if (!seen.has(e.emulator)) seen.set(e.emulator, { type: 'emu', emulator: e.emulator, pkg: e.pkg, store: e.store, systems: [] });
      seen.get(e.emulator).systems.push(SYSTEMS[sys]?.name || sys);
    }
    return [...seen.values()];
  }

  function build() {
    const keep = rows[ri] && { key: rows[ri].key, id: idOf(rows[ri].items[ci[rows[ri].key] || 0]) };
    rows = [];
    if (!lib.access) rows.push({ key: 'access', title: 'Accès aux jeux', items: [{ type: 'access' }] });
    const byPath = new Map(lib.games.map((g) => [g.path, g]));
    const rec = recent().map((p) => byPath.get(p)).filter(Boolean).slice(0, 10);
    if (rec.length) rows.push({ key: 'recent', title: 'Récemment joués', items: rec.map((g) => ({ type: 'game', ...g })) });
    for (const sys of Object.keys(SYSTEMS)) {
      const games = lib.games.filter((g) => g.system === sys);
      if (games.length) rows.push({ key: sys, title: SYSTEMS[sys].name, count: games.length, items: games.map((g) => ({ type: 'game', ...g })) });
    }
    rows.push({ key: 'emu', title: 'Émulateurs', items: emulatorItems() });
    body.dataset.state = !lib.access ? 'locked' : lib.games.length ? 'games' : 'empty';
    // Back where the focus was, if that row and card are still there.
    ri = 0;
    if (keep) {
      const r = rows.findIndex((x) => x.key === keep.key);
      if (r >= 0) {
        ri = r;
        const c = rows[r].items.findIndex((it) => idOf(it) === keep.id);
        ci[keep.key] = Math.max(0, c);
      }
    } else if (body.dataset.state === 'empty') ri = rows.length - 1; // nothing to play yet: the emulators
    for (const r of rows) ci[r.key] = Math.min(ci[r.key] || 0, r.items.length - 1);
    render();
  }
  const idOf = (it) => it && (it.path || it.emulator || it.type);

  // ---- Cards ----
  function face(it, big) {
    if (it.type === 'game') {
      const sys = SYSTEMS[it.system] || { short: it.system, k: NIGHT };
      if (it.cover) return `<span class="face"><img alt="" src="${esc(it.cover)}"></span>`;
      return `<span class="face made" style="--k1:${sys.k[0]};--k2:${sys.k[1]}">`
        + `<span class="badge">${esc(sys.short)}</span><p class="name"${big ? ' style="font-size:2.6vw"' : ''}>${esc(it.name)}</p></span>`;
    }
    if (it.type === 'emu') {
      return `<span class="face emu ${it.pkg ? 'ready' : 'missing'}"><p class="name">${esc(EMU[it.emulator] || it.emulator)}</p>`
        + `<span class="state">${it.pkg ? 'Installé' : 'À installer'}</span></span>`;
    }
    return `<span class="face emu missing"><p class="name">Autoriser l’accès</p><span class="state">aux fichiers</span></span>`;
  }
  const labelOf = (it) => it.type === 'game' ? it.name : it.type === 'emu' ? (it.pkg ? 'Installé' : 'OK : fiche Play Store') : 'OK : réglage Android';

  function render() {
    rowsEl.innerHTML = rows.map((r, n) => `<section class="shelf" data-row="${n}"><h2><b>${esc(r.title)}</b>${r.count ? ` · ${r.count}` : ''}</h2>`
      + `<div class="line">${r.items.map((it, k) => `<div class="card" data-k="${k}">${face(it)}<span class="label">${esc(labelOf(it))}</span></div>`).join('')}</div></section>`).join('');
    // a cover that fails to load becomes a made box
    rowsEl.querySelectorAll('.face img').forEach((img) => {
      img.onerror = () => {
        const card = img.closest('.card'), row = rows[+card.closest('.shelf').dataset.row];
        const it = row.items[+card.dataset.k];
        it.cover = null;
        img.closest('.face').outerHTML = face(it);
      };
    });
    show();
  }

  function current() {
    const r = rows[ri];
    return r && r.items[ci[r.key] || 0];
  }

  function show() {
    rowsEl.querySelectorAll('.card.on').forEach((c) => c.classList.remove('on'));
    const shelf = rowsEl.children[ri];
    if (!shelf) return;
    const card = shelf.querySelector(`.card[data-k="${ci[rows[ri].key] || 0}"]`);
    card?.classList.add('on');
    // the focused row at the top of the rows, the next one peeking below; the band only moves by this transform,
    // never by a scroll the browser may have done on its own (it is overflow: hidden, not scrollable by the remote)
    rowsEl.parentElement.scrollTop = 0;
    rowsEl.style.transform = `translateY(${-shelf.offsetTop}px)`;
    // and the focused card within the screen
    const line = shelf.querySelector('.line');
    if (card) {
      const edge = innerWidth * 0.048, x = card.offsetLeft, w = card.offsetWidth;
      let shift = -(parseFloat(line.dataset.x) || 0);
      if (x - shift + w > innerWidth - edge) shift = x + w - innerWidth + edge;
      if (x - shift < edge) shift = x - edge;
      shift = Math.max(0, shift);
      line.dataset.x = String(-shift);
      line.style.transform = `translateX(${-shift}px)`;
    }
    paintHero(current());
  }

  // ---- The selected game, at the top ----
  let heroKey = '';
  function paintHero(it) {
    const key = body.dataset.state + ':' + idOf(it);
    if (key === heroKey) return;
    heroKey = key;
    hero.classList.add('swap');
    clearTimeout(paintHero.t);
    paintHero.t = setTimeout(() => {
      fillHero(it);
      hero.classList.remove('swap');
    }, 140);
  }

  function setColours(k) {
    document.documentElement.style.setProperty('--c1', k[0]);
    document.documentElement.style.setProperty('--c2', k[1]);
  }

  function fillHero(it) {
    const kicker = $('.kicker', hero), title = $('.title', hero), meta = $('.meta', hero), note = $('.note', hero);
    const action = $('#action'), box = $('.box', hero);
    box.innerHTML = '';
    let k = NIGHT, act = '', words = '', top = 'Console', name = '', line = '';
    const state = body.dataset.state;
    if (it?.type === 'game') {
      const sys = SYSTEMS[it.system], e = emus[it.system] || {};
      k = sys.k;
      top = sys.name;
      name = it.name;
      line = [EMU[e.emulator], e.core && `cœur ${CORES[e.core] || e.core}`, size(it.size)].filter(Boolean).join(' · ');
      if (!e.pkg) {
        words = `${EMU[e.emulator]} n’est pas encore installé : OK ouvre sa fiche Play Store.`;
        act = `Installer ${EMU[e.emulator]}`;
      } else {
        act = `${PLAY}Jouer`;
        if (e.emulator === 'retroarch' && !usedCores().includes(e.core)) words = `Si RetroArch annonce qu’il manque le cœur ${CORES[e.core] || e.core}, télécharge-le dans RetroArch : Mise à jour en ligne → Télécharger des cœurs.`;
      }
      box.innerHTML = face(it, true);
    } else if (it?.type === 'emu') {
      top = 'Émulateur';
      name = EMU[it.emulator] || it.emulator;
      line = `Pour ${it.systems.join(', ')}`;
      if (!it.pkg) { words = 'Pas encore installé : OK ouvre sa fiche dans le Play Store, il ne reste qu’à appuyer sur Installer.'; act = 'Ouvrir le Play Store'; }
      else if (it.emulator === 'retroarch') words = 'Installé. Ses cœurs (un par console) se téléchargent dans RetroArch : Mise à jour en ligne → Télécharger des cœurs.';
      else words = 'Installé, prêt à jouer.';
    } else if (state === 'locked' || it?.type === 'access') {
      name = 'La Console doit pouvoir lire tes jeux';
      words = 'Ils sont rangés dans le dossier Console du téléphone : autorise la Console à accéder à tous les fichiers.';
      act = 'Autoriser';
    }
    if (state === 'empty' && it?.type !== 'game') {
      top = 'Console';
      name = 'Aucun jeu pour l’instant';
      words = 'Copie tes jeux dans le dossier Console du téléphone (par câble depuis le PC), un sous-dossier par console :'
        + `<span class="folders">${Object.entries(SYSTEMS).map(([dir, s]) => `<code title="${esc(s.name)}">${dir}</code>`).join('')}</span>`;
      act = it?.type === 'emu' && !it.pkg ? 'Ouvrir le Play Store' : '';
      line = it?.type === 'emu' ? `${EMU[it.emulator]} · ${it.pkg ? 'installé' : 'à installer'}` : '';
    }
    setColours(k);
    kicker.textContent = top;
    title.textContent = name;
    meta.textContent = line;
    note.innerHTML = words;
    action.innerHTML = act;
    // a title on two lines or more takes a smaller size, so the button stays clear of the rows
    title.classList.remove('long');
    if (title.offsetHeight > parseFloat(getComputedStyle(title).lineHeight) * 1.5) title.classList.add('long');
    // lay the lines out under however many lines the title and the note take
    hero.style.setProperty('--title-h', `${title.offsetHeight}px`);
    hero.style.setProperty('--note-h', `${note.offsetHeight}px`);
  }
  const size = (b) => !(b > 0) ? '' : b >= 1e9 ? `${(b / 1e9).toFixed(1).replace('.', ',')} Go` : b >= 1e6 ? `${Math.round(b / 1e6)} Mo` : `${Math.max(1, Math.round(b / 1e3))} Ko`;

  // ---- Actions ----
  function activate(it) {
    if (!it) return;
    if (it.type === 'access') return C.askAccess();
    if (it.type === 'emu') return it.pkg ? toast(`${EMU[it.emulator]} est déjà installé`) : C.store(it.store);
    const e = emus[it.system] || {};
    if (!e.pkg) return C.store(e.store);
    ask('play', it.system, it.path).then(() => { remember(it.path); useCore(emus[it.system]?.core); }).catch((err) => {
      const m = String(err.message || err);
      if (m.startsWith('missing:')) {
        toast(`${EMU[m.slice(8)]} n’est pas installé : il est dans la rangée Émulateurs`);
        ri = rows.findIndex((r) => r.key === 'emu');
        ci.emu = Math.max(0, rows[ri].items.findIndex((x) => x.emulator === m.slice(8)));
        show();
      } else toast(m);
    });
  }
  function toast(msg) {
    const t = $('#toast');
    t.textContent = msg;
    t.classList.add('shown');
    clearTimeout(toast.t);
    toast.t = setTimeout(() => t.classList.remove('shown'), 3200);
  }

  function moveRow(step) {
    const n = Math.min(rows.length - 1, Math.max(0, ri + step));
    if (n !== ri) { ri = n; show(); }
  }
  function moveCard(step) {
    const r = rows[ri];
    const n = Math.min(r.items.length - 1, Math.max(0, (ci[r.key] || 0) + step));
    if (n !== (ci[r.key] || 0)) { ci[r.key] = n; show(); }
  }

  addEventListener('keydown', (e) => {
    const k = e.key;
    if (!['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Enter', ' ', 'Escape'].includes(k)) return;
    e.preventDefault();
    if (k === 'ArrowLeft') moveCard(-1);
    else if (k === 'ArrowRight') moveCard(1);
    else if (k === 'ArrowUp') moveRow(-1);
    else if (k === 'ArrowDown') moveRow(1);
    else if (k === 'Escape') window.consoleBack();
    else if (!e.repeat) activate(current());
  });

  // ---- Called by ConsoleActivity ----
  window.consoleBack = () => { // back to the first game of the first row; from there, Back leaves the Console
    const first = rows[0]?.key;
    if (ri === 0 && !(ci[first] > 0)) return false;
    ri = 0;
    ci[first] = 0;
    show();
    return true;
  };
  window.consoleShoulder = (d) => moveRow(d);
  window.consoleShown = () => { tick(); load(); }; // back from a game, or files copied meanwhile

  // ---- Clock ----
  const clock = $('#clock');
  const fmt = new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' });
  function tick() {
    const now = new Date();
    clock.textContent = fmt.format(now);
    clock.dateTime = now.toISOString();
  }
  tick();
  setInterval(tick, 10000);

  // The screen first, then the library (a folder scan) right after the first frame.
  requestAnimationFrame(() => setTimeout(load));
}
