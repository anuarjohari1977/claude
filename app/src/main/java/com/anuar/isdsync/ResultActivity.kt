package com.anuar.isdsync

import android.content.Intent
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Paparan tiket Pending Requests ikut negeri. */
class ResultActivity : AppCompatActivity() {

    inner class Bridge {
        @JavascriptInterface
        fun open(id: String) {
            startActivity(Intent(this@ResultActivity, DetailActivity::class.java).putExtra("id", id))
        }
        @JavascriptInterface
        fun back() { runOnUiThread { finish() } }
    }

    private lateinit var web: WebView

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Tutup popup dulu; kalau tiada popup, kembali ke skrin sebelum
        web.evaluateJavascript("closeModal()") { r -> if (r != "true") finish() }
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        return super.onOptionsItemSelected(item)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Pending Requests"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")

        val store = Store.load(this)
        val recs = store.getJSONObject("records")
        val cur = store.getJSONArray("current")
        val data = JSONArray()
        val idRx = Regex("^\\d{4,8}$")
        for (i in 0 until cur.length()) recs.optJSONObject(cur.getString(i))?.takeIf { idRx.matches(it.optString("id")) }?.let { r ->
            data.put(JSONObject()
                .put("id", r.optString("id")).put("negeri", r.optString("negeri"))
                .put("sekolah", r.optString("sekolah")).put("daerah", r.optString("daerah"))
                .put("isu", r.optString("isu")).put("cols", r.optJSONObject("cols") ?: JSONObject())
                .put("detail", r.optJSONObject("detail") ?: JSONObject()))
        }
        val last = store.optLong("lastSync")
        val meta = JSONObject()
            .put("last", if (last > 0) SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(last)) else "-")
            .put("note", intent.getStringExtra("note") ?: "")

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
header{padding:14px 16px;background:linear-gradient(135deg,#0f2a4a,#0b1220);border-bottom:1px solid #1f3a5f}
h1{margin:0;font-size:17px;letter-spacing:1px}
.sub{font-size:12px;color:#8fb3d9;margin-top:4px}
.stats{display:grid;grid-template-columns:repeat(4,1fr);gap:8px;padding:12px}
.stat{background:#111c30;border:1px solid #1c3557;border-radius:12px;padding:10px;text-align:center}
.stat b{display:block;font-size:22px}.stat span{font-size:11px;color:#9fb6d3}
.tabs{display:flex;gap:8px;overflow-x:auto;padding:4px 12px 10px;position:sticky;top:0;background:#0b1220;z-index:2}
.tab{flex:none;padding:8px 12px;border-radius:18px;border:1px solid #24476f;color:#9fc6ee;font-size:13px}
.tab.on{background:#1a73c8;color:#fff;border-color:#1a73c8}
input{display:block;width:calc(100% - 24px);margin:0 12px 6px;padding:10px;border-radius:10px;border:1px solid #24476f;background:#101a2d;color:#fff;box-sizing:border-box;font-size:14px}
.card{margin:8px 12px;padding:12px;border-radius:12px;background:#111c30;border:1px solid #1c3557;border-left-width:4px}
.row{display:flex;justify-content:space-between;align-items:center}
.id{color:#5fb0ff;font-weight:bold}
.chip{font-size:11px;padding:3px 8px;border-radius:10px;color:#0b1220;font-weight:bold}
.sek{font-size:15px;margin:6px 0 2px}.isu{font-size:13px;color:#c8d6e8}
.meta{font-size:12px;color:#7f97b5;margin-top:6px;line-height:1.5}
.empty{text-align:center;color:#7f97b5;padding:40px}
.cell{overflow-wrap:anywhere}
.bk{display:inline-block;margin-bottom:8px;padding:6px 12px;border-radius:14px;background:#1a2d4a;color:#9fc6ee;font-size:13px}
#modal{display:none;position:fixed;inset:0;background:rgba(3,8,18,.85);z-index:9;overflow-y:auto}
.mbox{margin:24px 14px;background:#111c30;border:1px solid #2a5080;border-radius:16px;padding:16px;box-shadow:0 0 24px rgba(26,115,200,.35)}
.mtop{display:flex;justify-content:space-between;align-items:center;margin-bottom:10px}
.mid{font-size:20px;color:#5fb0ff;font-weight:bold}
.kv{display:flex;gap:10px;padding:8px 0;border-bottom:1px solid #1c3557;font-size:13px}
.k{flex:0 0 34%;color:#7f97b5;text-transform:uppercase;font-size:11px;padding-top:2px}
.v{flex:1;overflow-wrap:anywhere}
.btns{display:flex;gap:10px;margin-top:16px}
.btn{flex:1;text-align:center;padding:12px;border-radius:10px;font-size:14px;font-weight:bold}
.b1{background:#24324a;color:#cfe1f7}.b2{background:#1a73c8;color:#fff}
</style></head><body>
<header><span class="bk" onclick="Android.back()">← Kembali</span><h1>PENDING REQUESTS • ZON 3</h1><div class="sub" id="sub"></div></header>
<div class="stats" id="stats"></div>
<div class="tabs" id="tabs"></div>
<input id="q" placeholder="Cari ID, sekolah, pemohon, isu…">
<div id="list"></div>
<div id="modal" onclick="if(event.target.id=='modal')closeModal()"><div class="mbox" id="mbox"></div></div>
<script>
const DATA=__DATA__, META=__META__;
const STATES=['Perak','Putrajaya','Melaka','Negeri Sembilan','Lain-lain'];
const CLR={'Perak':'#e8b931','Putrajaya':'#3fb6a8','Melaka':'#e05a5a','Negeri Sembilan':'#a48cf5','Lain-lain':'#6b7f99'};
let cur='Semua';
function col(o,k){for(const h in o){if(h.toUpperCase().indexOf(k)>=0)return o[h]}return ''}
function esc(s){return String(s||'').replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]))}
function st(d){return STATES.indexOf(d.negeri)>=0?d.negeri:'Lain-lain'}
function count(s){return DATA.filter(d=>s=='Semua'||st(d)==s).length}
function render(){
 document.getElementById('sub').textContent='Kemas kini: '+META.last+' • '+DATA.length+' tiket'+(META.note?' • '+META.note:'');
 document.getElementById('stats').innerHTML=STATES.slice(0,4).map(s=>'<div class="stat" style="border-color:'+CLR[s]+'"><b style="color:'+CLR[s]+'">'+count(s)+'</b><span>'+s+'</span></div>').join('');
 document.getElementById('tabs').innerHTML=['Semua'].concat(STATES).map(s=>'<div class="tab'+(s==cur?' on':'')+'" data-s="'+s+'">'+s+' ('+count(s)+')</div>').join('');
 document.querySelectorAll('.tab').forEach(t=>t.onclick=()=>{cur=t.dataset.s;render()});
 const q=document.getElementById('q').value.toLowerCase();
 const list=DATA.filter(d=>(cur=='Semua'||st(d)==cur)&&(!q||JSON.stringify(d).toLowerCase().indexOf(q)>=0));
 document.getElementById('list').innerHTML=list.length?list.map(d=>{
  const c=d.cols||{}, s=st(d), unk=!d.negeri;
  return '<div class="card cell" style="border-left-color:'+CLR[s]+'" onclick="showModal(\''+esc(d.id)+'\')">'+
   '<div class="row"><span class="id">#'+esc(d.id)+'</span><span class="chip" style="background:'+CLR[s]+'">'+(unk?'Belum dikelaskan':s)+'</span></div>'+
   '<div class="sek">'+esc(d.sekolah||col(c,'SUBJECT'))+'</div>'+
   (d.isu?'<div class="isu">'+esc(d.isu)+'</div>':'')+
   '<div class="meta">'+(d.daerah?'📍 '+esc(d.daerah)+'<br>':'')+'👤 '+esc(col(c,'REQUESTER'))+'<br>⏰ Due: '+esc(col(c,'DUE'))+'</div></div>'
 }).join(''):'<div class="empty">Tiada tiket</div>';
}
function kv(k,v){return v?'<div class="kv"><div class="k">'+esc(k)+'</div><div class="v">'+esc(v)+'</div></div>':''}
function showModal(id){
 const d=DATA.find(x=>x.id==id); if(!d) return;
 const s=st(d), c=d.cols||{}, t=d.detail||{};
 let h='<div class="mtop"><span class="mid">#'+esc(d.id)+'</span><span class="chip" style="background:'+CLR[s]+'">'+(d.negeri?s:'Belum dikelaskan')+'</span></div>';
 h+=kv('Sekolah / Pejabat',d.sekolah)+kv('Daerah',d.daerah)+kv('Isu',d.isu);
 for(const k in c){ if(k.toUpperCase()!='ID') h+=kv(k,c[k]); }
 h+=kv('Site',t.site)+kv('Jabatan',t.department)+kv('Kumpulan',t.group)+kv('Kategori',t.category)+kv('Status',t.status)+kv('Dicipta',t.created)+kv('Penerangan',t.description);
 h+='<div class="btns"><div class="btn b1" onclick="closeModal()">← Kembali</div><div class="btn b2" onclick="Android.open(\''+esc(d.id)+'\')">Buka dalam ISD</div></div>';
 document.getElementById('mbox').innerHTML=h;
 document.getElementById('modal').style.display='block';
}
function closeModal(){const m=document.getElementById('modal'); if(m.style.display=='block'){m.style.display='none';return true} return false}
document.getElementById('q').oninput=render;
render();
</script></body></html>"""
    }
}
