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
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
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
        const val MAX_PAGES = 30
        const val DEFAULT_BOX = "https://box.fhsbatwork.com.my/s/ePDe5kdfxjdkeai"
    }

    private lateinit var web: WebView
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())

    private var loginTried = false
    private var copying = false
    private var pageCount = 0
    private var noNewCount = 0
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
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
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                setStatus("Memuatkan…")
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                setStatus("Sedia")
                if (!loginTried && hasCreds()) handler.postDelayed({ tryLogin() }, 1200)
            }
        }
        // Butang "Export" dalam ISD pun boleh muat turun fail terus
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
        findViewById<Button>(R.id.btnCopy).setOnClickListener { startCopy() }
        findViewById<Button>(R.id.btnAccount).setOnClickListener { showAccountDialog() }

        if (!hasCreds()) showAccountDialog()
        web.loadUrl(HOME)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    // ---------------- Akaun (disimpan encrypted dalam telefon) ----------------

    private fun hasCreds() = !prefs.getString("u", "").isNullOrEmpty() && !prefs.getString("p", "").isNullOrEmpty()

    private fun showAccountDialog() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, 0) }
        val u = EditText(this).apply { hint = "Username"; setText(prefs.getString("u", "")) }
        val p = EditText(this).apply {
            hint = "Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("p", ""))
        }
        val d = EditText(this).apply { hint = "Domain (cth: KPM)"; setText(prefs.getString("d", "KPM")) }
        val bx = EditText(this).apply { hint = "Link folder Box"; setText(prefs.getString("box", DEFAULT_BOX)) }
        val bp = EditText(this).apply {
            hint = "Password link Box (jika ada)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("boxpw", ""))
        }
        box.addView(u); box.addView(p); box.addView(d); box.addView(bx); box.addView(bp)
        AlertDialog.Builder(this)
            .setTitle("Akaun ISD")
            .setView(box)
            .setPositiveButton("Simpan & Login") { _, _ ->
                prefs.edit().putString("u", u.text.toString().trim())
                    .putString("p", p.text.toString())
                    .putString("d", d.text.toString().trim().ifEmpty { "KPM" })
                    .putString("box", bx.text.toString().trim().ifEmpty { DEFAULT_BOX })
                    .putString("boxpw", bp.text.toString()).apply()
                loginTried = false
                web.loadUrl(HOME)
            }
            .setNeutralButton("Padam") { _, _ -> prefs.edit().clear().apply(); toast("Akaun dipadam") }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ---------------- Auto login (A) ----------------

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
            else if (r?.contains("NOFORM") == true) loginTried = true // sudah login
        }
    }

    // ---------------- Salin semua data jadual (B) ----------------

    private val scrapeJs = """
(function(){
 function vis(e){return !!(e.offsetWidth||e.offsetHeight||e.getClientRects().length);}
 function txt(e){var c=(e.textContent||'').replace(/\s+/g,' ').trim();var t=(e.getAttribute&&e.getAttribute('title'))||'';
  if(t && (c=='' || /(\.\.\.|…)$/.test(c) || t.length>c.length)) return t.replace(/\s+/g,' ').trim(); return c;}
 var best=null,bestN=0;
 document.querySelectorAll('table').forEach(function(t){ if(!vis(t)) return;
  var n=0; t.querySelectorAll('tr').forEach(function(r){ if(r.querySelector('td')) n++; });
  if(n>bestN){best=t;bestN=n;} });
 var h=[],rows=[];
 if(best){
  best.querySelectorAll('tr').forEach(function(r){ var tds=r.querySelectorAll('td'); if(!tds.length) return;
   var a=[]; tds.forEach(function(td){a.push(txt(td));}); rows.push(a); });
  var cols=rows.length?rows[0].length:0, th=best.querySelectorAll('th');
  if(!th.length || Math.abs(th.length-cols)>1){
   var cand=null; document.querySelectorAll('table').forEach(function(t){ var x=t.querySelectorAll('th');
    if(vis(t) && x.length && Math.abs(x.length-cols)<=1 && (!cand||x.length>cand.length)) cand=x; });
   if(cand) th=cand;
  }
  th.forEach(function(x){h.push(txt(x));});
 } else {
  document.querySelectorAll('[role=row]').forEach(function(r){ var c=r.querySelectorAll('[role=gridcell],[role=cell]');
   if(c.length){var a=[];c.forEach(function(x){a.push(txt(x));});rows.push(a);}
   else {var hh=r.querySelectorAll('[role=columnheader]'); if(hh.length&&!h.length) hh.forEach(function(x){h.push(txt(x));});} });
 }
 var m=(document.body.innerText||'').match(/(\d+)\s*-\s*(\d+)\s*of\s*(\d+)/i);
 return JSON.stringify({h:h,r:rows,end:m?parseInt(m[2]):0,total:m?parseInt(m[3]):0});
})();"""

    private val nextJs = """
(function(){
 function vis(e){return !!(e.offsetWidth||e.offsetHeight||e.getClientRects().length);}
 var els=document.querySelectorAll('[title],[aria-label],button,a,span,i,li,div');
 for(var i=0;i<els.length;i++){ var e=els[i]; if(!vis(e)) continue;
  var lab=((e.getAttribute('title')||'')+' '+(e.getAttribute('aria-label')||'')+' '+(typeof e.className=='string'?e.className:'')).toLowerCase();
  if(!/\bnext\b|next-page|nextpage|pagination-next|page-next/.test(lab)) continue;
  if((e.innerText||'').length>20) continue;
  if(e.disabled||e.getAttribute('aria-disabled')=='true'||/disabled/.test(lab)) return 'END';
  e.click(); return 'CLICKED';
 }
 return 'NONE';
})();"""

    private fun startCopy() {
        if (copying) return
        copying = true; pageCount = 0; noNewCount = 0
        rows.clear(); headers = emptyList()
        setStatus("Menyalin page 1…")
        scrapeStep()
    }

    private fun parseJs(raw: String?): JSONObject? = try {
        if (raw == null || raw == "null") null
        else JSONObject(JSONTokener(raw).nextValue() as String)
    } catch (e: Exception) { null }

    private fun scrapeStep() {
        web.evaluateJavascript(scrapeJs) { raw ->
            val o = parseJs(raw)
            if (o == null) { finishCopy("Tiada jadual dijumpai. Buka senarai Overdue dulu."); return@evaluateJavascript }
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
            val end = o.optInt("end"); val total = o.optInt("total")
            setStatus("Dapat ${rows.size}" + (if (total > 0) " / $total" else "") + " rekod…")
            if (added == 0) noNewCount++ else noNewCount = 0

            val more = total > 0 && end < total && rows.size < total
            if (more && pageCount < MAX_PAGES && noNewCount < 2) {
                web.evaluateJavascript(nextJs) { n ->
                    if (n?.contains("CLICKED") == true) handler.postDelayed({ scrapeStep() }, 3000)
                    else finishCopy(null)
                }
            } else finishCopy(null)
        }
    }

    private fun rowKey(c: List<String>): String {
        val idIdx = headers.indexOfFirst { it.trim().equals("ID", true) }
        if (idIdx in c.indices && c[idIdx].isNotBlank()) return c[idIdx]
        c.firstOrNull { Regex("^\\d{4,}$").matches(it) }?.let { return it }
        return c.joinToString("|")
    }

    private fun finishCopy(err: String?) {
        copying = false
        if (err != null || rows.isEmpty()) { setStatus(err ?: "Tiada data"); toast(err ?: "Tiada data dijumpai"); return }

        // Buang lajur kosong (ikon, checkbox)
        val width = maxOf(headers.size, rows.values.maxOf { it.size })
        val keep = (0 until width).filter { i -> rows.values.any { it.getOrNull(i)?.isNotBlank() == true } }
        val head = keep.map { headers.getOrNull(it)?.ifBlank { "Col${it + 1}" } ?: "Col${it + 1}" }
        val data = rows.values.map { r -> keep.map { r.getOrNull(it) ?: "" } }

        val tsv = (listOf(head) + data).joinToString("\n") { it.joinToString("\t") { c -> c.replace("\t", " ") } }
        val csv = (listOf(head) + data).joinToString("\r\n") { it.joinToString(",") { c -> "\"" + c.replace("\"", "\"\"") + "\"" } }

        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("ISD Overdue", tsv))
        val name = "ISD_Overdue_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date()) + ".csv"
        val bytes = ("\uFEFF" + csv).toByteArray(Charsets.UTF_8)
        val local = saveCsv(name, bytes)
        setStatus("Menghantar CSV ke Box…")

        Thread {
            val box = uploadToBox(name, bytes)
            runOnUiThread {
                setStatus("Siap: ${data.size} rekod" + if (box == "OK") " • Box ✔" else " • Box ✘")
                AlertDialog.Builder(this)
                    .setTitle("Siap ✔")
                    .setMessage("${data.size} rekod disalin ke clipboard (boleh paste terus ke Excel).\n\n" +
                            "Box: " + (if (box == "OK") "✔ $name dimuat naik" else "✘ gagal ($box)") + "\n" +
                            "Telefon: " + (if (local) "Download/$name" else "gagal simpan"))
                    .setPositiveButton("OK", null)
                    .setNeutralButton("Kongsi") { _, _ ->
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "ISD Overdue"); putExtra(Intent.EXTRA_TEXT, tsv)
                        }, "Kongsi data"))
                    }.show()
            }
        }.start()
    }

    // Muat naik ke link kongsi Box (Nextcloud/ownCloud public share, perlu "Allow upload")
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
