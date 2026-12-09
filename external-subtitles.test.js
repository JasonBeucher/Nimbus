import test from 'node:test';
import assert from 'node:assert/strict';
import { createExternalSubtitles, subtitleTracks } from './external-subtitles.js';

const id = 'a'.repeat(32), sourceId = 'b'.repeat(32);
const track = { Type: 'Subtitle', Index: 2, Language: 'fra', DisplayTitle: 'Français', IsExternal: true, IsTextSubtitleStream: true, Path: '/media/film.fr.srt' };
const item = (streams = [], source = sourceId) => ({ Id: id, MediaSources: [{ Id: source, MediaStreams: streams }] });
const create = (jf, options = {}) => createExternalSubtitles({ jf, session: async () => ({ userId: 'user' }), wait: async () => {}, attempts: 3, ...options });

test('search normalizes provider results and puts matching releases first', async () => {
  const subs = create(async (path) => {
    assert.equal(path, `/Items/${id}/RemoteSearch/Subtitles/fra`);
    return [
      { Id: 'other', Name: 'Une autre édition', ProviderName: 'OpenSubtitles', Format: 'srt', ApiKey: 'private' },
      { Id: 'match', Name: 'Bonne édition', IsHashMatch: true, HearingImpaired: true },
      { Name: 'No identifier' },
    ];
  });
  const result = await subs.search(id, 'fra');
  assert.deepEqual(result.map((s) => s.id), ['match', 'other']);
  assert.equal(result[0].hearingImpaired, true);
  assert.equal(result[1].format, 'SRT');
  assert.equal(result[1].language, 'fra');
  assert.equal(JSON.stringify(result).includes('private'), false);
});

test('an empty result stays empty, and a provider outage propagates', async () => {
  assert.deepEqual(await create(async () => []).search(id, 'eng'), []);
  await assert.rejects(create(async () => { throw new Error('Provider unavailable'); }).search(id, 'eng'), /Provider unavailable/);
});

test('invalid identifiers and languages are rejected without an upstream request', async () => {
  const subs = create(() => assert.fail('Must not contact Jellyfin'));
  for (const [itemId, lang] of [['../bad', 'fra'], [id, '../fra'], [id, 'fr']]) {
    await assert.rejects(subs.search(itemId, lang), { status: 400 });
  }
  for (const subtitleId of ['', null, 'x\n', 'x'.repeat(1025)]) {
    await assert.rejects(subs.download(id, subtitleId, sourceId), { status: 400 });
  }
  await assert.rejects(subs.download(id, 'valid', ''), { status: 400 });
});

test('download waits for asynchronous indexing and returns the new external track', async () => {
  let reads = 0;
  const calls = [];
  const old = { ...track, Index: 1, Path: '/media/film.en.srt' };
  const subs = create(async (path, method) => {
    calls.push([path, method]);
    if (method === 'POST') return null;
    reads++;
    return item(reads < 3 ? [old] : [old, track]);
  });
  const result = await subs.download(id, 'provider:file?x=1/#', sourceId);
  assert.equal(result.added, 2);
  assert.equal(result.subs.length, 2);
  assert.equal(result.subs[1].vtt, `/stream/Videos/${id}/${sourceId}/Subtitles/2/0/Stream.vtt`);
  assert.equal(result.subs[1].external, true);
  assert.equal(JSON.stringify(result).includes('/media/'), false);
  assert.ok(calls.some(([path, method]) => method === 'POST' && path.endsWith('provider%3Afile%3Fx%3D1%2F%23')));
  assert.equal(reads, 3);
});

test('a 204 without a new subtitle is an error rather than a false success', async () => {
  const subs = create(async (_, method) => method === 'POST' ? null : item([track]));
  await assert.rejects(subs.download(id, 'missing', sourceId), { status: 502 });
  // The download lock is released after failure.
  await assert.rejects(subs.download(id, 'missing', sourceId), { status: 502 });
});

test('reindexing existing external tracks cannot select the wrong subtitle', async () => {
  let downloaded = false;
  const old = { ...track, Index: 2, Path: '/media/film.en.srt' };
  const added = { ...track, Index: 3 };
  const subs = create(async (_, method) => {
    if (method === 'POST') { downloaded = true; return null; }
    return item(downloaded ? [{ ...old, Index: 4 }, added] : [old]);
  });
  assert.equal((await subs.download(id, 'remote', sourceId)).added, 3);
});

test('another video source or a newly indexed embedded subtitle cannot satisfy a download', async () => {
  let reads = 0;
  const subs = create(async (_, method) => {
    if (method === 'POST') return null;
    reads++;
    return { Id: id, MediaSources: [
      { Id: sourceId, MediaStreams: reads > 1 ? [{ ...track, IsExternal: false }] : [] },
      { Id: 'other', MediaStreams: reads > 1 ? [track] : [] },
    ] };
  });
  await assert.rejects(subs.download(id, 'remote', sourceId), { status: 502 });
});

test('a missing source is rejected before downloading', async () => {
  const subs = create(async (_, method) => {
    assert.notEqual(method, 'POST');
    return item([], 'different');
  });
  await assert.rejects(subs.download(id, 'remote', sourceId), { status: 404 });
});

test('concurrent downloads for a video cannot claim each other’s new tracks', async () => {
  let release;
  const gate = new Promise((resolve) => { release = resolve; });
  let downloaded = false;
  const subs = create(async (_, method) => {
    if (method === 'POST') { await gate; downloaded = true; return null; }
    return item(downloaded ? [track] : []);
  });
  const first = subs.download(id, 'first', sourceId);
  await assert.rejects(subs.download(id, 'second', sourceId), { status: 409 });
  release();
  assert.equal((await first).added, 2);
});

test('a provider failure releases the lock so downloading can be retried', async () => {
  let attempt = 0, downloaded = false;
  const subs = create(async (_, method) => {
    if (method === 'POST') {
      if (++attempt === 1) throw new Error('Quota atteint');
      downloaded = true;
      return null;
    }
    return item(downloaded ? [track] : []);
  });
  await assert.rejects(subs.download(id, 'remote', sourceId), /Quota atteint/);
  assert.equal((await subs.download(id, 'remote', sourceId)).added, 2);
});

test('track mapping distinguishes text subtitles from burned-in image subtitles', () => {
  const movie = item([track, { ...track, Index: 3, IsExternal: false, IsTextSubtitleStream: false }, { Type: 'Audio' }]);
  const tracks = subtitleTracks(movie, movie.MediaSources[0]);
  assert.equal(tracks.length, 2);
  assert.equal(tracks[1].vtt, null);
  assert.equal(tracks[1].external, false);
});
