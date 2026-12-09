package fr.spookiss.nimbus.home;

import android.app.Activity;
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
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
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
    private static final String SETTINGS = "#settings"; // the tile that opens Android's settings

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

        web.requestFocus();
        web.loadUrl(PAGE);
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
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(repeat); // a stick held while leaving must not keep moving the focus
        heldKey = 0;
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        displays.unregisterDisplayListener(screens);
        unregisterReceiver(appsChanged);
        work.shutdownNow();
        web.destroy();
        super.onDestroy();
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
            case KeyEvent.KEYCODE_MENU: // pin or unpin the app under the focus
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (up) js("window.homeMenu && homeMenu()");
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_BUTTON_START:
                return super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(),
                        KeyEvent.KEYCODE_ENTER, e.getRepeatCount(), e.getMetaState()));
        }
        return super.dispatchKeyEvent(e);
    }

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

    /** An app's TV banner if it has one (16:9), else its icon. */
    private JSONObject artwork(String pkg) throws Exception {
        PackageManager pm = getPackageManager();
        Drawable d;
        boolean banner = false;
        if (SETTINGS.equals(pkg)) {
            d = pm.resolveActivity(new Intent(Settings.ACTION_SETTINGS), 0).loadIcon(pm);
        } else {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            d = pm.getApplicationBanner(ai);
            if (d == null) {
                Intent tv = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (tv != null) d = pm.getActivityBanner(tv);
            }
            banner = d != null;
            if (d == null) d = pm.getApplicationIcon(ai);
        }
        if (!banner && Build.VERSION.SDK_INT >= 26 && d instanceof android.graphics.drawable.AdaptiveIconDrawable) {
            return poster((android.graphics.drawable.AdaptiveIconDrawable) d);
        }
        int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : 432;
        int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : 432;
        float scale = Math.min(1f, (banner ? 640f : 256f) / Math.max(w, h)); // sharp on a 1440p tile, no heavier
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)),
                Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, c.getWidth(), c.getHeight());
        d.draw(c);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, png);
        b.recycle();
        return new JSONObject()
                .put("kind", banner ? "banner" : "icon")
                .put("src", "data:image/png;base64," + Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP));
    }

    /**
     * A full tile (5:3) from an app's two-layer icon, for apps with no TV banner: the background layer covers the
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

        /** The artwork of an app, answered later: homeReply(id, ok, '{"kind":"banner"|"icon","src":"data:…"}'). */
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
         * The panel service (panel/PanelDaemon.java, started over adb), on 127.0.0.1:47807: "off", "on" or
         * "status", answered later: homeReply(id, ok, "off tv" | "on notv" …), or ok=false when it is not running.
         */
        @JavascriptInterface
        public void panel(int id, String cmd) {
            if (!"off".equals(cmd) && !"on".equals(cmd) && !"status".equals(cmd)) return;
            work.execute(() -> {
                try (java.net.Socket s = new java.net.Socket()) {
                    s.connect(new java.net.InetSocketAddress("127.0.0.1", 47807), 800);
                    s.setSoTimeout(1500);
                    s.getOutputStream().write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
                    String line = new java.io.BufferedReader(
                            new java.io.InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8)).readLine();
                    reply(id, line != null, line == null ? "pas de réponse" : line.trim());
                } catch (Exception e) {
                    reply(id, false, "absent");
                }
            });
        }

        /** Opens an app, by its TV entry when it has one. */
        @JavascriptInterface
        public void open(String pkg) {
            runOnUiThread(() -> {
                PackageManager pm = getPackageManager();
                Intent i;
                if (SETTINGS.equals(pkg)) i = new Intent(Settings.ACTION_SETTINGS);
                else {
                    i = pm.getLeanbackLaunchIntentForPackage(pkg);
                    if (i == null) i = pm.getLaunchIntentForPackage(pkg);
                }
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

        /** Opens Nimbus on a film or series page (#/titre/…) or straight into playback (#/lecture/…). */
        @JavascriptInterface
        public void nimbus(String route) {
            if (route == null || !route.matches("#/(titre|lecture)/[0-9a-f]{32}")) return;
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
