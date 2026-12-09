const escape = (value) => String(value ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
const paths = {
  check: '<path d="m5 12 4 4L19 6"/>',
  heart: '<path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1.1-1.1a5.5 5.5 0 0 0-7.8 7.8L12 21l8.8-8.6a5.5 5.5 0 0 0 0-7.8Z"/>',
  star: '<path d="m12 3 2.8 5.7 6.2.9-4.5 4.4 1.1 6.2-5.6-3-5.6 3 1.1-6.2L3 9.6l6.2-.9Z"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v6m0-10v1"/>',
};
const icon = (name) => `<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${paths[name]}</svg>`;
const keyOf = (identity) => identity.id || `${identity.kind}:${identity.tmdbId}`;

export function initCardActions({ tv = false, beforeOpen = () => {}, resolveTarget } = {}) {
  const dialog = document.createElement('dialog');
  dialog.className = 'card-menu';
  dialog.setAttribute('aria-labelledby', 'card-menu-title');
  document.body.append(dialog);
  let active = null, press = null, keyPress = null, suppressClickUntil = 0;
  const targetFor = (el) => resolveTarget?.(el) || el?.closest?.('[data-card-menu]');
  const metadata = (el) => { try { return JSON.parse(el.getAttribute('data-card-menu')); } catch { return null; } };
  const request = async (meta, options = {}) => {
    const res = await fetch(`/api/feedback?${new URLSearchParams(meta.identity)}`, options);
    if (res.status === 204) return null;
    const data = await res.json();
    if (!res.ok) throw new Error(data.error || 'Impossible d’enregistrer. Réessaie.');
    return data;
  };
  const close = (refocus = true) => {
    const previous = active;
    active = null;
    previous?.controller.abort(); // abort reads, never an in-flight save
    if (dialog.open) dialog.close();
    if (refocus && previous?.trigger.isConnected) previous.trigger.focus({ preventScroll: true });
  };
  const row = (action, name, label, value = '', pressed, disabled = false) => `<button class="card-menu-row" data-action="${action}"${pressed == null ? '' : ` aria-pressed="${pressed}"`}${disabled ? ' disabled' : ''}>${icon(name)}<span>${label}</span>${value ? `<small>${value}</small>` : ''}</button>`;
  function draw(focusAction) {
    const menu = active;
    if (!menu) return;
    const { state, busy, error, page, meta } = menu;
    dialog.innerHTML = `<div class="card-menu-head">${page === 'rating' ? '<button data-action="back" aria-label="Retour aux options">‹</button>' : ''}
      <div><p>${page === 'rating' ? 'Ta note' : 'Options'}</p><h2 id="card-menu-title">${escape(meta.title)}</h2></div><button data-action="close" aria-label="Fermer les options">×</button></div>
      <div class="card-menu-body">${!state ? `<p class="card-menu-status" role="status">${escape(error || 'Chargement…')}</p>${error ? '<button class="card-menu-row" data-action="retry">Réessayer</button>' : ''}`
      : page === 'rating' ? `<div class="card-menu-ratings" role="group" aria-label="Note sur 10">${Array.from({ length: 10 }, (_, i) => `<button data-rating="${i + 1}" aria-pressed="${state.userRating === i + 1}"${busy ? ' disabled' : ''}>${i + 1}</button>`).join('')}</div>
        ${state.userRating ? `<button class="card-menu-row" data-action="clear-rating"${busy ? ' disabled' : ''}>Retirer ma note</button>` : ''}`
      : `${row('watched', 'check', state.watched ? 'Marquer comme non vu' : 'Marquer comme vu', '', state.watched, busy)}
        ${row('liked', 'heart', state.liked ? 'Ne plus aimer' : 'J’aime', '', state.liked, busy)}
        ${row('rating', 'star', 'Noter', state.userRating ? `${state.userRating}/10` : '', null, busy)}
        ${meta.href ? row('info', 'info', meta.episode ? 'Voir la série' : 'Voir la fiche') : ''}`}
      ${state ? `<p class="card-menu-status" role="status" aria-live="polite">${escape(error || (busy ? 'Enregistrement…' : menu.message || ''))}</p>` : ''}</div>`;
    if (focusAction) (dialog.querySelector(focusAction) || dialog.querySelector('button:not(:disabled)'))?.focus({ preventScroll: true });
  }
  function updateCards(identity, state) {
    for (const card of document.querySelectorAll('[data-card-menu]')) {
      const meta = metadata(card);
      if (!meta || keyOf(meta.identity) !== keyOf(identity)) continue;
      let badge = card.querySelector('.card-feedback');
      const labels = [state.watched && 'Vu', state.liked && '♥', state.userRating && `${state.userRating}/10`].filter(Boolean);
      if (!labels.length) { badge?.remove(); continue; }
      if (!badge) { badge = document.createElement('span'); badge.className = 'card-feedback'; card.append(badge); }
      badge.textContent = labels.join(' · ');
      badge.setAttribute('aria-label', [state.watched && 'Vu', state.liked && 'J’aime', state.userRating && `Note : ${state.userRating} sur 10`].filter(Boolean).join(', '));
    }
    window.dispatchEvent(new CustomEvent('nimbus-feedback', { detail: { identity, state } }));
  }
  async function load(menu) {
    menu.error = '';
    draw();
    try {
      const state = await request(menu.meta, { signal: menu.controller.signal });
      if (active !== menu) return;
      menu.state = state;
      draw('[data-action="watched"]');
    } catch (err) {
      if (active !== menu || menu.controller.signal.aborted) return;
      menu.error = err.message;
      draw('[data-action="retry"]');
    }
  }
  function open(trigger) {
    const meta = trigger && metadata(trigger);
    if (!meta?.identity) return false;
    if (active) close(false);
    beforeOpen();
    active = { trigger, meta, state: null, page: 'main', busy: false, error: '', controller: new AbortController() };
    dialog.showModal();
    draw('[data-action="close"]');
    load(active);
    return true;
  }
  function back() {
    if (!active) return false;
    if (active.page === 'rating') { active.page = 'main'; draw('[data-action="rating"]'); }
    else close();
    return true;
  }
  async function save(action, value, focusAction) {
    const menu = active;
    if (!menu?.state || menu.busy) return;
    menu.busy = true; menu.error = ''; menu.message = '';
    draw('[data-action="close"]');
    try {
      const state = await request(menu.meta, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ ...menu.meta.identity, action, value }) });
      updateCards(menu.meta.identity, state);
      if (active !== menu) return;
      menu.state = state;
      menu.message = action === 'rating' ? value === null ? 'Note retirée.' : `Note enregistrée : ${state.userRating}/10.`
        : action === 'liked' ? state.liked ? 'Ajouté à tes favoris.' : 'Retiré de tes favoris.' : state.watched ? 'Marqué comme vu.' : 'Marqué comme non vu.';
      menu.page = 'main';
    } catch (err) {
      if (active === menu) menu.error = err.message;
    } finally {
      menu.busy = false;
      if (active === menu) draw(focusAction);
    }
  }
  dialog.addEventListener('click', (e) => {
    if (e.target === dialog) { const r = dialog.getBoundingClientRect(); if (e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom) close(); return; }
    const b = e.target.closest('button');
    if (!b || b.disabled || !active) return;
    const action = b.dataset.action;
    if (action === 'close') close();
    else if (action === 'back') back();
    else if (action === 'retry') load(active);
    else if (action === 'info') { const href = active.meta.href; close(false); if (/^#\/(titre|decouvrir)\//.test(href)) location.hash = href; }
    else if (action === 'rating') { active.page = 'rating'; draw(`[data-rating="${active.state.userRating || 7}"]`); }
    else if (action === 'clear-rating') save('rating', null, '[data-action="rating"]');
    else if (b.hasAttribute('data-rating')) save('rating', Number(b.dataset.rating), '[data-action="rating"]');
    else if (action === 'watched' || action === 'liked') save(action, !active.state[action], `[data-action="${action}"]`);
  });
  dialog.addEventListener('cancel', (e) => { e.preventDefault(); back(); });
  dialog.addEventListener('close', () => { if (active) close(); });
  document.addEventListener('contextmenu', (e) => {
    const target = targetFor(e.target);
    if (!target || dialog.contains(target)) return;
    e.preventDefault();
    if (press) { clearTimeout(press.timer); press = null; }
    suppressClickUntil = Date.now() + 800;
    open(target);
  });
  const cancelPress = () => { if (press) clearTimeout(press.timer); press = null; };
  document.addEventListener('pointerdown', (e) => {
    suppressClickUntil = 0;
    cancelPress();
    if (!e.isPrimary || !['touch', 'pen'].includes(e.pointerType)) return;
    const target = targetFor(e.target);
    if (!target) return;
    const held = press = { target, x: e.clientX, y: e.clientY, pointer: e.pointerId };
    held.timer = setTimeout(() => {
      if (press !== held || !target.isConnected) return;
      suppressClickUntil = Date.now() + 2000;
      open(target);
    }, 550);
  }, { passive: true });
  document.addEventListener('pointermove', (e) => { if (press && Math.hypot(e.clientX - press.x, e.clientY - press.y) > 12) cancelPress(); }, { passive: true });
  document.addEventListener('pointerup', cancelPress, { passive: true });
  document.addEventListener('pointercancel', cancelPress, { passive: true });
  document.addEventListener('scroll', cancelPress, { capture: true, passive: true });
  document.addEventListener('click', (e) => {
    if (Date.now() >= suppressClickUntil) return;
    suppressClickUntil = 0;
    e.preventDefault(); e.stopImmediatePropagation();
  }, true);
  const cancelKey = () => { if (keyPress) clearTimeout(keyPress.timer); keyPress = null; };
  window.addEventListener('keydown', (e) => {
    if (e.key === 'ContextMenu' || (e.key === 'F10' && e.shiftKey)) {
      const target = targetFor(document.activeElement);
      if (target) { e.preventDefault(); e.stopImmediatePropagation(); open(target); }
      return;
    }
    if (!tv || e.key !== 'Enter') { if (keyPress) cancelKey(); return; }
    if (keyPress) { e.preventDefault(); e.stopImmediatePropagation(); return; }
    const target = targetFor(document.activeElement);
    if (!target || dialog.open) return;
    e.preventDefault(); e.stopImmediatePropagation();
    const held = keyPress = { target, opened: false };
    held.timer = setTimeout(() => { if (keyPress === held && target.isConnected) held.opened = open(target); }, 550);
  }, true);
  window.addEventListener('keyup', (e) => {
    if (e.key !== 'Enter' || !keyPress) return;
    const held = keyPress; cancelKey();
    e.preventDefault(); e.stopImmediatePropagation();
    if (!held.opened && held.target.isConnected) held.target.click();
  }, true);
  window.addEventListener('blur', () => { cancelPress(); cancelKey(); });
  window.addEventListener('hashchange', () => { cancelPress(); cancelKey(); close(false); });
  return { get open() { return dialog.open; }, openFor: open, back, close };
}
