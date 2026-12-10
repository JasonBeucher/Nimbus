package fr.spookiss.nimbus.photos;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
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
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Photos: the phone's own photos and videos on the TV, by month and by album, one at a time full screen, and as a
 * slideshow. The page (assets/photos) draws everything and moves the focus; this activity asks for the right to read
 * the photos (read-only), reads MediaStore (Library), answers the page's picture requests (Media), and turns the
 * remote and the controller into the keys the page knows (A = OK, B = Back, Start = slideshow, L1/R1 = jump).
 */
public class PhotosActivity extends Activity {
    private static final String PAGE = "file:///android_asset/photos/index.html";
    static final String SLIDESHOW = "fr.spookiss.nimbus.photos.SLIDESHOW";
    private static final int ASK = 1;

    private WebView web;
    private Media media;
    private DisplayManager displays;
    private volatile Library library;
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean slideshowAsked;

    private final DisplayManager.DisplayListener screens = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { stayAwake(); }
        @Override public void onDisplayRemoved(int id) { stayAwake(); }
        @Override public void onDisplayChanged(int id) { }
    };

    /** New photos (the camera, a download, a copy from the computer): the page reads the library again, once calm. */
    private final Runnable changed = () -> {
        library = null;
        js("window.photosChanged && photosChanged()");
    };
    private final ContentObserver watcher = new ContentObserver(main) {
        @Override public void onChange(boolean self) {
            main.removeCallbacks(changed);
            main.postDelayed(changed, 2500);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        media = new Media(getContentResolver());
        slideshowAsked = SLIDESHOW.equals(getIntent().getAction());

        web = new WebView(this);
        web.setBackgroundColor(0xFF0B1020);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // where the page was, in localStorage
        s.setMediaPlaybackRequiresUserGesture(false); // a video starts as soon as it is shown
        s.setAllowContentAccess(false);
        s.setAllowFileAccess(false); // the page itself is an asset; pictures come from Media
        s.setSupportZoom(false);
        web.addJavascriptInterface(new Bridge(), "Photos");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return true; // the page never navigates away
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri url = req.getUrl();
                if (!Media.HOST.equals(url.getHost())) return null;
                if (!granted()) return Media.missing();
                return media.serve(url, req.getRequestHeaders());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            // Not the WebView's grey play sign while a video loads: black.
            @Override
            public Bitmap getDefaultVideoPoster() {
                Bitmap black = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
                black.eraseColor(Color.BLACK);
                return black;
            }
        });
        setContentView(web);
        fullScreen();
        orient();
        displays = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        displays.registerDisplayListener(screens, null);
        stayAwake();
        getContentResolver().registerContentObserver(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), true, watcher);
        web.requestFocus();
        web.loadUrl(PAGE);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (SLIDESHOW.equals(intent.getAction())) js("window.photosSlideshow && photosSlideshow('souvenirs')");
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        js("window.photosShown && photosShown()"); // back from Android's settings, perhaps with access now
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(repeat);
        heldKey = 0;
        js("window.photosHidden && photosHidden()"); // a video stops, a slideshow pauses
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        getContentResolver().unregisterContentObserver(watcher);
        displays.unregisterDisplayListener(screens);
        work.shutdownNow();
        web.destroy();
        super.onDestroy();
    }

    // ---- Access ----

    private static String[] permissions() {
        return Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO}
                : new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    private boolean granted() {
        for (String p : permissions()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        return true;
    }

    /** "granted", "ask" (Android's own question can be shown), or "blocked" (refused for good: only the settings). */
    private String access() {
        if (granted()) return "granted";
        boolean asked = getPreferences(MODE_PRIVATE).getBoolean("asked", false);
        if (!asked) return "ask";
        for (String p : permissions()) if (shouldShowRequestPermissionRationale(p)) return "ask";
        return "blocked";
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != ASK) return;
        library = null;
        js("window.photosAccess && photosAccess(" + JSONObject.quote(access()) + ")");
    }

    // ---- Controller and remote ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean up = e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled();
        switch (code) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_ESCAPE:
                if (up) back();
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
                return super.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(),
                        KeyEvent.KEYCODE_ENTER, e.getRepeatCount(), e.getMetaState()));
            case KeyEvent.KEYCODE_BUTTON_START:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_SPACE:
                if (down && e.getRepeatCount() == 0) js("window.photosPlay && photosPlay()");
                return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
            case KeyEvent.KEYCODE_BUTTON_R1:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (down) {
                    boolean next = code == KeyEvent.KEYCODE_BUTTON_R1 || code == KeyEvent.KEYCODE_PAGE_DOWN
                            || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
                    js("window.photosJump && photosJump(" + (next ? 1 : -1) + ")");
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
            case KeyEvent.KEYCODE_INFO:
            case KeyEvent.KEYCODE_MENU:
                if (down && e.getRepeatCount() == 0) js("window.photosInfo && photosInfo()");
                return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** The page closes what is open (it answers true); on the library itself, Back leaves Photos. */
    private void back() {
        web.evaluateJavascript("window.photosBack ? photosBack() : false", v -> {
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

    /** Landscape on the phone's own screen (mirrored on the TV); on another display (DeX), no lock. */
    private void orient() {
        setRequestedOrientation(onBuiltInScreen()
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
    }

    /** Awake while a TV shows the phone, or its sleep would blank the TV in the middle of a slideshow. */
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

    /** Answers an asynchronous call of the page: photosReply(id, ok, text). */
    private void reply(int id, boolean ok, String text) {
        js("window.photosReply && photosReply(" + id + "," + ok + "," + JSONObject.quote(text) + ")");
    }

    private interface Job { String run() throws Exception; }

    /** The library's work off the page's thread, answered with photosReply. */
    private void later(int id, Job job) {
        work.execute(() -> {
            try {
                reply(id, true, job.run());
            } catch (Exception e) {
                reply(id, false, String.valueOf(e.getMessage()));
            }
        });
    }

    private Library library() {
        Library lib = library;
        if (lib == null) library = lib = Library.read(getContentResolver());
        return lib;
    }

    /** window.Photos in the page. Called off the UI thread. */
    private class Bridge {
        /** {access, slideshow}: whether the photos can be read, and whether the app was opened for a slideshow. */
        @JavascriptInterface
        public String state() throws Exception {
            boolean show = slideshowAsked;
            slideshowAsked = false;
            return new JSONObject().put("access", access()).put("slideshow", show).toString();
        }

        /** Android's own question for the photos and videos. */
        @JavascriptInterface
        public void askAccess() {
            runOnUiThread(() -> {
                getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
                requestPermissions(permissions(), ASK);
            });
        }

        /** The app's page in Android's settings, once the question was refused for good. */
        @JavascriptInterface
        public void openSettings() {
            runOnUiThread(() -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        }

        /** The months and the albums: photosReply(id, true, {count, photos, videos, months, albums}). */
        @JavascriptInterface
        public void summary(int id) {
            later(id, () -> granted() ? library().summary() : "{\"count\":0,\"months\":[],\"albums\":[]}");
        }

        /** The days of a set: [{d, n}]. */
        @JavascriptInterface
        public void days(int id, String set) {
            later(id, () -> library().days(set));
        }

        /** A page of a set: {offset, total, items: [{k, ts, w, h, dur}]}. */
        @JavascriptInterface
        public void items(int id, String set, int offset, int count) {
            later(id, () -> library().items(set, offset, Math.min(count, 600)));
        }

        /** One item's details for the info panel. */
        @JavascriptInterface
        public void info(int id, String key) {
            later(id, () -> {
                Library.Item it = library().find(key);
                if (it == null) throw new IllegalArgumentException("introuvable");
                return Library.info(getContentResolver(), it);
            });
        }

        /** Back to wherever the box was before. */
        @JavascriptInterface
        public void leave() {
            runOnUiThread(PhotosActivity.this::finish);
        }
    }
}
