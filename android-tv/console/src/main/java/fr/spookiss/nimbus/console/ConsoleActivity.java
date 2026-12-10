package fr.spookiss.nimbus.console;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Console: the games of the TV box, by system, each started with the right emulator. The page (assets/console)
 * draws everything; this activity reads Console/ on the phone's storage, knows which emulators are installed and
 * how each one takes a game, and turns a controller into the remote the page understands (A = OK, B = Back,
 * stick and cross = arrows). Like the box's home screen, it fills the picture and keeps the phone awake on a TV.
 */
public class ConsoleActivity extends Activity {
    private static final String PAGE = "file:///android_asset/console/index.html";

    /** A system: its folder in Console/, the file types it reads, and the emulator (with its core) that plays it. */
    private static final class Sys {
        final String dir, emulator, core;
        final Set<String> ext;
        Sys(String dir, String emulator, String core, String... ext) {
            this.dir = dir; this.emulator = emulator; this.core = core;
            this.ext = new HashSet<>(Arrays.asList(ext));
        }
    }

    private static final Map<String, Sys> SYSTEMS = new LinkedHashMap<>();
    static {
        for (Sys s : new Sys[]{
                new Sys("nes", "retroarch", "fceumm", "nes", "fds", "unf", "zip"),
                new Sys("snes", "retroarch", "snes9x", "sfc", "smc", "zip"),
                new Sys("n64", "retroarch", "mupen64plus_next_gles3", "z64", "n64", "v64", "zip"),
                new Sys("gb", "retroarch", "gambatte", "gb", "zip"),
                new Sys("gbc", "retroarch", "gambatte", "gbc", "zip"),
                new Sys("gba", "retroarch", "mgba", "gba", "zip"),
                new Sys("nds", "drastic", null, "nds", "zip"),
                new Sys("md", "retroarch", "genesis_plus_gx", "md", "gen", "smd", "bin", "zip"),
                new Sys("sms", "retroarch", "genesis_plus_gx", "sms", "zip"),
                new Sys("gg", "retroarch", "genesis_plus_gx", "gg", "zip"),
                new Sys("psx", "retroarch", "swanstation", "cue", "chd", "pbp", "m3u", "ccd"),
                new Sys("psp", "ppsspp", null, "iso", "cso", "chd", "pbp"),
                new Sys("gc", "dolphin", null, "iso", "gcm", "rvz", "ciso", "gcz"),
                new Sys("wii", "dolphin", null, "wbfs", "iso", "rvz", "wia", "ciso", "gcz"),
                new Sys("pce", "retroarch", "mednafen_pce_fast", "pce", "cue", "chd", "zip"),
                new Sys("a2600", "retroarch", "stella2014", "a26", "bin", "zip"),
        }) SYSTEMS.put(s.dir, s);
    }

    /** Emulator apps, in order of preference. */
    private static final Map<String, String[]> EMULATORS = new LinkedHashMap<>();
    static {
        EMULATORS.put("retroarch", new String[]{"com.retroarch.aarch64", "com.retroarch"});
        EMULATORS.put("ppsspp", new String[]{"org.ppsspp.ppssppgold", "org.ppsspp.ppsspp"});
        EMULATORS.put("drastic", new String[]{"com.dsemu.drastic"});
        EMULATORS.put("dolphin", new String[]{"org.dolphinemu.dolphinemu"});
    }

