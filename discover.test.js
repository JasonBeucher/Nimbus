import test from 'node:test';
import assert from 'node:assert/strict';
import { createDiscoverRows } from './discover.js';

const title = { kind: 'movie', tmdbId: 1, title: 'Un film', art: '/backdrop.jpg' };
const setup = (browse) => createDiscoverRows({
  genreNames: async () => new Map([[16, 'Animation']]),
  browse,
  titleArt: async () => ({ art: null, logo: '/logo.png' }),
});

test('discovery propagates an upstream outage instead of returning an empty success', async () => {
  const error = new Error('Impossible de joindre TMDB depuis le serveur (EAI_AGAIN).');
  const rows = setup(async () => { throw error; });
  await assert.rejects(rows('all', ''), (e) => e === error);
});

test('discovery keeps successful rows when other lists fail', async () => {
  const rows = setup(async ({ list }) => {
    if (list !== 'trending') throw new Error('TMDB indisponible');
    return { items: Array.from({ length: 15 }, (_, tmdbId) => ({ ...title, tmdbId })) };
  });
  const result = await rows('movie', '');
  assert.equal(result.rows.length, 1);
  assert.equal(result.rows[0].style, 'top10');
  assert.equal(result.rows[0].items.length, 10);
  assert.equal(result.rows[0].more, '#/decouvrir?kind=movie&list=trending');
  assert.equal(result.hero.length, 6);
  assert.equal(result.hero[0].art, title.art);
  assert.equal(result.hero[0].logo, '/logo.png');
});

test('discovery allows a truly empty selection without reporting a service failure', async () => {
  const result = await setup(async () => ({ items: [] }))('movie', '16');
  assert.deepEqual(result, { hero: [], rows: [] });
});

test('an empty successful list does not hide failures in the other lists', async () => {
  const rows = setup(async ({ list }) => {
    if (list === 'trending') return { items: [] };
    throw new Error('TMDB indisponible');
  });
  await assert.rejects(rows('all', ''), /TMDB indisponible/);
});
