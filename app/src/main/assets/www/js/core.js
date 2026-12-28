/* AnuarDoc AI — core: native bridge, utilities, UI primitives, router */
'use strict';
const Nova = (window.Nova = window.Nova || {});

/* ============================================================ bytes / base64 */
Nova.b64 = {
  fromBytes(bytes) {
    if (bytes instanceof ArrayBuffer) bytes = new Uint8Array(bytes);
    let s = '';
    const CH = 0x8000;
    for (let i = 0; i < bytes.length; i += CH) s += String.fromCharCode.apply(null, bytes.subarray(i, i + CH));
    return btoa(s);
  },
  toBytes(b64) {
    const bin = atob(b64);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  },
  fromText(t) { return Nova.b64.fromBytes(new TextEncoder().encode(t)); },
};
Nova.text = {
  enc: (s) => new TextEncoder().encode(s),
  dec: (b) => new TextDecoder().decode(b),
};

/* ============================================================ native bridge */
const NN = window.NovaNative;
Nova.isNative = !!(NN && NN.isNative && NN.isNative());
let _cbSeq = 0;
const _pending = {};
window.__novaCb = (id) => {
  const raw = NN.take(id);
  const fn = _pending[id];
  delete _pending[id];
  if (fn) { try { fn(JSON.parse(raw)); } catch (e) { fn({ error: String(e) }); } }
};
function callNative(method, ...args) {
  return new Promise((resolve) => {
    const id = 'c' + (++_cbSeq) + 'x' + Date.now();
    _pending[id] = resolve;
    NN[method](...args, id);
  });
}

