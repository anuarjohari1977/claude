package com.fhsb.slaisd;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Base64;
import android.util.Log;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewFeature;

import org.json.JSONObject;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * SLA ISD Zon 3 & Zon 5 — pembalut WebView untuk dashboard HTML.
 * Dashboard dibungkus dalam assets/web dan dihidangkan di https://appassets.androidplatform.net
 * supaya fetch ke Web App Apps Script berfungsi seperti di laman web.
 */
public class MainActivity extends Activity {

    private static final String TAG = "SLA-ISD";
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/assets/web/index.html";
    private static final int BG = 0xFF10151C;
    private static final int REQ_FILE = 41;
    private static final String SAVE_DIR = "SLA-ISD";

    private static final String P_URL = "script_url";
    private static final String P_KEY = "script_key";
    private static final String P_ASKED = "asked_settings";

    private WebView web;
    private WebViewAssetLoader assets;
    private SharedPreferences prefs;
    private ValueCallback<Uri[]> fileCallback;
    private long lastBack;
    private boolean askedThisRun;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("tetapan", MODE_PRIVATE);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        // Android 15+: paparan edge-to-edge dipaksa; elak kandungan di bawah bar status / papan kekunci.
        if (Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            });
        }

        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setSupportMultipleWindows(false);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, false); // dashboard sudah bertema gelap
        }

        assets = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());

        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        if (web.getUrl() == null) web.loadUrl(START_URL);
    }

    // ---------------- tetapan Apps Script ----------------

    private String cfg(String key, int defRes) {
        String v = prefs.getString(key, null);
        return v != null ? v : getString(defRes).trim();
    }

    private String scriptUrl() { return cfg(P_URL, R.string.default_script_url); }

    private String scriptKey() { return cfg(P_KEY, R.string.default_script_key); }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    void showSettings(boolean firstRun) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(8), dp(22), 0);

        TextView info = new TextView(this);
        info.setText(R.string.settings_info);
        info.setTextSize(13);
        box.addView(info);

        TextView l1 = new TextView(this);
        l1.setText(R.string.settings_url);
        l1.setPadding(0, dp(14), 0, 0);
        box.addView(l1);
        EditText url = new EditText(this);
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint("https://script.google.com/macros/s/…/exec");
        url.setText(scriptUrl());
        box.addView(url);

        TextView l2 = new TextView(this);
        l2.setText(R.string.settings_key);
        l2.setPadding(0, dp(10), 0, 0);
        box.addView(l2);
        EditText key = new EditText(this);
        key.setSingleLine(true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        key.setText(scriptKey());
        box.addView(key);

        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(R.string.settings_title)
                .setView(box)
                .setPositiveButton(R.string.settings_save, null)
                .setNegativeButton(firstRun ? R.string.settings_later : R.string.cancel, null)
                .setNeutralButton(R.string.settings_reload, (dlg, w) -> web.reload())
                .create();
        d.setOnShowListener(x -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String u = url.getText().toString().trim();
            String k = key.getText().toString().trim();
            if (!u.isEmpty() && !u.startsWith("https://")) {
                url.setError(getString(R.string.settings_bad_url));
                return;
            }
            prefs.edit().putString(P_URL, u).putString(P_KEY, k).putBoolean(P_ASKED, true).apply();
            d.dismiss();
            toast(getString(u.isEmpty() ? R.string.settings_saved_offline : R.string.settings_saved));
            web.reload();
        }));
        d.setOnDismissListener(x -> prefs.edit().putBoolean(P_ASKED, true).apply());
        d.show();
    }

    // ---------------- simpan fail (laporan PDF / XLSX) ----------------

    /** Simpan ke Download/SLA-ISD. Pulangkan "ok" atau mesej ralat. */
    String saveToDownloads(String name, String mime, String b64) {
        try {
            String safe = name == null ? "" : name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
            if (safe.isEmpty()) safe = "fail";
            if (mime == null || mime.isEmpty()) {
                int dot = safe.lastIndexOf('.');
                String ext = dot >= 0 ? safe.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
                mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if (mime == null) mime = "application/octet-stream";
            }
            byte[] bytes = Base64.decode(b64, Base64.DEFAULT);

            ContentResolver cr = getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, safe);
            cv.put(MediaStore.Downloads.MIME_TYPE, mime);
            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + SAVE_DIR);
            cv.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return "Folder Download tidak dapat dibuka";
            try (OutputStream out = cr.openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("Fail tidak dapat ditulis");
                out.write(bytes);
            } catch (Exception e) {
                cr.delete(uri, null, null);
                throw e;
            }
            cv.clear();
            cv.put(MediaStore.Downloads.IS_PENDING, 0);
            cr.update(uri, cv, null, null);

            final String shown = safe, type = mime;
            runOnUiThread(() -> savedDialog(shown, uri, type));
            return "ok";
        } catch (Throwable e) {
            Log.e(TAG, "saveFile", e);
            return "Gagal simpan: " + e.getMessage();
        }
    }

    private void savedDialog(String name, Uri uri, String mime) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.saved_title)
                .setMessage(getString(R.string.saved_msg, name, Environment.DIRECTORY_DOWNLOADS + "/" + SAVE_DIR))
                .setPositiveButton(R.string.open, (d, w) -> {
                    Intent v = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(Intent.createChooser(v, name));
                    } catch (ActivityNotFoundException e) {
                        toast(getString(R.string.no_viewer));
                    }
                })
                .setNegativeButton(R.string.ok, null)
                .show();
    }

    void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
    }

    // ---------------- jambatan JavaScript ----------------

    public final class Bridge {
        @JavascriptInterface
        public String getConfig() {
            try {
                JSONObject o = new JSONObject();
                o.put("scriptUrl", scriptUrl());
                o.put("scriptKey", scriptKey());
                o.put("app", "android");
                o.put("version", versionName());
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public String saveFile(String name, String mime, String base64) {
            return saveToDownloads(name, mime, base64);
        }

        @JavascriptInterface
        public void toast(String msg) {
            MainActivity.this.toast(msg);
        }

        @JavascriptInterface
        public void openSettings() {
            runOnUiThread(() -> showSettings(false));
        }
    }

    // ---------------- WebView ----------------

    private final class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            return assets.shouldInterceptRequest(req.getUrl());
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (HOST.equals(u.getHost())) return false;
            String sc = u.getScheme() == null ? "" : u.getScheme();
            if (sc.equals("http") || sc.equals("https") || sc.equals("mailto") || sc.equals("tel")) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, u));
                } catch (ActivityNotFoundException e) {
                    toast(getString(R.string.no_viewer));
                }
            }
            return true; // jangan tinggalkan dashboard
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            boolean empty = scriptUrl().isEmpty();
            if (empty && !askedThisRun && !prefs.getBoolean(P_ASKED, false)) {
                askedThisRun = true;
                showSettings(true);
            }
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
            if (fileCallback != null) fileCallback.onReceiveValue(null);
            fileCallback = cb;
            Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            String[] mimes = mimeTypes(params.getAcceptTypes());
            if (mimes.length > 0) pick.putExtra(Intent.EXTRA_MIME_TYPES, mimes);
            if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try {
                startActivityForResult(Intent.createChooser(pick, getString(R.string.pick_file)), REQ_FILE);
            } catch (ActivityNotFoundException e) {
                fileCallback = null;
                cb.onReceiveValue(null);
                toast(getString(R.string.no_picker));
            }
            return true;
        }

        @Override
        public boolean onConsoleMessage(ConsoleMessage m) {
            Log.d(TAG, m.message() + " @" + m.sourceId() + ":" + m.lineNumber());
            return true;
        }
    }

    /** accept=".xlsx,application/pdf" -> senarai jenis MIME untuk pemilih fail Android. */
    static String[] mimeTypes(String[] accept) {
        Set<String> out = new LinkedHashSet<>();
        if (accept != null) {
            for (String group : accept) {
                if (group == null) continue;
                for (String raw : group.split(",")) {
                    String t = raw.trim().toLowerCase(Locale.ROOT);
                    if (t.isEmpty()) continue;
                    if (t.startsWith(".")) {
                        String ext = t.substring(1);
                        if (ext.equals("xlsx")) {
                            out.add("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
                            out.add("application/octet-stream"); // sesetengah pengurus fail tidak kenal .xlsx
                        } else {
                            String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                            if (m != null) out.add(m);
                        }
                    } else if (t.contains("/")) {
                        out.add(t);
                    }
                }
            }
        }
        return out.toArray(new String[0]);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_FILE) {
            super.onActivityResult(requestCode, resultCode, data);
            return;
        }
        if (fileCallback == null) return;
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            ClipData clip = data.getClipData();
            if (clip != null && clip.getItemCount() > 0) {
                ArrayList<Uri> list = new ArrayList<>();
                for (int i = 0; i < clip.getItemCount(); i++) list.add(clip.getItemAt(i).getUri());
                result = list.toArray(new Uri[0]);
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(result);
        fileCallback = null;
    }

    // ---------------- butang Kembali ----------------

    private static final String CLOSE_POPUP_JS =
            "(function(){var d=document.querySelectorAll('dialog[open]');" +
            "if(d.length){d[d.length-1].close();return 1}return 0})()";

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        web.evaluateJavascript(CLOSE_POPUP_JS, closed -> {
            if ("1".equals(closed)) return;            // popup ditutup dahulu
            if (web.canGoBack()) {
                web.goBack();
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (now - lastBack < 2000) {
                finish();
            } else {
                lastBack = now;
                Toast.makeText(this, R.string.back_again, Toast.LENGTH_SHORT).show();
            }
        });
    }

    // ---------------- kitaran hayat ----------------

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.removeJavascriptInterface("AndroidApp");
            web.destroy();
        }
        super.onDestroy();
    }
}
