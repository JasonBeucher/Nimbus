// Nimbus, version TV: everything is driven by the remote's arrows, OK and Back.
// Loaded by index.html only on TV (the Android TV app, or ?tv in the address to try it with a keyboard).
// The pages stay those of the computer version; this file moves the focus between them, keeps it in view,
// and gives the player a bar the remote can drive. window.NimbusTV is the Android app's bridge (absent in a browser).
(() => {
  const app = window.NimbusTV;
  const FOCUSABLE = 'a[href], button, input, select, textarea, summary, [tabindex]';
  // Mouse-only controls, and what a roving tabindex keeps out of reach (hidden slides, unselected tabs).
  const SKIP = '[tabindex="-1"], .dots button, .hero-arrow, .row-arrow';
  const DIRS = { ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right' };
  // Pinned to the screen over the page: only reached when nothing of the page itself lies that way.
  const FLOATING = '.nb[data-state="chat"] .nb-composer';
  // Coming back into one of these lands on the element left there, not just on the nearest one.
  const GROUPS = '.shelf, header, .nb-ideas';
  const TEXT = 'textarea, input:not([type]), input[type=text], input[type=search], input[type=url], input[type=password], input[type=email]';

  const memory = new WeakMap(); // group -> element focused last in it
  const pageFocus = new Map(); // address -> href of the card focused last on that page
  let lastSpot = null; // where the focus was, in page coordinates, to land near it if it vanishes

  // Everything but the size, which costs a layout measure (~25 µs each on a TV box).
  const able = (el) => !!el && el !== document.body && el.isConnected && el.matches(FOCUSABLE) && !el.matches(SKIP)
    && !el.disabled && !el.closest('[inert], [aria-hidden="true"]')
    && (el.checkVisibility ? el.checkVisibility({ visibilityProperty: true }) : el.getClientRects().length > 0);
  const usable = (el) => able(el) && el.getBoundingClientRect().width > 1;
  // The player covers everything, and its settings panel or subtitle resync strip everything in it.
  const scope = () => document.querySelector('.player :is(.pset, .sync):not([hidden])') || document.querySelector('.player') || document.body;
  const candidates = () => [...scope().querySelectorAll(FOCUSABLE)].filter(usable);
  const isText = (el) => !!el?.matches?.(TEXT);

  // ---- Choosing where an arrow goes ----
  const mid = (r) => ({ x: r.left + r.width / 2, y: r.top + r.height / 2 });
  // A page holds 300+ cards and measuring them all took 30 ms a press on the TV box. Nearly all of them sit
  // in rows and grids, which only offer the cards an arrow can reach; the rest of the page is measured whole.
  const LISTS = '.shelf, .grid';
  const LOOSE = `:is(${FOCUSABLE}):not(:is(${LISTS}) *)`;
  const control = (slot) => (slot && slot.matches(FOCUSABLE) ? slot : slot?.querySelector(FOCUSABLE));
  const firstIndex = (n, test) => { // first of 0..n-1 passing a test that fails then passes along the list
    let lo = 0, hi = n;
    while (lo < hi) { const m = (lo + hi) >> 1; if (test(m)) hi = m; else lo = m + 1; }
    return lo;
  };

  // A list (row or grid) an arrow from r may land in: none of its controls is nearer than `bound`, and els()
  // gives those it can land on: a row's cards in sight (those scrolled out are reached along it), a grid's
  // lines around r.
  function inList(list, dir, r) {
    const box = list.getBoundingClientRect();
    const slots = list.children;
    const vertical = dir === 'up' || dir === 'down';
    if (!slots.length || !box.width) return null;
    if (vertical ? (dir === 'down' ? box.bottom <= r.top : box.top >= r.bottom) : box.bottom <= r.top || box.top >= r.bottom) return null; // behind, or not beside
    const bound = dir === 'down' ? box.top - r.bottom : dir === 'up' ? r.top - box.bottom : 0;
    const els = () => {
      const at = (k) => slots[k].getBoundingClientRect();
      let a, b;
      if (list.matches('.shelf')) {
        a = firstIndex(slots.length, (k) => at(k).right > box.left);
        b = firstIndex(slots.length, (k) => at(k).left >= box.right);
      } else {
        const n = getComputedStyle(list).gridTemplateColumns.split(' ').length || 1;
        const lines = Math.ceil(slots.length / n);
        const line = (k) => at(k * n);
        if (dir === 'down') { a = firstIndex(lines, (k) => line(k).bottom > r.top); b = a + 4; }
        else if (dir === 'up') { b = firstIndex(lines, (k) => line(k).top >= r.bottom); a = b - 4; }
        else { a = firstIndex(lines, (k) => line(k).bottom > r.top); b = firstIndex(lines, (k) => line(k).top >= r.bottom); }
        a = Math.max(0, a) * n;
        b = Math.min(lines, b) * n;
      }
      const found = [];
      for (let k = a; k < Math.min(b, slots.length); k++) { const el = control(slots[k]); if (el) found.push(el); }
      return found;
    };
    return { bound, els };
  }

  function next(from, dir) {
    const vertical = dir === 'up' || dir === 'down';
    // Along a row: the next card in it, nothing to measure; at the end of the row the focus stays put.
    const slot = !vertical && from.closest('.shelf > *');
    if (slot && control(slot) === from) {
      for (let s = slot; (s = dir === 'right' ? s.nextElementSibling : s.previousElementSibling);) if (usable(control(s))) return control(s);
      return null;
    }
    const r = from.getBoundingClientRect();
    const c0 = mid(r);
    const measure = (els) => els.filter((el) => el !== from && !el.contains(from) && able(el)).map((el) => ({ el, r: el.getBoundingClientRect() })).filter(({ r: c }) => {
      if (c.width <= 1) return false;
      const tol = Math.min(vertical ? r.height : r.width, vertical ? c.height : c.width) * 0.4; // focused cards are scaled up
      const m = mid(c);
      return dir === 'down' ? c.top >= r.bottom - tol && m.y > c0.y
        : dir === 'up' ? c.bottom <= r.top + tol && m.y < c0.y
        : dir === 'right' ? c.left >= r.right - tol && m.x > c0.x
        : c.right <= r.left + tol && m.x < c0.x;
    });
    const root = scope();
    const ahead = measure([...root.querySelectorAll(LOOSE)]);
    // Lists nearest first; once one starts beyond the line already found, none further can hold the pick.
    const lists = [...root.querySelectorAll(LISTS)].map((l) => (vertical && l.matches('.shelf') && l.contains(from) ? null : inList(l, dir, r))).filter(Boolean).sort((a, b) => a.bound - b.bound);
    const gap = ({ r: c }) => ({ down: c.top - r.bottom, up: r.top - c.bottom, right: c.left - r.right, left: r.left - c.right })[dir];
    for (const l of lists) {
      if (vertical) {
        const near = ahead.filter((x) => !x.el.closest(FLOATING)).reduce((a, b) => (!a || gap(b) < gap(a) ? b : a), null);
        if (near && l.bound > gap(near) + Math.max(12, near.r.height / 2)) break;
      }
      ahead.push(...measure(l.els()));
    }
    const page = ahead.filter((x) => !x.el.closest(FLOATING));
    const pool = page.length ? page : ahead;
    if (!pool.length) return null;

    const side = ({ r: c }) => (vertical ? Math.max(0, c.left - r.right, r.left - c.right) : Math.max(0, c.top - r.bottom, r.top - c.bottom));
    // From something as wide as the banner, the row below is entered by its first card, not its middle one.
    const fromX = r.width > innerWidth / 2 ? r.left : c0.x;
    const offset = ({ r: c }) => (vertical ? Math.abs(mid(c).x - fromX) : Math.abs(mid(c).y - c0.y));
    let pick;
    if (vertical) {
      // Next line first (the row just below or above), then whatever in it sits closest sideways.
      const nearest = pool.reduce((a, b) => (gap(b) < gap(a) ? b : a));
      const line = pool.filter((x) => gap(x) <= gap(nearest) + Math.max(12, nearest.r.height / 2));
      pick = line.reduce((a, b) => (side(b) * 4 + offset(b) < side(a) * 4 + offset(a) ? b : a));
      // Back into a row or the menu: where it was left (the current page, for the menu), if it is in sight.
      const g = pick.el.closest(GROUPS);
      if (g && !g.contains(from)) {
        const back = (g.matches('header') && g.querySelector('nav a[aria-current="page"]')) || memory.get(g);
        if (back && back !== pick.el && usable(back)) {
          const b = back.getBoundingClientRect();
          if (b.right > 0 && b.left < innerWidth) return back;
        }
      }
      return pick.el;
    }
    // Sideways: only along the same line; at the end of a row the focus stays put.
    const level = pool.filter((x) => side(x) === 0);
    if (!level.length) return null;
    pick = level.reduce((a, b) => (gap(b) + offset(b) * 0.5 < gap(a) + offset(a) * 0.5 ? b : a));
    return pick.el;
  }

  // ---- Keeping the focus in view ----
  function reveal(el, behavior = 'smooth') {
    if (el.closest('.player')) return el.closest('.pset') && el.scrollIntoView({ block: 'nearest' });
    // Rows scroll sideways just enough to show the whole card inside the gutters.
    const shelf = el.closest('.shelf');
    if (shelf) {
      const slot = el.closest('.shelf > *');
      const pad = parseFloat(getComputedStyle(shelf).paddingLeft) || 0;
      const left = slot.offsetLeft, right = left + slot.offsetWidth; // layout box: the focus zoom does not count
      let to = shelf.scrollLeft;
      if (left - pad < to) to = left - pad;
      else if (right + pad > to + shelf.clientWidth) to = right + pad - shelf.clientWidth;
      if (Math.abs(to - shelf.scrollLeft) > 1) shelf.scrollTo({ left: to, behavior });
    }
    // The page: what fits on the first screen keeps the page at the top (banner, title); further down,
    // the focused row (or card) is centred, so the rows around it peek in above and below.
    const box = el.closest('.row') || el.closest('.grid > *') || el;
    const r = box.getBoundingClientRect();
    const docTop = r.top + scrollY;
    let to;
    if (docTop + r.height < innerHeight * 0.9) to = 0;
    else if (r.height > innerHeight * 0.8) to = el.getBoundingClientRect().top + scrollY - innerHeight * 0.3;
    else to = docTop - (innerHeight - r.height) / 2;
    to = Math.max(0, Math.min(to, document.documentElement.scrollHeight - innerHeight));
    if (Math.abs(to - scrollY) > 2) scrollTo({ top: to, behavior });
  }

  function focus(el, behavior) {
    el.focus({ preventScroll: true });
    reveal(el, behavior);
  }

  // Somewhere to be when nothing is focused: the card this page was left on, else near where the focus
  // just vanished (a list redrawn under it), else the page's first control. Never the menu on its own.
  function land() {
    const list = candidates().filter((el) => !el.closest('header'));
    if (!list.length) return false;
    const href = pageFocus.get(location.hash);
    let el = href && list.find((c) => c.getAttribute('href') === href);
    if (!el && lastSpot) {
      const dist = (c) => { const r = c.getBoundingClientRect(); const m = mid(r); return Math.hypot(m.x + scrollX - lastSpot.x, m.y + scrollY - lastSpot.y); };
      el = list.reduce((a, b) => (dist(b) < dist(a) ? b : a));
    }
    focus(el || list[0], 'auto');
    return true;
  }

  // Once a key has been pressed, Chrome opens the keyboard on any focus of a text field: just passing over
  // the search bar with the arrows would pop it up. inputmode="none" keeps it shut for that focus, and is
  // lifted right after, so that OK (the app, through editing below) opens it with the field's own layout.
  const hushed = new WeakSet();
  function hush(el) {
    if (hushed.has(el)) return; // focused twice in a row: keep the field's own mode, not "none"
    hushed.add(el);
    const mode = el.getAttribute('inputmode');
    el.setAttribute('inputmode', 'none');
    setTimeout(() => {
      hushed.delete(el);
      if (mode == null) el.removeAttribute('inputmode');
      else el.setAttribute('inputmode', mode);
    });
  }

  addEventListener('focusin', (e) => {
    const el = e.target;
    if (isText(el)) hush(el);
    const g = el.closest?.(GROUPS);
    if (g) memory.set(g, el);
    const href = el.getAttribute?.('href');
    if (href && !el.closest('header')) pageFocus.set(location.hash, href);
    const m = mid(el.getBoundingClientRect());
    lastSpot = { x: m.x + scrollX, y: m.y + scrollY };
    editing(isText(el)); // the app opens the keyboard on OK only over a text field
  });
  addEventListener('focusout', () => setTimeout(() => !isText(document.activeElement) && editing(false)));
  // A call to the app blocks the page for nearly a millisecond: only when it changes.
  let edits = false;
  function editing(on) {
    if (on === edits) return;
    edits = on;
    app?.editing?.(on);
  }
  addEventListener('hashchange', () => { lastSpot = null; });
  // Pages render after their data arrives, and lists are redrawn: put the focus back whenever it is lost.
  let pending = false;
  new MutationObserver(() => {
    if (pending) return;
    pending = true;
    setTimeout(() => { // not requestAnimationFrame: it never fires while the app is in the background
      pending = false;
      if (!usable(document.activeElement)) land();
    }, 30);
  }).observe($view, { childList: true, subtree: true });

  // ---- Keys ----
  // Back first, and the player before the page's own handlers (OK must not press a hidden button).
  addEventListener('keydown', (e) => {
    if (e.defaultPrevented) return;
    const a = document.activeElement;
    if (e.key === 'Escape' || e.key === 'GoBack' || e.key === 'BrowserBack' || (e.key === 'Backspace' && !isText(a))) {
      if (back()) { e.preventDefault(); e.stopPropagation(); }
      return;
    }
    if (player?.key(e)) { e.preventDefault(); e.stopPropagation(); }
  }, true);

  addEventListener('keydown', (e) => {
    if (e.defaultPrevented || e.isComposing) return; // handled by the page (detail tabs) or the player
    const a = document.activeElement;
    const dir = DIRS[e.key];
    if (dir) {
      // Left/right move the caret inside a text field, until it reaches an end.
      if (isText(a) && a.selectionStart != null && ((dir === 'left' && a.selectionStart > 0) || (dir === 'right' && a.selectionEnd < a.value.length))) return;
      e.preventDefault(); // arrows never scroll the page nor change a list's value: they move the focus
      if (!usable(a)) {
        if (!land()) document.querySelector('nav a[aria-current="page"], header a')?.focus();
        return;
      }
      const hero = a.closest('.hero');
      if (hero?.step && (dir === 'left' || dir === 'right')) {
        hero.step(dir === 'left' ? -1 : 1);
        hero.querySelector('.slide.active .slide-link')?.focus({ preventScroll: true });
        return;
      }
      const to = next(a, dir);
      if (to) focus(to);
      else if (dir === 'up') scrollTo({ top: 0, behavior: 'smooth' });
      return;
    }
    if (e.key === 'Enter') {
      if (a?.matches('input[type=checkbox], input[type=radio]')) { e.preventDefault(); a.click(); }
      else if (a?.matches('select, input[type=time]') && a.showPicker) {
        e.preventDefault();
        try { a.showPicker(); } catch {}
      }
    }
  });

  // Back: closes the player's settings or resync strip, leaves the player, goes back a page; on the home page it
  // first returns to the top, and only then lets the app close (false).
  function back() {
    if (player) return player.back();
    if (location.hash.replace(/^#\/?/, '')) {
      if (history.length > 1) history.back();
      else location.replace('#/');
      return true;
    }
    const top = $view.querySelector('.hero .slide.active .slide-link') || [...scope().querySelectorAll(FOCUSABLE)].find((el) => !el.closest('header') && usable(el));
    if (scrollY > 0 || (top && document.activeElement !== top)) {
      if (top) focus(top, 'smooth');
      scrollTo({ top: 0, behavior: 'smooth' });
      return true;
    }
    return false;
  }

  // ---- Player: a bar at the bottom, the top bar (back, next episode, subtitles, settings) above it ----
  let player = null;
  const ICON = {
    play: '<svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M7 4v16l13-8z"/></svg>',
    pause: '<svg width="22" height="22" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M6 4h4v16H6zm8 0h4v16h-4z"/></svg>',
  };
  const clock = (s) => {
    s = Math.max(0, Math.floor(s));
    const h = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, ss = String(s % 60).padStart(2, '0');
    return h ? `${h}:${String(m).padStart(2, '0')}:${ss}` : `${m}:${ss}`;
  };

  // overlay: the settings panel and the subtitle resync strip, { open(): bool, back() } (index.html).
  window.tvPlayer = ({ player: root, video, wake, overlay }) => {
    root.insertAdjacentHTML('beforeend', `<div class="tv-bar">
        <span class="tv-pp" aria-hidden="true"></span>
        <div class="tv-seek" role="slider" tabindex="0" aria-label="Position dans la vidéo"><b></b><i></i><span></span><output></output></div>
        <span class="tv-time"></span>
      </div>`);
    const pp = root.querySelector('.tv-pp');
    const seek = root.querySelector('.tv-seek');
    const tip = seek.querySelector('output');
    const time = root.querySelector('.tv-time');
    let target = null, commit;

    const draw = () => {
      const dur = video.duration;
      if (!Number.isFinite(dur) || !dur) return;
      const at = target ?? video.currentTime;
      const buf = video.buffered.length ? video.buffered.end(video.buffered.length - 1) : 0;
      seek.style.setProperty('--pos', `${(at / dur) * 100}%`);
      seek.style.setProperty('--buf', `${(Math.max(buf, at) / dur) * 100}%`);
      tip.textContent = target == null ? '' : clock(target);
      time.textContent = `${clock(at)} / ${clock(dur)}`;
      seek.setAttribute('aria-valuetext', `${clock(at)} sur ${clock(dur)}`);
    };
    const sync = () => {
      pp.innerHTML = video.paused ? ICON.play : ICON.pause; // what OK will do
      app?.keepAwake?.(!video.paused); // no screensaver while a film plays
    };
    const playPause = () => (video.paused ? video.play().catch(() => {}) : video.pause());
    // Presses add up while the bar shows where they lead; the video jumps once they stop.
    const seekBy = (d) => {
      const dur = video.duration;
      if (!Number.isFinite(dur)) return;
      target = Math.min(Math.max((target ?? video.currentTime) + d, 0), Math.max(0, dur - 2));
      draw();
      clearTimeout(commit);
      commit = setTimeout(() => { video.currentTime = target; target = null; draw(); }, 650);
    };
    const onSkip = () => document.activeElement?.matches('.skip-btn'); // "Passer l'intro", focused while it shows
    const show = () => { wake(); if (document.activeElement !== seek && !onSkip()) seek.focus({ preventScroll: true }); };
    ['timeupdate', 'progress', 'durationchange', 'seeked'].forEach((t) => video.addEventListener(t, draw));
    ['play', 'pause', 'ended'].forEach((t) => video.addEventListener(t, sync));

    player = {
      key(e) {
        const media = {
          MediaPlayPause: playPause, MediaPlay: () => video.play().catch(() => {}), MediaPause: () => video.pause(),
          MediaFastForward: () => seekBy(30), MediaRewind: () => seekBy(-30), MediaStop: () => root.querySelector('.back').click(),
          MediaTrackNext: () => root.querySelector('.next-btn')?.click(),
        }[e.key];
        if (media) { media(); if (overlay.open()) wake(); else show(); return true; }
        if (overlay.open()) { wake(); return false; } // arrows move within the panel or the strip
        if (e.key === 'Enter' && onSkip()) { wake(); return false; } // OK presses it, even with the bars hidden
        const dir = DIRS[e.key];
        const hidden = root.classList.contains('idle');
        const onSeek = document.activeElement === seek;
        if ((dir === 'left' || dir === 'right') && (hidden || onSeek)) { seekBy(dir === 'left' ? -10 : 10); show(); return true; }
        if (e.key === 'Enter' && (hidden || onSeek)) { playPause(); show(); return true; }
        if (dir && hidden) { show(); return true; } // up/down just bring the bars back
        wake();
        return false;
      },
      back() {
        if (overlay.open()) overlay.back();
        else root.querySelector('.back').click();
        return true;
      },
    };
    sync();
    draw();
    seek.focus({ preventScroll: true });
    return () => {
      clearTimeout(commit);
      player = null;
      app?.keepAwake?.(false);
    };
  };

  // ---- Android app ----
  window.nimbusBack = back; // the remote's Back; false = let the app close
  window.nimbusPause = () => document.querySelector('.player video')?.pause(); // app sent to the background
  // Media keys (play/pause, fast forward...) handed over by the app as the page's own key names.
  window.nimbusKey = (key) => (document.activeElement || document.body).dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
})();
