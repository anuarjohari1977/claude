package com.anuar.isdsync

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Salinan ISD di latar belakang setiap 15 minit (walaupun app ditutup).
 * WebView tanpa paparan → log masuk ISD (jika sesi tamat) → senarai melalui API ISD →
 * butiran tiket baru/berubah → negeri (medan ISD / Claude API) → simpan & hantar ke Box.
 */
object BgSync {
    @Volatile var running = false
    private val main = Handler(Looper.getMainLooper())
    private val idRx = Regex("^\\d{4,8}$")
    private val HEAD = listOf("ID", "SUBJECT", "REQUESTER", "ASSIGNED TO", "DUEBY DATE", "STATUS", "CREATED DATE", "RESPONDED DATE", "SITE", "PRIORITY", "GROUP")

    fun schedule(c: Context) {
        val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("isd-bg-sync", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<IsdSyncWorker>(15, TimeUnit.MINUTES).setConstraints(net).build())
    }

    /** Hanya peranti Root / Admin-A yang ada akaun ISD tersimpan. */
    fun eligible(c: Context): Boolean {
        val p = Prefs.get(c)
        val role = Auth.role(Auth.session(c))
        return (role == "ROOT" || role == "ADMIN_A") && !p.getString("u", "").isNullOrEmpty() && !p.getString("p", "").isNullOrEmpty()
    }

    /** Dipanggil dari thread pekerja (bukan UI). Pulangkan ringkasan. */
    fun runBlocking(c: Context): String {
        if (running || !eligible(c)) return "skip"
        running = true
        try {
            val lists = HashMap<String, JSONObject>()
            var det = JSONObject()
            var reqCache: JSONObject? = null
            var attTmp: JSONObject? = null
            val ctx = c.applicationContext
            val prefs = Prefs.get(ctx)

            // ---- 1) ambil senarai melalui WebView tanpa paparan ----
            val latch = CountDownLatch(1)
            var web: WebView? = null
            var phase = 0
            val names = listOf("pending", "overdue")
            var li = 0
            var needIds: List<String> = emptyList()

            fun finishAll() { main.post { try { web?.destroy() } catch (_: Exception) {}; latch.countDown() } }

            lateinit var nextList: () -> Unit
            val bridge = object {
                @JavascriptInterface fun list(json: String) {
                    val o = try { JSONObject(json) } catch (_: Exception) { JSONObject() }
                    if (o.optBoolean("ok")) lists[names[li]] = o
                    li++; main.post { nextList() }
                }
                @JavascriptInterface fun details(json: String) {
                    det = try { JSONObject(json) } catch (_: Exception) { JSONObject() }
                    main.post {
                        val w = web ?: run { finishAll(); return@post }
                        val st = Store.load(ctx); val recs = st.getJSONObject("records")
                        val cache = st.optJSONObject("reqCache") ?: JSONObject()
                        val items = det.keys().asSequence().toList().mapNotNull { id ->
                            val nd = det.optJSONObject(id) ?: return@mapNotNull null
                            recs.optJSONObject(id)?.optJSONObject("detail")?.let { od -> if (od.optBoolean("reqDom") && !ReqDom.complete(nd)) nd.put("req", od.optJSONArray("req")).put("reqDom", true) }
                            id to nd }.take(15)
                        ReqDom(w, main).run(items, cache, {}) {
                            reqCache = cache
                            val tmp = JSONObject()
                            items.forEach { (id, nd) -> tmp.put(id, JSONObject().put("detail", nd).put("isdImg", recs.optJSONObject(id)?.optJSONArray("isdImg") ?: JSONArray())) }
                            AttPass(ctx, w, main).run(tmp, tmp.keys().asSequence().toList(), {}, 20) { attTmp = tmp; finishAll() }
                        }
                    }
                }
                @JavascriptInterface fun prog(d: Int, t: Int) {}
                @JavascriptInterface fun att(k: String, d: String, m: String) { AttPass.current?.onAtt(k, d, m) }
                @JavascriptInterface fun attDone() { AttPass.current?.onDone() }
            }
            nextList = {
                if (li < names.size) {
                    val n = names[li]
                    val saved = prefs.getString("flt_$n", "") ?: ""
                    val cands = (if (saved.isNotBlank()) listOf(saved) else emptyList()) + IsdJs.cands(n).filter { it != saved }
                    web?.evaluateJavascript(IsdJs.apiList(cands, -1, true)) {}
                } else {
                    // butiran: tiket baru, tiada butiran penuh, atau butiran lebih 2 jam
                    val st = Store.load(ctx); val recs = st.getJSONObject("records"); val now = System.currentTimeMillis()
                    val ids = LinkedHashSet<String>()
                    lists.values.forEach { o -> val r = o.optJSONArray("r") ?: JSONArray(); for (i in 0 until r.length()) r.optJSONArray(i)?.optString(0)?.let { if (idRx.matches(it)) ids += it } }
                    needIds = ids.filter { id ->
                        val rec = recs.optJSONObject(id); val d = rec?.optJSONObject("detail")
                        rec == null || d == null || d.optInt("v") < 2 || now - rec.optLong("detAt") > 2 * 3600_000L
                    }.take(30)
                    if (needIds.isEmpty()) finishAll() else web?.evaluateJavascript(IsdJs.details(needIds)) {}
                }
            }

            @SuppressLint("SetJavaScriptEnabled")
            fun start() {
                val w = WebView(ctx); web = w
                w.settings.javaScriptEnabled = true; w.settings.domStorageEnabled = true
                w.addJavascriptInterface(bridge, "AnuarBridge")
                w.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, r: android.webkit.WebResourceRequest?): Boolean {
                        val sc = r?.url?.scheme ?: return false
                        return sc != "http" && sc != "https"
                    }
                    override fun onPageFinished(v: WebView?, url: String?) {
                        when (phase) {
                            0 -> { phase = 1; main.postDelayed({
                                val u = prefs.getString("u", "") ?: ""; val p = prefs.getString("p", "") ?: ""; val d = prefs.getString("d", "KPM") ?: "KPM"
                                w.evaluateJavascript(IsdJs.login(u, p, d)) { r ->
                                    if (r?.contains("OK") == true) phase = 2           // tunggu halaman selepas log masuk
                                    else { phase = 3; main.postDelayed({ nextList() }, 1500) }
                                }
                            }, 2500) }
                            2 -> { phase = 3; main.postDelayed({ nextList() }, 4000) }
                        }
                    }
                }
                w.loadUrl(IsdJs.HOME_VIEW)
            }
            main.post { start() }
            if (!latch.await(9, TimeUnit.MINUTES)) { main.post { try { web?.destroy() } catch (_: Exception) {} }; return "timeout" }
            if (lists.isEmpty()) return "tiada senarai (log masuk ISD gagal?)"

