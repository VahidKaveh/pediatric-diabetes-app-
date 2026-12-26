package ir.example.diabetesapp;

import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.view.ActionMode;
import android.view.View;

import androidx.core.splashscreen.SplashScreen;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        // Theme.SplashScreen requires installSplashScreen() before
        // super.onCreate() so the bright launch theme hands over to
        // postSplashScreenTheme instead of leaving a dark window.
        SplashScreen.installSplashScreen(this);
        registerPlugin(SecureTokenPlugin.class);
        // Explicit registration (1.8.4): the shipped capacitor.plugins.json
        // was empty in manual assemblies, so App/LocalNotifications never
        // registered. CapacitorHttp is core-registered by Bridge itself.
        registerPlugin(com.capacitorjs.plugins.app.AppPlugin.class);
        registerPlugin(com.capacitorjs.plugins.localnotifications.LocalNotificationsPlugin.class);
        super.onCreate(savedInstanceState);

        // Window/WebView background matches the app's own background for
        // the phone's day/night mode, so neither a white nor a black
        // frame shows around the page while it paints. (The splash
        // itself stays bright; see styles.xml.)
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        int background = Color.parseColor(night ? "#0d1512" : "#f4f8f6");
        getWindow().setBackgroundDrawable(new ColorDrawable(background));
        getWindow().getDecorView().setBackgroundColor(background);

        // Native selection suppression (1.8.2): on the family phone a
        // long-press in a settings numeric field still opened the
        // Android Cut/Translate/Copy action mode and painted a huge
        // opaque white overlay, despite CSS user-select:none and JS
        // selectstart/contextmenu guards. The selection action mode is
        // therefore refused at the Activity level below
        // (onWindowStartingActionMode returns null) and the WebView
        // itself is not long-clickable, so native selection cannot
        // start at all. Typing, deleting, caret placement and keyboard
        // clipboard paste are unaffected; only the long-press
        // selection toolbar is gone, in every field.
        try {
            WebView webView = getBridge().getWebView();
            if (webView != null) {
                webView.setBackgroundColor(background);
                webView.setLongClickable(false);
                webView.setOnLongClickListener(v -> true);
                WebSettings settings = webView.getSettings();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    settings.setForceDark(WebSettings.FORCE_DARK_OFF);
                }
                // Cap the system font-scale zoom the WebView applies:
                // at the phone's largest font setting the settings
                // numbers (21, 11:00, 150/100) overflowed and clipped.
                // The app has its own font-size settings (up to 130%)
                // for anyone who needs bigger text, so layout stays
                // intact instead of numbers being cut off.
                int textZoom = settings.getTextZoom();
                if (textZoom > 120) {
                    settings.setTextZoom(120);
                }
            }
        } catch (Exception ignored) {
            // Never let a shell tweak block opening the app; worst case
            // the WebView keeps its defaults.
        }
    }

    // Refuse every floating/contextual action mode (the Android text
    // selection Cut/Copy/Translate toolbar) before it can appear.
    // This is the native half of the white-overlay fix; the web layer
    // also cancels selectstart/contextmenu, but on the family phone
    // that alone did not stop the toolbar.
    @Override
    public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) {
        return null;
    }

    @Override
    public ActionMode onWindowStartingActionMode(
            ActionMode.Callback callback, int type) {
        return null;
    }

    @Override
    public void onActionModeStarted(ActionMode mode) {
        super.onActionModeStarted(mode);
        if (mode != null) {
            mode.finish();
        }
    }
}
