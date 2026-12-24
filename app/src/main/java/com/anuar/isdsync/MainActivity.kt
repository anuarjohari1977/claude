package com.anuar.isdsync

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.InputType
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
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        @Volatile var syncingNow = false
        const val HOME = "https://isd.moe.gov.my/"
        const val HOME_VIEW = IsdJs.HOME_VIEW
        const val MAX_PAGES = 30
        // nama dalaman, label, regex teks pautan di Home
        val LISTS = listOf(
            Triple("pending", "Pending Requests", "^pending requests?\\b"),
            Triple("overdue", "Requests Overdue", "^requests overdue\\b")
        )
    }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())

    private var loginTried = false
    private var syncing = false
        set(v) { field = v; syncingNow = v }
    private var listIdx = 0
    private var pageCount = 0
    private var noNewCount = 0
    private var openTries = 0
    private var afterLoad: (() -> Unit)? = null
    @Volatile private var onDetails: ((String) -> Unit)? = null
    @Volatile private var onList: ((String) -> Unit)? = null
    private var apiTried = false
    private var headers: List<String> = emptyList()
    private val rows = LinkedHashMap<String, List<String>>()
    private val needAll = LinkedHashSet<String>()
    private val summary = mutableListOf<String>()
    private val idRx = Regex("^\\d{4,8}$")

    private val prefs by lazy { Prefs.get(this) }

    inner class Bridge {
        @JavascriptInterface
        fun details(json: String) { onDetails?.invoke(json) }
        @JavascriptInterface
        fun list(json: String) { onList?.invoke(json) }
        @JavascriptInterface
        fun att(k: String, d: String, m: String) { AttPass.current?.onAtt(k, d, m) }
        @JavascriptInterface
        fun attDone() { AttPass.current?.onDone() }
        @JavascriptInterface
        fun prog(d: Int, t: Int) { setStatus("Ambil butiran penuh ISD: $d / $t tiket…") }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        val sess = Auth.session(this)
        if (sess == null) { startActivity(Intent(this, LoginActivity::class.java)); finish(); return }
        if (!Auth.isRootOrA(sess)) { startActivity(Intent(this, ResultActivity::class.java)); finish(); return }
        setContentView(R.layout.activity_main)
        supportActionBar?.subtitle = "v" + BuildConfig.VERSION_NAME + " • " + sess.optString("name") + " (" + (Auth.ROLES[Auth.role(sess)] ?: "") + ")"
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
            // ISD cuba buka app "mesdp://" — sekat, kekal dalam paparan web
            override fun shouldOverrideUrlLoading(v: WebView?, r: android.webkit.WebResourceRequest?): Boolean {
                val sc = r?.url?.scheme ?: return false
                return sc != "http" && sc != "https"
            }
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
        handleIntent(intent)
        CrashLog.showIfAny(this)
        Updater.announceIfUpdated(this)
        if (android.os.Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5)
    }

    private fun applyTheme() {
        val light = Theme.get(this) == "light"
        findViewById<android.view.ViewGroup>(android.R.id.content)?.getChildAt(0)
            ?.setBackgroundColor(if (Theme.get(this) == "dark") 0xFF1E2430.toInt() else Theme.bg(this))
        if (::status.isInitialized) status.setTextColor(when (Theme.get(this)) { "light" -> 0xFF2F6F8F.toInt(); "glass" -> 0xFFFF8A7A.toInt(); else -> 0xFF9FD3FF.toInt() })
    }

    override fun onResume() {
        super.onResume()
        applyTheme()
        Updater.check(this, manual = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra("sync", false) == true) {
            i.removeExtra("sync")
            handler.postDelayed({ startSync() }, 1500)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, "Semak kemas kini")
        menu.add(0, 4, 0, "Auto-update").setCheckable(true).setChecked(Updater.autoOn(this))
        menu.add(0, 3, 1, "Simpan semula dataset CSV")
        menu.add(0, 2, 2, "Padam data simpanan")
        menu.add(0, 10, 3, "Tema: kaca merah / gelap / krim")
        menu.add(0, 9, 3, "Log keluar")
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            9 -> { Auth.logout(this); startActivity(Intent(this, LoginActivity::class.java)); finish() }
            10 -> { Theme.set(this, Theme.next(Theme.get(this))); applyTheme()
                    toast("Tema " + when (Theme.get(this)) { "light" -> "cerah (krim)"; "glass" -> "kaca merah"; else -> "gelap" }) }
            1 -> Updater.check(this, manual = true)
            4 -> { val on = !Updater.autoOn(this); Updater.setAuto(this, on); item.isChecked = on
                   toast("Auto-update " + if (on) "HIDUP" else "MATI") }
            3 -> Thread {
                val r = Dataset.saveAllFromCloud(this)
                toast("Dataset disimpan di Download/ANUAR ISD • Box: " + if (r == "OK") "✔" else "✘ $r")
            }.start()
            2 -> AlertDialog.Builder(this).setMessage("Padam semua rekod tiket dan update yang disimpan dalam app?")
                .setPositiveButton("Padam") { _, _ -> Store.clear(this); toast("Data dipadam") }
                .setNegativeButton("Batal", null).show()
        }
        return true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    // ---------------- Tetapan ----------------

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
        val bx = EditText(this).apply { hint = "Link folder Box"; setText(prefs.getString("box", Prefs.DEFAULT_BOX)) }
        val bp = pwField("Password link Box (jika ada)", prefs.getString("boxpw", ""))
        val ak = pwField("Claude API key (sk-ant-…)", prefs.getString("apikey", ""))
        val md = EditText(this).apply { hint = "Model"; setText(prefs.getString("model", Prefs.DEFAULT_MODEL)) }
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
                    .putString("box", bx.text.toString().trim().ifEmpty { Prefs.DEFAULT_BOX })
                    .putString("boxpw", bp.text.toString())
                    .putString("apikey", ak.text.toString().trim())
                    .putString("model", md.text.toString().trim().ifEmpty { Prefs.DEFAULT_MODEL }).apply()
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
        val js = IsdJs.login(u, p, d)
        web.evaluateJavascript(js) { r ->
            if (r?.contains("OK") == true) { loginTried = true; setStatus("Login automatik…") }
            else if (r?.contains("NOFORM") == true) loginTried = true
        }
    }

    // ---------------- Skrip halaman ----------------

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
 // Bendera "belum acknowledge": baris ungu / tebal / kelas atau tajuk ikon "unread"
 var fl=[];
 function purp(el){try{var m=(getComputedStyle(el).backgroundColor||'').match(/[\d.]+/g)||[]; if(m.length<3||(m.length>3&&+m[3]==0)) return false;
  var R=+m[0],G=+m[1],B=+m[2]; return B>G+12&&R>G+4&&B>150}catch(e){return false}}
 function rflag(r){ var c1=r.cells&&r.cells[1]?r.cells[1]:r;
  var cls=(typeof r.className=='string'?r.className:'')+' '+Array.prototype.map.call(r.querySelectorAll('[class]'),function(x){return typeof x.className=='string'?x.className:''}).join(' ');
  var tit=Array.prototype.map.call(r.querySelectorAll('[title],[alt],[aria-label]'),function(x){return (x.getAttribute('title')||'')+' '+(x.getAttribute('alt')||'')+' '+(x.getAttribute('aria-label')||'')}).join(' ');
  var fw=0; try{fw=parseInt(getComputedStyle(r.cells&&r.cells[3]?r.cells[3]:r).fontWeight)||0}catch(e){}
  return (purp(r)||purp(c1)||/\bunread\b|un-read|notread|not-read|unviewed|newrequest|new-req/i.test(cls)||/unread|belum dibaca|not viewed|new request/i.test(tit)||fw>=600)?'U':'' }
 // Cara 1: <table> — hanya sel terus (r.cells), abaikan baris yang ada jadual bersarang
 var best=null,bestN=0,bestDoc=null;
 D.forEach(function(d){ d.querySelectorAll('table').forEach(function(t){ if(!vis(t)) return;
  var n=0; for(var i=0;i<t.rows.length;i++){ var r=t.rows[i]; if(r.cells.length>=3 && r.querySelector('td') && !r.querySelector('table')) n++; }
  if(n>bestN){best=t;bestN=n;bestDoc=d;} }); });
 if(best){
  for(var i=0;i<best.rows.length;i++){ var r=best.rows[i]; if(r.cells.length<3||r.querySelector('table')) continue;
   var isH=r.cells[0].tagName=='TH'||(r.parentElement&&r.parentElement.tagName=='THEAD');
   var a=[]; for(var j=0;j<r.cells.length;j++) a.push(txt(r.cells[j]));
   if(isH){ if(!h.length) h=a; } else { rows.push(a); fl.push(rflag(r)); } }
  if(!h.length){ var cols=rows.length?rows[0].length:0;
   bestDoc.querySelectorAll('table').forEach(function(t){ if(h.length||!vis(t)||t.querySelector('table')) return;
    for(var i=0;i<t.rows.length;i++){ var r=t.rows[i];
     if(r.cells.length && (r.cells[0].tagName=='TH'||(r.parentElement&&r.parentElement.tagName=='THEAD')) && Math.abs(r.cells.length-cols)<=1){
      for(var j=0;j<r.cells.length;j++) h.push(txt(r.cells[j])); break; } } }); }
 }
 // Cara 2: grid div — cari sel ID dan naik ke baris
 if(!rows.length){
  D.forEach(function(d){
   var seenRow=new Set();
   d.querySelectorAll('a,span,div,td,p').forEach(function(e){
    if(!vis(e)||!leaf(e)) return; var t=(e.textContent||'').trim(); if(!/^\d{5,8}$/.test(t)) return;
    var r=e.closest('tr,[role=row]');
    if(!r){ r=e; var up=0; while(r.parentElement && up<8){ r=r.parentElement; up++; if(r.children.length>=4) break; } }
    if(!r||seenRow.has(r)||r.children.length<3) return; seenRow.add(r);
    var a=[]; Array.prototype.forEach.call(r.children,function(c){a.push(txt(c));}); rows.push(a); fl.push(rflag(r));
   });
  });
 }
 var bodyTxt=D.map(function(d){return d.body?d.body.innerText:''}).join('\n');
 var m=bodyTxt.match(/(\d+)\s*-\s*(\d+)\s*of\s*(\d+)/i);
 D.forEach(function(d,i){ diag.push('doc'+i+': table='+d.querySelectorAll('table').length+' td='+d.querySelectorAll('td').length+' iframe='+d.querySelectorAll('iframe').length); });
 return JSON.stringify({h:h,r:rows,f:fl,end:m?parseInt(m[2]):0,total:m?parseInt(m[3]):0,diag:diag.join(' | ')});
 }catch(err){ return JSON.stringify({h:[],r:[],end:0,total:0,diag:'JS error: '+err.message}); }
})();"""

    private fun openListJs(rx: String) = """