            // ---- 2) gabung ke stor tempatan ----
            val store = Store.load(ctx); val recs = store.getJSONObject("records"); val now = System.currentTimeMillis()
            try {   // ambil pengelasan dari Box dahulu (peranti lain)
                Cloud.getJson(ctx, Cloud.TICKETS).first?.optJSONObject("records")?.let { cloud ->
                    cloud.keys().forEach { k -> if (!recs.has(k)) return@forEach
                        val r = recs.getJSONObject(k); val cr = cloud.optJSONObject(k) ?: return@forEach
                        if (r.optString("negeri").isEmpty() && cr.optString("negeri").isNotEmpty())
                            listOf("negeri", "sekolah", "daerah", "isu", "detail").forEach { f -> if (cr.has(f)) r.put(f, cr.get(f)) }
                    }
                }
            } catch (_: Exception) {}
            val hadAny = recs.length() > 0
            val newPurple = mutableListOf<Pair<String, String>>()
            for ((name, o) in lists) {
                val r = o.optJSONArray("r") ?: continue; val fl = o.optJSONArray("fl"); val tm = o.optJSONArray("tm")
                val ids = JSONArray()
                for (i in 0 until r.length()) {
                    val a = r.optJSONArray(i) ?: continue; val id = a.optString(0); if (!idRx.matches(id)) continue
                    val cols = JSONObject(); HEAD.forEachIndexed { k, h -> cols.put(h, a.optString(k).take(300)) }
                    val isNew = !recs.has(id)
                    val rec = recs.optJSONObject(id) ?: JSONObject().put("first", now)
                    rec.put("id", id).put("cols", cols).put("last", now)
                    tm?.optJSONArray(i)?.let { t -> if (t.optLong(0) > 0) rec.put("cMs", t.optLong(0)); if (t.optLong(1) > 0) rec.put("rMs", t.optLong(1)); if (t.optLong(2) > 0) rec.put("dMs", t.optLong(2)) }
                    when (fl?.optString(i)) {
                        "U" -> { if (!rec.optBoolean("unread")) newPurple += id to a.optString(1); rec.put("unread", true) }
                        "" -> { if (rec.optBoolean("unread")) rec.put("ackAt", now); rec.put("unread", false) }
                    }
                    if (isNew && fl?.optString(i) != "U") newPurple += id to a.optString(1)
                    recs.put(id, rec); ids.put(id)
                }
                store.put("cur_$name", ids)
            }
            val union = LinkedHashSet<String>()
            names.forEach { n -> store.optJSONArray("cur_$n")?.let { a -> for (i in 0 until a.length()) union += a.getString(i) } }
            store.put("current", JSONArray(union.toList())).put("lastSync", now).put("bgSync", now)

