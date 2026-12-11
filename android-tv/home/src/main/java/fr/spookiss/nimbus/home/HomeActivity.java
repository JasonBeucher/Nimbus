package fr.spookiss.nimbus.home;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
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

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The TV home screen of a phone used as a box. The page (assets/home) draws everything; this activity does
 * what only Android can: list and open the apps, hand over their artwork, fetch Nimbus's films, and be the
 * screen the remote's Home key brings back. Like the Nimbus app, it fills the picture edge to edge (a phone
 * mirrored to a TV would show its bars and camera band there too) and keeps the phone awake while a TV is on.
 */
public class HomeActivity extends Activity {
    private static final String PAGE = "file:///android_asset/home/index.html";
    private static final String NIMBUS = "fr.spookiss.nimbus";
    /** The Console's games, most recently played first (android-tv/console, its LibraryProvider). */
    private static final Uri GAMES = Uri.parse("content://fr.spookiss.nimbus.console.library/games");
    private static final int PLAY = 1; // a game started through the Console's PlayActivity

    private WebView web;
    private DisplayManager displays;
    private final ExecutorService work = Executors.newFixedThreadPool(3);

    /** An app installed, removed or updated: the page lists them again. */
    private final BroadcastReceiver appsChanged = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            js("window.homeAppsChanged && homeAppsChanged()");
        }
    };

    /** The Console found new games or fetched their pictures: the page reads the list again. */
    private final ContentObserver gamesChanged = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean self) {
            js("window.homeGamesChanged && homeGamesChanged()");
        }
    };

    /** A TV plugged in or unplugged (HDMI, DeX, cast). */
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
        s.setDomStorageEnabled(true); // the page keeps the pinned tiles in localStorage
        s.setSupportZoom(false);
        web.setBackgroundColor(0xFF0B1020);
        web.addJavascriptInterface(new Bridge(), "Home");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return true; // the home page never navigates away
            }
        });
        setContentView(web);
        fullScreen();
        orient();
        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        displays.registerDisplayListener(screens, null);
        stayAwake();

        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(appsChanged, packages, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(appsChanged, packages);

        try {
            getContentResolver().registerContentObserver(GAMES, false, gamesChanged);
        } catch (SecurityException e) { /* the Console is missing, or not signed like this app */ }

        web.requestFocus();
        web.loadUrl(PAGE);
        BoxStarter.ensure(this); // the box's services, after a restart of the phone
    }

    @Override
    protected void onNewIntent(Intent intent) { // Home pressed while home already shows: back to the first tile
        super.onNewIntent(intent);
        setIntent(intent);
        js("window.homeReset && homeReset()");
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        js("window.homeShown && homeShown()"); // back from an app: what to resume may have changed
        BoxStarter.ensure(this); // and a service of the box may have stopped meanwhile
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(repeat); // a stick held while leaving must not keep moving the focus
        heldKey = 0;
        main.removeCallbacks(longPress);
        okLong = false;
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        displays.unregisterDisplayListener(screens);
        unregisterReceiver(appsChanged);
        getContentResolver().unregisterContentObserver(gamesChanged);
        work.shutdownNow();
        web.destroy();
        super.onDestroy();
    }

    /** The Console could not start the game asked for: the page says why (and may open the Console). */
    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PLAY || result == RESULT_OK) return;
        String error = data == null || data.getStringExtra("error") == null ? "failed" : data.getStringExtra("error");
        String detail = data == null ? null
                : data.getStringExtra("emulator") != null ? data.getStringExtra("emulator") : data.getStringExtra("message");
        js("window.homePlayFailed && homePlayFailed(" + JSONObject.quote(error) + ","
                + JSONObject.quote(detail == null ? "" : detail) + ")");
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean up = e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled();
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_BACK: // the page closes what is open; the home screen itself never closes
            case KeyEvent.KEYCODE_BUTTON_B: // a controller, as in the Console
            case KeyEvent.KEYCODE_ESCAPE:
                if (up) js("window.homeBack && homeBack()");
                return true;
            case KeyEvent.KEYCODE_MENU: // pin or unpin the app under the focus, held: a controller's Y is easily
            case KeyEvent.KEYCODE_BUTTON_Y: // pressed by mistake, and a tap would drop a tile from the dock
                if (up) js(e.getEventTime() - e.getDownTime() >= 700
                        ? "window.homeMenu && homeMenu()" : "window.homeMenuTap && homeMenuTap()");
                return true;
            case KeyEvent.KEYCODE_BUTTON_A: // OK acts on release; held, it opens the options of what has the focus
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                    okLong = false; // held as long as Android's own long press, whether or not the key repeats
                    main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                } else if (e.getAction() == KeyEvent.ACTION_DOWN && e.isLongPress() && !okLong) {
                    main.removeCallbacks(longPress); // a remote's held key, flagged by Android itself
                    longPress.run();
                } else if (e.getAction() == KeyEvent.ACTION_UP) {
                    main.removeCallbacks(longPress);
                    if (!okLong && !e.isCanceled()) press(KeyEvent.KEYCODE_ENTER);
                    okLong = false;
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_START:
                return super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(),
                        KeyEvent.KEYCODE_ENTER, e.getRepeatCount(), e.getMetaState()));
        }
        return super.dispatchKeyEvent(e);
    }

    private boolean okLong = false; // OK was held: its release must not also open
    private final Runnable longPress = () -> {
        okLong = true;
        js("window.homeLongPress && homeLongPress()");
    };

    // A controller's cross and left stick come as motion, not keys: turned into arrow presses, one per push,
    // repeating while held (the same as ConsoleActivity, so both screens feel alike).
    private final Handler main = new Handler(Looper.getMainLooper());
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

    /** Answers an asynchronous call of the page: homeReply(id, ok, text). */
    private void reply(int id, boolean ok, String text) {
        js("window.homeReply && homeReply(" + id + "," + ok + "," + JSONObject.quote(text) + ")");
    }

    /** One line to a service of the box on this phone, one line back: homeReply(id, ok, line), ok=false if absent. */
    private void service(int id, int port, String cmd, int waitMs) {
        work.execute(() -> {
            try (java.net.Socket s = new java.net.Socket()) {
                s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 800);
                s.setSoTimeout(waitMs);
                s.getOutputStream().write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
                String line = new java.io.BufferedReader(
                        new java.io.InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
                reply(id, line != null, line == null ? "pas de réponse" : line.trim());
            } catch (Exception e) {
                reply(id, false, "absent");
            }
        });
    }

    /** Where the sound goes: a Bluetooth device first, then headphones, then the TV (HDMI, dock), else the phone. */
    private static String soundOut(AudioManager audio) {
        String bluetooth = null;
        boolean headset = false, tv = false;
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (d.getType()) {
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                    bluetooth = String.valueOf(d.getProductName());
                    break;
                case AudioDeviceInfo.TYPE_WIRED_HEADSET: case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                    headset = true;
                    break;
                case AudioDeviceInfo.TYPE_HDMI: case AudioDeviceInfo.TYPE_HDMI_ARC: case AudioDeviceInfo.TYPE_DOCK:
                case AudioDeviceInfo.TYPE_USB_DEVICE: case AudioDeviceInfo.TYPE_USB_ACCESSORY:
                    tv = true;
                    break;
            }
        }
        return bluetooth != null ? "bt:" + bluetooth : headset ? "headset" : tv ? "tv" : "phone";
    }

    /**
     * An app's logo, never its name: its two-layer icon made into a full tile in its own colours, else its plain icon
     * (the page sets it on its colour). TV banners are left aside: most spell the app's name out.
     */
    private JSONObject artwork(String pkg) throws Exception {
        PackageManager pm = getPackageManager();
        Drawable d = pm.getApplicationIcon(pm.getApplicationInfo(pkg, 0));
        if (Build.VERSION.SDK_INT >= 26 && d instanceof android.graphics.drawable.AdaptiveIconDrawable) {
            return poster((android.graphics.drawable.AdaptiveIconDrawable) d);
        }
        int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : 432;
        int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : 432;
        float scale = Math.min(1f, 256f / Math.max(w, h)); // sharp on a 1440p tile, no heavier
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)),
                Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, c.getWidth(), c.getHeight());
        d.draw(c);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, png);
        b.recycle();
        return new JSONObject()
                .put("kind", "icon")
                .put("src", "data:image/png;base64," + Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP));
    }

    /**
     * A full tile (5:3) from an app's two-layer icon: the background layer covers the
     * whole tile and the foreground's safe zone sits in the middle, unmasked, so the tile is the app's own colours
     * edge to edge rather than a small round icon on a card.
     */
    @android.annotation.TargetApi(26)
    private JSONObject poster(android.graphics.drawable.AdaptiveIconDrawable icon) throws Exception {
        int w = 500, h = 300;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Drawable back = icon.getBackground(), front = icon.getForeground();
        if (back != null) { // a square layer stretched to cover the width, centred on the height
            back.setBounds(0, (h - w) / 2, w, (h + w) / 2);
            back.draw(c);
        }
        if (front != null) { // the 66 of 108 units that are always visible take 62 % of the tile's height
            int side = Math.round(h * 0.62f * 108f / 66f);
            front.setBounds((w - side) / 2, (h - side) / 2, (w + side) / 2, (h + side) / 2);
            front.draw(c);
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, png);
        b.recycle();
        return new JSONObject()
                .put("kind", "tile")
                .put("src", "data:image/png;base64," + Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP));
    }

    /** window.Home in the page. Called off the UI thread. */
    private class Bridge {
        @JavascriptInterface
        public String nimbusUrl() {
            return BuildConfig.NIMBUS_URL;
        }

        /** Every app that can be opened, TV entry first, without this home screen: [{pkg, label, tv}]. */
        @JavascriptInterface
        public String apps() throws JSONException {
            PackageManager pm = getPackageManager();
            Set<String> seen = new HashSet<>();
            List<JSONObject> found = new ArrayList<>();
            for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
                for (ResolveInfo r : pm.queryIntentActivities(query, 0)) {
                    String pkg = r.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                    found.add(new JSONObject()
                            .put("pkg", pkg)
                            .put("label", r.loadLabel(pm).toString())
                            .put("tv", Intent.CATEGORY_LEANBACK_LAUNCHER.equals(category)));
                }
            }
            Collator order = Collator.getInstance(Locale.FRENCH);
            found.sort((a, b) -> order.compare(a.optString("label"), b.optString("label")));
            return new JSONArray(found).toString();
        }

        /** The artwork of an app, answered later: homeReply(id, ok, '{"kind":"tile"|"icon","src":"data:…"}'). */
        @JavascriptInterface
        public void art(int id, String pkg) {
            work.execute(() -> {
                try {
                    reply(id, true, artwork(pkg).toString());
                } catch (Exception e) {
                    reply(id, false, String.valueOf(e));
                }
            });
        }

        /** GET on the Nimbus server only, answered later: homeReply(id, ok, body or error). */
        @JavascriptInterface
        public void get(int id, String url) {
            if (url == null || !url.startsWith(BuildConfig.NIMBUS_URL + "/")) {
                reply(id, false, "Adresse refusée");
                return;
            }
            work.execute(() -> {
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(15000);
                    int code = c.getResponseCode();
                    if (code != 200) {
                        reply(id, false, "HTTP " + code);
                        return;
                    }
                    try (InputStream in = c.getInputStream()) {
                        ByteArrayOutputStream body = new ByteArrayOutputStream();
                        byte[] chunk = new byte[16384];
                        for (int n; (n = in.read(chunk)) > 0; ) body.write(chunk, 0, n);
                        reply(id, true, body.toString(StandardCharsets.UTF_8.name()));
                    }
                } catch (Exception e) {
                    reply(id, false, String.valueOf(e.getMessage()));
                } finally {
                    if (c != null) c.disconnect();
                }
            });
        }

        /** Whether the home screen holds an OwnTube key (paired). The key itself never reaches the page. */
        @JavascriptInterface
        public boolean owntubePaired() {
            return getSharedPreferences("home", MODE_PRIVATE).getString("owntube", null) != null;
        }

        @JavascriptInterface
        public void owntubeForget() {
            getSharedPreferences("home", MODE_PRIVATE).edit().remove("owntube").apply();
        }

        /**
         * One OwnTube tRPC call (superjson), answered later: homeReply(id, ok, body). Only the three the tile needs:
         * the recommended feed, and the device pairing the OwnTube TV app also uses (start, then poll until the
         * user approves the code on owntube…/tv/pair). The approved key is kept here, out of the answer.
         */
        @JavascriptInterface
        public void owntube(int id, String procedure, String input) {
            boolean post = "auth.startDevicePairing".equals(procedure);
            if (!post && !"feed.home".equals(procedure) && !"auth.pollDevicePairing".equals(procedure)) {
                reply(id, false, "Appel refusé");
                return;
            }
            work.execute(() -> {
                HttpURLConnection c = null;
                try {
                    String url = BuildConfig.OWNTUBE_URL + "/api/trpc/" + procedure;
                    if (!post) url += "?input=" + java.net.URLEncoder.encode(input == null ? "{\"json\":null}" : input, "UTF-8");
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(30000); // a personalized feed can take a while to build
                    String key = getSharedPreferences("home", MODE_PRIVATE).getString("owntube", null);
                    if (key != null) c.setRequestProperty("Authorization", "Bearer " + key);
                    if (post) {
                        c.setRequestMethod("POST");
                        c.setDoOutput(true);
                        c.setRequestProperty("Content-Type", "application/json");
                        c.getOutputStream().write("{\"json\":null}".getBytes(StandardCharsets.UTF_8));
                    }
                    int code = c.getResponseCode();
                    InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
                    ByteArrayOutputStream body = new ByteArrayOutputStream();
                    if (in != null) {
                        byte[] chunk = new byte[16384];
                        for (int n; (n = in.read(chunk)) > 0; ) body.write(chunk, 0, n);
                        in.close();
                    }
                    String text = body.toString(StandardCharsets.UTF_8.name());
                    if (code == 401 && key != null) owntubeForget(); // the key expired (30 days): pair again
                    if ("auth.pollDevicePairing".equals(procedure) && code == 200) {
                        JSONObject result = new JSONObject(text).getJSONObject("result").getJSONObject("data").getJSONObject("json");
                        String token = result.optString("token", null);
                        if ("approved".equals(result.optString("status")) && token != null) {
                            getSharedPreferences("home", MODE_PRIVATE).edit().putString("owntube", token).apply();
                            result.remove("token");
                            text = new JSONObject().put("result", new JSONObject().put("data", new JSONObject().put("json", result))).toString();
                        }
                    }
                    reply(id, code == 200, code == 200 ? text : "HTTP " + code);
                } catch (Exception e) {
                    reply(id, false, String.valueOf(e.getMessage()));
                } finally {
                    if (c != null) c.disconnect();
                }
            });
        }

        /** Opens one video in OwnTube TV (tube.own.tv://watch/<id>), else the app itself. */
        @JavascriptInterface
        public void watch(String videoId, String title, String channel) {
            if (videoId == null || !videoId.matches("[A-Za-z0-9_-]{6,20}")) return;
            runOnUiThread(() -> {
                android.net.Uri link = android.net.Uri.parse("tube.own.tv://watch/" + videoId).buildUpon()
                        .appendQueryParameter("title", title == null ? "" : title)
                        .appendQueryParameter("channel", channel == null ? "" : channel).build();
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, link).setPackage("tube.own.tv").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (ActivityNotFoundException e) {
                    js("window.homeOpenFailed && homeOpenFailed('tube.own.tv')");
                }
            });
        }

        /**
         * What the Control Center shows: {wifi: "on"|"idle"|"off", dnd, dndAllowed, sound: "tv"|"headset"|"phone"|
         * "bt:<name>", volume: 0-100, muted}. The Wi-Fi network's name comes from the box service (panel "wifi").
         */
        @JavascriptInterface
        public String controls() throws JSONException {
            JSONObject o = new JSONObject();
            WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            ConnectivityManager net = getSystemService(ConnectivityManager.class);
            NetworkCapabilities caps = net.getNetworkCapabilities(net.getActiveNetwork());
            o.put("wifi", !wifi.isWifiEnabled() ? "off"
                    : caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "on" : "idle");
            NotificationManager notes = getSystemService(NotificationManager.class);
            o.put("dnd", notes.getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL);
            o.put("dndAllowed", notes.isNotificationPolicyAccessGranted());
            AudioManager audio = getSystemService(AudioManager.class);
            o.put("sound", soundOut(audio));
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            o.put("volume", max > 0 ? Math.round(100f * audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max) : 0);
            o.put("muted", audio.isStreamMute(AudioManager.STREAM_MUSIC));
            return o.toString();
        }

        /**
         * The Console's games: [{path, title, system, system_name, cover, capture, played, added}], cover and capture
         * being content:// pictures (or absent) the page shows as they are. Asking also makes the Console fetch the
         * missing pictures; homeGamesChanged() follows once they are in. [] without the Console.
         */
        @JavascriptInterface
        public String games() throws JSONException {
            JSONArray list = new JSONArray();
            try (Cursor c = getContentResolver().query(GAMES, null, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    JSONObject g = new JSONObject();
                    for (String col : new String[]{"path", "title", "system", "system_name", "cover", "capture"}) {
                        int i = c.getColumnIndex(col);
                        if (i >= 0 && !c.isNull(i)) g.put(col, c.getString(i));
                    }
                    for (String col : new String[]{"played", "added"}) {
                        int i = c.getColumnIndex(col);
                        if (i >= 0) g.put(col, c.getLong(i));
                    }
                    list.put(g);
                }
            } catch (SecurityException | IllegalArgumentException e) { /* no Console, or not ours */ }
            return list.toString();
        }

        /**
         * Starts one of the Console's games straight in its emulator (the Console's PlayActivity, which needs the
         * LIBRARY permission), for a result: a failure comes back through onActivityResult.
         */
        @JavascriptInterface
        public void play(String path) {
            if (path == null || path.isEmpty()) return;
            runOnUiThread(() -> {
                try {
                    startActivityForResult(new Intent("fr.spookiss.nimbus.console.PLAY")
                            .setClassName("fr.spookiss.nimbus.console", "fr.spookiss.nimbus.console.PlayActivity")
                            .putExtra("path", path), PLAY);
                } catch (ActivityNotFoundException | SecurityException e) {
                    js("window.homePlayFailed && homePlayFailed('failed', '')");
                }
            });
        }

        /** Do Not Disturb on (priority only) or off: "on", "off", or "denied" until install.sh has allowed it. */
        @JavascriptInterface
        public String dnd(boolean on) {
            NotificationManager notes = getSystemService(NotificationManager.class);
            if (!notes.isNotificationPolicyAccessGranted()) return "denied";
            notes.setInterruptionFilter(on ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    : NotificationManager.INTERRUPTION_FILTER_ALL);
            return on ? "on" : "off";
        }

        /** Opens one of Android's own screens: settings, wifi, bluetooth (controllers), volume or dnd (its access). */
        @JavascriptInterface
        public void system(String what) {
            Intent i;
            switch (String.valueOf(what)) {
                case "settings": i = new Intent(Settings.ACTION_SETTINGS); break;
                case "wifi": i = new Intent(Settings.ACTION_WIFI_SETTINGS); break;
                case "bluetooth": i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS); break;
                case "volume": i = new Intent(Build.VERSION.SDK_INT >= 29
                        ? Settings.Panel.ACTION_VOLUME : Settings.ACTION_SOUND_SETTINGS); break;
                case "dnd": i = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); break;
                default: return;
            }
            runOnUiThread(() -> {
                try {
                    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (ActivityNotFoundException e) {
                    js("window.homeOpenFailed && homeOpenFailed(" + JSONObject.quote("#" + what) + ")");
                }
            });
        }

        /**
         * The box service (panel/PanelDaemon.java, started over adb), on 127.0.0.1:47807: "off", "on", "status",
         * "sleep", "timer <minutes>", "res <auto|2160|1440|1080>" or "wifi", answered later: homeReply(id, ok,
         * "off tv 0 auto 1440 1440" | "on notv 1795 1080 1080 0" | the network's name …), or ok=false when it is not
         * running. A change of resolution takes Android a moment: its answer is waited for longer.
         */
        @JavascriptInterface
        public void panel(int id, String cmd) {
            if (cmd == null || !cmd.matches(
                    "off|on|status|sleep|wifi|timer [0-9]{1,3}|res (auto|2160|1440|1080)|stop [A-Za-z][A-Za-z0-9_.]*")) return;
            service(id, 47807, cmd, cmd.startsWith("res ") ? 6000 : 1500);
        }

        /**
         * The controller service (console/steampad, started over adb), on 127.0.0.1:47808: "status", "pad" (gamepad
         * mode) or "desktop" (the controller's own keyboard and mouse), answered once the switch is done (up to about
         * 1.5 s, while the controller reappears): homeReply(id, ok, "pad 1" | "desktop 1" …), or ok=false when it is
         * not running.
         */
        @JavascriptInterface
        public void pad(int id, String cmd) {
            if (cmd == null || !cmd.matches("status|pad|desktop")) return;
            service(id, 47808, cmd, 4000);
        }

        /** Opens an app, by its TV entry when it has one. */
        @JavascriptInterface
        public void open(String pkg) {
            runOnUiThread(() -> {
                PackageManager pm = getPackageManager();
                Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (i == null) i = pm.getLaunchIntentForPackage(pkg);
                if (i == null) {
                    js("window.homeOpenFailed && homeOpenFailed(" + JSONObject.quote(pkg) + ")");
                    return;
                }
                try {
                    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (ActivityNotFoundException e) {
                    js("window.homeOpenFailed && homeOpenFailed(" + JSONObject.quote(pkg) + ")");
                }
            });
        }

        /** Android's page of an app (storage, permissions, force stop). */
        @JavascriptInterface
        public void appInfo(String pkg) {
            if (pkg == null || !pkg.matches("[A-Za-z][A-Za-z0-9_.]*")) return;
            runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        }

        /** Asks Android to uninstall an app: Android shows its own confirmation first. */
        @JavascriptInterface
        public void uninstall(String pkg) {
            if (pkg == null || !pkg.matches("[A-Za-z][A-Za-z0-9_.]*") || pkg.equals(getPackageName())) return;
            runOnUiThread(() -> startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        }

        /** Closes an app as far as an app may (its background processes), when the box service cannot stop it. */
        @JavascriptInterface
        public void close(String pkg) {
            if (pkg == null || pkg.equals(getPackageName())) return;
            getSystemService(android.app.ActivityManager.class).killBackgroundProcesses(pkg);
        }

        /** Opens Nimbus on a film or series page (#/titre/…), straight into playback (#/lecture/…), or its search. */
        @JavascriptInterface
        public void nimbus(String route) {
            if (route == null || !route.matches("#/(titre|lecture)/[0-9a-f]{32}|#/recherche")) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_MAIN)
                            .setClassName(NIMBUS, NIMBUS + ".MainActivity")
                            .putExtra("open", route)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (ActivityNotFoundException e) {
                    js("window.homeOpenFailed && homeOpenFailed(" + JSONObject.quote(NIMBUS) + ")");
                }
            });
        }
    }
}
