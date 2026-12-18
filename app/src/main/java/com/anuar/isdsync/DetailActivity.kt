package com.anuar.isdsync

import android.graphics.Color
import android.os.Bundle
import android.view.MenuItem
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

/** Buka tiket dalam ISD (sesi login dikongsi), dengan butang kembali ke Paparan. */
class DetailActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var triedAlt = false
    private var hops = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra("id") ?: run { finish(); return }
        title = "Tiket #$id"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#0b1220")) }
        val back = Button(this).apply {
            text = "←  Kembali ke Paparan"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1A73C8"))
            setOnClickListener { finish() }
        }
        web = WebView(this)
        root.addView(back, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true
            useWideViewPort = true; loadWithOverviewMode = true
            builtInZoomControls = true; displayZoomControls = false
            // Paparan desktop supaya ISD tidak alihkan ke app mudah alih (mesdp://)
            userAgentString = userAgentString.replace(Regex("; wv\\)"), ")").replace(" Mobile", "")
        }
        val alt = "https://isd.moe.gov.my/ui/requests/$id/details"
        val old = "https://isd.moe.gov.my/WorkOrder.do?woMode=viewWO&woID=$id"
        web.webViewClient = object : WebViewClient() {
            // ISD cuba buka app "mesdp://" (ManageEngine) — sekat dan kekal dalam paparan web
            override fun shouldOverrideUrlLoading(v: WebView?, r: WebResourceRequest?): Boolean {
                val u = r?.url ?: return false
                if (u.scheme == "http" || u.scheme == "https") return false
                if (r.isForMainFrame && hops++ < 2) v?.loadUrl(if (v.url?.contains("/ui/requests/") == true) old else alt)
                return true
            }
            override fun onReceivedHttpError(v: WebView?, r: WebResourceRequest?, resp: WebResourceResponse?) {
                if (r?.isForMainFrame == true && !triedAlt) { triedAlt = true; v?.loadUrl(old) }
            }
        }
        web.loadUrl(alt)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }
}
