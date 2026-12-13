package ee.saanikaart.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    static final String HOME = "https://saanikaart.github.io/";
    static final String[] LOC = {Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};

    private WebView web;
    private GeolocationPermissions.Callback geoCb;
    private String geoOrigin;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Color.parseColor("#b3261e"));
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString() + " SaanikaartApp/" + BuildConfigVersion.name(this));

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("saanikaart.github.io".equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) v.loadUrl("file:///android_asset/offline.html");
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (hasLocation()) {
                    cb.invoke(origin, true, false);
                } else {
                    geoCb = cb;
                    geoOrigin = origin;
                    requestPermissions(LOC, 1);
                }
            }
        });
        web.addJavascriptInterface(new Bridge(), "SaanikaartNative");

        if (saved != null) web.restoreState(saved);
        else web.loadUrl(startUrl(getIntent()));
    }

    private String startUrl(Intent i) {
        Uri d = i != null ? i.getData() : null;
        if (d != null && "saanikaart.github.io".equals(d.getHost())) return d.toString();
        return HOME;
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code == 1 && geoCb != null) {
            geoCb.invoke(geoOrigin, hasLocation(), false);
            geoCb = null;
        }
        web.evaluateJavascript("window.onNativePermission&&window.onNativePermission(" + hasLocation() + ")", null);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else moveTaskToBack(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.evaluateJavascript("window.onNativeResume&&window.onNativeResume()", null);
    }

    /** Veebiosa kasutab: window.SaanikaartNative */
    class Bridge {
        @JavascriptInterface
        public boolean isRecording() { return RecService.running; }

        @JavascriptInterface
        public boolean hasLocation() { return MainActivity.this.hasLocation(); }

        @JavascriptInterface
        public String start() {
            if (!MainActivity.this.hasLocation()) {
                runOnUiThread(() -> requestPermissions(LOC, 1));
                return "noperm";
            }
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2));
            }
            if (!RecService.running) {
                File f = RecService.trackFile(MainActivity.this);
                if (f.exists()) f.delete();
            }
            Intent i = new Intent(MainActivity.this, RecService.class);
            startForegroundService(i);
            return "ok";
        }

        @JavascriptInterface
        public void stop() {
            stopService(new Intent(MainActivity.this, RecService.class));
        }

        /** Punktid alates indeksist from: JSON [[lat,lng,t,kiirus_m_s,täpsus],...] */
        @JavascriptInterface
        public String points(int from) {
            StringBuilder sb = new StringBuilder("[");
            File f = RecService.trackFile(MainActivity.this);
            if (f.exists()) {
                try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                    String line;
                    int i = 0;
                    boolean first = true;
                    while ((line = r.readLine()) != null) {
                        if (line.isEmpty()) continue;
                        if (i++ < from) continue;
                        if (!first) sb.append(',');
                        sb.append('[').append(line).append(']');
                        first = false;
                    }
                } catch (Exception ignored) {
                }
            }
            return sb.append(']').toString();
        }

        @JavascriptInterface
        public void clear() {
            File f = RecService.trackFile(MainActivity.this);
            if (f.exists()) f.delete();
        }

        @JavascriptInterface
        public void share(String text) {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
            startActivity(Intent.createChooser(i, "Saada"));
        }

        @JavascriptInterface
        public void openSettings() {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        }

        @JavascriptInterface
        public void openBatterySettings() {
            try {
                Intent i = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Exception e) {
                openSettings();
            }
        }

        /** Salvestab faili kausta Allalaadimised (Download) */
        @JavascriptInterface
        public boolean saveFile(String name, String mime, String content) {
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Downloads.DISPLAY_NAME, name);
                    v.put(MediaStore.Downloads.MIME_TYPE, mime);
                    Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (uri == null) return false;
                    try (OutputStream o = getContentResolver().openOutputStream(uri)) {
                        o.write(content.getBytes(StandardCharsets.UTF_8));
                    }
                    return true;
                }
                File f = new File(getExternalFilesDir(null), name);
                try (OutputStream o = new java.io.FileOutputStream(f)) {
                    o.write(content.getBytes(StandardCharsets.UTF_8));
                }
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public String version() { return BuildConfigVersion.name(MainActivity.this); }
    }
}