            // ---- 3) butiran & negeri ----
            val need = mutableListOf<String>()
            needIds.forEach { id -> det.optJSONObject(id)?.let { recs.optJSONObject(id)?.put("detail", it)?.put("detAt", now) } }
            attTmp?.let { t -> t.keys().forEach { id -> t.optJSONObject(id)?.optJSONArray("isdImg")?.let { a -> recs.optJSONObject(id)?.put("isdImg", a) } } }
            union.forEach { id -> val rec = recs.optJSONObject(id) ?: return@forEach
                if (rec.optString("negeri").isEmpty() && !Derive.fromDetail(rec)) need += id else Derive.fromDetail(rec) }
            val key = prefs.getString("apikey", "") ?: ""
            if (need.isNotEmpty() && key.isNotBlank()) try {
                val model = prefs.getString("model", Prefs.DEFAULT_MODEL)?.ifBlank { Prefs.DEFAULT_MODEL } ?: Prefs.DEFAULT_MODEL
                val items = need.map { id -> val r = recs.getJSONObject(id)
                    JSONObject().put("id", id).put("lajur", r.getJSONObject("cols")).put("butiran", r.optJSONObject("detail") ?: JSONObject()) }
                ClaudeClient.classify(key, model, items) { _, _ -> }.forEach { (id, o) ->
                    recs.optJSONObject(id)?.apply { put("negeri", Store.normNegeri(o.optString("negeri"))); put("sekolah", o.optString("sekolah"))
                        put("daerah", o.optString("daerah")); put("isu", o.optString("isu")) }
                }
            } catch (_: Exception) {}
            reqCache?.let { store.put("reqCache", it) }
            Store.save(ctx, store)

            // ---- 4) hantar ke Box supaya semua pengguna nampak ----
            val pc = try { Cloud.putJson(ctx, Cloud.TICKETS, Dataset.ticketsDoc(store).put("by", "Auto (latar belakang)")) } catch (_: Exception) { -1 }
            try { val doc = Dataset.ticketsDoc(store); Dataset.saveAll(ctx, doc, Cloud.getJson(ctx, Cloud.UPDATES).first ?: JSONObject()) } catch (_: Exception) {}
            if (hadAny) newPurple.take(5).forEach { (id, sub) -> Notices.show(ctx, id.hashCode(), "Tiket baru ISD #$id", sub.ifBlank { "Tiket baru diterima" }) }
            return "OK ${union.size} tiket, butiran ${needIds.size}, Box $pc"
        } catch (e: Exception) {
            return "ralat: ${e.message}"
        } finally { running = false }
    }
}

class IsdSyncWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        if (App.resumed > 0 && MainActivity.syncingNow) return Result.success()
        val r = BgSync.runBlocking(applicationContext)
        if (r != "skip") UserLog.add(applicationContext, "SALIN AUTO (15 min)", r.take(150))
        UserLog.flush(applicationContext)
        Prefs.get(applicationContext).edit().putString("bg_last", "${System.currentTimeMillis()}|$r").apply()
        return Result.success()
    }
}
