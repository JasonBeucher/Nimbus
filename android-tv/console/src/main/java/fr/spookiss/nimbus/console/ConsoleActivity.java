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
 * stick and cross = arrows, Y = close the running game). Like the box's home screen, it fills the picture and keeps the phone awake on a TV.
 */
public class ConsoleActivity extends Activity {
    private static final String PAGE = "file:///android_asset/console/index.html";

    /** A system: its folder in Console/, the file types it reads, and the emulator (with its core) that plays it. */
    static final class Sys {
        final String dir, emulator, core;
        final Set<String> ext;
        Sys(String dir, String emulator, String core, String... ext) {
            this.dir = dir; this.emulator = emulator; this.core = core;
            this.ext = new HashSet<>(Arrays.asList(ext));
        }
    }

    static final Map<String, Sys> SYSTEMS = new LinkedHashMap<>();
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
                // the cores the Play Store RetroArch offers (no SwanStation, Beetle PCE Fast nor Stella 2014 there)
                new Sys("psx", "retroarch", "pcsx_rearmed", "cue", "chd", "pbp", "m3u", "ccd"),
                new Sys("psp", "ppsspp", null, "iso", "cso", "chd", "pbp"),
                new Sys("gc", "dolphin", null, "iso", "gcm", "rvz", "ciso", "gcz"),
                new Sys("pce", "retroarch", "geargrafx", "pce", "sgx", "cue", "chd", "zip"),
                new Sys("a2600", "retroarch", "stella", "a26", "bin", "zip"),
                new Sys("dc", "retroarch", "flycast", "chd", "cdi", "gdi", "cue", "m3u"),
                new Sys("saturn", "retroarch", "mednafen_saturn", "chd", "cue", "ccd", "m3u"),
                new Sys("arcade", "retroarch", "fbneo", "zip", "7z"),
                new Sys("wii", "dolphin", null, "iso", "wbfs", "rvz", "wia", "gcz", "ciso", "wad"),
                new Sys("ps2", "armsx2", null, "iso", "chd", "cso", "bin", "gz"),
                new Sys("3ds", "azahar", null, "3ds", "cci", "cxi", "3dsx", "app"),
        }) SYSTEMS.put(s.dir, s);
    }

    /** Emulator apps, in order of preference. */
    static final Map<String, String[]> EMULATORS = new LinkedHashMap<>();
    static {
        EMULATORS.put("retroarch", new String[]{"com.retroarch.aarch64", "com.retroarch"});
        EMULATORS.put("ppsspp", new String[]{"org.ppsspp.ppssppgold", "org.ppsspp.ppsspp"});
        EMULATORS.put("drastic", new String[]{"com.dsemu.drastic"});
        EMULATORS.put("dolphin", new String[]{"org.dolphinemu.dolphinemu"});
        EMULATORS.put("armsx2", new String[]{"come.nanodata.armsx2"});
        // Azahar's Play Store build kept Lime3DS's package; the last one of each list is the one the Play Store has
        EMULATORS.put("azahar", new String[]{"org.azahar_emu.azahar", "io.github.lime3ds.android"});
    }

    private WebView web;
    private DisplayManager displays;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final DisplayManager.DisplayListener screens = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { stayAwake(); }
        @Override public void onDisplayRemoved(int id) { stayAwake(); }
        @Override public void onDisplayChanged(int id) { }
    };

    /** New pictures arrived (Artwork): the page lists the games again, now with them. */
    private final Runnable pictures = () -> js("window.consoleShown && consoleShown()");

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Artwork.get(this).listen(pictures);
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
        Artwork.get(this).unlisten(pictures);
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
            case KeyEvent.KEYCODE_BUTTON_Y: // closes the game still running, when it is the one selected
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0)
                    js("window.consoleClose && consoleClose()");
                return true;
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

    static boolean canRead() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    /** Console/ with one folder per system and a note on what goes where, made the first time. */
    private static void prepare(File root) {
        root.mkdirs();
        new File(root, "covers").mkdirs();
        new File(root, "captures").mkdirs();
        for (String dir : SYSTEMS.keySet()) new File(root, dir).mkdirs();
        File note = new File(root, "LISEZ-MOI.txt");
        String text = "Console : un dossier par console, tes fichiers de jeux dedans.\n\n"
                + "nes     NES           snes    Super Nintendo   n64     Nintendo 64\n"
                + "gb      Game Boy      gbc     Game Boy Color   gba     Game Boy Advance\n"
                + "nds     Nintendo DS   3ds     Nintendo 3DS     gc      GameCube\n"
                + "wii     Wii           md      Mega Drive       sms     Master System\n"
                + "gg      Game Gear     saturn  Saturn           dc      Dreamcast\n"
                + "psx     PlayStation   ps2     PlayStation 2    psp     PSP\n"
                + "pce     PC Engine     a2600   Atari 2600       arcade  Arcade (FinalBurn Neo)\n\n"
                + "BIOS (fichiers de ta propre console) : PlayStation 2 dans ARMSX2, Saturn et CD de PC Engine dans\n"
                + "Android/media/com.retroarch/RetroArch/system/.\n\n"
                + "Images : la Console télécharge seule la jaquette (covers/) et une capture (captures/) de chaque jeu,\n"
                + "depuis libretro-thumbnails, sous le nom du fichier du jeu. Une image que tu y mets toi-même est gardée.\n";
        try {  // rewritten when the list changes, as long as it is ours
            if (note.exists() && new String(java.nio.file.Files.readAllBytes(note.toPath()), StandardCharsets.UTF_8).equals(text)) return;
        } catch (Exception ignored) {
        }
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

    /** The game's screenshot in Console/captures/ (fetched by Artwork, or put there by hand), or null. */
    private static String capture(File root, File game) {
        String base = game.getName().replaceAll("\\.[^.]+$", "");
        for (String ext : new String[]{"png", "jpg", "jpeg", "webp"}) {
            File c = new File(new File(root, "captures"), base + "." + ext);
            if (c.isFile()) return Uri.fromFile(c).toString();
        }
        return null;
    }

    /** Every game of Console/ ({system, name, file, path, cover, capture, size, added}); empty without access. */
    static JSONArray games() throws JSONException {
        File root = GameFiles.root();
        JSONArray games = new JSONArray();
        if (canRead()) {
            prepare(root);
            for (Sys sys : SYSTEMS.values()) scan(root, sys, new File(root, sys.dir), 0, games);
        }
        return games;
    }

    /** "snes" → "Super Nintendo", for the home screen. */
    static String systemName(String dir) {
        switch (dir) {
            case "nes": return "NES";
            case "snes": return "Super Nintendo";
            case "n64": return "Nintendo 64";
            case "gb": return "Game Boy";
            case "gbc": return "Game Boy Color";
            case "gba": return "Game Boy Advance";
            case "nds": return "Nintendo DS";
            case "3ds": return "Nintendo 3DS";
            case "gc": return "GameCube";
            case "wii": return "Wii";
            case "md": return "Mega Drive";
            case "sms": return "Master System";
            case "gg": return "Game Gear";
            case "saturn": return "Saturn";
            case "dc": return "Dreamcast";
            case "psx": return "PlayStation";
            case "ps2": return "PlayStation 2";
            case "psp": return "PSP";
            case "pce": return "PC Engine";
            case "a2600": return "Atari 2600";
            case "arcade": return "Arcade";
            default: return dir;
        }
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
                    .put("capture", capture(root, f))
                    .put("size", f.length())
                    .put("added", f.lastModified()));
        }
    }

    static String installed(Context c, String emulator) {
        PackageManager pm = c.getPackageManager();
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
    private static boolean readsFiles(Context c, String pkg) {
        try {
            PackageInfo info = c.getPackageManager().getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
            java.util.List<String> asked = info.requestedPermissions == null
                    ? java.util.Collections.emptyList() : Arrays.asList(info.requestedPermissions);
            if (asked.contains("android.permission.MANAGE_EXTERNAL_STORAGE")) return true;
            return asked.contains("android.permission.READ_EXTERNAL_STORAGE")
                    && (Build.VERSION.SDK_INT < 30 || info.applicationInfo.targetSdkVersion < 30);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** The first of these activities the app has, or null: emulators rename theirs between versions. */
    private static String activity(Context c, String pkg, String... classes) {
        for (String cls : classes) {
            try {
                c.getPackageManager().getActivityInfo(new android.content.ComponentName(pkg, cls), 0);
                return cls;
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        return null;
    }

    /**
     * Force-stops an emulator: through nimbus-steampad or nimbus-panel (both run as the adb shell, which may), else
     * as a background process (refused while it holds the audio of a game left with Home). Whether it is gone.
     */
    private static boolean stopEmulator(Context c, String pkg) {
        boolean stopped = "ok".equals(steampad("stop " + pkg)) || "stopped".equals(daemon(47807, "stop " + pkg));
        if (!stopped) {
            ((android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).killBackgroundProcesses(pkg);
        }
        SystemClock.sleep(300);
        return stopped;
    }

    /** One command to nimbus-steampad on 127.0.0.1:47808 (it runs as the adb shell), its answer, or null. */
    private static String steampad(String command) {
        return daemon(47808, command);
    }

    /** One line to a box service on 127.0.0.1 (nimbus-steampad 47808, nimbus-panel 47807), its answer, or null. */
    private static String daemon(int port, String command) {
        final String[] answer = {null};
        Thread t = new Thread(() -> {
            try (java.net.Socket s = new java.net.Socket()) {
                s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 500);
                s.setSoTimeout(3000);
                s.getOutputStream().write((command + "\n").getBytes(StandardCharsets.UTF_8));
                answer[0] = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(),
                        StandardCharsets.UTF_8)).readLine();
            } catch (Exception ignored) {
            }
        });
        t.start();
        try {
            t.join(4000); // called on the main thread, where sockets are not allowed: a short wait instead
        } catch (InterruptedException ignored) {
        }
        return answer[0];
    }

    /**
     * Starts a game, or brings back the same game where it was when its emulator still holds it (left with Home or the
     * Steam button): the emulator's own launcher intent then only brings its task to the front, as its icon would.
     */
    static void start(Context c, Sys sys, File game, String pkg) throws Exception {
        android.content.SharedPreferences running = c.getSharedPreferences("running", Context.MODE_PRIVATE);
        String path = game.getAbsolutePath();
        if (path.equals(running.getString("game", null)) && pkg.equals(running.getString("pkg", null))
                && "yes".equals(steampad("playing " + pkg))) {
            Intent back = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (back != null) {
                c.startActivity(back.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
                return;
            }
        }
        c.startActivity(launch(c, sys, game, pkg));
        running.edit().putString("game", path).putString("pkg", pkg).putLong("started", System.currentTimeMillis()).apply();
    }

    /**
     * The game started from here (or from the home screen) that its emulator still holds, as {path, pkg, started (ms
     * since 1970, "0" if unknown)}, or null.
     * Asks nimbus-steampad, which sees the emulators' tasks: without it, nothing counts as running.
     */
    static String[] running(Context c) {
        android.content.SharedPreferences prefs = c.getSharedPreferences("running", Context.MODE_PRIVATE);
        String path = prefs.getString("game", null), pkg = prefs.getString("pkg", null);
        if (path == null || pkg == null) return null;
        String answer = steampad("playing " + pkg);
        if ("no".equals(answer)) prefs.edit().clear().apply(); // quit through the emulator's own menu
        return "yes".equals(answer) ? new String[]{path, pkg, String.valueOf(prefs.getLong("started", 0))} : null;
    }

    /** Ends the running game for good: its emulator is stopped, so the next start is a fresh one. */
    static boolean close(Context c, String pkg) {
        boolean stopped = stopEmulator(c, pkg);
        android.content.SharedPreferences prefs = c.getSharedPreferences("running", Context.MODE_PRIVATE);
        if (pkg.equals(prefs.getString("pkg", null))) prefs.edit().clear().apply();
        return stopped || "no".equals(steampad("playing " + pkg));
    }

    private static String or(String a, String b) {
        return a != null ? a : b;
    }

    /** The intent that starts this game in its emulator. */
    static Intent launch(Context c, Sys sys, File game, String pkg) throws Exception {
        switch (sys.emulator) {
            case "retroarch": { // as ES-DE starts it: game, core and config as extras
                // The Play Store build has no storage permission (it only reads its own folders): it gets the game as
                // a granted content:// document, which it opens since 1.22. Builds that can read files get the path.
                String rom = game.getAbsolutePath();
                int grant = 0;
                if (!readsFiles(c, pkg)) {
                    Uri uri = GameFiles.uriFor(game);
                    c.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    c.grantUriPermission(pkg, GameFiles.folderUri(game),
                            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                    rom = uri.toString();
                    grant = Intent.FLAG_GRANT_READ_URI_PERMISSION;
                }
                return new Intent(Intent.ACTION_MAIN)
                        .setClassName(pkg, "com.retroarch.browser.retroactivity.RetroActivityFuture")
                        .putExtra("ROM", rom)
                        .putExtra("LIBRETRO", "/data/data/" + pkg + "/cores/" + sys.core + "_libretro_android.so")
                        .putExtra("CONFIGFILE", Environment.getExternalStorageDirectory() + "/Android/data/" + pkg + "/files/retroarch.cfg")
                        // no QUITFOCUS (ES-DE passes it): RetroArch would quit as soon as Home is pressed, losing the game
                        // no NO_HISTORY: a game left with Home stays there, to be resumed
                        .addFlags(grant | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            }
            case "drastic":
                return new Intent(Intent.ACTION_MAIN)
                        .setClassName(pkg, "com.dsemu.drastic.DraSticActivity")
                        .putExtra("GAMEPATH", game.getAbsolutePath())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            case "ppsspp": {
                Uri uri = GameFiles.uriFor(game);
                c.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                return new Intent(Intent.ACTION_VIEW)
                        .setClassName(pkg, "org.ppsspp.ppsspp.PpssppActivity")
                        .setDataAndType(uri, "application/octet-stream")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            }
            case "dolphin": { // GameCube and Wii
                // Dolphin ignores every launch request while a game it started has not ended through its own
                // menu (left with Home, it stays in the background with that flag set): a fresh process each time
                stopEmulator(c, pkg);
                Uri uri = GameFiles.uriFor(game);
                c.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                return new Intent(Intent.ACTION_MAIN)
                        .setClassName(pkg, or(activity(c, pkg, "org.dolphinemu.dolphinemu.ui.main.TvMainActivity"),
                                "org.dolphinemu.dolphinemu.ui.main.MainActivity"))
                        .putExtra("AutoStartFile", uri.toString())
                        // a game left running in Dolphin would come back instead of this one
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            }
            case "armsx2": // as ES-DE: VIEW on the game
            case "azahar": {
                Uri uri = GameFiles.uriFor(game);
                c.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                String cls = sys.emulator.equals("armsx2")
                        ? activity(c, pkg, "com.armsx2.MainActivity", "kr.co.iefriends.pcsx2.MainActivity")
                        : activity(c, pkg, "org.citra.citra_emu.activities.EmulationActivity");
                Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                return cls != null ? i.setClassName(pkg, cls) : i.setPackage(pkg);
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
            JSONArray games = games();
            Artwork.get(ConsoleActivity.this).fetch(games); // the pictures still missing, in the background
            return res.put("games", games).toString();
        }

        /** {system: {emulator, core, pkg (null when missing), store}} for every system. */
        @JavascriptInterface
        public String emulators() throws JSONException {
            JSONObject res = new JSONObject();
            for (Sys sys : SYSTEMS.values()) {
                String pkg = installed(ConsoleActivity.this, sys.emulator);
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
                String pkg = installed(ConsoleActivity.this, sys.emulator);
                if (pkg == null) {
                    reply(id, false, "missing:" + sys.emulator);
                    return;
                }
                try {
                    start(ConsoleActivity.this, sys, game, pkg);
                    Library.played(ConsoleActivity.this, game.getAbsolutePath());
                    reply(id, true, pkg);
                } catch (ActivityNotFoundException e) {
                    reply(id, false, "L’émulateur n’a pas pu s’ouvrir (" + pkg + ").");
                } catch (Exception e) {
                    reply(id, false, String.valueOf(e.getMessage()));
                }
            });
        }

        /** The game its emulator still holds, answered with consoleReply(id, true, {path, pkg, started} or null). */
        @JavascriptInterface
        public void running(int id) {
            new Thread(() -> {
                String[] game = ConsoleActivity.running(ConsoleActivity.this);
                try {
                    reply(id, true, game == null ? "null"
                            : new JSONObject().put("path", game[0]).put("pkg", game[1])
                                    .put("started", Long.parseLong(game[2])).toString());
                } catch (JSONException e) {
                    reply(id, true, "null");
                }
            }).start();
        }

        /** Closes a running game (stops its emulator), answered with consoleReply(id, ok, message). */
        @JavascriptInterface
        public void close(int id, String pkg) {
            boolean known = false;
            for (String[] pkgs : EMULATORS.values()) known |= Arrays.asList(pkgs).contains(pkg);
            if (!known) {
                reply(id, false, "Ce n’est pas un émulateur de la Console.");
                return;
            }
            new Thread(() -> {
                if (ConsoleActivity.close(ConsoleActivity.this, pkg)) reply(id, true, pkg);
                else reply(id, false, "Le jeu n’a pas pu être fermé : le service de la manette ne répond pas.");
            }).start();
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
