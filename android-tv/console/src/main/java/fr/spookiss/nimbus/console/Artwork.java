package fr.spookiss.nimbus.console;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.JsonReader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Game pictures from libretro-thumbnails (github.com/libretro-thumbnails, the collection RetroArch uses): for each
 * game without a cover, the closest name in its console's box-art index, then the box art into Console/covers/ and
 * the in-game screenshot (or the title screen) into Console/captures/, under the game's own file name. A picture the
 * user put there is never replaced. Games not found are tried again after two weeks.
 */
final class Artwork {
    private static final String RAW = "https://raw.githubusercontent.com/libretro-thumbnails/";
    private static final String API = "https://api.github.com/repos/libretro-thumbnails/";
    private static final long INDEX_AGE = 30L * 24 * 3600 * 1000, MISS_AGE = 14L * 24 * 3600 * 1000;
    static final String[] IMAGE = {"png", "jpg", "jpeg", "webp"};

    private static Artwork instance;

    private final Context ctx;
    private final SharedPreferences misses;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Set<String> queued = Collections.synchronizedSet(new HashSet<String>());
    private final Map<String, List<String>> indexes = new HashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();

    static synchronized Artwork get(Context c) {
        if (instance == null) instance = new Artwork(c.getApplicationContext());
        return instance;
    }

    private Artwork(Context ctx) {
        this.ctx = ctx;
        this.misses = ctx.getSharedPreferences("artwork-misses", Context.MODE_PRIVATE);
    }

    /** Called (on the worker thread) after a batch that brought new pictures. */
    synchronized void listen(Runnable r) {
        listeners.add(r);
    }

    synchronized void unlisten(Runnable r) {
        listeners.remove(r);
    }

    /** The repository of a system's pictures, null when there is none worth asking (arcade: names, not zips). */
    static String repo(String system, String ext) {
        switch (system) {
            case "nes": return "Nintendo_-_Nintendo_Entertainment_System";
            case "snes": return "Nintendo_-_Super_Nintendo_Entertainment_System";
            case "n64": return "Nintendo_-_Nintendo_64";
            case "gb": return "Nintendo_-_Game_Boy";
            case "gbc": return "Nintendo_-_Game_Boy_Color";
            case "gba": return "Nintendo_-_Game_Boy_Advance";
            case "nds": return "Nintendo_-_Nintendo_DS";
            case "3ds": return "Nintendo_-_Nintendo_3DS";
            case "gc": return "Nintendo_-_GameCube";
            case "wii": return "Nintendo_-_Wii";
            case "md": return "Sega_-_Mega_Drive_-_Genesis";
            case "sms": return "Sega_-_Master_System_-_Mark_III";
            case "gg": return "Sega_-_Game_Gear";
            case "saturn": return "Sega_-_Saturn";
            case "dc": return "Sega_-_Dreamcast";
            case "psx": return "Sony_-_PlayStation";
            case "ps2": return "Sony_-_PlayStation_2";
            case "psp": return "Sony_-_PlayStation_Portable";
            case "a2600": return "Atari_-_2600";
            case "pce":
                if (ext.equals("cue") || ext.equals("chd")) return "NEC_-_PC_Engine_CD_-_TurboGrafx-CD";
                if (ext.equals("sgx")) return "NEC_-_PC_Engine_SuperGrafx";
                return "NEC_-_PC_Engine_-_TurboGrafx_16";
            default: return null;
        }
    }

