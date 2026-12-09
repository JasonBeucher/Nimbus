// Keep the most recent unfinished episode per series, plus Jellyfin's next episode.
// Deduplicate next-up items by episode so an older paused episode cannot hide them.
const lastPlayed = m => Date.parse(m.UserData?.LastPlayedDate) || 0;
const activityKey = m => m.SeriesId || m.Id;

export function continueWatching(resume, next, activity = []) {
  const latest = new Map();
  for (const m of [...resume, ...next, ...activity]) {
    const key = activityKey(m);
    latest.set(key, Math.max(latest.get(key) || 0, lastPlayed(m)));
  }
  const series = new Set();
  const ids = new Set();
  const items = [];
  for (const m of [...resume].sort((a, b) => lastPlayed(b) - lastPlayed(a))) {
    const key = m.SeriesId || m.Id;
    if (m.UserData?.Played || series.has(key) || ids.has(m.Id)) continue;
    series.add(key);
    ids.add(m.Id);
    items.push({ ...m, upNext: false });
  }
  for (const m of next) {
    if (m.UserData?.Played || ids.has(m.Id)) continue;
    ids.add(m.Id);
    items.push({ ...m, upNext: !(m.UserData?.PlaybackPositionTicks > 0) });
  }
  return items.sort((a, b) => latest.get(activityKey(b)) - latest.get(activityKey(a)));
}

export async function loadContinueWatching(jf, userId, fields) {
  const q = new URLSearchParams({ userId, Limit: '100', Fields: fields, EnableImageTypes: 'Primary,Backdrop,Logo,Thumb' });
  const [resume, next] = await Promise.all([
    jf(`/UserItems/Resume?${q}&MediaTypes=Video`),
    jf(`/Shows/NextUp?${q}`),
  ]);
  const seriesIds = [...new Set([...resume.Items, ...next.Items].map(m => m.SeriesId).filter(Boolean))];
  // An unstarted next episode has no LastPlayedDate. Use the latest watched episode
  // of its series, including completed episodes which are absent from Resume.
  const activity = await Promise.all(seriesIds.map(async id => {
    const query = new URLSearchParams({
      userId, ParentId: id, IncludeItemTypes: 'Episode', Recursive: 'true',
      SortBy: 'DatePlayed', SortOrder: 'Descending', Limit: '1',
      EnableTotalRecordCount: 'false', EnableImages: 'false',
    });
    try {
      return (await jf(`/Items?${query}`)).Items;
    } catch {
      // Keep available cards and their own timestamps if series history is unavailable.
      return [];
    }
  }));
  return continueWatching(resume.Items, next.Items, activity.flat());
}
