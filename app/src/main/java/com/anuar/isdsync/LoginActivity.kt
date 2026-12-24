package com.anuar.isdsync

import android.content.Intent
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

/** Skrin log masuk / daftar baharu (gaya ECO-i Portal). */
class LoginActivity : AppCompatActivity() {

    private lateinit var web: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        supportActionBar?.hide()
        if (Auth.session(this) != null) { route(); return }
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadDataWithBaseURL("https://local.app/", PAGE.replace("__VER__", BuildConfig.VERSION_NAME), "text/html", "UTF-8", null)
        CrashLog.showIfAny(this)
    }

    override fun onResume() {
        super.onResume()
        Updater.check(this, manual = false)
    }

    private fun route() {
        val s = Auth.session(this)
        val target = if (Auth.isRootOrA(s)) MainActivity::class.java else ResultActivity::class.java
        startActivity(Intent(this, target).putExtra("tab", intent.getStringExtra("tab")))
        finish()
    }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }

    inner class Bridge {
        @JavascriptInterface
        fun login(phone: String, pin: String) {
            Thread {
                val err = Auth.login(this@LoginActivity, phone, pin)
                if (err == null) UserLog.add(this@LoginActivity, "LOG MASUK")
                else UserLog.add(this@LoginActivity, "LOG MASUK GAGAL", err, who = JSONObject().put("phone", phone.replace(Regex("\\D"), "")))
                if (err == null) runOnUiThread { route() } else js("done(${JSONObject.quote(err)},false)")
            }.start()
        }
        @JavascriptInterface
        fun register(name: String, phone: String, agency: String, note: String, want: String, pin: String) {
            Thread {
                val err = Auth.register(this@LoginActivity, name, phone, agency, note, want, pin)
                js(if (err == null) "done('Permohonan dihantar. Peranan dan akses ditentukan oleh Root. Akaun aktif selepas diluluskan oleh Root.',true)" else "done(${JSONObject.quote(err)},false)")
            }.start()
        }
        @JavascriptInterface
        fun setupRoot(name: String, phone: String, pin: String) {
            Thread {
                val err = Auth.setupRoot(this@LoginActivity, name, phone, pin)
                if (err == null) runOnUiThread { route() } else js("done(${JSONObject.quote(err)},false)")
            }.start()
        }
        @JavascriptInterface
        fun checkRoot() {
            Thread { if (Auth.hasRoot(this@LoginActivity) == false) js("tab('S')") }.start()
        }
        @JavascriptInterface
        fun theme(): String = Theme.get(this@LoginActivity)
        @JavascriptInterface
        fun setTheme(t: String) = Theme.set(this@LoginActivity, t)
        @JavascriptInterface
        fun boxLink(): String = Prefs.get(this@LoginActivity).getString("box", Prefs.DEFAULT_BOX) ?: Prefs.DEFAULT_BOX
        @JavascriptInterface
        fun saveBox(link: String, pw: String) {
            Prefs.get(this@LoginActivity).edit().putString("box", link.trim().ifEmpty { Prefs.DEFAULT_BOX }).putString("boxpw", pw).apply()
            js("done('Sambungan disimpan',true)")
        }
    }

    companion object {
        private const val PAGE = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>
*{box-sizing:border-box}
body{margin:0;min-height:100vh;font-family:sans-serif;color:#e6f2ec;
 background:radial-gradient(circle at 20% 0%,#0d3b2b 0%,#06221a 45%,#020d0a 100%);display:flex;align-items:center;justify-content:center;padding:24px}
.card{width:100%;max-width:440px;background:rgba(10,32,25,.92);border:1px solid #1d5a45;border-radius:22px;padding:28px 26px;box-shadow:0 20px 60px rgba(0,0,0,.5)}
h1{margin:0;font-size:30px;color:#f2fff8}
.sub{color:#9fd3bd;margin:6px 0 22px;font-size:15px}
.seg{display:flex;background:#05160f;border:1px solid #1d5a45;border-radius:30px;padding:5px;margin-bottom:20px}
.seg div{flex:1;text-align:center;padding:12px;border-radius:24px;color:#a9d8c4;font-size:16px}
.seg .on{background:#1fae78;color:#fff;font-weight:bold}
label{display:block;color:#a9d8c4;font-size:14px;margin:14px 0 8px}
input,select{width:100%;padding:15px 16px;border-radius:12px;border:1px solid #1d5a45;background:#05140f;color:#fff;font-size:16px}
input::placeholder{color:#5f8a79}
.row{display:flex;gap:12px}.row>div{flex:1}
.btn{margin-top:22px;background:#1fae78;color:#fff;text-align:center;padding:16px;border-radius:30px;font-weight:bold;font-size:17px}
.btn.dis{opacity:.5}
.note{color:#8fc3ad;font-size:13px;margin-top:18px;line-height:1.5}
#msg{margin-top:14px;font-size:14px;min-height:18px}
.err{color:#ff8a80}.ok{color:#7ff0c4}
.lnk{color:#6fcfa8;font-size:13px;text-align:center;margin-top:16px}
.hide{display:none}
body.light{background:radial-gradient(circle at 20% 0%,#fffaf0 0%,#f6efe1 55%,#efe5d2 100%);color:#3b3226}
body.light .card{background:#fffdf8;border-color:#e3d5b8;box-shadow:0 20px 50px rgba(120,90,40,.15)}
body.light h1{color:#3b3226}body.light .sub,body.light label,body.light .note{color:#8a7558}
body.light .seg{background:#f3ead8;border-color:#e3d5b8}body.light .seg div{color:#8a7558}body.light .seg .on{background:#2e9d6e;color:#fff}
body.light input,body.light select{background:#fffaf0;border-color:#dcc9a6;color:#3b3226}body.light input::placeholder{color:#b3a184}
body.light .btn{background:#2e9d6e}body.light .lnk{color:#2e7d5a}body.light .ok{color:#2e7d4f}body.light .err{color:#c0392b}
body.glass{background:radial-gradient(ellipse at 75% 8%,rgba(255,255,255,.09),transparent 45%),radial-gradient(ellipse at 15% 85%,rgba(224,53,43,.16),transparent 55%),linear-gradient(160deg,#2b2b2b,#1b1b1b 45%,#0e0e0e);color:#eee}
body.glass .card{background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.1);-webkit-backdrop-filter:blur(20px);backdrop-filter:blur(20px);box-shadow:0 20px 60px rgba(0,0,0,.5);animation:pop .6s cubic-bezier(.2,.8,.2,1)}
body.glass h1{color:#fff}body.glass .sub,body.glass label,body.glass .note{color:#a0a0a0}
body.glass .seg{background:rgba(0,0,0,.3);border-color:rgba(255,255,255,.1)}body.glass .seg div{color:#bbb}body.glass .seg .on{background:#e0352b;color:#fff;box-shadow:0 6px 18px rgba(224,53,43,.45)}
body.glass input,body.glass select{background:rgba(0,0,0,.3);border-color:rgba(255,255,255,.12);color:#eee}
body.glass .btn{background:#e0352b;box-shadow:0 8px 22px rgba(224,53,43,.45)}body.glass .lnk{color:#ff8a7a}body.glass .ok{color:#7fe0a0}
@keyframes pop{from{opacity:0;transform:translateY(18px) scale(.96);filter:blur(8px)}to{opacity:1;transform:none;filter:none}}
.seg div{transition:background .35s,color .35s,box-shadow .35s}
#L,#R,#B,#S{animation:pop .45s cubic-bezier(.2,.8,.2,1)}
</style></head><body>
<div class="card">
 <h1>ANUAR ISD</h1>
 <div class="sub">Pemantauan tiket ISD KPM • FHSB</div>
 <div class="seg"><div id="tL" class="on" onclick="tab('L')">Log masuk</div><div id="tR" onclick="tab('R')">Daftar baharu</div></div>

 <div id="L">
  <label>No. telefon</label><input id="lp" inputmode="tel" placeholder="01xxxxxxxx">
  <label>PIN</label><input id="lpin" type="password" inputmode="numeric" maxlength="6" placeholder="••••">
  <div class="btn" id="bL" onclick="doLogin()">Log masuk</div>
 </div>

 <div id="R" class="hide">
  <label>Nama penuh</label><input id="rn" placeholder="Nama penuh">
  <label>No. telefon (untuk log masuk)</label><input id="rp" inputmode="tel" placeholder="01xxxxxxxx">
  <label>Pilihan</label>
  <select id="rw">
   <option value="">— pilih —</option>
   <option value="PERAK">Zone 3 - Perak</option>
   <option value="PUTRAJAYA">Zone 3 - Putrajaya</option>
   <option value="MELAKA">Zone 5 - Melaka</option>
   <option value="NSEMBILAN">Zone 5 - Negeri Sembilan</option>
   <option value="ADMIN">Admin</option>
  </select>
  <div class="row"><div><label>PIN (4-6 digit)</label><input id="r1" type="password" inputmode="numeric" maxlength="6" placeholder="••••"></div>
  <div><label>Ulang PIN</label><input id="r2" type="password" inputmode="numeric" maxlength="6" placeholder="••••"></div></div>
  <div class="btn" id="bR" onclick="doReg()">Hantar permohonan</div>
  <div class="note">Peranan dan akses ditentukan oleh Root. Akaun aktif selepas diluluskan oleh Root. PIN disimpan dalam bentuk cincang (tidak boleh dibaca sesiapa).</div>
 </div>

 <div id="S" class="hide">
  <div class="note" style="margin-top:0">Persediaan kali pertama: cipta akaun <b>Root</b> (pentadbir utama). Langkah ini hanya dibenarkan sekali.</div>
  <label>Nama penuh</label><input id="sn" placeholder="Nama penuh">
  <label>No. telefon</label><input id="sp" inputmode="tel" placeholder="01xxxxxxxx">
  <div class="row"><div><label>PIN (4-6 digit)</label><input id="s1" type="password" inputmode="numeric" maxlength="6"></div>
  <div><label>Ulang PIN</label><input id="s2" type="password" inputmode="numeric" maxlength="6"></div></div>
  <div class="btn" onclick="doRoot()">Cipta akaun Root</div>
 </div>

 <div id="B" class="hide">
  <label>Link folder Box</label><input id="bl">
  <label>Password link Box (jika ada)</label><input id="bp" type="password">
  <div class="btn" onclick="Android.saveBox(v('bl'),v('bp'))">Simpan sambungan</div>
 </div>

 <div id="msg"></div>
 <div class="lnk"><span onclick="tab('B')">⚙ Sambungan Box</span> • <span id="thm" onclick="tgl()"></span> • v__VER__</div>
</div>
<script>
let TH='glass';
function thm(t){TH=t;document.body.classList.toggle('light',t=='light');document.body.classList.toggle('glass',t=='glass');
 document.getElementById('thm').textContent={glass:'🌙 Tema gelap',dark:'☀️ Tema krim',light:'◆ Tema kaca merah'}[t]}
function tgl(){const t={glass:'dark',dark:'light',light:'glass'}[TH];thm(t);Android.setTheme(t)}
function v(id){return document.getElementById(id).value.trim()}
function tab(t){['L','R','B','S'].forEach(x=>document.getElementById(x).className=(x==t?'':'hide'));
 document.getElementById('tL').className=t=='L'?'on':''; document.getElementById('tR').className=t=='R'?'on':'';
 if(t=='B') document.getElementById('bl').value=Android.boxLink(); msg('',true);}
function msg(s,ok){const m=document.getElementById('msg');m.textContent=s;m.className=ok?'ok':'err'}
function busy(b){['bL','bR'].forEach(i=>document.getElementById(i).classList.toggle('dis',b))}
function doLogin(){busy(true);msg('Menyemak…',true);Android.login(v('lp'),v('lpin'))}
function doReg(){ if(!v('rw')){msg('Pilih zon / Admin',false);return} if(v('r1')!=v('r2')){msg('PIN tidak sama',false);return}
 const sel=document.getElementById('rw'); const lbl=sel.options[sel.selectedIndex].text;
 busy(true);msg('Menghantar…',true);Android.register(v('rn'),v('rp'),lbl,'',v('rw'),v('r1'))}
function doRoot(){ if(v('s1')!=v('s2')){msg('PIN tidak sama',false);return} msg('Mencipta…',true);Android.setupRoot(v('sn'),v('sp'),v('s1'))}
Android.checkRoot(); thm(Android.theme());
function done(s,ok){busy(false);msg(s,ok); if(ok&&document.getElementById('R').className!='hide'){tab('L');msg(s,true)}}
</script></body></html>"""
    }
}
