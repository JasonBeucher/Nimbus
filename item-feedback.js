import { readFile, writeFile, rename } from 'node:fs/promises';

const invalid = (message) => Object.assign(new Error(message), { status: 400 });
const isId = (id) => typeof id === 'string' && /^[0-9a-f]{32}$/i.test(id);

export async function openFeedbackStore(file) {
  let data = {};
  try { data = JSON.parse(await readFile(file, 'utf8')); } catch (err) { if (err.code !== 'ENOENT') throw err; }
  let pending = Promise.resolve();
  return {
    get(user, kind, id) { return { ...data[user]?.[`${kind}:${id}`] }; },
    set(user, kind, id, patch) {
      const save = pending.then(async () => {
        const key = `${kind}:${id}`;
        const next = { ...data, [user]: { ...data[user], [key]: { ...data[user]?.[key], ...patch } } };
        const temporary = file instanceof URL ? new URL(`${file.href}.tmp`) : `${file}.tmp`;
        await writeFile(temporary, JSON.stringify(next));
        await rename(temporary, file);
        data = next;
      });
      pending = save.catch(() => {});
      return save;
    },
  };
}

export function createItemFeedback({ jf, session, library, watchedTitles, preferences, invalidate = () => {} }) {
  async function resolve(identity) {
    if (!identity || typeof identity !== 'object') throw invalid('Titre invalide.');
    const { id, kind, tmdbId } = identity;
    if (id != null ? !isId(id) : !['movie', 'tv'].includes(kind) || !/^[1-9]\d{0,8}$/.test(String(tmdbId))) throw invalid('Titre invalide.');
    const { userId } = await session();
    let itemId = id;
    if (!itemId) itemId = (await library()).find((i) => i.tmdb === String(tmdbId) && (i.type === 'movie' ? 'movie' : 'tv') === kind)?.key;
    const media = itemId ? await jf(`/Items/${itemId}?userId=${userId}`) : null;
    if (media && !['Movie', 'Series', 'Episode'].includes(media.Type)) throw invalid('Ce type de titre ne peut pas être modifié.');
    return {
      userId, media, id: itemId,
      kind: media ? media.Type === 'Movie' ? 'movie' : 'tv' : kind,
      // Episode TMDB ids must never be treated as series ids.
      tmdbId: media ? media.Type === 'Episode' ? null : media.ProviderIds?.Tmdb : tmdbId,
    };
  }
  function state(target) {
    const { userId, media, kind, tmdbId } = target;
    const external = !media && preferences.get(userId, kind, tmdbId);
    const rating = media ? media.UserData?.Rating : external.userRating;
    return {
      watched: !!media?.UserData?.Played || !!(tmdbId && watchedTitles.has(userId, kind, tmdbId)),
      liked: media ? !!media.UserData?.IsFavorite : !!external.liked,
      userRating: rating == null ? null : Math.round(rating > 10 ? rating / 10 : rating),
    };
  }
  const get = async (identity) => state(await resolve(identity));
  async function update(identity, action, value) {
    if (!['watched', 'liked', 'rating'].includes(action)
      || (action === 'rating' ? value !== null && (!Number.isInteger(value) || value < 1 || value > 10) : typeof value !== 'boolean')) {
      throw invalid('Action ou valeur invalide.');
    }
    const target = await resolve(identity);
    const { userId, media, id, kind, tmdbId } = target;
    if (action === 'watched') {
      if (media) await jf(`/UserPlayedItems/${id}?userId=${userId}`, value ? 'POST' : 'DELETE');
      if (tmdbId && (!media || watchedTitles.has(userId, kind, tmdbId))) await watchedTitles.set(userId, kind, tmdbId, value);
    } else if (media) {
      if (action === 'liked') await jf(`/UserFavoriteItems/${id}?userId=${userId}`, value ? 'POST' : 'DELETE');
      else if (value === null) await jf(`/UserItems/${id}/Rating?userId=${userId}`, 'DELETE');
      else await jf(`/UserItems/${id}/UserData?userId=${userId}`, 'POST', { Rating: value });
    } else {
      await preferences.set(userId, kind, tmdbId, { [action === 'rating' ? 'userRating' : 'liked']: value });
    }
    invalidate();
    return get(identity);
  }
  return { get, update };
}