Nova._callNative = callNative;
Nova.native = {
  /** {method,url,headers,body:string|Uint8Array,responseType:'text'|'bytes'} → {status,headers,text|bytes} */
  async http(req) {
    if (Nova.isNative) {
      const r = { method: req.method || 'GET', url: req.url, headers: req.headers || {}, responseType: req.responseType === 'bytes' ? 'base64' : 'text' };
      if (req.body instanceof Uint8Array) r.bodyB64 = Nova.b64.fromBytes(req.body);
      else if (typeof req.body === 'string') r.bodyText = req.body;
      const res = await callNative('http', JSON.stringify(r));
      if (!res || res.error) throw new Error(res ? res.error : 'Network error');
      return { status: res.status, statusText: res.statusText, headers: res.headers || {}, text: res.bodyText, bytes: res.bodyB64 != null ? Nova.b64.toBytes(res.bodyB64) : undefined };
    }
    const resp = await fetch(req.url, { method: req.method || 'GET', headers: req.headers, body: req.body });
    const headers = {};
    resp.headers.forEach((v, k) => (headers[k] = v));
    const out = { status: resp.status, statusText: resp.statusText, headers };
    if (req.responseType === 'bytes') out.bytes = new Uint8Array(await resp.arrayBuffer());
    else out.text = await resp.text();
    return out;
  },

  /** → [{name,mime,bytes}] (empty when cancelled) */
  async openFiles(accept = [], multiple = false) {
    if (Nova.isNative) {
      const r = await callNative('openFile', accept.join(','), !!multiple);
      if (!r || r.cancelled) return [];
      if (r.error) throw new Error(r.error);
      return r.files.map((f) => ({ name: f.name, mime: f.mime, bytes: Nova.b64.toBytes(f.b64) }));
    }
    return new Promise((resolve) => {
      const inp = document.createElement('input');
      inp.type = 'file';
      inp.multiple = !!multiple;
      if (accept.length) inp.accept = accept.join(',');
      inp.onchange = async () => {
        const out = [];
        for (const f of inp.files) out.push({ name: f.name, mime: f.type, bytes: new Uint8Array(await f.arrayBuffer()) });
        resolve(out);
      };
      inp.click();
    });
  },

  async saveToDevice(name, mime, bytes) {
    if (Nova.isNative) {
      const r = await callNative('saveFile', name, mime, Nova.b64.fromBytes(bytes));
      if (r.error) throw new Error(r.error);
      return !r.cancelled;
    }
    const a = document.createElement('a');
    a.href = URL.createObjectURL(new Blob([bytes], { type: mime }));
    a.download = name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 4000);
    return true;
  },

  share(name, mime, bytes) {
    if (Nova.isNative) return NN.shareFile(name, mime, Nova.b64.fromBytes(bytes));
    if (navigator.share) {
      const file = new File([bytes], name, { type: mime });
      return navigator.share({ files: [file] }).catch(() => {});
    }
    return Nova.native.saveToDevice(name, mime, bytes);
  },

  /** → {pages:[Uint8Array jpeg], pdf:Uint8Array|null} or null when cancelled */
  async scan(pageLimit = 30) {
    if (Nova.isNative) {
      const r = await callNative('scan', pageLimit);
      if (!r || r.cancelled) return null;
      if (r.error) throw new Error(r.error);
      return { pages: (r.pages || []).map(Nova.b64.toBytes), pdf: r.pdfB64 ? Nova.b64.toBytes(r.pdfB64) : null };
    }
    const files = await Nova.native.openFiles(['image/*'], true);
    if (!files.length) return null;
    return { pages: files.map((f) => f.bytes), pdf: null };
  },

  printHtml(html, jobName) {
    if (Nova.isNative) return NN.printHtml(html, jobName || 'AnuarDoc');
    const f = document.createElement('iframe');
    f.style.cssText = 'position:fixed;width:0;height:0;border:0;right:0;bottom:0';
    document.body.appendChild(f);
    f.contentDocument.open(); f.contentDocument.write(html); f.contentDocument.close();
    setTimeout(() => { f.contentWindow.print(); setTimeout(() => f.remove(), 2000); }, 400);
  },

  pref(key, value) {
    if (value === undefined) return Nova.isNative ? NN.getPref(key) : (localStorage.getItem('nova:' + key) || '');
    if (Nova.isNative) NN.setPref(key, String(value)); else localStorage.setItem('nova:' + key, String(value));
  },

  /** Print a ready-made PDF through Android's print service (printer or "Save as PDF"). */
  printPdf(bytes, jobName) {
    if (Nova.isNative) return NN.printPdf(Nova.b64.fromBytes(bytes), jobName || 'AnuarDoc');
    const url = URL.createObjectURL(new Blob([bytes], { type: 'application/pdf' }));
    const f = document.createElement('iframe');
    f.style.cssText = 'position:fixed;width:0;height:0;border:0;right:0;bottom:0';
    f.src = url;
    f.onload = () => { try { f.contentWindow.print(); } catch (e) { window.open(url); } setTimeout(() => { f.remove(); URL.revokeObjectURL(url); }, 60000); };
    document.body.appendChild(f);
  },
  toastNative(msg) { if (Nova.isNative) NN.toast(msg); },
  haptic() { try { if (Nova.isNative) NN.haptic(); else if (navigator.vibrate) navigator.vibrate(10); } catch (e) {} },
  version() { return Nova.isNative ? NN.appVersion() : 'web-preview'; },
};

/* ------------------------------------------------ private library (on-device app storage) */
Nova.library = {
  async list() {
    if (Nova.isNative) return JSON.parse(NN.libList());
    const idx = JSON.parse(localStorage.getItem('nova:lib:index') || '[]');
    return idx.sort((a, b) => b.mtime - a.mtime);
  },
  async read(name) {
    if (Nova.isNative) {
      const r = await callNative('libRead', name);
      if (r.error) throw new Error(r.error);
      return Nova.b64.toBytes(r.b64);
    }
    const b = localStorage.getItem('nova:lib:f:' + name);
    if (b == null) throw new Error('Not found');
    return Nova.b64.toBytes(b);
  },
  async write(name, bytes) {
    if (Nova.isNative) {
      const r = await callNative('libWrite', name, Nova.b64.fromBytes(bytes));
      if (r.error) throw new Error(r.error);
      return;
    }
    localStorage.setItem('nova:lib:f:' + name, Nova.b64.fromBytes(bytes));
    const idx = JSON.parse(localStorage.getItem('nova:lib:index') || '[]').filter((x) => x.name !== name);
    idx.push({ name, size: bytes.length, mtime: Date.now() });
    localStorage.setItem('nova:lib:index', JSON.stringify(idx));
  },
  async remove(name) {
    if (Nova.isNative) return NN.libDelete(name);
    localStorage.removeItem('nova:lib:f:' + name);
    const idx = JSON.parse(localStorage.getItem('nova:lib:index') || '[]').filter((x) => x.name !== name);
    localStorage.setItem('nova:lib:index', JSON.stringify(idx));
  },
};

