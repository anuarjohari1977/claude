package com.anuar.isdsync

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/** Log masuk, pendaftaran dan peranan pengguna. */
object Auth {

    val ROLES = linkedMapOf(
        "ROOT" to "Root", "ADMIN_A" to "Admin-A", "ADMIN_B" to "Admin-B",
        "PERAK" to "Perak", "PUTRAJAYA" to "Putrajaya", "MELAKA" to "Melaka", "NSEMBILAN" to "Negeri Sembilan"
    )
    val ROLE_STATE = mapOf("PERAK" to "Perak", "PUTRAJAYA" to "Putrajaya", "MELAKA" to "Melaka", "NSEMBILAN" to "Negeri Sembilan")
    val ZONES = mapOf("3" to listOf("Perak", "Putrajaya"), "5" to listOf("Melaka", "Negeri Sembilan"))

    fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }

    fun norm(phone: String) = phone.filter { it.isDigit() }

    private fun sp(c: Context) = c.getSharedPreferences("session", Context.MODE_PRIVATE)

    fun session(c: Context): JSONObject? = sp(c).getString("user", null)?.let { try { JSONObject(it) } catch (_: Exception) { null } }

    private fun saveSession(c: Context, u: JSONObject) {
        val s = JSONObject(u.toString()); s.remove("hash"); s.remove("salt")
        sp(c).edit().putString("user", s.toString()).apply()
    }

    fun logout(c: Context) = sp(c).edit().remove("user").apply()

    fun role(s: JSONObject?) = s?.optString("role") ?: ""
    fun isRootOrA(s: JSONObject?) = role(s) == "ROOT" || role(s) == "ADMIN_A"
    fun isRoot(s: JSONObject?) = role(s) == "ROOT"

    /** Senarai negeri yang boleh dilihat (null = semua). */
    fun states(s: JSONObject?): List<String>? = when (role(s)) {
        "ROOT", "ADMIN_A" -> null
        "ADMIN_B" -> ZONES[s?.optString("zone")] ?: emptyList()
        else -> ROLE_STATE[role(s)]?.let { listOf(it) } ?: emptyList()
    }

    fun districts(s: JSONObject?): List<String> {
        val a = s?.optJSONArray("districts") ?: return emptyList()
        return (0 until a.length()).map { a.getString(it).trim() }.filter { it.isNotEmpty() }
    }

    /** Adakah tiket ini dalam skop pengguna? */
    fun canSee(s: JSONObject?, negeri: String, daerah: String, subject: String): Boolean {
        val st = states(s) ?: return true
        if (negeri !in st) return false
        val d = districts(s)
        if (d.isEmpty() || role(s) == "ADMIN_B") return true
        val hay = ("$daerah $subject").lowercase()
        return d.any { hay.contains(it.lowercase()) }
    }

    private fun newSalt() = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /** null = tiada sambungan; true = sudah ada root; false = perlu persediaan root. */
    fun hasRoot(c: Context): Boolean? {
        val (doc, _, online) = Cloud.getJson(c, Cloud.USERS)
        if (!online && doc == null) return null
        val us = doc?.optJSONObject("users") ?: return false
        return us.keys().asSequence().any { us.optJSONObject(it)?.optString("role") == "ROOT" }
    }

    /** Persediaan kali pertama: cipta akaun root (hanya jika belum wujud). */
    fun setupRoot(c: Context, name: String, phone: String, pin: String): String? {
        val p = norm(phone)
        if (name.isBlank() || p.length < 9) return "Isi nama dan no. telefon yang sah"
        if (pin.length !in 4..6 || !pin.all { it.isDigit() }) return "PIN mesti 4-6 digit"
        var err: String? = null
        return try {
            val d = Cloud.mutate(c, Cloud.USERS) { d ->
                val us = d.optJSONObject("users") ?: JSONObject().also { d.put("users", it) }
                if (us.keys().asSequence().any { us.optJSONObject(it)?.optString("role") == "ROOT" }) { err = "Root sudah wujud"; return@mutate }
                val salt = newSalt()
                us.put(p, JSONObject().put("phone", p).put("name", name.trim()).put("agency", "FHSB")
                    .put("role", "ROOT").put("master", true).put("active", true).put("salt", salt).put("hash", sha("$salt:$pin"))
                    .put("created", System.currentTimeMillis()))
            }
            if (err == null) saveSession(c, d.getJSONObject("users").getJSONObject(p))
            err
        } catch (e: Exception) { "Gagal: ${e.message}" }
    }

    /** Pulangkan null jika berjaya, atau mesej ralat. */
    fun login(c: Context, phone: String, pin: String): String? {
        val p = norm(phone)
        if (p.isEmpty() || pin.isEmpty()) return "Isi no. telefon dan PIN"
        val (doc, _, online) = Cloud.getJson(c, Cloud.USERS)
        if (!online && doc == null) return "Tiada sambungan ke Box (${Cloud.lastError}). Semak internet / Sambungan Box."
        val users = doc?.optJSONObject("users")
        val hasRoot = users?.keys()?.asSequence()?.any { users?.optJSONObject(it)?.optString("role") == "ROOT" } ?: false
        val u = users?.optJSONObject(p)
        if (u == null) {
            // Kali pertama: belum ada Root di Box → log masuk pertama menjadi Master Root
            if (online && !hasRoot) return setupRoot(c, "Master Root", p, pin)
            return "No. telefon belum didaftarkan"
        }
        if (sha(u.optString("salt") + ":" + pin) != u.optString("hash")) return "PIN salah"
        if (!u.optBoolean("active")) return "Akaun belum diaktifkan oleh root"
        saveSession(c, u); return null
    }

    fun register(c: Context, name: String, phone: String, agency: String, note: String, want: String, pin: String): String? {
        val p = norm(phone)
        if (name.isBlank() || p.length < 9) return "Isi nama dan no. telefon yang sah"
        if (pin.length !in 4..6 || !pin.all { it.isDigit() }) return "PIN mesti 4-6 digit"
        return try {
            var exists = false
            Cloud.mutate(c, Cloud.USERS) { d ->
                val us = d.optJSONObject("users") ?: JSONObject().also { d.put("users", it) }
                if (us.has(p)) { exists = true; return@mutate }
                val salt = newSalt()
                us.put(p, JSONObject().put("phone", p).put("name", name.trim()).put("agency", agency.trim())
                    .put("note", note.trim()).put("want", want).put("role", "").put("active", false)
                    .put("salt", salt).put("hash", sha("$salt:$pin")).put("created", System.currentTimeMillis()))
            }
            if (exists) "No. telefon sudah didaftarkan" else null
        } catch (e: Exception) { "Gagal hantar: ${e.message}" }
    }

    /** Segarkan sesi dari Box. False jika akaun telah dinyahaktif / dipadam. */
    fun refresh(c: Context): Boolean {
        val s = session(c) ?: return false
        val (doc, _, online) = Cloud.getJson(c, Cloud.USERS)
        if (!online || doc == null) return true
        val u = doc.optJSONObject("users")?.optJSONObject(s.optString("phone"))
        if (u == null || !u.optBoolean("active")) { logout(c); return false }
        saveSession(c, u); return true
    }

    fun changePin(c: Context, old: String, new: String): String? {
        val s = session(c) ?: return "Tiada sesi"
        if (new.length !in 4..6 || !new.all { it.isDigit() }) return "PIN baharu mesti 4-6 digit"
        val phone = s.optString("phone")
        var err: String? = null
        return try {
            Cloud.mutate(c, Cloud.USERS) { d ->
                val us = d.optJSONObject("users") ?: JSONObject().also { d.put("users", it) }
                val u = us.optJSONObject(phone) ?: run { err = "Pengguna tiada"; return@mutate }
                if (sha(u.optString("salt") + ":" + old) != u.optString("hash")) { err = "PIN lama salah"; return@mutate }
                val salt = newSalt()
                u.put("salt", salt).put("hash", sha("$salt:$new"))
            }
            err
        } catch (e: Exception) { e.message }
    }

    /** Tukar nama paparan sendiri. */
    fun rename(c: Context, name: String): String? {
        val s = session(c) ?: return "Tiada sesi"
        if (name.isBlank()) return "Nama kosong"
        var err: String? = null
        return try {
            val d = Cloud.mutate(c, Cloud.USERS) { d ->
                val u = d.optJSONObject("users")?.optJSONObject(s.optString("phone")) ?: run { err = "Pengguna tiada"; return@mutate }
                u.put("name", name.trim())
            }
            if (err == null) d.optJSONObject("users")?.optJSONObject(s.optString("phone"))?.let { saveSession(c, it) }
            err
        } catch (e: Exception) { e.message }
    }

    /** Adakah pengguna semasa Master Root? */
    fun isMaster(c: Context): Boolean = try {
        val s = session(c); val us = Cloud.getJson(c, Cloud.USERS).first?.optJSONObject("users")
        s != null && us != null && role(s) == "ROOT" && masterPhone(us) == s.optString("phone")
    } catch (_: Exception) { false }

    /** Master Root: ditanda "master", atau Root yang paling awal didaftarkan. */
    fun masterPhone(us: JSONObject): String? {
        var best: String? = null; var t = Long.MAX_VALUE
        us.keys().forEach { k -> val u = us.optJSONObject(k) ?: return@forEach
            if (u.optString("role") != "ROOT") return@forEach
            if (u.optBoolean("master")) return k
            if (u.optLong("created", Long.MAX_VALUE) < t) { t = u.optLong("created", Long.MAX_VALUE); best = k } }
        return best
    }

    /** Tindakan pengurusan pengguna (root: semua; Admin-A: daerah sahaja). */
    fun userAction(c: Context, a: JSONObject): String? {
        val me = session(c)
        if (!isRootOrA(me)) return "Tiada kebenaran"
        val target = norm(a.optString("phone"))
        var err: String? = null
        return try {
            Cloud.mutate(c, Cloud.USERS) { d ->
                val us = d.optJSONObject("users") ?: JSONObject().also { d.put("users", it) }
                val u = us.optJSONObject(target) ?: run { err = "Pengguna tiada"; return@mutate }
                if (target == masterPhone(us) && a.optString("op") != "districts") { err = "Master Root tidak boleh diubah"; return@mutate }
                if (u.optString("role") == "ROOT" && !isRoot(me)) { err = "Hanya Root boleh ubah akaun Root"; return@mutate }
                when (a.optString("op")) {
                    "districts" -> u.put("districts", a.optJSONArray("districts") ?: JSONArray())
                    "save" -> {
                        if (!isRoot(me)) { err = "Hanya root boleh ubah peranan / aktifkan"; return@mutate }
                        u.put("role", a.optString("role")).put("zone", a.optString("zone"))
                            .put("active", a.optBoolean("active"))
                            .put("districts", a.optJSONArray("districts") ?: JSONArray())
                        if (a.optBoolean("active") && !u.has("approvedBy")) u.put("approvedBy", me?.optString("name"))
                    }
                    "delete" -> { if (!isRoot(me)) { err = "Hanya root"; return@mutate }; us.remove(target) }
                    "resetpin" -> {
                        if (!isRoot(me)) { err = "Hanya root"; return@mutate }
                        val pin = a.optString("pin")
                        if (pin.length !in 4..6) { err = "PIN 4-6 digit"; return@mutate }
                        val salt = newSalt()
                        u.put("salt", salt).put("hash", sha("$salt:$pin"))
                    }
                }
            }
            err
        } catch (e: Exception) { e.message }
    }

    /** Senarai pengguna tanpa cincang PIN (untuk root / Admin-A). */
    fun listUsers(c: Context): JSONArray {
        val out = JSONArray()
        val us = Cloud.getJson(c, Cloud.USERS).first?.optJSONObject("users") ?: return out
        val master = masterPhone(us)
        us.keys().forEach { k ->
            val u = JSONObject(us.getJSONObject(k).toString()); u.remove("hash"); u.remove("salt")
            u.put("master", k == master); out.put(u)
        }
        return out
    }
}
