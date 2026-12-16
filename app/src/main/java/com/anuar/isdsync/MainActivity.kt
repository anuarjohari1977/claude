package com.anuar.isdsync

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.util.Base64
import android.view.Menu
import android.view.MenuItem
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        const val HOME = "https://isd.moe.gov.my/"
        const val HOME_VIEW = "https://isd.moe.gov.my/ui/home?view_type=my_view"
        const val MAX_PAGES = 30
        const val DEFAULT_BOX = "https://box.fhsbatwork.com.my/s/ePDe5kdfxjdkeai"
        const val DEFAULT_MODEL = "claude-sonnet-5-5"
    }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())

    private var loginTried = false
    private var syncing = false
    private var pageCount = 0
    private var noNewCount = 0
    private var openRetry = 0
    private var afterLoad: (() -> Unit)? = null
    @Volatile private var onDetails: ((String) -> Unit)? = null
    private var headers: List<String> = emptyList()
    private val rows = LinkedHashMap<String, List<String>>()

    private val prefs by lazy {
        val key = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            this, "isd_cred", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    inner class Bridge {
        @JavascriptInterface
        fun details(json: String) { onDetails?.invoke(json) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        setContentView(R.layout.activity_main)
        supportActionBar?.subtitle = "v" + BuildConfig.VERSION_NAME
        web = findViewById(R.id.web)
        status = findViewById(R.id.status)

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        web.addJavascriptInterface(Bridge(), "AnuarBridge")
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!syncing) setStatus("Memuatkan…")
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                if (!syncing) setStatus("Sedia")
                if (!loginTried && hasCreds()) handler.postDelayed({ tryLogin() }, 1200)
                afterLoad?.let { afterLoad = null; it() }
            }
        }
        web.setDownloadListener { url, ua, cd, mime, _ ->
            try {
                val name = URLUtil.guessFileName(url, cd, mime)
                val req = DownloadManager.Request(Uri.parse(url))
                    .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                    .addRequestHeader("User-Agent", ua)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
                toast("Muat turun: $name")
            } catch (e: Exception) { toast("Gagal muat turun: ${e.message}") }
        }

        findViewById<Button>(R.id.btnLogin).setOnClickListener {
            if (!hasCreds()) { showAccountDialog(); return@setOnClickListener }
            loginTried = false
            web.loadUrl(HOME)
        }
        findViewById<Button>(R.id.btnCopy).setOnClickListener { startSync() }
        findViewById<Button>(R.id.btnView).setOnClickListener { openResults(null) }
        findViewById<Button>(R.id.btnAccount).setOnClickListener { showAccountDialog() }

        if (!hasCreds()) showAccountDialog()
        web.loadUrl(HOME)
        handleOpen(intent)
        CrashLog.showIfAny(this)
        Updater.check(this, manual = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpen(intent)
    }

    private fun handleOpen(i: Intent?) {
        val id = i?.getStringExtra("open") ?: return
        startActivity(Intent(this, DetailActivity::class.java).putExtra("id", id))
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "Semak kemas kini")
        menu.add(0, 2, 1, "Padam data simpanan")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            1 -> Updater.check(this, manual = true)
            2 -> AlertDialog.Builder(this).setMessage("Padam semua rekod tiket yang disimpan dalam app?")
                .setPositiveButton("Padam") { _, _ -> Store.clear(this); toast("Data dipadam") }
                .setNegativeButton("Batal", null).show()
        }
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    // ---------------- Akaun ----------------

    private fun hasCreds() = !prefs.getString("u", "").isNullOrEmpty() && !prefs.getString("p", "").isNullOrEmpty()

    private fun pwField(hint: String, v: String?) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        setText(v)
    }

    private fun showAccountDialog() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, 0) }
        fun label(t: String) = TextView(this).apply { text = t; setPadding(0, pad / 2, 0, 0) }
        val u = EditText(this).apply { hint = "Username"; setText(prefs.getString("u", "")) }
        val p = pwField("Password", prefs.getString("p", ""))
        val d = EditText(this).apply { hint = "Domain (cth: KPM)"; setText(prefs.getString("d", "KPM")) }
        val bx = EditText(this).apply { hint = "Link folder Box"; setText(prefs.getString("box", DEFAULT_BOX)) }
        val bp = pwField("Password link Box (jika ada)", prefs.getString("boxpw", ""))
        val ak = pwField("Claude API key (sk-ant-…)", prefs.getString("apikey", ""))
        val md = EditText(this).apply { hint = "Model"; setText(prefs.getString("model", DEFAULT_MODEL)) }
        box.addView(label("Akaun ISD")); box.addView(u); box.addView(p); box.addView(d)
        box.addView(label("Box FHSB")); box.addView(bx); box.addView(bp)
        box.addView(label("Claude API")); box.addView(ak); box.addView(md)
        AlertDialog.Builder(this)
            .setTitle("Tetapan")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Simpan & Login") { _, _ ->
                prefs.edit().putString("u", u.text.toString().trim())
                    .putString("p", p.text.toString())
                    .putString("d", d.text.toString().trim().ifEmpty { "KPM" })
                    .putString("box", bx.text.toString().trim().ifEmpty { DEFAULT_BOX })
                    .putString("boxpw", bp.text.toString())
                    .putString("apikey", ak.text.toString().trim())
                    .putString("model", md.text.toString().trim().ifEmpty { DEFAULT_MODEL }).apply()
                loginTried = false
                web.loadUrl(HOME)
            }
            .setNeutralButton("Padam") { _, _ -> prefs.edit().clear().apply(); toast("Tetapan dipadam") }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ---------------- Auto login ----------------

    private fun q(s: String) = JSONObject.quote(s)

    private fun tryLogin() {
        val u = prefs.getString("u", "") ?: ""
        val p = prefs.getString("p", "") ?: ""
        val d = prefs.getString("d", "KPM") ?: "KPM"
        val js = """
(function(){
 var pw=document.querySelector('input[type=password]'); if(!pw) return 'NOFORM';
 var root=pw.form||document;
 var us=root.querySelector('input[name=username],#username,input[name=j_username]')||root.querySelector('input[type=text],input[type=email]');
 if(!us) return 'NOUSER';
 function setv(el,v){var s=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;s.call(el,v);
  el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}
 setv(us,${q(u)}); setv(pw,${q(p)});
 var want=${q(d)}.toUpperCase();
 document.querySelectorAll('select').forEach(function(s){for(var j=0;j<s.options.length;j++){
  if(s.options[j].text.trim().toUpperCase()==want){s.selectedIndex=j;s.dispatchEvent(new Event('change',{bubbles:true}));}}});
 var btn=null, bs=document.querySelectorAll('button,input[type=submit],input[type=button]');
 for(var k=0;k<bs.length;k++){var t=(bs[k].innerText||bs[k].value||'').trim().toLowerCase();if(t=='log in'||t=='login'||t=='sign in'){btn=bs[k];break;}}
 if(!btn) btn=root.querySelector('button[type=submit],input[type=submit]');
 setTimeout(function(){ if(btn) btn.click(); else if(pw.form) pw.form.submit(); },500);
 return 'OK';
})();"""
        web.evaluateJavascript(js) { r ->
            if (r?.contains("OK") == true) { loginTried = true; setStatus("Login automatik…") }
            else if (r?.contains("NOFORM") == true) loginTried = true
        }
    }

    // ---------------- Skrip halaman ----------------

    private val openPendingJs = """
(function(){
 function vis(e){return !!(e.offsetWidth||e.offsetHeight||e.getClientRects().length);}
 var bt=document.body.innerText||'';
 if(/my pending requests/i.test(bt) && /\d+\s*-\s*\d+\s*of\s*\d+/i.test(bt)) return 'OPEN';
 var best=null,bestN=1e9;
 document.querySelectorAll('a,span,div,li,td,p,label').forEach(function(e){
  if(!vis(e)) return; var t=(e.innerText||'').replace(/\s+/g,' ').trim();
  if(/^pending requests?\b/i.test(t) && t.length<40){ var n=e.querySelectorAll('*').length; if(n<bestN){best=e;bestN=n;} } });
 if(!best) return 'NOTFOUND';
 best.scrollIntoView({block:'center'});
 best.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));
 return 'CLICKED';
})();"""

    // Fungsi asas: cari juga dalam iframe (same-origin)
    private val PRE = """
 function vis(e){try{return !!(e.offsetWidth||e.offsetHeight||e.getClientRects().length);}catch(x){return false;}}
 function cls(e){return (typeof e.className=='string')?e.className:((e.getAttribute&&e.getAttribute('class'))||'');}
 function dis(e){return e.disabled||e.getAttribute('aria-disabled')=='true'||/disabled/i.test(cls(e))||(e.parentElement&&/disabled/i.test(cls(e.parentElement)));}
 function clk(e){var t=e.querySelector&&(e.querySelector('button,a')||e.querySelector('i,span,svg'))||e;
  t.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true}));}
 function txt(e){var c=(e.textContent||'').replace(/\s+/g,' ').trim();var t=(e.getAttribute&&e.getAttribute('title'))||'';
  if(t && (c=='' || /(\.\.\.|…)$/.test(c) || t.length>c.length)) return t.replace(/\s+/g,' ').trim(); return c;}
 function docs(){var out=[document],i=0;while(i<out.length){var d=out[i++];
  try{d.querySelectorAll('iframe,frame').forEach(function(f){try{if(f.contentDocument)out.push(f.contentDocument);}catch(x){}});}catch(x){}}
  return out;}
 function leaf(e){return !e.children.length || (e.children.length==1 && !e.children[0].children.length);}
"""

    private val scrapeJs = """
(function(){ try{
$PRE
 var D=docs(), h=[], rows=[], diag=[];
 // Cara 1: <table>
 var best=null,bestN=0,bestDoc=null;
 D.forEach(function(d){ d.querySelectorAll('table').forEach(function(t){ if(!vis(t)) return;
  var n=0; t.querySelectorAll('tr').forEach(function(r){ if(r.querySelector('td')) n++; });
  if(n>bestN){best=t;bestN=n;bestDoc=d;} }); });
 if(best){
  best.querySelectorAll('tr').forEach(function(r){ var tds=r.querySelectorAll('td'); if(!tds.length) return;
   var a=[]; tds.forEach(function(td){a.push(txt(td));}); rows.push(a); });
  var cols=rows.length?rows[0].length:0, th=best.querySelectorAll('th');
  if(!th.length || Math.abs(th.length-cols)>1){
   var cand=null; bestDoc.querySelectorAll('table').forEach(function(t){ var x=t.querySelectorAll('th');
    if(vis(t) && x.length && Math.abs(x.length-cols)<=1 && (!cand||x.length>cand.length)) cand=x; });
   if(cand) th=cand;
  }
  th.forEach(function(x){h.push(txt(x));});
 }
 // Cara 2: grid berasaskan div — cari sel ID (nombor 5-8 digit) dan naik ke baris
 if(!rows.length){
  D.forEach(function(d){
   var seenRow=new Set();
   d.querySelectorAll('a,span,div,td,p').forEach(function(e){
    if(!vis(e)||!leaf(e)) return; var t=(e.textContent||'').trim(); if(!/^\d{5,8}$/.test(t)) return;
    var r=e.closest('tr,[role=row]');
    if(!r){ r=e; var up=0; while(r.parentElement && up<8){ r=r.parentElement; up++; if(r.children.length>=4) break; } }
    if(!r||seenRow.has(r)||r.children.length<3) return; seenRow.add(r);
    var a=[]; Array.prototype.forEach.call(r.children,function(c){a.push(txt(c));}); rows.push(a);
    if(!h.length){
     var p=r.parentElement, hdr=null;
     d.querySelectorAll('th,[role=columnheader],div,span').forEach(function(x){
      if(hdr||!vis(x)||!leaf(x)) return; if(!/^subject$/i.test((x.textContent||'').trim())) return;
      var y=x; for(var k=0;k<8&&y.parentElement;k++){ y=y.parentElement; if(y.children.length>=4 && /requester/i.test(y.textContent||'')){hdr=y;break;} } });
     if(hdr) Array.prototype.forEach.call(hdr.children,function(c){h.push(txt(c));});
    }
   });
  });
 }
 var bodyTxt=D.map(function(d){return d.body?d.body.innerText:''}).join('\n');
 var m=bodyTxt.match(/(\d+)\s*-\s*(\d+)\s*of\s*(\d+)/i);
 D.forEach(function(d,i){ diag.push('doc'+i+': table='+d.querySelectorAll('table').length+' td='+d.querySelectorAll('td').length+' iframe='+d.querySelectorAll('iframe').length+' row='+d.querySelectorAll('[role=row]').length); });
 return JSON.stringify({h:h,r:rows,end:m?parseInt(m[2]):0,total:m?parseInt(m[3]):0,diag:diag.join(' | ')});
 }catch(err){ return JSON.stringify({h:[],r:[],end:0,total:0,diag:'JS error: '+err.message}); }
})();"""

    private val nextJs = """
(function(){ try{
$PRE
 var D=docs();
 for(var di=0;di<D.length;di++){ var all=D[di].querySelectorAll('span,div,li,a,button,p');
  for(var i=0;i<all.length;i++){ var e=all[i]; if(!vis(e)) continue;
   var t=(e.innerText||'').replace(/\s+/g,' ').trim();
   if(!/^\d+\s*-\s*\d+\s*of\s*\d+$/i.test(t)) continue;
   var p=e;
   for(var up=0;up<3&&p;up++){ var s=p.nextElementSibling,c=[];
    while(s){ if(vis(s)) c.push(s); s=s.nextElementSibling; }
    if(c.length){ var nx=c[c.length-1]; if(dis(nx)) return 'END'; clk(nx); return 'CLICKED'; }
    p=p.parentElement; }
  } }
 for(var dj=0;dj<D.length;dj++){ var els=D[dj].querySelectorAll('[title],[aria-label],button,a,span,i,li');
  for(var k=0;k<els.length;k++){ var x=els[k]; if(!vis(x)) continue;
   var lab=((x.getAttribute('title')||'')+' '+(x.getAttribute('aria-label')||'')+' '+cls(x)).toLowerCase();
   if(!/\bnext\b|next-?page|next-?btn|pagination-next|page-next/.test(lab)) continue;
   if((x.innerText||'').length>20) continue;
   if(dis(x)) return 'END'; clk(x); return 'CLICKED';
  } }
 return 'NONE';
 }catch(err){ return 'ERR '+err.message; }
})();"""

    private fun detailsJs(ids: List<String>) = """
(async function(ids){
 var ck=(document.cookie.match(/sdpcsrfcookie=([^;]+)/)||[])[1]||'';
 var out={};
 function nm(o){return (o&&(o.name||o.display_value))||'';}
 async function get(id){
  var hs=[{'Accept':'application/vnd.manageengine.sdp.v3+json','X-ZCSRF-TOKEN':'sdpcsrfparam='+ck,'X-Requested-With':'XMLHttpRequest'},
          {'Accept':'application/vnd.manageengine.sdp.v3+json','X-ZCSRF-TOKEN':ck,'X-Requested-With':'XMLHttpRequest'},
          {'Accept':'application/json','X-Requested-With':'XMLHttpRequest'}];
  for(var k=0;k<hs.length;k++){ try{
   var u='/api/v3/requests/'+id+(k==2?'?sdpcsrfparam='+encodeURIComponent(ck):'');
   var r=await fetch(u,{credentials:'include',headers:hs[k]}); if(r.ok){ var j=await r.json(); if(j&&j.request) return j.request; }
  }catch(e){} }
  return null; }
 async function one(id){ try{
  var q=await get(id); if(!q) return;
  var d=(q.description||'').replace(/<[^>]+>/g,' ').replace(/&nbsp;/g,' ').replace(/\s+/g,' ').trim().slice(0,600);
  out[id]={subject:q.subject||'',site:nm(q.site),department:nm(q.department),group:nm(q.group),status:nm(q.status),
   category:nm(q.category),requester:nm(q.requester),created:nm(q.created_time),due:nm(q.due_by_time),description:d};
 }catch(e){} }
 for(var i=0;i<ids.length;i+=5){ await Promise.all(ids.slice(i,i+5).map(one)); }
 AnuarBridge.details(JSON.stringify(out));
})(${JSONArray(ids)});"""

    // ---------------- Proses salin ----------------

    private fun startSync() {
        if (syncing) return
        if (!hasCreds()) { showAccountDialog(); return }
        syncing = true; pageCount = 0; noNewCount = 0; openRetry = 0
        rows.clear(); headers = emptyList()
        openPending()
    }

    private fun openPending() {
        setStatus("Membuka Pending Requests…")
        web.evaluateJavascript(openPendingJs) { r ->
            when {
                r?.contains("CLICKED") == true -> handler.postDelayed({ waitTable(0) }, 2500)
                r?.contains("OPEN") == true -> waitTable(0)
                openRetry == 0 -> {
                    openRetry++
                    afterLoad = { handler.postDelayed({ openPending() }, 3500) }
                    web.loadUrl(HOME_VIEW)
                }
                else -> waitTable(0)
            }
        }
    }

    private fun parseJs(raw: String?): JSONObject? = try {
        if (raw == null || raw == "null") null else JSONObject(JSONTokener(raw).nextValue() as String)
    } catch (e: Exception) { null }

    private fun waitTable(n: Int) {
        web.evaluateJavascript(scrapeJs) { raw ->
            val o = parseJs(raw)
            val nr = o?.optJSONArray("r")?.length() ?: 0
            val total = o?.optInt("total") ?: 0
            when {
                o != null && nr > 0 && (total > 0 || n >= 6) -> { absorb(o); continuePaging(o) }
                n < 15 -> { setStatus("Menunggu senarai… (${n + 1})"); handler.postDelayed({ waitTable(n + 1) }, 1000) }
                else -> fail("Senarai tak dijumpai. [${o?.optString("diag") ?: "tiada respons JS"}]")
            }
        }
    }

    private fun absorb(o: JSONObject) {
        val h = o.optJSONArray("h")
        if (headers.isEmpty() && h != null && h.length() > 0) headers = (0 until h.length()).map { h.getString(it) }
        val r = o.optJSONArray("r")
        var added = 0
        if (r != null) for (i in 0 until r.length()) {
            val a = r.getJSONArray(i); val cells = (0 until a.length()).map { a.getString(it) }
            if (cells.all { it.isBlank() }) continue
            val key = rowKey(cells)
            if (!rows.containsKey(key)) { rows[key] = cells; added++ }
        }
        pageCount++
        if (added == 0) noNewCount++ else noNewCount = 0
    }

    private fun continuePaging(o: JSONObject) {
        val end = o.optInt("end"); val total = o.optInt("total")
        setStatus("Salin ${rows.size}" + (if (total > 0) " / $total" else "") + " rekod…")
        val more = total > 0 && end < total && rows.size < total
        if (more && pageCount < MAX_PAGES && noNewCount < 2) {
            web.evaluateJavascript(nextJs) { n ->
                if (n?.contains("CLICKED") == true) handler.postDelayed({
                    web.evaluateJavascript(scrapeJs) { raw ->
                        val p = parseJs(raw)
                        if (p == null) afterScrape() else { absorb(p); continuePaging(p) }
                    }
                }, 3000)
                else afterScrape()
            }
        } else afterScrape()
    }

    private fun rowKey(c: List<String>): String {
        val idIdx = headers.indexOfFirst { it.trim().equals("ID", true) }
        if (idIdx in c.indices && c[idIdx].isNotBlank()) return c[idIdx].trim()
        c.firstOrNull { Regex("^\\d{4,}$").matches(it.trim()) }?.let { return it.trim() }
        return c.joinToString("|")
    }

    private fun fail(msg: String) { syncing = false; setStatus(msg); toast(msg) }

    private fun afterScrape() {
        // Buang baris bukan tiket (cth: kod skrip halaman) — ID mesti nombor
        val idRx = Regex("^\\d{4,8}$")
        rows.keys.filterNot { idRx.matches(it) }.forEach { rows.remove(it) }
        if (rows.isEmpty()) { fail("Tiada data tiket dijumpai"); return }
        val width = maxOf(headers.size, rows.values.maxOf { it.size })
        val keep = (0 until width).filter { i -> rows.values.any { it.getOrNull(i)?.isNotBlank() == true } }
        val head = keep.map { headers.getOrNull(it)?.ifBlank { "Col${it + 1}" } ?: "Col${it + 1}" }

        val now = System.currentTimeMillis()
        val store = Store.load(this)
        val recs = store.getJSONObject("records")
        val current = JSONArray()
        val seen = HashSet<String>()
        for ((key, r) in rows) {
            if (!seen.add(key)) continue // elak duplicate
            val cols = JSONObject()
            keep.forEachIndexed { i, c -> cols.put(head[i], (r.getOrNull(c) ?: "").take(300)) }
            val rec = recs.optJSONObject(key) ?: JSONObject().put("first", now)
            rec.put("id", key).put("cols", cols).put("last", now)
            recs.put(key, rec)
            current.put(key)
        }
        store.put("current", current).put("lastSync", now).put("headers", JSONArray(head))
        Store.save(this, store)

        // Kelaskan tiket baru, dan cuba sekali lagi "Lain-lain" yang tiada butiran
        val need = seen.filter {
            val r = recs.getJSONObject(it)
            r.optString("negeri").isEmpty() ||
                (r.optString("negeri") == "Lain-lain" && !r.has("detail") && !r.optBoolean("retried"))
        }
        need.forEach { recs.getJSONObject(it).let { r -> if (r.optString("negeri") == "Lain-lain") r.put("retried", true) } }
        if (need.isEmpty()) finalizeSync(store) else fetchDetails(need) { det -> classify(store, need, det) }
    }

    private fun fetchDetails(ids: List<String>, cb: (String) -> Unit) {
        setStatus("Ambil butiran ${ids.size} tiket baru…")
        var done = false
        val finish = { s: String -> runOnUiThread { if (!done) { done = true; onDetails = null; cb(s) } } }
        onDetails = { s -> finish(s) }
        web.evaluateJavascript(detailsJs(ids)) {}
        handler.postDelayed({ finish("{}") }, 90_000)
    }

    private fun classify(store: JSONObject, ids: List<String>, detStr: String) {
        val recs = store.getJSONObject("records")
        val det = try { JSONObject(detStr) } catch (e: Exception) { JSONObject() }
        ids.forEach { id -> det.optJSONObject(id)?.let { recs.getJSONObject(id).put("detail", it) } }
        val key = prefs.getString("apikey", "") ?: ""
        if (key.isBlank()) {
            Store.save(this, store)
            toast("Masukkan Claude API key dalam Akaun untuk asingkan ikut negeri")
            finalizeSync(store); return
        }
        val model = prefs.getString("model", DEFAULT_MODEL)?.ifBlank { DEFAULT_MODEL } ?: DEFAULT_MODEL
        setStatus("Claude mengasingkan ${ids.size} tiket ikut negeri…")
        Thread {
            val err = try {
                val items = ids.map { id ->
                    val r = recs.getJSONObject(id)
                    JSONObject().put("id", id).put("lajur", r.getJSONObject("cols"))
                        .put("butiran", r.optJSONObject("detail") ?: JSONObject())
                }
                val res = ClaudeClient.classify(key, model, items) { d, t -> setStatus("Claude: $d / $t tiket…") }
                res.forEach { (id, o) ->
                    recs.optJSONObject(id)?.apply {
                        put("negeri", Store.normNegeri(o.optString("negeri")))
                        put("sekolah", o.optString("sekolah"))
                        put("daerah", o.optString("daerah"))
                        put("isu", o.optString("isu"))
                    }
                }
                null
            } catch (e: Exception) { e.message ?: "ralat" }
            runOnUiThread {
                Store.save(this, store)
                if (err != null) toast("Claude API: $err")
                finalizeSync(store)
            }
        }.start()
    }

    private fun finalizeSync(store: JSONObject) {
        val recs = store.getJSONObject("records")
        val cur = store.getJSONArray("current")
        val head = store.getJSONArray("headers").let { a -> (0 until a.length()).map { a.getString(it) } }
        val outHead = listOf("ID", "Negeri", "Sekolah", "Daerah", "Isu") + head.filterNot { it.equals("ID", true) }
        val data = (0 until cur.length()).map { i ->
            val r = recs.getJSONObject(cur.getString(i)); val c = r.getJSONObject("cols")
            listOf(r.optString("id"), r.optString("negeri"), r.optString("sekolah"), r.optString("daerah"), r.optString("isu")) +
                head.filterNot { it.equals("ID", true) }.map { c.optString(it) }
        }
        val tsv = (listOf(outHead) + data).joinToString("\n") { it.joinToString("\t") { c -> c.replace("\t", " ") } }
        val csv = (listOf(outHead) + data).joinToString("\r\n") { it.joinToString(",") { c -> "\"" + c.replace("\"", "\"\"") + "\"" } }
        try {
            if (tsv.length < 200_000)
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ISD Pending", tsv))
        } catch (e: Exception) { toast("Clipboard: ${e.message}") }

        val name = "ISD_Pending_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".csv"
        val bytes = ("﻿" + csv).toByteArray(Charsets.UTF_8)
        saveCsv(name, bytes)
        setStatus("Hantar CSV ke Box…")
        Thread {
            val box = uploadToBox(name, bytes)
            runOnUiThread {
                syncing = false
                setStatus("Siap: ${data.size} tiket" + if (box == "OK") " • Box ✔" else " • Box ✘ ($box)")
                openResults(if (box == "OK") "Box ✔ $name" else "Box ✘ $box")
            }
        }.start()
    }

    private fun openResults(note: String?) {
        startActivity(Intent(this, ResultActivity::class.java).putExtra("note", note))
    }

    private fun uploadToBox(name: String, bytes: ByteArray): String {
        val link = prefs.getString("box", DEFAULT_BOX)?.ifBlank { DEFAULT_BOX } ?: DEFAULT_BOX
        val uri = Uri.parse(link)
        val seg = uri.pathSegments
        val token = seg.getOrNull(seg.indexOf("s") + 1) ?: return "link Box tak sah"
        val base = "${uri.scheme}://${uri.host}" + (if (uri.port > 0) ":${uri.port}" else "")
        val pw = prefs.getString("boxpw", "") ?: ""
        val file = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
        val tries = listOf(
            "$base/public.php/webdav/$file" to "$token:$pw",
            "$base/public.php/dav/files/$token/$file" to (if (pw.isNotEmpty()) "anonymous:$pw" else null)
        )
        var last = "ralat"
        for ((url, cred) in tries) {
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                c.requestMethod = "PUT"; c.doOutput = true
                c.connectTimeout = 15000; c.readTimeout = 30000
                c.setRequestProperty("Content-Type", "text/csv")
                c.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                if (cred != null) c.setRequestProperty("Authorization",
                    "Basic " + Base64.encodeToString(cred.toByteArray(), Base64.NO_WRAP))
                c.outputStream.use { it.write(bytes) }
                val code = c.responseCode; c.disconnect()
                if (code in 200..299) return "OK"
                last = "HTTP $code"
            } catch (e: Exception) { last = e.message ?: "ralat" }
        }
        return last
    }

    private fun saveCsv(name: String, bytes: ByteArray): Boolean = try {
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
        contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        true
    } catch (e: Exception) { false }

    private fun setStatus(s: String) = runOnUiThread { status.text = s }
    private fun toast(s: String) = runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
}
