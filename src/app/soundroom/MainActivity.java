package app.soundroom;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import android.content.SharedPreferences;

import org.json.JSONObject;

import java.lang.reflect.Method;

/**
 * Hosts the Soundroom mixer (assets/index.html) in a WebView. The page makes every sound live with
 * the Web Audio API. To keep it playing with the screen off, this activity never pauses the WebView,
 * keeps the WebView's renderer process at important priority, and starts PlaybackService (a
 * foreground media service with a wake lock and lock-screen controls) while sound is playing.
 */
public class MainActivity extends Activity {
    static final String ACTION_TOGGLE = "app.soundroom.TOGGLE";
    static final String ACTION_PAUSE = "app.soundroom.PAUSE";

    private WebView web;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver fromService = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (web == null) return;
            String js = ACTION_PAUSE.equals(i.getAction())
                    ? "window.srPause && srPause()"
                    : "window.srToggle && srToggle()";
            web.evaluateJavascript(js, null);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#0a1d22"));
        getWindow().setNavigationBarColor(Color.parseColor("#0a1d22"));
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#0a1d22"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setBlockNetworkLoads(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return !url.startsWith("file:///android_asset/");
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Bridge(), "SR");
        keepRendererImportant(web);
        web.loadUrl("file:///android_asset/index.html");
        setContentView(web);

        IntentFilter f = new IntentFilter();
        f.addAction(ACTION_TOGGLE);
        f.addAction(ACTION_PAUSE);
        registerReceiver(fromService, f);
    }

    /** API 26+: WebView.setRendererPriorityPolicy(RENDERER_PRIORITY_IMPORTANT, false), so Android
     *  does not lower the sound-making renderer process when the screen goes off. */
    private static void keepRendererImportant(WebView w) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            Method m = WebView.class.getMethod("setRendererPriorityPolicy", int.class, boolean.class);
            m.invoke(w, 2, false);
        } catch (Exception ignored) {
        }
    }

    // Deliberately no web.onPause()/pauseTimers(): the page must keep running in the background.

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(fromService); } catch (Exception ignored) { }
        stopService(new Intent(this, PlaybackService.class));
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // Back goes to the home screen instead of closing, so sound keeps playing.
        moveTaskToBack(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.evaluateJavascript("window.onResumeApp && onResumeApp()", null);
    }

    private void js(final String code) {
        ui.post(new Runnable() {
            public void run() { if (web != null) web.evaluateJavascript(code, null); }
        });
    }

    class Bridge {
        private JSONObject pending;

        /** Checks GitHub for a newer version (at most every 6 hours unless manual);
         *  calls onUpdate(info or null, manual, error) in the page. Same method as Masareef. */
        @JavascriptInterface
        public void checkUpdate(final boolean manual) {
            final SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
            if (!manual && System.currentTimeMillis() - prefs.getLong("update_checked", 0) < 6 * 3600 * 1000L) return;
            new Thread(new Runnable() {
                public void run() {
                    String info = "null", err = "null";
                    try {
                        JSONObject o = Updater.check(MainActivity.this);
                        prefs.edit().putLong("update_checked", System.currentTimeMillis()).apply();
                        pending = o;
                        if (o != null) info = o.toString();
                    } catch (Exception e) {
                        err = JSONObject.quote(String.valueOf(e.getMessage()));
                    }
                    js("window.onUpdate && onUpdate(" + info + "," + manual + "," + err + ")");
                }
            }).start();
        }

        @JavascriptInterface
        public void installUpdate() {
            final JSONObject o = pending;
            if (o == null) return;
            new Thread(new Runnable() {
                public void run() {
                    try {
                        Updater.downloadAndInstall(MainActivity.this, o, new Updater.Progress() {
                            public void on(int pct) { js("onUpdateProgress(" + pct + ")"); }
                        });
                        js("onUpdateProgress(101)");
                    } catch (Exception e) {
                        js("onUpdateProgress(-1);toast(" + JSONObject.quote("Update failed: " + e.getMessage()) + ")");
                    }
                }
            }).start();
        }

        @JavascriptInterface
        public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
        }

        /** Called by the page whenever playback starts, stops or the journey title changes. */
        @JavascriptInterface
        public void state(final boolean playing, final String title, final String sub) {
            ui.post(new Runnable() {
                public void run() {
                    Intent i = new Intent(MainActivity.this, PlaybackService.class);
                    i.setAction(PlaybackService.ACTION_STATE);
                    i.putExtra("playing", playing);
                    i.putExtra("title", title);
                    i.putExtra("sub", sub);
                    if (playing || PlaybackService.running) {
                        if (Build.VERSION.SDK_INT >= 26) startForegroundServiceCompat(i);
                        else startService(i);
                    }
                }
            });
        }
    }

    private void startForegroundServiceCompat(Intent i) {
        try {
            Context.class.getMethod("startForegroundService", Intent.class).invoke(this, i);
        } catch (Exception e) {
            startService(i);
        }
    }
}
