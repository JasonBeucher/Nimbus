'use strict';
// Photos. PhotosActivity provides window.Photos (the right to read the photos, the library a page at a time); the
// pictures themselves come from https://photos.invalid/, answered by the app from the phone's storage. This page
// draws the three levels (months or albums; one month or album day by day; one photo) and the slideshow, and moves
// the focus: arrows, OK, Back, Play (Start), and the jumps (L1/R1, rewind/forward).

(function start() {
  if (window.Photos) return main(window.Photos);
  // Outside the app (a desktop browser, while designing): ?dev=<file> loads a stand-in bridge first.
  const dev = new URLSearchParams(location.search).get('dev');
  if (!dev) return;
  const s = document.createElement('script');
  s.src = dev;
  s.onload = () => main(window.Photos);
  document.head.append(s);
})();

function main(P) {
  const $ = (s, el = document) => el.querySelector(s);
  const body = document.body;
  const make = (tag, cls, text) => {
    const el = document.createElement(tag);
    if (cls) el.className = cls;
    if (text != null) el.textContent = text;
    return el;
  };
  const PLAY = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 4.8v14.4a1 1 0 0 0 1.5.86l11.6-7.2a1 1 0 0 0 0-1.72L8.5 3.94A1 1 0 0 0 7 4.8Z"/></svg>';

  // ---- Where the pictures come from ----
  const MEDIA = 'https://photos.invalid';
  const dpr = devicePixelRatio || 1;
  const SCREEN = [Math.min(3840, Math.round(Math.max(innerWidth, innerHeight) * dpr)),
    Math.min(2160, Math.round(Math.min(innerWidth, innerHeight) * dpr))];
  const url = P.devUrl || ((kind, k, size) => kind === 'video' ? `${MEDIA}/video/${k}`
    : kind === 'full' ? `${MEDIA}/full/${k}?w=${size[0]}&h=${size[1]}` : `${MEDIA}/thumb/${k}?s=${size}`);
  const thumb = (k, size = 384) => url('thumb', k, size);
  const full = (k) => url('full', k, SCREEN);
  // A slide that fills the screen (cropped, then drifting) needs the photo at the screen's width, not its height.
  const ratioOf = (it) => (it.w && it.h ? it.w / it.h : 4 / 3);
  const slideSrc = (it) => url('full', it.k, ratioOf(it) >= 1.2 ? [SCREEN[0], SCREEN[0]] : SCREEN);
  const isVideo = (it) => it.k.charAt(0) === 'v';

  // ---- The bridge's asynchronous answers ----
  let seq = 0;
  const waiting = new Map();
  window.photosReply = (id, ok, text) => {
    const w = waiting.get(id);
    if (!w) return;
    waiting.delete(id);
    ok ? w.resolve(text) : w.reject(new Error(text));
  };
  const ask = (method, ...args) => new Promise((resolve, reject) => {
    const id = ++seq;
    waiting.set(id, { resolve, reject });
    P[method](id, ...args);
  });
  const askJSON = async (...args) => JSON.parse(await ask(...args));

  // ---- Words: dates and counts in French ----
  const F = {
    month: new Intl.DateTimeFormat('fr-FR', { month: 'long' }),
    monthYear: new Intl.DateTimeFormat('fr-FR', { month: 'long', year: 'numeric' }),
    day: new Intl.DateTimeFormat('fr-FR', { weekday: 'long', day: 'numeric', month: 'long' }),
    dayYear: new Intl.DateTimeFormat('fr-FR', { weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }),
    date: new Intl.DateTimeFormat('fr-FR', { day: 'numeric', month: 'long', year: 'numeric' }),
    time: new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' }),
  };
  const cap = (s) => s.charAt(0).toUpperCase() + s.slice(1);
  const num = (n) => Number(n).toLocaleString('fr-FR');
  const plural = (n, one, many) => `${num(n)} ${n > 1 ? many : one}`;
  const counts = (photos, videos) => [photos ? plural(photos, 'photo', 'photos') : '',
    videos ? plural(videos, 'vidéo', 'vidéos') : ''].filter(Boolean).join(' · ');
  const clock = (d = new Date()) => F.time.format(d);
  const duration = (ms) => {
    const s = Math.max(0, Math.round(ms / 1000)), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60);
    const ss = String(s % 60).padStart(2, '0');
    return h ? `${h}:${String(m).padStart(2, '0')}:${ss}` : `${m}:${ss}`;
  };
  const dateOf = (d) => { const [y, m, dd] = d.split('-').map(Number); return new Date(y, m - 1, dd); };
  function dayName(d) {
    const date = dateOf(d), today = new Date();
    const same = (a, b) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
    if (same(date, today)) return 'Aujourd’hui';
    if (same(date, new Date(today.getFullYear(), today.getMonth(), today.getDate() - 1))) return 'Hier';
    return cap((date.getFullYear() === today.getFullYear() ? F.day : F.dayYear).format(date));
  }
  const bytes = (n) => n >= 1e9 ? `${(n / 1e9).toLocaleString('fr-FR', { maximumFractionDigits: 1 })} Go`
    : n >= 1e6 ? `${(n / 1e6).toLocaleString('fr-FR', { maximumFractionDigits: 1 })} Mo`
      : `${Math.max(1, Math.round(n / 1e3))} ko`;
  const decimal = (v) => {
    if (v == null) return null;
    const [a, b] = String(v).split('/').map(Number);
    const x = b ? a / b : a;
    return Number.isFinite(x) ? x : null;
  };
  function cameraLine(c) {
    if (!c) return '';
    const maker = c.make ? cap(c.make.toLowerCase()) : ''; // "samsung" -> "Samsung"
    const model = c.model && maker && !c.model.toLowerCase().startsWith(maker.toLowerCase().split(' ')[0])
      ? `${maker} ${c.model}` : (c.model || maker || '');
    const f = decimal(c.f), t = decimal(c.exposure), focal = decimal(c.focal);
    return [model,
      f ? `ƒ/${f.toLocaleString('fr-FR', { maximumFractionDigits: 1 })}` : '',
      t ? (t >= 1 ? `${t.toLocaleString('fr-FR', { maximumFractionDigits: 1 })} s` : `1/${Math.round(1 / t)} s`) : '',
      c.iso ? `ISO ${c.iso}` : '',
      focal ? `${focal.toLocaleString('fr-FR', { maximumFractionDigits: 1 })} mm` : '',
    ].filter(Boolean).join(' · ');
  }

  // ---- Messages and clock ----
  let toastTimer;
  function toast(text) {
    const t = $('#toast');
    t.textContent = text;
    t.classList.add('shown');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => t.classList.remove('shown'), 3200);
  }
  function tick() {
    const now = clock();
    $('#clock').textContent = now;
    $('#show .clock').textContent = now;
  }
  tick();
  setInterval(tick, 10000);

  // ---- The light of the focused photo, behind everything ----
  const glowEl = $('#glow');
  const glows = [make('img'), make('img')];
  glows.forEach((g) => { g.alt = ''; glowEl.append(g); });
  let glowOn = 0, glowWant = '', glowTimer;
  function glow(src) {
    if (!src || src === glowWant) return;
    glowWant = src;
    clearTimeout(glowTimer);
    glowTimer = setTimeout(() => { // after the focus settles: holding an arrow does not flash the room
      const next = glows[1 - glowOn];
      const done = () => {
        if (glowWant !== src) return;
        next.classList.add('shown');
        glows[glowOn].classList.remove('shown');
        glowOn = 1 - glowOn;
      };
      if (next.getAttribute('src') === src && next.complete) return done();
      next.onload = done;
      next.src = src;
    }, 260);
  }

  // ---- The time zoom: a level grows out of what was focused, and shrinks back into it on Back ----
  const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const rectOf = (sel) => { const el = $(sel); return el ? el.getBoundingClientRect() : null; };
  function fromRect(r) { // the whole screen, scaled down onto r (same proportions, centred on it)
    const k = Math.max(0.05, r.width / innerWidth);
    return `translate(${r.left + r.width / 2 - (innerWidth * k) / 2}px, ${r.top + r.height / 2 - (innerHeight * k) / 2}px) scale(${k})`;
  }
  function zoomIn(el, r) {
    if (still || !r || !el.animate) return;
    el.style.transformOrigin = '0 0';
    el.animate([{ transform: fromRect(r), opacity: 0 }, { transform: 'none', opacity: 1 }],
      { duration: 520, easing: 'cubic-bezier(.16, 1, .3, 1)' });
  }
  function zoomOut(el, r) {
    if (still || !r || !el.animate) return;
    el.style.transformOrigin = '0 0';
    el.animate([{ transform: 'none', opacity: 1 }, { transform: fromRect(r), opacity: 0 }],
      { duration: 340, easing: 'cubic-bezier(.4, 0, .2, 1)' });
  }

  // ---- Views ----
  let view = 'loading', zone = 'cards';
  const setView = (v) => { view = v; body.dataset.view = v; };
  const setZone = (z) => { zone = z; body.dataset.zone = z; };
  setZone('cards');

  // A set of photos, a page at a time: the set view, the viewer and the slideshow read through one of these.
  const PAGE = 180;
  class Feed {
    constructor(key, total = 0) { this.key = key; this.total = total; this.pages = new Map(); this.wait = new Map(); this.onpage = null; }
    get(off) { const p = this.pages.get(Math.floor(off / PAGE)); return p ? p[off % PAGE] : undefined; }
    load(off) {
      const p = Math.floor(off / PAGE);
      if (this.pages.has(p)) return Promise.resolve(this.get(off));
      if (!this.wait.has(p)) {
        this.wait.set(p, askJSON('items', this.key, p * PAGE, PAGE).then((r) => {
          this.total = r.total;
          this.pages.set(p, r.items);
          this.wait.delete(p);
          if (this.onpage) this.onpage(p);
        }, (e) => { this.wait.delete(p); throw e; }));
      }
      return this.wait.get(p).then(() => this.get(off));
    }
  }

  // ---- Access, empty, loading ----
  // On the phone used as a box, Android's own question traps the arrows on its frame (only a keyboard's Tab reaches
  // its buttons): the app's settings page, which the arrows do reach, is offered beside it.
  let gateActions = [], gi = 0;
  function gate(kind) {
    const h1 = $('#gate h1'), text = $('#gate .text'), hint = $('#gate .hint');
    gateActions = [];
    gi = 0;
    hint.textContent = '';
    if (kind === 'loading') {
      setView('loading');
      h1.textContent = 'Lecture de la photothèque…';
      text.textContent = '';
    } else if (kind === 'empty') {
      setView('empty');
      h1.textContent = 'Aucune photo pour l’instant';
      text.textContent = 'Les photos et les vidéos prises ou copiées sur le téléphone apparaîtront ici d’elles-mêmes.';
    } else if (kind === 'error') {
      setView('gate');
      h1.textContent = 'La photothèque n’a pas pu être lue';
      text.textContent = 'Le téléphone n’a pas donné la liste de ses photos. Un nouvel essai suffit souvent.';
      gateActions = [{ label: 'Réessayer', run: () => load() }];
    } else if (kind === 'blocked') {
      setView('gate');
      h1.textContent = 'L’accès aux photos a été refusé';
      text.textContent = 'Pour les voir ici, ouvre les réglages de l’appli, puis Autorisations, Photos et vidéos, et choisis Autoriser.';
      gateActions = [{ label: 'Ouvrir les réglages', run: () => P.openSettings() }];
    } else {
      setView('gate');
      h1.textContent = 'Tes photos et tes vidéos, sur la télé';
      text.textContent = 'Photos montre ici ce que le téléphone contient. Tout reste dessus : l’appli lit les photos sans jamais les modifier, les supprimer ni les envoyer.';
      hint.textContent = 'Si la fenêtre d’Android ne répond pas aux flèches, reviens avec Retour et passe par les réglages : Autorisations, Photos et vidéos, Autoriser.';
      gateActions = [
        { label: 'Autoriser l’accès', run: () => P.askAccess() },
        { label: 'Passer par les réglages', run: () => P.openSettings() },
      ];
    }
    paintGate();
  }
  function paintGate() {
    const box = $('#gate .actions');
    box.textContent = '';
    gateActions.forEach((a, i) => box.append(make('span', 'button' + (i === gi ? ' on' : ''), a.label)));
  }
  function gateKey(key) {
    if (key === 'ok' && gateActions[gi]) return gateActions[gi].run();
    if (key === 'left' || key === 'right') {
      gi = Math.max(0, Math.min(gateActions.length - 1, gi + (key === 'right' ? 1 : -1)));
      paintGate();
    }
  }

  // ---- The library ----
  let lib = null, stale = false, loading = null;
  function state() { try { return JSON.parse(P.state()); } catch { return { access: 'ask' }; } }

  async function load(st = state()) {
    if (st.access !== 'granted') return gate(st.access);
    if (loading) return loading;
    const slow = setTimeout(() => { if (!lib) { gate('loading'); body.classList.add('slow'); } }, 350);
    loading = (async () => {
      let failed = false;
      try {
        lib = await askJSON('summary');
      } catch {
        lib = null;
        failed = true;
      }
      clearTimeout(slow);
      body.classList.remove('slow');
      loading = null;
      if (failed) return gate('error');
      if (!lib.count) return gate('empty');
      buildShelf();
      if (st.slideshow) return startShow(new Feed('souvenirs'), 0, 'intent');
      if (!['set', 'viewer', 'show'].includes(view)) setView('shelf');
    })();
    return loading;
  }

  window.photosAccess = (access) => (access === 'granted' ? load() : gate(access));
  window.photosShown = () => {
    if (['gate', 'loading', 'empty'].includes(view) || !lib) return load();
    if (view === 'show') showResume();
  };
  window.photosHidden = () => {
    if (view === 'show') showHold();
    if (view === 'viewer' && V.video) videoEl.pause();
  };
  window.photosChanged = async () => {
    if (!lib) return;
    try { lib = await askJSON('summary'); } catch { return; }
    if (view === 'shelf') buildShelf();
    else stale = true;
    if (S && (view === 'set' || view === 'viewer')) refreshSet();
  };
  window.photosSlideshow = (key) => {
    if (state().access !== 'granted') return;
    startShow(new Feed(key), 0, 'intent');
  };

  // ---- Level 1: months and albums ----
  const TABS = ['months', 'albums', 'show'];
  let tab = (() => { try { return localStorage.getItem('photos.tab') === 'albums' ? 'albums' : 'months'; } catch { return 'months'; } })();
  let ti = TABS.indexOf(tab);
  const shelfAt = { months: 0, albums: 0 };
  let cards = [], lines = [];
  const cardsEl = $('#cards');

  function buildShelf() {
    stale = false;
    const keep = cards[shelfAt[tab]] && cards[shelfAt[tab]].key;
    cards = tab === 'albums'
      ? lib.albums.map((a) => ({ key: a.key, title: a.name, kicker: 'Album', meta: counts(a.photos, a.videos), covers: a.covers, n: a.n }))
      : lib.months.map((m) => {
        const [y, mo] = m.month.split('-').map(Number), d = new Date(y, mo - 1, 1);
        return { key: m.key, title: cap(F.month.format(d)), full: cap(F.monthYear.format(d)), kicker: 'Photothèque', year: y,
          meta: counts(m.photos, m.videos), covers: m.covers, n: m.n };
      });
    lines = [];
    cardsEl.textContent = '';
    let line = null, year = null;
    cards.forEach((c, i) => {
      if (tab === 'months' && c.year !== year) {
        year = c.year;
        cardsEl.append(make('h2', 'year', String(year)));
        line = null;
      }
      if (!line || line.idx.length === 3) {
        line = { idx: [], el: make('div', 'line') };
        lines.push(line);
        cardsEl.append(line.el);
      }
      c.line = lines.length - 1;
      c.col = line.idx.length;
      line.idx.push(i);
      c.el = cardEl(c);
      line.el.append(c.el);
    });
    const again = keep ? cards.findIndex((c) => c.key === keep) : -1;
    shelfAt[tab] = again >= 0 ? again : Math.min(shelfAt[tab], cards.length - 1);
    paintShelf();
  }

  function cardEl(c) {
    const el = make('div', 'card');
    const prints = make('div', 'prints' + (c.covers.length === 1 ? ' one' : c.covers.length === 2 ? ' two' : ''));
    c.covers.forEach((k, j) => {
      const img = make('img');
      img.alt = '';
      img.decoding = 'async';
      img.dataset.src = thumb(k, j === 0 ? 640 : 384);
      prints.append(img);
    });
    if (!c.covers.length) prints.append(make('span', 'none'));
    prints.append(make('span', 'shade'), make('p', 'name', c.title));
    if (tab === 'albums') el.classList.add('album');
    el.append(prints, make('p', 'meta', c.meta));
    return el;
  }

  // Pictures only for the lines near the screen: a library of ten years is 120 months.
  function wake(line) {
    for (let l = Math.max(0, line - 1); l <= Math.min(lines.length - 1, line + 3); l++) {
      for (const img of lines[l].el.querySelectorAll('img[data-src]')) {
        img.src = img.dataset.src;
        img.removeAttribute('data-src');
      }
    }
  }

  function paintShelf() {
    document.querySelectorAll('.tab').forEach((t, j) => {
      t.classList.toggle('current', t.dataset.tab === tab);
      t.classList.toggle('on', j === ti);
    });
    const i = shelfAt[tab], c = cards[i];
    cards.forEach((x, j) => x.el.classList.toggle('on', j === i));
    if (!c) return;
    const lineEl = lines[c.line].el, before = lineEl.previousElementSibling;
    const top = before && before.classList.contains('year') ? before.offsetTop : lineEl.offsetTop;
    const pad = parseFloat(getComputedStyle(cardsEl).paddingTop);
    cardsEl.style.transform = `translateY(${-Math.max(0, top - pad)}px)`;
    wake(c.line);
    if (c.covers[0]) glow(thumb(c.covers[0], 640));
  }

  function switchTab(t) {
    if (t === tab || t === 'show') return;
    tab = t;
    try { localStorage.setItem('photos.tab', t); } catch { /* private storage */ }
    cardsEl.style.transition = 'none';
    buildShelf();
    void cardsEl.offsetHeight;
    cardsEl.style.transition = '';
  }

  function shelfKey(key) {
    if (zone === 'tabs') {
      if (key === 'left' || key === 'right') {
        ti = Math.max(0, Math.min(TABS.length - 1, ti + (key === 'right' ? 1 : -1)));
        switchTab(TABS[ti]);
        paintShelf();
      } else if (key === 'down' || (key === 'ok' && TABS[ti] !== 'show')) {
        setZone('cards');
        paintShelf();
      } else if (key === 'ok') {
        startShow(new Feed('souvenirs'), 0, 'shelf');
      }
      return;
    }
    const c = cards[shelfAt[tab]];
    if (!c) return;
    if (key === 'left' && c.col > 0) shelfAt[tab]--;
    else if (key === 'right' && c.col < lines[c.line].idx.length - 1) shelfAt[tab]++;
    else if (key === 'up' || key === 'down') {
      const l = c.line + (key === 'down' ? 1 : -1);
      if (l < 0) {
        ti = TABS.indexOf(tab);
        setZone('tabs');
      } else if (l < lines.length) {
        shelfAt[tab] = lines[l].idx[Math.min(c.col, lines[l].idx.length - 1)];
      }
    } else if (key === 'ok') {
      return openSet(c);
    }
    paintShelf();
  }

  // L1/R1: a year at a time among the months, a line at a time among the albums.
  function shelfJump(dir) {
    if (zone !== 'cards') return;
    const c = cards[shelfAt[tab]];
    if (!c) return;
    let i = shelfAt[tab];
    if (tab === 'months') {
      if (dir > 0) {
        while (i < cards.length - 1 && cards[i].year === c.year) i++;
      } else {
        if (cards[i - 1] && cards[i - 1].year === c.year) { while (i > 0 && cards[i - 1].year === c.year) i--; } else if (i > 0) {
          const y = cards[i - 1].year;
          while (i > 0 && cards[i - 1].year === y) i--;
        }
      }
    } else {
      const l = Math.max(0, Math.min(lines.length - 1, c.line + dir));
      i = lines[l].idx[Math.min(c.col, lines[l].idx.length - 1)];
    }
    shelfAt[tab] = i;
    paintShelf();
  }

  // ---- Level 2: one month or album, day by day ----
  let S = null; // {card, feed, days, rows, itemRows, height, at, scroll, els}
  const rowsEl = $('#rows');
  const COLS = 6;

  async function openSet(card, at = 0) {
    let days;
    try { days = await askJSON('days', card.key); } catch { return toast('Ce dossier n’a pas pu être lu.'); }
    const total = days.reduce((n, d) => n + d.n, 0);
    if (!total) return toast('Plus rien ici.');
    const from = rectOf('.card.on .prints');
    S = { card, days, feed: new Feed(card.key, total), at: Math.min(at, total - 1), scroll: 0, els: new Map() };
    S.feed.onpage = (p) => fillPage(p);
    setView('set');
    setZone('grid');
    layout();
    paintSet(true);
    zoomIn($('#set'), from);
  }

  // A contact sheet: the days follow one another along the rows, each with its name over its first photo. A day
  // that does not fit in what is left of a row starts the next one; a day longer than a row takes whole rows.
  function layout() {
    const vw = innerWidth / 100;
    const cell = (100 * vw - 2 * 4.8 * vw - (COLS - 1) * 0.9 * vw) / COLS;
    S.cell = cell;
    document.documentElement.style.setProperty('--cell', `${cell}px`);
    rowsEl.textContent = '';
    S.els.clear();
    const head = headRow();
    rowsEl.append(head);
    const headH = head.offsetHeight + 1.2 * vw;
    head.remove();
    const rows = [{ type: 'head', y: 0, h: headH }];
    const itemRows = [];
    const BAND = 4.2 * vw, STEP = cell + 0.9 * vw;
    let row = null, off = 0;
    const close = () => { if (row) { itemRows.push(rows.length); rows.push(row); } row = null; };
    S.starts = [];
    S.days.forEach((d, di) => {
      S.starts.push(off);
      let left = d.n;
      if (row && row.count + d.n > COLS) close();
      while (left > 0) {
        if (!row) row = { type: 'items', off, count: 0, labels: [] };
        const take = Math.min(left, COLS - row.count);
        if (left === d.n) row.labels.push({ col: row.count, span: take, day: d });
        row.count += take;
        off += take;
        left -= take;
        if (row.count === COLS) close();
      }
      void di;
    });
    close();
    let y = headH;
    for (const r of itemRows.map((i) => rows[i])) {
      r.band = r.labels.length > 0;
      r.y = y;
      r.h = (r.band ? BAND : 0) + STEP;
      y += r.h;
    }
    S.rows = rows;
    S.itemRows = itemRows;
    S.height = y + 12 * vw;
    rowsEl.style.height = `${S.height}px`;
  }

  // A day's name, as long as the room over its photos allows.
  function dayLabel(d, span) {
    const date = dateOf(d.d), today = new Date(), sameYear = date.getFullYear() === today.getFullYear();
    let name = dayName(d.d);
    if (span === 1 && !['Aujourd’hui', 'Hier'].includes(name)) {
      name = date.toLocaleDateString('fr-FR', sameYear ? { weekday: 'short', day: 'numeric', month: 'short' } : { day: 'numeric', month: 'short', year: 'numeric' });
      name = cap(name.replace(/\.$/, ''));
    }
    return { name, more: span >= 3 ? counts(d.n - (d.v || 0), d.v || 0) : '' };
  }

  function headRow() {
    const c = S.card, el = make('div', 'row head');
    const sub = make('div', 'sub');
    const pill = make('span', 'pill');
    pill.innerHTML = `${PLAY}Diaporama`;
    sub.append(make('p', 'meta', c.meta), pill);
    el.append(make('p', 'kicker', c.kicker), make('h1', null, c.full || c.title), sub);
    return el;
  }

  // The item row holding an offset (binary search: a big album has thousands of rows).
  function rowOf(off) {
    let lo = 0, hi = S.itemRows.length - 1;
    while (lo < hi) {
      const mid = (lo + hi + 1) >> 1;
      if (S.rows[S.itemRows[mid]].off <= off) lo = mid; else hi = mid - 1;
    }
    return lo; // index into itemRows
  }

  function render() {
    const top = S.scroll - innerHeight * 0.5, bottom = S.scroll + innerHeight * 1.5;
    let lo = 0, hi = S.rows.length - 1;
    while (lo < hi) { // the first row that ends below `top`
      const mid = (lo + hi) >> 1;
      if (S.rows[mid].y + S.rows[mid].h < top) lo = mid + 1; else hi = mid;
    }
    const want = new Set();
    for (let r = lo; r < S.rows.length && S.rows[r].y <= bottom; r++) want.add(r);
    for (const [r, el] of S.els) if (!want.has(r)) { el.remove(); S.els.delete(r); }
    for (const r of want) {
      if (S.els.has(r)) continue;
      const el = rowEl(S.rows[r]);
      S.els.set(r, el);
      rowsEl.append(el);
    }
  }

  function rowEl(row) {
    let el;
    if (row.type === 'head') {
      el = headRow();
    } else {
      el = make('div', 'row items');
      if (row.band) {
        const band = make('div', 'band');
        for (const l of row.labels) {
          const t = dayLabel(l.day, l.span), label = make('p', 'label');
          label.style.left = `${l.col * (S.cell + 0.009 * innerWidth)}px`;
          label.style.width = `${l.span * S.cell + (l.span - 1) * 0.009 * innerWidth}px`;
          label.append(make('b', null, t.name));
          if (t.more) label.append(make('span', null, t.more));
          band.append(label);
        }
        el.append(band);
      }
      const line = make('div', 'cells');
      for (let i = 0; i < row.count; i++) {
        const cell = make('div', 'cell');
        cell.dataset.off = row.off + i;
        line.append(cell);
        fill(cell);
      }
      el.append(line);
    }
    el.style.top = `${row.y}px`;
    el.style.height = `${row.h}px`;
    return el;
  }

  function fill(cell) {
    const off = Number(cell.dataset.off), it = S.feed.get(off);
    if (!it) {
      S.feed.load(off).catch(() => {});
      return;
    }
    if (cell.firstChild) return;
    const img = make('img');
    img.alt = '';
    img.decoding = 'async';
    img.onload = () => img.classList.add('loaded');
    img.src = thumb(it.k);
    cell.append(img);
    if (isVideo(it)) {
      const d = make('span', 'dur');
      d.innerHTML = `${PLAY}${duration(it.dur || 0)}`;
      cell.append(d);
    }
    if (off === S.at && view === 'set' && zone === 'grid') glow(thumb(it.k));
  }

  function fillPage(p) {
    if (!S) return;
    for (const cell of rowsEl.querySelectorAll('.cell')) {
      const off = Number(cell.dataset.off);
      if (Math.floor(off / PAGE) === p) fill(cell);
    }
  }

  function paintSet(instant) {
    if (instant) rowsEl.style.transition = 'none';
    const r = S.rows[S.itemRows[rowOf(S.at)]];
    let scroll = 0;
    if (zone === 'grid' && r.y + r.h > innerHeight * 0.92) {
      // the focused row (and the names over it) a quarter of the way down
      scroll = r.y - innerHeight * 0.25;
      scroll = Math.max(0, Math.min(scroll, S.height - innerHeight));
    }
    S.scroll = scroll;
    rowsEl.style.transform = `translateY(${-scroll}px)`;
    render();
    for (const on of rowsEl.querySelectorAll('.cell.on, .pill.on')) on.classList.remove('on');
    if (zone === 'head') {
      const pill = rowsEl.querySelector('.pill');
      if (pill) pill.classList.add('on');
    } else {
      const cell = rowsEl.querySelector(`.cell[data-off="${S.at}"]`);
      if (cell) cell.classList.add('on');
      const it = S.feed.get(S.at);
      if (it) glow(thumb(it.k));
    }
    if (instant) { void rowsEl.offsetHeight; rowsEl.style.transition = ''; }
  }

  function setKey(key) {
    if (zone === 'head') {
      if (key === 'down') setZone('grid');
      else if (key === 'ok') return startShow(S.feed, 0, 'set');
      return paintSet();
    }
    const ri = rowOf(S.at), row = S.rows[S.itemRows[ri]], col = S.at - row.off;
    if (key === 'left' && S.at > 0) S.at--;
    else if (key === 'right' && S.at < S.feed.total - 1) S.at++;
    else if (key === 'up' || key === 'down') {
      const to = ri + (key === 'down' ? 1 : -1);
      if (to < 0) setZone('head');
      else if (to < S.itemRows.length) {
        const r = S.rows[S.itemRows[to]];
        S.at = r.off + Math.min(col, r.count - 1);
      }
    } else if (key === 'ok') {
      return openViewer(S.at, rectOf('.cell.on'));
    }
    paintSet();
  }

  // L1/R1: the next day, or the start of this one (then the one before).
  function setJump(dir) {
    if (zone !== 'grid') return;
    let day = 0;
    while (day + 1 < S.starts.length && S.starts[day + 1] <= S.at) day++;
    if (dir > 0) S.at = day + 1 < S.starts.length ? S.starts[day + 1] : S.at;
    else S.at = S.at > S.starts[day] ? S.starts[day] : day > 0 ? S.starts[day - 1] : 0;
    paintSet();
  }

  // New photos while a set is open: the set is read again and the focus stays on the same photo (new ones come first).
  async function refreshSet() {
    let days;
    try { days = await askJSON('days', S.card.key); } catch { return; }
    const total = days.reduce((n, d) => n + d.n, 0), shift = total - S.feed.total;
    if (!total) return;
    S.days = days;
    S.feed = new Feed(S.card.key, total);
    S.feed.onpage = (p) => fillPage(p);
    S.at = Math.max(0, Math.min(total - 1, S.at + Math.max(0, shift)));
    if (view === 'viewer') V.at = Math.max(0, Math.min(total - 1, V.at + Math.max(0, shift)));
    layout();
    if (view === 'set') paintSet(true);
  }

  // ---- Level 3: one photo or video, full screen ----
  const viewerEl = $('#viewer'), stage = $('#viewer .stage'), videoEl = $('#viewer video');
  const pics = [make('img', 'pic'), make('img', 'pic')];
  pics.forEach((p) => { p.alt = ''; stage.prepend(p); });
  const backdrop = make('img', 'back'); // what a photo does not cover of the screen: a blur of itself
  backdrop.alt = '';
  stage.prepend(backdrop);
  const V = { at: 0, on: 0, token: 0, video: false, info: false, details: new Map() };

  function openViewer(at, from) {
    V.at = at;
    V.info = false;
    viewerEl.classList.remove('info');
    setView('viewer');
    showItem();
    zoomIn(stage, from);
  }

  function stopVideo() {
    videoEl.pause();
    videoEl.classList.remove('shown');
    if (videoEl.getAttribute('src')) {
      videoEl.removeAttribute('src');
      videoEl.load();
    }
  }

  async function showItem() {
    const token = ++V.token;
    let it;
    try { it = await S.feed.load(V.at); } catch { return toast('Cette photo n’a pas pu être lue.'); }
    if (token !== V.token || !it) return;
    stopVideo();
    V.video = isVideo(it);
    viewerEl.classList.toggle('video', V.video);
    viewerEl.classList.remove('paused');
    $('#viewer .count').textContent = `${num(V.at + 1)} sur ${num(S.feed.total)}`;
    describe(it);
    if (ratioOf(it) < 1.7) {
      backdrop.onload = () => { if (token === V.token) backdrop.classList.add('shown'); };
      backdrop.src = thumb(it.k);
    } else {
      backdrop.onload = null;
      backdrop.classList.remove('shown');
    }
    const next = pics[1 - V.on], current = pics[V.on];
    next.onload = null;
    next.classList.add('soft');
    next.src = thumb(it.k);
    const reveal = () => {
      if (token !== V.token) return;
      next.classList.add('shown');
      current.classList.remove('shown');
      V.on = 1 - V.on;
    };
    if (next.complete && next.naturalWidth) reveal(); else next.onload = reveal;
    if (V.video) {
      videoEl.poster = thumb(it.k, 640);
      videoEl.src = url('video', it.k);
      videoEl.onplaying = () => { if (token === V.token) videoEl.classList.add('shown'); };
      videoEl.play().catch(() => viewerEl.classList.add('paused'));
      return;
    }
    const sharp = new Image();
    sharp.decoding = 'async';
    sharp.src = full(it.k);
    try { await sharp.decode(); } catch { return; }
    if (token !== V.token) return;
    next.src = sharp.src;
    next.classList.remove('soft');
    if (next !== pics[V.on]) reveal();
    preload(V.at + 1);
    preload(V.at - 1);
  }

  function preload(off) {
    if (off < 0 || off >= S.feed.total) return;
    S.feed.load(off).then((it) => { if (it && !isVideo(it)) new Image().src = full(it.k); }).catch(() => {});
  }

  // The info panel: the date at once, the file and the camera once the app has read them.
  function describe(it) {
    const d = new Date(it.ts);
    const when = $('#viewer .when');
    when.textContent = cap(F.dayYear.format(d));
    when.append(make('span', null, ` · ${clock(d)}`));
    $('#viewer .where').textContent = isVideo(it) ? duration(it.dur || 0) : (it.w && it.h ? `${num(it.w)} × ${num(it.h)}` : '');
    $('#viewer .camera').textContent = '';
    const show = (x) => {
      if (S.feed.get(V.at) !== it) return;
      const size = it.w && it.h ? `${num(it.w)} × ${num(it.h)}` : '';
      $('#viewer .where').textContent = [x.album, x.name, isVideo(it) ? duration(it.dur || 0) : size, x.size ? bytes(x.size) : '']
        .filter(Boolean).join(' · ');
      $('#viewer .camera').textContent = cameraLine(x.camera);
    };
    if (V.details.has(it.k)) return show(V.details.get(it.k));
    askJSON('info', it.k).then((x) => { V.details.set(it.k, x); show(x); }).catch(() => {});
  }

  function viewerKey(key) {
    if (key === 'left' || key === 'right') {
      const to = V.at + (key === 'right' ? 1 : -1);
      if (to < 0 || to >= S.feed.total) return toast(to < 0 ? 'C’est la première.' : 'C’est la dernière.');
      V.at = to;
      return showItem();
    }
    if (key === 'ok') {
      if (V.video) return playPause();
      V.info = !V.info;
    } else if (key === 'down') V.info = true;
    else if (key === 'up') V.info = false;
    viewerEl.classList.toggle('info', V.info);
  }

  function playPause() {
    if (!V.video) return;
    if (videoEl.paused || videoEl.ended) {
      videoEl.play().catch(() => {});
      V.info = false;
    } else {
      videoEl.pause();
      V.info = true;
    }
    viewerEl.classList.toggle('info', V.info);
  }

  videoEl.addEventListener('pause', () => viewerEl.classList.add('paused'));
  videoEl.addEventListener('play', () => viewerEl.classList.remove('paused'));
  videoEl.addEventListener('ended', () => { viewerEl.classList.add('paused'); V.info = true; viewerEl.classList.add('info'); });
  videoEl.addEventListener('timeupdate', () => {
    const d = videoEl.duration || 0;
    $('#viewer .bar .time').textContent = duration(videoEl.currentTime * 1000);
    $('#viewer .bar .total').textContent = duration(d * 1000);
    $('#viewer .bar .track i').style.transform = `scaleX(${d ? videoEl.currentTime / d : 0})`;
  });
  videoEl.addEventListener('error', () => { if (view === 'viewer' && V.video) toast('Cette vidéo ne peut pas être lue ici.'); });

  function viewerJump(dir) {
    if (V.video) {
      videoEl.currentTime = Math.max(0, Math.min((videoEl.duration || 0) - 0.5, videoEl.currentTime + dir * 10));
      return;
    }
    viewerKey(dir > 0 ? 'right' : 'left');
  }

  function closeViewer() {
    V.token++;
    stopVideo();
    S.at = V.at;
    setView('set');
    setZone('grid');
    paintSet(true);
    zoomOut(stage, rectOf('.cell.on'));
  }

  // ---- Slideshow ----
  const showEl = $('#show'), slides = [...showEl.querySelectorAll('.slide')], dateEl = $('#show .date');
  const SHOW_FOR = 7000; // each photo, before the next one starts to come in (1.8 s)
  const SH = { feed: null, at: 0, on: 0, token: 0, timer: 0, paused: false, from: 'shelf', dateTimer: 0 };

  function startShow(feed, at, from) {
    stopVideo();
    Object.assign(SH, { feed, at, from, paused: false });
    showEl.classList.remove('paused');
    slides.forEach((s) => { s.className = 'slide'; s.textContent = ''; });
    dateEl.classList.remove('shown');
    setView('show');
    slide(0);
  }

  const rand = (a, b) => a + Math.random() * (b - a);

  async function slide(step) {
    const token = ++SH.token;
    clearTimeout(SH.timer);
    const feed = SH.feed;
    let off = SH.at, it, tries = 0;
    try {
      if (!feed.total) await feed.load(0);
      if (!feed.total) return stopShow();
      do { // videos stay out of the slideshow
        if (step || tries) off = (off + (step || 1) + feed.total) % feed.total;
        it = await feed.load(off);
        tries++;
      } while (it && isVideo(it) && tries < 60);
    } catch { return; }
    if (token !== SH.token || !it || isVideo(it)) return;
    SH.at = off;
    const img = new Image();
    img.decoding = 'async';
    img.alt = '';
    img.className = 'front';
    img.src = slideSrc(it);
    try { await img.decode(); } catch {
      if (token === SH.token) SH.timer = setTimeout(() => slide(step || 1), 400); // a file that went away
      return;
    }
    if (token !== SH.token) return;
    const layer = slides[1 - SH.on];
    layer.className = 'slide';
    layer.textContent = '';
    if (ratioOf(it) < 1.2) { // upright or square: the whole photo, on a blur of itself
      layer.classList.add('tall');
      const back = make('img', 'back');
      back.alt = '';
      back.src = thumb(it.k);
      layer.append(back);
    }
    layer.append(img);
    const out = Math.random() < 0.35; // now and then the drift pulls back instead of in
    const near = rand(1.04, 1.06), far = rand(1.11, 1.15), a = out ? far : near, b = out ? near : far;
    // scale(s) translate(x%): the photo overhangs the screen by (s - 1) / 2 on each side, so x stays within it
    const room = (k) => Math.max(0, ((k - 1) / (2 * k)) * 100 - 0.1);
    layer.style.setProperty('--s0', a);
    layer.style.setProperty('--s1', b);
    layer.style.setProperty('--x0', `${rand(-room(a), room(a)).toFixed(2)}%`);
    layer.style.setProperty('--y0', `${rand(-room(a), room(a)).toFixed(2)}%`);
    layer.style.setProperty('--x1', `${rand(-room(b), room(b)).toFixed(2)}%`);
    layer.style.setProperty('--y1', `${rand(-room(b), room(b)).toFixed(2)}%`);
    layer.style.setProperty('--life', `${SHOW_FOR + 3600}ms`);
    void layer.offsetWidth;
    layer.classList.add('drift', 'shown');
    slides[SH.on].classList.remove('shown');
    SH.on = 1 - SH.on;
    clearTimeout(SH.dateTimer);
    dateEl.classList.remove('shown');
    SH.dateTimer = setTimeout(() => { dateEl.textContent = cap(F.date.format(new Date(it.ts))); dateEl.classList.add('shown'); }, 900);
    if (!SH.paused) SH.timer = setTimeout(() => slide(1), SHOW_FOR);
    feed.load((off + 1) % feed.total).then((n) => { if (n && !isVideo(n)) new Image().src = slideSrc(n); }).catch(() => {});
  }

  function showPause() {
    SH.paused = !SH.paused;
    showEl.classList.toggle('paused', SH.paused);
    $('#show .state').textContent = SH.paused ? 'En pause' : '';
    clearTimeout(SH.timer);
    if (!SH.paused) SH.timer = setTimeout(() => slide(1), 1500);
  }
  function showHold() { clearTimeout(SH.timer); }
  function showResume() { if (!SH.paused) { clearTimeout(SH.timer); SH.timer = setTimeout(() => slide(1), SHOW_FOR); } }

  function stopShow() {
    SH.token++;
    clearTimeout(SH.timer);
    clearTimeout(SH.dateTimer);
    slides.forEach((s) => { s.className = 'slide'; s.textContent = ''; });
    if (SH.from === 'intent') { // opened for the slideshow alone (an idle screen): Back gives the box back
      setView(lib && lib.count ? 'shelf' : 'loading');
      return false;
    }
    if (SH.from === 'viewer' && S && SH.feed === S.feed) { openViewer(SH.at); return true; }
    if (SH.from === 'set' && S && SH.feed === S.feed) { S.at = SH.at; setView('set'); setZone('grid'); paintSet(true); return true; }
    setView(lib && lib.count ? 'shelf' : 'empty');
    if (stale) buildShelf(); else paintShelf();
    return true;
  }

  function showKey(key) {
    if (key === 'left') slide(-1);
    else if (key === 'right') slide(1);
    else if (key === 'ok') showPause();
  }

  // ---- Keys ----
  const KEYS = { ArrowLeft: 'left', ArrowRight: 'right', ArrowUp: 'up', ArrowDown: 'down', Enter: 'ok' };
  addEventListener('keydown', (e) => {
    const key = KEYS[e.key];
    if (!key) {
      if (e.key === 'Escape' || e.key === 'Backspace') { // a desktop browser; on the box Back comes from the app
        e.preventDefault();
        if (!window.photosBack() && P.leave) P.leave();
      }
      return;
    }
    e.preventDefault();
    if (key === 'ok' && e.repeat) return;
    switch (view) {
      case 'gate': gateKey(key); break;
      case 'shelf': shelfKey(key); break;
      case 'set': setKey(key); break;
      case 'viewer': viewerKey(key); break;
      case 'show': showKey(key); break;
    }
  });

  window.photosBack = () => {
    switch (view) {
      case 'show': return stopShow();
      case 'viewer':
        if (V.info && !V.video) { V.info = false; viewerEl.classList.remove('info'); return true; }
        closeViewer();
        return true;
      case 'set':
        S = null;
        setView('shelf');
        setZone('cards');
        if (stale) buildShelf(); else paintShelf();
        zoomOut($('#set'), rectOf('.card.on .prints'));
        setTimeout(() => { if (!S) rowsEl.textContent = ''; }, 400);
        return true;
      case 'shelf':
        if (zone === 'cards' && shelfAt[tab] > 0) { shelfAt[tab] = 0; paintShelf(); return true; }
        if (zone === 'tabs') { setZone('cards'); shelfAt[tab] = 0; paintShelf(); return true; }
        return false;
      default:
        return false;
    }
  };

  // Play (Start): a slideshow from what is focused, or pause and play.
  window.photosPlay = () => {
    switch (view) {
      case 'shelf': {
        const c = cards[shelfAt[tab]];
        if (zone === 'tabs' || !c) return startShow(new Feed('souvenirs'), 0, 'shelf');
        return startShow(new Feed(c.key, c.n), 0, 'shelf');
      }
      case 'set': return startShow(S.feed, zone === 'grid' ? S.at : 0, 'set');
      case 'viewer': return V.video ? playPause() : startShow(S.feed, V.at, 'viewer');
      case 'show': return showPause();
    }
  };

  window.photosJump = (dir) => {
    if (view === 'shelf') shelfJump(dir);
    else if (view === 'set') setJump(dir);
    else if (view === 'viewer') viewerJump(dir);
    else if (view === 'show') slide(dir);
  };

  window.photosInfo = () => {
    if (view === 'viewer') { V.info = !V.info; viewerEl.classList.toggle('info', V.info); }
  };

  addEventListener('resize', () => {
    if (lib && lib.count) buildShelf();
    if (S) { layout(); if (view === 'set') paintSet(true); }
  });

  load();
}
