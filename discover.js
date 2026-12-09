const GENRE_ROWS = {
  movie: [['movie', 16], ['movie', 878], ['movie', 35], ['movie', 27], ['movie', 99]],
  tv: [['tv', 10759], ['tv', 10765], ['tv', 80], ['tv', 16], ['tv', 35]],
  all: [['movie', 16], ['tv', 10765], ['movie', 27], ['tv', 80], ['movie', 35], ['movie', 99]],
};

export function createDiscoverRows({ genreNames, browse, titleArt }) {
  return async function discoverRows(kind, genre) {
    const names = await genreNames();
    const g = names.get(Number(genre));
    const defs = genre
      ? [['popular', 'Populaires'], ['top', 'Cultes'], ['new', 'Nouveautés'], ['upcoming', 'À venir']].map(([list, t]) => ({ title: `${g} : ${t.toLowerCase()}`, kind, list, genre }))
      : [
        { title: 'Top 10 à découvrir cette semaine', kind, list: 'trending', style: 'top10' },
        ...(kind === 'all'
          ? [
            { title: 'Films populaires', kind: 'movie', list: 'popular' }, { title: 'Séries populaires', kind: 'tv', list: 'popular' },
            { title: 'Nouveaux films', kind: 'movie', list: 'new' }, { title: 'Séries cultes', kind: 'tv', list: 'top' },
            { title: 'Films cultes', kind: 'movie', list: 'top' }, { title: 'Bientôt disponibles', kind: 'all', list: 'upcoming' },
          ]
          : [
            { title: 'Populaires', kind, list: 'popular' }, { title: 'Nouveautés', kind, list: 'new' },
            { title: kind === 'movie' ? 'Films cultes' : 'Séries cultes', kind, list: 'top' }, { title: 'À venir', kind, list: 'upcoming' },
          ]),
        ...GENRE_ROWS[kind].map(([k, id]) => ({ title: kind === 'all' ? `${names.get(id)} (${k === 'movie' ? 'films' : 'séries'})` : names.get(id), kind: k, list: 'popular', genre: String(id) })),
      ];
    const results = await Promise.allSettled(defs.map(async (d) => {
      const { items } = await browse({ kind: d.kind, list: d.list, genre: d.genre || '', page: 1, q: '' });
      const more = new URLSearchParams({ ...(d.kind !== 'all' && { kind: d.kind }), list: d.list, ...(d.genre && { genre: d.genre }) });
      return { title: d.title, style: d.style || 'discover', more: `#/decouvrir?${more}`, items: items.slice(0, d.style === 'top10' ? 10 : 20) };
    }));
    const rows = results.filter((r) => r.status === 'fulfilled' && r.value.items.length).map((r) => r.value);
    const failed = results.find((r) => r.status === 'rejected');
    // An outage must reach the page as an error, while successful rows remain usable.
    if (!rows.length && failed) throw failed.reason;
    // Banner: the first trending titles that have a backdrop, with their logo (textless art, like Disney+).
    const hero = await Promise.all((rows[0]?.items || []).filter((i) => i.art).slice(0, 6).map(async (i) => {
      const { art, logo } = await titleArt(i.kind, i.tmdbId);
      return { ...i, art: art || i.art, logo };
    }));
    return { hero, rows };
  };
}
