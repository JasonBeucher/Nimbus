// Runs in every youtube.com page of the app, before YouTube's own scripts (see TvActivity).
//
// YouTube's TV interface asks its server for everything (the rows, a video's player) and reads the answers as JSON.
// The answers carry the ads beside the content. Two kinds, two ways:
// - the promoted tiles, the sponsored banner at the top of the home and the player's old-style ad breaks are taken
//   out of each answer before the interface sees it, the way ReVanced does it in the phone app;
// - the player's ad slots must stay: without them the player waits forever and the video never starts. Their ads
//   still load, but each one is skipped as soon as it plays, sound off: an ad is a video whose length is not the
//   length the player's answer gives for the video asked for.
(() => {
  'use strict';
  // For a comparison while debugging: youtube.com/tv?nimbus-filter=off loads YouTube with its ads.
  if (location.search.includes('nimbus-filter=off')) return;

  // Fields of an answer that hold ads and can go.
  const AD_FIELDS = ['adPlacements', 'playerAds'];
  // Items of a row or a list that are ads: the whole item goes.
  // (An ad slot in the rows, such as the sponsored banner at the top of the home, goes too; the player's own ad
  // slots, under adSlots, stay.)
  const AD_ITEMS = [
    'adSlotRenderer', 'tvMastheadRenderer', 'promotedVideoRenderer', 'compactPromotedVideoRenderer',
    'promotedSparklesWebRenderer', 'searchPyvRenderer', 'bannerPromoRenderer', 'statementBannerRenderer',
    'brandVideoShelfRenderer', 'brandVideoSingletonRenderer',
  ];
  const adItem = (item) => item && typeof item === 'object' && AD_ITEMS.find((k) => k in item);
  // What was done so far, to check from the WebView's DevTools.
  const seen = window.nimbusAds = { answers: 0, removed: {}, skipped: 0 };
  const count = (k) => { seen.removed[k] = (seen.removed[k] || 0) + 1; };

  const lengths = new Map(); // video id -> its length in seconds, from the player's answers

  function clean(node, depth) {
    if (!node || typeof node !== 'object' || depth > 60) return;
    if (Array.isArray(node)) {
      for (let i = node.length - 1; i >= 0; i--) {
        const k = adItem(node[i]);
        if (k) { node.splice(i, 1); count(k); }
        else clean(node[i], depth + 1);
      }
      return;
    }
    for (const k of AD_FIELDS) if (k in node) { delete node[k]; count(k); }
    const details = node.videoDetails;
    if (details && details.videoId && Number(details.lengthSeconds) > 0) {
      lengths.set(details.videoId, Number(details.lengthSeconds));
    }
    for (const k in node) {
      const v = node[k];
      if (v && typeof v === 'object' && k !== 'adSlots') clean(v, depth + 1);
    }
  }
  // Only YouTube's own answers (they all carry a responseContext), never the rest of what the page parses.
  const fromYouTube = (v) => v && typeof v === 'object' && !Array.isArray(v)
    && ('responseContext' in v || 'playerResponse' in v || 'adPlacements' in v);
  const filter = (v) => {
    if (fromYouTube(v)) {
      seen.answers++;
      try { clean(v, 0); } catch (e) { /* an answer shaped otherwise is left as it came */ }
    }
    return v;
  };

  const parse = JSON.parse;
  JSON.parse = function (text, reviver) {
    return filter(parse.call(this, text, reviver));
  };
  if (window.Response) {
    const json = Response.prototype.json;
    Response.prototype.json = function () {
      return json.call(this).then(filter);
    };
  }

  // The ad slots' ads: four times a second, a video that is not the one asked for is taken to its end.
  let silenced = null; // the video we muted for an ad, to give its sound back after
  setInterval(() => {
    const id = /[?&]v=([\w-]{11})/.exec(location.hash);
    const length = id && lengths.get(id[1]);
    for (const video of document.querySelectorAll('video')) {
      const d = video.duration;
      const ad = length > 0 && Number.isFinite(d) && d > 0 && Math.abs(d - length) > 3;
      if (ad) {
        if (!video.muted) { video.muted = true; silenced = video; }
        if (video.readyState > 0 && video.currentTime < d - 0.5) {
          video.currentTime = d - 0.1;
          seen.skipped++;
        }
      } else if (video === silenced) {
        video.muted = false;
        silenced = null;
      }
    }
  }, 250);

  // « Quitter YouTube » closes the window, as on a TV: here that means back to the home screen.
  window.close = () => window.NimbusBox && window.NimbusBox.exit();
})();
