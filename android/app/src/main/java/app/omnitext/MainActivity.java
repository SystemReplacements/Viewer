package app.omnitext;

import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.ViewGroup;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;

import com.getcapacitor.BridgeActivity;
import com.getcapacitor.WebViewListener;

// WebView whole-page zoom stays off (the default): pinch-to-zoom is handled in the
// editor so only the document zooms, driving its zoom control.
public class MainActivity extends BridgeActivity {
    /** Sent by the SR start screen's "Create new": opens Omnitext's new-document dialog. */
    public static final String EXTRA_NEW = "sr_new";
    private static final String CLICK_NEW =
        "(function f(n){var b=document.querySelector('.sr-welcome .ot-welcome-btn.primary');"
        + "if(b){b.click();}else if(n>0){setTimeout(function(){f(n-1);},100);}})(100)";
    private boolean pendingNew;
    /**
     * Omnitext's own start screen is replaced by the SR one (StartActivity): once a dialog or a
     * document has been shown and the user is back on Omnitext's start screen with nothing open,
     * close this screen so the SR start screen shows instead.
     */
    private static final String WATCH_HOME =
        "(function(){if(window.__srHome)return;window.__srHome=1;var t0=Date.now(),seen=false,armed=false;"
        + "setInterval(function(){var w=document.querySelector('.sr-welcome');var welcome=!!(w&&w.offsetParent!==null);"
        + "var modal=!!document.querySelector('.modal:not([hidden])');"
        + "if(modal){armed=true;return;}"
        + "if(!welcome){if(seen||Date.now()-t0>3000)armed=true;return;}"
        + "seen=true;if(armed&&window.SrViewer){armed=false;SrViewer.home();}},400);})()";

    /** Called from WATCH_HOME. */
    public class SrBridge {
        @android.webkit.JavascriptInterface
        public void home() { runOnUiThread(MainActivity.this::finish); }
    }

    // Survives recreate(), so a renderer that dies again at once does not loop.
    private static long lastRendererLoss;
    private WebView deadWebView;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(FileOpenerPlugin.class); // must precede super.onCreate
        registerPlugin(PrinterPlugin.class);
        registerPlugin(SystemBarsPlugin.class);
        registerPlugin(MediaPlaybackPlugin.class);
        registerPlugin(HandoffPlugin.class);
        registerPlugin(SecretPlugin.class);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        if (getBridge() != null) getBridge().getWebView().setWebChromeClient(new FileChooserClient(getBridge()));
        // Android kills the WebView's renderer on low memory; unhandled, that ends the whole app.
        // Restart the activity with a new WebView instead: autosave brings back unsaved work.
        if (getBridge() != null) getBridge().addWebViewListener(new WebViewListener() {
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                recoverFromRendererLoss(view);
                return true;
            }
        });
        FileOpenerPlugin.handleIntent(this, getIntent());
        pendingNew = getIntent() != null && getIntent().getBooleanExtra(EXTRA_NEW, false);
        if (getBridge() != null) {
            getBridge().getWebView().addJavascriptInterface(new SrBridge(), "SrViewer");
            getBridge().addWebViewListener(new WebViewListener() {
                @Override
                public void onPageLoaded(WebView view) {
                    view.evaluateJavascript(WATCH_HOME, null);
                    if (pendingNew) { pendingNew = false; view.evaluateJavascript(CLICK_NEW, null); }
                }
            });
        }
        // Back steps out inside the app first (fullscreen, a popup, the document); only the start screen exits.
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (getBridge() == null) {
                    exitBack(this);
                    return;
                }
                getBridge().getWebView().evaluateJavascript(
                    "window.omnitextBack ? window.omnitextBack() : false",
                    value -> { if (!"true".equals(value)) exitBack(this); });
            }
        });
    }

    private void recoverFromRendererLoss(WebView view) {
        if (deadWebView != null) return;
        deadWebView = view;
        if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
        long now = SystemClock.elapsedRealtime();
        boolean again = now - lastRendererLoss < 10_000;
        lastRendererLoss = now;
        if (again) finish();
        else recreate();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (deadWebView != null) deadWebView.destroy();
    }

    private void exitBack(OnBackPressedCallback cb) {
        cb.setEnabled(false);
        getOnBackPressedDispatcher().onBackPressed();
        cb.setEnabled(true);
    }

    @Override
    public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // App brought to front for a new file: stash it; the WebView pulls on resume,
        // or now when it stays visible (split screen): the open document is kept, not replaced.
        FileOpenerPlugin.handleIntent(this, intent);
        if (getBridge() != null) getBridge().triggerWindowJSEvent("omnitextNewIntent");
        if (getBridge() != null && intent.getBooleanExtra(EXTRA_NEW, false)) getBridge().getWebView().evaluateJavascript(CLICK_NEW, null);
    }
}
