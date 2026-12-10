package fr.spookiss.nimbus;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Display;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * Nimbus on Android TV: the Nimbus page, full screen, driven by the remote.
 * The page knows it runs here from its user agent ("NimbusTV") and loads tv.js, which moves the focus
 * with the arrows; this activity hands it the keys a page never sees (Back, media keys) and the few
 * things only Android can do (keep the screen on, open the keyboard).
 * It also turns a phone into a box: plugged into a TV (HDMI mirroring or Samsung DeX), it fills the
 * picture, with no system bar or camera band, and keeps the phone awake while the TV shows it.
 */
public class MainActivity extends Activity {
    private static final String SETUP = "file:///android_asset/setup.html";

    private WebView web;
    private SharedPreferences prefs;
    private DisplayManager displays;
    private volatile boolean editing; // a text field has the focus: OK opens the keyboard instead
    private volatile boolean playing; // the page asked to stay awake: a film plays

    /** A TV plugged in or unplugged (HDMI, DeX, cast). */
    private final DisplayManager.DisplayListener screens = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { stayAwake(); }
        @Override public void onDisplayRemoved(int id) { stayAwake(); }
        @Override public void onDisplayChanged(int id) { }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("nimbus", MODE_PRIVATE);
        // adb shell am start -n fr.spookiss.nimbus/.MainActivity --es server http://192.168.1.11:3000
        String given = getIntent().getStringExtra("server");
        if (given != null) prefs.edit().putString("server", clean(given)).apply();

        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true); // the page asks for 1280 px of width...
        s.setLoadWithOverviewMode(true); // ...scaled to fill the screen
        s.setSupportZoom(false);
        s.setUserAgentString(s.getUserAgentString() + " NimbusTV/" + BuildConfig.VERSION_NAME);
        web.setBackgroundColor(0xFF0B1020);
        web.addJavascriptInterface(new Bridge(), "NimbusTV");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public Bitmap getDefaultVideoPoster() { // no grey play icon before the picture arrives
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            }
        });
        setContentView(web);
        fullScreen();
        orient();
        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        displays.registerDisplayListener(screens, null);
        stayAwake();
        web.requestFocus();
        open();
    }

    /**
     * Edge to edge: no status or navigation bar (a swipe brings them back for a moment), and the page also
     * under the camera cutout. On a phone mirrored to a TV, the bars and the cutout band would show there too.
     */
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

    /**
     * On the phone's own screen, landscape either way up, like a TV. On another display (DeX, a TV box's
     * HDMI) no lock: DeX keeps a fixed-orientation app in a small phone-sized window instead of full screen.
     */
    private void orient() {
        setRequestedOrientation(onBuiltInScreen()
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    /**
     * Awake while a film plays, as before; and always while a TV shows the phone (an HDMI or cast display
     * is plugged in, or Nimbus itself runs on one), or the phone's sleep would blank the TV mid-menu.
     */
    private void stayAwake() {
        boolean tv = !onBuiltInScreen()
                || displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).length > 0;
        if (playing || tv) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) fullScreen(); // a dialog or the keyboard may have brought the bars back
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        orient(); // the window may have moved between the phone and a TV (DeX)
        stayAwake();
    }

    private String server() {
        return prefs.getString("server", BuildConfig.SERVER_URL);
    }

    private void open() {
        web.loadUrl(server() + "/" + route(getIntent()));
    }

    /**
     * The page a launcher asked for, from the "open" extra: a film or series (#/titre/…), its playback
     * (#/lecture/…), or the search (#/recherche). The TV home screen of a phone box opens Nimbus this way from its
     * films at the top and from its Control Center.
     * adb shell am start -n fr.spookiss.nimbus/.MainActivity --es open '#/titre/<id>'
     */
    private static String route(Intent intent) {
        String r = intent == null ? null : intent.getStringExtra("open");
        return r != null && r.matches("#/(titre|lecture)/[0-9a-f]{32}|#/recherche") ? r : "";
    }

    @Override
    protected void onNewIntent(Intent intent) { // already open (singleTask): go to the asked page without reloading
        super.onNewIntent(intent);
        setIntent(intent);
        String r = route(intent);
        if (r.isEmpty()) return;
        String at = web.getUrl();
        if (at != null && at.startsWith(server())) js("location.hash = " + org.json.JSONObject.quote(r), null);
        else web.loadUrl(server() + "/" + r);
    }

    private void setup(String error) {
        web.loadUrl(SETUP + (error == null ? "" : "#" + Uri.encode(error)));
    }

    /** "192.168.1.11:3000/" -> "http://192.168.1.11:3000", "nimbus.spookiss.fr" -> "https://nimbus.spookiss.fr" */
    private static String clean(String url) {
        String u = url.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (u.isEmpty()) return BuildConfig.SERVER_URL;
        if (u.matches("(?i)^https?://.*")) { // lower-case scheme: pages are matched against this prefix
            int colon = u.indexOf(':');
            return u.substring(0, colon).toLowerCase(java.util.Locale.ROOT) + u.substring(colon);
        }
        // A name is served over HTTPS (its http:// would redirect off the server prefix, to the browser);
        // an IP address or localhost is a Nimbus on the home network, in plain HTTP.
        String host = u.split("[:/]", 2)[0];
        boolean local = host.matches("\\d{1,3}(\\.\\d{1,3}){3}") || host.equalsIgnoreCase("localhost");
        return (local ? "http://" : "https://") + u;
    }

    private void js(String code, android.webkit.ValueCallback<String> then) {
        web.evaluateJavascript(code, then);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_BACK:
                if (!down && !e.isCanceled()) back();
                return true;
            case KeyEvent.KEYCODE_MENU: // the server's address, from anywhere
                if (!down) setup(null);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (!editing) break;
                if (!down) showKeyboard(); // the keyboard's own "OK" still submits: it does not come through here
                return true;
        }
        String media = mediaKey(e.getKeyCode());
        if (media == null) return super.dispatchKeyEvent(e);
        if (down) js("window.nimbusKey && nimbusKey('" + media + "')", null);
        return true;
    }

    /** Media keys as the page names them (KeyboardEvent.key). */
    private static String mediaKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return "MediaPlayPause";
            case KeyEvent.KEYCODE_MEDIA_PLAY: return "MediaPlay";
            case KeyEvent.KEYCODE_MEDIA_PAUSE: return "MediaPause";
            case KeyEvent.KEYCODE_MEDIA_STOP: return "MediaStop";
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return "MediaFastForward";
            case KeyEvent.KEYCODE_MEDIA_REWIND: return "MediaRewind";
            case KeyEvent.KEYCODE_MEDIA_NEXT: return "MediaTrackNext";
            default: return null;
        }
    }

    /** The page decides (close a panel, leave the player, previous page...); it says false on the home page. */
    private void back() {
        String url = web.getUrl();
        if (url == null || url.startsWith(SETUP)) {
            finish();
            return;
        }
        js("window.nimbusBack ? nimbusBack() : null", v -> {
            if ("true".equals(v)) return;
            if ("null".equals(v) && web.canGoBack()) web.goBack(); // page without tv.js
            else finish();
        });
    }

    private void showKeyboard() { // no requestFocus(): the WebView would move the page's focus to its first link
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.showSoftInput(web, 0);
    }

    @Override
    protected void onPause() {
        js("window.nimbusPause && nimbusPause()", null); // pauses the film, which saves where it stopped
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onDestroy() {
        displays.unregisterDisplayListener(screens);
        web.destroy();
        super.onDestroy();
    }

    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (u.toString().startsWith(server()) || u.toString().startsWith(SETUP)) return false;
            // Anything else (a trailer on YouTube...) goes to the TV app that opens it, if there is one.
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, u));
            } catch (Exception ignored) {
            }
            return true;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            editing = false; // the field that had the focus is gone with the page
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
            if (req.isForMainFrame() && !req.getUrl().toString().startsWith(SETUP)) setup(String.valueOf(err.getDescription()));
        }
    }

    /** window.NimbusTV in the page. Called off the UI thread. */
    private class Bridge {
        @JavascriptInterface
        public void keepAwake(boolean on) { // no screensaver while a film plays
            playing = on;
            runOnUiThread(MainActivity.this::stayAwake);
        }

        @JavascriptInterface
        public void editing(boolean on) {
            editing = on;
        }

        @JavascriptInterface
        public String server() {
            return MainActivity.this.server();
        }

        @JavascriptInterface
        public void connect(String url) { // only from the setup page
            runOnUiThread(() -> {
                String at = web.getUrl();
                if (at == null || !at.startsWith(SETUP)) return;
                prefs.edit().putString("server", clean(url)).apply();
                open();
            });
        }
    }
}