/* ============================================================ settings */
Nova.settings = {
  defaults: {
    apiKey: '',
    model: 'claude-sonnet-5-5',
    lang: 'Bahasa Melayu',
    cloudUrl: (NN && NN.defaultCloudUrl) ? NN.defaultCloudUrl() : '',
    cloudPass: '',
    author: '',
    updateRepo: '',
    ghToken: '',
    autoUpdate: 'on',
  },
  get(k) { const v = Nova.native.pref(k); return v === '' || v == null ? this.defaults[k] : v; },
  set(k, v) { Nova.native.pref(k, v); },
};

/* ============================================================ file types */
Nova.types = {
  docx: { label: 'Document', short: 'DOC', c: '#3b8cff', mime: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document' },
  pdf: { label: 'PDF', short: 'PDF', c: '#ff5470', mime: 'application/pdf' },
  sheet: { label: 'Spreadsheet', short: 'XLS', c: '#3ddc97', mime: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' },
  slides: { label: 'Slides', short: 'PPT', c: '#ff9f43', mime: 'application/vnd.openxmlformats-officedocument.presentationml.presentation' },
  drawio: { label: 'Diagram', short: 'DIO', c: '#f8c537', mime: 'application/vnd.jgraph.mxfile' },
  image: { label: 'Picture', short: 'IMG', c: '#ff3df2', mime: 'image/jpeg' },
  text: { label: 'Text', short: 'TXT', c: '#8a93c2', mime: 'text/plain' },
  folder: { label: 'Folder', short: '', c: '#22e4ff' },
  other: { label: 'File', short: 'FILE', c: '#5b6392' },
};
Nova.ext = (name) => { const m = /\.([^.]+)$/.exec(name || ''); return m ? m[1].toLowerCase() : ''; };
Nova.baseName = (name) => (name || '').replace(/\.[^.]+$/, '');
Nova.typeOf = (name) => {
  const n = (name || '').toLowerCase();
  if (n.endsWith('.drawio') || n.endsWith('.dio') || n.endsWith('.drawio.xml')) return 'drawio';
  const e = Nova.ext(n);
  if (e === 'pdf') return 'pdf';
  if (['docx', 'docm', 'dotx'].includes(e)) return 'docx';
  if (['xlsx', 'xls', 'xlsm', 'csv', 'ods', 'tsv'].includes(e)) return 'sheet';
  if (['pptx', 'ppsx'].includes(e)) return 'slides';
  if (['jpg', 'jpeg', 'png', 'webp', 'gif', 'bmp', 'heic'].includes(e)) return 'image';
  if (['txt', 'md', 'html', 'htm', 'rtf'].includes(e)) return 'text';
  if (e === 'xml') return 'drawio';
  return 'other';
};
Nova.mimeOf = (name) => {
  const e = Nova.ext(name);
  return ({
    pdf: 'application/pdf', docx: Nova.types.docx.mime, xlsx: Nova.types.sheet.mime, xls: 'application/vnd.ms-excel', csv: 'text/csv',
    pptx: Nova.types.slides.mime, drawio: 'application/vnd.jgraph.mxfile', xml: 'application/xml', png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg',
    svg: 'image/svg+xml', txt: 'text/plain', md: 'text/markdown', html: 'text/html', json: 'application/json',
  })[e] || 'application/octet-stream';
};
Nova.fmtSize = (n) => (n == null ? '' : n < 1024 ? n + ' B' : n < 1048576 ? (n / 1024).toFixed(0) + ' KB' : (n / 1048576).toFixed(1) + ' MB');
Nova.fmtDate = (t) => { if (!t) return ''; const d = new Date(t); return d.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' }) + ' ' + d.toLocaleTimeString(undefined, { hour: '2-digit', minute: '2-digit' }); };

/* ============================================================ icons */
const P = (d) => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${d}</svg>`;
Nova.icon = {
  back: P('<path d="M15 18l-6-6 6-6"/>'),
  close: P('<path d="M18 6 6 18M6 6l12 12"/>'),
  menu: P('<circle cx="12" cy="5" r="1.4"/><circle cx="12" cy="12" r="1.4"/><circle cx="12" cy="19" r="1.4"/>'),
  settings: P('<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>'),
  doc: P('<path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/><path d="M14 3v5h5M9 13h6M9 17h6M9 9h2"/>'),
  pdf: P('<path d="M14 3H7a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V8z"/><path d="M14 3v5h5"/><path d="M8 16v-4h1.5a1.2 1.2 0 0 1 0 2.5H8M12.5 12v4h1a2 2 0 0 0 0-4zM17.5 12H16v4M16 14h1.3"/>'),
  sheet: P('<rect x="3" y="3" width="18" height="18" rx="2"/><path d="M3 9h18M3 15h18M9 3v18M15 3v18"/>'),
  slides: P('<rect x="2.5" y="4" width="19" height="13" rx="2"/><path d="M12 17v4M8 21h8M7 9h6M7 12h10"/>'),
  diagram: P('<rect x="3" y="3" width="7" height="6" rx="1.5"/><rect x="14" y="15" width="7" height="6" rx="1.5"/><rect x="14" y="3" width="7" height="6" rx="1.5"/><path d="M10 6h4M17.5 9v6M6.5 9v9h7.5"/>'),
  scan: P('<path d="M4 8V6a2 2 0 0 1 2-2h2M16 4h2a2 2 0 0 1 2 2v2M20 16v2a2 2 0 0 1-2 2h-2M8 20H6a2 2 0 0 1-2-2v-2M4 12h16"/>'),
  image: P('<rect x="3" y="3" width="18" height="18" rx="2"/><circle cx="8.5" cy="8.5" r="1.8"/><path d="m21 15-5-5L5 21"/>'),
  cloud: P('<path d="M17.5 19a4.5 4.5 0 1 0-1.4-8.8A6 6 0 0 0 4.3 12.5 3.5 3.5 0 0 0 6.5 19z"/>'),
  upload: P('<path d="M17.5 19a4.5 4.5 0 1 0-1.4-8.8A6 6 0 0 0 4.3 12.5 3.5 3.5 0 0 0 6.5 19z"/><path d="M12 16v-6M9.5 12.5 12 10l2.5 2.5"/>'),
  device: P('<rect x="6" y="2" width="12" height="20" rx="2.5"/><path d="M11 18h2"/>'),
  folder: P('<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>'),
  folderPlus: P('<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/><path d="M12 10v6M9 13h6"/>'),
  library: P('<path d="M4 19.5V5a2 2 0 0 1 2-2h13v16H6a2 2 0 0 0-2 2.5zM4 19.5A2 2 0 0 0 6 22h13"/><path d="M9 7h6"/>'),
  save: P('<path d="M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11l5 5v11a2 2 0 0 1-2 2z"/><path d="M17 21v-8H7v8M7 3v5h8"/>'),
  share: P('<circle cx="18" cy="5" r="3"/><circle cx="6" cy="12" r="3"/><circle cx="18" cy="19" r="3"/><path d="m8.6 13.5 6.8 4M15.4 6.5l-6.8 4"/>'),
  download: P('<path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3"/>'),
  print: P('<path d="M6 9V2h12v7M6 18H4a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2"/><rect x="6" y="14" width="12" height="8"/>'),
  trash: P('<path d="M3 6h18M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2M19 6l-1 14a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2L5 6"/>'),
  edit: P('<path d="M12 20h9M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4z"/>'),
  plus: P('<path d="M12 5v14M5 12h14"/>'),
  refresh: P('<path d="M21 12a9 9 0 1 1-2.6-6.4L21 8M21 3v5h-5"/>'),
  undo: P('<path d="M9 14 4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 0 11H11"/>'),
  redo: P('<path d="m15 14 5-5-5-5"/><path d="M20 9H9.5a5.5 5.5 0 0 0 0 11H13"/>'),
  bold: P('<path d="M6 4h8a4 4 0 0 1 0 8H6zM6 12h9a4 4 0 0 1 0 8H6z"/>'),
  italic: P('<path d="M19 4h-9M14 20H5M15 4 9 20"/>'),
  underline: P('<path d="M6 3v7a6 6 0 0 0 12 0V3M4 21h16"/>'),
  strike: P('<path d="M16 4H9a3 3 0 0 0-2.8 4M14 12a4 4 0 0 1 0 8H6M4 12h16"/>'),
  alignL: P('<path d="M17 10H3M21 6H3M21 14H3M17 18H3"/>'),
  alignC: P('<path d="M18 10H6M21 6H3M21 14H3M18 18H6"/>'),
  alignR: P('<path d="M21 10H7M21 6H3M21 14H3M21 18H7"/>'),
  alignJ: P('<path d="M21 10H3M21 6H3M21 14H3M21 18H3"/>'),
  ul: P('<path d="M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01"/>'),
  ol: P('<path d="M10 6h11M10 12h11M10 18h11M4 6h1v4M4 10h2M6 18H4c0-1 2-2 2-3s-1-1.5-2-1"/>'),
  indent: P('<path d="M3 8l4 4-4 4M21 12H11M21 6H11M21 18H11"/>'),
  outdent: P('<path d="M7 8l-4 4 4 4M21 12H11M21 6H11M21 18H11"/>'),
  table: P('<rect x="3" y="3" width="18" height="18" rx="2"/><path d="M3 9h18M3 15h18M12 3v18"/>'),
  link: P('<path d="M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7"/><path d="M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7"/>'),
  eraser: P('<path d="m7 21-4.3-4.3a1 1 0 0 1 0-1.4l10-10a1 1 0 0 1 1.4 0l5.6 5.6a1 1 0 0 1 0 1.4L13 19M7 21h14M5.5 13.5l6 6"/>'),
  hand: P('<path d="M18 11V6a2 2 0 0 0-4 0v5M14 10V4a2 2 0 0 0-4 0v6M10 10.5V6a2 2 0 0 0-4 0v8"/><path d="M18 8a2 2 0 1 1 4 0v6a8 8 0 0 1-8 8h-2c-2.8 0-4.5-.9-6-2.4l-3.6-3.6a2 2 0 0 1 2.8-2.8L7 15"/>'),
  text: P('<path d="M4 7V4h16v3M9 20h6M12 4v16"/>'),
  pen: P('<path d="M12 19l7-7 3 3-7 7zM18 13l-1.5-7.5L2 2l3.5 14.5L13 18zM2 2l7.6 7.6"/><circle cx="11" cy="11" r="2"/>'),
  highlight: P('<path d="m9 11-6 6v3h9l3-3M22 12l-4.6 4.6a2 2 0 0 1-2.8 0l-5.2-5.2a2 2 0 0 1 0-2.8L14 4"/>'),
  square: P('<rect x="4" y="4" width="16" height="16" rx="1.5"/>'),
  whiteout: P('<rect x="3" y="6" width="18" height="12" rx="2"/><path d="M7 10h6M7 14h10"/>'),
  sign: P('<path d="M3 17c3-1 4-8 6-8s0 7 2 7 3-4 4-4 1 3 3 3h3M3 21h18"/>'),
  rotate: P('<path d="M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5"/>'),
  merge: P('<path d="M8 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h3M16 3h3a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-3M12 8v8M8 12h8"/>'),
  copy: P('<rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>'),
  send: P('<path d="M22 2 11 13M22 2l-7 20-4-9-9-4z"/>'),
  translate: P('<path d="m5 8 6 6M4 14l6-6 2-3M2 5h12M7 2h1M22 22l-5-10-5 10M14 18h6"/>'),
  spark: P('<path d="M12 3l1.9 5.6L19.5 10l-5.6 1.9L12 17.5l-1.9-5.6L4.5 10l5.6-1.4z"/><path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z"/>'),
  left: P('<path d="M15 18l-6-6 6-6"/>'),
  right: P('<path d="m9 18 6-6-6-6"/>'),
  sort: P('<path d="M3 6h8M3 12h6M3 18h4M17 4v16M14 17l3 3 3-3"/>'),
  rowPlus: P('<rect x="3" y="4" width="18" height="6" rx="1"/><path d="M12 14v6M9 17h6"/>'),
  colPlus: P('<rect x="4" y="3" width="6" height="18" rx="1"/><path d="M14 12h6M17 9v6"/>'),
  rowDel: P('<rect x="3" y="4" width="18" height="6" rx="1"/><path d="M9 17h6"/>'),
  colDel: P('<rect x="4" y="3" width="6" height="18" rx="1"/><path d="M14 12h6"/>'),
  fx: P('<path d="M9 21c2 0 2-2 3-6l2-9c1-3 2-3 4-3M7 10h9M14 14l5 5M19 14l-5 5"/>'),
  key: P('<circle cx="7.5" cy="15.5" r="4.5"/><path d="m10.7 12.3 9.8-9.8M17 6l3 3M14.5 8.5l2 2"/>'),
  check: P('<path d="M20 6 9 17l-5-5"/>'),
  palette: P('<circle cx="13.5" cy="6.5" r="1"/><circle cx="17.5" cy="10.5" r="1"/><circle cx="8.5" cy="7.5" r="1"/><circle cx="6.5" cy="12.5" r="1"/><path d="M12 2a10 10 0 0 0 0 20c1 0 1.5-.8 1.5-1.6 0-.4-.2-.8-.4-1.1-.3-.3-.4-.6-.4-1.1 0-.9.7-1.6 1.7-1.6h2A5.6 5.6 0 0 0 22 11c0-5-4.5-9-10-9z"/>'),
  play: P('<path d="M6 4l14 8-14 8z"/>'),
  dup: P('<rect x="8" y="8" width="13" height="13" rx="2"/><path d="M4 16V5a1 1 0 0 1 1-1h11M14.5 11.5v6M11.5 14.5h6"/>'),
};
Nova.fileIcon = (type) => ({ docx: Nova.icon.doc, pdf: Nova.icon.pdf, sheet: Nova.icon.sheet, slides: Nova.icon.slides, drawio: Nova.icon.diagram, image: Nova.icon.image, folder: Nova.icon.folder, text: Nova.icon.doc })[type] || Nova.icon.doc;

/* ============================================================ DOM helpers */
Nova.h = function h(tag, attrs, ...kids) {
  const el = document.createElement(tag);
  if (attrs) for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === 'class') el.className = v;
    else if (k === 'html') el.innerHTML = v;
    else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2), v);
    else el.setAttribute(k, v === true ? '' : v);
  }
  for (const kid of kids.flat()) if (kid != null && kid !== false) el.append(kid.nodeType ? kid : document.createTextNode(String(kid)));
  return el;
};
Nova.esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
Nova.iconBtn = (icon, title, onclick, cls = '') => Nova.h('button', { class: 'ibtn ' + cls, title, 'aria-label': title, html: icon, onclick });
Nova.sleep = (ms) => new Promise((r) => setTimeout(r, ms));
Nova.debounce = (fn, ms) => { let t; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); }; };

const _scripts = {};
Nova.loadScript = (src) => (_scripts[src] = _scripts[src] || new Promise((res, rej) => {
  const s = document.createElement('script');
  s.src = src; s.onload = res; s.onerror = () => rej(new Error('Failed to load ' + src));
  document.head.appendChild(s);
}));
Nova.abs = (p) => new URL(p, location.href).href;

/* ============================================================ toast / modal / loader */
Nova.toast = (msg, kind = '') => {
  const t = Nova.h('div', { class: 'toast ' + kind }, msg);
  document.getElementById('toast-root').append(t);
  setTimeout(() => { t.style.transition = '.3s'; t.style.opacity = '0'; setTimeout(() => t.remove(), 320); }, kind === 'err' ? 4200 : 2400);
};
Nova.error = (e) => { console.error(e); Nova.toast((e && e.message) || String(e), 'err'); };

let _loaderEl = null;
Nova.loading = (text) => {
  if (text === false) { if (_loaderEl) _loaderEl.remove(); _loaderEl = null; return; }
  if (!_loaderEl) {
    _loaderEl = Nova.h('div', { class: 'loader' }, Nova.h('div', { class: 'box' }, Nova.h('div', { class: 'spin' }), Nova.h('div', { class: 't' })));
    document.body.append(_loaderEl);
  }
  _loaderEl.querySelector('.t').textContent = text || 'PROCESSING';
};

const _modals = [];
/** modal({title, body:Node|string, actions:[{label, value, primary, danger}], dismiss:true}) → Promise<value|null> */
Nova.modal = ({ title, body, actions = [], dismiss = true, onOpen }) => new Promise((resolve) => {
  const bg = Nova.h('div', { class: 'modal-bg' });
  const box = Nova.h('div', { class: 'modal' });
  const close = (v) => { bg.remove(); _modals.splice(_modals.indexOf(entry), 1); resolve(v); };
  const entry = { close };
  if (title) box.append(Nova.h('h3', null, title));
  const b = Nova.h('div', { class: 'body' });
  if (typeof body === 'string') b.innerHTML = body; else if (body) b.append(body);
  box.append(b);
  if (actions.length) {
    const acts = Nova.h('div', { class: 'acts' });
    for (const a of actions) acts.append(Nova.h('button', { class: 'btn ' + (a.primary ? 'primary' : a.danger ? 'danger' : 'ghost'), onclick: () => close(typeof a.value === 'function' ? a.value() : a.value) }, a.label));
    box.append(acts);
  }
  bg.append(box);
  if (dismiss) bg.addEventListener('click', (e) => { if (e.target === bg) close(null); });
  document.getElementById('modal-root').append(bg);
  _modals.push(entry);
  if (onOpen) onOpen(box, close);
});
Nova.closeTopModal = () => { const m = _modals[_modals.length - 1]; if (m) { m.close(null); return true; } return false; };
Nova.confirm = (title, msg, okLabel = 'OK', danger = false) => Nova.modal({ title, body: Nova.h('div', { class: 'hint', style: { fontSize: '14px' } }, msg), actions: [{ label: 'Cancel', value: false }, { label: okLabel, value: true, primary: !danger, danger }] });
Nova.prompt = (title, value = '', placeholder = '', multiline = false) => {
  const inp = multiline ? Nova.h('textarea', { placeholder }) : Nova.h('input', { value, placeholder });
  if (multiline) inp.value = value;
  const wrap = Nova.h('div', { class: 'field' }, inp);
  return Nova.modal({
    title, body: wrap,
    actions: [{ label: 'Cancel', value: null }, { label: 'OK', primary: true, value: () => inp.value }],
    onOpen: (box, close) => {
      setTimeout(() => { inp.focus(); if (!multiline) inp.select(); }, 60);
      if (!multiline) inp.addEventListener('keydown', (e) => { if (e.key === 'Enter') close(inp.value); });
    },
  });
};
/** choose(title, [{label, sub, icon, color, value}]) */
Nova.choose = (title, opts) => Nova.modal({
  title,
  body: Nova.h('div', { class: 'opt-list' }),
  onOpen: (box, close) => {
    const list = box.querySelector('.opt-list');
    for (const o of opts) list.append(Nova.h('button', { class: 'opt', style: o.color ? { '--c': o.color } : null, onclick: () => close(o.value) },
      o.icon ? Nova.h('span', { class: 'fic', html: o.icon }) : null,
      Nova.h('span', null, Nova.h('b', null, o.label), o.sub ? Nova.h('small', null, o.sub) : null)));
  },
});

/* ============================================================ router
   Every view lives in its own pane; panes below the top of the stack are hidden, not destroyed,
   so an editor keeps its unsaved state while you visit another screen. */
Nova.views = {};
Nova.stack = [];
Nova.current = null;
function _showEntry(e) {
  const host = document.getElementById('topbar');
  host.innerHTML = '';
  host.append(e.top);
  e.el.style.display = '';
}
Nova.go = async (name, params = {}, { replace = false } = {}) => {
  const view = Nova.views[name];
  if (!view) throw new Error('No view ' + name);
  const prev = Nova.current;
  if (prev) {
    if (replace) { if (prev.instance && prev.instance.destroy) try { prev.instance.destroy(); } catch (e) {} prev.el.remove(); }
    else { Nova.stack.push(prev); prev.el.style.display = 'none'; if (prev.instance && prev.instance.hide) prev.instance.hide(); }
  }
  const entry = { name, params, el: Nova.h('div', { class: 'pane' }), top: Nova.h('div', { style: { display: 'contents' } }) };
  document.getElementById('view').append(entry.el);
  Nova.current = entry;
  _showEntry(entry);
  Nova.ai && Nova.ai.onViewChange && Nova.ai.onViewChange();
  entry.instance = (await view({ root: entry.el, top: entry.top, params })) || {};
  return entry.instance;
};
Nova.back = async () => {
  if (Nova.closeTopModal()) return true;
  if (Nova.ai && Nova.ai.isOpen && Nova.ai.isOpen()) { Nova.ai.close(); return true; }
  const cur = Nova.current;
  if (!Nova.stack.length) return false;
  if (cur && cur.instance && cur.instance.canLeave && !(await cur.instance.canLeave())) return true;
  if (cur) { if (cur.instance && cur.instance.destroy) try { cur.instance.destroy(); } catch (e) {} cur.el.remove(); }
  const prev = Nova.stack.pop();
  Nova.current = prev;
  _showEntry(prev);
  Nova.ai && Nova.ai.onViewChange && Nova.ai.onViewChange();
  if (prev.instance && prev.instance.show) prev.instance.show();
  return true;
};
Nova.home = async () => {
  while (Nova.stack.length) { const n = Nova.stack.length; await Nova.back(); if (Nova.stack.length === n) break; }
};

/** Standard top bar */
Nova.topbar = (top, { title, sub, back = true, actions = [], brand = false }) => {
  top.innerHTML = '';
  if (back) top.append(Nova.iconBtn(Nova.icon.back, 'Back', () => Nova.back()));
  const t = Nova.h('div', { class: 'title' });
  if (brand) t.innerHTML = '<span class="brand">ANUAR//DOC</span>';
  else { t.append(document.createTextNode(title || '')); if (sub) t.append(Nova.h('small', null, sub)); }
  top.append(t);
  for (const a of actions) top.append(a);
  return t;
};

/* ============================================================ recents */
Nova.recents = {
  list() { try { return JSON.parse(Nova.native.pref('recents') || '[]'); } catch (e) { return []; } },
  add(item) {
    const key = item.source + ':' + (item.path || item.name);
    const list = Nova.recents.list().filter((r) => r.source + ':' + (r.path || r.name) !== key);
    list.unshift({ ...item, t: Date.now() });
    Nova.native.pref('recents', JSON.stringify(list.slice(0, 25)));
  },
  remove(item) {
    const key = item.source + ':' + (item.path || item.name);
    Nova.native.pref('recents', JSON.stringify(Nova.recents.list().filter((r) => r.source + ':' + (r.path || r.name) !== key)));
  },
};
