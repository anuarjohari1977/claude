package com.anuar.isdsync

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Paparan tiket Pending/Overdue ikut negeri + Notes/Update setiap tiket. */
class ResultActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var photoFile: File? = null
    private val dir by lazy { File(filesDir, "updates").apply { mkdirs() } }

    // ---- Kamera / galeri / scan dokumen ----
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = photoFile
        if (ok && f != null && f.exists()) addImage({ f.inputStream() }) { f.delete() }
    }
    private val gallery = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris.forEach { u -> addImage({ contentResolver.openInputStream(u)!! }) }
    }
    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == RESULT_OK) {
            GmsDocumentScanningResult.fromActivityResultIntent(res.data)?.pages?.forEach { p ->
                addImage({ contentResolver.openInputStream(p.imageUri)!! })
            }
        }
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    private fun decodeScaled(open: () -> InputStream, max: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2
        val bmp = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) } ?: return null
        val big = maxOf(bmp.width, bmp.height)
        return if (big > max) Bitmap.createScaledBitmap(bmp, bmp.width * max / big, bmp.height * max / big, true) else bmp
    }

    /** Simpan gambar (maks 1600px) dan hantar ke halaman sebagai lampiran baru. */
    private fun addImage(open: () -> InputStream, done: (() -> Unit)? = null) {
        Thread {
            try {
                val bmp = decodeScaled(open, 1600) ?: throw Exception("gambar tak dapat dibaca")
                val f = File(dir, "IMG_${stamp()}.jpg")
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 82, it) }
                val o = JSONObject().put("name", f.name).put("thumb", thumbOf(f))
                runOnUiThread { web.evaluateJavascript("onPicked($o)", null) }
            } catch (e: Exception) { toast("Gambar: ${e.message}") }
            done?.invoke()
        }.start()
    }

    private fun thumbOf(f: File): String = try {
        val b = decodeScaled({ f.inputStream() }, 260)
        if (b == null) "" else {
            val out = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 60, out)
            "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    } catch (e: Exception) { "" }

    private fun startCamera() {
        val f = File(dir, "CAM_${stamp()}.jpg"); photoFile = f
        takePhoto.launch(FileProvider.getUriForFile(this, "$packageName.files", f))
    }

    private fun startScan() {
        val opt = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(10)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        GmsDocumentScanning.getClient(opt).getStartScanIntent(this)
            .addOnSuccessListener { scanLauncher.launch(IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { toast("Scanner tiada, guna kamera"); startCamera() }
    }

    private fun toast(s: String) = runOnUiThread { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }

    // ---- Updates ----
    private fun updatesJson(id: String): String {
        val r = Store.load(this).getJSONObject("records").optJSONObject(id) ?: return "[]"
        val ups = r.optJSONArray("updates") ?: return "[]"
        val out = JSONArray()
        for (i in ups.length() - 1 downTo 0) {
            val u = ups.getJSONObject(i)
            val imgs = u.optJSONArray("images") ?: JSONArray()
            val th = JSONArray()
            for (j in 0 until imgs.length()) th.put(JSONObject().put("name", imgs.getString(j)).put("thumb", thumbOf(File(dir, imgs.getString(j)))))
            out.put(JSONObject().put("date", u.optString("date")).put("note", u.optString("note"))
                .put("saved", SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(u.optLong("saved"))))
                .put("images", th))
        }
        return out.toString()
    }

    inner class Bridge {
        @JavascriptInterface
        fun open(id: String) {
            startActivity(Intent(this@ResultActivity, DetailActivity::class.java).putExtra("id", id))
        }
        @JavascriptInterface
        fun back() { runOnUiThread { finish() } }
        @JavascriptInterface
        fun msg(s: String) { toast(s) }
        @JavascriptInterface
        fun resync() {
            runOnUiThread {
                startActivity(Intent(this@ResultActivity, MainActivity::class.java).putExtra("sync", true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                finish()
            }
        }
        @JavascriptInterface
        fun pick(kind: String) {
            runOnUiThread {
                try {
                    when (kind) {
                        "camera" -> startCamera()
                        "scan" -> startScan()
                        else -> gallery.launch("image/*")
                    }
                } catch (e: Exception) { toast("Tak dapat buka: ${e.message}") }
            }
        }
        @JavascriptInterface
        fun discard(name: String) { File(dir, name).takeIf { it.name.startsWith("IMG_") }?.delete() }
        @JavascriptInterface
        fun getUpdates(id: String): String = updatesJson(id)
        @JavascriptInterface
        fun saveUpdate(id: String, date: String, note: String, imagesJson: String): String {
            val names = try { JSONArray(imagesJson) } catch (e: Exception) { JSONArray() }
            val store = Store.load(this@ResultActivity)
            val rec = store.getJSONObject("records").optJSONObject(id) ?: return updatesJson(id)
            val ups = rec.optJSONArray("updates") ?: JSONArray().also { rec.put("updates", it) }
            ups.put(JSONObject().put("date", date).put("note", note).put("saved", System.currentTimeMillis()).put("images", names))
            Store.save(this@ResultActivity, store)
            val imgs = (0 until names.length()).map { n -> ("UPD_${id}_" + names.getString(n)) to File(dir, names.getString(n)) }
            Thread {
                val r = Dataset.saveAll(this@ResultActivity, store, imgs)
                toast("Update disimpan dalam dataset CSV • Box: " + if (r == "OK") "✔" else "✘ $r")
            }.start()
            return updatesJson(id)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("closeModal()") { r -> if (r != "true") finish() }
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Paparan Tiket"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")

        val store = Store.load(this)
        val recs = store.getJSONObject("records")
        fun ids(k: String) = store.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val pend = ids("cur_pending").toSet(); val over = ids("cur_overdue").toSet()
        val all = LinkedHashSet<String>().apply { addAll(ids("cur_pending")); addAll(ids("cur_overdue")); if (isEmpty()) addAll(ids("current")) }
        val idRx = Regex("^\\d{4,8}$")
        val colRx = Regex("^Col\\d+$", RegexOption.IGNORE_CASE)
        val data = JSONArray()
        for (id in all) {
            if (!idRx.matches(id)) continue
            val r = recs.optJSONObject(id) ?: continue
            val cols = r.optJSONObject("cols") ?: JSONObject()
            // buang lajur rosak dari versi lama (COL1, COL23…)
            val clean = JSONObject()
            cols.keys().forEach { k -> if (!colRx.matches(k)) clean.put(k, cols.optString(k)) }
            data.put(JSONObject()
                .put("id", id).put("negeri", r.optString("negeri"))
                .put("sekolah", r.optString("sekolah")).put("daerah", r.optString("daerah"))
                .put("isu", r.optString("isu")).put("cols", clean)
                .put("detail", r.optJSONObject("detail") ?: JSONObject())
                .put("p", id in pend || (pend.isEmpty() && over.isEmpty())).put("o", id in over)
                .put("u", r.optJSONArray("updates")?.length() ?: 0))
        }
        val last = store.optLong("lastSync")
        val meta = JSONObject()
            .put("last", if (last > 0) SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(last)) else "-")
            .put("note", intent.getStringExtra("note") ?: "")
            .put("today", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))

        val html = PAGE
            .replace("__DATA__", data.toString().replace("</", "<\\/"))
            .replace("__META__", meta.toString().replace("</", "<\\/"))
        web.loadDataWithBaseURL("https://local.app/", html, "text/html", "UTF-8", null)
    }

    companion object {
        private const val PAGE = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>
body{margin:0;background:#0b1220;color:#e6edf7;font-family:sans-serif}
header{padding:12px 14px;background:linear-gradient(135deg,#0f2a4a,#0b1220);border-bottom:1px solid #1f3a5f}
.hrow{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
h1{margin:0;font-size:16px;letter-spacing:1px;flex:1;min-width:150px}
.sub{font-size:12px;color:#8fb3d9;margin-top:8px}
.hb{padding:10px 14px;border-radius:12px;border:1px solid #2a5080;background:#13233d;color:#cfe1f7;font-size:14px;font-weight:bold;white-space:nowrap}
.hb.on{background:#1a73c8;border-color:#1a73c8;color:#fff}
.hb.ov.on{background:#d9534f;border-color:#d9534f}
.hb.rs{background:#0e3b2f;border-color:#1f8a66;color:#7ff0c4}
.bk{padding:7px 12px;border-radius:12px;background:#1a2d4a;color:#9fc6ee;font-size:13px}
.stats{display:grid;grid-template-columns:repeat(4,1fr);gap:8px;padding:12px}
.stat{background:#111c30;border:1px solid #1c3557;border-radius:12px;padding:10px;text-align:center}
.stat b{display:block;font-size:22px}.stat span{font-size:11px;color:#9fb6d3}
.tabs{display:flex;gap:8px;overflow-x:auto;padding:4px 12px 10px;position:sticky;top:0;background:#0b1220;z-index:2}
.tab{flex:none;padding:8px 12px;border-radius:18px;border:1px solid #24476f;color:#9fc6ee;font-size:13px}
.tab.on{background:#1a73c8;color:#fff;border-color:#1a73c8}
#q{display:block;width:calc(100% - 24px);margin:0 12px 6px;padding:10px;border-radius:10px;border:1px solid #24476f;background:#101a2d;color:#fff;box-sizing:border-box;font-size:14px}
.card{margin:8px 12px;padding:12px;border-radius:12px;background:#111c30;border:1px solid #1c3557;border-left-width:4px;overflow-wrap:anywhere}
.row{display:flex;justify-content:space-between;align-items:center;gap:6px}
.id{color:#5fb0ff;font-weight:bold}
.chip{font-size:11px;padding:3px 8px;border-radius:10px;color:#0b1220;font-weight:bold}
.tg{font-size:10px;padding:2px 6px;border-radius:8px;margin-left:4px;font-weight:bold}
.tg.o{background:#5a1f1f;color:#ff9c9c}.tg.u{background:#4a3a0a;color:#ffd166}
.sek{font-size:15px;margin:6px 0 2px}.isu{font-size:13px;color:#c8d6e8}
.meta{font-size:12px;color:#7f97b5;margin-top:6px;line-height:1.5}
.empty{text-align:center;color:#7f97b5;padding:40px}
#modal{display:none;position:fixed;inset:0;background:rgba(3,8,18,.92);z-index:9;overflow-y:auto}
.mbox{margin:18px 12px 40px;background:#111c30;border:1px solid #2a5080;border-radius:16px;padding:16px;box-shadow:0 0 24px rgba(26,115,200,.35)}
.mtop{display:flex;justify-content:space-between;align-items:center;margin-bottom:10px}
.mid{font-size:20px;color:#5fb0ff;font-weight:bold}
.kv{display:flex;gap:10px;padding:8px 0;border-bottom:1px solid #1c3557;font-size:13px}
.k{flex:0 0 34%;color:#7f97b5;text-transform:uppercase;font-size:11px;padding-top:2px}
.v{flex:1;overflow-wrap:anywhere}
.btns{display:flex;gap:10px;margin-top:16px}
.btn{flex:1;text-align:center;padding:12px;border-radius:10px;font-size:14px;font-weight:bold}
.b1{background:#24324a;color:#cfe1f7}.b2{background:#1a73c8;color:#fff}
.up{margin-top:18px;border:1px solid #8a6a1a;border-radius:16px;overflow:hidden;background:#0b1220}
.uph{padding:14px;border-bottom:1px solid #1c3557}
.upt{display:inline-block;background:#f5b324;color:#1b1200;font-weight:bold;letter-spacing:3px;padding:10px 16px;border-radius:12px;font-family:monospace;font-size:15px}
.upb{padding:14px}
.none{border:1px dashed #2a4466;border-radius:12px;padding:16px;text-align:center;color:#9fb6d3;font-size:14px}
.ui{border:1px solid #1c3557;border-radius:12px;padding:10px;margin-bottom:10px;background:#101a2d}
.ud{color:#f5b324;font-family:monospace;font-size:13px}.us{color:#6f87a5;font-size:11px;float:right}
.un{margin-top:6px;font-size:14px;white-space:pre-wrap}
.th{display:flex;flex-wrap:wrap;gap:8px;margin-top:8px}
.th div{position:relative}
.th img{width:72px;height:72px;object-fit:cover;border-radius:8px;border:1px solid #2a4466}
.th span{position:absolute;top:-6px;right:-6px;background:#d9534f;color:#fff;border-radius:50%;width:20px;height:20px;text-align:center;font-size:13px;line-height:20px}
.lbl{color:#f5b324;letter-spacing:4px;font-family:monospace;font-size:15px;margin:16px 0 10px;border-top:1px solid #1c3557;padding-top:14px}
.dt{display:inline-flex;align-items:center;gap:6px;border:2px solid #1f6f80;border-radius:22px;padding:8px 14px;color:#38e1ff;font-family:monospace;font-size:15px}
.dt input{background:transparent;border:0;color:#38e1ff;font-family:monospace;font-size:15px;color-scheme:dark}
textarea{width:100%;box-sizing:border-box;margin-top:12px;min-height:110px;background:#111c30;border:2px solid #1f3a5f;border-radius:12px;color:#fff;padding:12px;font-size:15px}
.pk{display:flex;gap:10px;margin-top:12px}
.pb{flex:1;text-align:center;border:2px solid #1f6f80;border-radius:26px;padding:12px;color:#38e1ff;font-weight:bold;font-size:14px}
.gl{margin-top:12px;font-size:15px}
.sv{margin-top:16px;background:#00e5ff;color:#001018;text-align:center;padding:15px;border-radius:30px;font-weight:bold;letter-spacing:4px;font-family:monospace;font-size:16px}
</style></head><body>
<header>
 <div class="hrow"><span class="bk" onclick="Android.back()">← Kembali</span><h1>ZON 3 • TIKET ISD</h1></div>
 <div class="hrow" style="margin-top:10px">
  <span class="hb ov" id="bO" onclick="setList('o')"></span>
  <span class="hb" id="bP" onclick="setList('p')"></span>
  <span class="hb rs" onclick="Android.resync()">⟳ Salin Semula</span>
 </div>
 <div class="sub" id="sub"></div>
</header>
<div class="stats" id="stats"></div>
<div class="tabs" id="tabs"></div>
<input id="q" placeholder="Cari ID, sekolah, pemohon, isu…">
<div id="list"></div>
<div id="modal" onclick="if(event.target.id=='modal')closeModal()"><div class="mbox" id="mbox"></div></div>
<script>
const DATA=__DATA__, META=__META__;
const STATES=['Perak','Putrajaya','Melaka','Negeri Sembilan','Lain-lain'];
const CLR={'Perak':'#e8b931','Putrajaya':'#3fb6a8','Melaka':'#e05a5a','Negeri Sembilan':'#a48cf5','Lain-lain':'#6b7f99'};
let cur='Semua', lst='p', curId=null, pending=[];
function col(o,k){for(const h in o){if(h.toUpperCase().indexOf(k)>=0)return o[h]}return ''}
function esc(s){return String(s||'').replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]))}
function st(d){return STATES.indexOf(d.negeri)>=0?d.negeri:'Lain-lain'}
function inList(d){return lst=='o'?d.o:d.p}
function count(s){return DATA.filter(d=>inList(d)&&(s=='Semua'||st(d)==s)).length}
function setList(x){lst=x;cur='Semua';render();window.scrollTo(0,0)}
function render(){
 document.getElementById('bO').textContent='⚠ Requests Overdue ('+DATA.filter(d=>d.o).length+')';
 document.getElementById('bP').textContent='⏳ Pending Requests ('+DATA.filter(d=>d.p).length+')';
 document.getElementById('bO').className='hb ov'+(lst=='o'?' on':'');
 document.getElementById('bP').className='hb'+(lst=='p'?' on':'');
 document.getElementById('sub').textContent='Kemas kini: '+META.last+(META.note?' • '+META.note:'');
 document.getElementById('stats').innerHTML=STATES.slice(0,4).map(s=>'<div class="stat" style="border-color:'+CLR[s]+'"><b style="color:'+CLR[s]+'">'+count(s)+'</b><span>'+s+'</span></div>').join('');
 document.getElementById('tabs').innerHTML=['Semua'].concat(STATES).map(s=>'<div class="tab'+(s==cur?' on':'')+'" data-s="'+s+'">'+s+' ('+count(s)+')</div>').join('');
 document.querySelectorAll('.tab').forEach(t=>t.onclick=()=>{cur=t.dataset.s;render()});
 const q=document.getElementById('q').value.toLowerCase();
 const list=DATA.filter(d=>inList(d)&&(cur=='Semua'||st(d)==cur)&&(!q||JSON.stringify(d).toLowerCase().indexOf(q)>=0));
 document.getElementById('list').innerHTML=list.length?list.map(d=>{
  const c=d.cols||{}, s=st(d);
  return '<div class="card" style="border-left-color:'+CLR[s]+'" onclick="showModal(\''+esc(d.id)+'\')">'+
   '<div class="row"><span><span class="id">#'+esc(d.id)+'</span>'+(d.o?'<span class="tg o">OVERDUE</span>':'')+(d.u?'<span class="tg u">📝 '+d.u+'</span>':'')+'</span>'+
   '<span class="chip" style="background:'+CLR[s]+'">'+(d.negeri?s:'Belum dikelaskan')+'</span></div>'+
   '<div class="sek">'+esc(col(c,'SUBJECT')||d.sekolah)+'</div>'+
   (d.isu?'<div class="isu">'+esc(d.isu)+'</div>':'')+
   '<div class="meta">'+(d.daerah?'📍 '+esc(d.daerah)+'<br>':'')+'👤 '+esc(col(c,'REQUESTER'))+'<br>⏰ Due: '+esc(col(c,'DUE'))+'</div></div>'
 }).join(''):'<div class="empty">Tiada tiket</div>';
}
function kv(k,v){return v?'<div class="kv"><div class="k">'+esc(k)+'</div><div class="v">'+esc(v)+'</div></div>':''}
function fmt(iso){const p=(iso||'').split('-');return p.length==3?p[2]+'/'+p[1]+'/'+p[0]:iso}
function showModal(id){
 const d=DATA.find(x=>x.id==id); if(!d) return; curId=id; pending=[];
 const s=st(d), c=d.cols||{}, t=d.detail||{};
 let h='<div class="mtop"><span class="mid">#'+esc(d.id)+(d.o?' <span class="tg o">OVERDUE</span>':'')+'</span><span class="chip" style="background:'+CLR[s]+'">'+(d.negeri?s:'Belum dikelaskan')+'</span></div>';
 h+=kv('Sekolah / Pejabat',d.sekolah)+kv('Daerah',d.daerah)+kv('Isu',d.isu);
 for(const k in c){ if(k.toUpperCase()!='ID') h+=kv(k,c[k]); }
 h+=kv('Jabatan',t.department)+kv('Kategori',t.category)+kv('Penerangan',t.description);
 h+='<div class="btns"><div class="btn b1" onclick="closeModal()">← Kembali</div><div class="btn b2" onclick="Android.open(\''+esc(d.id)+'\')">Buka dalam ISD</div></div>';
 h+='<div class="up"><div class="uph"><span class="upt">📝 NOTES / UPDATE</span></div><div class="upb">'+
    '<div id="ulist"></div>'+
    '<div class="lbl">TAMBAH UPDATE</div>'+
    '<label class="dt">Tarikh: <input type="date" id="udate" value="'+META.today+'"></label>'+
    '<textarea id="unote" placeholder="Tulis notes / update tugasan…"></textarea>'+
    '<div class="pk"><div class="pb" onclick="Android.pick(\'camera\')">📷 Ambil Gambar</div><div class="pb" onclick="Android.pick(\'scan\')">📄 Scan Dokumen</div></div>'+
    '<div class="gl" onclick="Android.pick(\'gallery\')">🖼️ Pilih dari galeri</div>'+
    '<div class="th" id="uthumbs"></div>'+
    '<div class="sv" onclick="saveUp()">SIMPAN UPDATE</div></div></div>';
 document.getElementById('mbox').innerHTML=h;
 document.getElementById('modal').style.display='block';
 document.getElementById('modal').scrollTop=0;
 showUpdates(JSON.parse(Android.getUpdates(id)));
}
function showUpdates(u){
 document.getElementById('ulist').innerHTML=u.length?u.map(x=>'<div class="ui"><span class="ud">'+esc(fmt(x.date))+'</span><span class="us">disimpan '+esc(x.saved)+'</span>'+
  '<div class="un">'+esc(x.note)+'</div>'+(x.images.length?'<div class="th">'+x.images.map(i=>'<div><img src="'+i.thumb+'"></div>').join('')+'</div>':'')+'</div>').join('')
  :'<div class="none">Belum ada update. Tambah nota &amp; gambar di bawah.</div>';
}
function onPicked(o){ pending.push(o); drawPending(); }
function drawPending(){
 const el=document.getElementById('uthumbs'); if(!el) return;
 el.innerHTML=pending.map((p,i)=>'<div><img src="'+p.thumb+'"><span onclick="rmPic('+i+')">×</span></div>').join('');
}
function rmPic(i){ Android.discard(pending[i].name); pending.splice(i,1); drawPending(); }
function saveUp(){
 const note=document.getElementById('unote').value.trim(), date=document.getElementById('udate').value;
 if(!note && !pending.length){ Android.msg('Tulis nota atau tambah gambar dulu'); return; }
 const u=JSON.parse(Android.saveUpdate(curId,date,note,JSON.stringify(pending.map(p=>p.name))));
 pending=[]; drawPending(); document.getElementById('unote').value='';
 const d=DATA.find(x=>x.id==curId); if(d){ d.u=u.length; render(); }
 showUpdates(u);
 Android.msg('Update disimpan');
}
function closeModal(){const m=document.getElementById('modal'); if(m.style.display=='block'){
 pending.forEach(p=>Android.discard(p.name)); pending=[]; m.style.display='none'; return true} return false}
document.getElementById('q').oninput=render;
render();
</script></body></html>"""
    }
}
