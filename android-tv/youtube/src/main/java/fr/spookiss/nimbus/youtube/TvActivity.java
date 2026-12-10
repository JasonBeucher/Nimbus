package fr.spookiss.nimbus.youtube;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

/**
 * YouTube's own TV interface (the one YouTube shows on TVs, at youtube.com/tv), full screen on the box, without its
 * ads: tv.js takes them out of YouTube's answers before the interface reads them. The remote and the controller
 * drive it like a TV's: arrows, OK (or A), Back (or B), play/pause. Signing in is YouTube's TV way: a code to enter
 * at yt.be/activate from a phone or a computer.
 */
public class TvActivity extends Activity {
    static final String HOME = "https://www.youtube.com/tv";
    // YouTube shows its TV interface only to TVs: the page is told it runs in YouTube's app on an Android TV.
    static final String TV = "Mozilla/5.0 (Linux armeabi-v7a; Android 11) Cobalt/23.lts.4.308938-gold (unlike Gecko)"
            + " v8/8.8.278.17-jit gles Starboard/14, Google_ATV_sabrina_2020/RP1A.200720.009 (google, Chromecast)"
            + " com.google.android.youtube.tv/2.12.08";

    private WebView web;
    private String script;
    private final Handler main = new Handler(Looper.getMainLooper());
    private int heldKey; // the arrow a stick or the cross holds down, 0 when none
    private final Runnable repeat = new Runnable() {
        @Override public void run() {
            if (heldKey == 0) return;
            press(heldKey);
            main.postDelayed(this, 110);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        orient();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // a video never lets the TV sleep

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false); // the next video starts by itself, as on a TV
        s.setUserAgentString(TV);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.addJavascriptInterface(new Box(), "NimbusBox");

        script = asset("tv.js");
        boolean early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
        if (early) WebViewCompat.addDocumentStartJavaScript(web, script, Collections.singleton("https://*.youtube.com"));
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false; // sign-in and YouTube's own pages stay in the app
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                // An old WebView without document-start scripts: as early as it allows, which may miss the
                // very first answers.
                if (!early && url.contains("youtube.com")) view.evaluateJavascript(script, null);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onCloseWindow(WebView window) { leave(); }

            // Not the WebView's grey play sign over the whole screen while a video loads: black, as on a TV.
            @Override
            public android.graphics.Bitmap getDefaultVideoPoster() {
                android.graphics.Bitmap black = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
                black.eraseColor(Color.BLACK);
                return black;
            }

            // Widevine: YouTube's TV interface plays nothing, not even a free video, without it (it says the
            // format is not supported). Granted to YouTube's pages only; the microphone and the rest stay closed.
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                String host = request.getOrigin() == null ? "" : String.valueOf(request.getOrigin().getHost());
                boolean drm = Arrays.asList(request.getResources()).contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID);
                if (drm && (host.equals("youtube.com") || host.endsWith(".youtube.com"))) {
                    request.grant(new String[] {PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID});
                } else {
                    request.deny();
                }
            }
        });
        setContentView(web);
        web.requestFocus();
        if (state == null) web.loadUrl(HOME);
        else web.restoreState(state);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        fullScreen();
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(repeat);
        heldKey = 0;
        web.onPause();
        CookieManager.getInstance().flush(); // the signed-in account survives the app being closed
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }

    /** The page's exit (YouTube's « Quitter ») sends the box back to its home screen. */
    final class Box {
        @JavascriptInterface public void exit() { runOnUiThread(TvActivity.this::leave); }
    }

    private void leave() {
        finish();
    }

    /**
     * The remote and the controller in YouTube's TV words: Back (or B) is the interface's own Back (Escape, which
     * also offers to quit from the home rows), A is OK; arrows, OK and the media keys pass as they are.
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_BUTTON_B:
                return send(e, KeyEvent.KEYCODE_ESCAPE);
            case KeyEvent.KEYCODE_BUTTON_A:
                return send(e, KeyEvent.KEYCODE_DPAD_CENTER);
            case KeyEvent.KEYCODE_BUTTON_START:
                return send(e, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    private boolean send(KeyEvent e, int key) {
        super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), key,
                e.getRepeatCount(), e.getMetaState(), e.getDeviceId(), e.getScanCode(), e.getFlags(), e.getSource()));
        return true;
    }

    /** The controller's cross and left stick move like the arrows, repeating while held. */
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
    }

    /** Landscape on the phone's own screen (mirrored on the TV); free on a DeX screen. */
    private void orient() {
        boolean builtIn = getWindowManager().getDefaultDisplay().getDisplayId() == Display.DEFAULT_DISPLAY;
        setRequestedOrientation(builtIn
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    /** No status or navigation bar, and the picture under the camera cutout. */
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

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return "";
        }
    }
}