    private WebView web;
    private DisplayManager displays;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final DisplayManager.DisplayListener screens = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { stayAwake(); }
        @Override public void onDisplayRemoved(int id) { stayAwake(); }
        @Override public void onDisplayChanged(int id) { }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // recently played, in localStorage
        s.setAllowFileAccess(true); // the covers in Console/covers/
        s.setSupportZoom(false);
        web.setBackgroundColor(0xFF0B1020);
        web.addJavascriptInterface(new Bridge(), "Console");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return true; // the page never navigates away
            }
        });
        setContentView(web);
        fullScreen();
        orient();
        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        displays.registerDisplayListener(screens, null);
        stayAwake();
        web.requestFocus();
        web.loadUrl(PAGE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        js("window.consoleShown && consoleShown()"); // back from a game, or files added from the computer
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        displays.unregisterDisplayListener(screens);
        web.destroy();
        super.onDestroy();
    }

    // ---- Controller and remote ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean up = e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled();
        switch (code) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_ESCAPE:
                if (up) back();
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BUTTON_START:
                return super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(),
                        KeyEvent.KEYCODE_ENTER, e.getRepeatCount(), e.getMetaState()));
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1: // shoulder buttons jump a whole system
                if (e.getAction() == KeyEvent.ACTION_DOWN)
                    js("window.consoleShoulder && consoleShoulder(" + (code == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1) + ")");
                return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** The page closes what is open (it answers true); on the library itself, Back leaves the Console. */
    private void back() {
        web.evaluateJavascript("window.consoleBack ? consoleBack() : false", v -> {
            if (!"true".equals(v)) finish();
        });
    }

    // A controller's cross and left stick come as motion, not keys: turned into arrow presses, one per push,
    // repeating while held.
    private int heldKey = 0;
    private final Runnable repeat = new Runnable() {
        @Override
        public void run() {
            if (heldKey == 0) return;
            press(heldKey);
            main.postDelayed(this, 110);
        }
    };

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && e.getAction() == MotionEvent.ACTION_MOVE) {
            float x = e.getAxisValue(MotionEvent.AXIS_HAT_X), y = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
            if (Math.abs(x) < 0.5f && Math.abs(y) < 0.5f) {
                x = e.getAxisValue(MotionEvent.AXIS_X);
                y = e.getAxisValue(MotionEvent.AXIS_Y);
            }
            int key = Math.abs(x) > Math.abs(y)
                    ? (x > 0.6f ? KeyEvent.KEYCODE_DPAD_RIGHT : x < -0.6f ? KeyEvent.KEYCODE_DPAD_LEFT : 0)
                    : (y > 0.6f ? KeyEvent.KEYCODE_DPAD_DOWN : y < -0.6f ? KeyEvent.KEYCODE_DPAD_UP : 0);
            if (key != heldKey) {
                main.removeCallbacks(repeat);
                heldKey = key;
                if (key != 0) {
                    press(key);
                    main.postDelayed(repeat, 380);
                }
            }
            return true;
        }
        return super.dispatchGenericMotionEvent(e);
    }

    private void press(int key) {
        long now = SystemClock.uptimeMillis();
        super.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0));
        super.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0));
    }

    // ---- Screen ----

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) fullScreen();
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        orient();
        stayAwake();
    }

    /** No status or navigation bar (a swipe brings them back for a moment), and the page under the camera cutout. */
    private void fullScreen() {
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars == null) return;
            bars.hide(WindowInsets.Type.systemBars());
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    private boolean onBuiltInScreen() {
        return getWindowManager().getDefaultDisplay().getDisplayId() == Display.DEFAULT_DISPLAY;
    }

    /** Landscape on the phone's own screen; on another display (DeX), no lock, or DeX keeps it phone-sized. */
    private void orient() {
        setRequestedOrientation(onBuiltInScreen()
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    /** Awake while a TV shows the phone, or its sleep would blank the TV. */
    private void stayAwake() {
        boolean tv = !onBuiltInScreen()
                || displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).length > 0;
        if (tv) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void js(String code) {
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(code, null);
        });
    }

    // ---- Games ----

    private static boolean canRead() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    /** Console/ with one folder per system and a note on what goes where, made the first time. */
    private static void prepare(File root) {
        root.mkdirs();
        new File(root, "covers").mkdirs();
        for (String dir : SYSTEMS.keySet()) new File(root, dir).mkdirs();
        File note = new File(root, "LISEZ-MOI.txt");
        if (note.exists()) return;
        String text = "Console : un dossier par console, tes fichiers de jeux dedans.\n\n"
                + "nes  NES          snes  Super Nintendo   n64  Nintendo 64\n"
                + "gb   Game Boy     gbc   Game Boy Color   gba  Game Boy Advance\n"
                + "nds  Nintendo DS  md    Mega Drive       sms  Master System\n"
                + "gg   Game Gear    psx   PlayStation      psp  PSP\n"
                + "gc   GameCube     wii   Wii              pce  PC Engine\n"
                + "a2600  Atari 2600\n\n"
                + "Jaquettes (facultatives) : covers/<nom du fichier sans extension>.png ou .jpg\n";
        try (FileOutputStream out = new FileOutputStream(note)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    /** "Tobu Tobu Girl (World) [!]" -> "Tobu Tobu Girl" */
    private static String title(String file) {
        String t = file.replaceAll("\\.[^.]+$", "").replaceAll("\\s*[\\(\\[][^\\)\\]]*[\\)\\]]", "").replace('_', ' ').trim();
        return t.isEmpty() ? file : t;
    }

    private static String cover(File root, File game) {
        String base = game.getName().replaceAll("\\.[^.]+$", "");
        for (File dir : new File[]{new File(root, "covers"), game.getParentFile()}) {
            for (String ext : new String[]{"png", "jpg", "jpeg", "webp"}) {
                File c = new File(dir, base + "." + ext);
                if (c.isFile()) return Uri.fromFile(c).toString();
            }
        }
        return null;
    }

    private static void scan(File root, Sys sys, File dir, int depth, JSONArray out) throws JSONException {
        File[] files = dir.listFiles();
        if (files == null) return;
        Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : files) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth == 0) scan(root, sys, f, 1, out); // a multi-file game in its own folder
                continue;
            }
            String ext = f.getName().contains(".") ? f.getName().substring(f.getName().lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
            if (!sys.ext.contains(ext)) continue;
            if (sys.dir.equals("psx") && ext.equals("bin")) continue; // the tracks of a .cue
            out.put(new JSONObject()
                    .put("system", sys.dir)
                    .put("name", title(f.getName()))
                    .put("file", f.getName())
                    .put("path", f.getAbsolutePath())
                    .put("cover", cover(root, f))
                    .put("size", f.length())
                    .put("added", f.lastModified()));
        }
    }

    private String installed(String emulator) {
        PackageManager pm = getPackageManager();
        for (String pkg : EMULATORS.get(emulator)) {
            try {
                pm.getPackageInfo(pkg, 0);
                return pkg;
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        return null;
    }

    /** Whether an app may read Console/ by path: all-files access, or the legacy storage permission before Android 11. */
    private boolean readsFiles(String pkg) {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
            java.util.List<String> asked = info.requestedPermissions == null
                    ? java.util.Collections.emptyList() : Arrays.asList(info.requestedPermissions);
            if (asked.contains("android.permission.MANAGE_EXTERNAL_STORAGE")) return true;
            return asked.contains("android.permission.READ_EXTERNAL_STORAGE")
                    && (Build.VERSION.SDK_INT < 30 || info.applicationInfo.targetSdkVersion < 30);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** The intent that starts this game in its emulator. */
    private Intent launch(Sys sys, File game, String pkg) throws Exception {
        switch (sys.emulator) {
            case "retroarch": { // as ES-DE starts it: game, core and config as extras
                // The Play Store build has no storage permission (it only reads its own folders): it gets the game as
                // a granted content:// document, which it opens since 1.22. Builds that can read files get the path.
                String rom = game.getAbsolutePath();
                int grant = 0;
                if (!readsFiles(pkg)) {
                    Uri uri = GameFiles.uriFor(game);
                    grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    grantUriPermission(pkg, GameFiles.folderUri(game),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                    rom = uri.toString();
                    grant = Intent.FLAG_GRANT_READ_URI_PERMISSION;
                }
                return new Intent(Intent.ACTION_MAIN)
                        .setClassName(pkg, "com.retroarch.browser.retroactivity.RetroActivityFuture")
                        .putExtra("ROM", rom)
                        .putExtra("LIBRETRO", "/data/data/" + pkg + "/cores/" + sys.core + "_libretro_android.so")
                        .putExtra("CONFIGFILE", Environment.getExternalStorageDirectory() + "/Android/data/" + pkg + "/files/retroarch.cfg")
                        .putExtra("QUITFOCUS", "")
                        .addFlags(grant | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY);
            }
            case "drastic":
                return new Intent(Intent.ACTION_MAIN)
                        .setClassName(pkg, "com.dsemu.drastic.DraSticActivity")
                        .putExtra("GAMEPATH", game.getAbsolutePath())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            case "ppsspp": {
                Uri uri = GameFiles.uriFor(game);
                grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                return new Intent(Intent.ACTION_VIEW)
                        .setClassName(pkg, "org.ppsspp.ppsspp.PpssppActivity")
                        .setDataAndType(uri, "application/octet-stream")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            }
            case "dolphin": {
                Uri uri = GameFiles.uriFor(game);
                grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                return new Intent(Intent.ACTION_MAIN)
                        .setClassName(pkg, "org.dolphinemu.dolphinemu.ui.main.MainActivity")
                        .putExtra("AutoStartFile", uri.toString())
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            }
        }
        throw new IllegalArgumentException(sys.emulator);
    }

    /** Answers an asynchronous call of the page: consoleReply(id, ok, text). */
    private void reply(int id, boolean ok, String text) {
        js("window.consoleReply && consoleReply(" + id + "," + ok + "," + JSONObject.quote(text) + ")");
    }

    /** window.Console in the page. Called off the UI thread. */
    private class Bridge {
        /** {access, root, games: [{system, name, file, path, cover, size, added}]}; makes Console/ the first time. */
        @JavascriptInterface
        public String library() throws JSONException {
            File root = GameFiles.root();
            JSONObject res = new JSONObject().put("root", root.getAbsolutePath()).put("access", canRead());
            JSONArray games = new JSONArray();
            if (canRead()) {
                prepare(root);
                for (Sys sys : SYSTEMS.values()) scan(root, sys, new File(root, sys.dir), 0, games);
            }
            return res.put("games", games).toString();
        }

        /** {system: {emulator, core, pkg (null when missing), store}} for every system. */
        @JavascriptInterface
        public String emulators() throws JSONException {
            JSONObject res = new JSONObject();
            for (Sys sys : SYSTEMS.values()) {
                String pkg = installed(sys.emulator);
                res.put(sys.dir, new JSONObject()
                        .put("emulator", sys.emulator)
                        .put("core", sys.core == null ? JSONObject.NULL : sys.core)
                        .put("pkg", pkg == null ? JSONObject.NULL : pkg)
                        .put("store", EMULATORS.get(sys.emulator)[EMULATORS.get(sys.emulator).length - 1]));
            }
            return res.toString();
        }

        /** Starts a game, answered with consoleReply(id, ok, message). */
        @JavascriptInterface
        public void play(int id, String system, String path) {
            runOnUiThread(() -> {
                Sys sys = SYSTEMS.get(system);
                File game = path == null ? null : new File(path);
                if (sys == null || game == null || !game.isFile()) {
                    reply(id, false, "Le fichier du jeu est introuvable.");
                    return;
                }
                String pkg = installed(sys.emulator);
                if (pkg == null) {
                    reply(id, false, "missing:" + sys.emulator);
                    return;
                }
                try {
                    startActivity(launch(sys, game, pkg));
                    reply(id, true, pkg);
                } catch (ActivityNotFoundException e) {
                    reply(id, false, "L’émulateur n’a pas pu s’ouvrir (" + pkg + ").");
                } catch (Exception e) {
                    reply(id, false, String.valueOf(e.getMessage()));
                }
            });
        }

        /** The emulator's page in the Play Store, where the user presses Install. */
        @JavascriptInterface
        public void store(String pkg) {
            if (pkg == null || !pkg.matches("[a-zA-Z0-9_.]+")) return;
            runOnUiThread(() -> {
                Uri page = Uri.parse("market://details?id=" + pkg);
                // The Play Store itself: with another store installed (Aurora…), a bare market:// link asks which
                // app to open it with, a dialog the remote handles badly.
                for (Intent i : new Intent[]{
                        new Intent(Intent.ACTION_VIEW, page).setPackage("com.android.vending"),
                        new Intent(Intent.ACTION_VIEW, page),
                        new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg))}) {
                    try {
                        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    } catch (ActivityNotFoundException ignored) {
                    }
                }
            });
        }

        /** Android's "all files" switch for this app, when Console/ cannot be read yet. */
        @JavascriptInterface
        public void askAccess() {
            if (Build.VERSION.SDK_INT < 30) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (ActivityNotFoundException e) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
            });
        }
    }
}
