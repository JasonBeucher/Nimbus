package fr.spookiss.nimbus.photos;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * The phone's photos and videos, read from MediaStore (read-only: nothing here writes, moves or deletes). One query
 * reads the few columns needed for every item, newest first; the page then asks for what it shows: the months and
 * albums, the days of one of them, and items a page at a time, never the whole library at once.
 *
 * A set is what the page browses: "all", a month ("m:2026-12"), an album ("a:<bucket id>"), or "souvenirs" (the
 * camera's photos, shuffled, for the slideshow).
 */
final class Library {
    /** One photo or video. Its key, "i123" or "v456", is how the page and the media server name it. */
    static final class Item {
        long id;
        boolean video;
        long taken; // ms
        int w, h; // as shown, after the photo's rotation
        long duration; // ms, videos
        long bucket;
        String album, name, mime, path;
        long size;
        int day; // LocalDate.toEpochDay() of taken, in the phone's time zone

        String key() { return (video ? "v" : "i") + id; }
    }

    static final class Album {
        long bucket;
        String name;
        final List<Integer> items = new ArrayList<>(); // indexes into all, newest first
    }

    final List<Item> all = new ArrayList<>();
    final Map<Long, Album> albums = new LinkedHashMap<>();
    private final Map<String, Item> byKey = new HashMap<>();
    private final Map<String, int[]> sets = new HashMap<>();

    static Uri uri(boolean video, long id) {
        return ContentUris.withAppendedId(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
    }

    /** Reads the whole index: a few columns per item, so tens of thousands of items take about a second. */
    static Library read(ContentResolver resolver) {
        Library lib = new Library();
        Uri files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL);
        String[] cols = {
                MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE,
                MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT,
                MediaStore.MediaColumns.ORIENTATION, MediaStore.MediaColumns.DURATION,
                MediaStore.MediaColumns.BUCKET_ID, MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.RELATIVE_PATH,
        };
        // Photos and videos, without the Console's own game covers and captures (Console/ on the same storage).
        String where = MediaStore.Files.FileColumns.MEDIA_TYPE + " IN (" + MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                + "," + MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO + ") AND (" + MediaStore.MediaColumns.RELATIVE_PATH
                + " IS NULL OR " + MediaStore.MediaColumns.RELATIVE_PATH + " NOT LIKE 'Console/%')";
        ZoneId zone = ZoneId.systemDefault();
        try (Cursor c = resolver.query(files, cols, where, null, null)) {
            if (c != null) {
                while (c.moveToNext()) {
                    Item it = new Item();
                    it.id = c.getLong(0);
                    it.video = c.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO;
                    long taken = c.isNull(2) ? 0 : c.getLong(2);
                    if (taken <= 0) taken = Math.max(c.getLong(3), c.getLong(4)) * 1000L;
                    it.taken = taken;
                    int w = c.getInt(5), h = c.getInt(6), rot = c.isNull(7) ? 0 : c.getInt(7);
                    boolean turned = rot == 90 || rot == 270;
                    it.w = turned ? h : w;
                    it.h = turned ? w : h;
                    it.duration = c.isNull(8) ? 0 : c.getLong(8);
                    it.bucket = c.getLong(9);
                    it.album = c.getString(10);
                    it.name = c.getString(11);
                    it.mime = c.getString(12);
                    it.size = c.getLong(13);
                    it.path = c.getString(14);
                    it.day = (int) Instant.ofEpochMilli(taken).atZone(zone).toLocalDate().toEpochDay();
                    lib.all.add(it);
                    lib.byKey.put(it.key(), it);
                }
            }
        }
        lib.all.sort((a, b) -> a.taken != b.taken ? Long.compare(b.taken, a.taken) : Long.compare(b.id, a.id));
        for (int i = 0; i < lib.all.size(); i++) {
            Item it = lib.all.get(i);
            Album a = lib.albums.get(it.bucket);
            if (a == null) {
                a = new Album();
                a.bucket = it.bucket;
                a.name = albumName(it.album, it.path);
                lib.albums.put(it.bucket, a);
            }
            a.items.add(i);
        }
        return lib;
    }

    /** Android's folder names in the words of the box. */
    static String albumName(String bucket, String path) {
        if (bucket == null) return "Sans dossier";
        switch (bucket) {
            case "Camera": return path != null && path.startsWith("DCIM/") ? "Appareil photo" : bucket;
            case "Screenshots": return "Captures d’écran";
            case "Screen recordings": return "Enregistrements d’écran";
            case "Download": return "Téléchargements";
            case "Pictures": return "Images";
            case "WhatsApp Images": return "WhatsApp";
            case "WhatsApp Video": return "Vidéos WhatsApp";
            case "Quick Share": return "Quick Share";
            case "Clipped images": return "Images découpées";
            default:
                // A folder an app named with an id ("bf8b6322f98f9b9d0fuj35"): a short, readable form of it.
                if (bucket.length() >= 16 && bucket.matches("[A-Za-z0-9_-]+") && bucket.matches(".*\\d.*")) {
                    boolean thumbs = path != null && path.toLowerCase(Locale.ROOT).contains("/thumbnail");
                    return (thumbs ? "Miniatures " : "Dossier ") + bucket.substring(0, 6);
                }
                return bucket;
        }
    }

    /** Screenshots and the like make poor covers and no slideshow. */
    private boolean snapshot(Item it) {
        String a = it.album == null ? "" : it.album.toLowerCase(Locale.ROOT);
        return a.contains("screenshot") || a.contains("screen record") || a.contains("capture");
    }

    /** The indexes (into all) of a set, newest first. */
    synchronized int[] set(String key) {
        int[] s = sets.get(key);
        if (s != null) return s;
        List<Integer> out = new ArrayList<>();
        if (key.equals("all")) {
            for (int i = 0; i < all.size(); i++) out.add(i);
        } else if (key.startsWith("m:")) {
            String month = key.substring(2);
            for (int i = 0; i < all.size(); i++) if (monthOf(all.get(i)).equals(month)) out.add(i);
        } else if (key.startsWith("a:")) {
            try {
                Album a = albums.get(Long.parseLong(key.substring(2)));
                if (a != null) out.addAll(a.items);
            } catch (NumberFormatException ignored) {
            }
        } else if (key.equals("souvenirs")) {
            // The camera's own photos (DCIM/Camera/, not an app's subfolder of it); with too few of them, every
            // photo but the screenshots, then every photo.
            for (int i = 0; i < all.size(); i++) if (!all.get(i).video && "DCIM/Camera/".equals(all.get(i).path)) out.add(i);
            if (out.size() < 20) {
                out.clear();
                for (int i = 0; i < all.size(); i++) if (!all.get(i).video && !snapshot(all.get(i))) out.add(i);
            }
            if (out.isEmpty()) for (int i = 0; i < all.size(); i++) if (!all.get(i).video) out.add(i);
            Collections.shuffle(out, new Random());
        }
        s = new int[out.size()];
        for (int i = 0; i < s.length; i++) s[i] = out.get(i);
        sets.put(key, s);
        return s;
    }

    private static String monthOf(Item it) {
        LocalDate d = LocalDate.ofEpochDay(it.day);
        return String.format(Locale.ROOT, "%04d-%02d", d.getYear(), d.getMonthValue());
    }

    /** Up to n covers spread over a set: photos first (not screenshots), then any photo, then anything. */
    private JSONArray covers(List<Integer> idx, int n) {
        List<Integer> good = new ArrayList<>(), photos = new ArrayList<>();
        for (int i : idx) {
            Item it = all.get(i);
            if (it.video) continue;
            photos.add(i);
            if (!snapshot(it)) good.add(i);
        }
        List<Integer> from = good.size() >= n ? good : photos.size() >= n ? photos : idx;
        JSONArray out = new JSONArray();
        int m = Math.min(n, from.size());
        for (int k = 0; k < m; k++) out.put(all.get(from.get(k * from.size() / m)).key());
        return out;
    }

    /** {count, photos, videos, months: [{key, n, photos, videos, covers}], albums: [{key, name, n, covers, latest}]} */
    synchronized String summary() throws JSONException {
        Map<String, List<Integer>> months = new LinkedHashMap<>();
        int videos = 0;
        for (int i = 0; i < all.size(); i++) {
            Item it = all.get(i);
            if (it.video) videos++;
            months.computeIfAbsent(monthOf(it), k -> new ArrayList<>()).add(i);
        }
        JSONArray ms = new JSONArray();
        for (Map.Entry<String, List<Integer>> e : months.entrySet()) {
            int v = 0;
            for (int i : e.getValue()) if (all.get(i).video) v++;
            ms.put(new JSONObject().put("key", "m:" + e.getKey()).put("month", e.getKey())
                    .put("n", e.getValue().size()).put("photos", e.getValue().size() - v).put("videos", v)
                    .put("covers", covers(e.getValue(), 3)));
        }
        // Albums: the camera first, then the most recently added to.
        List<Album> order = new ArrayList<>(albums.values());
        order.sort((a, b) -> {
            boolean ca = "Appareil photo".equals(a.name), cb = "Appareil photo".equals(b.name);
            if (ca != cb) return ca ? -1 : 1;
            return Long.compare(all.get(b.items.get(0)).taken, all.get(a.items.get(0)).taken);
        });
        JSONArray as = new JSONArray();
        for (Album a : order) {
            int v = 0;
            for (int i : a.items) if (all.get(i).video) v++;
            as.put(new JSONObject().put("key", "a:" + a.bucket).put("name", a.name).put("n", a.items.size())
                    .put("photos", a.items.size() - v).put("videos", v)
                    .put("covers", covers(a.items, 3)).put("latest", all.get(a.items.get(0)).taken));
        }
        return new JSONObject().put("count", all.size()).put("photos", all.size() - videos).put("videos", videos)
                .put("months", ms).put("albums", as).toString();
    }

    /** The days of a set, in order: [{d: "2026-12-09", n, v}] (v: how many of the n are videos). */
    synchronized String days(String key) throws JSONException {
        JSONArray out = new JSONArray();
        int day = Integer.MIN_VALUE, n = 0, v = 0;
        for (int i : set(key)) {
            Item it = all.get(i);
            if (it.day != day) {
                if (n > 0) out.put(new JSONObject().put("d", LocalDate.ofEpochDay(day).toString()).put("n", n).put("v", v));
                day = it.day;
                n = 0;
                v = 0;
            }
            n++;
            if (it.video) v++;
        }
        if (n > 0) out.put(new JSONObject().put("d", LocalDate.ofEpochDay(day).toString()).put("n", n).put("v", v));
        return out.toString();
    }

    /** A page of a set: [{k, ts, w, h, dur}]. */
    synchronized String items(String key, int offset, int count) throws JSONException {
        int[] s = set(key);
        JSONArray out = new JSONArray();
        for (int i = Math.max(0, offset); i < Math.min(s.length, offset + count); i++) out.put(brief(all.get(s[i])));
        return new JSONObject().put("offset", offset).put("total", s.length).put("items", out).toString();
    }

    private static JSONObject brief(Item it) throws JSONException {
        JSONObject o = new JSONObject().put("k", it.key()).put("ts", it.taken).put("w", it.w).put("h", it.h);
        if (it.video) o.put("dur", it.duration);
        return o;
    }

    synchronized Item find(String key) {
        return key == null ? null : byKey.get(key);
    }

    /** What the viewer's info panel shows: file, album, size, and the camera's settings for a photo. */
    static String info(ContentResolver resolver, Item it) throws JSONException {
        JSONObject o = brief(it).put("name", it.name).put("album", albumName(it.album, it.path))
                .put("path", it.path).put("size", it.size).put("mime", it.mime);
        if (!it.video) {
            try (InputStream in = resolver.openInputStream(uri(false, it.id))) {
                if (in != null) {
                    ExifInterface exif = new ExifInterface(in);
                    JSONObject cam = new JSONObject();
                    put(cam, "make", exif.getAttribute(ExifInterface.TAG_MAKE));
                    put(cam, "model", exif.getAttribute(ExifInterface.TAG_MODEL));
                    put(cam, "f", exif.getAttribute(ExifInterface.TAG_F_NUMBER));
                    put(cam, "exposure", exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME));
                    put(cam, "iso", exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS));
                    put(cam, "focal", exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH));
                    if (cam.length() > 0) o.put("camera", cam);
                }
            } catch (Exception ignored) { // a file that went away, or one without EXIF
            }
        }
        return o.toString();
    }

    private static void put(JSONObject o, String k, String v) throws JSONException {
        if (v != null && !v.trim().isEmpty()) o.put(k, v.trim());
    }
}
