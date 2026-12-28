/* AnuarDoc AI — Intelligence: Claude API client + assistant panel */
'use strict';
(function () {
  const { h, icon } = Nova;

  const LANGS = ['Bahasa Melayu', 'English', '中文 (Chinese)', 'தமிழ் (Tamil)', 'العربية (Arabic)', 'Bahasa Indonesia', '日本語 (Japanese)', '한국어 (Korean)', 'ไทย (Thai)', 'Tiếng Việt', 'Français', 'Deutsch', 'Español', 'हिन्दी (Hindi)'];
  const MODELS = [
    { id: 'claude-sonnet-5-5', label: 'Claude Sonnet 5.5 — fast & smart (recommended)' },
    { id: 'claude-opus-5-5', label: 'Claude Opus 5.5 — most capable' },
    { id: 'claude-haiku-5-5', label: 'Claude Haiku 5.5 — fastest, lowest cost' },
  ];
  const BASE_SYSTEM = 'You are ANUAR Intelligence, the expert document assistant inside AnuarDoc AI, a mobile office app used in Malaysia. You help users read, write, edit, translate, analyse and create documents (Word, PDF, Excel, PowerPoint slides, draw.io diagrams, scanned pages and photos). Be accurate, concise and practical. Reply in the same language the user writes in unless asked otherwise. Never invent facts that are not in the document when answering questions about it.';

  /* ------------------------------------------------------------------ API */
  const ai = {
    LANGS, MODELS,
    hasKey() { return !!Nova.settings.get('apiKey'); },

    async call({ system, messages, maxTokens = 4096, temperature }) {
      const key = Nova.settings.get('apiKey');
      if (!key) {
        const go = await Nova.confirm('Claude API key needed', 'Add your Anthropic API key in Settings to use ANUAR Intelligence. You can create one at console.anthropic.com.', 'Open Settings');
        if (go) { ai.close(); Nova.go('settings'); }
        throw new Error('No Claude API key set');
      }
      const body = { model: Nova.settings.get('model') || 'claude-sonnet-5-5', max_tokens: maxTokens, system: system || BASE_SYSTEM, messages };
      if (temperature != null) body.temperature = temperature;
      const headers = { 'x-api-key': key.trim(), 'anthropic-version': '2023-06-01', 'content-type': 'application/json' };
      if (!Nova.isNative) headers['anthropic-dangerous-direct-browser-access'] = 'true';
      let lastErr;
      for (let attempt = 0; attempt < 3; attempt++) {
        let r;
        try {
          r = await Nova.native.http({ method: 'POST', url: 'https://api.anthropic.com/v1/messages', headers, body: JSON.stringify(body) });
        } catch (e) { lastErr = new Error('Network error: ' + e.message); await Nova.sleep(1500 * (attempt + 1)); continue; }
        let j = null;
        try { j = JSON.parse(r.text); } catch (e) {}
        if (r.status === 200 && j) {
          const text = (j.content || []).filter((c) => c.type === 'text').map((c) => c.text).join('');
          ai.lastStop = j.stop_reason;
          return text;
        }
        const msg = (j && j.error && j.error.message) || ('HTTP ' + r.status);
        if (r.status === 401) throw new Error('Claude API key is invalid. Check Settings.');
        if (r.status === 404 && /model/i.test(msg)) throw new Error('Model not available: ' + body.model + '. Choose another model in Settings.');
        if (r.status === 429 || r.status >= 500) { lastErr = new Error('Claude is busy (' + msg + ')'); await Nova.sleep(2500 * (attempt + 1)); continue; }
        throw new Error('Claude: ' + msg);
      }
      throw lastErr;
    },

    async ask(prompt, opts = {}) {
      return ai.call({ system: opts.system, maxTokens: opts.maxTokens, messages: [{ role: 'user', content: opts.content ? [...opts.content, { type: 'text', text: prompt }] : prompt }] });
    },

    extractJson(text) {
      let t = String(text || '').trim();
      const fence = /```(?:json)?\s*([\s\S]*?)```/i.exec(t);
      if (fence) t = fence[1].trim();
      const first = Math.min(...['{', '['].map((c) => { const i = t.indexOf(c); return i < 0 ? Infinity : i; }));
      if (first === Infinity) throw new Error('AI did not return data');
      const open = t[first], close = open === '{' ? '}' : ']';
      const last = t.lastIndexOf(close);
      return JSON.parse(t.slice(first, last + 1));
    },
    stripFence(text) {
      const t = String(text || '').trim();
      const m = /^```[a-zA-Z]*\s*\n?([\s\S]*?)\n?```\s*$/.exec(t);
      return m ? m[1] : t;
    },
    md(text) { return DOMPurify.sanitize(marked.parse(String(text || ''))); },

    /** Turn image bytes into a Claude image block, downscaled to <=1568px. */
    async imageBlock(bytes, mime = 'image/jpeg') {
      const blob = new Blob([bytes], { type: mime });
      const bmp = await createImageBitmap(blob);
      const scale = Math.min(1, 1568 / Math.max(bmp.width, bmp.height));
      const c = document.createElement('canvas');
      c.width = Math.round(bmp.width * scale); c.height = Math.round(bmp.height * scale);
      c.getContext('2d').drawImage(bmp, 0, 0, c.width, c.height);
      const data = c.toDataURL('image/jpeg', 0.86).split(',')[1];
      return { type: 'image', source: { type: 'base64', media_type: 'image/jpeg', data } };
    },
    pdfBlock(bytes) { return { type: 'document', source: { type: 'base64', media_type: 'application/pdf', data: Nova.b64.fromBytes(bytes) } }; },

    /** Split long HTML into chunks of top-level blocks (~maxChars each). */
    chunkHtml(html, maxChars = 7000) {
      const box = document.createElement('div');
      box.innerHTML = html;
      const chunks = [];
      let cur = '';
      for (const node of Array.from(box.childNodes)) {
        const s = node.nodeType === 1 ? node.outerHTML : Nova.esc(node.textContent);
        if (cur && cur.length + s.length > maxChars) { chunks.push(cur); cur = ''; }
        cur += s;
      }
      if (cur.trim()) chunks.push(cur);
      return chunks;
    },

    /** Apply an instruction to HTML while preserving markup. */
    async transformHtml(html, instruction, onProgress) {
      const chunks = ai.chunkHtml(html);
      const out = [];
      for (let i = 0; i < chunks.length; i++) {
        onProgress && onProgress(i, chunks.length);
        const res = await ai.call({
          maxTokens: 12000,
          system: BASE_SYSTEM + '\nYou transform HTML fragments. Apply the instruction ONLY to human-readable text. Keep every HTML tag, attribute, table structure, list structure, image and link exactly as-is. Output ONLY the transformed HTML fragment — no explanations, no markdown fences.',
          messages: [{ role: 'user', content: `Instruction: ${instruction}\n\nHTML fragment (${i + 1}/${chunks.length}):\n${chunks[i]}` }],
        });
        out.push(ai.stripFence(res));
      }
      onProgress && onProgress(chunks.length, chunks.length);
      return out.join('\n');
    },

    /** Apply an instruction to a {key: text} map; returns same keys. Batches large maps. */
    async transformMap(map, instruction, onProgress, what = 'texts') {
      const keys = Object.keys(map).filter((k) => String(map[k]).trim() && /\p{L}/u.test(String(map[k])));
      const batches = [];
      let cur = {}, size = 0;
      for (const k of keys) {
        const v = String(map[k]);
        if (size + v.length > 6000 && Object.keys(cur).length) { batches.push(cur); cur = {}; size = 0; }
        cur[k] = v; size += v.length + k.length + 8;
      }
      if (Object.keys(cur).length) batches.push(cur);
      const result = {};
      for (let i = 0; i < batches.length; i++) {
        onProgress && onProgress(i, batches.length);
        const res = await ai.call({
          maxTokens: 12000,
          system: BASE_SYSTEM + `\nYou transform ${what} given as a JSON object. Apply the instruction to every value. Keep keys identical. Keep any HTML tags inside values intact. Keep numbers, codes, URLs and email addresses unchanged. Output ONLY the JSON object.`,
          messages: [{ role: 'user', content: `Instruction: ${instruction}\n\nJSON:\n${JSON.stringify(batches[i])}` }],
        });
        Object.assign(result, ai.extractJson(res));
      }
      onProgress && onProgress(batches.length, batches.length);
      return result;
    },

    instructions: {
      translate: (lang) => `Translate into ${lang}. Keep names of people, organisations, product codes, numbers, dates and URLs unchanged. Use natural, professional ${lang}.`,
      proofread: 'Correct spelling, grammar, punctuation and capitalisation. Keep the meaning, tone and language unchanged.',
      formal: 'Rewrite in a formal, professional business tone, in the same language. Keep all facts.',
      simplify: 'Rewrite to be clearer, shorter and easier to read, in the same language. Keep all facts.',
      friendly: 'Rewrite in a warm, friendly tone, in the same language. Keep all facts.',
    },

    /* ---------------------------------------------------------------- generators */
    async generate(kind, prompt, extra = {}) {
      const ctx = extra.context ? `\n\nSource material:\n"""\n${String(extra.context).slice(0, 60000)}\n"""` : '';
      const content = extra.content || null;
      if (kind === 'docx') {
        const res = await ai.call({
          maxTokens: 16000,
          system: BASE_SYSTEM + '\nYou write complete, well-structured documents. Output ONLY clean semantic HTML body content using h1, h2, h3, p, ul, ol, li, table, thead, tbody, tr, th, td, b, i, u, br. Do not include <html>, <head>, <style>, scripts, or markdown fences. Tables must have header rows. For Malaysian formal letters use the standard local format.',
          messages: [{ role: 'user', content: content ? [...content, { type: 'text', text: prompt + ctx }] : prompt + ctx }],
        });
        return { html: ai.stripFence(res) };
      }
      if (kind === 'sheet') {
        const res = await ai.call({
          maxTokens: 16000,
          system: BASE_SYSTEM + '\nYou build spreadsheets. Output ONLY JSON: {"sheets":[{"name":"Sheet name","rows":[["Header A","Header B"],["text",123,"=SUM(B2:B5)"]]}]}. Numbers must be JSON numbers (no currency symbols or thousands separators). Formulas are strings starting with "=" using A1 references that match the row/column positions exactly (row 1 is the header row). Keep sheet names under 31 characters.',
          messages: [{ role: 'user', content: content ? [...content, { type: 'text', text: prompt + ctx }] : prompt + ctx }],
        });
        return ai.extractJson(res);
      }
      if (kind === 'slides') {
        const res = await ai.call({
          maxTokens: 16000,
          system: BASE_SYSTEM + '\nYou design presentation decks. Output ONLY JSON: {"title":"Deck title","theme":"nova|aurora|corporate|minimal|malaysia","slides":[{"layout":"title|section|content|two|quote","title":"...","subtitle":"(title/section/quote layouts)","bullets":["short bullet", "..."],"bullets2":["(two layout: right column)"],"notes":"speaker notes"}]}. 6-12 slides unless asked otherwise. Max 6 bullets per slide, max ~12 words per bullet. Start with a title slide and end with a summary or closing slide.',
          messages: [{ role: 'user', content: content ? [...content, { type: 'text', text: prompt + ctx }] : prompt + ctx }],
        });
        return ai.extractJson(res);
      }
      if (kind === 'drawio') {
        const res = await ai.call({
          maxTokens: 16000,
          system: BASE_SYSTEM + `\nYou create draw.io (diagrams.net) diagrams. Output ONLY one <mxGraphModel> XML element — no markdown, no explanation.
Rules: <mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/> ...cells... </root></mxGraphModel>.
Vertices: <mxCell id="n2" value="Label" style="rounded=1;whiteSpace=wrap;html=1;fillColor=#dae8fc;strokeColor=#6c8ebf;" vertex="1" parent="1"><mxGeometry x="40" y="40" width="160" height="60" as="geometry"/></mxCell>
Edges: <mxCell id="e1" style="edgeStyle=orthogonalEdgeStyle;rounded=1;html=1;endArrow=block;" edge="1" parent="1" source="n2" target="n3"><mxGeometry relative="1" as="geometry"/></mxCell>
Use rhombus style for decisions, ellipse for start/end, swimlanes for org/process lanes where helpful. Lay shapes out on a clean grid with at least 40px gaps and no overlaps. Unique ids. Escape &, <, > and quotes inside value attributes.`,
          messages: [{ role: 'user', content: prompt + ctx }],
        });
        const xml = ai.stripFence(res);
        const m = /<mxGraphModel[\s\S]*<\/mxGraphModel>/.exec(xml) || /<mxfile[\s\S]*<\/mxfile>/.exec(xml);
        if (!m) throw new Error('AI did not return a diagram');
        const test = new DOMParser().parseFromString(m[0], 'application/xml');
        if (test.getElementsByTagName('parsererror').length) throw new Error('AI diagram XML was invalid — try again');
        return { xml: m[0] };
      }
      throw new Error('Unknown kind ' + kind);
    },
  };
  Nova.ai = ai;

  /* ------------------------------------------------------------------ PANEL */
  let sheet, scrim, logEl, quickEl, langEl, inputEl, sendBtn, subEl;
  let history = [];
  let busy = false;
  let mode = 'chat';
  let ctxKey = '';

  function currentAI() {
    const inst = Nova.current && Nova.current.instance;
    return inst && inst.ai ? inst.ai : null;
  }

  function build() {
    sheet = document.getElementById('ai-sheet');
    scrim = document.getElementById('scrim');
    sheet.innerHTML = '';
    subEl = h('small');
    sheet.append(
      h('div', { class: 'ai-head' }, h('div', { class: 'mini-orb' }), h('h3', null, 'INTELLIGENCE', subEl),
        Nova.iconBtn(icon.refresh, 'New conversation', () => { history = []; logEl.innerHTML = ''; greet(); }),
        Nova.iconBtn(icon.close, 'Close', () => ai.close())),
      (quickEl = h('div', { class: 'ai-quick' })),
      (langEl = h('div', { class: 'lang-row hidden' })),
      (logEl = h('div', { class: 'ai-log' })),
      h('div', { class: 'ai-input' },
        (inputEl = h('textarea', { rows: 1, placeholder: 'Ask anything about this document…' })),
        (sendBtn = h('button', { class: 'send', html: icon.send, 'aria-label': 'Send', onclick: () => send() }))));
    inputEl.addEventListener('input', () => { inputEl.style.height = 'auto'; inputEl.style.height = Math.min(130, inputEl.scrollHeight) + 'px'; });
    scrim.addEventListener('click', () => ai.close());
    document.getElementById('orb').addEventListener('click', () => { Nova.native.haptic(); ai.open(); });
  }

  function setBusy(b) {
    busy = b;
    document.getElementById('orb').classList.toggle('busy', b);
    sendBtn.disabled = b;
    quickEl.querySelectorAll('button').forEach((x) => (x.disabled = b));
  }

  function addMsg(kind, content, isHtml) {
    const m = h('div', { class: 'msg ' + kind });
    if (isHtml) m.innerHTML = content; else m.textContent = content;
    logEl.append(m);
    logEl.scrollTop = logEl.scrollHeight;
    return m;
  }
  function thinking(text = 'Thinking') {
    const m = h('div', { class: 'msg ai thinking' }, h('span', { class: 'dots', html: '<span></span><span></span><span></span>' }), h('span', { class: 'tt' }, text));
    logEl.append(m); logEl.scrollTop = logEl.scrollHeight;
    return m;
  }

  function greet() {
    const a = currentAI();
    if (a) addMsg('sys', `Connected to “${a.name()}”. Tap ✦ Recommend for smart suggestions, or ask me anything.`);
    else addMsg('sys', 'Create a document, spreadsheet, slides or diagram with AI — or just ask a question.');
    if (!ai.hasKey()) addMsg('sys', '⚠ Add your Claude API key in Settings to activate Intelligence.');
  }

  function chips() {
    quickEl.innerHTML = '';
    langEl.classList.add('hidden');
    const a = currentAI();
    const add = (label, fn, feat) => quickEl.append(h('button', { class: 'chip' + (feat ? ' feat' : ''), onclick: fn }, label));
    if (!a) {
      subEl.textContent = 'Create • ' + (Nova.settings.get('model') || '');
      const setMode = (m, ph) => { mode = m; inputEl.placeholder = ph; quickEl.querySelectorAll('.chip').forEach((c) => c.classList.toggle('sel', c.dataset.m === m)); inputEl.focus(); };
      const mk = (m, label, ph) => { const b = h('button', { class: 'chip', 'data-m': m, onclick: () => setMode(m, ph) }, label); quickEl.append(b); };
      mk('chat', '💬 Chat', 'Ask anything…');
      mk('docx', '📄 New Document', 'e.g. Surat permohonan cuti tahunan 3 hari kepada pengurus…');
      mk('sheet', '📊 New Spreadsheet', 'e.g. Monthly budget for a family of 4 in KL with totals…');
      mk('slides', '🖥 New Slides', 'e.g. 8-slide pitch on workplace safety for new staff…');
      mk('drawio', '🔷 New Diagram', 'e.g. Flowchart for staff leave approval process…');
      if (!['chat', 'docx', 'sheet', 'slides', 'drawio'].includes(mode)) mode = 'chat';
      quickEl.querySelector(`[data-m="${mode}"]`).click();
      return;
    }
    mode = 'doc';
    subEl.textContent = a.name() + ' • ' + (Nova.settings.get('model') || '');
    inputEl.placeholder = 'Ask about this ' + (Nova.types[a.kind] ? Nova.types[a.kind].label.toLowerCase() : 'file') + '…';
    add('✦ Recommend', recommend, true);
    if (a.transform) {
      add('🌐 Translate', () => { langEl.classList.toggle('hidden'); });
      add('✓ Proofread', () => runTransform('proofread'));
      add('👔 Formal', () => runTransform('formal'));
      add('✂ Simplify', () => runTransform('simplify'));
    }
    add('∑ Summarize', () => chat('Summarize this document in clear bullet points, then give a one-line takeaway.', 'Summarize'));
    add('🔑 Key points', () => chat('List the key facts, dates, amounts, names and action items in this document.', 'Key points'));
    for (const x of a.actions || []) add(x.label, () => runAction(x));
    langEl.innerHTML = '';
    for (const l of LANGS) langEl.append(h('button', { class: 'chip' + (l === Nova.settings.get('lang') ? ' sel' : ''), onclick: () => { langEl.classList.add('hidden'); runTransform('translate', l); } }, l));
  }

  async function docContext(a) {
    const ctx = await a.context();
    const parts = [];
    if (ctx.images) for (const im of ctx.images) parts.push(im);
    if (ctx.pdf) parts.push(ai.pdfBlock(ctx.pdf));
    const text = (ctx.text || '').slice(0, 80000);
    const desc = `Document: "${a.name()}" (${Nova.types[a.kind] ? Nova.types[a.kind].label : a.kind})` + (ctx.note ? `\n${ctx.note}` : '');
    parts.push({ type: 'text', text: `${desc}\n<document>\n${text || '(content provided above as images/PDF)'}\n</document>` + (ctx.selection ? `\n<selection>\n${ctx.selection}\n</selection>` : '') });
    return parts;
  }

  async function chat(prompt, label) {
    if (busy || !prompt.trim()) return;
    const a = currentAI();
    addMsg('me', label || prompt);
    const th = thinking();
    setBusy(true);
    try {
      let messages;
      const turn = { role: 'user', content: prompt };
      if (a) {
        const ctx = await docContext(a);
        messages = [{ role: 'user', content: ctx }, { role: 'assistant', content: 'I have read the document. What would you like to do?' }, ...history.slice(-12), turn];
      } else messages = [...history.slice(-12), turn];
      const text = await ai.call({ messages, maxTokens: 8000 });
      history.push(turn, { role: 'assistant', content: text });
      th.remove();
      const m = addMsg('ai', ai.md(text), true);
      answerActions(m, text);
    } catch (e) { th.remove(); addMsg('sys', '⚠ ' + e.message); }
    setBusy(false);
  }

  function answerActions(m, text) {
    const a = currentAI();
    const acts = h('div', { class: 'acts' });
    acts.append(h('button', { class: 'btn sm', onclick: () => { navigator.clipboard && navigator.clipboard.writeText(text); Nova.toast('Copied'); } }, 'Copy'));
    if (a && a.insert) acts.append(h('button', { class: 'btn sm', onclick: async () => { await a.insert(text); Nova.toast('Inserted', 'ok'); } }, 'Insert into ' + (Nova.types[a.kind] ? Nova.types[a.kind].label.toLowerCase() : 'file')));
    acts.append(h('button', { class: 'btn sm', onclick: () => { ai.close(); Nova.openNew('docx', { name: 'AI answer', html: ai.md(text) }); } }, 'Save as document'));
    if (/\|.+\|\s*\n\s*\|[-:| ]+\|/.test(text)) acts.append(h('button', { class: 'btn sm', onclick: () => { ai.close(); Nova.openNew('sheet', { name: 'AI table', data: mdTables(text) }); } }, 'Table → Excel'));
    m.append(acts);
  }

  function mdTables(text) {
    const sheets = [];
    const lines = text.split('\n');
    let cur = null;
    for (const line of lines) {
      if (/^\s*\|.*\|\s*$/.test(line)) {
        if (/^\s*\|[\s:|-]+\|\s*$/.test(line)) continue;
        const cells = line.trim().replace(/^\||\|$/g, '').split('|').map((c) => c.trim().replace(/\*\*/g, ''));
        if (!cur) { cur = { name: 'Table ' + (sheets.length + 1), rows: [] }; sheets.push(cur); }
        cur.rows.push(cells.map((c) => (/^-?[\d,]*\.?\d+$/.test(c) ? parseFloat(c.replace(/,/g, '')) : c)));
      } else cur = null;
    }
    return { sheets };
  }

  async function runTransform(kind, lang) {
    const a = currentAI();
    if (!a || !a.transform || busy) return;
    if (kind === 'translate') Nova.settings.set('lang', lang);
    const instr = kind === 'translate' ? ai.instructions.translate(lang) : ai.instructions[kind];
    const label = kind === 'translate' ? 'Translate → ' + lang : { proofread: 'Proofread', formal: 'Formal tone', simplify: 'Simplify' }[kind];
    addMsg('me', label);
    const m = addMsg('ai', '');
    const tt = h('div', null, 'Working…');
    const bar = h('div', { class: 'progress' }, h('i'));
    m.append(tt, bar);
    setBusy(true);
    try {
      const snap = a.snapshot ? await a.snapshot() : null;
      const res = await a.transform(instr, (i, n) => { tt.textContent = n > 1 ? `Working… part ${Math.min(i + 1, n)} of ${n}` : 'Working…'; bar.firstChild.style.width = Math.round((i / Math.max(n, 1)) * 100) + '%'; }, { kind, lang });
      bar.firstChild.style.width = '100%';
      tt.textContent = (res && res.message) || (label + ' — done ✓');
      if (snap != null && a.restore) m.append(h('div', { class: 'acts' }, h('button', { class: 'btn sm', onclick: async (e) => { await a.restore(snap); e.target.disabled = true; Nova.toast('Undone'); } }, 'Undo')));
    } catch (e) { tt.textContent = '⚠ ' + e.message; }
    setBusy(false);
  }

  async function runAction(x) {
    const a = currentAI();
    if (busy) return;
    if (x.prompt) return chat(typeof x.prompt === 'function' ? await x.prompt() : x.prompt, x.label);
    addMsg('me', x.label);
    const th = thinking();
    setBusy(true);
    try {
      const r = await x.run((t) => { th.querySelector('.tt').textContent = t; });
      th.remove();
      if (r && r.text) { const m = addMsg('ai', ai.md(r.text), true); answerActions(m, r.text); }
      else {
        const m = addMsg('ai', (r && r.message) || 'Done ✓');
        if (r && r.undo != null && a && a.restore) m.append(h('div', { class: 'acts' }, h('button', { class: 'btn sm', onclick: async (e) => { await a.restore(r.undo); e.target.disabled = true; Nova.toast('Undone'); } }, 'Undo')));
      }
      if (r && r.close) ai.close();
    } catch (e) { th.remove(); addMsg('sys', '⚠ ' + e.message); }
    setBusy(false);
  }

  async function recommend() {
    const a = currentAI();
    if (!a || busy) return;
    addMsg('me', '✦ Recommend');
    const th = thinking('Analysing document');
    setBusy(true);
    try {
      const ctx = await docContext(a);
      const extra = (a.actions || []).map((x) => `"${x.id}" (${x.label})`).join(', ');
      const res = await ai.call({
        maxTokens: 3000,
        messages: [{ role: 'user', content: [...ctx, { type: 'text', text:
`Analyse this document and recommend the most useful edits for the user. The user's preferred translation language is ${Nova.settings.get('lang')}.
Return ONLY JSON:
{"language":"detected language","doc_kind":"what this document is (e.g. formal letter, invoice, minutes, budget)","summary":"one sentence","quality":"short assessment of writing/format quality","recommendations":[{"title":"short title","why":"one sentence reason","action":ACTION}]}
ACTION is one of: {"type":"translate","lang":"<language>"} | {"type":"proofread"} | {"type":"formal"} | {"type":"simplify"} | {"type":"summarize"} | {"type":"convert","to":"docx|sheet|slides|drawio"} | {"type":"ask","prompt":"<a request to run on this document>"}${extra ? ' | {"type":"tool","id":<one of ' + extra + '>}' : ''}.
Give 3-6 recommendations ordered by usefulness. Recommend translation when the document is not in ${Nova.settings.get('lang')} or when a bilingual version would help. Recommend "convert" when another file type would suit the content better (e.g. tables → sheet, process → drawio, report → slides).` }] }],
      });
      const j = ai.extractJson(res);
      th.remove();
      const m = addMsg('ai', `<div class="rec" style="margin-top:0"><span class="tag">${Nova.esc(j.doc_kind || 'Document')} • ${Nova.esc(j.language || '')}</span><p style="margin-top:6px!important;color:var(--text)">${Nova.esc(j.summary || '')}</p><p>${Nova.esc(j.quality || '')}</p></div>`, true);
      for (const r of j.recommendations || []) {
        const card = h('div', { class: 'rec' }, h('b', null, r.title || ''), h('p', null, r.why || ''));
        const act = r.action || {};
        const btn = h('button', { class: 'btn sm primary', onclick: () => applyRec(act) }, actLabel(act));
        card.append(btn);
        m.append(card);
      }
    } catch (e) { th.remove(); addMsg('sys', '⚠ ' + e.message); }
    setBusy(false);
  }
  function actLabel(act) {
    return ({ translate: 'Translate → ' + (act.lang || ''), proofread: 'Proofread', formal: 'Make formal', simplify: 'Simplify', summarize: 'Summarize', convert: 'Convert → ' + ((Nova.types[act.to] || {}).label || act.to), ask: 'Run', tool: 'Run' })[act.type] || 'Apply';
  }
  async function applyRec(act) {
    const a = currentAI();
    if (!a) return;
    switch (act.type) {
      case 'translate': return runTransform('translate', act.lang || Nova.settings.get('lang'));
      case 'proofread': case 'formal': case 'simplify':
        if (a.transform) return runTransform(act.type);
        return chat(ai.instructions[act.type] + ' Show the improved text.', act.type);
      case 'summarize': return chat('Summarize this document in clear bullet points, then give a one-line takeaway.', 'Summarize');
      case 'convert': return convertTo(act.to);
      case 'ask': return chat(act.prompt || 'Help me improve this document.', act.prompt);
      case 'tool': { const x = (a.actions || []).find((y) => y.id === act.id); if (x) return runAction(x); return; }
    }
  }

  async function convertTo(kind) {
    const a = currentAI();
    if (!a || busy) return;
    addMsg('me', 'Convert → ' + ((Nova.types[kind] || {}).label || kind));
    const th = thinking('Converting');
    setBusy(true);
    try {
      const ctx = await a.context();
      const content = [];
      if (ctx.images) content.push(...ctx.images);
      if (ctx.pdf) content.push(ai.pdfBlock(ctx.pdf));
      const prompts = {
        docx: 'Convert this content into a clean, well-formatted document. Preserve all text, headings, lists and tables.',
        sheet: 'Extract all tabular / numeric data from this content into spreadsheet sheets with clear headers. Add totals with formulas where sensible.',
        slides: 'Turn this content into a clear presentation deck.',
        drawio: 'Turn the process, structure or relationships described in this content into a clear diagram.',
      };
      const data = await ai.generate(kind, prompts[kind], { context: ctx.text, content: content.length ? content : null });
      th.remove();
      ai.close();
      Nova.openNew(kind, Object.assign({ name: Nova.baseName(a.name()) + ' (AI)' }, kind === 'sheet' ? { data } : kind === 'slides' ? { deck: data } : data));
    } catch (e) { th.remove(); addMsg('sys', '⚠ ' + e.message); }
    setBusy(false);
  }
  ai.convertTo = convertTo;

  async function create(kind, prompt) {
    addMsg('me', prompt);
    const th = thinking('Creating ' + Nova.types[kind].label.toLowerCase());
    setBusy(true);
    try {
      const data = await ai.generate(kind, prompt);
      th.remove();
      ai.close();
      const name = (kind === 'slides' && data.title) ? data.title : prompt.replace(/^(e\.g\.\s*)/i, '').slice(0, 40).replace(/[\\/:*?"<>|]/g, '').trim() || 'Untitled';
      Nova.openNew(kind, Object.assign({ name }, kind === 'sheet' ? { data } : kind === 'slides' ? { deck: data } : data));
    } catch (e) { th.remove(); addMsg('sys', '⚠ ' + e.message); }
    setBusy(false);
  }

  function send() {
    const text = inputEl.value.trim();
    if (!text || busy) return;
    inputEl.value = ''; inputEl.style.height = 'auto';
    if (!currentAI() && ['docx', 'sheet', 'slides', 'drawio'].includes(mode)) return create(mode, text);
    return chat(text);
  }

  ai.open = (preset) => {
    if (!sheet) build();
    const a = currentAI();
    const key = a ? a.name() + '|' + a.kind : 'home';
    if (key !== ctxKey) { ctxKey = key; history = []; logEl.innerHTML = ''; greet(); }
    chips();
    sheet.classList.add('show'); scrim.classList.add('show');
    if (preset && preset.mode) { const c = quickEl.querySelector(`[data-m="${preset.mode}"]`); if (c) c.click(); }
    if (preset && preset.recommend) recommend();
  };
  ai.close = () => { if (!sheet) return; sheet.classList.remove('show'); scrim.classList.remove('show'); inputEl.blur(); };
  ai.isOpen = () => !!sheet && sheet.classList.contains('show');
  ai.onViewChange = () => { if (ai.isOpen()) ai.close(); };
  ai.chat = chat;

  document.addEventListener('DOMContentLoaded', build);
})();
