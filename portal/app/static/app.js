/* AnuarJohari_TestLAB Portal — antara muka web */
(() => {
  "use strict";
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const store = {
    get(k, d) { try { const v = localStorage.getItem("testlab." + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
    set(k, v) { try { localStorage.setItem("testlab." + k, JSON.stringify(v)); } catch { /* abaikan */ } },
  };

  const S = {
    status: null, files: [], current: null, dirty: false, currentDir: "",
    open: new Set(store.get("openDirs", [])), running: false,
    engine: "mysql", dbSel: { mysql: null, postgres: null }, lastRunId: null,
  };

  // ------------------------------------------------------------ helpers
  function toast(msg, kind = "") {
    const el = document.createElement("div");
    el.className = "toast " + kind;
    el.textContent = msg;
    $("#toasts").appendChild(el);
    setTimeout(() => el.remove(), kind === "bad" ? 9000 : 4500);
  }
  async function api(method, url, body, isForm) {
    const opt = { method, headers: {} };
    if (body !== undefined) {
      if (isForm) opt.body = body;
      else { opt.body = JSON.stringify(body); opt.headers["Content-Type"] = "application/json"; }
    }
    const r = await fetch(url, opt);
    if (r.status === 401) { location.href = "/login"; throw new Error("Sila log masuk"); }
    const ct = r.headers.get("content-type") || "";
    const data = ct.includes("json") ? await r.json() : await r.text();
    if (!r.ok) throw new Error((data && data.detail) || data || r.statusText);
    return data;
  }
  const kindOf = (p) => ({ py: "python", php: "php", sql: "sql", html: "html", htm: "html" }[(p.split(".").pop() || "").toLowerCase()] || "other");
  const fmtSize = (n) => n < 1024 ? n + " B" : n < 1048576 ? (n / 1024).toFixed(1) + " KB" : (n / 1048576).toFixed(1) + " MB";
  const fmtTime = (ts) => new Date(ts * 1000).toLocaleString("ms-MY", { dateStyle: "short", timeStyle: "medium" });
  const dirOf = (p) => p.includes("/") ? p.slice(0, p.lastIndexOf("/")) : "";
  const L = () => (S.status && S.status.storage && S.status.storage.label) || "storan";

  // ------------------------------------------------------------ editor
  const editor = CodeMirror($("#editorWrap"), {
    theme: "material-darker", lineNumbers: true, matchBrackets: true, styleActiveLine: true,
    indentUnit: 4, tabSize: 4, lineWrapping: false, value: "",
    extraKeys: { "Ctrl-S": () => save(), "Cmd-S": () => save(), "Ctrl-Enter": () => runDefault(), "Cmd-Enter": () => runDefault() },
  });
  editor.getWrapperElement().hidden = true;
  editor.on("change", () => { if (S.current && !S.loading) setDirty(true); });
  function modeFor(p) {
    const ext = (p.split(".").pop() || "").toLowerCase();
    return { py: "python", php: "application/x-httpd-php", sql: S.engine === "postgres" ? "text/x-pgsql" : "text/x-mysql",
      html: "htmlmixed", htm: "htmlmixed", js: "javascript", json: "application/json", css: "css", xml: "xml", svg: "xml" }[ext] || "text/plain";
  }
  function setDirty(v) { S.dirty = v; $("#dirty").hidden = !v; }

  // ------------------------------------------------------------ status
  async function loadStatus() {
    try {
      const s = await api("GET", "/api/status");
      S.status = s;
      const chip = (id, ok, label, title) => { const c = $(id); c.className = "chip " + (ok === true ? "ok" : ok === "warn" ? "warn" : "bad"); c.lastChild.textContent = label; c.title = title || ""; };
      const d = s.storage || s.drive;
      const bad = d.configured && d.reachable === false;
      chip("#chipDrive", d.configured && !bad ? true : bad ? false : "warn",
        !d.configured ? `${d.label} · belum disambung` : bad ? `${d.label} · tidak dapat dicapai` : `${d.label} · ${d.writable ? "baca/tulis" : "baca"}`,
        (d.error ? d.error + "\n" : "") + (d.last_sync ? "Segerak terakhir: " + fmtTime(d.last_sync.ts) : "Belum pernah segerak"));
      if (!$("#syncBtn").disabled) $("#syncBtn").textContent = `⟳ Segerak ${d.label}`;
      $("#syncBtn").title = `Muat turun fail terkini dari ${d.label}`;
      $("#pushBtn").textContent = `Simpan ke ${d.label}`;
      $("#pushBtn").title = `Simpan & muat naik ke ${d.label}`;
      Bridge.refreshChip();
      $("#emptyHint").innerHTML = `Fail dari ${esc(d.label)} akan muncul di senarai kiri selepas <b>Segerak ${esc(d.label)}</b>.<br>Anda juga boleh muat naik, cipta fail, atau minta <b>Maya</b> menulis skrip.`;
      chip("#chipPhp", s.php.ok, s.php.ok ? "PHP " + s.php.version : "PHP ✕", s.php.extensions);
      chip("#chipPy", s.python.ok, s.python.version);
      chip("#chipMysql", s.mysql.ok, s.mysql.ok ? "MySQL " + s.mysql.version.split("-")[0] : "MySQL ✕", s.mysql.error || "");
      chip("#chipPg", s.postgres.ok, s.postgres.ok ? "PostgreSQL " + s.postgres.version.split(" ")[0] : "PostgreSQL ✕", s.postgres.error || "");
      for (const e of ["mysql", "postgres"]) if (!S.dbSel[e]) S.dbSel[e] = s.defaults[e];
      renderSettings();
    } catch (e) { console.warn(e); }
  }

  // ------------------------------------------------------------ files / tree
  async function loadFiles() {
    const r = await api("GET", "/api/files");
    S.files = r.files;
    renderTree();
    const synced = S.files.filter((f) => f.drive).length;
    $("#sideFoot").textContent = `${S.files.length} fail · ${synced} dari ${L()} · sasaran muat naik: /${S.currentDir}`;
  }
  function buildTree(list) {
    const root = { dirs: {}, files: [] };
    for (const f of list) {
      const parts = f.path.split("/");
      let node = root, acc = "";
      for (const part of parts.slice(0, -1)) {
        acc = acc ? acc + "/" + part : part;
        node = node.dirs[part] ??= { dirs: {}, files: [], path: acc };
      }
      node.files.push(f);
    }
    return root;
  }
  function renderTree() {
    const q = $("#filter").value.trim().toLowerCase();
    const list = q ? S.files.filter((f) => f.path.toLowerCase().includes(q)) : S.files;
    const tree = $("#tree");
    tree.innerHTML = "";
    if (!list.length) {
      tree.innerHTML = `<div class="empty" style="height:auto;padding:30px 16px"><div>${q ? "Tiada padanan." : `Workspace kosong.<br>Tekan <b>Segerak ${esc(L())}</b> atau muat naik fail.`}</div></div>`;
      return;
    }
    const walk = (node, depth) => {
      for (const name of Object.keys(node.dirs).sort()) {
        const d = node.dirs[name];
        const open = q || S.open.has(d.path);
        const el = document.createElement("div");
        el.className = "node dir" + (S.currentDir === d.path && !S.current ? " active" : "");
        el.style.paddingLeft = 10 + depth * 14 + "px";
        el.innerHTML = `<span class="caret">${open ? "▾" : "▸"}</span><span class="name">📁 ${esc(name)}</span>`;
        el.onclick = () => { open ? S.open.delete(d.path) : S.open.add(d.path); store.set("openDirs", [...S.open]); S.currentDir = d.path; renderTree(); loadFilesFoot(); };
        tree.appendChild(el);
        if (open) walk(d, depth + 1);
      }
      for (const f of node.files.sort((a, b) => a.path.localeCompare(b.path))) {
        const el = document.createElement("div");
        el.className = "node file" + (S.current && S.current.path === f.path ? " active" : "");
        el.style.paddingLeft = 24 + depth * 14 + "px";
        el.title = `${f.path}\n${fmtSize(f.size)} · ${fmtTime(f.mtime)}${f.drive ? "\nDisegerak dari " + L() : "\nFail tempatan (belum di " + L() + ")"}`;
        const k = f.kind !== "other" ? `<span class="badge ${f.kind}">${f.kind === "python" ? "py" : f.kind}</span>` : "";
        el.innerHTML = `<span class="name">${esc(f.path.split("/").pop())}</span>${f.drive ? '<span class="cloud">☁</span>' : ""}${k}`;
        el.onclick = () => openFile(f.path);
        tree.appendChild(el);
      }
    };
    walk(buildTree(list), 0);
  }
  function loadFilesFoot() {
    const synced = S.files.filter((f) => f.drive).length;
    $("#sideFoot").textContent = `${S.files.length} fail · ${synced} dari ${L()} · sasaran muat naik: /${S.currentDir}`;
  }

  async function openFile(path) {
    if (S.dirty && S.current && !confirm(`Perubahan pada ${S.current.path} belum disimpan. Teruskan?`)) return;
    try {
      const f = await api("GET", "/api/file?path=" + encodeURIComponent(path));
      S.current = { path, kind: kindOf(path), binary: f.binary };
      S.currentDir = dirOf(path);
      S.loading = true;
      editor.setOption("mode", modeFor(path));
      editor.setValue(f.binary ? "// Fail binari — tidak boleh disunting di sini." : f.content);
      editor.setOption("readOnly", !!f.binary);
      editor.clearHistory();
      S.loading = false;
      setDirty(false);
      $("#emptyState").hidden = true;
      editor.getWrapperElement().hidden = false;
      editor.refresh();
      $("#filePath").textContent = path;
      const kb = $("#fileKind");
      kb.className = "badge " + S.current.kind;
      kb.textContent = S.current.kind === "other" ? (path.split(".").pop() || "fail") : S.current.kind;
      for (const id of ["#saveBtn", "#dlBtn", "#delBtn"]) $(id).disabled = false;
      $("#pushBtn").disabled = !(S.status && S.status.drive.writable);
      renderActions();
      renderTree();
      loadFilesFoot();
      $("#sidebar").classList.remove("open");
      if (f.note) toast(f.note);
      store.set("lastFile", path);
      if (!$("#maya").hidden) Maya.refreshCtx();
    } catch (e) { toast("Gagal buka fail: " + e.message, "bad"); }
  }

  async function save(push = false) {
    if (!S.current || S.current.binary) return;
    try {
      const r = await api("PUT", "/api/file", { path: S.current.path, content: editor.getValue(), push });
      setDirty(false);
      if (push) {
        if (r.drive && r.drive.ok) toast(`Disimpan ke ${L()} (${r.drive.action}).`, "ok");
        else toast(`Disimpan tempatan, tetapi gagal ke ${L()}: ` + (r.drive && r.drive.error), "bad");
      } else toast("Disimpan.", "ok");
      loadFiles();
    } catch (e) { toast("Gagal simpan: " + e.message, "bad"); }
  }

  // ------------------------------------------------------------ actions per kind
  function renderActions() {
    const a = $("#actions");
    const k = S.current?.kind;
    const btn = (label, fn, cls = "", title = "") => { const b = document.createElement("button"); b.className = "btn sm " + cls; b.textContent = label; b.title = title; b.onclick = fn; b.dataset.run = "1"; return b; };
    const sep = () => Object.assign(document.createElement("span"), { className: "sep" });
    a.innerHTML = "";
    if (!S.current) { a.innerHTML = '<span class="muted">Pilih fail di sebelah kiri untuk mula menguji.</span>'; return; }
    const args = Object.assign(document.createElement("input"), { className: "args", placeholder: "argumen (pilihan)", id: "argsInput" });
    if (k === "python") {
      a.append(btn("▶ Jalankan", () => run("run"), "primary", "Ctrl+Enter"), btn("✓ Semak sintaks", () => run("lint")),
        btn("🧪 Pytest", () => run("test"), "", "Jalankan ujian pytest pada fail ini"), sep(),
        btn("📦 Pasang requirements.txt", () => run("deps"), "", "pip install -r requirements.txt dalam folder fail ini"), sep(), args);
    } else if (k === "php") {
      a.append(btn("▶ Jalankan (CLI)", () => run("run"), "primary", "Ctrl+Enter"), btn("✓ Semak sintaks", () => run("lint")),
        btn("🌐 Pratonton Web", () => preview(), "", "Buka melalui Apache (seperti production)"), sep(),
        btn("📦 composer install", () => run("composer")), btn("🧪 PHPUnit", () => run("phpunit")), sep(), args);
    } else if (k === "html") {
      a.append(btn("✓ Semak HTML", () => run("run"), "primary", "Struktur, pautan rosak, aksesibiliti asas"),
        btn("🌐 Pratonton Web", () => preview()));
    } else if (k === "sql") {
      const eng = document.createElement("select");
      eng.id = "sqlEngine";
      eng.innerHTML = '<option value="mysql">MySQL</option><option value="postgres">PostgreSQL</option>';
      eng.value = S.engine;
      const db = document.createElement("select");
      db.id = "sqlDb";
      eng.onchange = () => { S.engine = eng.value; editor.setOption("mode", modeFor(S.current.path)); fillDbSelect(db, eng.value); };
      db.onchange = () => { S.dbSel[eng.value] = db.value; };
      fillDbSelect(db, eng.value);
      const stop = Object.assign(document.createElement("label"), { className: "chk", innerHTML: '<input type="checkbox" id="sqlStop" checked> Henti pada ralat' });
      a.append(btn("▶ Jalankan SQL", () => run("run"), "primary", "Ctrl+Enter"), sep(), eng, db, stop);
    } else {
      a.innerHTML = '<span class="muted">Jenis fail ini boleh disunting & disimpan. Pratonton tersedia jika dirujuk dari HTML/PHP.</span>';
      a.append(btn("🌐 Pratonton Web", () => preview()));
    }
  }
  async function fillDbSelect(sel, engine) {
    sel.innerHTML = "<option>memuat…</option>";
    try {
      const r = await api("GET", `/api/db/${engine}/databases`);
      const dbs = r.databases.filter((d) => !r.system.includes(d));
      const cur = S.dbSel[engine] || S.status?.defaults[engine];
      sel.innerHTML = dbs.map((d) => `<option ${d === cur ? "selected" : ""}>${esc(d)}</option>`).join("");
      if (!dbs.includes(cur) && dbs.length) S.dbSel[engine] = dbs[0];
    } catch (e) { sel.innerHTML = "<option value=''>(tiada sambungan)</option>"; }
  }
  function runDefault() {
    if (!S.current) return;
    if ($("#view-db").classList.contains("active")) return runConsoleSql();
    run("run");
  }

  // ------------------------------------------------------------ streaming
  function appendEvent(con, ev) {
    if (con.querySelector(".hint")) con.innerHTML = "";
    const atBottom = con.scrollHeight - con.scrollTop - con.clientHeight < 40;
    if (ev.t === "table") {
      const wrap = document.createElement("div");
      const head = `<div class="tbl-title">▶ #${ev.n} (baris ${ev.line}) ${esc(ev.sql)} — ${ev.rows.length}${ev.more ? "+" : ""} baris, ${ev.ms} ms</div>`;
      const th = ev.cols.map((c) => `<th>${esc(c)}</th>`).join("");
      const rows = ev.rows.map((r) => "<tr>" + r.map((v) => v === null ? '<td class="null">NULL</td>' : `<td title="${esc(v)}">${esc(v)}</td>`).join("") + "</tr>").join("");
      wrap.innerHTML = head + `<div class="tbl-wrap"><table><thead><tr>${th}</tr></thead><tbody>${rows}</tbody></table></div>` +
        (ev.more ? `<div class="hint">Dipaparkan 500 baris pertama sahaja.</div>` : "");
      con.appendChild(wrap);
    } else if (["out", "err", "info"].includes(ev.t)) {
      const last = con.lastElementChild;
      if (last && last.tagName === "SPAN" && last.className === ev.t) last.textContent += ev.d;
      else { const s = document.createElement("span"); s.className = ev.t; s.textContent = ev.d; con.appendChild(s); }
    }
    if (atBottom) con.scrollTop = con.scrollHeight;
  }
  async function stream(url, body, con, bar, target) {
    con.innerHTML = "";
    const outText = [];
    bar.innerHTML = '<span class="run"><span class="spin"></span> Sedang berjalan…</span>';
    const t0 = performance.now();
    let end = null;
    const timer = setInterval(() => { const s = bar.querySelector(".run"); if (s) s.lastChild.textContent = ` Sedang berjalan… ${((performance.now() - t0) / 1000).toFixed(1)}s`; }, 200);
    try {
      const r = await fetch(url, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
      if (r.status === 401) { location.href = "/login"; return; }
      if (!r.ok) { const j = await r.json().catch(() => ({})); throw new Error(j.detail || r.statusText); }
      const reader = r.body.getReader();
      const dec = new TextDecoder();
      let buf = "";
      for (;;) {
        const { value, done } = await reader.read();
        if (done) break;
        buf += dec.decode(value, { stream: true });
        let i;
        while ((i = buf.indexOf("\n")) >= 0) {
          const line = buf.slice(0, i); buf = buf.slice(i + 1);
          if (!line.trim()) continue;
          const ev = JSON.parse(line);
          if (ev.t === "end") end = ev; else appendEvent(con, ev);
          if (["out", "err", "info"].includes(ev.t)) outText.push(ev.d);
          else if (ev.t === "table") outText.push(`[#${ev.n} baris ${ev.line}] ${ev.cols.join(" | ")}\n` + ev.rows.slice(0, 30).map((r) => r.join(" | ")).join("\n") + "\n");
        }
      }
    } catch (e) {
      appendEvent(con, { t: "err", d: "\n" + e.message + "\n" });
    } finally {
      clearInterval(timer);
    }
    if (end) {
      const pass = end.code === 0;
      bar.innerHTML = `<span class="${pass ? "pass" : "fail"}">${pass ? "✔ LULUS" : end.code === 124 ? "⏱ TAMAT MASA" : "✘ GAGAL"}</span>` +
        `<span>kod keluar ${end.code}</span><span>${end.ms} ms</span>` +
        `<span style="flex:1"></span>` +
        (!pass ? `<a href="#" class="ask-maya">✦ Tanya Maya</a>` : "") +
        (end.id ? `<a href="/api/history/${end.id}/report">⬇ laporan #${end.id}</a>` : "");
    } else bar.innerHTML = '<span class="fail">✘ Sambungan terputus</span>';
    S.lastOutput = { text: outText.join(""), status: end ? (end.code === 0 ? "LULUS" : end.code === 124 ? "TAMAT MASA" : "GAGAL") : "terputus", target: target || "" };
    if (!$("#maya").hidden) Maya.refreshCtx();
    const ask = bar.querySelector(".ask-maya");
    if (ask) ask.onclick = (e) => { e.preventDefault(); Maya.ask("Ujian ini gagal. Terangkan puncanya dan cadangkan pembetulan.", { file: true, output: true }); };
    return end;
  }

  async function run(mode) {
    if (!S.current || S.running) return;
    if (S.dirty) await save();
    showOut("console");
    const body = { path: S.current.path, mode, args: ($("#argsInput")?.value || "").match(/(?:[^\s"]+|"[^"]*")+/g)?.map((x) => x.replace(/^"|"$/g, "")) || [] };
    if (S.current.kind === "sql") {
      body.engine = $("#sqlEngine").value;
      body.database = $("#sqlDb").value || null;
      body.stop_on_error = $("#sqlStop").checked;
    }
    S.running = true;
    $$("#actions [data-run]").forEach((b) => (b.disabled = true));
    try { await stream("/api/run", body, $("#console"), $("#statusbar"), `${S.current.path} (${mode})`); }
    finally {
      S.running = false;
      $$("#actions [data-run]").forEach((b) => (b.disabled = false));
      if (mode === "deps") loadStatus();
    }
  }

  // ------------------------------------------------------------ preview
  function previewUrlFor(path) {
    const base = S.status?.preview_base || `${location.protocol}//${location.hostname}:8081`;
    return base + "/" + path.split("/").map(encodeURIComponent).join("/");
  }
  async function preview() {
    if (!S.current) return;
    if (S.dirty) await save();
    const url = previewUrlFor(S.current.path);
    $("#previewUrl").value = url;
    $("#previewFrame").src = url;
    showOut("preview");
  }
  function showOut(which) {
    $$(".out-tabs .tab").forEach((t) => t.classList.toggle("active", t.dataset.out === which));
    $("#console").hidden = which !== "console";
    $("#preview").hidden = which !== "preview";
  }
  $$(".out-tabs .tab").forEach((t) => (t.onclick = () => showOut(t.dataset.out)));
  $("#previewGo").onclick = () => ($("#previewFrame").src = $("#previewUrl").value);
  $("#previewUrl").onkeydown = (e) => { if (e.key === "Enter") $("#previewFrame").src = e.target.value; };
  $("#previewOpen").onclick = () => window.open($("#previewUrl").value || previewUrlFor(S.current?.path || ""), "_blank");
  $("#clearOut").onclick = () => { $("#console").innerHTML = ""; $("#statusbar").innerHTML = "<span>Sedia</span>"; };

  // ------------------------------------------------------------ file buttons
  const TEMPLATES = {
    php: "<?php\n// Ujian PHP\n$pdo = new PDO('mysql:host=' . getenv('MYSQL_HOST') . ';dbname=' . getenv('MYSQL_DATABASE') . ';charset=utf8mb4',\n    getenv('MYSQL_USER'), getenv('MYSQL_PASSWORD'));\necho 'Sambungan MySQL OK: ' . $pdo->query('SELECT VERSION()')->fetchColumn() . PHP_EOL;\n",
    py: "import os\n\nprint(\"Hello dari AnuarJohari_TestLAB\")\nprint(\"MySQL host:\", os.environ.get(\"MYSQL_HOST\"))\n",
    sql: "-- Skrip SQL ujian\nCREATE TABLE IF NOT EXISTS contoh (\n    id INT PRIMARY KEY,\n    nama VARCHAR(100) NOT NULL\n);\nSELECT * FROM contoh;\n",
    html: '<!doctype html>\n<html lang="ms">\n<head>\n  <meta charset="utf-8">\n  <meta name="viewport" content="width=device-width, initial-scale=1">\n  <title>Halaman Ujian</title>\n</head>\n<body>\n  <h1>Hello AnuarJohari_TestLAB</h1>\n</body>\n</html>\n',
  };
  $("#newBtn").onclick = async () => {
    const def = (S.currentDir ? S.currentDir + "/" : "") + "fail-baharu.php";
    const path = prompt("Laluan fail baharu (cth. projek/index.php):", def);
    if (!path) return;
    const ext = (path.split(".").pop() || "").toLowerCase();
    try {
      await api("PUT", "/api/file", { path, content: TEMPLATES[ext === "htm" ? "html" : ext] || "" });
      await loadFiles();
      openFile(path.replace(/^\/+/, ""));
    } catch (e) { toast(e.message, "bad"); }
  };
  $("#saveBtn").onclick = () => save(false);
  $("#pushBtn").onclick = () => save(true);
  $("#dlBtn").onclick = () => S.current && (location.href = "/api/download?path=" + encodeURIComponent(S.current.path));
  $("#delBtn").onclick = async () => {
    if (!S.current || !confirm(`Padam ${S.current.path} dari workspace?\n(Fail di ${L()} TIDAK dipadam — ia akan dimuat turun semula pada segerak seterusnya.)`)) return;
    try {
      await api("DELETE", "/api/file?path=" + encodeURIComponent(S.current.path));
      S.current = null; setDirty(false);
      editor.getWrapperElement().hidden = true; $("#emptyState").hidden = false;
      $("#filePath").textContent = "Tiada fail dipilih"; $("#fileKind").className = "badge"; $("#fileKind").textContent = "—";
      for (const id of ["#saveBtn", "#pushBtn", "#dlBtn", "#delBtn"]) $(id).disabled = true;
      renderActions(); loadFiles();
    } catch (e) { toast(e.message, "bad"); }
  };
  $("#refreshBtn").onclick = () => loadFiles();
  $("#filter").oninput = renderTree;
  $("#menuBtn").onclick = () => $("#sidebar").classList.toggle("open");

  async function uploadFiles(list) {
    if (!list.length) return;
    const fd = new FormData();
    for (const f of list) fd.append("items", f, f.webkitRelativePath || f.name);
    fd.append("folder", S.currentDir);
    try {
      const r = await api("POST", "/api/upload", fd, true);
      toast(`${r.saved.length} fail dimuat naik ke /${S.currentDir}`, "ok");
      await loadFiles();
      if (r.saved.length === 1) openFile(r.saved[0]);
    } catch (e) { toast("Muat naik gagal: " + e.message, "bad"); }
  }
  $("#uploadBtn").onclick = () => $("#fileInput").click();
  $("#fileInput").onchange = (e) => { uploadFiles([...e.target.files]); e.target.value = ""; };
  const dz = $("#dropzone");
  ["dragenter", "dragover"].forEach((t) => document.addEventListener(t, (e) => { e.preventDefault(); dz.classList.add("over"); }));
  ["dragleave", "drop"].forEach((t) => document.addEventListener(t, (e) => { e.preventDefault(); if (t === "drop" || e.target === dz) dz.classList.remove("over"); }));
  document.addEventListener("drop", (e) => { dz.classList.remove("over"); uploadFiles([...(e.dataTransfer?.files || [])]); });

  // ------------------------------------------------------------ sync
  $("#syncBtn").onclick = async () => {
    const b = $("#syncBtn");
    b.disabled = true; b.innerHTML = '<span class="spin"></span> Menyegerak…';
    try {
      const r = await api("POST", "/api/sync");
      const parts = [`${r.jumlah_drive} fail di ${L()}`, `${r.baharu.length} baharu`, `${r.dikemas_kini.length} dikemas kini`, `${r.sama} tiada perubahan`];
      if (r.dibuang.length) parts.push(`${r.dibuang.length} dibuang`);
      toast("Segerak selesai (" + r.saat + "s)\n" + parts.join(" · ") + (r.ralat.length ? "\nRalat: " + r.ralat.join("\n") : ""), r.ralat.length ? "bad" : "ok");
      await loadFiles();
      if (S.current && [...r.dikemas_kini].includes(S.current.path) && !S.dirty) openFile(S.current.path);
      loadStatus();
    } catch (e) {
      toast("Segerak gagal: " + e.message, "bad");
      switchView("settings");
    } finally { b.disabled = false; b.textContent = `⟳ Segerak ${L()}`; }
  };

  // ------------------------------------------------------------ views
  function switchView(v) {
    $$("#tabs .tab").forEach((t) => t.classList.toggle("active", t.dataset.view === v));
    $$(".view").forEach((el) => el.classList.toggle("active", el.id === "view-" + v));
    if (v === "db") { loadDbs(); setTimeout(() => sqlEditor.refresh(), 0); }
    if (v === "history") loadHistory();
    if (v === "work") setTimeout(() => editor.refresh(), 0);
    store.set("view", v);
  }
  $$("#tabs .tab").forEach((t) => (t.onclick = () => switchView(t.dataset.view)));

  // ------------------------------------------------------------ database view
  const sqlEditor = CodeMirror($("#sqlBox"), {
    theme: "material-darker", lineNumbers: true, matchBrackets: true, mode: "text/x-mysql",
    value: store.get("consoleSql", "SELECT NOW();\n"),
    extraKeys: { "Ctrl-Enter": () => runConsoleSql(), "Cmd-Enter": () => runConsoleSql() },
  });
  sqlEditor.on("change", () => store.set("consoleSql", sqlEditor.getValue()));
  $$("#engineSeg button").forEach((b) => (b.onclick = () => {
    $$("#engineSeg button").forEach((x) => x.classList.toggle("on", x === b));
    S.engine = b.dataset.engine;
    sqlEditor.setOption("mode", S.engine === "postgres" ? "text/x-pgsql" : "text/x-mysql");
    loadDbs();
  }));
  async function loadDbs() {
    const e = S.engine;
    const info = S.status?.[e];
    $("#engineInfo").textContent = info ? (info.ok ? "Versi " + info.version : "Tidak dapat sambung: " + info.error) : "";
    const list = $("#dbList");
    list.innerHTML = '<span class="muted">memuat…</span>';
    try {
      const r = await api("GET", `/api/db/${e}/databases`);
      if (!S.dbSel[e] || !r.databases.includes(S.dbSel[e])) S.dbSel[e] = S.status?.defaults[e];
      list.innerHTML = "";
      for (const d of r.databases) {
        const sys = r.system.includes(d) || d === S.status?.defaults[e];
        const el = document.createElement("div");
        el.className = "item" + (d === S.dbSel[e] ? " active" : "");
        el.innerHTML = `<span class="grow">${esc(d)}</span>${sys ? `<span class="muted" style="font-size:11px">${r.system.includes(d) ? "sistem" : "lalai"}</span>` : '<button class="btn ghost sm danger" title="Padam">✕</button>'}`;
        el.onclick = (ev) => {
          if (ev.target.closest("button")) return dropDb(d);
          S.dbSel[e] = d; loadDbs();
        };
        list.appendChild(el);
      }
      $("#consoleTarget").textContent = `${e === "mysql" ? "MySQL" : "PostgreSQL"} › ${S.dbSel[e]}`;
      loadTables();
    } catch (err) { list.innerHTML = `<span class="muted">${esc(err.message)}</span>`; $("#tblList").innerHTML = ""; }
  }
  async function loadTables() {
    const e = S.engine, db = S.dbSel[e];
    $("#tblDbName").textContent = db || "—";
    const list = $("#tblList");
    list.innerHTML = '<span class="muted">memuat…</span>';
    try {
      const r = await api("GET", `/api/db/${e}/${encodeURIComponent(db)}/tables`);
      list.innerHTML = r.tables.length ? "" : '<span class="muted">Tiada jadual.</span>';
      for (const t of r.tables) {
        const el = document.createElement("div");
        el.className = "item";
        el.title = "Klik untuk lihat 100 baris pertama";
        el.innerHTML = `<span class="grow">${esc(t.name)}</span><span class="muted" style="font-size:11px">${t.type.includes("VIEW") ? "view" : (t.rows ?? "?") + " baris"}</span>`;
        el.onclick = () => {
          const ident = e === "mysql" ? "`" + t.name + "`" : t.name.split(".").map((x) => `"${x}"`).join(".");
          sqlEditor.setValue(`SELECT * FROM ${ident} LIMIT 100;`);
          runConsoleSql();
        };
        list.appendChild(el);
      }
    } catch (err) { list.innerHTML = `<span class="muted">${esc(err.message)}</span>`; }
  }
  async function dropDb(name) {
    if (!confirm(`PADAM pangkalan data "${name}" (${S.engine})? Semua data akan hilang.`)) return;
    try { await api("DELETE", `/api/db/${S.engine}/databases/${encodeURIComponent(name)}`); toast(`"${name}" dipadam.`, "ok"); if (S.dbSel[S.engine] === name) S.dbSel[S.engine] = null; loadDbs(); }
    catch (e) { toast(e.message, "bad"); }
  }
  $("#createDb").onclick = async () => {
    const name = $("#newDbName").value.trim();
    if (!name) return;
    try { await api("POST", `/api/db/${S.engine}/databases`, { name }); toast(`Pangkalan data "${name}" dicipta.`, "ok"); $("#newDbName").value = ""; S.dbSel[S.engine] = name; loadDbs(); }
    catch (e) { toast(e.message, "bad"); }
  };
  $("#dbRefresh").onclick = loadDbs;
  async function runConsoleSql() {
    if (S.running) return;
    S.running = true;
    $("#runSql").disabled = true;
    const sql = sqlEditor.somethingSelected() ? sqlEditor.getSelection() : sqlEditor.getValue();
    try {
      await stream("/api/sql", { engine: S.engine, database: S.dbSel[S.engine], sql, stop_on_error: $("#dbStop").checked }, $("#dbConsole"), $("#dbStatus"), `konsol SQL ${S.engine}`);
      S.lastSql = sql;
      loadTables();
    } finally { S.running = false; $("#runSql").disabled = false; }
  }
  $("#runSql").onclick = runConsoleSql;

  // ------------------------------------------------------------ history
  async function loadHistory() {
    const r = await api("GET", "/api/history");
    const f = $("#histFilter").value;
    const runs = f ? r.runs.filter((x) => x.status === f) : r.runs;
    const pass = r.runs.filter((x) => x.status === "lulus").length;
    $("#histCount").textContent = `${r.runs.length} rekod · ${pass} lulus · ${r.runs.length - pass} gagal`;
    $("#histBody").innerHTML = runs.map((x) => `<tr class="click" data-id="${x.id}">
      <td class="mono">${x.id}</td><td>${fmtTime(x.ts)}</td><td><span class="badge ${x.kind === "mysql" || x.kind === "postgres" ? "sql" : x.kind}">${esc(x.kind)}</span></td>
      <td>${esc(x.mode)}</td><td class="mono" style="max-width:320px;overflow:hidden;text-overflow:ellipsis">${esc(x.target)}</td>
      <td class="mono">${x.ms ?? "-"} ms</td><td class="mono">${x.exit_code ?? "-"}</td><td><span class="pill ${x.status}">${x.status}</span></td>
      <td><a href="/api/history/${x.id}/report" onclick="event.stopPropagation()">⬇</a></td></tr>`).join("") ||
      '<tr><td colspan="9" class="muted" style="text-align:center;padding:30px">Belum ada ujian dijalankan.</td></tr>';
    $$("#histBody tr.click").forEach((tr) => (tr.onclick = () => showRun(tr.dataset.id)));
  }
  async function showRun(id) {
    const r = await api("GET", "/api/history/" + id);
    const bg = document.createElement("div");
    bg.className = "modal-bg";
    bg.innerHTML = `<div class="modal"><header><span class="pill ${r.status}">${r.status}</span><span class="t mono">#${r.id} · ${esc(r.target)}</span>
      <a class="btn sm" href="/api/history/${r.id}/report">⬇ Muat turun</a><button class="btn sm" data-x>Tutup</button></header>
      <div class="body"><pre>${esc(r.output)}</pre></div></div>`;
    bg.onclick = (e) => { if (e.target === bg || e.target.dataset.x !== undefined) bg.remove(); };
    document.body.appendChild(bg);
  }
  $("#histRefresh").onclick = loadHistory;
  $("#histFilter").onchange = loadHistory;
  $("#histClear").onclick = async () => { if (confirm("Kosongkan semua sejarah ujian?")) { await api("DELETE", "/api/history"); loadHistory(); } };

  // ------------------------------------------------------------ settings
  function renderSettings() {
    const s = S.status;
    if (!s) return;
    const kv = (rows) => rows.map(([k, v]) => `<div>${esc(k)}</div><div>${v}</div>`).join("");
    const st = s.storage || s.drive;
    renderBoxForm(st);
    if (st.backend === "box") { renderBoxSettings(st, kv); renderEnv(s, kv); return; }
    $("#storageTitle").textContent = "Google Drive (storan utama)";
    $("#boxTools").hidden = true;
    const d = st;
    $("#driveKv").innerHTML = kv([
      ["Folder", d.folder_url ? `<a href="${esc(d.folder_url)}" target="_blank" rel="noopener">${esc(d.folder_id)}</a>` : '<span class="muted">GDRIVE_FOLDER_ID belum ditetapkan</span>'],
      ["Mod pengesahan", d.mode === "oauth" ? "OAuth (akaun Google anda) — baca &amp; tulis" : "Akaun servis — baca sahaja"],
      ["Status", d.configured ? '<span style="color:var(--ok)">● Sedia</span>' : '<span style="color:var(--warn)">● Belum dikonfigurasi</span>'],
      ["Segerak terakhir", d.last_sync ? `${fmtTime(d.last_sync.ts)} — ${esc(JSON.stringify(d.last_sync.summary))}` : "Belum pernah"],
      ...(d.mode !== "oauth" ? [["E-mel akaun servis", d.sa_email ? `<code>${esc(d.sa_email)}</code>` : '<span class="muted">fail kunci tiada</span>']] : []),
    ]);
    let help = "";
    if (d.mode === "oauth") {
      help = d.configured
        ? `<button class="btn sm" id="oauthReconnect">Sambung semula</button> <button class="btn sm danger" id="oauthDisconnect">Putuskan</button>`
        : d.oauth_ready
          ? `<a class="btn primary sm" href="/oauth/start">Sambung Google Drive</a> <span class="muted">Anda akan dibawa ke halaman log masuk Google.</span>`
          : `<ol class="steps"><li>Isi <code>GDRIVE_OAUTH_CLIENT_ID</code> &amp; <code>GDRIVE_OAUTH_CLIENT_SECRET</code> dalam <code>.env</code> (lihat README).</li><li>Jalankan semula: <code>docker compose up -d</code></li></ol>`;
    } else if (!d.configured) {
      help = `<ol class="steps">
        <li>Cipta akaun servis di Google Cloud Console, aktifkan <b>Google Drive API</b>, muat turun kunci JSON.</li>
        <li>Simpan sebagai <code>secrets/service-account.json</code> dalam folder AnuarJohari_TestLAB.</li>
        <li>Kongsi folder Drive <b>testing-vm-storage</b> kepada e-mel akaun servis (Viewer sudah memadai).</li>
        <li>Jalankan semula: <code>docker compose restart portal</code></li></ol>`;
    } else if (d.sa_email) {
      help = `<p class="muted" style="margin:0">Pastikan folder Drive dikongsi kepada <code>${esc(d.sa_email)}</code>. Untuk simpan balik ke Drive dari portal, tukar ke <code>GDRIVE_AUTH=oauth</code>.</p>`;
    }
    $("#driveHelp").innerHTML = help;
    $("#oauthDisconnect")?.addEventListener("click", async () => { await api("POST", "/api/oauth/disconnect"); loadStatus(); });
    $("#oauthReconnect")?.addEventListener("click", () => (location.href = "/oauth/start"));
    renderEnv(s, kv);
  }

  function renderEnv(s, kv) {
    $("#envKv").innerHTML = kv([
      ["PHP", s.php.ok ? esc(s.php.version) : '<span style="color:var(--bad)">tidak tersedia</span>'],
      ["Sambungan PHP", `<span class="mono" style="font-size:12px">${esc(s.php.extensions || "-")}</span>`],
      ["Python", esc(s.python.version)],
      ["MySQL", s.mysql.ok ? esc(s.mysql.version) : `<span style="color:var(--bad)">${esc(s.mysql.error)}</span>`],
      ["PostgreSQL", s.postgres.ok ? esc(s.postgres.version) : `<span style="color:var(--bad)">${esc(s.postgres.error)}</span>`],
      ["Pelayan pratonton", `<a href="${esc(s.preview_base)}" target="_blank" rel="noopener">${esc(s.preview_base)}</a>`],
      ["Had masa skrip", s.timeout + " saat"],
    ]);
  }

  // ------------------------------------------------------------ Box: tetapan, senarai, pindahan
  function renderBoxSettings(st, kv) {
    $("#storageTitle").textContent = "Box FHSB (storan utama)";
    $("#boxTools").hidden = !st.configured;
    const statusTxt = !st.configured ? '<span style="color:var(--warn)">● Pautan Box belum ditetapkan (isi di bawah)</span>'
      : st.reachable === false ? `<span style="color:var(--bad)">● Tidak dapat dicapai</span> <span class="muted">${esc(st.error || "")}</span>`
      : `<span style="color:var(--ok)">● Sedia</span> · ${st.writable ? "baca &amp; tulis" : "baca sahaja"}`;
    $("#driveKv").innerHTML = kv([
      ["Pautan kongsi", st.url ? `<a href="${esc(st.url)}" target="_blank" rel="noopener">${esc(st.url)}</a>` : "-"],
      ["Status", statusTxt],
      ["Kebenaran Box", st.perm ? `<code>${esc(st.perm)}</code>` : '<span class="muted">-</span>'],
      ["Segerak terakhir", st.last_sync ? `${fmtTime(st.last_sync.ts)} — ${esc(JSON.stringify(st.last_sync.summary))}` : "Belum pernah"],
    ]);
    $("#driveHelp").innerHTML = `<p class="muted" style="margin:0">Fail ujian kini disimpan dalam Box. <b>Segerak Box</b> memuat turun fail terkini;
      <b>Simpan ke Box</b> dalam editor menyimpan suntingan anda terus ke Box.</p>`;
    const dr = st.drive || {};
    $("#trDrive").disabled = !dr.configured;
    $("#trDriveNote").innerHTML = dr.configured
      ? `Sumber: folder Google Drive <a href="${esc(dr.folder_url || "#")}" target="_blank" rel="noopener">testing-vm-storage</a>.`
      : `Butang ini memerlukan kunci akaun servis Google (<code>secrets/service-account.json</code>). Jika workspace sudah mengandungi fail dari Drive, guna <b>Muat naik workspace → Box</b>.`;
  }
  async function transferRun(source) {
    const overwrite = $("#trOverwrite").checked;
    const label = source === "drive" ? "Google Drive → Box" : "Workspace → Box";
    if (!confirm(`Mulakan pindahan ${label}?${overwrite ? "\nFail yang sudah ada di Box akan DITULIS GANTI." : "\nFail yang sudah ada di Box (saiz sama) akan dilangkau."}`)) return;
    const bg = document.createElement("div");
    bg.className = "modal-bg";
    bg.innerHTML = `<div class="modal"><header><span class="t">Pindahan ${esc(label)}</span><button class="btn sm" data-x disabled>Tutup</button></header>
      <div class="body" style="display:flex;flex-direction:column;min-height:300px"><div class="console" id="trConsole" style="min-height:260px"></div>
      <div class="statusbar" id="trStatus"></div></div></div>`;
    document.body.appendChild(bg);
    const close = bg.querySelector("[data-x]");
    close.onclick = () => bg.remove();
    await stream("/api/transfer", { source, overwrite }, $("#trConsole"), $("#trStatus"), label);
    close.disabled = false;
    loadFiles(); loadStatus();
  }
  async function boxList() {
    const box = $("#boxList");
    box.innerHTML = '<span class="muted"><span class="spin"></span> Membaca senarai Box…</span>';
    try {
      const r = await api("GET", "/api/box/files");
      const total = r.files.reduce((a, f) => a + f.size, 0);
      box.innerHTML = `<div class="muted" style="margin:6px 0">${r.files.length} fail · ${fmtSize(total)}</div>` +
        `<div style="max-height:320px;overflow:auto"><table class="grid"><thead><tr><th>Fail</th><th>Saiz</th><th>Diubah</th></tr></thead><tbody>` +
        (r.files.map((f) => `<tr><td class="mono">${esc(f.path)}</td><td class="mono">${fmtSize(f.size)}</td><td>${f.mtime ? fmtTime(f.mtime) : "-"}</td></tr>`).join("") ||
          '<tr><td colspan="3" class="muted">Box kosong.</td></tr>') + "</tbody></table></div>";
    } catch (e) { box.innerHTML = `<span style="color:var(--bad)">${esc(e.message)}</span>`; }
  }
  $("#trDrive").onclick = () => transferRun("drive");
  $("#trWorkspace").onclick = () => transferRun("workspace");
  $("#boxListBtn").onclick = boxList;
  $("#boxSyncBtn").onclick = () => $("#syncBtn").click();

  // Borang tetapan Box (juga boleh diubah dari app Android)
  let cfgDirty = false;
  function renderBoxForm(st) {
    if (cfgDirty) return;  // jangan timpa apa yang sedang ditaip
    const b = st.box || {};
    $("#cfgMode").value = st.mode || st.backend || "box";
    $("#cfgBoxUrl").value = b.url || "";
    $("#cfgBoxPass").value = "";
    $("#cfgBoxPass").placeholder = b.has_password ? "•••••• (tersimpan — kosongkan untuk kekal)" : "(tiada)";
    $("#cfgBoxPassClearWrap").hidden = !b.has_password;
    $("#cfgBoxPassClear").checked = false;
  }
  ["#cfgMode", "#cfgBoxUrl", "#cfgBoxPass"].forEach((id) => $(id).addEventListener("input", () => (cfgDirty = true)));
  $("#cfgSave").onclick = async () => {
    const body = { mode: $("#cfgMode").value, box_url: $("#cfgBoxUrl").value.trim() };
    const pw = $("#cfgBoxPass").value;
    if (pw) body.box_password = pw; else if ($("#cfgBoxPassClear").checked) body.box_password = "";
    if (body.mode === "box" && !body.box_url) { $("#cfgMsg").textContent = "Isi pautan Box dahulu."; return; }
    $("#cfgSave").disabled = true; $("#cfgMsg").innerHTML = '<span class="spin"></span> Menyimpan & menguji…';
    try {
      const r = await api("POST", "/api/settings/storage", body);
      const st = r.storage;
      cfgDirty = false;
      $("#cfgMsg").innerHTML = st.backend !== "box" ? '<span style="color:var(--ok)">✔ Disimpan. Storan utama: Google Drive.</span>'
        : st.reachable ? `<span style="color:var(--ok)">✔ Disimpan. Box boleh dicapai (${st.writable ? "baca &amp; tulis" : "baca sahaja"}).</span>`
        : `<span style="color:var(--bad)">Disimpan, tetapi Box tidak dapat dicapai: ${esc(st.error || "")}</span>`;
      await loadStatus(); loadFiles();
    } catch (e) { $("#cfgMsg").innerHTML = `<span style="color:var(--bad)">${esc(e.message)}</span>`; }
    finally { $("#cfgSave").disabled = false; }
  };

  // ------------------------------------------------------------ jambatan app Android (Maya)
  /* App Android TestLAB menyuntik window.TestLabApp dan token sesi. Kunci Claude kekal dalam app;
     portal hanya menyediakan arahan & konteks (/api/maya/prepare), app yang memanggil Claude. */
  const Bridge = (() => {
    const handlers = {};
    const app = () => (window.TestLabApp && window.__TL_TOKEN ? window.TestLabApp : null);
    window.TestLabMaya = {
      onEvent(id, ev) { const h = handlers[id]; if (h) h(typeof ev === "string" ? JSON.parse(ev) : ev); },
      onSettingsChanged() { refreshChip(); },
    };
    function available() { return !!app(); }
    function ready() { try { return available() && app().mayaReady(window.__TL_TOKEN) === "true"; } catch { return false; } }
    function model() { try { return app().mayaModel(window.__TL_TOKEN); } catch { return ""; } }
    function refreshChip() {
      const on = available();
      $("#mayaBtn").hidden = !on;
      $("#chipMaya").hidden = !on;
      if (!on) return;
      const r = ready();
      const c = $("#chipMaya");
      c.className = "chip " + (r ? "ok" : "warn");
      c.lastChild.textContent = r ? "Maya · sedia" : "Maya · tiada kunci";
      c.title = r ? model() : "Masukkan kunci API Claude dalam app: menu ⋮ › Tetapan AI Maya";
      $("#mayaInfo").innerHTML = r ? `Maya aktif melalui app Android ini (model <code>${esc(model())}</code>). Kunci API disimpan dalam app sahaja.`
        : `Maya belum diaktifkan. Dalam app: menu ⋮ › <b>Tetapan AI Maya</b>, masukkan kunci API Claude. <button class="btn sm" id="mayaOpenCfg">Buka tetapan Maya</button>`;
      const b = $("#mayaOpenCfg"); if (b) b.onclick = openSettings;
    }
    function openSettings() { try { app().openMayaSettings(window.__TL_TOKEN); } catch { toast("Buka app Android TestLAB untuk tetapan Maya", "bad"); } }
    function start(payload, onEv) {
      const id = "r" + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
      handlers[id] = (ev) => { onEv(ev); if (ev.t === "end") delete handlers[id]; };
      const ok = app().mayaStart(window.__TL_TOKEN, id, JSON.stringify(payload));
      if (ok !== "ok") { delete handlers[id]; throw new Error(ok || "App enggan memulakan Maya"); }
      return { stop() { try { app().mayaStop(window.__TL_TOKEN, id); } catch { /* abaikan */ } } };
    }
    window.addEventListener("testlab-bridge", refreshChip);
    window.addEventListener("testlab-storage-changed", () => { cfgDirty = false; loadStatus(); loadFiles(); });
    return { available, ready, refreshChip, openSettings, start };
  })();

  // ------------------------------------------------------------ AI Maya
  const Maya = (() => {
    let msgs = store.get("maya.msgs", []);
    let ctrl = null;
    const log = $("#mayaLog"), input = $("#mayaInput");
    const save = () => store.set("maya.msgs", msgs.slice(-40));

    function inline(t) {
      return esc(t)
        .replace(/`([^`\n]+)`/g, "<code>$1</code>")
        .replace(/\*\*([^*\n]+)\*\*/g, "<b>$1</b>")
        .replace(/(^|[\s(])_([^_\n]+)_(?=[\s.,)]|$)/g, "$1<i>$2</i>");
    }
    function prose(t) {
      const out = [];
      let list = null;
      for (const raw of t.split("\n")) {
        const line = raw.trimEnd();
        const li = line.match(/^\s*(?:[-*•]|\d+[.)])\s+(.*)$/);
        if (li) { if (!list) { list = []; out.push(list); } list.push(inline(li[1])); continue; }
        list = null;
        const h = line.match(/^#{1,4}\s+(.*)$/);
        if (h) out.push(`<div class="m-h">${inline(h[1])}</div>`);
        else if (line.trim()) out.push(`<p>${inline(line)}</p>`);
      }
      return out.map((x) => Array.isArray(x) ? "<ul>" + x.map((i) => `<li>${i}</li>`).join("") + "</ul>" : x).join("");
    }
    function render(text, done) {
      const parts = [];
      const re = /```([^\n`]*)\n([\s\S]*?)(```|$)/g;
      let last = 0, m;
      while ((m = re.exec(text))) {
        parts.push(prose(text.slice(last, m.index)));
        const info = m[1].trim(), code = m[2], closed = m[3] === "```";
        const isFile = info.startsWith("file:");
        const path = isFile ? info.slice(5).trim().replace(/^\/+/, "") : "";
        const id = "mc" + Math.random().toString(36).slice(2, 9);
        let head;
        if (isFile) {
          const exists = S.files.some((f) => f.path === path);
          head = `<div class="m-code-head"><span class="badge ${kindOf(path)}">${esc(kindOf(path) === "other" ? "fail" : kindOf(path))}</span><span class="mono grow" title="${esc(path)}">${esc(path)}</span>` +
            (closed && done ? `<button class="btn sm primary" data-save="${id}" data-path="${esc(path)}">${exists ? "Guna pembetulan" : "Cipta fail"}</button>` : `<span class="muted">${closed ? "" : "menulis…"}</span>`) +
            `<button class="btn sm" data-copy="${id}">Salin</button></div>`;
        } else {
          head = `<div class="m-code-head"><span class="muted grow mono">${esc(info || "kod")}</span><button class="btn sm" data-copy="${id}">Salin</button></div>`;
        }
        parts.push(`<div class="m-code${isFile ? " file" : ""}">${head}<pre id="${id}">${esc(code)}</pre></div>`);
        last = re.lastIndex;
        if (!closed) break;
      }
      if (last < text.length) parts.push(prose(text.slice(last)));
      return parts.join("");
    }
    function bubble(m, i) {
      const el = document.createElement("div");
      el.className = "m-msg " + m.role + (m.error ? " error" : "");
      el.innerHTML = m.role === "user" ? `<p>${esc(m.content).replace(/\n/g, "<br>")}</p>` + (m.ctx ? `<div class="m-ctx">${esc(m.ctx)}</div>` : "")
        : m.error ? `<p>${esc(m.content)}</p>` : render(m.content, true);
      el.dataset.i = i;
      return el;
    }
    function draw() {
      log.innerHTML = msgs.length ? "" : `<div class="m-empty"><div class="m-avatar big">✦</div><b>Hai, saya Maya.</b>
        <p>Saya boleh terangkan ralat ujian, membaiki kod, menulis skrip baharu, dan menjawab soalan tentang PHP, Python, SQL atau TestLAB.</p></div>`;
      msgs.forEach((m, i) => log.appendChild(bubble(m, i)));
      log.scrollTop = log.scrollHeight;
    }
    function context(opts) {
      const ctx = {}, label = [];
      if (opts.file && S.current && !S.current.binary) { ctx.path = S.current.path; ctx.content = editor.getValue(); label.push("fail: " + S.current.path); }
      if (opts.output && S.lastOutput && S.lastOutput.text) {
        ctx.output = S.lastOutput.text; ctx.output_status = S.lastOutput.status; ctx.output_target = S.lastOutput.target;
        label.push(`output: ${S.lastOutput.target || "ujian terakhir"} (${S.lastOutput.status})`);
      }
      return { ctx, label: label.join(" · ") };
    }
    function refreshCtx() {
      $("#mayaFileLbl").textContent = S.current ? S.current.path : "tiada fail dibuka";
      $("#mayaFile").disabled = !S.current;
      $("#mayaOutLbl").textContent = S.lastOutput && S.lastOutput.text ? `${S.lastOutput.target || "ujian terakhir"} · ${S.lastOutput.status}` : "belum ada ujian";
      $("#mayaOut").disabled = !(S.lastOutput && S.lastOutput.text);
    }
    async function send(text, opts) {
      text = (text || "").trim();
      if (!text || ctrl) return;
      if (!Bridge.available() || !Bridge.ready()) {
        msgs.push({ role: "user", content: text });
        msgs.push({ role: "assistant", error: true, content: Bridge.available()
          ? "Maya belum diaktifkan. Masukkan kunci API Claude dalam app: menu ⋮ › Tetapan AI Maya."
          : "Maya hanya tersedia dalam app Android TestLAB." });
        save(); draw();
        if (Bridge.available()) Bridge.openSettings();
        return;
      }
      const o = opts || { file: $("#mayaFile").checked && !$("#mayaFile").disabled, output: $("#mayaOut").checked && !$("#mayaOut").disabled };
      const { ctx, label } = context(o);
      msgs.push({ role: "user", content: text, ctx: label });
      const reply = { role: "assistant", content: "" };
      msgs.push(reply);
      draw();
      const el = log.lastElementChild;
      el.innerHTML = '<p class="muted"><span class="spin"></span> Maya sedang berfikir…</p>';
      $("#mayaSend").hidden = true; $("#mayaStop").hidden = false;
      let pending = false, stopped = false;
      const paint = () => { pending = false; el.innerHTML = render(reply.content, false) || '<p class="muted"><span class="spin"></span></p>'; const atB = log.scrollHeight - log.scrollTop - log.clientHeight < 80; if (atB) log.scrollTop = log.scrollHeight; };
      ctrl = { stop() { stopped = true; if (this.job) this.job.stop(); if (this.done) this.done(); } };
      try {
        const history = msgs.slice(0, -1).filter((m) => !m.error).map((m) => ({ role: m.role, content: m.content }));
        const payload = await api("POST", "/api/maya/prepare", { messages: history, context: ctx });
        if (!stopped) await new Promise((resolve) => {
          ctrl.done = resolve;
          ctrl.job = Bridge.start(payload, (ev) => {
            if (ev.t === "delta") { reply.content += ev.d; if (!pending) { pending = true; requestAnimationFrame(paint); } }
            else if (ev.t === "err") { reply.content += (reply.content ? "\n\n" : "") + ev.d; reply.error = reply.content === ev.d; }
            else if (ev.t === "end") resolve();
          });
        });
        if (stopped) reply.content += "\n\n_(dihentikan)_";
      } catch (e) {
        reply.content += (reply.content ? "\n\n" : "") + "Ralat: " + e.message; reply.error = true;
      } finally {
        ctrl = null;
        $("#mayaSend").hidden = false; $("#mayaStop").hidden = true;
        if (!reply.content) { reply.content = "Tiada jawapan diterima."; reply.error = true; }
        save(); draw();
      }
    }
    async function saveBlock(btn) {
      const path = btn.dataset.path, code = document.getElementById(btn.dataset.save).textContent;
      const isCurrent = S.current && S.current.path === path;
      const exists = S.files.some((f) => f.path === path);
      if (exists && !confirm(`Ganti seluruh kandungan ${path} dengan versi Maya?` + (isCurrent && S.dirty ? "\n(Suntingan anda yang belum disimpan akan hilang.)" : ""))) return;
      try {
        const push = !!(S.status && S.status.storage && S.status.storage.writable);
        const r = await api("PUT", "/api/file", { path, content: code, push });
        if (isCurrent) setDirty(false);
        await loadFiles();
        await openFile(path);
        btn.textContent = "✔ Disimpan"; btn.disabled = true;
        const where = push ? (r.drive && r.drive.ok ? ` dan ke ${L()}` : ` (gagal ke ${L()}: ${r.drive && r.drive.error})`) : "";
        toast(`${path} disimpan${where}. Tekan Semak sintaks atau Jalankan untuk menguji.`, push && !(r.drive && r.drive.ok) ? "bad" : "ok");
      } catch (e) { toast("Gagal simpan: " + e.message, "bad"); }
    }
    log.addEventListener("click", (e) => {
      const b = e.target.closest("button");
      if (!b) return;
      if (b.dataset.copy) {
        const t = document.getElementById(b.dataset.copy).textContent;
        (navigator.clipboard?.writeText(t) || Promise.reject()).then(() => toast("Disalin.", "ok"), () => {
          const ta = Object.assign(document.createElement("textarea"), { value: t }); document.body.appendChild(ta); ta.select();
          try { document.execCommand("copy"); toast("Disalin.", "ok"); } catch { toast("Gagal menyalin", "bad"); } ta.remove();
        });
      } else if (b.dataset.save) saveBlock(b);
    });
    // Dalam app Android v1.5+, Maya dibuka sebagai panel app sendiri (di ruang bawah senarai fail).
    function native(text) {
      try { if (Bridge.available() && window.TestLabApp.mayaOpenNative) { window.TestLabApp.mayaOpenNative(window.__TL_TOKEN, text || ""); return true; } } catch { /* guna panel portal */ }
      return false;
    }
    function open() { if (native("")) return; $("#maya").hidden = false; document.body.classList.add("maya-open"); refreshCtx(); draw(); setTimeout(() => input.focus(), 50); store.set("maya.open", true); }
    function close() { $("#maya").hidden = true; document.body.classList.remove("maya-open"); store.set("maya.open", false); setTimeout(() => editor.refresh(), 0); }
    $("#mayaBtn").onclick = () => ($("#maya").hidden ? open() : close());
    $("#mayaClose").onclick = close;
    $("#mayaNew").onclick = () => { if (ctrl) ctrl.stop(); msgs = []; save(); draw(); };
    $("#mayaStop").onclick = () => ctrl && ctrl.stop();
    $("#mayaSend").onclick = () => { const t = input.value; input.value = ""; send(t); };
    input.addEventListener("keydown", (e) => { if (e.key === "Enter" && !e.shiftKey && !e.isComposing) { e.preventDefault(); $("#mayaSend").click(); } });
    $$("#mayaQuick [data-q]").forEach((b) => (b.onclick = () => {
      const q = b.dataset.q;
      if (q === "explain") send("Terangkan ralat dalam output ujian terakhir dan cadangkan pembetulan.", { file: true, output: true });
      else if (q === "fix") send("Semak dan baiki fail ini. Berikan kandungan penuh fail yang telah dibaiki.", { file: true, output: true });
      else if (q === "security") send("Semak fail ini untuk isu keselamatan (SQL injection, XSS, kata laluan dalam kod) sebelum dinaikkan ke production.", { file: true, output: false });
      else if (q === "new") { input.value = `Tulis fail baharu ${S.currentDir ? "dalam folder " + S.currentDir + " " : ""}yang `; input.focus(); }
    }));
    return { open, close, refreshCtx, ask(text, opts) { if (native(text)) return; open(); send(text, opts); } };
  })();

  // ------------------------------------------------------------ boot
  document.addEventListener("keydown", (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === "s") { e.preventDefault(); save(); }
  });
  window.addEventListener("beforeunload", (e) => { if (S.dirty) { e.preventDefault(); e.returnValue = ""; } });
  (async () => {
    const q = new URLSearchParams(location.search);
    if (q.get("oauth")) { toast(q.get("oauth") === "ok" ? "Google Drive berjaya disambung." : "OAuth: " + q.get("oauth"), q.get("oauth") === "ok" ? "ok" : "bad"); history.replaceState(null, "", "/"); }
    await loadStatus();
    await loadFiles();
    const last = store.get("lastFile");
    if (last && S.files.some((f) => f.path === last)) openFile(last);
    const v = store.get("view", "work");
    if (v !== "work") switchView(v);
    Bridge.refreshChip();
    if (Bridge.available() && !window.TestLabApp.mayaOpenNative && store.get("maya.open", false) && innerWidth > 900) Maya.open();
    setInterval(loadStatus, 30000);
  })();
})();
