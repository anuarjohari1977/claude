package com.claude.usbcdetector

import java.util.Locale

/**
 * RS232 console auto-login + config grab for MikroTik, Cisco, Huawei VRP and Brocade/Ruckus FastIron.
 * Works over any [Link]. No Android dependencies.
 */
class RouterConsole(
    private val link: Link,
    private val log: (String) -> Unit,
    private val stop: () -> Boolean
) {
    enum class Vendor(val label: String, val baud: Int) {
        AUTO("AUTO", 9600), MIKROTIK("MikroTik", 115200), CISCO("Cisco", 9600), HUAWEI("Huawei", 9600), BROCADE("Brocade", 9600)
    }

    data class Options(
        val vendor: Vendor, val user: String, val pass: String, val enablePass: String,
        val maskSecrets: Boolean = true, val extraCommands: List<String> = emptyList()
    )

    class Section(val command: String, val output: String)

    class Result(
        val vendor: Vendor, val hostname: String, val model: String, val version: String, val serial: String,
        val sections: List<Section>, val transcript: String, val problems: List<String>,
        val role: String = ""
    )

    class LoginFailed(msg: String) : Exception(msg)

    private val buf = StringBuilder()          // everything received (cleaned)
    private var mark = 0                       // start of the part not consumed yet

    // ------------------------------------------------------------ low level

    private fun send(s: String, echoLog: String? = s) {
        if (echoLog != null) log("» ${echoLog.trimEnd()}")
        link.write(s.toByteArray(Charsets.ISO_8859_1))
    }

    private val ansi = Regex("\u001B\\[[0-9;?]*[A-Za-z]|\u001B[()][A-Z0-9]|\u001B[=>78]|\u0007")

    /** Reads whatever arrives within [ms]; returns true if anything came. */
    private fun pump(ms: Int): Boolean {
        val b = ByteArray(2048)
        val n = link.read(b, ms)
        if (n <= 0) return false
        var s = String(b, 0, n, Charsets.ISO_8859_1)
        s = ansi.replace(s, "").replace("\u0000", "")
        // backspaces (used by --More-- erasers): drop the previous char
        if (s.indexOf('\b') >= 0) {
            for (c in s) if (c == '\b') { if (buf.length > mark) buf.setLength(buf.length - 1) } else buf.append(c)
        } else buf.append(s)
        return true
    }

    private fun pending() = buf.substring(mark)
    private fun lastLine(): String = pending().replace("\r\n", "\n").replace('\r', '\n').trimEnd(' ').substringAfterLast('\n')

    // ------------------------------------------------------------ prompt patterns

    private val pMikrotik = Regex("""\[[^\[\]\r\n]+@[^\[\]\r\n]+\]\s*(/[^>\r\n]*)?>\s*$""")
    private val pHuawei = Regex("""^(<[^<>\r\n]{1,64}>|\[[~*]?[^\[\]\r\n]{1,64}\])\s*$""")
    private val pCiscoLike = Regex("""^[A-Za-z0-9_.@\-()/: ]{1,64}[>#]\s*$""")
    private val more = Regex("""(--\s*More\s*--|----\s*More\s*----|-- MORE --|--More--, next page|Press any key to continue|<--- More --->|\(more\)|More: <space>)""", RegexOption.IGNORE_CASE)

    private fun promptKind(line: String): Vendor? = when {
        pMikrotik.containsMatchIn(line) -> Vendor.MIKROTIK
        pHuawei.matches(line.trim()) && !line.contains("--") -> Vendor.HUAWEI
        pCiscoLike.matches(line.trim()) && !more.containsMatchIn(line) && !line.trim().endsWith(":>") -> Vendor.CISCO
        else -> null
    }

    // ------------------------------------------------------------ login

    private var userSent = 0
    private var passSent = 0

    /** Wakes the console and logs in. Returns the vendor guess + prompt line. */
    fun login(o: Options, totalMs: Int = 60_000): Pair<Vendor, String> {
        val t0 = System.currentTimeMillis()
        var lastSend = 0L
        var wakes = 0
        var quiet = 0
        send("\r", "⏎ (wake)")
        while (System.currentTimeMillis() - t0 < totalMs) {
            if (stop()) throw InterruptedException("stopped")
            val got = pump(400)
            val line = lastLine()
            val tail = pending().takeLast(400)
            if (got) { quiet = 0 } else quiet++
            if (got && !pumpSettled()) continue
            val now = System.currentTimeMillis()
            when {
                Regex("""initial configuration dialog\?\s*\[yes/no\]""", RegexOption.IGNORE_CASE).containsMatchIn(tail) -> { consume(); send("no\r") }
                Regex("""terminate autoinstall\?\s*\[yes\]""", RegexOption.IGNORE_CASE).containsMatchIn(tail) -> { consume(); send("yes\r") }
                Regex("""Press RETURN to get started""", RegexOption.IGNORE_CASE).containsMatchIn(tail) -> { consume(); send("\r", "⏎") }
                Regex("""see the software license\?\s*\[Y/n\]""", RegexOption.IGNORE_CASE).containsMatchIn(tail) -> { consume(); send("n", "n (skip license)") }
                Regex("""(change the password|password needs to be changed|Change now)\S*\s*\?\s*\[Y/N\]""", RegexOption.IGNORE_CASE).containsMatchIn(tail) -> { consume(); send("N\r", "N (keep password)") }
                Regex("""new password""", RegexOption.IGNORE_CASE).containsMatchIn(line) -> throw LoginFailed("device wants a NEW password to be set (first boot / expired) – set it by hand once, then retry")
                Regex("""(Username|Login Name|User Name|login|User)\s*:\s*$""", RegexOption.IGNORE_CASE).containsMatchIn(line) -> {
                    if (userSent >= 3) throw LoginFailed("login rejected 3× – check username/password")
                    if (o.user.isEmpty()) throw LoginFailed("device asks for a username – fill in USER")
                    consume()
                    val u = if (o.vendor == Vendor.MIKROTIK || (o.vendor == Vendor.AUTO && tail.contains("MikroTik"))) o.user + "+ct" else o.user
                    send(u + "\r", u); userSent++
                }
                Regex("""Password\s*:\s*$""", RegexOption.IGNORE_CASE).containsMatchIn(line) -> {
                    if (passSent >= 3) throw LoginFailed("password rejected 3× – check password")
                    consume(); send(o.pass + "\r", "******"); passSent++
                }
                Regex("""(Login incorrect|Authentication failed|% Login invalid|Error: Local authentication is rejected|Error: Username or password error|Login failed)""", RegexOption.IGNORE_CASE).containsMatchIn(tail) && passSent >= 3 ->
                    throw LoginFailed("authentication failed")
                more.containsMatchIn(line) -> { consume(); send(" ", null) }
                promptKind(line) != null -> {
                    val k = promptKind(line)!!
                    log("✔ prompt: ${line.trim()}")
                    return k to line.trim()
                }
                quiet >= 3 && now - lastSend > 2500 -> {
                    if (wakes >= 6) throw LoginFailed("no prompt – check cable (RS232 needs a ROLLOVER/console cable for Cisco), baud rate, and that the console isn't used elsewhere. Received: " + pending().takeLast(120).replace(Regex("\\s+"), " "))
                    wakes++; lastSend = now
                    send("\r", "⏎ (wake $wakes)")
                }
            }
            if (got) lastSend = now
        }
        throw LoginFailed("timed out waiting for login/prompt")
    }

    private fun pumpSettled(): Boolean = !pump(120)   // wait for a short silence before deciding
    private fun consume() { mark = buf.length }

    // ------------------------------------------------------------ commands

    /** Sends [cmd] and collects output until a prompt returns. Handles --More--. */
    fun command(cmd: String, maxMs: Int = 240_000, idleMs: Int = 12_000): String {
        consume()
        send(cmd + "\r", cmd)
        val start = buf.length
        val t0 = System.currentTimeMillis()
        var lastData = t0
        while (true) {
            if (stop()) throw InterruptedException("stopped")
            val got = pump(300)
            val now = System.currentTimeMillis()
            if (got) lastData = now
            val line = lastLine()
            if (more.containsMatchIn(line)) {
                // remove the --More-- text itself and continue
                val idx = buf.lastIndexOf(line.trim()).coerceAtLeast(start)
                buf.setLength(idx)
                send(" ", null); continue
            }
            if (!got && promptKind(line) != null && now - t0 > 300) break
            if (now - lastData > idleMs) { log("  (no more data after ${idleMs / 1000}s)"); break }
            if (now - t0 > maxMs) { log("  (stopped after ${maxMs / 1000}s)"); break }
        }
        val raw = buf.substring(start)
        consume()
        return cleanOutput(raw, cmd)
    }

    private fun cleanOutput(raw: String, cmd: String): String {
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n').toMutableList()
        // drop the echoed command line and the final prompt
        if (lines.isNotEmpty() && lines.first().trim().let { it == cmd.trim() || it.endsWith(cmd.trim()) || it.isEmpty() }) lines.removeAt(0)
        while (lines.isNotEmpty() && (lines.last().isBlank() || promptKind(lines.last()) != null)) lines.removeAt(lines.size - 1)
        return lines.joinToString("\n") { it.trimEnd() }
    }

    // ------------------------------------------------------------ per vendor

    /** Commands for every device of a vendor. The config dump stays last. */
    fun commandsFor(v: Vendor): List<String> = when (v) {
        Vendor.MIKROTIK -> listOf(
            "/system identity print", "/system resource print", "/system routerboard print", "/system license print",
            "/system clock print", "/interface print detail without-paging", "/ip address print without-paging",
            "/ip route print without-paging", "/ip neighbor print without-paging", "/ip service print", "/user print",
            "/export hide-sensitive"
        )
        Vendor.CISCO -> listOf(
            "show version", "show inventory", "show ip interface brief", "show ip route", "show cdp neighbors",
            "show lldp neighbors", "show running-config"
        )
        Vendor.HUAWEI -> listOf(
            "display version", "display device", "display esn", "display interface brief",
            "display ip interface brief", "display ip routing-table", "display lldp neighbor brief", "display current-configuration"
        )
        Vendor.BROCADE -> listOf(
            "show version", "show chassis", "show interfaces brief", "show vlan", "show ip route", "show lag",
            "show lldp neighbors", "show running-config"
        )
        Vendor.AUTO -> emptyList()
    }

    /** Extra commands once we know whether it is a router or a switch. */
    fun extrasFor(v: Vendor, role: String): List<String> {
        val sw = role.contains("Switch")
        return when (v) {
            Vendor.MIKROTIK -> if (sw) listOf("/interface bridge print", "/interface bridge port print without-paging", "/interface bridge vlan print without-paging")
                               else listOf("/ip firewall nat print without-paging", "/ip firewall filter print without-paging", "/ip dhcp-server print")
            Vendor.CISCO -> if (sw) listOf("show vlan brief", "show interfaces status", "show interfaces trunk", "show spanning-tree summary", "show etherchannel summary")
                            else listOf("show ip nat statistics", "show ip ospf neighbor", "show standby brief", "show ip protocols")
            Vendor.HUAWEI -> if (sw) listOf("display vlan", "display stp brief", "display eth-trunk")
                             else listOf("display nat outbound", "display ospf peer brief", "display vrrp brief")
            else -> emptyList()
        }
    }

    /** Router / Switch / Layer 3 Switch, from the model name and what is configured. */
    fun roleOf(v: Vendor, model: String, all: String, prompt: String): String {
        val m = model.uppercase()
        fun has(r: String) = Regex(r, setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)).containsMatchIn(all)
        return when (v) {
            Vendor.MIKROTIK -> if (Regex("^(CRS|CSS|NETPOWER)").containsMatchIn(m)) "Switch" else "Router"
            Vendor.HUAWEI -> when {
                Regex("""^(AR|NE|CX|NETENGINE|ME\d)""").containsMatchIn(m) || has("""^\s*Huawei\s+\S+\s+Router\s+uptime""") -> "Router"
                Regex("""^(S\d|CE\d|CLOUDENGINE|E\d)""").containsMatchIn(m) || has("Routing Switch|Switch uptime") ->
                    if (has("""^interface Vlanif\d+\s*$[\s\S]{0,200}?^\s*ip address""")) "Layer 3 Switch" else "Switch"
                else -> "Router"
            }
            Vendor.CISCO -> {
                val sw = Regex("""WS-C|C9[2-6]00|C1000|IE-\d|CBS\d|SG\d|N\dK|NEXUS|C2960|C3560|C3650|C3750|C3850""").containsMatchIn(m)
                val rt = Regex("""ISR|ASR|C8[0-9]00|C11[0-9][0-9]|CISCO\d{4}|^IR\d""").containsMatchIn(m)
                when {
                    // SVIs with an IP are normal for management on layer 2 switches – only "ip routing" makes it layer 3
                    sw && has("^ip routing") -> "Layer 3 Switch"
                    sw -> "Switch"
                    rt -> "Router"
                    has("^switchport|show interfaces status") -> "Switch"
                    else -> "Router"
                }
            }
            Vendor.BROCADE -> if (prompt.contains("Router") || has("router-interface ve|^ip route ")) "Layer 3 Switch" else "Switch"
            Vendor.AUTO -> ""
        }
    }

    /** The whole job: login → identify → disable paging → enable → run commands → logout. */
    fun grab(o: Options, progress: (Int, Int, String) -> Unit = { _, _, _ -> }): Result {
        val problems = ArrayList<String>()
        var (kind, prompt) = login(o)
        var vendor = o.vendor
        val banner = buf.toString()
        if (vendor == Vendor.AUTO) {
            vendor = when (kind) {
                Vendor.MIKROTIK -> Vendor.MIKROTIK
                Vendor.HUAWEI -> Vendor.HUAWEI
                else -> if (Regex("Brocade|Ruckus|FastIron|ICX|Login Name", RegexOption.IGNORE_CASE).containsMatchIn(banner) || prompt.contains("@")) Vendor.BROCADE else {
                    val ver = command("show version", 60_000, 8_000)
                    when {
                        Regex("Brocade|Ruckus|FastIron|ICX|Foundry", RegexOption.IGNORE_CASE).containsMatchIn(ver) -> Vendor.BROCADE
                        Regex("Cisco", RegexOption.IGNORE_CASE).containsMatchIn(ver) -> Vendor.CISCO
                        Regex("Huawei|VRP", RegexOption.IGNORE_CASE).containsMatchIn(ver) -> Vendor.HUAWEI
                        else -> Vendor.CISCO
                    }
                }
            }
            log("✔ detected: ${vendor.label}")
        }
        // privileged mode + no paging
        when (vendor) {
            Vendor.CISCO, Vendor.BROCADE -> {
                if (lastPromptOf(prompt).endsWith(">")) prompt = enable(o, problems) ?: prompt
                command(if (vendor == Vendor.CISCO) "terminal length 0" else "skip-page-display", 15_000, 5_000)
                if (vendor == Vendor.CISCO) command("terminal width 0", 10_000, 4_000)
            }
            Vendor.HUAWEI -> command("screen-length 0 temporary", 15_000, 5_000)
            else -> {}
        }
        val cmds = ArrayList(commandsFor(vendor) + o.extraCommands)
        val sections = ArrayList<Section>()
        var i = 0
        while (i < cmds.size) {
            val c = cmds[i]
            progress(i, cmds.size, c)
            var out = command(c)
            if (Regex("""^\s*(% Invalid input|% Unrecognized command|Error: Unrecognized command|Invalid input ->|bad command name|syntax error|expected end of command)""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)).containsMatchIn(out.take(400)))
                out = "(command not supported on this model)\n$out"
            if (o.maskSecrets) out = maskSecrets(out)
            sections += Section(c, out)
            if (i == 0) {
                // first command is "show/display version" – now we know the model, so add router- or switch-specific commands
                val early = roleOf(vendor, identify(vendor, out, prompt)[1], out, prompt)
                val extra = extrasFor(vendor, early)
                if (extra.isNotEmpty()) { log("✔ looks like a $early – adding ${extra.size} commands"); cmds.addAll(cmds.size - 1, extra) }
            }
            i++
        }
        progress(cmds.size, cmds.size, "done")
        try { send(when (vendor) { Vendor.MIKROTIK -> "/quit\r"; Vendor.HUAWEI -> "quit\r"; else -> "exit\r" }, "logout"); pump(500) } catch (e: Exception) {}
        val all = sections.joinToString("\n") { it.output }
        val info = identify(vendor, all, prompt)
        return Result(vendor, info[0], info[1], info[2], info[3], sections, buf.toString(), problems, roleOf(vendor, info[1], all, prompt))
    }

    private fun lastPromptOf(p: String) = p.trim()

    private fun enable(o: Options, problems: MutableList<String>): String? {
        consume(); send("enable\r", "enable")
        val t0 = System.currentTimeMillis()
        var tries = 0
        while (System.currentTimeMillis() - t0 < 15_000) {
            pump(300)
            val line = lastLine()
            if (Regex("""Password\s*:\s*$""", RegexOption.IGNORE_CASE).containsMatchIn(line)) {
                if (tries++ >= 2) break
                consume(); send((o.enablePass.ifEmpty { o.pass }) + "\r", "******")
            } else if (promptKind(line) != null && pumpSettled()) {
                if (line.trim().endsWith("#")) { log("✔ privileged mode"); return line.trim() }
                if (tries > 0 || System.currentTimeMillis() - t0 > 2000) break
            }
        }
        problems += "enable failed – output may be limited (check ENABLE password)"
        log("⚠ enable failed – continuing in user mode")
        // flush any remaining Password: prompt
        send("\r", null); pump(800); consume()
        return null
    }

    /** hostname, model, version, serial */
    fun identify(v: Vendor, all: String, prompt: String): List<String> {
        fun f(vararg rs: String): String {
            for (r in rs) Regex(r, setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)).find(all)?.let { return it.groupValues[1].trim() }
            return ""
        }
        val hostFromPrompt = prompt.trim().removePrefix("<").removePrefix("[").removePrefix("~").removePrefix("*")
            .substringAfter('@').substringBefore(']').substringBefore('>').substringBefore('#').substringBefore('(').trim()
        return when (v) {
            Vendor.MIKROTIK -> listOf(
                f("""^\s*name:\s*(.+)$""").ifEmpty { hostFromPrompt },
                f("""^\s*board-name:\s*(.+)$""", """^\s*model:\s*(.+)$"""),
                f("""^\s*version:\s*(.+)$""", """current-firmware:\s*(\S+)"""),
                f("""^\s*serial-number:\s*(\S+)"""))
            Vendor.CISCO -> listOf(
                f("""^hostname\s+(\S+)""").ifEmpty { hostFromPrompt },
                f("""^[Cc]isco\s+(\S+)\s.*(?:processor|bytes of memory)""", """PID:\s*(\S+)"""),
                f("""Version\s+([^\s,]+)"""),
                f("""System serial number\s*:\s*(\S+)""", """Processor board ID\s+(\S+)""", """SN:\s*(\S+)"""))
            Vendor.HUAWEI -> listOf(
                f("""^\s*sysname\s+(\S+)""").ifEmpty { hostFromPrompt },
                f("""^\s*(?:HUAWEI|Quidway)\s+(\S+)\s+(?:uptime|Routing Switch|Router|Switch)""", """^\s*(S\d{4}\S*|AR\d+\S*|CE\d+\S*|NE\d+\S*)\b"""),
                f("""VRP \(R\) software,\s*Version\s+(.+?)\s*$"""),
                f("""ESN of [^:]*:\s*(\S+)""", """^\s*ESN\s*:\s*(\S+)""", """Equipment SN\s*:\s*(\S+)"""))
            Vendor.BROCADE -> listOf(
                f("""^hostname\s+(\S+)""").ifEmpty { hostFromPrompt },
                f("""HW:\s*(.+?)\s*$"""),
                f("""SW:\s*Version\s+(\S+)""", """Version\s+(\S+)"""),
                f("""Serial\s*#?\s*:\s*(\S+)"""))
            Vendor.AUTO -> listOf(hostFromPrompt, "", "", "")
        }
    }

    companion object {
        private val secretRx = Regex(
            """(?i)\b(password|secret|community|key-string|passphrase|psk|pre-shared-key|wpa-psk|authentication-key|super-user-password|md5|sha)\b((?:\s+(?:\d{1,2}|cipher|irreversible-cipher|simple|plain|ascii|hex|encrypted|read|write|ro|rw|0|7|8))*)\s+(\S+)""")
        private val keyRx = Regex("""(?i)\b((?:tacacs-server|radius-server|server|ntp authentication-key \d+ md5|key)\s+(?:\S+\s+)?key)\s+(?:(\d)\s+)?(\S+)""")

        fun maskSecrets(text: String): String = text.lines().joinToString("\n") { line ->
            var l = secretRx.replace(line) { m ->
                val kw = m.groupValues[1]; val mods = m.groupValues[2]; val v = m.groupValues[3]
                if (v.startsWith("<") || v.equals("encryption", true) || v.startsWith("-")) m.value else "$kw$mods <hidden>"
            }
            l = keyRx.replace(l) { m -> m.groupValues[1] + (if (m.groupValues[2].isNotEmpty()) " " + m.groupValues[2] else "") + " <hidden>" }
            l
        }

        fun safeName(s: String) = s.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_').ifEmpty { "device" }
        fun stamp(): String = java.text.SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(java.util.Date())
    }
}
