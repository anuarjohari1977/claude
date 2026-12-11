package com.claude.usbcdetector

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

/** Tab: chat with Maya (Claude) about networking, the tablet, or anything else. */
class MayaPage(private val act: Activity, private val host: Host) {

    private val prefs = act.prefs()
    private val history = mutableListOf<MayaClient.Turn>()
    private var model = prefs.getString("maya_model", MayaClient.MODELS[0].first)!!
    private var shareStatus = prefs.getBoolean("maya_share", true)
    private val memory = MayaMemory(
        { prefs.getString("maya_mem_link", MayaMemory.DEFAULT_LINK) ?: MayaMemory.DEFAULT_LINK },
        { prefs.getString("maya_mem_pass", "") ?: "" }
    )
    @Volatile private var client: MayaClient? = null

    private val root = act.vCol()
    val view: View get() = root

    private val messages = act.vCol().apply { setPadding(act.dp(4), act.dp(8), act.dp(4), act.dp(8)) }
    private val scroll = ScrollView(act).apply {
        background = act.panel(0xFF020905.toInt(), Neo.NEON_DIM, 16)
        isFillViewport = true
        addView(messages)
    }
    private val input = act.neoInput("Ask Maya anything…").apply {
        isSingleLine = false
        maxLines = 5
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_ACTION_SEND
    }
    private val sendBtn = act.neoButton("SEND", primary = true) { send() }
    private val info = act.neoText("", 9f, Neo.MUTED)
    private val menuBtn: TextView = act.neoButton("☰ MENU") { showMenu() }

    init {
        val top = act.hRow()
        top.addView(act.neoText("◢ MAYA", 12f, Neo.NEON, bold = true, glow = true), act.lp(wrap(), wrap(), r = 8))
        top.addView(info, act.lp(0, wrap(), 1f, r = 6))
        top.addView(menuBtn, act.lp(wrap(), wrap()))
        root.addView(top, act.lp(match(), wrap()))

        root.addView(scroll, act.lp(match(), 0, 1f, t = 6))

        val bottom = act.hRow(Gravity.BOTTOM)
        input.textSize = 12f
        bottom.addView(input, act.lp(0, wrap(), 1f, r = 6))
        compact(sendBtn)
        bottom.addView(sendBtn)
        root.addView(bottom, act.lp(match(), wrap(), t = 6))

        refreshButtons()
        // Fresh chat every time the app starts: old conversation is not kept after the app is closed
        prefs.edit().remove("maya_history").apply()
        greet()
        loadMemory()
    }

    private fun compact(b: TextView) {
        b.minHeight = act.dp(34)
    }