(function(){
 function vis(e){return !!(e.offsetWidth||e.offsetHeight||e.getClientRects().length);}
 var re=new RegExp(${q(rx)},'i'), best=null,bestN=1e9;
 document.querySelectorAll('a,span,div,li,td,p,label').forEach(function(e){
  if(!vis(e)) return; var t=(e.innerText||'').replace(/\s+/g,' ').trim();
  if(re.test(t) && t.length<40){ var n=e.querySelectorAll('*').length; if(n<bestN){best=e;bestN=n;} } });
 if(!best) return 'NOTFOUND';
 var cnt=-1, p=best; for(var u=0;u<5&&p;u++,p=p.parentElement){ var tt=(p.innerText||'').replace(/\s+/g,' ').trim();
  var mm=tt.match(new RegExp(${q(rx)}+'\\s*(\\d+)','i')); if(mm){cnt=parseInt(mm[mm.length-1]);break;} }
 best.scrollIntoView({block:'center'});
 best.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));
 return 'CLICKED|'+cnt;
})();"""

    private val nextJs = """
(function(){ try{
$PRE
 var D=docs();
 for(var di=0;di<D.length;di++){ var all=D[di].querySelectorAll('span,div,li,a,button,p,label');
  for(var i=0;i<all.length;i++){ var e=all[i]; if(!vis(e)) continue;
   var t=(e.innerText||'').replace(/\s+/g,' ').trim();
   if(!/^\d+\s*-\s*\d+\s*of\s*\d+$/i.test(t)) continue;
   // langkau bekas luar: guna elemen paling dalam yang mengandungi teks julat
   var deeper=false; for(var q=0;q<e.children.length;q++){ if(/\d+\s*-\s*\d+\s*of\s*\d+/i.test(e.children[q].innerText||'')){deeper=true;break;} }
   if(deeper) continue;
   var R=e.getBoundingClientRect(), cy=(R.top+R.bottom)/2;
   // calon: elemen kecil di kanan teks julat, pada baris yang sama
   var c=[]; D[di].querySelectorAll('button,a,span,i,li,div,svg').forEach(function(x){
    if(!vis(x)||x.contains(e)||e.contains(x)) return; var r=x.getBoundingClientRect();
    if(r.width<8||r.width>80||r.height<8||r.height>70) return;
    if(r.left<R.right-4||r.left>R.right+200) return;
    if(/setting|column|config/i.test(((x.getAttribute&&x.getAttribute('title'))||'')+' '+cls(x))) return;
    if(Math.abs((r.top+r.bottom)/2-cy)>14) return;
    c.push({x:x,l:Math.round(r.left)}); });
   if(!c.length) continue;
   // kumpulkan ikut kedudukan kiri; kumpulan pertama = ‹ , kedua = ›
   c.sort(function(a,b){return a.l-b.l});
   var groups=[]; c.forEach(function(o){ var g=groups[groups.length-1];
    if(g&&o.l-g.l<12){ g.items.push(o.x);} else groups.push({l:o.l,items:[o.x]}); });
   var g=groups.length>=2?groups[1]:groups[0];
   // pilih elemen paling luar yang boleh diklik dalam kumpulan
   var nx=g.items.filter(function(x){return /^(BUTTON|A|LI)$/.test(x.tagName)})[0]||g.items[0];
   if(dis(nx)) return 'END';
   nx.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true}));
   return 'CLICKED';
  } }
 return 'NONE';
 }catch(err){ return 'ERR '+err.message; }
})();"""




    // ---------------- Proses salin (Pending + Overdue) ----------------

    private fun startSync() {
        if (syncing) return
        if (BgSync.running) { toast("Salinan latar belakang sedang berjalan — cuba sebentar lagi"); return }
        if (!hasCreds()) { showAccountDialog(); return }
        syncing = true; listIdx = 0
        needAll.clear(); summary.clear(); unreadFlags.clear(); times.clear()
        syncNextList()
    }

    private fun label() = LISTS[listIdx].second

    private fun syncNextList() {
        if (listIdx >= LISTS.size) { afterAll(); return }
        rows.clear(); headers = emptyList(); pageCount = 0; noNewCount = 0; openTries = 0; apiTried = false; apiFallback = false; viaApi = false; homeCount = -1
        setStatus("Membuka ${label()}…")
        afterLoad = { handler.postDelayed({ clickList() }, 3000) }
        web.loadUrl(HOME_VIEW)
    }

    private fun clickList() {
        web.evaluateJavascript(openListJs(LISTS[listIdx].third)) { r ->
            when {
                r?.contains("CLICKED") == true -> {
                    val cnt = Regex("CLICKED\\|(-?\\d+)").find(r)?.groupValues?.get(1)?.toIntOrNull() ?: -1
                    homeCount = cnt
                    if (cnt > 0) {
                        // Cara utama: API ISD dengan bilangan tepat seperti di Home (cth. Pending Requests 65)
                        apiTried = true
                        tryApi(cnt) { ok -> if (ok && rows.size == cnt) { viaApi = true; finishList() } else { rows.clear(); handler.postDelayed({ waitTable(0) }, 500) } }
                    } else handler.postDelayed({ waitTable(0) }, 2500)
                }
                openTries < 6 -> { openTries++; handler.postDelayed({ clickList() }, 1500) }
                else -> skipList("${label()} tak dijumpai di Home")
            }
        }
    }

    private var apiFallback = false
    private fun skipList(msg: String) {
        if (!apiFallback) {
            // Sandaran: senarai Home tak dapat dibaca → ambil terus melalui API ISD
            apiFallback = true
            setStatus("${label()}: cuba melalui API ISD…")
            tryApi(homeCount, true) { ok ->
                if (ok && rows.isNotEmpty()) { viaApi = true; finishList() }
                else { toast(msg); summary += "${label()}: gagal (${msg.substringAfter(": ").take(60)})"; listIdx++; syncNextList() }
            }
            return
        }
        toast(msg); summary += "${label()}: gagal (${msg.substringAfter(": ").take(60)})"
        listIdx++; syncNextList()
    }
    private var viaApi = false
    private var homeCount = -1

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
                n < 15 -> { setStatus("${label()}: menunggu senarai… (${n + 1})"); handler.postDelayed({ waitTable(n + 1) }, 1000) }
                else -> skipList("${label()}: senarai tak dijumpai [${o?.optString("diag") ?: "-"}]")
            }
        }
    }

    /** ID tiket → "U" jika baris dipaparkan sebagai belum dibaca / belum acknowledge dalam ISD. */
    private val unreadFlags = HashMap<String, Boolean>()
    private val times = HashMap<String, JSONArray>()

    private fun absorb(o: JSONObject) {
        val h = o.optJSONArray("h")
        if (headers.isEmpty() && h != null && h.length() > 0) headers = (0 until h.length()).map { h.getString(it) }
        val r = o.optJSONArray("r")
        val f = o.optJSONArray("f")
        var added = 0
        if (r != null) for (i in 0 until r.length()) {
            val a = r.getJSONArray(i); val cells = (0 until a.length()).map { a.getString(it) }
            val key = rowKey(cells) ?: continue
            val u = f?.optString(i) == "U"
            unreadFlags[key] = (unreadFlags[key] ?: false) || u
            if (!rows.containsKey(key)) { rows[key] = cells; added++ }
        }
        pageCount++
        if (added == 0) noNewCount++ else noNewCount = 0
    }

    private fun continuePaging(o: JSONObject) {
        val end = o.optInt("end"); val total = o.optInt("total")
        setStatus("${label()}: ${rows.size}" + (if (total > 0) " / $total" else "") + " tiket…")
        val more = total > 0 && end < total && rows.size < total
        if (more && !apiTried) {
            // Cara utama: ambil semua tiket terus melalui API ISD (sesi log masuk yang sama)
            apiTried = true
            tryApi(total) { ok -> if (ok) finishList() else continuePaging(o) }
            return
        }
        if (more && pageCount < MAX_PAGES && noNewCount < 2) {
            web.evaluateJavascript(nextJs) { n ->
                if (n?.contains("CLICKED") == true) handler.postDelayed({
                    web.evaluateJavascript(scrapeJs) { raw ->
                        val p = parseJs(raw)
                        if (p == null) finishList() else { absorb(p); continuePaging(p) }
                    }
                }, 3000)
                else finishList()
            }
        } else finishList()
    }



    private fun tryApi(total: Int, approx: Boolean = false, cb: (Boolean) -> Unit) {
        val name = LISTS[listIdx].first
        val cands = IsdJs.cands(name)
        setStatus("${label()}: ambil " + (if (total >= 0) "$total " else "") + "tiket melalui API ISD…")
        var done = false
        val finish = { ok: Boolean -> runOnUiThread { if (!done) { done = true; onList = null; cb(ok) } } }
        onList = { json ->
            val o = try { JSONObject(json) } catch (_: Exception) { null }
            if (o != null && o.optBoolean("ok")) {
                val h = o.getJSONArray("h"); val r = o.getJSONArray("r")
                runOnUiThread {
                    headers = (0 until h.length()).map { h.getString(it) }
                    rows.clear()
                    val fl = o.optJSONArray("fl"); val tm = o.optJSONArray("tm")
                    for (i in 0 until r.length()) {
                        val a = r.getJSONArray(i); val cells = (0 until a.length()).map { a.getString(it) }
                        if (!idRx.matches(cells[0])) continue
                        rows[cells[0]] = cells
                        fl?.optString(i)?.let { v -> if (v == "U" || v == "") unreadFlags[cells[0]] = v == "U" }
                        tm?.optJSONArray(i)?.let { t -> times[cells[0]] = t }
                    }
                    // ingat nama penapis ISD yang tepat untuk salinan latar belakang
                    if (!o.optBoolean("approx")) o.optString("f").takeIf { it.isNotBlank() }?.let { prefs.edit().putString("flt_$name", it).apply() }
                    setStatus("${label()}: ${rows.size}" + (if (total >= 0) " / $total" else "") + " tiket (API)")
                }
                finish(rows.size > 0 || r.length() > 0)
            } else finish(false)
        }
        web.evaluateJavascript(IsdJs.apiList(cands, total, approx)) {}
        handler.postDelayed({ finish(false) }, 60_000)
    }

    /** ID tiket mesti nombor — baris lain (skrip, penapis tarikh) dibuang. */
    private fun rowKey(c: List<String>): String? {
        val idIdx = headers.indexOfFirst { it.trim().equals("ID", true) }
        if (idIdx in c.indices && idRx.matches(c[idIdx].trim())) return c[idIdx].trim()
        return c.firstOrNull { idRx.matches(it.trim()) }?.trim()
    }

    private fun finishList() {
        val name = LISTS[listIdx].first
        val now = System.currentTimeMillis()
        val store = Store.load(this)
        val recs = store.getJSONObject("records")
        val ids = JSONArray()
        if (rows.isNotEmpty()) {
            val width = maxOf(headers.size, rows.values.maxOf { it.size })
            val keep = (0 until width).filter { i -> rows.values.any { it.getOrNull(i)?.isNotBlank() == true } }
            val head = keep.map { headers.getOrNull(it)?.ifBlank { "Col${it + 1}" } ?: "Col${it + 1}" }
            for ((key, r) in rows) {
                val cols = JSONObject()
                keep.forEachIndexed { i, c -> cols.put(head[i], (r.getOrNull(c) ?: "").take(300)) }
                val rec = recs.optJSONObject(key) ?: JSONObject().put("first", now)
                val wasUnread = rec.optBoolean("unread")
                rec.put("id", key).put("cols", cols).put("last", now)
                times[key]?.let { t -> if (t.optLong(0) > 0) rec.put("cMs", t.optLong(0)); if (t.optLong(1) > 0) rec.put("rMs", t.optLong(1)); if (t.optLong(2) > 0) rec.put("dMs", t.optLong(2)) }
                unreadFlags[key]?.let { u ->
                    rec.put("unread", u)
                    if (wasUnread && !u) rec.put("ackAt", now)   // baru di-acknowledge
                }
                recs.put(key, rec)
                ids.put(key)
                val neg = rec.optString("negeri")
                if (neg.isEmpty() || (neg == "Lain-lain" && !rec.has("detail") && !rec.optBoolean("retried"))) needAll += key
            }
            store.put("cur_$name", ids)
        }
        Store.save(this, store)
        summary += "${label()}: ${ids.length()}" + if (viaApi) " (API)" else ""
        listIdx++
        syncNextList()
    }

    private fun afterAll() {
        setStatus("Semak data di Box…")
        Thread {
            try {
                val cloud = Cloud.getJson(this, Cloud.TICKETS).first?.optJSONObject("records")
                val st = Store.load(this); val rr = st.getJSONObject("records")
                if (cloud != null) rr.keys().forEach { k ->
                    val r = rr.getJSONObject(k); val cr = cloud.optJSONObject(k) ?: return@forEach
                    if (r.optString("negeri").isEmpty() && cr.optString("negeri").isNotEmpty())
                        listOf("negeri", "sekolah", "daerah", "isu", "detail", "retried").forEach { f -> if (cr.has(f)) r.put(f, cr.get(f)) }
                }
                // pindahkan update lama (v1.13) ke Box sekali sahaja
                val old = JSONObject()
                rr.keys().forEach { k -> rr.getJSONObject(k).optJSONArray("updates")?.let { if (it.length() > 0) old.put(k, it) } }
                if (old.length() > 0) {
                    val me = Auth.session(this)
                    Cloud.mutate(this, Cloud.UPDATES) { d ->
                        old.keys().forEach { k ->
                            val a = d.optJSONArray(k) ?: JSONArray().also { d.put(k, it) }
                            val src = old.getJSONArray(k)
                            for (i in 0 until src.length()) {
                                val u = src.getJSONObject(i)
                                val imgs = u.optJSONArray("images") ?: JSONArray()
                                val nm = JSONArray(); for (j in 0 until imgs.length()) nm.put("UPD_${k}_" + imgs.getString(j))
                                a.put(JSONObject().put("u", me?.optString("phone")).put("n", me?.optString("name"))
                                    .put("date", u.optString("date")).put("note", u.optString("note")).put("status", "OPEN")
                                    .put("images", nm).put("saved", u.optLong("saved")))
                            }
                        }
                    }
                    rr.keys().forEach { k -> rr.getJSONObject(k).remove("updates") }
                }
                Store.save(this, st)
            } catch (_: Exception) {}
            runOnUiThread { afterAll2() }
        }.start()
    }

    private fun afterAll2() {
        val store = Store.load(this)
        val recs = store.getJSONObject("records")
        val union = LinkedHashSet<String>()
        LISTS.forEach { (n, _, _) -> store.optJSONArray("cur_$n")?.let { a -> for (i in 0 until a.length()) union += a.getString(i) } }
        store.put("current", JSONArray(union.toList())).put("lastSync", System.currentTimeMillis())
        needAll.forEach { id -> recs.optJSONObject(id)?.let { if (it.optString("negeri") == "Lain-lain") it.put("retried", true) } }
        Store.save(this, store)
        if (union.isEmpty()) { syncing = false; setStatus("Tiada tiket dijumpai"); return }
        val need = needAll.filter { it in union }
        // Ambil butiran penuh ISD (Properties, Pemohon, Notes/Conversations) untuk SEMUA tiket semasa
        fetchDetails(union.toList()) { det ->
            val all = union.toList()
            mergeDetails(store, det, all)
            val recs2 = store.getJSONObject("records")
            val cache = store.optJSONObject("reqCache") ?: JSONObject().also { store.put("reqCache", it) }
            val items = all.mapNotNull { id -> recs2.optJSONObject(id)?.optJSONObject("detail")?.let { id to it } }
            ReqDom(web, handler).run(items, cache, { setStatus(it) }) {
                AttPass(this, web, handler).run(recs2, all, { setStatus(it) }, 60) {
                    Store.save(this, store)
                    classify(store, need, all)
                }
            }
        }
    }

    private fun fetchDetails(ids: List<String>, cb: (String) -> Unit) {
        setStatus("Ambil butiran ${ids.size} tiket baru…")
        var done = false
        val finish = { s: String -> runOnUiThread { if (!done) { done = true; onDetails = null; cb(s) } } }
        onDetails = { s -> finish(s) }
        web.evaluateJavascript(IsdJs.details(ids)) {}
        handler.postDelayed({ finish("{}") }, 300_000)
    }

    private fun mergeDetails(store: JSONObject, detStr: String, all: List<String>) {
        val recs = store.getJSONObject("records")
        val det = try { JSONObject(detStr) } catch (e: Exception) { JSONObject() }
        val nowD = System.currentTimeMillis()
        all.forEach { id -> det.optJSONObject(id)?.let { nd ->
            val r = recs.optJSONObject(id) ?: return@let
            // kekalkan maklumat pemohon yang lengkap (dari panel ISD) jika API tidak beri medan penuh
            r.optJSONObject("detail")?.let { od -> if (od.optBoolean("reqDom") && !ReqDom.complete(nd)) nd.put("req", od.optJSONArray("req")).put("reqDom", true) }
            r.put("detail", nd).put("detAt", nowD) } }
    }

    private fun classify(store: JSONObject, need0: List<String>, all: List<String>) {
        val recs = store.getJSONObject("records")
        all.forEach { id -> recs.optJSONObject(id)?.let { r -> if (r.has("detail")) Derive.fromDetail(r) } }
        // Negeri / daerah / sekolah terus dari medan ISD (MAKLUMAT MASALAH ICT & maklumat pemohon) — tak perlu Claude
        val ids = need0.filter { id -> val r = recs.optJSONObject(id) ?: return@filter false; !Derive.fromDetail(r) }
        if (ids.isEmpty()) { Store.save(this, store); finalizeSync(store); return }
        val key = prefs.getString("apikey", "") ?: ""
        if (key.isBlank()) {
            Store.save(this, store)
            toast("Masukkan Claude API key dalam Akaun untuk asingkan ikut negeri")
            finalizeSync(store); return
        }
        val model = prefs.getString("model", Prefs.DEFAULT_MODEL)?.ifBlank { Prefs.DEFAULT_MODEL } ?: Prefs.DEFAULT_MODEL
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
        UserLog.add(this, "SALIN SEMUA", summary.joinToString(" • ").take(200))
        val recs = store.getJSONObject("records")
        val cur = store.getJSONArray("current")
        val pend = store.optJSONArray("cur_pending")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
        val over = store.optJSONArray("cur_overdue")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
        val outHead = listOf("ID", "Senarai", "Negeri", "Sekolah", "Daerah", "Isu", "Subjek", "Pemohon", "Due By", "Status ISD")
        val data = (0 until cur.length()).map { i ->
            val id = cur.getString(i); val r = recs.getJSONObject(id); val c = r.optJSONObject("cols")
            listOf(id, listOfNotNull(if (id in pend) "Pending" else null, if (id in over) "Overdue" else null).joinToString(" + "),
                r.optString("negeri"), r.optString("sekolah"), r.optString("daerah"), r.optString("isu"),
                Dataset.col(c, "SUBJECT"), Dataset.col(c, "REQUESTER"), Dataset.col(c, "DUE"), Dataset.col(c, "STATUS"))
        }
        val tsv = (listOf(outHead) + data).joinToString("\n") { it.joinToString("\t") { c -> c.replace("\t", " ") } }
        try {
            if (tsv.length < 200_000)
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ISD", tsv))
        } catch (e: Exception) { toast("Clipboard: ${e.message}") }

        val name = "ISD_Snapshot_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".csv"
        val bytes = Dataset.csv(listOf(outHead) + data)
        setStatus("Simpan dataset & hantar ke Box…")
        Thread {
            Dataset.writePublic(this, name, bytes)
            var box = "OK"   // snapshot hanya disimpan dalam telefon; Box guna satu fail ISD_Data.csv
            val doc = Dataset.ticketsDoc(store).put("by", Auth.session(this)?.optString("name"))
            val pc = try { Cloud.putJson(this, Cloud.TICKETS, doc) } catch (e: Exception) { -1 }
            if (box == "OK" && pc !in 200..299) box = "data tiket gagal dihantar ($pc)"
            val ds = Dataset.saveAll(this, doc, Cloud.getJson(this, Cloud.UPDATES).first ?: JSONObject())
            if (box == "OK") box = ds
            runOnUiThread {
                syncing = false
                val s = summary.joinToString(" • ")
                setStatus("Siap: $s" + if (box == "OK") " • Box ✔" else " • Box ✘ ($box)")
                openResults("$s • " + if (box == "OK") "Box ✔" else "Box ✘ $box")
            }
        }.start()
    }

    private fun openResults(note: String?) {
        startActivity(Intent(this, ResultActivity::class.java).putExtra("note", note))
    }

    private fun setStatus(s: String) = runOnUiThread { status.text = s }
    private fun toast(s: String) = runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
}
