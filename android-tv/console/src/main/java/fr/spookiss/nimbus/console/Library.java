package fr.spookiss.nimbus.console;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The games, for the home screen (its Console tile shows them): only apps signed like this one may read it
 * (permission fr.spookiss.nimbus.console.LIBRARY, signature level).
 *
 * content://fr.spookiss.nimbus.console.library/games: one row per game, the last played first, then the last added.
 *   Columns: path, title, system (folder name), system_name, cover and capture (content:// images, or null),
 *   played and added (ms since 1970, played 0 if never). Asking also fetches the pictures still missing; the games
 *   address then gets a change notice once they arrived.
 * content://fr.spookiss.nimbus.console.library/image/<path under Console/>: one of those images, read-only.
 */
public class Library extends ContentProvider {
    static final String AUTHORITY = "fr.spookiss.nimbus.console.library";
    static final Uri GAMES = Uri.parse("content://" + AUTHORITY + "/games");
    private static final String[] COLUMNS = {"path", "title", "system", "system_name", "cover", "capture", "played", "added"};

    /** Remembers when a game was started from the Console, for the order above. */
    static void played(Context c, String path) {
        prefs(c).edit().putLong(path, System.currentTimeMillis()).apply();
        c.getContentResolver().notifyChange(GAMES, null);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("played", Context.MODE_PRIVATE);
    }

    @Override
    public boolean onCreate() {
        final Context c = getContext();
        Artwork.get(c).listen(new Runnable() {
            @Override
            public void run() {
                c.getContentResolver().notifyChange(GAMES, null);
            }
        });
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        if (!"games".equals(uri.getLastPathSegment())) return null;
        MatrixCursor out = new MatrixCursor(projection != null ? projection : COLUMNS);
        try {
            JSONArray games = ConsoleActivity.games();
            Artwork.get(getContext()).fetch(games);
            SharedPreferences played = prefs(getContext());
            File root = GameFiles.root();
            List<Object[]> rows = new ArrayList<>();
            for (int i = 0; i < games.length(); i++) {
                JSONObject g = games.getJSONObject(i);
                File game = new File(g.getString("path"));
                String base = game.getName().replaceAll("\\.[^.]+$", "");
                rows.add(new Object[]{
                        g.getString("path"), g.getString("name"), g.getString("system"),
                        ConsoleActivity.systemName(g.getString("system")),
                        image(root, new File[]{new File(root, "covers"), game.getParentFile()}, base),
                        image(root, new File[]{new File(root, "captures")}, base),
                        played.getLong(g.getString("path"), 0), g.getLong("added")});
            }
            Collections.sort(rows, (a, b) -> {
                int p = Long.compare((Long) b[6], (Long) a[6]);
                return p != 0 ? p : Long.compare((Long) b[7], (Long) a[7]);
            });
            for (Object[] row : rows) {
                Object[] r = new Object[out.getColumnCount()];
                for (int i = 0; i < r.length; i++) {
                    int k = indexOf(out.getColumnName(i));
                    r[i] = k >= 0 ? row[k] : null;
                }
                out.addRow(r);
            }
        } catch (Exception ignored) {
        }
        out.setNotificationUri(getContext().getContentResolver(), GAMES);
        return out;
    }

    private static int indexOf(String column) {
        for (int i = 0; i < COLUMNS.length; i++) if (COLUMNS[i].equals(column)) return i;
        return -1;
    }

    /** content://…/image/<path under Console/> of the first picture named after the game in those folders. */
    private static String image(File root, File[] dirs, String base) {
        String top = root.getAbsolutePath() + File.separator;
        for (File dir : dirs) {
            for (String ext : Artwork.IMAGE) {
                File f = new File(dir, base + "." + ext);
                if (f.isFile() && f.getAbsolutePath().startsWith(top)) {
                    return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("image")
                            .appendPath(f.getAbsolutePath().substring(top.length())).build().toString();
                }
            }
        }
        return null;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        List<String> parts = uri.getPathSegments();
        if (parts.size() != 2 || !"image".equals(parts.get(0)) || (mode != null && mode.contains("w"))) {
            throw new FileNotFoundException(uri.toString());
        }
        try {
            File root = GameFiles.root().getCanonicalFile();
            File f = new File(root, parts.get(1)).getCanonicalFile();
            String name = f.getName().toLowerCase(Locale.ROOT);
            boolean picture = false;
            for (String ext : Artwork.IMAGE) picture |= name.endsWith("." + ext);
            if (!picture || !f.isFile() || !f.getPath().startsWith(root.getPath() + File.separator)) {
                throw new FileNotFoundException(uri.toString());
            }
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException e) {
            throw new FileNotFoundException(uri.toString());
        }
    }

    @Override
    public String getType(Uri uri) {
        String p = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".webp")) return "image/webp";
        if (p.endsWith(".jpg") || p.endsWith(".jpeg")) return "image/jpeg";
        return "vnd.android.cursor.dir/vnd." + AUTHORITY + ".games";
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String sel, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String sel, String[] args) { throw new UnsupportedOperationException(); }
}