    /** One menu instead of many buttons. */
    private fun showMenu() {
        val m = android.widget.PopupMenu(act, menuBtn)
        m.menu.add(0, 1, 0, "New chat")
        m.menu.add(0, 2, 1, if (shareStatus) "✓ Share tablet status" else "   Share tablet status")
        MayaClient.MODELS.forEachIndexed { i, (id, name) ->
            m.menu.add(0, 10 + i, 2 + i, (if (id == model) "● " else "○ ") + "Model: $name")
        }
        m.menu.add(0, 3, 10, if (apiKey().isEmpty()) "Set API key…" else "Change API key…")
        m.menu.add(0, 4, 11, "Copy whole chat")
        m.menu.add(0, 5, 12, "🧠 Memory (${memory.size})…")
        m.menu.add(0, 6, 13, "🧠 Memory box link…")
        m.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> newChat()
                2 -> { shareStatus = !shareStatus; prefs.edit().putBoolean("maya_share", shareStatus).apply() }
                3 -> editKey()
                4 -> {
                    val text = history.joinToString("\n\n") { (if (it.role == "user") "You: " else "Maya: ") + it.text }
                    (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Maya chat", text))
                    host.toast("Chat copied")
                }
                5 -> showMemory()
                6 -> memoryLink()
                in 10..19 -> {
                    model = MayaClient.MODELS[item.itemId - 10].first
                    prefs.edit().putString("maya_model", model).apply()
                }
            }
            refreshButtons(); true
        }
        m.show()
    }

    // ------------------------------------------------------------ chat

    private fun greet() {
        bubble("maya", if (apiKey().isEmpty())
            "Assalamualaikum Abang 👋 Saya Maya. Untuk bersembang, buka ☰ MENU › Set API key dan tampal Claude API key (dari console.anthropic.com → API keys)."
        else "Assalamualaikum Abang 👋 Saya Maya. Abang nak saya bantu apa hari ni? Rangkaian, SSH, VNC, scan, Linux – atau apa saja.")
    }

    // ------------------------------------------------------------ long-term memory (in the box)

    private fun loadMemory() {
        thread(name = "maya-memory") {
            memory.load()
            act.runOnUiThread { refreshButtons() }
        }
    }

    private fun saveMemory() {
        thread(name = "maya-memory-save") {
            val err = memory.save()
            act.runOnUiThread { refreshButtons(); if (err != null) host.toast("Maya memory not saved: $err") }
        }
    }

    private fun showMemory() {
        val list = memory.all()
        val box = android.widget.EditText(act).apply {
            setText(list.joinToString("\n"))
            hint = "One fact per line"
            minLines = 6; maxLines = 14; textSize = 13f
        }
        val col = act.vCol().apply { setPadding(act.dp(20), act.dp(8), act.dp(20), 0); addView(box) }
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Maya's memory · ${memory.status}")
            .setMessage("Saved as ${MayaMemory.FILE} in your box. Edit freely – one fact per line.")
            .setView(col)
            .setPositiveButton("Save") { _, _ -> memory.replaceAll(box.text.toString().lines()); saveMemory() }
            .setNeutralButton("Reload") { _, _ -> loadMemory() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun memoryLink() {
        val link = EditText(act).apply { hint = MayaMemory.DEFAULT_LINK; setText(prefs.getString("maya_mem_link", MayaMemory.DEFAULT_LINK)) }
        val pass = EditText(act).apply {
            hint = "share password (if any)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("maya_mem_pass", ""))
        }
        val col = act.vCol().apply { setPadding(act.dp(20), act.dp(8), act.dp(20), 0); addView(link); addView(pass) }
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Maya memory box")
            .setMessage("A Nextcloud/ownCloud share that allows upload and editing.")
            .setView(col)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("maya_mem_link", link.text.toString().trim()).putString("maya_mem_pass", pass.text.toString()).apply()
                loadMemory()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun send() {
        if (client != null) { client?.stop(); return }
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        val key = apiKey()
        if (key.isEmpty()) { editKey(); return }
        input.setText("")
        history += MayaClient.Turn("user", text)
        bubble("user", text)
        val reply = bubble("maya", "▍")
        val c = MayaClient(key, model)
        client = c
        refreshButtons()
        val system = systemPrompt()
        val turns = history.takeLast(30).toList()
        thread(name = "maya") {
            val sb = StringBuilder()
            var error: String? = null
            try {
                c.ask(system, turns) { piece ->
                    sb.append(piece)
                    val now = sb.toString()
                    act.runOnUiThread { reply.text = MayaMemory.visible(now) + "▍"; scrollDown() }
                }
            } catch (e: Exception) {
                error = e.message ?: "Could not reach Claude"
            }
            act.runOnUiThread {
                client = null
                val answer = sb.toString()
                if (answer.isNotEmpty()) {
                    val shown = MayaMemory.visible(answer)
                    val changes = memory.apply(answer)
                    reply.text = if (changes.isEmpty()) shown else shown + "\n\n" + changes.joinToString("\n")
                    history += MayaClient.Turn("assistant", shown)
                    if (changes.isNotEmpty()) saveMemory()
                    save()
                } else {
                    reply.text = "⚠ ${error ?: "No answer"}"
                    reply.setTextColor(Neo.AMBER)
                    history.removeAt(history.size - 1) // let the user try again
                }
                refreshButtons()
                scrollDown()
            }
        }
    }

    private fun systemPrompt(): String = buildString {
        append("You are Maya, the friendly assistant built into Anuar-TUNNEL, an Android tablet app made for Anuar Johari. ")
        append("The app has tabs: DETECT (USB-C serial and network devices), TERMINAL (Android shell, Alpine Linux via proot with apk, SSH shell, serial console), ")
        append("TUNNEL (SSH tunnel with SOCKS5 127.0.0.1:1080, HTTP proxy 127.0.0.1:8118 and -L port forwards), VNC (remote desktop, optionally through the tunnel), ")
        append("SCAN (nmap-style TCP connect scan, host discovery, lookup, traceroute), PACKETS (Wireshark-style capture through PCAPdroid, open/save .pcap), and BROWSER. ")
        append("Android blocks apps from raw sockets and netlink, so the app uses workarounds; the tablet is not rooted. ")
        append("Answer clearly and practically, in the same language the user writes in (often Malay or English). Keep answers short unless asked for detail; ")
        append("give exact commands when useful. Only help with networks and devices the user owns or is allowed to test. ")
        append("Always address the user as \"Abang\". Reply in Malay unless he writes in English. ")
        append("Begin your first reply in a conversation with \"Assalamualaikum Abang\".")
        append(memory.promptSection())
        if (shareStatus) {
            append("\n\nCurrent status of the tablet (shared by the user):\n")
            append(host.statusSummary())
        }
    }

    private fun bubble(who: String, text: String): TextView {
        val mine = who == "user"
        val tv = act.neoText(text, 12.5f, if (mine) Neo.TEXT else 0xFFB9F8D6.toInt()).apply {
            setTextIsSelectable(true)
            setLineSpacing(0f, 1.2f)
            typeface = if (mine) Neo.MONO else android.graphics.Typeface.DEFAULT
            background = act.panel(if (mine) Neo.PANEL_HI else Neo.BG_2, if (mine) Neo.LINE else Neo.NEON_DIM, 10)
            setPadding(act.dp(8), act.dp(6), act.dp(8), act.dp(6))
            setOnLongClickListener {
                (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Maya", this.text))
                host.toast("Copied"); true
            }
        }
        val label = act.label(if (mine) "YOU" else "MAYA").apply { setTextColor(if (mine) Neo.MUTED else Neo.NEON) }
        val box = act.vCol().apply {
            gravity = if (mine) Gravity.END else Gravity.START
            addView(label, act.lp(wrap(), wrap(), b = 3))
            addView(tv, LinearLayout.LayoutParams(wrap(), wrap()))
        }
        messages.addView(box, LinearLayout.LayoutParams(match(), wrap()).apply {
            bottomMargin = act.dp(10)
            if (mine) leftMargin = act.dp(24) else rightMargin = act.dp(12)
        })
        scrollDown()
        return tv
    }

    private fun scrollDown() { scroll.post { scroll.scrollTo(0, messages.bottom) } }

    private fun newChat() {
        client?.stop()
        history.clear(); messages.removeAllViews(); save(); greet()
    }

    // ------------------------------------------------------------ settings

    private fun apiKey(): String = prefs.getString("maya_key", "") ?: ""

    private fun editKey() {
        val box = EditText(act).apply {
            hint = "sk-ant-…"
            setText(apiKey())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val col = act.vCol().apply { setPadding(act.dp(20), act.dp(8), act.dp(20), 0); addView(box) }
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Claude API key")
            .setMessage("Create one at console.anthropic.com → API keys. It's saved only on this tablet. Usage is billed to your Anthropic account.")
            .setView(col)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit().putString("maya_key", box.text.toString().trim()).apply()
                refreshButtons()
                if (history.isEmpty()) { messages.removeAllViews(); greet() }
            }
            .setNeutralButton("Remove") { _, _ -> prefs.edit().remove("maya_key").apply(); refreshButtons() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickModel() {
        val names = MayaClient.MODELS.map { it.second }.toTypedArray()
        AlertDialog.Builder(act, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Maya's brain")
            .setItems(names) { _, i ->
                model = MayaClient.MODELS[i].first
                prefs.edit().putString("maya_model", model).apply()
                refreshButtons()
            }.show()
    }

    private fun refreshButtons() {
        val name = MayaClient.MODELS.firstOrNull { it.first == model }?.second ?: model
        info.text = if (apiKey().isEmpty()) "no API key – open MENU" else "$name${if (shareStatus) " · status on" else ""} · 🧠 ${if (memory.loaded) memory.size.toString() else "…"}"
        info.setTextColor(if (apiKey().isEmpty()) Neo.AMBER else Neo.MUTED)
        sendBtn.text = if (client != null) "STOP" else "SEND"
    }

    /** Called when the app is closed: wipe the conversation. */
    fun clearOnClose() {
        client?.stop()
        history.clear()
        prefs.edit().remove("maya_history").apply()
    }

    /** Chat lives in memory only – nothing is written to the tablet. */
    private fun save() {}

}
