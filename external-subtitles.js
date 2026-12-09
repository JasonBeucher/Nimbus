import { setTimeout as delay } from 'node:timers/promises';

const fail = (message, status = 400) => Object.assign(new Error(message), { status });
const validItem = (id) => /^[0-9a-f]{32}$/i.test(id || '');

export function subtitleTracks(item, source) {
  return (source.MediaStreams || []).filter((s) => s.Type === 'Subtitle').map((s) => ({
    index: s.Index,
    label: s.DisplayTitle || s.Language || `Piste ${s.Index}`,
    lang: s.Language || '',
    external: !!s.IsExternal,
    vtt: s.IsTextSubtitleStream ? `/stream/Videos/${item.Id}/${source.Id}/Subtitles/${s.Index}/0/Stream.vtt` : null,
  }));
}

// Jellyfin owns provider credentials and saves the downloaded file with the video.
export function createExternalSubtitles({ jf, session, wait = delay, attempts = 16 }) {
  const pending = new Set();
  const text = (value) => typeof value === 'string' ? value : '';

  async function search(id, language) {
    if (!validItem(id) || !/^[a-z]{3}$/.test(language || '')) throw fail('Titre ou langue invalide.');
    const results = await jf(`/Items/${id}/RemoteSearch/Subtitles/${language}`);
    return (results || []).filter((s) => typeof s.Id === 'string' && s.Id).map((s) => ({
      id: s.Id,
      name: text(s.Name) || 'Sous-titres',
      provider: text(s.ProviderName),
      format: text(s.Format).toUpperCase(),
      language: text(s.ThreeLetterISOLanguageName) || language,
      matched: s.IsHashMatch === true,
      hearingImpaired: s.HearingImpaired === true,
      forced: s.Forced === true,
    })).sort((a, b) => Number(b.matched) - Number(a.matched));
  }

  async function download(id, subtitleId, sourceId) {
    if (!validItem(id) || typeof subtitleId !== 'string' || !subtitleId.trim() || subtitleId.length > 1024
      || /[\x00-\x1f\x7f]/.test(subtitleId) || typeof sourceId !== 'string' || !sourceId || sourceId.length > 200) {
      throw fail('Sous-titres ou source vidéo invalides.');
    }
    if (pending.has(id)) throw fail('Un téléchargement de sous-titres est déjà en cours pour cette vidéo.', 409);
    pending.add(id);
    try {
      const { userId } = await session();
      const path = `/Items/${id}?userId=${encodeURIComponent(userId)}`;
      const before = await jf(path);
      const source = before.MediaSources?.find((s) => s.Id === sourceId);
      if (!source) throw fail('Source vidéo introuvable.', 404);
      const identity = (s) => s.Path ? `path:${s.Path}` : `index:${s.Index}`;
      const existing = new Set((source.MediaStreams || []).filter((s) => s.Type === 'Subtitle').map(identity));
      await jf(`/Items/${id}/RemoteSearch/Subtitles/${encodeURIComponent(subtitleId)}`, 'POST');
      // A 204 is not enough: Jellyfin refreshes tracks asynchronously and some versions
      // also return 204 on provider failure. Only report success once the file appears.
      for (let n = 0; n < attempts; n++) {
        if (n) await wait(750);
        const item = await jf(path);
        const refreshed = item.MediaSources?.find((s) => s.Id === sourceId);
        const added = refreshed?.MediaStreams?.find((s) => s.Type === 'Subtitle' && s.IsExternal && !existing.has(identity(s)));
        if (added) return { subs: subtitleTracks(item, refreshed), added: added.Index };
      }
      throw fail('Jellyfin n’a pas rendu la piste disponible. Vérifie les pistes et la configuration du fournisseur avant de réessayer.', 502);
    } finally {
      pending.delete(id);
    }
  }

  return { search, download };
}
