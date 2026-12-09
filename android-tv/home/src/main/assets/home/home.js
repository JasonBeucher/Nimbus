'use strict';
// Accueil Nimbus. HomeActivity provides window.Home (apps, artwork, Nimbus's films, opening apps); this page
// draws the screen, the dock and the rows of apps, and moves the focus with the remote: left/right along a row,
// up into Nimbus's films, down to the other apps, OK to open, Back to come home, Menu to pin.

(function start() {
  if (window.Home) return main(window.Home);
  // Outside the app (a desktop browser, while designing): ?dev=<file> loads a stand-in bridge first.
  const dev = new URLSearchParams(location.search).get('dev');
  if (!dev) return;
  const s = document.createElement('script');
  s.src = dev;
  s.onload = () => main(window.Home);
  document.head.append(s);
})();

function main(H) {
  const BASE = H.nimbusUrl();
  const OWNTUBE_PAIR = 'https://owntube.spookiss.fr'; // shown in the pairing message
  const NIMBUS = 'fr.spookiss.nimbus';
  const SETTINGS = '#settings';
  const PANEL = '#panel'; // the phone's own screen, turned off or on through panel/PanelDaemon
  const OWNTUBE = 'tube.own.tv'; // its tile shows the recommended videos, once paired
  // YouTube clients made for a TV remote. The phone apps (YouTube, ReVanced, Vanced) cannot be driven with one.
  const YOUTUBE_TV = ['org.smarttube.stable', 'org.smarttube.beta', 'com.teamsmart.videomanager.tv',
    'com.liskovsoft.smarttubetv.beta', 'com.liskovsoft.smarttubetv',
    'com.google.android.youtube.tv'];
  // The dock until the user pins otherwise: whichever of these are installed, in this order.
  const CONSOLE = 'fr.spookiss.nimbus.console'; // games and emulators (android-tv/console)
  const FIRST_DOCK = [NIMBUS, 'tube.own.tv', ...YOUTUBE_TV, CONSOLE, SETTINGS, PANEL];
  const ROTATE_MS = 9000; // Nimbus's films turn by themselves while nobody touches the remote...
  const HOLD_RESUME_MS = 45000; // ...but what you were watching stays in front this long first

  const $ = (s, el = document) => el.querySelector(s);
  const body = document.body;
  const dockRow = $('#dock .row');
  const grid = $('#all .grid');
  const shelf = $('#shelf');
  const arts = [...document.querySelectorAll('#sky .art')];

  // ---- The bridge's asynchronous answers ----
  let seq = 0;
  const waiting = new Map();
  window.homeReply = (id, ok, text) => {
    const w = waiting.get(id);
    if (!w) return;
    waiting.delete(id);
    ok ? w.resolve(text) : w.reject(new Error(text));
  };
  const ask = (method, ...args) => new Promise((resolve, reject) => {
    const id = ++seq;
    waiting.set(id, { resolve, reject });
    H[method](id, ...args);
  });

  // ---- Apps, their artwork and colour ----
  let apps = []; // [{pkg, label, tv}]
  const artCache = new Map();
  function art(pkg) {
    if (pkg === PANEL && !artCache.has(pkg)) artCache.set(pkg, colourOf({ kind: 'tile', src: panelArt() }));
    if (!artCache.has(pkg)) artCache.set(pkg, ask('art', pkg).then(JSON.parse).then(colourOf).catch(() => null));
    return artCache.get(pkg);
  }
  // The app's own colour (the average of its artwork, leaning to saturated pixels), and a wash of it for the
  // screen behind: the artwork drawn at 16×9, which stretched to the screen keeps no legible shape.
  function colourOf(a) {
    return new Promise((resolve) => {
      const img = new Image();
      img.onload = () => {
        const c = document.createElement('canvas');
        c.width = c.height = 24;
        const g = c.getContext('2d');
        g.drawImage(img, 0, 0, 24, 24);
        let d;
        try { d = g.getImageData(0, 0, 24, 24).data; } catch { return resolve({ ...a, colour: '90, 100, 140' }); }
        let r = 0, gr = 0, b = 0, n = 0;
        for (let i = 0; i < d.length; i += 4) {
          if (d[i + 3] < 128) continue;
          const w = 1 + (Math.max(d[i], d[i + 1], d[i + 2]) - Math.min(d[i], d[i + 1], d[i + 2])) / 24;
          r += d[i] * w; gr += d[i + 1] * w; b += d[i + 2] * w; n += w;
        }
        a.colour = n ? [r / n, gr / n, b / n].map(Math.round).join(', ') : '90, 100, 140';
        const w = document.createElement('canvas');
        w.width = 16; w.height = 9;
        const wg = w.getContext('2d');
        wg.fillStyle = `rgb(${a.colour})`;
        wg.fillRect(0, 0, 16, 9);
        if (a.kind === 'icon') wg.drawImage(img, 5, 1, 7, 7);
        else wg.drawImage(img, 0, 0, 16, 9);
        a.wash = w.toDataURL('image/png');
        resolve(a);
      };
      img.onerror = () => resolve({ ...a, colour: '90, 100, 140' });
      img.src = a.src;
    });
  }
  const label = (pkg) => pkg === SETTINGS ? 'Réglages' : pkg === PANEL ? 'Écran du téléphone'
    : apps.find((a) => a.pkg === pkg)?.label || pkg;

  // The tile of the phone's screen: a phone, dark, with a crescent moon on it.
  function panelArt() {
    const c = document.createElement('canvas');
    c.width = 500; c.height = 300;
    const g = c.getContext('2d');
    const bg = g.createLinearGradient(0, 0, 500, 300);
    bg.addColorStop(0, '#2a3354'); bg.addColorStop(1, '#121729');
    g.fillStyle = bg; g.fillRect(0, 0, 500, 300);
    g.strokeStyle = '#f6f7fb'; g.lineWidth = 9;
    g.beginPath(); g.roundRect(196, 58, 108, 184, 20); g.stroke();
    g.fillStyle = '#f6f7fb';
    g.beginPath(); g.arc(250, 150, 30, 0, Math.PI * 2); g.fill();
    g.fillStyle = '#1d2440';
    g.beginPath(); g.arc(264, 138, 28, 0, Math.PI * 2); g.fill();
    return c.toDataURL('image/png');
  }

  function readApps() {
    try { apps = JSON.parse(H.apps()); } catch { apps = []; }
  }
  function savedPins() {
    try { return JSON.parse(localStorage.getItem('home.pins')); } catch { return null; }
  }
  function pins() {
    const have = new Set(apps.map((a) => a.pkg).concat(SETTINGS, PANEL));
    return (savedPins() || FIRST_DOCK).filter((p) => have.has(p));
  }

  // ---- Tiles ----
  // A phone can hold hundreds of apps: a row's artwork is only asked for once its tiles come near the screen,
  // or their hundreds of images would hold up the first screen for many seconds.
  const lazy = new IntersectionObserver((seen) => {
    for (const e of seen) if (e.isIntersecting) { lazy.unobserve(e.target); dress(e.target); }
  }, { rootMargin: '30% 0px' });

  function tile(pkg, later) {
    const t = document.createElement('button');
    t.className = 'tile';
    t.dataset.pkg = pkg;
    t.tabIndex = -1;
    const name = label(pkg);
    t.innerHTML = `<span class="face"><span class="initial"></span></span><span class="name"></span>`;
    $('.initial', t).textContent = name.slice(0, 1).toUpperCase();
    $('.name', t).textContent = name;
    if (later) lazy.observe(t);
    else dress(t);
    return t;
  }

  function dress(t) {
    art(t.dataset.pkg).then((a) => {
      if (!a) return;
      const face = $('.face', t);
      face.classList.toggle('icon', a.kind === 'icon');
      face.style.setProperty('--tc', a.colour);
      const img = new Image();
      img.alt = '';
      img.src = a.src;
      face.replaceChildren(img);
    });
  }

  let dock = []; // pinned apps, the top row
  let others = []; // every other app, in the rows below
  function drawDock() {
    const keep = dock[di];
    dock = pins();
    dockRow.replaceChildren(...dock.map((p) => tile(p)));
    di = Math.max(0, dock.indexOf(keep));
  }
  function drawGrid() {
    const pinned = new Set(dock);
    // TV apps first (they declare a TV entry): on a box, those are the ones a remote can drive.
    others = apps.filter((a) => !pinned.has(a.pkg)).sort((x, y) => Number(y.tv) - Number(x.tv));
    grid.replaceChildren(...others.map((a) => tile(a.pkg, true)));
    gi = Math.min(gi, Math.max(0, others.length - 1));
  }

  // ---- Nimbus's films ----
  let films = null; // {items, error} once asked
  let filmsAt = 0;
  let fi = 0; // the film shown
  async function loadFilms() {
    filmsAt = Date.now();
    try {
      const home = JSON.parse(await ask('get', BASE + '/api/home'));
      const going = (home.rows || []).find((r) => r.style === 'continue')?.items
        ?.find((i) => i.progress > 0 && i.progress < 0.95);
      const hero = (home.hero || []).filter((i) => i.key !== going?.key);
      films = { items: [...(going ? [{ ...going, resume: true }] : []), ...hero].slice(0, 9), error: null };
    } catch (e) {
      films = { items: [], error: e.message };
    }
    if (dock[di] === NIMBUS) { fi = Math.min(fi, Math.max(0, films.items.length - 1)); paint(); }
  }
  const left = (min) => {
    if (!(min > 0)) return '';
    const h = Math.floor(min / 60), m = Math.round(min % 60);
    return h ? `${h} h ${String(m).padStart(2, '0')} restantes` : `${m} min restantes`;
  };

  // ---- The screen behind ----
  let artShown = 0; // which of the two <img> layers is on top
  let skySrc = '';
  function sky(src, fallback) {
    if (src === skySrc) return;
    skySrc = src;
    const next = arts[1 - artShown], prev = arts[artShown];
    if (!src) {
      prev.classList.remove('shown');
      return;
    }
    const img = new Image();
    img.onload = () => {
      if (skySrc !== src) return; // the focus moved on meanwhile
      next.src = src;
      next.classList.remove('shown');
      void next.offsetWidth; // restart the slow settle from scale(1.04)
      next.classList.add('shown');
      prev.classList.remove('shown');
      artShown = 1 - artShown;
    };
    img.onerror = () => { if (fallback && skySrc === src) { skySrc = ''; sky(fallback); } };
    img.src = src;
  }

  // ---- The shelf: what the focused app shows ----
  const PLAY = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M7 4.8v14.4a1 1 0 0 0 1.5.86l11.6-7.2a1 1 0 0 0 0-1.72L8.5 3.94A1 1 0 0 0 7 4.8Z" fill="currentColor"/></svg>';
  let painted = '';
  function text(key, fill) { // swap the words with a short fade, only when they change
    if (painted === key) return;
    painted = key;
    shelf.classList.add('swap');
    clearTimeout(text.t);
    text.t = setTimeout(() => { fill(); shelf.classList.remove('swap'); dropMark(); }, 170);
  }
  // Opened, the title sits right above the details: how far it drops depends on how tall the details are.
  function dropMark() {
    const mark = $('.mark'), details = $('.details');
    const gap = innerHeight * 0.025;
    const drop = details.offsetTop - gap - (mark.offsetTop + mark.offsetHeight);
    mark.style.setProperty('--mark-drop', `${Math.max(0, drop)}px`);
  }

  // The slides an app shows full screen: Nimbus's films, or the videos OwnTube recommends to the user.
  function slides(pkg = dock[di]) {
    if (pkg === NIMBUS) return films?.items || [];
    if (pkg === OWNTUBE) return tube?.videos || [];
    return [];
  }

  // Each paint gets a number; an app's artwork that arrives after a newer paint (the films loaded meanwhile,
  // the focus moved on) is dropped instead of covering the screen that is now right.
  let paintSeq = 0;
  function paint() {
    paintSeq++;
    if (zone === 'all') return;
    const pkg = dock[di];
    if (!pkg) return;
    const list = slides(pkg);
    body.dataset.more = list.length ? '1' : '';
    if (pkg === OWNTUBE) return paintTube();
    if (list.length) return paintFilm(list[fi]);
    if (pkg === PANEL) return paintPanel();
    paintApp(pkg);
  }

  function paintFilm(f) {
    body.dataset.sky = 'film';
    sky(BASE + (f.art || f.still || f.thumb || ''));
    text(`film:${f.key}:${f.resume}`, () => {
      const logo = $('.logo');
      logo.removeAttribute('src');
      $('.title').textContent = f.title;
      if (f.logo) {
        logo.onload = () => { $('.title').textContent = ''; dropMark(); };
        logo.onerror = () => logo.removeAttribute('src');
        logo.src = BASE + f.logo;
      }
      const meta = f.resume
        ? [f.subtitle, left(f.remaining)].filter(Boolean)
        : [f.year, (f.genres || []).slice(0, 2).join(', '), f.rating].filter(Boolean);
      $('.meta').textContent = meta.join(' · ');
      $('.progress').hidden = !f.resume;
      $('.progress span').style.width = `${Math.round((f.progress || 0) * 100)}%`;
      $('.summary').textContent = f.summary || '';
      $('.code').textContent = '';
      $('#action').innerHTML = f.resume ? `${PLAY}Reprendre` : 'Voir la fiche';
    });
    pager(films.items.length, fi);
  }

  async function paintApp(pkg) {
    const me = paintSeq;
    const offline = pkg === NIMBUS && films?.error;
    body.dataset.sky = offline ? 'offline' : 'app';
    sky('');
    pager(0, 0);
    text(`app:${pkg}:${offline ? 'off' : films ? 'on' : 'wait'}`, () => {
      $('.logo').removeAttribute('src');
      $('.title').textContent = offline ? 'Nimbus ne répond pas' : label(pkg);
      $('.meta').textContent = '';
      $('.progress').hidden = true;
      $('.summary').textContent = offline
        ? 'À la maison, vérifie que le serveur tourne ; ailleurs, active le VPN WireGuard de la Freebox.'
        : '';
      $('#action').innerHTML = offline ? 'Réessayer' : '';
      $('.code').textContent = '';
    });
    const a = await art(pkg);
    if (me !== paintSeq || dock[di] !== pkg || zone === 'all') return;
    sky(a?.wash || '');
    const plate = $('.plate');
    plate.classList.toggle('icon', a?.kind === 'icon');
    if (a?.src) $('img', plate).src = a.src;
    else $('img', plate).removeAttribute('src');
    body.style.setProperty('--c', a?.colour || '90, 100, 140');
  }

  // ---- OwnTube: the videos recommended to the user's account, one at a time full screen, once paired ----
  let tube = null; // {videos, error} once asked
  let tubeAt = 0;
  let pairing = null; // {userCode, deviceCode} while waiting for the user to approve
  const trpc = (procedure, input) => ask('owntube', procedure, JSON.stringify({ json: input ?? null }))
    .then((text) => JSON.parse(text).result.data.json);
  // Invidious hands the 320 px thumbnail; the screen wants the large one, which most videos have.
  const bigThumb = (url) => url.replace(/\/(mq|hq|sd)default\.jpg/, '/maxresdefault.jpg');
  const length = (s) => !(s > 0) ? '' : Math.floor(s / 3600)
    ? `${Math.floor(s / 3600)} h ${String(Math.floor(s / 60) % 60).padStart(2, '0')}`
    : `${Math.floor(s / 60)} min`;

  async function loadTube() {
    tubeAt = Date.now();
    if (!H.owntubePaired()) { tube = null; if (dock[di] === OWNTUBE) paint(); return; }
    try {
      const feed = await trpc('feed.home', { pageSize: 24 });
      // Only what OwnTube recommends to this account (each carries its reason): the feed also appends a tail of
      // plain trending videos, which are nobody's recommendation.
      const mine = (feed.videos || []).filter((v) => v.recommendationReason && v.thumbnailUrl && !v.isUpcoming);
      tube = { videos: mine.slice(0, 10), error: null };
    } catch (e) {
      tube = { videos: [], error: e.message };
    }
    if (dock[di] === OWNTUBE) { fi = Math.min(fi, Math.max(0, tube.videos.length - 1)); painted = ''; paint(); }
  }

  function paintTube() {
    if (!H.owntubePaired()) return paintPairing();
    if (!tube) {
      if (Date.now() - tubeAt > 5000) loadTube();
      return paintApp(OWNTUBE);
    }
    if (tube.error || !tube.videos.length) {
      body.dataset.sky = 'offline';
      sky('');
      pager(0, 0);
      text(`tube:err:${tube.error}`, () => {
        $('.logo').removeAttribute('src');
        $('.title').textContent = tube.error ? 'OwnTube ne répond pas' : 'Pas encore de recommandations';
        $('.meta').textContent = '';
        $('.progress').hidden = true;
        $('.summary').textContent = tube.error
          ? 'À la maison, vérifie que le serveur tourne ; ailleurs, active le VPN WireGuard de la Freebox.'
          : 'Regarde quelques vidéos dans OwnTube : ses recommandations apparaîtront ici.';
        $('.code').textContent = '';
        $('#action').innerHTML = '';
      });
      return;
    }
    const v = tube.videos[fi];
    body.dataset.sky = 'video';
    sky(bigThumb(v.thumbnailUrl), v.thumbnailUrl);
    text(`video:${v.videoId}`, () => {
      $('.logo').removeAttribute('src');
      $('.title').textContent = v.title;
      $('.meta').textContent = [v.channelName, v.isLive ? 'En direct' : length(v.durationSeconds)].filter(Boolean).join(' · ');
      $('.progress').hidden = true;
      $('.summary').textContent = '';
      $('.code').textContent = '';
      $('#action').innerHTML = `${PLAY}Regarder`;
    });
    pager(tube.videos.length, fi);
  }

  // Not paired yet: ask OwnTube for a code, show it, and wait while the user approves it from a signed-in device.
  async function paintPairing() {
    body.dataset.sky = 'pair';
    sky('');
    pager(0, 0);
    if (!pairing) {
      try {
        const p = await trpc('auth.startDevicePairing');
        pairing = { userCode: p.userCode, deviceCode: p.deviceCode, until: p.expiresAt };
      } catch {
        pairing = { error: true };
      }
      if (dock[di] === OWNTUBE) { painted = ''; paint(); }
      return;
    }
    text(`pair:${pairing.userCode || 'err'}`, () => {
      $('.logo').removeAttribute('src');
      $('.title').textContent = 'Tes vidéos OwnTube ici';
      $('.meta').textContent = '';
      $('.progress').hidden = true;
      $('.summary').textContent = pairing.error
        ? 'OwnTube ne répond pas : impossible d’obtenir un code pour l’instant.'
        : `Sur ton téléphone ou ton PC, connecté à OwnTube, ouvre ${new URL(OWNTUBE_PAIR).host}/tv/pair et entre ce code :`;
      $('.code').textContent = pairing.error ? '' : pairing.userCode;
      $('#action').innerHTML = '';
    });
    clearTimeout(paintPairing.t);
    if (!pairing.error) paintPairing.t = setTimeout(pollPairing, 3000);
  }
  async function pollPairing() {
    if (dock[di] !== OWNTUBE || zone === 'all' || !pairing?.deviceCode) return;
    try {
      const r = await trpc('auth.pollDevicePairing', { userCode: pairing.userCode, deviceCode: pairing.deviceCode });
      if (r.status === 'approved') { pairing = null; toast('OwnTube est associé à l’accueil'); return loadTube(); }
      if (r.status === 'expired') { pairing = null; return paint(); }
    } catch { /* try again in a moment */ }
    paintPairing.t = setTimeout(pollPairing, 3000);
  }

  // ---- The phone's own screen ----
  let panelState = null; // the service's last answer ("off tv", "on notv"…) or 'absent'
  async function askPanel(cmd) {
    try { panelState = await ask('panel', cmd); } catch { panelState = 'absent'; }
    if (dock[di] === PANEL && zone !== 'all') { painted = ''; paint(); }
  }
  function paintPanel() {
    body.dataset.sky = 'panel';
    pager(0, 0);
    const [lit, where] = (panelState || '').split(' ');
    const words = panelState === null ? ['', '']
      : panelState === 'absent' ? ['Le service qui l’éteint n’est pas lancé : après un redémarrage du téléphone, branche-le au PC et lance android-tv/home/panel/install.sh.', '']
      : where !== 'tv' ? ['Aucune TV n’est branchée : l’écran du téléphone reste allumé.', '']
      : lit === 'off' ? ['Éteint : seule la TV affiche l’image. Il se rallume si tu débranches la TV.', 'Rallumer l’écran']
      : ['Allumé en même temps que la TV.', 'Éteindre l’écran'];
    text(`panel:${panelState}`, () => {
      $('.logo').removeAttribute('src');
      $('.title').textContent = 'Écran du téléphone';
      $('.meta').textContent = '';
      $('.progress').hidden = true;
      $('.summary').textContent = words[0];
      $('.code').textContent = '';
      $('#action').innerHTML = words[1];
    });
    if (panelState === null) askPanel('status');
    sky(''); // the plain night: a phone's outline blown up would only be a ghost
  }
  function togglePanel() {
    const [lit, where] = (panelState || '').split(' ');
    if (where !== 'tv') return askPanel('status');
    askPanel(lit === 'off' ? 'on' : 'off');
  }

  function pager(n, on) {
    const p = $('.pager');
    if (p.children.length !== n) p.replaceChildren(...Array.from({ length: n }, () => document.createElement('i')));
    [...p.children].forEach((i, k) => i.classList.toggle('on', k === on));
  }

  // ---- Focus ----
  let zone = 'dock'; // dock | shelf | all
  let di = 0; // focused dock tile
  let gi = 0; // focused tile among the other apps
  let tipped = false;

  function setZone(z) {
    zone = z;
    body.dataset.zone = z;
    if (z === 'all' && !tipped) {
      tipped = true;
      toast('Menu : épingler une appli dans la rangée du haut');
    }
    if (z !== 'all') paint();
    show();
  }

  // Down in the rows: the screen scrolls so the dock sits at the top; past the second row, the focused row
  // stays in view.
  function stageShift() {
    if (zone !== 'all') return 0;
    const vh = innerHeight / 100;
    const t = grid.children[gi];
    const pitch = t ? t.offsetHeight + parseFloat(getComputedStyle(grid).rowGap || 0) : 0;
    return $('#dock').offsetTop - 9 * vh + Math.max(0, (t ? t.offsetTop : 0) - pitch);
  }

  function show() {
    document.querySelectorAll('.tile.on').forEach((t) => t.classList.remove('on'));
    $('#stage').style.transform = zone === 'all' ? `translateY(${-stageShift()}px)` : '';
    const d = dockRow.children[di];
    if (zone === 'dock' && d) {
      d.classList.add('on');
      d.focus({ preventScroll: true });
    }
    if (d) { // more pins than the screen holds: the row slides to keep the focused tile in view
      const room = innerWidth, edge = innerWidth * 0.048;
      const x = d.offsetLeft, w = d.offsetWidth;
      let shift = -(parseFloat(dockRow.dataset.x) || 0);
      if (x - shift + w > room - edge) shift = x + w - room + edge;
      if (x - shift < edge) shift = x - edge;
      shift = Math.max(0, shift);
      dockRow.dataset.x = String(-shift);
      dockRow.style.transform = `translateX(${-shift}px)`;
    }
    if (zone === 'all') {
      const g = grid.children[gi];
      g?.classList.add('on');
      g?.focus({ preventScroll: true });
    }
  }

  function moveDock(step) {
    const n = Math.min(dock.length - 1, Math.max(0, di + step));
    if (n === di) return;
    di = n;
    fi = 0;
    paint();
    show();
    rotate();
  }

  const COLUMNS = 6;
  function moveGrid(dx, dy) {
    const n = grid.children.length;
    if (dy < 0 && gi < COLUMNS) { // back up to the dock, in the same column
      di = Math.min(dock.length - 1, gi % COLUMNS);
      return setZone('dock');
    }
    let k = gi + dx + dy * COLUMNS;
    if (dx && Math.floor(k / COLUMNS) !== Math.floor(gi / COLUMNS)) return; // sideways stays on its row
    k = Math.min(n - 1, Math.max(0, k));
    if (k !== gi) { gi = k; show(); }
  }

  function moveFilm(step) {
    const n = slides().length;
    if (!n) return;
    fi = (fi + step + n) % n;
    paint();
    rotate();
  }

  // ---- Actions ----
  function open(pkg) {
    if (!pkg) return;
    if (pkg === NIMBUS && films?.error) { films = null; paint(); loadFilms(); return; }
    if (pkg === PANEL) return togglePanel();
    H.open(pkg);
  }
  function openFilm() {
    if (dock[di] === OWNTUBE) {
      const v = tube?.videos[fi];
      if (v) H.watch(v.videoId, v.title, v.channelName || '');
      return;
    }
    const f = films?.items[fi];
    if (f) H.nimbus(`#/${f.resume ? 'lecture' : 'titre'}/${f.key}`);
  }
  function toast(msg) {
    const t = $('#toast');
    t.textContent = msg;
    t.classList.add('shown');
    clearTimeout(toast.t);
    toast.t = setTimeout(() => t.classList.remove('shown'), 2800);
  }
  function togglePin(pkg) {
    if (!pkg) return;
    const list = pins();
    const on = list.includes(pkg);
    if (on && list.length === 1) return toast('Il faut garder au moins une appli dans la rangée du haut');
    localStorage.setItem('home.pins', JSON.stringify(on ? list.filter((p) => p !== pkg) : [...list, pkg]));
    drawDock();
    drawGrid();
    if (zone === 'dock') di = Math.min(di, dock.length - 1);
    show();
    paint();
    toast(on ? `${label(pkg)} retirée de la rangée du haut` : `${label(pkg)} ajoutée à la rangée du haut`);
  }

  // An app's slides (Nimbus's films, OwnTube's videos) turn by themselves while the focus rests on it.
  function rotate() {
    clearInterval(rotate.t);
    rotate.t = setInterval(() => {
      const list = slides();
      if (zone !== 'dock' || list.length < 2 || document.visibilityState !== 'visible') return;
      if (list[fi]?.resume && Date.now() - lastKey < HOLD_RESUME_MS) return;
      moveFilm(1);
    }, ROTATE_MS);
  }

  let lastKey = Date.now();
  addEventListener('keydown', (e) => {
    lastKey = Date.now();
    const k = e.key;
    const handled = ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Enter', ' ', 'Escape', 'ContextMenu'];
    if (!handled.includes(k)) return;
    e.preventDefault();
    if (k === 'Escape') return window.homeBack();
    if (k === 'ContextMenu') return window.homeMenu();
    const ok = (k === 'Enter' || k === ' ') && !e.repeat;
    if (zone === 'dock') {
      if (k === 'ArrowLeft') moveDock(-1);
      else if (k === 'ArrowRight') moveDock(1);
      else if (k === 'ArrowUp' && body.dataset.more === '1') setZone('shelf');
      else if (k === 'ArrowDown' && others.length) { gi = Math.min(di, others.length - 1); setZone('all'); }
      else if (ok) open(dock[di]);
    } else if (zone === 'shelf') {
      if (k === 'ArrowLeft') moveFilm(-1);
      else if (k === 'ArrowRight') moveFilm(1);
      else if (k === 'ArrowDown') setZone('dock');
      else if (ok) openFilm();
    } else if (zone === 'all') {
      if (k === 'ArrowLeft') moveGrid(-1, 0);
      else if (k === 'ArrowRight') moveGrid(1, 0);
      else if (k === 'ArrowUp') moveGrid(0, -1);
      else if (k === 'ArrowDown') moveGrid(0, 1);
      else if (ok) open(others[gi]?.pkg);
    }
  });

  // ---- Called by HomeActivity ----
  window.homeBack = () => {
    if (zone !== 'dock') return setZone('dock');
    if (di !== 0) moveDock(-di);
  };
  window.homeReset = () => { // the Home key while home shows: first tile, first film
    gi = 0;
    if (zone !== 'dock') setZone('dock');
    if (di !== 0) moveDock(-di);
    else if (fi !== 0) { fi = 0; paint(); }
  };
  window.homeMenu = () => {
    if (zone === 'all') togglePin(others[gi]?.pkg);
    else if (zone === 'dock') togglePin(dock[di]);
  };
  window.homeShown = () => { // back from an app: the film in progress first again, and it may have changed
    tick();
    panelState = null; // the TV or the service may have come and gone
    lastKey = Date.now();
    if (fi !== 0) { fi = 0; if (slides().length) paint(); }
    if (Date.now() - filmsAt > 30000) loadFilms();
    if (Date.now() - tubeAt > 120000) loadTube();
  };
  window.homeAppsChanged = () => {
    readApps();
    artCache.clear();
    drawDock();
    drawGrid();
    show();
    paint();
  };
  window.homeOpenFailed = (pkg) => toast(`Impossible d’ouvrir ${label(pkg)}`);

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

  // ---- Start ----
  // The screen and the clock first; the app list (hundreds of labels to read on a full phone) right after that
  // first frame, so the screen never waits on it.
  setZone('dock');
  loadFilms();
  loadTube();
  rotate();
  requestAnimationFrame(() => setTimeout(() => {
    readApps();
    drawDock();
    drawGrid();
    show();
    paint();
  }));
}
