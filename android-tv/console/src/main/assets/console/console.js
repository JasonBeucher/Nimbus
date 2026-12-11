'use strict';
// Console. ConsoleActivity provides window.Console (the games in Console/, the emulators installed, starting a game);
// this page draws, for each console, a screen in the manner of that console's own menu (the Wii its channels; the
// consoles that had none, the way their Mini re-editions show their games), under a carousel of consoles.
// Keys: the cross or stick moves, OK (A) opens or plays, Back (B) steps back to the carousel and then out of the
// Console, L1/R1 change console from anywhere. A game left running in its emulator gets the first tab, En cours
// (Reprendre, Fermer le jeu); Y closes it from anywhere, and so does OK held on it.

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
  // Consoles: their name, a short badge, the two colours a face without a cover is made of, the icon of their tab
  // in the carousel; spread is how far a made face's hue may turn from the console's (the Wii's channels: anywhere).
  const SYSTEMS = {
    nes: { name: 'NES', short: 'NES', k: ['215, 38, 61', '92, 15, 27'], icon: 'cart' },
    snes: { name: 'Super Nintendo', short: 'SNES', k: ['108, 92, 231', '45, 31, 110'], icon: 'cart' },
    n64: { name: 'Nintendo 64', short: 'N64', k: ['31, 157, 85', '12, 61, 34'], icon: 'cart' },
    gb: { name: 'Game Boy', short: 'GB', k: ['139, 172, 15', '48, 98, 48'], icon: 'hand' },
    gbc: { name: 'Game Boy Color', short: 'GBC', k: ['142, 68, 236', '59, 20, 112'], icon: 'hand' },
    gba: { name: 'Game Boy Advance', short: 'GBA', k: ['74, 74, 224', '27, 27, 107'], icon: 'hand' },
    nds: { name: 'Nintendo DS', short: 'DS', k: ['134, 144, 164', '50, 56, 68'], icon: 'hand' },
    md: { name: 'Mega Drive', short: 'MD', k: ['43, 107, 224', '13, 31, 79'], icon: 'cart' },
    sms: { name: 'Master System', short: 'SMS', k: ['224, 53, 43', '79, 15, 11'], icon: 'cart' },
    gg: { name: 'Game Gear', short: 'GG', k: ['82, 88, 104', '24, 27, 34'], icon: 'hand' },
    psx: { name: 'PlayStation', short: 'PS1', k: ['91, 110, 225', '30, 37, 87'], icon: 'disc' },
    psp: { name: 'PSP', short: 'PSP', k: ['72, 80, 96', '16, 19, 25'], icon: 'hand' },
    gc: { name: 'GameCube', short: 'GC', k: ['112, 86, 199', '42, 29, 92'], icon: 'disc' },
    wii: { name: 'Wii', short: 'Wii', k: ['59, 188, 240', '18, 74, 110'], icon: 'disc', spread: 180,
      note: 'La manette fait aussi la Wiimote : un pavé tactile vise l’écran, RT est le bouton B.' },
    pce: { name: 'PC Engine', short: 'PCE', k: ['239, 108, 53', '92, 35, 11'], icon: 'cart' },
    a2600: { name: 'Atari 2600', short: '2600', k: ['196, 87, 44', '61, 26, 12'], icon: 'cart' },
    // consoles without a screen of their own yet: the Mini's row of boxes
    dc: { name: 'Dreamcast', short: 'DC', k: ['255, 122, 26', '92, 38, 4'], icon: 'disc' },
    saturn: { name: 'Saturn', short: 'SAT', k: ['41, 98, 197', '12, 28, 70'], icon: 'disc',
      note: 'Beetle Saturn demande aussi le BIOS de ta Saturn, dans le dossier system de RetroArch.' },
    ps2: { name: 'PlayStation 2', short: 'PS2', k: ['36, 54, 140', '8, 12, 40'], icon: 'disc',
      note: 'Au premier lancement, ARMSX2 demande le BIOS de ta PlayStation 2.' },
    '3ds': { name: 'Nintendo 3DS', short: '3DS', k: ['0, 173, 181', '0, 58, 66'], icon: 'hand',
      note: 'Azahar lit les jeux décryptés (.3ds, .cci, .cxi) et les homebrews (.3dsx).' },
    arcade: { name: 'Arcade', short: 'ARC', k: ['233, 30, 140', '82, 8, 52'], icon: 'cart',
      note: 'Les jeux d’arcade sont des archives .zip au nom court (sf2.zip), dans la version que FinalBurn Neo attend.' },
  };
  const EMU = { retroarch: 'RetroArch', ppsspp: 'PPSSPP', drastic: 'DraStic', dolphin: 'Dolphin', armsx2: 'ARMSX2', azahar: 'Azahar' };
  const CORES = {
    fceumm: 'FCEUmm', snes9x: 'Snes9x', gambatte: 'Gambatte', mgba: 'mGBA', genesis_plus_gx: 'Genesis Plus GX',
    mupen64plus_next_gles3: 'Mupen64Plus-Next', pcsx_rearmed: 'PCSX ReARMed', geargrafx: 'Geargrafx', stella: 'Stella',
    flycast: 'Flycast', mednafen_saturn: 'Beetle Saturn', fbneo: 'FinalBurn Neo',
  };
  const svg = (d, box = '0 0 24 24') => `<svg viewBox="${box}" aria-hidden="true">${d}</svg>`;
  const ICONS = {
    cart: svg('<path fill-rule="evenodd" d="M6 2h12a1 1 0 0 1 1 1v17a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V3a1 1 0 0 1 1-1Zm2 3v7h8V5Zm0 11v3h2v-3Zm3 0v3h2v-3Zm3 0v3h2v-3Z"/>'),
    hand: svg('<path fill-rule="evenodd" d="M7 1h10a2 2 0 0 1 2 2v18a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V3a2 2 0 0 1 2-2Zm1 3v8h8V4Zm1 11v1.7H7.3v1.6H9V20h1.6v-1.7h1.7v-1.6h-1.7V15Zm6.5 1a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 0 0 0-2.6Z"/>'),
    disc: svg('<path fill-rule="evenodd" d="M12 2a10 10 0 1 1 0 20 10 10 0 0 1 0-20Zm0 7.2a2.8 2.8 0 1 0 0 5.6 2.8 2.8 0 0 0 0-5.6ZM12 5a7 7 0 0 0-7 7h2a5 5 0 0 1 5-5Z"/>'),
    sliders: svg('<path d="M3 5h10v2H3zm14 0h4v2h-4zM3 11h4v2H3zm8 0h10v2H11zM3 17h12v2H3zm16 0h2v2h-2z"/><circle cx="15" cy="6" r="2.4"/><circle cx="9" cy="12" r="2.4"/><circle cx="17" cy="18" r="2.4"/>'),
    folder: svg('<path d="M3 5.5A1.5 1.5 0 0 1 4.5 4H10l2 2h7.5A1.5 1.5 0 0 1 21 7.5v11a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18.5Z"/>'),
    lock: svg('<path fill-rule="evenodd" d="M7 10V7a5 5 0 0 1 10 0v3h.5A1.5 1.5 0 0 1 19 11.5v8a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 19.5v-8A1.5 1.5 0 0 1 6.5 10Zm2 0h6V7a3 3 0 0 0-6 0Z"/>'),
    play: svg('<path d="M8 4.5v15a1 1 0 0 0 1.6.8l9.4-7.5a1 1 0 0 0 0-1.6L9.6 3.7A1 1 0 0 0 8 4.5Z"/>'),
  };
  const PAD = '<svg class="pad" viewBox="0 0 200 120" aria-hidden="true"><path fill-rule="evenodd" d="M50 18H150C180 18 197 44 199 78C201 106 182 118 165 109C153 103 145 91 131 89H69C55 91 47 103 35 109C18 118-1 106 1 78C3 44 20 18 50 18ZM45 42v12H33v13h12v12h13V67h12V54H58V42ZM139 42a8 8 0 1 0 0 16 8 8 0 0 0 0-16ZM157 58a8 8 0 1 0 0 16 8 8 0 0 0 0-16Z"/></svg>';

  function $(s, el = document) { return el.querySelector(s); }
  const body = document.body;
  const screenEl = $('#screen');
  const track = $('#consoles .track');
  const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);
  const clamp = (v, lo, hi) => Math.min(hi, Math.max(lo, v));
  const stored = (key, fallback) => { try { return JSON.parse(localStorage.getItem(key)) ?? fallback; } catch { return fallback; } };
  const store = (key, value) => { try { localStorage.setItem(key, JSON.stringify(value)); } catch { /* full or off: only a convenience */ } };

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
  let tabs = []; // the carousel: [{key, name, icon, games?}]
  let ti = -1; // the tab shown
  let view = null; // its screen: {focusable, key(k) -> 'up' to go to the carousel, back() -> handled, relayout()}
  let zone = 'screen'; // where the focus is: the carousel ('nav') or the screen
  let playing = null; // the game its emulator still holds (left with Home or the Steam button): {path, pkg}
  const focusOf = stored('console.focus', {}); // per tab, the item last focused
  const recent = () => stored('console.recent', []);
  function remember(path) { store('console.recent', [path, ...recent().filter((p) => p !== path)].slice(0, 12)); }
  // RetroArch cores already used from here: their download hint is no longer worth the room
  const usedCores = () => stored('console.cores', []);
  function useCore(core) { if (core && !usedCores().includes(core)) store('console.cores', [...usedCores(), core]); }
  function focus(tab, id) { focusOf[tab.key] = id; store('console.focus', focusOf); }

  function load() {
    try { lib = JSON.parse(C.library()); } catch { lib = { access: false, games: [], root: '' }; }
    try { emus = JSON.parse(C.emulators()); } catch { emus = {}; }
    body.dataset.state = !lib.access ? 'locked' : lib.games.length ? 'games' : 'empty';
    buildTabs();
    // whether a game still runs takes a moment to know (the emulators' tasks): the screen first, then that
    ask('running').then((text) => {
      const now = JSON.parse(text);
      if (JSON.stringify(now) === JSON.stringify(playing)) return;
      playing = now;
      buildTabs(playing ? 'live' : undefined); // a game newly left running: its tab, to resume or close it
    }).catch(() => {});
  }
  const isPlaying = (g) => !!(playing && g && g.path === playing.path);
  const playingGame = () => playing && lib.games.find((g) => g.path === playing.path);

  // The carousel: the game still running, the consoles that have games, then the emulators; before that, what is
  // missing.
  function buildTabs(want) {
    // the tab asked for, or the one shown, still there; else, with games to play, the one last visited or of the last
    // game played; else the first, what is missing
    const toLive = want === 'live';
    const was = [want || tabs[ti]?.key];
    if (lib.games.length) was.push(stored('console.tab', null), lib.games.find((g) => g.path === recent()[0])?.system);
    tabs = [];
    const live = playingGame();
    if (live) tabs.push({ key: 'live', name: 'En cours', icon: 'play', game: live });
    if (!lib.access) tabs.push({ key: 'access', name: 'Accès aux jeux', icon: 'lock' });
    else if (!lib.games.length) tabs.push({ key: 'empty', name: 'Ajouter des jeux', icon: 'folder' });
    for (const [sys, s] of Object.entries(SYSTEMS)) {
      const games = lib.games.filter((g) => g.system === sys);
      if (games.length) tabs.push({ key: sys, name: s.name, icon: s.icon, games: games.map((g) => ({ ...g })) });
    }
    tabs.push({ key: 'emu', name: 'Émulateurs', icon: 'sliders' });
    track.innerHTML = tabs.map((t) => `<span class="tab">${ICONS[t.icon]}<b>${esc(t.name)}</b></span>`).join('');
    const key = was.find((k) => k && tabs.some((t) => t.key === k));
    ti = -1;
    if (toLive) { setZone('screen'); focusOf.live = 'resume'; }
    openTab(Math.max(0, tabs.findIndex((t) => t.key === key)), true);
  }

  function openTab(n, instant) {
    n = clamp(n, 0, tabs.length - 1);
    if (n === ti) return;
    ti = n;
    const tab = tabs[n];
    if (tab.key !== 'live') store('console.tab', tab.key); // that one comes back on its own, while the game runs
    delete body.dataset.over;
    const skin = SKINS[tab.key] ? tab.key : tab.games ? 'mini' : 'panel';
    body.dataset.skin = skin;
    view = SKINS[skin](screenEl, tab);
    setZone(view.focusable ? zone : 'nav');
    markNav(instant);
    tick();
  }

  function markNav(instant) {
    const tabsEl = [...track.children];
    tabsEl.forEach((t, n) => t.classList.toggle('on', n === ti));
    const on = tabsEl[ti];
    if (!on) return;
    if (instant) track.style.transition = 'none';
    track.style.transform = `translateX(${-(on.offsetLeft + on.offsetWidth / 2)}px)`;
    if (instant) { void track.offsetWidth; track.style.transition = ''; }
    $('#consoles .l').classList.toggle('off', ti === 0);
    $('#consoles .r').classList.toggle('off', ti === tabs.length - 1);
  }
  function setZone(z) { zone = z; body.dataset.zone = z; }

  // The emulators the consoles need, each once, with the consoles it plays.
  function emulatorItems() {
    const seen = new Map();
    for (const [sys, e] of Object.entries(emus)) {
      if (!seen.has(e.emulator)) seen.set(e.emulator, { emulator: e.emulator, pkg: e.pkg, store: e.store, systems: [] });
      seen.get(e.emulator).systems.push(SYSTEMS[sys]?.name || sys);
    }
    return [...seen.values()];
  }

  // ---- A face for every game ----
  // A game without a cover gets one made from its title, always the same: a symmetric pixel sprite, like a
  // character of the era, on a tint of its console's colours turned a little towards its own.
  function hash(s) {
    let h = 2166136261;
    for (const ch of s) { h ^= ch.codePointAt(0); h = Math.imul(h, 16777619); }
    return h >>> 0;
  }
  function random(seed) { // mulberry32: a small generator that gives the same numbers for the same title
    return () => {
      seed = (seed + 0x6D2B79F5) | 0;
      let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
      t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
      return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
  }
  function hslOf(rgb) {
    const [r, g, b] = rgb.split(',').map((n) => Number(n) / 255);
    const max = Math.max(r, g, b), min = Math.min(r, g, b), l = (max + min) / 2;
    let h = 0, s = 0;
    if (max !== min) {
      const d = max - min;
      s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
      h = 60 * (max === r ? (g - b) / d + (g < b ? 6 : 0) : max === g ? (b - r) / d + 2 : (r - g) / d + 4);
    }
    return [h, s * 100, l * 100];
  }
  const hsl = (h, s, l) => `hsl(${Math.round(((h % 360) + 360) % 360)}, ${Math.round(s)}%, ${Math.round(l)}%)`;

  // 9 by 9 cells, the left half drawn at random and mirrored: 1 light, 2 accent, 3 shade.
  function sprite(rand, colours) {
    const N = 9, MID = 4;
    let grid = [];
    for (let tries = 0, filled = 0; tries < 12; tries++, filled = 0) {
      grid = [];
      for (let y = 0; y < N; y++) {
        const row = [];
        for (let x = 0; x <= MID; x++) {
          const p = 0.56 - (x === 0 ? 0.24 : 0) - (y === 0 || y === N - 1 ? 0.2 : 0) + (x === MID ? 0.14 : 0);
          const v = rand() < p ? (rand() < 0.13 ? 2 : rand() < 0.22 ? 3 : 1) : 0;
          if (v) filled++;
          row.push(v);
        }
        grid.push(row);
      }
      if (filled >= 13 && filled <= 32) break; // neither a speck nor a block
    }
    const d = ['', '', '', ''];
    grid.forEach((row, y) => row.forEach((v, x) => {
      if (!v) return;
      d[v] += `M${x} ${y}h1v1h-1z`;
      if (x !== MID) d[v] += `M${N - 1 - x} ${y}h1v1h-1z`;
    }));
    const paths = [3, 1, 2].filter((v) => d[v]).map((v) => `<path fill="${colours[v]}" d="${d[v]}"/>`).join('');
    return `<svg viewBox="-1 -1 11 11" shape-rendering="crispEdges" aria-hidden="true">${paths}</svg>`;
  }

  const arts = new Map();
  function artOf(it) {
    const key = `${it.system}/${it.path || it.name}`;
    if (arts.has(key)) return arts.get(key);
    const sys = SYSTEMS[it.system] || { k: ['146, 170, 255', '30, 37, 87'] };
    const rand = random(hash(`${it.system}|${it.name}`));
    const [h1, s1, l1] = hslOf(sys.k[0]), [h2, s2, l2] = hslOf(sys.k[1]);
    const spread = sys.spread || 28;
    const turn = rand() * spread * 2 - spread, lift = rand() * 12 - 6;
    const h = h1 + turn;
    const a = {
      c1: hsl(h, s1, clamp(l1 + lift, 24, 60)),
      c2: hsl(h2 + turn, s2, clamp(l2 + lift / 2, 7, 30)),
      angle: Math.round(140 + rand() * 50),
    };
    a.svg = sprite(rand, [null, hsl(h, Math.min(s1, 60) * 0.5 + 20, 92), hsl(h + 150, 85, 64), hsl(h, s1, clamp(l1 - 20, 10, 40))]);
    arts.set(key, a);
    return a;
  }

  // A portrait box (the Mini screens): its cover, or a face made from its title.
  function box(g, n) {
    if (g.cover) return `<span class="face"><img alt="" data-i="${n}" src="${esc(g.cover)}"></span>`;
    const a = artOf(g), sys = SYSTEMS[g.system] || { short: g.system };
    return `<span class="face made" style="--g1:${a.c1};--g2:${a.c2};--ga:${a.angle}deg"><span class="badge">${esc(sys.short)}</span>`
      + `<span class="sprite">${a.svg}</span><p class="name">${esc(g.name)}</p></span>`;
  }
  // A landscape banner (the Wii's channels): the cover beside its own blur, or the sprite beside the title.
  function banner(g, n) {
    if (g.cover) {
      return `<span class="banner cover"><img class="haze" alt="" data-i="${n}" src="${esc(g.cover)}">`
        + `<img class="box" alt="" data-i="${n}" src="${esc(g.cover)}"><b class="t">${esc(g.name)}</b></span>`;
    }
    const a = artOf(g);
    return `<span class="banner made" style="--g1:${a.c1};--g2:${a.c2};--ga:${a.angle}deg"><span class="sprite">${a.svg}</span><b class="t">${esc(g.name)}</b></span>`;
  }
  // A square tile (the DS's icons, a disc's label, a card's picture): the cover, or the sprite on its tint.
  function tile(g, n) {
    if (g.cover) return `<span class="tile"><img alt="" data-i="${n}" src="${esc(g.cover)}"></span>`;
    const a = artOf(g);
    return `<span class="tile made" style="--g1:${a.c1};--g2:${a.c2};--ga:${a.angle}deg">${a.svg}</span>`;
  }
  // The same sprite in other colours (a screen's own palette): its shape comes after the three numbers of its tint.
  function spriteIn(g, colours) {
    const rand = random(hash(`${g.system}|${g.name}`));
    rand(); rand(); rand();
    return sprite(rand, [null, ...colours]);
  }
  // A cover that fails to load: the game gets a made face instead, and the screen is drawn again.
  function onBrokenCovers(root, games, redraw) {
    root.querySelectorAll('img[data-i]:not([data-w])').forEach((img) => {
      img.dataset.w = '1';
      img.addEventListener('error', () => {
        const g = games[+img.dataset.i];
        if (!g?.cover) return;
        g.cover = null;
        redraw();
      }, { once: true });
    });
  }

  // ---- Pixel letters, for the screens of the 8-bit era: 5 by 7, capitals (accents dropped) ----
  const FONT = Object.fromEntries(Object.entries({
    A: '.###. #...# #...# ##### #...# #...# #...#', B: '####. #...# #...# ####. #...# #...# ####.',
    C: '.###. #...# #.... #.... #.... #...# .###.', D: '####. #...# #...# #...# #...# #...# ####.',
    E: '##### #.... #.... ####. #.... #.... #####', F: '##### #.... #.... ####. #.... #.... #....',
    G: '.###. #...# #.... #.### #...# #...# .####', H: '#...# #...# #...# ##### #...# #...# #...#',
    I: '.###. ..#.. ..#.. ..#.. ..#.. ..#.. .###.', J: '..### ...#. ...#. ...#. ...#. #..#. .##..',
    K: '#...# #..#. #.#.. ##... #.#.. #..#. #...#', L: '#.... #.... #.... #.... #.... #.... #####',
    M: '#...# ##.## #.#.# #.#.# #...# #...# #...#', N: '#...# #...# ##..# #.#.# #..## #...# #...#',
    O: '.###. #...# #...# #...# #...# #...# .###.', P: '####. #...# #...# ####. #.... #.... #....',
    Q: '.###. #...# #...# #...# #.#.# #..#. .##.#', R: '####. #...# #...# ####. #.#.. #..#. #...#',
    S: '.#### #.... #.... .###. ....# ....# ####.', T: '##### ..#.. ..#.. ..#.. ..#.. ..#.. ..#..',
    U: '#...# #...# #...# #...# #...# #...# .###.', V: '#...# #...# #...# #...# #...# .#.#. ..#..',
    W: '#...# #...# #...# #.#.# #.#.# #.#.# .#.#.', X: '#...# #...# .#.#. ..#.. .#.#. #...# #...#',
    Y: '#...# #...# .#.#. ..#.. ..#.. ..#.. ..#..', Z: '##### ....# ...#. ..#.. .#... #.... #####',
    0: '.###. #...# #..## #.#.# ##..# #...# .###.', 1: '..#.. .##.. ..#.. ..#.. ..#.. ..#.. .###.',
    2: '.###. #...# ....# ...#. ..#.. .#... #####', 3: '####. ....# ....# .###. ....# ....# ####.',
    4: '...#. ..##. .#.#. #..#. ##### ...#. ...#.', 5: '##### #.... ####. ....# ....# #...# .###.',
    6: '..##. .#... #.... ####. #...# #...# .###.', 7: '##### ....# ...#. ..#.. .#... .#... .#...',
    8: '.###. #...# #...# .###. #...# #...# .###.', 9: '.###. #...# #...# .#### ....# ...#. .##..',
    ' ': '..... ..... ..... ..... ..... ..... .....', '.': '..... ..... ..... ..... ..... .##.. .##..',
    ',': '..... ..... ..... ..... .##.. ..#.. .#...', ':': '..... .##.. .##.. ..... .##.. .##.. .....',
    '-': '..... ..... ..... .###. ..... ..... .....', '!': '..#.. ..#.. ..#.. ..#.. ..#.. ..... ..#..',
    '?': '.###. #...# ....# ...#. ..#.. ..... ..#..', "'": '..#.. ..#.. .#... ..... ..... ..... .....',
    '"': '.#.#. .#.#. ..... ..... ..... ..... .....', '&': '.##.. #..#. #.#.. .#... #.#.# #..#. .##.#',
    '/': '....# ...#. ...#. ..#.. .#... .#... #....', '(': '...#. ..#.. .#... .#... .#... ..#.. ...#.',
    ')': '.#... ..#.. ...#. ...#. ...#. ..#.. .#...', '+': '..... ..#.. ..#.. ##### ..#.. ..#.. .....',
  }).map(([c, rows]) => [c, rows.split(' ')]));
  const flat = (s) => String(s).replace(/µ/g, 'u').normalize('NFD').replace(/[̀-ͯ]/g, '')
    .replace(/[’‘]/g, "'").replace(/[«»“”]/g, '"').replace(/[·–—]/g, '-').toUpperCase();
  function pixelText(s, cls = 'px') {
    let d = '', x = 0;
    for (const ch of flat(s)) {
      (FONT[ch] || FONT['?']).forEach((row, y) => { for (let c = 0; c < 5; c++) if (row[c] === '#') d += `M${x + c} ${y}h1v1h-1z`; });
      x += ch === ' ' ? 4 : 6;
    }
    return `<svg class="${cls}" viewBox="0 0 ${Math.max(1, x - 1)} 7" shape-rendering="crispEdges" role="img" aria-label="${esc(s)}"><path fill="currentColor" d="${d}"/></svg>`;
  }
  // A title on a few short lines, cut at the words (a word longer than a line, at the line).
  function pixelLines(s, max, count = 2) {
    const lines = [];
    let cur = '';
    for (let w of flat(s).split(/\s+/).filter(Boolean)) {
      while (w.length > max) { if (cur) lines.push(cur); cur = ''; lines.push(w.slice(0, max)); w = w.slice(max); }
      if (!w) continue;
      if (!cur) cur = w; else if (cur.length + 1 + w.length <= max) cur += ` ${w}`; else { lines.push(cur); cur = w; }
    }
    if (cur) lines.push(cur);
    if (lines.length > count) { lines.length = count; lines[count - 1] = `${lines[count - 1].slice(0, max - 1)}.`; }
    return lines;
  }
  // A little picture drawn in characters, one colour per letter ('.' is empty).
  function bits(rows, pal, cls = '') {
    let paths = '';
    for (const [ch, colour] of Object.entries(pal)) {
      let d = '';
      rows.forEach((row, y) => [...row].forEach((c, x) => { if (c === ch) d += `M${x} ${y}h1v1h-1z`; }));
      if (d) paths += `<path fill="${colour}" d="${d}"/>`;
    }
    return `<svg class="${cls}" viewBox="0 0 ${rows[0].length} ${rows.length}" shape-rendering="crispEdges" aria-hidden="true">${paths}</svg>`;
  }

  // What a game needs before it plays, in words.
  function gameInfo(g) {
    const e = emus[g.system] || {};
    const emu = EMU[e.emulator] || e.emulator || '';
    const line = [emu, e.core && `cœur ${CORES[e.core] || e.core}`, size(g.size)].filter(Boolean).join(' · ');
    if (!e.pkg) return { line, ready: false, act: `Installer ${emu}`, words: `${emu} n’est pas encore installé : OK ouvre sa fiche dans le Play Store.` };
    if (isPlaying(g)) {
      return { line, ready: true, playing: true, act: 'Reprendre',
        words: 'Le jeu t’attend où tu l’as laissé. Pour le fermer, appuie sur Y ou maintiens A (OK sur une télécommande).' };
    }
    const words = [e.emulator === 'retroarch' && !usedCores().includes(e.core)
      && `Si RetroArch annonce qu’il manque le cœur ${CORES[e.core] || e.core}, télécharge-le dans RetroArch : Mise à jour en ligne → Télécharger des cœurs.`,
    SYSTEMS[g.system]?.note].filter(Boolean).join(' ');
    return { line, ready: true, act: 'Jouer', words };
  }
  const size = (b) => !(b > 0) ? '' : b >= 1e9 ? `${(b / 1e9).toFixed(1).replace('.', ',')} Go` : b >= 1e6 ? `${Math.round(b / 1e6)} Mo` : `${Math.max(1, Math.round(b / 1e3))} Ko`;

  function play(g) {
    const e = emus[g.system] || {};
    if (!e.pkg) return C.store(e.store);
    ask('play', g.system, g.path).then(() => { remember(g.path); useCore(e.core); }).catch((err) => {
      const m = String(err.message || err);
      if (m.startsWith('missing:')) {
        toast(`${EMU[m.slice(8)] || m.slice(8)} n’est pas installé : va dans Émulateurs`);
        openTab(tabs.findIndex((t) => t.key === 'emu'));
      } else toast(m);
    });
  }

  // ---- One screen per console ----
  const SKINS = {};

  // The Wii: its channel menu. Twelve channels a page (4 by 3), a balloon naming the one pointed at, empty slots
  // marked Wii, arrows to the other pages, the curved bar with the clock and the date; OK opens the channel full
  // screen, with Menu Wii and Démarrer.
  const TRI = svg('<path d="M8 4.5v15a1 1 0 0 0 1.6.8l9.4-7.5a1 1 0 0 0 0-1.6L9.6 3.7A1 1 0 0 0 8 4.5Z"/>');
  const MAIL = svg('<path fill-rule="evenodd" d="M3 6.5A1.5 1.5 0 0 1 4.5 5h15A1.5 1.5 0 0 1 21 6.5v11a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 17.5ZM5 7v1.3l7 4.6 7-4.6V7l-7 4.6Z"/>');
  const EDGE = 'M0 20H210C300 20 330 95 420 95H1180C1270 95 1300 20 1390 20H1600';
  const BAR = '<svg class="shape" viewBox="0 0 1600 300" preserveAspectRatio="none" aria-hidden="true">'
    + '<defs><linearGradient id="wii-bar" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#f8fafb"/><stop offset="1" stop-color="#d8dee4"/></linearGradient></defs>'
    + `<path fill="url(#wii-bar)" d="${EDGE}V300H0Z"/>`
    + `<path fill="none" stroke="#fff" stroke-width="2" vector-effect="non-scaling-stroke" transform="translate(0 7)" d="${EDGE}"/>`
    + `<path fill="none" stroke="#45b8ea" stroke-width="3" vector-effect="non-scaling-stroke" d="${EDGE}"/></svg>`;

  SKINS.wii = (el, tab) => {
    const games = tab.games, PER = 12, COLS = 4;
    const pages = Math.max(1, Math.ceil(games.length / PER));
    let i = Math.max(0, games.findIndex((g) => g.path === focusOf[tab.key]));
    let open = null; // the channel opened full screen: {btn: 0 Menu Wii, 1 Démarrer}

    function channel(n) {
      const g = games[n];
      if (!g) return '<div class="ch empty"><span>Wii</span></div>';
      return `<div class="ch" data-i="${n}">${banner(g, n)}</div>`;
    }
    function draw() {
      open = null;
      delete body.dataset.over;
      el.innerHTML = '<div class="wii"><div class="grid"><div class="viewport"><div class="pages">'
        + Array.from({ length: pages }, (_, p) => `<div class="page">${Array.from({ length: PER }, (_, s) => channel(p * PER + s)).join('')}</div>`).join('')
        + '</div></div><p class="balloon"></p></div>'
        + `<span class="arrow l">${TRI}</span><span class="arrow r">${TRI}</span>`
        + `<div class="bar">${BAR}<time class="time" data-clock></time><span class="date" data-date></span>`
        + `<span class="round"><b>Wii</b></span><span class="round mail">${MAIL}</span></div>`
        + '<div class="channel"></div></div>';
      onBrokenCovers(el, games, () => { draw(); place(true); });
      tick();
    }
    function place(instant) {
      const page = Math.floor(i / PER);
      const pagesEl = $('.pages', el);
      if (instant) pagesEl.style.transition = 'none';
      pagesEl.style.transform = `translateX(${-page * (pagesEl.offsetWidth + innerWidth * 0.04)}px)`;
      if (instant) { void pagesEl.offsetWidth; pagesEl.style.transition = ''; }
      el.querySelectorAll('.ch.on').forEach((c) => c.classList.remove('on'));
      const tile = $(`.ch[data-i="${i}"]`, el);
      tile.classList.add('on');
      const b = $('.balloon', el);
      b.textContent = games[i].name;
      b.style.left = `${tile.offsetLeft + tile.offsetWidth / 2}px`;
      b.style.top = `${tile.offsetTop}px`;
      b.classList.remove('pop');
      void b.offsetWidth; // pops again for each channel
      b.classList.add('pop');
      $('.arrow.l', el).classList.toggle('shown', page > 0);
      $('.arrow.r', el).classList.toggle('shown', page < pages - 1);
      focus(tab, games[i].path);
    }
    function move(dx, dy) {
      const last = games.length - 1;
      const page = Math.floor(i / PER), s = i % PER, r = Math.floor(s / COLS), c = s % COLS;
      let n;
      if (dy) {
        const nr = r + dy;
        if (nr < 0) return 'up';
        if (nr > 2) return undefined;
        const rowStart = page * PER + nr * COLS;
        if (rowStart > last) return undefined; // nothing on that row
        n = Math.min(rowStart + c, last);
      } else {
        let np = page, nc = c + dx;
        if (nc >= COLS) { np++; nc = 0; } else if (nc < 0) { np--; nc = COLS - 1; }
        if (np < 0 || np >= pages) return undefined;
        n = np * PER + r * COLS + nc;
        if (n > last) { if (np === page) return undefined; n = last; } // the next page is shorter: its last channel
      }
      if (n !== i) { i = n; place(); }
      return undefined;
    }

    // The channel, full screen: it grows out of its tile.
    function openChannel() {
      const g = games[i], info = gameInfo(g);
      open = { btn: 1 };
      const ch = $('.channel', el);
      ch.innerHTML = `<div class="stage">${banner(g, i)}<div class="words"><h1>${esc(g.name)}</h1>`
        + `<p class="meta">${esc(info.line)}</p>${info.words ? `<p class="note">${esc(info.words)}</p>` : ''}</div></div>`
        + `<div class="bar">${BAR}<span class="pbtn" data-b="0">Menu Wii</span><span class="pbtn" data-b="1">${info.playing ? 'Reprendre' : info.ready ? 'Démarrer' : 'Installer'}</span></div>`;
      onBrokenCovers(ch, games, () => { draw(); place(true); });
      const r = $(`.ch[data-i="${i}"]`, el).getBoundingClientRect();
      ch.style.transformOrigin = `${r.left + r.width / 2}px ${r.top + r.height / 2}px`;
      ch.classList.add('open');
      body.dataset.over = 'channel';
      buttons();
    }
    function close() {
      open = null;
      $('.channel', el).classList.remove('open');
      delete body.dataset.over;
    }
    function buttons() { el.querySelectorAll('.pbtn').forEach((b) => b.classList.toggle('on', +b.dataset.b === open.btn)); }

    draw();
    place(true);
    return {
      focusable: true,
      key(k) {
        if (open) {
          if (k === 'ArrowLeft' || k === 'ArrowRight') { open.btn = k === 'ArrowLeft' ? 0 : 1; buttons(); }
          else if (k === 'Enter' || k === ' ') { if (open.btn) play(games[i]); else close(); }
          return undefined;
        }
        if (k === 'ArrowLeft') return move(-1, 0);
        if (k === 'ArrowRight') return move(1, 0);
        if (k === 'ArrowUp') return move(0, -1);
        if (k === 'ArrowDown') return move(0, 1);
        if (k === 'Enter' || k === ' ') openChannel();
        return undefined;
      },
      back() { if (!open) return false; close(); return true; },
      relayout() { if (!open) place(true); },
    };
  };

  // A console added later, until it gets its own screen: the way the Mini re-editions show their games, a row of
  // boxes across the middle, the selected one raised, its title above.
  SKINS.mini = (el, tab) => {
    const games = tab.games, sys = SYSTEMS[tab.key];
    let i = Math.max(0, games.findIndex((g) => g.path === focusOf[tab.key]));
    function draw() {
      el.innerHTML = `<div class="mini" style="--k1:${sys.k[0]};--k2:${sys.k[1]}">`
        + `<section class="head"><p class="kicker">${esc(sys.name)}</p><h1 class="title"></h1><p class="meta"></p><p class="note"></p></section>`
        + `<div class="row"><div class="line">${games.map((g, n) => `<div class="box" data-i="${n}">${box(g, n)}</div>`).join('')}</div></div>`
        + '<p class="hint"><kbd class="btn">A</kbd><span class="act"></span></p><time class="clock" data-clock></time></div>';
      onBrokenCovers(el, games, () => { draw(); place(true); });
      tick();
    }
    function place(instant) {
      el.querySelectorAll('.box.on').forEach((b) => b.classList.remove('on'));
      const on = $(`.box[data-i="${i}"]`, el);
      on.classList.add('on');
      const line = $('.line', el);
      if (instant) line.style.transition = 'none';
      line.style.transform = `translateX(${innerWidth / 2 - on.offsetLeft - on.offsetWidth / 2}px)`;
      if (instant) { void line.offsetWidth; line.style.transition = ''; }
      const g = games[i], info = gameInfo(g);
      $('.title', el).textContent = g.name;
      $('.meta', el).textContent = info.line;
      $('.note', el).textContent = info.words;
      $('.act', el).textContent = info.act;
      focus(tab, g.path);
    }
    draw();
    place(true);
    return {
      focusable: true,
      key(k) {
        if (k === 'ArrowUp') return 'up';
        if (k === 'ArrowLeft' && i > 0) { i--; place(); }
        else if (k === 'ArrowRight' && i < games.length - 1) { i++; place(); }
        else if (k === 'Enter' || k === ' ') play(games[i]);
        return undefined;
      },
      relayout() { place(true); },
    };
  };

  // ---- What most screens share: games on one line ----
  // Left/Right move along it (Up/Down when it stands), Up leaves for the carousel, OK plays. o.html draws the
  // screen, o.place(i, instant, g) shows the focus; the elements marked data-f get the focused game's words.
  function lineSkin(el, tab, o) {
    const games = tab.games;
    let i = Math.max(0, games.findIndex((g) => g.path === focusOf[tab.key]));
    function draw() {
      el.innerHTML = o.html(games, tab);
      tick();
    }
    function go(instant) {
      const g = games[i];
      el.querySelectorAll('.it.on').forEach((x) => x.classList.remove('on'));
      el.querySelectorAll(`.it[data-i="${i}"]`).forEach((x) => x.classList.add('on'));
      o.place?.(i, instant, g);
      fill(el, g, i, games.length);
      onBrokenCovers(el, games, () => { draw(); go(true); });
      focus(tab, g.path);
    }
    draw();
    go(true);
    const [prev, next] = o.vertical ? ['ArrowUp', 'ArrowDown'] : ['ArrowLeft', 'ArrowRight'];
    return {
      focusable: true,
      key(k) {
        if (o.move && k !== 'Enter' && k !== ' ') { // a screen of its own shape says where each arrow leads
          const n = o.move(k, i);
          if (n === 'up') return 'up';
          if (n >= 0 && n < games.length && n !== i) { i = n; go(); }
          return undefined;
        }
        if (k === prev && i > 0) { i--; go(); }
        else if (k === next && i < games.length - 1) { i++; go(); }
        else if (k === 'ArrowUp') return 'up';
        else if (k === 'Enter' || k === ' ') play(games[i]);
        return undefined;
      },
      relayout() { go(true); },
    };
  }
  function fill(el, g, i, n) {
    const info = gameInfo(g);
    const put = (f, fn) => el.querySelectorAll(`[data-f="${f}"]`).forEach(fn);
    put('title', (x) => { x.textContent = g.name; });
    put('meta', (x) => { x.textContent = info.line; });
    put('note', (x) => { x.textContent = info.words; });
    put('act', (x) => { x.textContent = info.act; });
    put('act1', (x) => { x.textContent = info.playing ? 'Reprendre' : info.ready ? 'Jouer' : 'Installer'; });
    put('ptitle', (x) => { x.innerHTML = pixelText(g.name); });
    put('plines', (x) => { x.innerHTML = pixelLines(g.name, +x.dataset.max || 14).map((l) => pixelText(l)).join(''); });
    put('pcount', (x) => { x.innerHTML = pixelText(`${i + 1}/${n}`); });
    put('sprite', (x) => { x.innerHTML = artOf(g).svg; });
    put('front', (x) => { x.innerHTML = box(g, i); });
    put('tile', (x) => { x.innerHTML = tile(g, i); });
  }
  // A line slid so that its focused item stands at a point of its band (the middle by default).
  function slideTo(line, item, instant, at = 0.5) {
    if (!line || !item) return;
    if (instant) line.style.transition = 'none';
    line.style.transform = `translateX(${line.parentElement.clientWidth * at - item.offsetLeft - item.offsetWidth / 2}px)`;
    if (instant) { void line.offsetWidth; line.style.transition = ''; }
  }
  const slide = (el, root, at) => (i, instant) => slideTo($(`.${root} .line`, el), $(`.${root} .line .it[data-i="${i}"]`, el), instant, at);
  const hint = '<p class="hint"><kbd class="btn">A</kbd><span data-f="act"></span></p>';
  const words = '<p class="meta" data-f="meta"></p><p class="note" data-f="note"></p>';

  // NES: the Mini's row of boxes under a pixel sky, the title in pixel letters, the game's sprite on the bricks.
  const CLOUD = bits(['.....####.......', '...########.....', '..##########.##.', '.##############.', '################',
    '################', '.##############.', '..bbbb....bbbb..'], { '#': '#fcfcfc', b: '#a4e4fc' }, 'cloud');
  const BUSH = bits(['......####......', '....########....', '..############..', '.##############.', '################'],
    { '#': '#00a800' }, 'bush');
  SKINS.nes = (el, tab) => lineSkin(el, tab, {
    html: (games) => `<div class="nesm">${CLOUD}${CLOUD}${CLOUD}`
      + `<section class="head"><div class="ptitle" data-f="ptitle"></div>${words}</section>`
      + `<div class="row"><div class="line">${games.map((g, n) => `<div class="it box" data-i="${n}">${box(g, n)}</div>`).join('')}</div></div>`
      + `<div class="ground">${BUSH}${BUSH}<span class="hero" data-f="sprite"></span></div>${hint}</div>`,
    place: slide(el, 'nesm'),
  });

  // Super Nintendo: the Mini's boxes on a glossy floor, their reflection below, the four buttons' colours.
  SKINS.snes = (el, tab) => lineSkin(el, tab, {
    html: (games) => '<div class="snesm"><section class="head"><h1 data-f="title"></h1>' + words + '</section>'
      + `<div class="row"><div class="line">${games.map((g, n) => `<div class="it box" data-i="${n}">${box(g, n)}</div>`).join('')}</div></div>`
      + '<div class="ridges"></div><span class="four"><i></i><i></i><i></i><i></i></span>' + hint + '</div>',
    place: slide(el, 'snesm'),
  });

  // PC Engine: HuCards, credit-card games with gold contacts, fanned on white with the orange band.
  SKINS.pce = (el, tab) => lineSkin(el, tab, {
    html: (games) => '<div class="pcem"><span class="band"></span><section class="head"><p class="kicker">PC Engine</p><h1 data-f="title"></h1>' + words + '</section>'
      + `<div class="row"><div class="line">${games.map((g, n) => `<div class="it hu" data-i="${n}"><span class="pic">${tile(g, n)}</span>`
        + `<b>${esc(g.name)}</b><span class="pins"></span></div>`).join('')}</div></div>${hint}</div>`,
    place: slide(el, 'pcem'),
  });

  // The handhelds: the screen in its bezel, the cross on the left, A and B on the right; on the screen, the games'
  // sprites in a strip and the name in pixel letters. The Game Boy in its four greens, the others in colour.
  const HANDS = {
    gb: { label: 'DOT MATRIX WITH STEREO SOUND', palette: ['#306230', '#0f380f', '#8bac0f'] },
    gbc: { dots: true },
    gba: {},
    gg: {},
  };
  function handSkin(el, tab) {
    const kind = tab.key, h = HANDS[kind];
    return lineSkin(el, tab, {
      html: (games) => `<div class="hand hand-${kind}"><div class="bezel">`
        + `<span class="label">${h.label ? esc(h.label) : h.dots ? '<i></i><i></i><i></i><i></i><i></i>' : ''}</span><span class="led"></span>`
        + `<div class="screen"><div class="strip"><div class="line">${games.map((g, n) => `<span class="it pic" data-i="${n}">${h.palette ? spriteIn(g, h.palette) : artOf(g).svg}</span>`).join('')}</div></div>`
        + '<div class="name" data-f="plines" data-max="16"></div><div class="count" data-f="pcount"></div><span class="lcd"></span></div>'
        + `${words}</div><span class="dpad"><i></i></span>`
        + '<span class="ab"><span class="b"><i></i>Retour</span><span class="a"><i></i><b data-f="act1"></b></span></span>'
        + `${kind === 'gb' ? '<span class="grill"><i></i><i></i><i></i><i></i><i></i><i></i></span>' : ''}</div>`,
      place: slide(el, 'strip'),
    });
  }
  SKINS.gb = SKINS.gbc = SKINS.gba = SKINS.gg = handSkin;

  // Mega Drive and Master System: the Mini's spine view, the boxes standing on a shelf (black with the grid, white
  // with the grid), the one chosen pulled out; its front above, with its title.
  function shelfSkin(el, tab) {
    const kind = tab.key, sys = SYSTEMS[kind];
    return lineSkin(el, tab, {
      html: (games) => `<div class="shelf shelf-${kind}"><div class="front" data-f="front"></div>`
        + `<section class="head"><p class="kicker">${esc(sys.name)}</p><h1 data-f="title"></h1>${words}${hint}</section>`
        + `<div class="rack"><div class="line">${games.map((g, n) => `<div class="it spine" data-i="${n}"><span class="grid"></span>`
          + `<b>${esc(g.name)}</b><i>${esc(sys.short)}</i></div>`).join('')}</div></div><span class="plank"></span></div>`,
      place: slide(el, 'rack'),
    });
  }
  SKINS.md = SKINS.sms = shelfSkin;

  // PlayStation: the memory card screen of its start-up menu; each game a block with its little moving icon, two
  // cards of fifteen side by side, the name of the one chosen in the bar above.
  SKINS.psx = (el, tab) => {
    const games = tab.games, PER = 30, pages = Math.max(1, Math.ceil(games.length / PER));
    let i = Math.max(0, games.findIndex((g) => g.path === focusOf[tab.key]));
    let drawn = -1;
    const slot = (n) => { const s = n % PER, k = s % 15; return { p: Math.floor(n / PER), row: Math.floor(k / 3), col: Math.floor(s / 15) * 3 + (k % 3) }; };
    const at = (p, row, col) => p * PER + Math.floor(col / 3) * 15 + row * 3 + (col % 3);
    function draw(p) {
      el.innerHTML = '<div class="psxm"><div class="bar"><span class="ic" data-f="sprite"></span><span><b data-f="title"></b><small data-f="meta"></small></span></div>'
        + `<div class="cards">${[0, 1].map((c) => `<section class="card"><h2>Carte mémoire ${p * 2 + c + 1}</h2><div class="blocks">`
          + Array.from({ length: 15 }, (_, k) => {
            const n = p * PER + c * 15 + k;
            return games[n] ? `<span class="it blk" data-i="${n}">${artOf(games[n]).svg}</span>` : '<span class="blk free"></span>';
          }).join('') + '</div></section>').join('')}</div>`
        + `<p class="note" data-f="note"></p>${hint}${pages > 1 ? `<p class="page">${p + 1} / ${pages}</p>` : ''}</div>`;
      drawn = p;
      tick();
    }
    function go() {
      const p = slot(i).p;
      if (p !== drawn) draw(p);
      el.querySelectorAll('.it.on').forEach((x) => x.classList.remove('on'));
      $(`.it[data-i="${i}"]`, el).classList.add('on');
      fill(el, games[i], i, games.length);
      focus(tab, games[i].path);
    }
    go();
    return {
      focusable: true,
      key(k) {
        const { p, row, col } = slot(i);
        let n;
        if (k === 'ArrowUp') { if (row === 0) return 'up'; n = at(p, row - 1, col); }
        else if (k === 'ArrowDown') n = row < 4 ? at(p, row + 1, col) : undefined;
        else if (k === 'ArrowLeft') n = col > 0 ? at(p, row, col - 1) : p > 0 ? at(p - 1, row, 5) : undefined;
        else if (k === 'ArrowRight') n = col < 5 ? at(p, row, col + 1) : p < pages - 1 ? at(p + 1, row, 0) : undefined;
        else if (k === 'Enter' || k === ' ') play(games[i]);
        if (n !== undefined && n < games.length) { i = n; go(); }
        return undefined;
      },
      relayout() {},
    };
  };

  // PSP: the cross menu. The waves of the month's colour, the Jeu column; the games stand under it, the one chosen
  // large, those before it gone up above the column.
  const WAVES = ['#8c919a', '#c4a32e', '#6ea33a', '#cf7ea0', '#3c9a4c', '#8556b4', '#2b9fad', '#2f6fd1', '#7a4fc4', '#cc8420', '#8a5a35', '#b8323d'];
  const WAVE = '<svg class="waves" viewBox="0 0 2400 400" preserveAspectRatio="none" aria-hidden="true">'
    + '<path class="w1" d="M0 210Q300 120 600 210T1200 210T1800 210T2400 210V400H0Z"/>'
    + '<path class="w2" d="M0 240Q300 300 600 240T1200 240T1800 240T2400 240V400H0Z"/>'
    + '<path class="w3" d="M0 225Q300 160 600 225T1200 225T1800 225T2400 225"/></svg>';
  const PADICON = svg('<path d="M7.5 6h9a5.5 5.5 0 0 1 5.4 6.5l-.9 4.7a2.7 2.7 0 0 1-4.6 1.4L14.2 16H9.8l-2.2 2.6A2.7 2.7 0 0 1 3 17.2l-.9-4.7A5.5 5.5 0 0 1 7.5 6ZM7 9v1.5H5.5v1.5H7v1.5h1.5V12H10v-1.5H8.5V9Zm9 0a1 1 0 1 0 0 2 1 1 0 0 0 0-2Zm2 2a1 1 0 1 0 0 2 1 1 0 0 0 0-2Z" fill-rule="evenodd"/>');
  SKINS.psp = (el, tab) => lineSkin(el, tab, {
    vertical: true,
    html: (games) => `<div class="xmb" style="--wave:${WAVES[new Date().getMonth()]}">${WAVE}`
      + '<p class="stamp"><span data-date></span><time data-clock></time></p>'
      + `<div class="cat">${PADICON}<b>Jeu</b></div>`
      + `<div class="items">${games.map((g, n) => `<div class="it item" data-i="${n}"><span class="icon">${banner(g, n)}</span>`
        + `<span class="txt"><b>${esc(g.name)}</b><small>${esc(gameInfo(g).line)}</small></span></div>`).join('')}</div>`
      + `<div class="info"><p class="note" data-f="note"></p>${hint}</div></div>`,
    place: (i) => el.querySelectorAll('.xmb .item').forEach((x) => {
      const d = +x.dataset.i - i;
      x.style.transform = `translateY(${d < 0 ? 15 + (d + 1) * 9 : d === 0 ? 38 : 53 + (d - 1) * 9.5}vh)`;
      x.classList.toggle('gone', d < -1 || d > 4);
    }),
  });

  // Nintendo DS, shown the way the 3DS (which plays its games) shows them: its HOME menu, its two screens one above
  // the other across the whole screen. Above, the status bar and the card of the game chosen, floating as if in
  // relief over its shadow. Below, the buttons of its little apps, the grid of icons three high (empty slots after
  // the games, as many as the width holds), the scroll bar.
  const DS3 = {
    signal: svg('<path d="M1 11h3v3H1zM6 8h3v6H6zM11 5h3v9h-3zM16 2h3v12h-3z"/>', '0 0 20 14'),
    battery: svg('<rect x="1" y="2" width="20" height="10" rx="2" fill="none" stroke="currentColor" stroke-width="1.6"/><rect class="charge" x="3.5" y="4.5" width="15" height="5" rx="1"/><path d="M22.5 5H24v4h-1.5z"/>', '0 0 25 14'),
    apps: [
      '<circle cx="12" cy="12" r="4"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9 7 7M17 17l2.1 2.1M4.9 19.1 7 17M17 7l2.1-2.1"/>',
      '<rect x="5" y="3" width="14" height="18" rx="2"/><path d="M9 8h6M9 12h6M9 16h4"/>',
      '<circle cx="12" cy="12" r="9"/><path d="M8 14a5 5 0 0 0 8 0M9 9.5v.5M15 9.5v.5"/>',
      '<path d="M4 5h16v11H10l-4 4v-4H4Z"/><path d="M12 8v4M12 14v.5"/>',
      '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18"/>',
    ].map((d) => `<i>${svg(d)}</i>`).join(''),
    zoom: svg('<path d="M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z"/>'),
  };
  SKINS.nds = (el, tab) => {
    const ROWS = 3, count = tab.games.length;
    return lineSkin(el, tab, {
      html: (games) => {
        // columns of 8.6vh icons 1.4vh apart, between margins of 5vw (as in the stylesheet)
        const fit = Math.max(5, Math.floor((innerWidth * 0.9 + innerHeight * 0.014) / (innerHeight * 0.1)));
        const total = Math.max(fit * ROWS, (Math.ceil(games.length / ROWS) + 1) * ROWS);
        const slots = Array.from({ length: total }, (_, n) => (games[n]
          ? `<span class="it slot" data-i="${n}">${tile(games[n], n)}</span>` : '<span class="slot free"></span>'));
        const cols = [];
        for (let c = 0; c < total; c += ROWS) cols.push(`<span class="col">${slots.slice(c, c + ROWS).join('')}</span>`);
        return `<div class="n3ds"><p class="status">${DS3.signal}<span data-date></span><time data-clock></time>${DS3.battery}</p>`
          + '<section class="top"><div class="card"><span class="ic" data-f="tile"></span><span class="t"><b data-f="title"></b><small data-f="meta"></small></span></div>'
          + `<span class="floor"></span><p class="note" data-f="note"></p>${hint}</section>`
          + `<section class="bottom"><p class="apps">${DS3.apps}</p><div class="grid"><div class="cols">${cols.join('')}</div></div>`
          + `<p class="scroll"><span class="zoom">${DS3.zoom}</span><span class="track"><i></i></span></p></section></div>`;
      },
      // the icons go down each column, then on to the next; the grid scrolls to keep the chosen one in the middle
      move(k, i) {
        const row = i % ROWS;
        if (k === 'ArrowUp') return row ? i - 1 : 'up';
        if (k === 'ArrowDown') return row < ROWS - 1 ? i + 1 : i;
        if (k === 'ArrowLeft') return i - ROWS;
        if (k === 'ArrowRight') return i + ROWS < count ? i + ROWS : Math.floor(i / ROWS) < Math.floor((count - 1) / ROWS) ? count - 1 : i;
        return i;
      },
      place(i, instant) {
        const grid = $('.n3ds .grid', el), line = $('.n3ds .cols', el), it = $(`.n3ds .slot[data-i="${i}"]`, el);
        if (!grid || !it) return;
        const col = it.parentElement, w = grid.clientWidth, full = line.offsetWidth;
        const x = Math.min(0, Math.max(w - full, w / 2 - col.offsetLeft - col.offsetWidth / 2));
        if (instant) line.style.transition = 'none';
        line.style.transform = `translateX(${x}px)`;
        if (instant) { void line.offsetWidth; line.style.transition = ''; }
        const thumb = $('.n3ds .track i', el);
        thumb.style.width = `${Math.min(100, (w / full) * 100)}%`;
        thumb.style.left = `${(-x / full) * 100}%`;
      },
    });
  };

  // GameCube: its start-up world, indigo and little cubes; the games are its small discs, the one chosen turning.
  const CUBE = svg('<path fill="#c7b8ff" d="M10 0 20 5.5 10 11 0 5.5Z"/><path fill="#8a72e6" d="M0 5.5 10 11v11L0 16.5Z"/><path fill="#5d46bf" d="M20 5.5 10 11v11l10-5.5Z"/>', '0 0 20 22');
  const CUBES = (() => {
    const r = random(64);
    return Array.from({ length: 18 }, () => `<i class="cube" style="left:${(r() * 96).toFixed(1)}vw;top:${(r() * 92).toFixed(1)}vh;`
      + `--s:${(1.2 + r() * 3.6).toFixed(2)}vw;--d:${(-r() * 12).toFixed(1)}s;--t:${(9 + r() * 9).toFixed(1)}s">${CUBE}</i>`).join('');
  })();
  SKINS.gc = (el, tab) => lineSkin(el, tab, {
    html: (games) => `<div class="gcm">${CUBES}<section class="head"><p class="kicker">GameCube</p><h1 data-f="title"></h1>${words}</section>`
      + `<div class="row"><div class="line">${games.map((g, n) => `<div class="it disc" data-i="${n}"><span class="art">${tile(g, n)}</span><span class="hub"></span></div>`).join('')}</div></div>${hint}</div>`,
    place: slide(el, 'gcm'),
  });

  // Nintendo 64: no menu of its own, so one in its spirit: grey cartridges turning in a row over a floor in
  // perspective, the one chosen facing, under a bar of its four colours.
  SKINS.n64 = (el, tab) => lineSkin(el, tab, {
    html: (games) => '<div class="n64m"><div class="floor"></div><section class="head"><h1 data-f="title"></h1><span class="four"><i></i><i></i><i></i><i></i></span>' + words + '</section>'
      + `<div class="stage">${games.map((g, n) => `<div class="it cart" data-i="${n}"><span class="lab">${banner(g, n)}</span><span class="ribs"></span></div>`).join('')}</div>${hint}</div>`,
    place: (i) => el.querySelectorAll('.n64m .cart').forEach((x) => {
      const d = +x.dataset.i - i, a = Math.abs(d), s = Math.sign(d);
      x.style.transform = d ? `translateX(calc(-50% + ${s * (13 + a * 7)}vw)) rotateY(${-s * 52}deg) scale(.86)` : 'translateX(-50%) translateZ(4vw)';
      x.style.zIndex = String(50 - a);
      x.style.opacity = a > 4 ? '0' : '1';
    }),
  });

  // Atari 2600: black cartridges with their picture labels above the console's wood-grain front.
  SKINS.a2600 = (el, tab) => lineSkin(el, tab, {
    html: (games) => `<div class="vcs"><section class="head"><div class="ptitle" data-f="ptitle"></div>${words}</section>`
      + `<div class="row"><div class="line">${games.map((g, n) => `<div class="it cart" data-i="${n}"><span class="lab"><span class="name">${pixelText(g.name)}</span>`
        + `<span class="pic">${tile(g, n)}</span></span><span class="grip"></span></div>`).join('')}</div></div>`
      + `<div class="front"><span class="ribs"></span><span class="wood">${'<i class="sw"></i>'.repeat(4)}</span></div>${hint}</div>`,
    place: slide(el, 'vcs'),
  });

  // What is not a console: the emulators, the access to ask for, the folders to fill.
  SKINS.panel = (el, tab) => {
    let kicker = 'Console', title = '', words = '', extra = '', items = [];
    if (tab.key === 'access') {
      title = 'La Console doit pouvoir lire tes jeux';
      words = 'Ils sont rangés dans le dossier Console du téléphone : autorise la Console à accéder à tous les fichiers.';
      items = [{ id: 'access', go: true, name: 'Autoriser', act: () => C.askAccess() }];
    } else if (tab.key === 'empty') {
      title = 'Aucun jeu pour l’instant';
      words = 'Copie tes jeux dans le dossier Console du téléphone (par câble depuis le PC), un sous-dossier par console :';
      extra = `<p class="folders">${Object.entries(SYSTEMS).map(([dir, s]) => `<span><code>${dir}</code>${esc(s.name)}</span>`).join('')}</p>`;
    } else {
      kicker = 'Réglages';
      title = 'Émulateurs';
      words = 'Chaque console a le sien ; OK sur un émulateur manquant ouvre sa fiche dans le Play Store. Les cœurs de '
        + 'RetroArch (un par console) se téléchargent dans RetroArch : Mise à jour en ligne → Télécharger des cœurs.';
      items = emulatorItems().map((e) => ({
        id: e.emulator, name: EMU[e.emulator] || e.emulator, sub: e.systems.join(' · '), ready: !!e.pkg,
        act: () => e.pkg ? toast(`${EMU[e.emulator]} est déjà installé`) : C.store(e.store),
      }));
    }
    let i = Math.max(0, items.findIndex((it) => it.id === focusOf[tab.key]));
    el.innerHTML = `<div class="panel">${PAD}<div class="body"><p class="kicker">${esc(kicker)}</p><h1>${esc(title)}</h1>`
      + `<p class="note">${esc(words)}</p>${extra}<div class="list">`
      + items.map((it, n) => `<div class="item${it.go ? ' go' : ''}" data-i="${n}"><span><b>${esc(it.name)}</b>`
        + `${it.sub ? `<small>${esc(it.sub)}</small>` : ''}</span>`
        + `${'ready' in it ? `<span class="state${it.ready ? ' ready' : ''}">${it.ready ? 'Installé' : 'À installer'}</span>` : ''}</div>`).join('')
      + '</div></div></div>';
    function place() {
      el.querySelectorAll('.item').forEach((x) => x.classList.toggle('on', +x.dataset.i === i));
      if (items[i]) focus(tab, items[i].id);
    }
    place();
    return {
      focusable: items.length > 0,
      key(k) {
        if (k === 'ArrowUp') { if (i === 0) return 'up'; i--; place(); }
        else if (k === 'ArrowDown' && i < items.length - 1) { i++; place(); }
        else if (k === 'Enter' || k === ' ') items[i]?.act();
        return undefined;
      },
    };
  };

  // The game left running (Home, the Steam button): its own screenshot across the screen, its box, and the two
  // things to do with it, Reprendre and Fermer le jeu; Left/Right between them, OK does it, Y closes from anywhere.
  const PAUSE = svg('<path d="M7 4.5h3.4v15H7zM13.6 4.5H17v15h-3.4z"/>');
  const fmtStart = new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' });
  function since(ms) {
    if (!(ms > 0)) return '';
    const min = Math.round((Date.now() - ms) / 60000);
    if (min < 1) return 'lancé à l’instant';
    if (min < 60) return `lancé il y a ${min} min`;
    return `lancé à ${fmtStart.format(new Date(ms))}`;
  }
  SKINS.live = (el, tab) => {
    const g = tab.game, e = emus[g.system] || {}, sys = SYSTEMS[g.system] || { name: g.system };
    const emu = EMU[e.emulator] || e.emulator || 'l’émulateur';
    let btn = focusOf.live === 'close' ? 1 : 0;
    function backdrop() { // its screenshot; else its cover, blurred; else its made face
      const a = artOf(g);
      if (g.capture) return `<img class="shot" alt="" src="${esc(g.capture)}">`;
      if (g.cover) return `<img class="shot haze" alt="" src="${esc(g.cover)}">`;
      return `<span class="shot made" style="--g1:${a.c1};--g2:${a.c2};--ga:${a.angle}deg">${a.svg}</span>`;
    }
    function draw() {
      el.innerHTML = `<div class="live">${backdrop()}<span class="veil"></span>`
        + `<div class="card"><div class="cover">${box(g, 0)}</div><div class="words">`
        + `<p class="kicker">${PAUSE}<span>En pause · ${esc(sys.name)}</span></p><h1>${esc(g.name)}</h1>`
        + `<p class="meta">${esc([emu, since(playing?.started)].filter(Boolean).join(' · '))}</p>`
        + `<div class="acts"><span class="act" data-b="0">${TRI}Reprendre</span><span class="act" data-b="1"><kbd>Y</kbd>Fermer le jeu</span></div>`
        + `<p class="note">Fermer arrête ${esc(emu)} : la prochaine fois, le jeu repartira du début, ou de ta dernière sauvegarde.</p>`
        + '</div></div></div>';
      const shot = $('img.shot', el);
      if (shot) {
        // a small screenshot (8 and 16-bit consoles) keeps its pixels square instead of going soft
        shot.addEventListener('load', () => shot.classList.toggle('px', !shot.classList.contains('haze') && shot.naturalWidth <= 400), { once: true });
        shot.addEventListener('error', () => { if (g.capture) g.capture = null; else g.cover = null; draw(); }, { once: true });
      }
      onBrokenCovers(el, [g], draw);
      place();
    }
    function place() {
      el.querySelectorAll('.live .act').forEach((x) => x.classList.toggle('on', +x.dataset.b === btn));
      focus(tab, btn ? 'close' : 'resume');
    }
    draw();
    return {
      focusable: true,
      key(k) {
        if (k === 'ArrowUp') return 'up';
        if (k === 'ArrowLeft' || k === 'ArrowRight') { btn = k === 'ArrowLeft' ? 0 : 1; place(); }
        else if (k === 'Enter' || k === ' ') { if (btn) closeGame(); else play(g); }
        return undefined;
      },
    };
  };

  // Closing the running game stops its emulator: the next start is a fresh one. Its console's screen comes back,
  // on that game.
  let closing = false;
  function closeGame() {
    if (!playing || closing) return;
    closing = true;
    const g = playingGame();
    ask('close', playing.pkg).then(() => {
      playing = null;
      if (g) { focusOf[g.system] = g.path; store('console.focus', focusOf); }
      buildTabs(tabs[ti]?.key === 'live' ? g?.system : undefined); // from its own tab: the screen of its console
      toast(g ? `Jeu fermé : ${g.name}` : 'Jeu fermé');
    }).catch((err) => toast(String(err.message || err))).finally(() => { closing = false; });
  }

  function toast(msg) {
    const t = $('#toast');
    t.textContent = msg;
    t.classList.add('shown');
    clearTimeout(toast.t);
    toast.t = setTimeout(() => t.classList.remove('shown'), 3200);
  }

  // ---- Keys ----
  // OK on the running game, in its console's screen: released, what OK does there (resume); held, it closes it.
  const HOLD = 700;
  let hold = null; // {timer, done}
  const onPlaying = () => zone === 'screen' && !!tabs[ti]?.games && !!playing && focusOf[tabs[ti].key] === playing.path;
  function dropHold() {
    if (hold) clearTimeout(hold.timer);
    hold = null;
    delete body.dataset.hold;
  }
  addEventListener('keyup', (e) => {
    if ((e.key !== 'Enter' && e.key !== ' ') || !hold) return;
    const done = hold.done;
    dropHold();
    if (!done && view && view.key('Enter') === 'up') setZone('nav');
  });
  addEventListener('keydown', (e) => {
    const k = e.key;
    if (!['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Enter', ' ', 'Escape'].includes(k)) return;
    e.preventDefault();
    if (k === 'Escape') { window.consoleBack(); return; }
    if (!view || ((k === 'Enter' || k === ' ') && (e.repeat || hold))) return;
    dropHold();
    if (zone === 'nav') {
      if (k === 'ArrowLeft') openTab(ti - 1);
      else if (k === 'ArrowRight') openTab(ti + 1);
      else if (k !== 'ArrowUp' && view.focusable) setZone('screen');
      return;
    }
    if ((k === 'Enter' || k === ' ') && onPlaying()) {
      hold = { done: false, timer: setTimeout(() => { hold.done = true; delete body.dataset.hold; closeGame(); }, HOLD) };
      body.dataset.hold = '';
      return;
    }
    if (view.key(k) === 'up') setZone('nav');
  });
  addEventListener('resize', () => { view?.relayout?.(); markNav(true); });

  // ---- Called by ConsoleActivity ----
  window.consoleBack = () => { // a channel closes, then the carousel takes the focus; from there, Back leaves
    dropHold();
    if (view?.back?.()) return true;
    if (zone === 'screen') { setZone('nav'); return true; }
    return false;
  };
  window.consoleShoulder = (d) => { dropHold(); openTab(ti + d); };
  window.consoleClose = () => { dropHold(); closeGame(); }; // Y: the running game, from anywhere
  window.consoleShown = () => { dropHold(); tick(); load(); }; // back from a game, or files copied meanwhile

  // ---- Clock ----
  const fmtTime = new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' });
  const fmtDate = new Intl.DateTimeFormat('fr-FR', { weekday: 'short', day: 'numeric', month: 'numeric' });
  function tick() {
    const now = new Date();
    document.querySelectorAll('[data-clock]').forEach((t) => { t.textContent = fmtTime.format(now); t.dateTime = now.toISOString(); });
    document.querySelectorAll('[data-date]').forEach((t) => { t.textContent = fmtDate.format(now); });
  }
  setInterval(tick, 10000);

  // The screen first, then the library (a folder scan) right after the first frame; the carousel is measured again
  // once its font is there.
  requestAnimationFrame(() => setTimeout(load));
  document.fonts?.ready.then(() => { markNav(true); view?.relayout?.(); });
}