    /** Queues the games of a library listing ({system, file, path, cover}) that have no cover yet. */
    void fetch(JSONArray games) {
        final List<JSONObject> todo = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < games.length(); i++) {
            JSONObject g = games.optJSONObject(i);
            if (g == null || !g.isNull("cover")) continue;
            String path = g.optString("path");
            if (now - misses.getLong(path, 0) < MISS_AGE || !queued.add(path)) continue;
            todo.add(g);
        }
        if (todo.isEmpty()) return;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                boolean any = false;
                for (JSONObject g : todo) {
                    try {
                        any |= fetchOne(g);
                    } catch (Throwable ignored) {
                    } finally {
                        queued.remove(g.optString("path"));
                    }
                }
                if (any) {
                    List<Runnable> copy;
                    synchronized (Artwork.this) {
                        copy = new ArrayList<>(listeners);
                    }
                    for (Runnable r : copy) r.run();
                }
            }
        });
    }

    private boolean fetchOne(JSONObject g) throws IOException {
        File root = GameFiles.root();
        String file = g.optString("file");
        String base = file.replaceAll("\\.[^.]+$", "");
        String ext = file.contains(".") ? file.substring(file.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        String repo = repo(g.optString("system"), ext);
        if (repo == null) return false;
        List<String> names = index(repo);
        if (names == null) return false; // GitHub said no for now (rate limit, offline): next time
        String name = best(names, base);
        if (name == null) {
            misses.edit().putLong(g.optString("path"), System.currentTimeMillis()).apply();
            return false;
        }
        boolean got = download(repo, "Named_Boxarts", name, new File(root, "covers/" + base + ".png"));
        if (!has(new File(root, "captures"), base)) {
            if (!download(repo, "Named_Snaps", name, new File(root, "captures/" + base + ".png"))) {
                download(repo, "Named_Titles", name, new File(root, "captures/" + base + ".png"));
            }
        }
        if (!got) misses.edit().putLong(g.optString("path"), System.currentTimeMillis()).apply();
        return got;
    }

    static boolean has(File dir, String base) {
        for (String e : IMAGE) if (new File(dir, base + "." + e).isFile()) return true;
        return false;
    }

    // ---- The box-art index of a repository: file names without ".png", kept a month in the app's cache ----

    private List<String> index(String repo) {
        synchronized (indexes) {
            if (indexes.containsKey(repo)) return indexes.get(repo);
        }
        File cache = new File(ctx.getCacheDir(), "artwork/" + repo + ".txt");
        List<String> names = null;
        if (cache.isFile() && System.currentTimeMillis() - cache.lastModified() < INDEX_AGE) names = read(cache);
        if (names == null) {
            try {
                names = remoteIndex(repo);
                cache.getParentFile().mkdirs();
                try (FileWriter w = new FileWriter(cache)) {
                    for (String n : names) w.write(n + "\n");
                }
            } catch (IOException e) {
                names = cache.isFile() ? read(cache) : null; // an old index beats none
            }
        }
        if (names != null) {
            synchronized (indexes) {
                indexes.put(repo, names);
            }
        }
        return names;
    }

    private static List<String> read(File f) {
        List<String> out = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new FileReader(f))) {
            for (String l; (l = r.readLine()) != null; ) if (!l.isEmpty()) out.add(l);
            return out;
        } catch (IOException e) {
            return null;
        }
    }

    /** Two calls: the repository's top tree (for the Named_Boxarts folder), then that folder's file names. */
    private static List<String> remoteIndex(String repo) throws IOException {
        String sha = null;
        HttpURLConnection c = open(API + repo + "/git/trees/master");
        try (JsonReader r = new JsonReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            r.beginObject();
            while (r.hasNext()) {
                if (!r.nextName().equals("tree")) {
                    r.skipValue();
                    continue;
                }
                r.beginArray();
                while (r.hasNext()) {
                    String path = null, id = null;
                    r.beginObject();
                    while (r.hasNext()) {
                        String k = r.nextName();
                        if (k.equals("path")) path = r.nextString();
                        else if (k.equals("sha")) id = r.nextString();
                        else r.skipValue();
                    }
                    r.endObject();
                    if ("Named_Boxarts".equals(path)) sha = id;
                }
                r.endArray();
            }
        } finally {
            c.disconnect();
        }
        if (sha == null) throw new IOException("pas de Named_Boxarts dans " + repo);
        List<String> names = new ArrayList<>();
        c = open(API + repo + "/git/trees/" + sha);
        try (JsonReader r = new JsonReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            r.beginObject();
            while (r.hasNext()) {
                if (!r.nextName().equals("tree")) {
                    r.skipValue();
                    continue;
                }
                r.beginArray();
                while (r.hasNext()) {
                    r.beginObject();
                    while (r.hasNext()) {
                        if (r.nextName().equals("path")) {
                            String p = r.nextString();
                            if (p.endsWith(".png")) names.add(p.substring(0, p.length() - 4));
                        } else {
                            r.skipValue();
                        }
                    }
                    r.endObject();
                }
                r.endArray();
            }
        } finally {
            c.disconnect();
        }
        return names;
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "nimbus-console");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        if (c.getResponseCode() != 200) {
            int code = c.getResponseCode();
            c.disconnect();
            throw new IOException("HTTP " + code + " " + url);
        }
        return c;
    }

    private static boolean download(String repo, String kind, String name, File to) {
        if (to.isFile()) return true;
        File part = new File(to.getParentFile(), "." + to.getName() + ".part");
        try {
            to.getParentFile().mkdirs();
            HttpURLConnection c = open(RAW + repo + "/master/" + kind + "/"
                    + URLEncoder.encode(name + ".png", "UTF-8").replace("+", "%20"));
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[64 * 1024];
                long total = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    total += n;
                    if (total > 16L * 1024 * 1024) throw new IOException("image trop grande");
                    out.write(buf, 0, n);
                }
            } finally {
                c.disconnect();
            }
            return part.renameTo(to);
        } catch (IOException e) {
            part.delete();
            return false;
        }
    }

    // ---- Name matching ----

    /** The index entry for a game's file name: the same name, else the same title with the best tags, or null. */
    static String best(List<String> names, String base) {
        String exact = base.replaceAll("[&*/:`<>?\\\\|\"]", "_"); // how libretro-thumbnails spells file names
        String want = norm(base);
        if (want.isEmpty()) return null;
        Set<String> mine = tags(base);
        String best = null;
        int bestScore = Integer.MIN_VALUE;
        for (String n : names) {
            if (n.equals(exact)) return n;
            if (!norm(n).equals(want)) continue;
            int score = 0;
            Set<String> t = tags(n);
            for (String tag : t) {
                if (mine.contains(tag)) score += 10;
                switch (tag) {
                    case "france": case "fr": score += 6; break;
                    case "europe": score += 5; break;
                    case "usa": case "world": score += 4; break;
                    case "japan": score += 1; break;
                    case "beta": case "proto": case "demo": case "sample": case "hack": case "pirate": case "unl":
                    case "kiosk": case "prototype": score -= 20; break;
                    default:
                        if (tag.contains("virtual console") || tag.contains("switch online") || tag.contains("collection")) {
                            score -= 5; // a re-release: the original box first
                        }
                        break;
                }
            }
            score -= t.size(); // the plainest name wins a tie
            if (score > bestScore || (score == bestScore && n.compareTo(best) > 0)) { // then the latest build
                best = n;
                bestScore = score;
            }
        }
        return best;
    }

    /** "Legend of Zelda, The - A Link to the Past (USA)" and "The Legend of Zelda: A Link to the Past" alike. */
    static String norm(String s) {
        String t = s.replaceAll("\\([^)]*\\)|\\[[^\\]]*\\]", " ").trim();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(.*?),\\s*(the|a|an|le|la|les|l'|die|der|das)(\\s+-.*|\\s*:.*)?$", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(t);
        if (m.matches()) t = m.group(2) + " " + m.group(1) + (m.group(3) == null ? "" : m.group(3));
        t = Normalizer.normalize(t.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        // libretro-thumbnails spells & (and : / ?) as _: "Hit & Run", "Hit _ Run" and "Hit and Run" alike
        t = t.replaceAll("[^\\p{L}\\p{N}]+", " ").replaceAll("(^| )and(?= |$)", " ").replaceAll(" +", " ").trim();
        return t.replaceFirst("^(the|a|an|le|la|les|l|die|der|das) ", ""); // with or without its article
    }

    /** The lower-case words in a name's (…) and […] tags: "(USA, Europe) (Rev 1)" → usa, europe, rev 1. */
    static Set<String> tags(String s) {
        Set<String> out = new HashSet<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[(\\[]([^)\\]]*)[)\\]]").matcher(s);
        while (m.find()) {
            for (String part : m.group(1).split(",")) {
                String p = part.trim().toLowerCase(Locale.ROOT);
                if (!p.isEmpty()) out.add(p);
            }
        }
        return out;
    }
}
