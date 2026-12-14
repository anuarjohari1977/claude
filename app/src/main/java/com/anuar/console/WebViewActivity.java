package com.anuar.console;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

public abstract class WebViewActivity extends Activity {

    private static final int REQ_FILE = 11;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Safari/537.36";

    protected abstract int acc();

    private WebView web;
    private ProgressBar bar;
    private ValueCallback<Uri[]> fileCallback;
    private boolean desktop = false;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        int color = Accounts.color(acc());
        getWindow().setStatusBarColor(Accounts.BAR);
        getWindow().setNavigationBarColor(Accounts.BG);

        String label = getIntent().getStringExtra("label");
        if (label == null) label = Accounts.label(this, acc());
        setTaskDescription(new android.app.ActivityManager.TaskDescription(label, null, color));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Accounts.BG);

        // ---- Bar atas ----
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(Accounts.BAR);
        top.setPadding(Accounts.dp(this, 2), 0, Accounts.dp(this, 4), 0);

        // Butang back: terus ke skrin utama (pilih akaun). Sesi akaun kekal.
        // Butang back telefon masih undur satu halaman.
        TextView back = iconButton("←", v -> goToMenu());
        back.setContentDescription("Kembali ke menu utama");
        top.addView(back);

        View dot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        dot.setBackground(d);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Accounts.dp(this, 10), Accounts.dp(this, 10));
        dlp.rightMargin = Accounts.dp(this, 10);
        top.addView(dot, dlp);

        TextView title = new TextView(this);
        title.setText(label);
        title.setTextColor(Accounts.TEXT);
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        top.addView(iconButton("⌂", v -> web.loadUrl(Accounts.HOME)));
        top.addView(iconButton("⟳", v -> web.reload()));
        TextView menuBtn = iconButton("⋮", null);
        menuBtn.setOnClickListener(this::showMenu);
        top.addView(menuBtn);

        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Accounts.dp(this, 52)));

        View strip = new View(this);
        strip.setBackgroundColor(color);
        root.addView(strip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Accounts.dp(this, 2)));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(color));
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Accounts.dp(this, 3)));

        // ---- WebView ----
        web = new WebView(this);
        root.addView(web, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        setupWebView();

        if (saved != null && web.restoreState(saved) != null) return;
        String url = getIntent().getStringExtra("url");
        web.loadUrl(url != null ? url : Accounts.HOME);
    }

    private TextView iconButton(String text, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(Accounts.TEXT);
        b.setTextSize(22);
        b.setGravity(Gravity.CENTER);
        b.setBackgroundResource(android.R.drawable.list_selector_background);
        if (l != null) b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(Accounts.dp(this, 46), Accounts.dp(this, 46)));
        return b;
    }

    /** Cari email akaun: cuba API akaun dahulu, kemudian teks halaman. */
    private static final String DETECT_EMAIL_JS =
            "(async function(){try{"
            + "var e=null;"
            + "var paths=['/api/account','/api/auth/current_account','/api/me','/api/console/account'];"
            + "for(var i=0;i<paths.length&&!e;i++){try{"
            + "var r=await fetch(paths[i],{credentials:'include'});"
            + "if(r.ok){var t=await r.text();"
            + "var m=t.match(/\\\"email(?:_address)?\\\"\\s*:\\s*\\\"([^\\\"]+@[^\\\"]+)\\\"/);"
            + "if(m)e=m[1];}}catch(x){}}"
            + "if(!e){var all=((document.body&&document.body.innerText)||'').match(/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}/g)||[];"
            + "for(var j=0;j<all.length;j++){if(!/@(anthropic|claude)\\.(com|ai)$/i.test(all[j])){e=all[j];break;}}}"
            + "if(e&&window.AnuarBridge)AnuarBridge.setEmail(e);"
            + "}catch(err){}})();";

    /** Dipanggil oleh JS bila email dijumpai. Hanya diterima dari laman Claude/Anthropic. */
    private class Bridge {
        @JavascriptInterface
        public void setEmail(String email) {
            runOnUiThread(() -> {
                String url = web.getUrl();
                String host = url == null ? null : Uri.parse(url).getHost();
                if (host == null || !isInternal(host.toLowerCase()) || host.contains("stripe")
                        || host.contains("cloudflare")) return;
                if (email == null || !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) return;
                if (!email.equals(Accounts.email(WebViewActivity.this, acc()))) {
                    Accounts.setEmail(WebViewActivity.this, acc(), email);
                }
            });
        }
    }

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);

        web.addJavascriptInterface(new Bridge(), "AnuarBridge");

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return handleUrl(req.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
                Uri u = Uri.parse(url);
                if (u.getHost() != null && isInternal(u.getHost().toLowerCase())) {
                    view.evaluateJavascript(DETECT_EMAIL_JS, null);
                    // Dashboard dimuat secara dinamik; cuba sekali lagi selepas 4 saat
                    view.postDelayed(() -> view.evaluateJavascript(DETECT_EMAIL_JS, null), 4000);
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int p) {
                bar.setProgress(p);
                bar.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    toast("Tiada app untuk pilih fail");
                    return false;
                }
                return true;
            }
        });

        web.setDownloadListener((url, ua, disposition, mime, length) -> {
            try {
                String name = URLUtil.guessFileName(url, disposition, mime);
                DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
                r.setMimeType(mime);
                r.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url));
                r.addRequestHeader("User-Agent", ua);
                r.setTitle(name);
                r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE)).enqueue(r);
                toast("Memuat turun: " + name);
            } catch (Exception e) {
                openExternal(Uri.parse(url));
            }
        });
    }

    /** true = jangan muat dalam WebView */
    private boolean handleUrl(Uri u) {
        String scheme = u.getScheme() == null ? "" : u.getScheme();
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase();

        if (!scheme.equals("http") && !scheme.equals("https")) {
            openExternal(u); // mailto:, tel:, intent: dll
            return true;
        }
        if (host.equals("accounts.google.com")) {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Login Google tak disokong")
                    .setMessage("Google tak benarkan login dalam app WebView. Sila guna login EMAIL di skrin login.")
                    .setPositiveButton("OK", null)
                    .show();
            return true;
        }
        if (isInternal(host)) return false;
        openExternal(u);
        return true;
    }

    private static boolean isInternal(String h) {
        return h.equals("claude.com") || h.endsWith(".claude.com")
                || h.equals("claude.ai") || h.endsWith(".claude.ai")
                || h.equals("anthropic.com") || h.endsWith(".anthropic.com")
                || h.endsWith("stripe.com") || h.endsWith("stripe.network")
                || h.endsWith("cloudflare.com");
    }

    private void openExternal(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (Exception e) {
            toast("Tak dapat buka: " + u);
        }
    }

    private void showMenu(View anchor) {
        PopupMenu m = new PopupMenu(this, anchor);
        m.getMenu().add(0, 1, 0, desktop ? "Mod mobile" : "Mod desktop");
        m.getMenu().add(0, 2, 1, "Salin URL");
        m.getMenu().add(0, 3, 2, "Buka dalam browser");
        m.getMenu().add(0, 4, 3, "Log keluar & padam data akaun ini");
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    desktop = !desktop;
                    web.getSettings().setUserAgentString(desktop ? DESKTOP_UA : null);
                    web.reload();
                    return true;
                case 2:
                    ClipboardManager cb = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cb.setPrimaryClip(ClipData.newPlainText("url", web.getUrl()));
                    toast("URL disalin");
                    return true;
                case 3:
                    if (web.getUrl() != null) openExternal(Uri.parse(web.getUrl()));
                    return true;
                case 4:
                    confirmLogout();
                    return true;
            }
            return false;
        });
        m.show();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Log keluar?")
                .setMessage("Semua cookie & data login untuk akaun ini akan dipadam. Akaun lain tak terjejas.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Log keluar", (dlg, w) -> {
                    CookieManager.getInstance().removeAllCookies(ok -> {
                        CookieManager.getInstance().flush();
                        WebStorage.getInstance().deleteAllData();
                        web.clearCache(true);
                        web.clearHistory();
                        Accounts.setEmail(this, acc(), null);
                        web.loadUrl(Accounts.HOME);
                        toast("Data akaun dipadam");
                    });
                })
                .show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String url = intent.getStringExtra("url");
        if (url != null) web.loadUrl(url);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_FILE) {
            if (fileCallback != null) {
                fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        goBack();
    }

    private void goBack() {
        if (web.canGoBack()) web.goBack();
        else goToMenu();
    }

    private void goToMenu() {
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(i);
        moveTaskToBack(true);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private void toast(String msg) {
        runOnUiThread(() -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show());
    }
}
