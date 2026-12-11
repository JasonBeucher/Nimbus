'use strict';
// Accueil Nimbus. HomeActivity provides window.Home (apps, artwork, Nimbus's films, opening apps, the phone's
// controls); this page draws the screen, the dock and the rows of apps, and moves the focus with the remote:
// left/right along a row, up into Nimbus's films then to the profile (OK there opens the Control Center), down to
// the other apps, OK to open, Back to come home, Menu to pin.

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
  const OWNTUBE = 'tube.own.tv'; // its tile shows the recommended videos, once paired
  // YouTube clients made for a TV remote, the box's own first (android-tv/youtube: YouTube's TV interface without
  // its ads). The phone apps (YouTube, ReVanced, Vanced) cannot be driven with one.
  const YOUTUBE_TV = ['fr.spookiss.nimbus.youtube', 'org.smarttube.stable', 'org.smarttube.beta',
    'com.teamsmart.videomanager.tv', 'com.liskovsoft.smarttubetv.beta', 'com.liskovsoft.smarttubetv',
    'com.google.android.youtube.tv'];
  // The dock until the user pins otherwise: whichever of these are installed, in this order. Android's settings
  // and the phone's screen live in the Control Center (up to the profile), as on the Apple TV.
  const CONSOLE = 'fr.spookiss.nimbus.console'; // games and emulators (android-tv/console)
  const FIRST_DOCK = [NIMBUS, CONSOLE, 'tube.own.tv', ...YOUTUBE_TV];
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
    if (!artCache.has(pkg)) {
      artCache.set(pkg, OWN_TILES[pkg] ? colourOf({ kind: 'tile', src: ownTile(OWN_TILES[pkg]) })
        : ask('art', pkg).then(JSON.parse).then(colourOf).catch(() => null));
    }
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
  const label = (pkg) => apps.find((a) => a.pkg === pkg)?.label || pkg;

  // Our own apps' tiles, drawn here so they stay sharp at any size: the logo alone, white, on bright colours (every
  // other app shows its icon's logo on its own colours, see HomeActivity.artwork). Nimbus: its cloud-shaped "n" on
  // a deep blue. The Console: its controller on a pink, red and orange sweep, in the spirit of an arcade app on a TV.
  const OWN_TILES = {
    [NIMBUS]: {
      stops: ['#4c5fe0', '#2a2fa3', '#131657'], height: 0.44, box: [0.5, 28.5, 302, 228], // deep indigo
      path: 'M0.5 256.5V152C0.5 99 38.5 66.5 82 66.5Q97 66.5 110.5 71C129.5 42 161.5 28.5 196 28.5C256 28.5 302.5 75.5 302.5 144V256.5H238.5V145C238.5 110.5 217 90 189.5 90C170.5 90 158.5 97.5 147.5 109.5C137.5 121.5 124 126.5 109.5 124C83.5 119.5 64.5 134 64.5 158.5V256.5Z',
    },
    [CONSOLE]: {
      stops: ['#ff4fa0', '#ff3a4c', '#ff9b3d'], width: 0.46, box: [0, 18, 200, 100], evenodd: true,
      path: 'M50 18H150C180 18 197 44 199 78C201 106 182 118 165 109C153 103 145 91 131 89H69C55 91 47 103 35 109C18 118-1 106 1 78C3 44 20 18 50 18ZM45 42v12H33v13h12v12h13V67h12V54H58V42ZM139 42a8 8 0 1 0 0 16 8 8 0 0 0 0-16ZM157 58a8 8 0 1 0 0 16 8 8 0 0 0 0-16Z',
    },
  };
  function ownTile(t) {
    const W = 1000, H = 600;
    const c = document.createElement('canvas');
    c.width = W; c.height = H;
    const g = c.getContext('2d');
    const sweep = g.createLinearGradient(0, 0, W, H);
    t.stops.forEach((s, i) => sweep.addColorStop(i / (t.stops.length - 1), s));
    g.fillStyle = sweep;
    g.fillRect(0, 0, W, H);
    const light = g.createRadialGradient(W * 0.2, 0, 0, W * 0.2, 0, W * 0.75); // a soft light from the top left
    light.addColorStop(0, 'rgba(255, 255, 255, .3)');
    light.addColorStop(1, 'rgba(255, 255, 255, 0)');
    g.fillStyle = light;
    g.fillRect(0, 0, W, H);
    const [x, y, w, h] = t.box;
    const k = t.height ? H * t.height / h : W * t.width / w;
    g.shadowColor = 'rgba(30, 8, 40, .32)';
    g.shadowBlur = 36;
    g.shadowOffsetY = 14;
    g.translate((W - w * k) / 2 - x * k, (H - h * k) / 2 - y * k);
    g.scale(k, k);
    g.fillStyle = '#fff';
    g.fill(new Path2D(t.path), t.evenodd ? 'evenodd' : 'nonzero');
    return c.toDataURL('image/png');
  }

  function readApps() {
    try { apps = JSON.parse(H.apps()); } catch { apps = []; }
  }
  function savedPins() {
    try { return JSON.parse(localStorage.getItem('home.pins')); } catch { return null; }
  }
  function pins() {
    const have = new Set(apps.map((a) => a.pkg)); // the old #settings and #panel tiles drop out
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

  // The slides an app shows full screen: Nimbus's films, the videos OwnTube recommends to the user, the user's games.
  function slides(pkg = dock[di]) {
    if (pkg === NIMBUS) return films?.items || [];
    if (pkg === OWNTUBE) return tube?.videos || [];
    if (pkg === CONSOLE) return games || [];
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
    if (pkg === CONSOLE && list.length) return paintGame(list[fi]);
    if (list.length) return paintFilm(list[fi]);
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

  // ---- The Console: the user's games, last played first, those with a picture (a screen grab or a box cover) ----
  // The Console keeps the list and fetches the pictures (libretro-thumbnails); it tells when new ones are in.
  let games = null; // [{path, title, system_name, cover, capture, played}], null until read
  const gameKey = (g) => g ? `${g.path}|${g.capture || ''}|${g.cover || ''}` : '';
  function loadGames() {
    const was = gameKey(slides(CONSOLE)[fi]), had = (games || []).length;
    let all = [];
    try { all = JSON.parse(H.games()); } catch { all = []; }
    games = all.filter((g) => g.capture || g.cover).slice(0, 10);
    if (dock[di] !== CONSOLE || zone === 'all') return;
    fi = Math.min(fi, Math.max(0, games.length - 1));
    if (gameKey(games[fi]) !== was || !had !== !games.length) painted = ''; // a new picture for the game on screen
    paint();
  }
  const daysAgo = new Intl.RelativeTimeFormat('fr', { numeric: 'auto' });
  const dayOf = (ms) => new Date(ms).setHours(0, 0, 0, 0);
  function played(ms) { // joué aujourd’hui, hier, il y a 3 jours, le 2 décembre
    const days = Math.round((dayOf(Date.now()) - dayOf(ms)) / 864e5);
    return days < 7 ? `joué ${daysAgo.format(-days, 'day')}`
      : `joué le ${new Intl.DateTimeFormat('fr-FR', { day: 'numeric', month: 'long' }).format(ms)}`;
  }

  // What a game shows full screen: its screen grab behind (as it is when large enough for the TV; else as big crisp
  // pixels for the consoles drawn in pixels, a wash of its colours for the 3D ones, whose 512-pixel grabs cannot stay
  // sharp across a TV), and its box on the right. A game with no picture at all gets the backup picture shipped with
  // the home screen (fonds/console.jpg: Mario Kart: Double Dash!!'s Luigi Circuit artwork cropped to 16:9, kept out
  // of git as Nintendo's artwork).
  const BACKUP = 'fonds/console.jpg';
  const PIXEL_SYSTEMS = new Set(['nes', 'snes', 'gb', 'gbc', 'gba', 'md', 'sms', 'gg', 'pce', 'a2600']);
  const sizes = new Map(); // picture → Promise<{w, h}>, 0×0 when it does not load
  function sizeOf(src) {
    if (!sizes.has(src)) sizes.set(src, new Promise((done) => {
      const img = new Image();
      img.onload = () => done({ w: img.naturalWidth, h: img.naturalHeight });
      img.onerror = () => done({ w: 0, h: 0 });
      img.src = src;
    }));
    return sizes.get(src);
  }
  const fitsScreen = ({ w, h }) => w >= 1280 && w / h >= 1.3; // sharp enough on the TV, and landscape
  async function gameArt(g) {
    const cover = g.cover && (await sizeOf(g.cover));
    const box = cover && cover.w && cover.h > cover.w ? g.cover : ''; // a box cover stands taller than wide
    const grab = g.capture && (await sizeOf(g.capture));
    if (grab && grab.w) {
      if (fitsScreen(grab)) return { src: g.capture, box };
      return PIXEL_SYSTEMS.has(g.system) ? { src: g.capture, pixel: true, box } : { src: g.capture, blur: true, box };
    }
    if (box) return { src: g.cover, blur: true, box }; // no grab: the box's own colours behind it
    if (cover && cover.w && fitsScreen(cover)) return { src: g.cover };
    return { src: BACKUP };
  }
  // The box swaps with a short fade, not a jump, as the games turn.
  let boxSrc = '';
  function showBox(src) {
    const box = $('.box');
    if (src === boxSrc) { if (!showBox.t) box.classList.toggle('has', !!src); return; }
    boxSrc = src;
    box.classList.remove('has');
    clearTimeout(showBox.t);
    showBox.t = 0;
    if (!src) return;
    showBox.t = setTimeout(() => {
      showBox.t = 0;
      if (boxSrc !== src) return;
      box.style.backgroundImage = `url("${src}")`;
      box.classList.add('has');
    }, box.style.backgroundImage ? 220 : 0);
  }

  async function paintGame(g) {
    const me = paintSeq;
    body.dataset.sky = 'game';
    text(`game:${gameKey(g)}`, () => {
      $('.logo').removeAttribute('src');
      $('.title').textContent = g.title;
      $('.meta').textContent = [g.system_name, g.played ? played(g.played) : ''].filter(Boolean).join(' · ');
      $('.progress').hidden = true;
      $('.summary').textContent = '';
      $('.code').textContent = '';
      $('#action').innerHTML = `${PLAY}Jouer`;
    });
    pager(games.length, fi);
    const art = await gameArt(g);
    if (me !== paintSeq) return; // the focus moved on meanwhile
    body.dataset.blur = art.blur ? '1' : '';
    body.dataset.pixel = art.pixel ? '1' : '';
    sky(art.src);
    showBox(art.box || '');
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

  // ---- The Control Center: up to the profile, OK ----
  // The resolution, the sleep timer, the Wi-Fi's name and the phone's screen go through the box service (panel/PanelDaemon),
  // the controller's mode through steampad (console/steampad), both started over adb; Do Not Disturb, the sound
  // and Android's screens through HomeActivity.
  const cc = $('#cc');
  const ccItems = [...cc.querySelectorAll('.cc-item')];
  const ccCaption = $('.cc-caption', cc);
  const TIMERS = [15, 30, 60, 90, 120]; // minutes; OK steps through them, then off
  const STOPPED = 'Service de la box arrêté : relance panel/install.sh';
  let ci = 0; // focused item
  let controls = null; // {wifi, dnd, dndAllowed, sound, volume, muted} from HomeActivity
  let box = null; // the box service: {lit, tv, left, res, drawn, tvLines} or 'absent'
  let pad = null; // steampad: {mode: 'pad'|'desktop', count} or 'absent'
  let ssid = null; // the Wi-Fi's name ('' when not connected), null while unknown
  let timerEnd = 0, timerSet = 0; // when the timer's sleep comes (Date.now() ms), and the minutes asked for

  function setTop(t) {
    top = t;
    body.dataset.top = t;
    clearInterval(setTop.t);
    if (t === 'cc') {
      ci = 0;
      ccRefresh();
      setTop.t = setInterval(ccPaint, 1000); // the timer counts down while the panel is open
    }
    ccShow();
    show();
  }

  function ccRefresh() {
    try { controls = JSON.parse(H.controls()); } catch { controls = null; }
    ccPaint();
    askBox('status');
    askPad('status');
    ask('panel', 'wifi').then((name) => { ssid = name === '-' ? '' : name; }, () => { ssid = null; }).then(ccPaint);
  }
  async function askBox(cmd) {
    try {
      const [lit, where, left, res, drawn, tvLines] = (await ask('panel', cmd)).split(' ');
      box = {
        lit: lit === 'on', tv: where === 'tv', left: Number(left) || 0,
        res: res || null, drawn: Number(drawn) || 0, tvLines: Number(tvLines) || 0, // res: null from an older service
      };
      timerEnd = box.left ? Date.now() + box.left * 1000 : 0;
      if (!timerEnd) timerSet = 0;
    } catch {
      box = 'absent';
    }
    ccPaint();
  }
  async function askPad(cmd) {
    try {
      const [mode, count] = (await ask('pad', cmd)).split(' ');
      pad = { mode, count: Number(count) || 0 };
    } catch {
      pad = 'absent';
    }
    ccPaint();
  }

  const clockOf = (s) => { // 29:41, or 1:29:41 past an hour
    const h = Math.floor(s / 3600), m = String(Math.floor(s / 60) % 60), ss = String(s % 60).padStart(2, '0');
    return h ? `${h}:${m.padStart(2, '0')}:${ss}` : `${m}:${ss}`;
  };
  const timerLeft = () => timerEnd ? Math.max(0, Math.round((timerEnd - Date.now()) / 1000)) : 0;
  const lines = (h) => h >= 2160 ? '4K' : `${h}p`; // 2160 → 4K, 1440 → 1440p

  // Each control's second line and whether it is switched on (its icon blue), and whether its service is missing.
  function ccState(act) {
    const c = controls;
    switch (act) {
      case 'res': {
        if (box === 'absent') return { line: 'Service arrêté', idle: true };
        if (!box?.res) return { line: '' };
        const now = box.drawn || Number(box.res) || 0;
        return { line: box.res === 'auto' ? (now ? `Auto · ${lines(now)}` : 'Auto') : lines(Number(box.res)) };
      }
      case 'wifi': return !c ? {} : c.wifi === 'off' ? { line: 'Désactivé' } : c.wifi === 'idle' ? { line: 'Non connecté' }
        : { line: ssid || 'Connecté', on: true };
      case 'dnd': return { on: !!c?.dnd };
      case 'audio': {
        if (!c) return {};
        const out = c.sound.startsWith('bt:') ? c.sound.slice(3) : { tv: 'TV', headset: 'Casque', phone: 'Téléphone' }[c.sound];
        return { line: `${out} · ${c.muted ? 'muet' : `${c.volume} %`}` };
      }
      case 'timer': {
        const left = timerLeft();
        return left ? { name: clockOf(left), line: '', on: true, idle: box === 'absent' }
          : { name: 'Minuterie', line: 'Désactivée', idle: box === 'absent' };
      }
      case 'pads': return { on: pad?.mode === 'pad', idle: pad === 'absent' };
      case 'panel': return { on: !!box && box !== 'absent' && box.lit, idle: box === 'absent' };
      default: return {};
    }
  }

  // The name shown under a round control while it has the focus.
  function ccName(act) {
    switch (act) {
      case 'pads': return pad === 'absent' ? 'Manette : service arrêté' : !pad ? 'Manette'
        : pad.mode === 'pad' ? 'Manette : mode manette' : 'Manette : clavier et souris';
      case 'panel': return box === 'absent' ? 'Écran du téléphone : service arrêté' : !box ? 'Écran du téléphone'
        : !box.tv ? 'Écran du téléphone : allumé, pas de TV' : box.lit ? 'Écran du téléphone : allumé' : 'Écran du téléphone : éteint';
      case 'settings': return 'Réglages';
      case 'search': return 'Rechercher dans Nimbus';
      default: return '';
    }
  }

  function ccPaint() {
    for (const el of ccItems) {
      const st = ccState(el.dataset.act);
      const b = $('b', el), small = $('small', el);
      if (st.name !== undefined && b.textContent !== st.name) b.textContent = st.name;
      if (small && st.line !== undefined && small.textContent !== st.line) small.textContent = st.line;
      el.classList.toggle('active', !!st.on);
      el.classList.toggle('idle', !!st.idle);
    }
    const it = ccItems[ci];
    const name = top === 'cc' && it?.classList.contains('cc-round') ? ccName(it.dataset.act) : '';
    if (ccCaption.textContent !== name && name) ccCaption.textContent = name;
    if (name) { // centred under its control, but kept within the panel's width
      const half = ccCaption.offsetWidth / 2, grid = ccCaption.parentElement.clientWidth;
      const x = Math.min(Math.max(it.offsetLeft + it.offsetWidth / 2, half), grid - half);
      ccCaption.style.left = `${x}px`;
    }
    ccCaption.classList.toggle('shown', !!name);
  }
  function ccShow() {
    ccItems.forEach((el, k) => el.classList.toggle('on', top === 'cc' && k === ci));
    if (top === 'cc') ccItems[ci].focus({ preventScroll: true });
    ccPaint();
  }

  // Arrows go to the nearest control that way, as laid out (the big Resolution control spans two rows).
  function ccMove(dir) {
    const rect = (el) => ({ l: el.offsetLeft, t: el.offsetTop, r: el.offsetLeft + el.offsetWidth, b: el.offsetTop + el.offsetHeight });
    const a = rect(ccItems[ci]), ax = (a.l + a.r) / 2, ay = (a.t + a.b) / 2;
    let best = -1, score = Infinity;
    ccItems.forEach((el, k) => {
      if (k === ci) return;
      const b = rect(el), bx = (b.l + b.r) / 2, by = (b.t + b.b) / 2;
      const ahead = { right: b.l >= a.r - 2, left: b.r <= a.l + 2, down: b.t >= a.b - 2, up: b.b <= a.t + 2 }[dir];
      if (!ahead) return;
      const along = { right: b.l - a.r, left: a.l - b.r, down: b.t - a.b, up: a.t - b.b }[dir];
      const across = dir === 'left' || dir === 'right' ? Math.abs(by - ay) : Math.abs(bx - ax);
      if (along + 2 * across < score) { score = along + 2 * across; best = k; }
    });
    if (best >= 0) { ci = best; ccShow(); }
  }

  const minutes = (m) => m < 60 ? `${m} min` : m % 60 ? `${Math.floor(m / 60)} h ${m % 60}` : `${m / 60} h`;
  async function ccAct(act) {
    switch (act) {
      case 'res': {
        if (box === 'absent') return toast(STOPPED);
        if (!box) return;
        if (!box.res) return toast('Relance panel/install.sh : le service de la box ne connaît pas encore la résolution');
        // Automatic: the TV's own resolution (4K at most), each time one is plugged in. The others are forced.
        const auto = box.tvLines ? `Automatique (${lines(Math.min(box.tvLines, 2160))})` : 'Automatique';
        const items = [['auto', auto], ['2160', '4K'], ['1440', '1440p'], ['1080', '1080p']]
          .map(([act, text]) => ({ act, text, icon: act === box.res ? 'check' : 'none' }));
        const title = box.tvLines ? `Résolution · écran ${lines(box.tvLines)}` : 'Résolution · pas de TV';
        return showMenu(title, items, ccItems[ci], async (act) => {
          if (act === box.res) return;
          await askBox(`res ${act}`);
          if (box === 'absent') return toast(STOPPED);
          toast(act === 'auto' ? `Résolution automatique : ${lines(box.drawn)}` : `Image en ${lines(Number(act))}`);
        }, { beside: true, i: Math.max(0, items.findIndex((it) => it.icon === 'check')) });
      }
      case 'wifi': return H.system('wifi');
      case 'dnd': {
        const now = H.dnd(!controls?.dnd);
        if (now === 'denied') {
          toast('Autorise « Accueil Nimbus » dans la liste, puis reviens');
          return H.system('dnd');
        }
        if (controls) controls.dnd = now === 'on';
        toast(now === 'on' ? 'Ne pas déranger : plus de notifications sur la TV' : 'Ne pas déranger désactivé');
        return ccPaint();
      }
      case 'audio': return H.system('volume');
      case 'timer': {
        if (box === 'absent') return toast(STOPPED);
        const left = timerLeft() / 60;
        const from = timerSet || (left ? Math.ceil(left) : 0);
        const next = left ? TIMERS.find((m) => m > from) || 0 : TIMERS[0];
        timerSet = next;
        await askBox(`timer ${next}`);
        return toast(next ? `Veille dans ${minutes(next)}` : 'Minuterie désactivée');
      }
      case 'pads': {
        if (pad === 'absent') return toast('Service de la manette arrêté : relance steampad/install.sh');
        if (!pad) return;
        await askPad(pad.mode === 'pad' ? 'desktop' : 'pad');
        if (pad !== 'absent') toast(pad.mode === 'pad' ? 'Manette en mode manette' : 'Manette en clavier et souris : la croix et A pilotent toujours l’accueil');
        return;
      }
      case 'panel':
        if (box === 'absent') return toast(STOPPED);
        if (!box) return;
        if (!box.tv) return toast('Aucune TV branchée : l’écran du téléphone reste allumé');
        return askBox(box.lit ? 'off' : 'on');
      case 'settings': return H.system('settings');
      case 'search': return H.nimbus('#/recherche');
    }
  }

  function pager(n, on) {
    const p = $('.pager');
    if (p.children.length !== n) p.replaceChildren(...Array.from({ length: n }, () => document.createElement('i')));
    [...p.children].forEach((i, k) => i.classList.toggle('on', k === on));
  }

  // ---- Focus ----
  let zone = 'dock'; // dock | shelf | all
  let top = ''; // above them: '' | 'me' (the profile pill, focused) | 'cc' (the Control Center, open)
  let di = 0; // focused dock tile
  let gi = 0; // focused tile among the other apps
  let tipped = false;

  function setZone(z) {
    zone = z;
    body.dataset.zone = z;
    if (z === 'all' && !tipped) {
      tipped = true;
      toast('Maintiens Y (ou Menu) : épingler une appli dans la rangée du haut');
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
    document.querySelectorAll('.tile.on, .tile.moving').forEach((t) => t.classList.remove('on', 'moving'));
    $('#stage').style.transform = zone === 'all' ? `translateY(${-stageShift()}px)` : '';
    const d = dockRow.children[di];
    if (zone === 'dock' && d && !top) {
      d.classList.add('on');
      d.classList.toggle('moving', moving);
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
    if (zone === 'all' && !top) {
      const g = grid.children[gi];
      g?.classList.add('on');
      g?.focus({ preventScroll: true });
    }
  }

  // ---- A small glass menu: an app's options (OK held on its tile), the resolution's choices ----
  const menuBox = $('#menu');
  let menu = null; // {items, i, pick} while open
  let moving = false; // the focused dock tile is being moved (Déplacer)
  const ICONS = {
    move: '<path d="M8 7 3 12l5 5M16 7l5 5-5 5M3 12h18"/>',
    unpin: '<circle cx="12" cy="12" r="9"/><path d="M8 12h8"/>',
    pin: '<circle cx="12" cy="12" r="9"/><path d="M12 8v8M8 12h8"/>',
    close: '<circle cx="12" cy="12" r="9"/><path d="m9 9 6 6M15 9l-6 6"/>',
    info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v5.5"/><path d="M12 7.6v.2"/>',
    trash: '<path d="M4 7h16M10 3.8h4M6.5 7l1 12.2a1.6 1.6 0 0 0 1.6 1.5h5.8a1.6 1.6 0 0 0 1.6-1.5L17.5 7M10 11v6M14 11v6"/>',
    check: '<path d="m5 12.6 4.4 4.4L19 7.4"/>',
    none: '',
  };

  // Items {act, icon, text, danger}; pick(act) runs the one chosen. Above `anchor`, centred on it (below when there
  // is no room above); or `beside` it, to its left, top edges aligned.
  function showMenu(title, items, anchor, pick, { beside = false, i = 0 } = {}) {
    menu = { items, i, pick };
    const head = document.createElement('p');
    head.className = 'head';
    head.textContent = title;
    menuBox.replaceChildren(head, ...items.map((it) => {
      const b = document.createElement('button');
      b.tabIndex = -1;
      b.className = it.danger ? 'danger' : '';
      b.innerHTML = `<svg viewBox="0 0 24 24" aria-hidden="true">${ICONS[it.icon]}</svg><span></span>`;
      $('span', b).textContent = it.text;
      return b;
    }));
    const r = anchor.getBoundingClientRect(), m = menuBox.getBoundingClientRect();
    const gap = innerHeight * 0.025;
    let left, top, below = false;
    if (beside) {
      left = Math.max(r.left - innerWidth * 0.022 - m.width, innerWidth * 0.02); // clear of the lifted control
      top = Math.min(r.top, innerHeight * 0.97 - m.height);
    } else {
      left = Math.min(Math.max(r.left + r.width / 2 - m.width / 2, innerWidth * 0.02), innerWidth * 0.98 - m.width);
      below = r.top - gap - m.height < innerHeight * 0.03;
      top = below ? r.bottom + gap : r.top - gap - m.height;
    }
    menuBox.style.left = `${left}px`;
    menuBox.style.top = `${top}px`;
    menuBox.classList.toggle('below', below);
    menuBox.classList.toggle('beside', beside);
    menuBox.classList.add('shown');
    menuShow();
  }

  function openMenu() {
    const inDock = zone === 'dock';
    const pkg = inDock ? dock[di] : zone === 'all' ? others[gi]?.pkg : null;
    const tileEl = inDock ? dockRow.children[di] : grid.children[gi];
    if (!pkg || !tileEl || top || moving) return;
    const items = [
      ...(inDock ? [{ act: 'move', icon: 'move', text: 'Déplacer' }] : []),
      inDock ? { act: 'pin', icon: 'unpin', text: 'Retirer de la rangée du haut' }
        : { act: 'pin', icon: 'pin', text: 'Épingler dans la rangée du haut' },
      { act: 'close', icon: 'close', text: 'Fermer' },
      { act: 'info', icon: 'info', text: 'Infos sur l’appli' },
      { act: 'uninstall', icon: 'trash', text: 'Désinstaller', danger: true },
    ];
    showMenu(label(pkg), items, tileEl, (act) => appAct(pkg, act));
  }
  function menuShow() {
    [...menuBox.querySelectorAll('button')].forEach((b, k) => b.classList.toggle('on', k === menu.i));
  }
  function closeMenu() {
    menu = null;
    menuBox.classList.remove('shown');
  }
  function menuAct() {
    const { items, i, pick } = menu;
    closeMenu();
    pick(items[i].act);
  }
  async function appAct(pkg, act) {
    switch (act) {
      case 'move':
        moving = true;
        show();
        return toast(`← → pour déplacer ${label(pkg)}, OK pour finir`);
      case 'pin': return togglePin(pkg);
      case 'close':
        try { await ask('panel', `stop ${pkg}`); } catch { H.close(pkg); } // the box service stops it altogether
        return toast(`${label(pkg)} : appli fermée`);
      case 'info': return H.appInfo(pkg);
      case 'uninstall': return H.uninstall(pkg);
    }
  }

  // Déplacer: the tile trades places with its neighbour; the order is kept as the pinned apps'.
  function moveTile(step) {
    const j = di + step;
    if (j < 0 || j >= dock.length) return;
    [dock[di], dock[j]] = [dock[j], dock[di]];
    localStorage.setItem('home.pins', JSON.stringify(dock));
    const a = dockRow.children[di], b = dockRow.children[j];
    if (step > 0) dockRow.insertBefore(b, a); else dockRow.insertBefore(a, b);
    di = j;
    show();
  }
  function endMove() {
    moving = false;
    show();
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
    H.open(pkg);
  }
  function openFilm() {
    if (dock[di] === CONSOLE) { // the game itself, straight in its emulator
      const g = games?.[fi];
      return g ? H.play(g.path) : H.open(CONSOLE);
    }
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
      if (zone !== 'dock' || top === 'cc' || list.length < 2 || document.visibilityState !== 'visible') return;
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
    if (menu) {
      if (k === 'ArrowUp') { menu.i = Math.max(0, menu.i - 1); menuShow(); }
      else if (k === 'ArrowDown') { menu.i = Math.min(menu.items.length - 1, menu.i + 1); menuShow(); }
      else if (ok) menuAct();
    } else if (moving) {
      if (k === 'ArrowLeft') moveTile(-1);
      else if (k === 'ArrowRight') moveTile(1);
      else if (ok) endMove();
    } else if (top === 'cc') {
      if (k === 'ArrowLeft') ccMove('left');
      else if (k === 'ArrowRight') ccMove('right');
      else if (k === 'ArrowUp') ccMove('up');
      else if (k === 'ArrowDown') ccMove('down');
      else if (ok) ccAct(ccItems[ci].dataset.act);
    } else if (top === 'me') {
      if (k === 'ArrowDown') setTop('');
      else if (ok) setTop('cc');
    } else if (zone === 'dock') {
      if (k === 'ArrowLeft') moveDock(-1);
      else if (k === 'ArrowRight') moveDock(1);
      else if (k === 'ArrowUp') body.dataset.more === '1' ? setZone('shelf') : setTop('me');
      else if (k === 'ArrowDown' && others.length) { gi = Math.min(di, others.length - 1); setZone('all'); }
      else if (ok) open(dock[di]);
    } else if (zone === 'shelf') {
      if (k === 'ArrowLeft') moveFilm(-1);
      else if (k === 'ArrowRight') moveFilm(1);
      else if (k === 'ArrowUp') setTop('me');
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
    if (menu) return closeMenu();
    if (moving) return endMove();
    if (top === 'cc') return setTop('me'); // the Control Center closes onto the profile that opened it
    if (top === 'me') return setTop('');
    if (zone !== 'dock') return setZone('dock');
    if (di !== 0) moveDock(-di);
  };
  window.homeReset = () => { // the Home key while home shows: first tile, first film
    gi = 0;
    if (menu) closeMenu();
    if (moving) endMove();
    if (top) setTop('');
    if (zone !== 'dock') setZone('dock');
    if (di !== 0) moveDock(-di);
    else if (fi !== 0) { fi = 0; paint(); }
  };
  window.homeLongPress = openMenu; // OK held (HomeActivity)
  window.homeMenu = () => {
    if (top || menu || moving) return;
    if (zone === 'all') togglePin(others[gi]?.pkg);
    else if (zone === 'dock') togglePin(dock[di]);
  };
  window.homeMenuTap = () => { // Menu or Y only tapped: pinning needs it held, so a slip never drops a tile
    if (top || menu || moving) return;
    const pkg = zone === 'all' ? others[gi]?.pkg : zone === 'dock' ? dock[di] : null;
    if (!pkg) return;
    toast(dock.includes(pkg) ? `Maintiens Y pour retirer ${label(pkg)} de la rangée du haut`
      : `Maintiens Y pour épingler ${label(pkg)} dans la rangée du haut`);
  };
  window.homeShown = () => { // back from an app: the film in progress first again, and it may have changed
    tick();
    lastKey = Date.now();
    if (top === 'cc') ccRefresh(); // back from a setting it opened: the Wi-Fi or the volume may have changed
    if (fi !== 0) { fi = 0; if (slides().length) paint(); }
    if (Date.now() - filmsAt > 30000) loadFilms();
    if (Date.now() - tubeAt > 120000) loadTube();
    loadGames(); // a game just played comes first
  };
  window.homeGamesChanged = () => { // the Console fetched pictures: often several in a row
    clearTimeout(loadGames.t);
    loadGames.t = setTimeout(loadGames, 600);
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
  window.homePlayFailed = (error, detail) => { // the Console could not start the game: say why, then help
    const fix = error === 'no-access' || error === 'missing-emulator'; // fixed from the Console itself
    toast({
      'no-access': 'La Console n’a pas accès aux jeux : elle s’ouvre pour l’autoriser',
      'missing-game': 'Ce jeu n’est plus dans le dossier Console',
      'unknown-game': 'Ce fichier n’est pas un jeu de la Console',
      'missing-emulator': `Il manque l’émulateur ${detail} : la Console s’ouvre pour l’installer`,
    }[error] || `Le jeu n’a pas pu s’ouvrir${detail ? ` (${detail})` : ''}`);
    if (fix) setTimeout(() => H.open(CONSOLE), 1800);
    if (error === 'missing-game') loadGames();
  };

  // ---- Clock ----
  const clock = $('#clock');
  const ccClock = $('#cc .cc-clock');
  const fmt = new Intl.DateTimeFormat('fr-FR', { hour: '2-digit', minute: '2-digit' });
  function tick() {
    const now = new Date();
    clock.textContent = ccClock.textContent = fmt.format(now);
    clock.dateTime = ccClock.dateTime = now.toISOString();
  }
  tick();
  setInterval(tick, 10000);

  // Right after the phone starts, the launcher is up before the Wi-Fi: what failed then is asked again by itself
  // (every 20 s, at once when the network comes back), so the error leaves the screen without « Réessayer ».
  // Until the answer comes, the error stays as it is: nothing blinks.
  setInterval(() => {
    if (films?.error && Date.now() - filmsAt > 20000) loadFilms();
    if (tube?.error && Date.now() - tubeAt > 20000) loadTube();
  }, 5000);
  addEventListener('online', () => {
    if (films?.error) loadFilms();
    if (tube?.error) loadTube();
  });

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
    loadGames();
    show();
    paint();
  }));
}
