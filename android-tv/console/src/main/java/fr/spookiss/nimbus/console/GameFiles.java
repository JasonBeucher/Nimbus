package fr.spookiss.nimbus.console;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * content://fr.spookiss.nimbus.console.games/tree/<folder>/document/<folder>/<file>: a game file, read-only, for the
 * emulators that open content:// addresses (RetroArch from the Play Store, PPSSPP, Dolphin). <folder> is the game's
 * folder under Console/ and each part is one encoded segment: the shape of a Storage Access Framework document picked
 * inside a folder. RetroArch needs that shape: it rebuilds a path ending in the file's own name (so the core knows the
 * type) and can open the files next to it (a .cue's .bin) once it is granted the folder.
 * Not exported: an emulator only reaches what it is granted.
 */
public class GameFiles extends ContentProvider {
    static final String AUTHORITY = "fr.spookiss.nimbus.console.games";

    static File root() {
        return new File(Environment.getExternalStorageDirectory(), "Console");
    }

    /** The game's folder under Console/, e.g. "nes" or "psx/Mon jeu". */
    private static String folderOf(File game) throws IOException {
        String base = root().getCanonicalPath() + File.separator;
        String dir = game.getCanonicalFile().getParent();
        if (dir == null || !(dir + File.separator).startsWith(base) || dir.length() <= base.length()) {
            throw new IOException("hors de Console/ : " + game);
        }
        return dir.substring(base.length());
    }

    /** The folder holding a game, to grant with FLAG_GRANT_PREFIX_URI_PERMISSION. */
    static Uri folderUri(File game) throws IOException {
        return new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("tree").appendPath(folderOf(game)).build();
    }

    static Uri uriFor(File game) throws IOException {
        String folder = folderOf(game);
        return folderUri(game).buildUpon().appendPath("document").appendPath(folder + "/" + game.getName()).build();
    }

    /** The file an address names, refusing anything outside its folder or outside Console/. */
    private static File fileFor(Uri uri) throws FileNotFoundException {
        java.util.List<String> parts = uri.getPathSegments();
        if (parts.size() != 4 || !"tree".equals(parts.get(0)) || !"document".equals(parts.get(2))
                || !parts.get(3).startsWith(parts.get(1) + "/")) {
            throw new FileNotFoundException(uri.toString());
        }
        try {
            File folder = new File(root(), parts.get(1)).getCanonicalFile();
            File f = new File(root(), parts.get(3)).getCanonicalFile();
            if (!folder.getPath().startsWith(root().getCanonicalPath() + File.separator)
                    || !f.getPath().startsWith(folder.getPath() + File.separator) || !f.isFile()) {
                throw new FileNotFoundException(uri.toString());
            }
            return f;
        } catch (IOException e) {
            throw new FileNotFoundException(uri.toString());
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && mode.contains("w")) throw new FileNotFoundException("lecture seule");
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        File f;
        try { f = fileFor(uri); } catch (FileNotFoundException e) { return null; }
        String[] cols = projection != null ? projection : new String[]{
                Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE,
                Document.COLUMN_MIME_TYPE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS};
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            switch (cols[i]) {  // the OpenableColumns names are the same strings as the Document ones
                case Document.COLUMN_DOCUMENT_ID: row[i] = uri.getLastPathSegment(); break;
                case Document.COLUMN_DISPLAY_NAME: row[i] = f.getName(); break;
                case Document.COLUMN_SIZE: row[i] = f.length(); break;
                case Document.COLUMN_MIME_TYPE: row[i] = getType(uri); break;
                case Document.COLUMN_LAST_MODIFIED: row[i] = f.lastModified(); break;
                case Document.COLUMN_FLAGS: row[i] = 0; break;
            }
        }
        c.addRow(row);
        return c;
    }

    @Override
    public String getType(Uri uri) {
        return "application/octet-stream";
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String sel, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String sel, String[] args) { throw new UnsupportedOperationException(); }
}
