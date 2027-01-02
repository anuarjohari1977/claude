'use strict';
/*
 * ANUAR ISD — versi web untuk portal FHSB Internal Apps.
 * Pelayan Node.js tanpa pakej luar. Data dikongsi dengan app Android melalui folder Box (WebDAV):
 * ISD_DB_users.json, ISD_DB_tickets.json, ISD_DB_updates.json, ISD_DB_notices.json, ISD_DB_geo.json.
 * Salinan ISD (Salin Semua) kekal dibuat oleh app Android Root / Admin-A; versi web baca & kemas kini sahaja.
 */
const http = require('http');
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const VERSION = '2.38 (2027-01-02)';
const https = require('https');
const dns = require('dns');
try { dns.setDefaultResultOrder('ipv4first'); } catch {}

const PORT = +(process.env.PORT || 8080);
const BOX_LINK = process.env.BOX_LINK || 'https://box.fhsbatwork.com.my/s/ePDe5kdfxjdkeai';
const BOX_PW = process.env.BOX_PW || '';
const ATT_LINK = process.env.ATT_LINK || 'https://box.fhsbatwork.com.my/s/LqrLE55DA833NSA';
const SECRET = process.env.SESSION_SECRET || crypto.randomBytes(32).toString('hex');
const SESSION_HOURS = +(process.env.SESSION_HOURS || 12);
const BASE = (process.env.BASE_PATH || '').replace(/\/$/, '');   // cth. "/isd" jika di belakang proxy portal
const PUB = path.join(__dirname, 'public');
process.env.TZ = process.env.TZ || 'Asia/Kuala_Lumpur';   // tarikh & masa ikut waktu Malaysia

const F = { USERS: 'ISD_DB_users.json', TICKETS: 'ISD_DB_tickets.json', UPDATES: 'ISD_DB_updates.json', NOTICES: 'ISD_DB_notices.json', GEO: 'ISD_DB_geo.json', CLOSEREQ: 'ISD_DB_closereq.json' };
const BOX_CSV = 'ISD_Data.csv';

/* ------------------------------------------------------------------ Box WebDAV */
// BOX_ORIGIN: alamat dalaman Box jika pelayan web tidak dapat capai domain awam Box
// (cth. Box di pelayan yang sama: http://172.17.0.1:8080 atau http://nama-container-box)
const BOX_ORIGIN = (process.env.BOX_ORIGIN || '').replace(/\/$/, '');
if (process.env.BOX_TLS_INSECURE === '1') process.env.NODE_TLS_REJECT_UNAUTHORIZED = '0';   // sijil dalaman / rantaian tidak lengkap
setInterval(() => { for (const n of [F.USERS, F.TICKETS, F.UPDATES]) getJson(n).catch(() => {}); }, 120000).unref?.();
setTimeout(() => { for (const n of [F.USERS, F.TICKETS, F.UPDATES, F.NOTICES]) getJson(n).catch(e => console.warn('Mula: Box', e.message)); }, 1500);
function share(link, pw) {
  const u = new URL(link); const seg = u.pathname.split('/').filter(Boolean);
  const token = seg[seg.indexOf('s') + 1];
  return { base: BOX_ORIGIN || u.origin, host: u.host, token, pw };
}
/* Sambungan ke Box guna modul https terus (bukan fetch): IPv4 sahaja, tiada keep-alive (elak soket basi),
 * cache DNS (guna IP terakhir jika DNS gagal), cuba semula 4 kali dengan selang meningkat. */
const DNS_CACHE = new Map();
function lookup4(host, opts, cb) {
  if (typeof opts === 'function') { cb = opts; opts = {}; }
  dns.lookup(host, { family: 4 }, (err, addr, fam) => {
    if (!err) { DNS_CACHE.set(host, addr); return opts && opts.all ? cb(null, [{ address: addr, family: 4 }]) : cb(null, addr, 4); }
    const c = DNS_CACHE.get(host);
    if (c) { console.warn('DNS gagal untuk', host, '- guna IP terakhir', c); return opts && opts.all ? cb(null, [{ address: c, family: 4 }]) : cb(null, c, 4); }
    cb(err);
  });
}
function rawReq(url, { method = 'GET', headers = {}, body = null, timeout = 60000 } = {}) {
  return new Promise((ok, no) => {
    const u = new URL(url), mod = u.protocol === 'https:' ? https : http;
    const b = body == null ? null : (Buffer.isBuffer(body) ? body : Buffer.from(String(body)));
    const h = { ...headers, Connection: 'close' }; if (b) h['Content-Length'] = b.length;
    const rq = mod.request({ protocol: u.protocol, hostname: u.hostname, port: u.port || undefined, path: u.pathname + u.search, method, headers: h,
      family: 4, lookup: lookup4, agent: false, servername: h.Host ? String(h.Host).split(':')[0] : u.hostname,
      rejectUnauthorized: process.env.BOX_TLS_INSECURE !== '1' }, rs => {
      const ch = []; rs.on('data', d => ch.push(d)); rs.on('error', e => no(Object.assign(new Error('fetch failed'), { cause: e })));
      rs.on('end', () => ok({ status: rs.statusCode, headers: rs.headers, body: Buffer.concat(ch) }));
    });
    rq.setTimeout(timeout, () => rq.destroy(Object.assign(new Error('timeout'), { code: 'ETIMEDOUT' })));
    rq.on('error', e => no(Object.assign(new Error('fetch failed'), { cause: e })));
    if (b) rq.write(b); rq.end();
  });
}
async function boxReq(url, opt) {
  const waits = [0, 600, 1500, 3500]; let err;
  for (const w of waits) {
    if (w) await new Promise(z => setTimeout(z, w));
    try { return await rawReq(url, opt); } catch (e) { err = e; console.warn(new Date().toISOString(), 'Box cuba semula:', (e.cause && (e.cause.code || e.cause.message)) || e.message); }
  }
  throw err;
}
/** Salinan terakhir yang berjaya (memori + cakera) — log masuk & paparan tetap jalan jika Box terputus seketika. */
const CACHE_DIR = process.env.CACHE_DIR || path.join(__dirname, 'cache');
try { fs.mkdirSync(CACHE_DIR, { recursive: true }); } catch {}
const diskPath = n => path.join(CACHE_DIR, n.replace(/[^\w.-]/g, '_') + '.cache');
function diskSave(n, v) { try { fs.writeFileSync(diskPath(n), JSON.stringify(v)); } catch {} }
function diskLoad(n) { try { return JSON.parse(fs.readFileSync(diskPath(n), 'utf8')); } catch { return null; } }

/** Mesej ralat rangkaian yang jelas (Node hanya beri "fetch failed"). */
function netErr(e, url) {
  const c = e && e.cause; const code = (c && (c.code || c.errno)) || '';
  const m = { ENOTFOUND: 'nama domain tidak dijumpai (DNS)', EAI_AGAIN: 'DNS gagal', ECONNREFUSED: 'sambungan ditolak',
    ETIMEDOUT: 'tamat masa', UND_ERR_CONNECT_TIMEOUT: 'tamat masa sambungan', ECONNRESET: 'sambungan diputuskan',
    CERT_HAS_EXPIRED: 'sijil SSL tamat tempoh', UNABLE_TO_VERIFY_LEAF_SIGNATURE: 'rantaian sijil SSL tidak lengkap',
    SELF_SIGNED_CERT_IN_CHAIN: 'sijil SSL self-signed', DEPTH_ZERO_SELF_SIGNED_CERT: 'sijil SSL self-signed', ERR_TLS_CERT_ALTNAME_INVALID: 'nama sijil SSL tidak sepadan' }[code];
  let host = ''; try { host = new URL(url).host; } catch {}
  return new Error(`Pelayan web tidak dapat capai Box (${host}): ${m || (c && c.message) || e.message}${code ? ' [' + code + ']' : ''}`);
}
const MAIN = share(BOX_LINK, BOX_PW), ATT = share(ATT_LINK, '');
let davMode = 0;
function endpoints(sh, name) {
  const f = encodeURIComponent(name);
  const a = { url: `${sh.base}/public.php/webdav/${f}`, auth: 'Basic ' + Buffer.from(`${sh.token}:${sh.pw}`).toString('base64') };
  const b = { url: `${sh.base}/public.php/dav/files/${sh.token}/${f}`, auth: sh.pw ? 'Basic ' + Buffer.from(`anonymous:${sh.pw}`).toString('base64') : null };
  return davMode === 0 ? [a, b] : [b, a];
}
function normEtag(e) {
  if (!e) return null;
  let t = e.trim().replace(/^W\//, '').replace(/-(gzip|br|deflate)"?$/, '"').replace(/;gzip"?$/, '"');
  if (!t.startsWith('"')) t = '"' + t.replace(/"/g, '') + '"';
  return t;
}
async function dav(sh, method, name, body, headers = {}) {
  let last = null, lastErr = null;
  const eps = endpoints(sh, name);
  for (let i = 0; i < eps.length; i++) {
    const ep = eps[i];
    try {
      const h = { 'X-Requested-With': 'XMLHttpRequest', 'Cache-Control': 'no-cache', 'Accept-Encoding': 'identity', ...headers };
      if (ep.auth) h.Authorization = ep.auth;
      if (BOX_ORIGIN) h.Host = sh.host;   // kekalkan nama hos asal bila guna alamat dalaman
      let r;
      try { r = await boxReq(ep.url, { method, headers: h, body, timeout: 60000 }); } catch (e2) { throw netErr(e2, ep.url); }
      const res = { code: r.status, body: r.body, etag: normEtag(r.headers.etag) };
      if (r.status === 401 || r.status === 405 || (r.status === 404 && method !== 'GET' && i === 0)) { last = res; continue; }
      if (r.status < 400 || r.status === 404 || r.status === 412) { davMode = ep.url.includes('/public.php/webdav/') ? 0 : 1; return res; }
      last = res;
    } catch (e) { lastErr = e; }
  }
  if (last) return last;
  throw lastErr || new Error('Box tak dapat dihubungi');
}
const cache = new Map();   // nama → {obj, etag, t}
let BOX_DOWN_UNTIL = 0; const REFRESHING = new Set();
async function getJson(name, maxAgeMs = 0) {
  const c = cache.get(name);
  if (c && maxAgeMs && Date.now() - c.t < maxAgeMs) return c;
  if (Date.now() < BOX_DOWN_UNTIL) {   // Box baru gagal — terus guna salinan, segarkan di latar
    const old = (c && c.obj) ? c : diskLoad(name);
    if (old && old.obj) { if (!REFRESHING.has(name)) { REFRESHING.add(name); dav(MAIN, 'GET', name).then(() => { BOX_DOWN_UNTIL = 0; }).catch(() => {}).finally(() => REFRESHING.delete(name)); } return { ...old, stale: true }; }
  }
  let r;
  try { r = await dav(MAIN, 'GET', name); BOX_DOWN_UNTIL = 0; }
  catch (e) {
    BOX_DOWN_UNTIL = Date.now() + 30000;
    const old = (c && c.obj) ? c : diskLoad(name);
    if (old && old.obj) { console.warn('Box tidak dapat dicapai, guna salinan terakhir', name, '-', e.message); return { ...old, stale: true }; }
    throw e;
  }
  if (r.code === 404) { const v = { obj: null, etag: null, t: Date.now() }; cache.set(name, v); return v; }
  if (r.code >= 200 && r.code < 300) {
    const txt = r.body.toString('utf8');
    const v = { obj: txt.trim() ? JSON.parse(txt) : null, etag: r.etag, t: Date.now() };
    cache.set(name, v); if (name !== F.GEO) diskSave(name, v); return v;
  }
  throw new Error(r.code === 401 || r.code === 403 ? `Box tolak akses HTTP ${r.code}` : `Box HTTP ${r.code}`);
}
/** Ubah fail JSON dengan selamat (If-Match), cuba semula jika bertembung — sama seperti app Android. */
async function mutate(name, fn) {
  for (let attempt = 0; attempt < 5; attempt++) {
    const { obj, etag } = await getJson(name);
    const o = obj || {};
    const stop = await fn(o);
    if (stop === false) return o;           // tiada perubahan
    const useLock = attempt < 3;
    const h = { 'Content-Type': 'application/json' };
    if (useLock && etag) h['If-Match'] = etag; else if (useLock && !obj) h['If-None-Match'] = '*';
    const r = await dav(MAIN, 'PUT', name, Buffer.from(JSON.stringify(o), 'utf8'), h);
    if (r.code >= 200 && r.code < 300) { cache.set(name, { obj: o, etag: null, t: 0 }); return o; }
    if (r.code !== 412) throw new Error('Box HTTP ' + r.code);
    await new Promise(z => setTimeout(z, 400 + Math.random() * 600));
  }
  throw new Error('data sedang dikemas kini pengguna lain, cuba lagi');
}

/* ------------------------------------------------------------------ Peranan (port dari Auth.kt) */
const ROLES = { ROOT: 'Root', ADMIN_A: 'Admin-A', ADMIN_B: 'Admin-B', PERAK: 'Perak', PUTRAJAYA: 'Putrajaya', MELAKA: 'Melaka', NSEMBILAN: 'Negeri Sembilan' };
const ROLE_STATE = { PERAK: 'Perak', PUTRAJAYA: 'Putrajaya', MELAKA: 'Melaka', NSEMBILAN: 'Negeri Sembilan' };
const ZONES = { '3': ['Perak', 'Putrajaya'], '5': ['Melaka', 'Negeri Sembilan'] };
const TARGETS = { ALL: 'Semua pengguna', ROOT: 'Root', ADMIN_A: 'Admin-A', ADMIN_B: 'Admin-B', Z3: 'Zon 3 (Perak, Putrajaya)', Z5: 'Zon 5 (Melaka, N. Sembilan)', PERAK: 'Perak', PUTRAJAYA: 'Putrajaya', MELAKA: 'Melaka', NSEMBILAN: 'Negeri Sembilan' };
const sha = s => crypto.createHash('sha256').update(s).digest('hex');
const norm = p => String(p || '').replace(/\D/g, '');
const newSalt = () => crypto.randomBytes(8).toString('hex');
const role = s => (s && s.role) || '';
const isRootOrA = s => role(s) === 'ROOT' || role(s) === 'ADMIN_A';
const isRoot = s => role(s) === 'ROOT';
function states(s) {
  const r = role(s);
  if (r === 'ROOT' || r === 'ADMIN_A') return null;
  if (r === 'ADMIN_B') return ZONES[s.zone] || [];
  return ROLE_STATE[r] ? [ROLE_STATE[r]] : [];
}
const districts = s => (s && Array.isArray(s.districts) ? s.districts : []).map(x => String(x).trim()).filter(Boolean);
function canSee(s, negeri, daerah, subject) {
  const st = states(s); if (st === null) return true;
  if (!st.includes(negeri)) return false;
  const d = districts(s);
  if (!d.length || role(s) === 'ADMIN_B') return true;
  const hay = `${daerah} ${subject}`.toLowerCase();
  return d.some(x => hay.includes(x.toLowerCase()));
}
function masterPhone(us) {
  let best = null, t = Infinity;
  for (const k of Object.keys(us || {})) {
    const u = us[k]; if (!u || u.role !== 'ROOT') continue;
    if (u.master) return k;
    const c = u.created ?? Infinity; if (c < t) { t = c; best = k; }
  }
  return best;
}
function publicUser(u) { const o = { ...u }; delete o.hash; delete o.salt; return o; }
async function listUsers() {
  const us = ((await getJson(F.USERS)).obj || {}).users || {};
  const m = masterPhone(us);
  return Object.keys(us).map(k => ({ ...publicUser(us[k]), master: k === m }));
}

/* ------------------------------------------------------------------ Sesi (kuki ditandatangani) */
function sign(p) { const b = Buffer.from(JSON.stringify(p)).toString('base64url'); return b + '.' + crypto.createHmac('sha256', SECRET).update(b).digest('base64url'); }
function unsign(t) {
  if (!t || !t.includes('.')) return null;
  const [b, m] = t.split('.');
  const exp = crypto.createHmac('sha256', SECRET).update(b).digest('base64url');
  if (m.length !== exp.length || !crypto.timingSafeEqual(Buffer.from(m), Buffer.from(exp))) return null;
  try { const p = JSON.parse(Buffer.from(b, 'base64url').toString()); return p.exp > Date.now() ? p : null; } catch { return null; }
}
function cookies(req) { const o = {}; (req.headers.cookie || '').split(';').forEach(c => { const i = c.indexOf('='); if (i > 0) o[c.slice(0, i).trim()] = decodeURIComponent(c.slice(i + 1).trim()); }); return o; }
/** Pengguna semasa (disegarkan dari Box; akaun tidak aktif → null). */
function tokenOf(req) {
  // kuki (utama) → pengepala X-ISD-Session → ?t= (sandaran jika pelayar menyekat kuki, cth. http tanpa https)
  const c = cookies(req).isd_sess; if (c && unsign(c)) return c;
  const h = req.headers['x-isd-session']; if (h && unsign(h)) return h;
  try { const t = new URL(req.url, 'http://x').searchParams.get('t'); if (t && unsign(t)) return t; } catch {}
  return null;
}
async function currentUser(req) {
  const p = unsign(tokenOf(req)); if (!p) return null;
  const us = ((await getJson(F.USERS, 20000)).obj || {}).users || {};
  const u = us[p.phone];
  if (!u || !u.active) return null;
  return { ...publicUser(u), _master: masterPhone(us) === p.phone };
}
function setSession(req, res, phone) {
  const t = sign({ phone, exp: Date.now() + SESSION_HOURS * 3600e3 });
  // "Secure" hanya bila sambungan memang https — jika tidak, pelayar akan buang kuki dan log masuk tidak kekal
  const https = req.socket.encrypted || String(req.headers['x-forwarded-proto'] || '').split(',')[0].trim() === 'https';
  res.setHeader('Set-Cookie', `isd_sess=${t}; Path=${BASE || '/'}; HttpOnly; SameSite=Lax; Max-Age=${SESSION_HOURS * 3600}` + (process.env.COOKIE_SECURE === '1' && https ? '; Secure' : ''));
  return t;
}

/* ------------------------------------------------------------------ Data tiket (port dari ResultActivity.buildData) */
function col(cols, key) { for (const k of Object.keys(cols || {})) if (k.toUpperCase().includes(key)) return String(cols[k] ?? ''); return ''; }
const fmtDT = ms => { const d = new Date(ms); const p = n => String(n).padStart(2, '0'); return `${p(d.getDate())}/${p(d.getMonth() + 1)}/${d.getFullYear()} ${p(d.getHours())}:${p(d.getMinutes())}`; };
function visible(s, tickets, id) {
  const r = ((tickets || {}).records || {})[id]; if (!r) return false;
  return canSee(s, r.negeri || '', r.daerah || '', col(r.cols, 'SUBJECT'));
}
function buildData(s, tickets, updates, cr = {}) {
  const ids = k => (tickets[k] || []).map(String);
  const pend = new Set(ids('cur_pending')), over = new Set(ids('cur_overdue'));
  const all = new Set([...ids('cur_pending'), ...ids('cur_overdue')]);
  if (!all.size) ids('current').forEach(x => all.add(x));
  const recs = tickets.records || {}; const out = [];
  for (const id of all) {
    if (!/^\d{4,8}$/.test(id) || !visible(s, tickets, id)) continue;
    const e = tkEntry(s, recs, updates, cr, id, pend, over, false); if (e) out.push(e);
  }
  return out;
}
/** Tiket yang sudah keluar dari senarai Pending/Overdue ISD (selesai di ISD), dalam skop pengguna. */
function doneData(s, tickets, updates, cr = {}) {
  const cur = new Set([...(tickets.cur_pending || []), ...(tickets.cur_overdue || [])].map(String));
  if (!cur.size) return [];
  const recs = tickets.records || {}, out = [], E = new Set();
  for (const id of Object.keys(recs)) if (/^\d{4,8}$/.test(id) && !cur.has(id) && visible(s, tickets, id)) { const e = tkEntry(s, recs, updates, cr, id, E, E, true); if (e) out.push(e); }
  return out;
}
function tkEntry(s, recs, updates, cr, id, pend, over, gone) {
    const r = recs[id]; if (!r) return null;
    const clean = {}; for (const k of Object.keys(r.cols || {})) if (!/^Col\d+$/i.test(k)) clean[k] = String(r.cols[k] ?? '');
    const ups = updates[id] || [];
    const last = ups.length ? ups[ups.length - 1] : null;
    let detail = r.detail || {};
    if (!isRootOrA(s)) { detail = { ...detail }; delete detail.conv; }   // Conversations hanya Root & Admin-A
    return ({
      id, gone, last: r.last || 0, negeri: r.negeri || '', sekolah: r.sekolah || '', daerah: r.daerah || '', isu: r.isu || '', cols: clean, detail,
      p: !gone && (pend.has(id) || (!pend.size && !over.size)),
      o: !gone && (over.has(id) || ((detail.dueMs || 0) > 0 && detail.dueMs < Date.now())),
      ws: (last && last.status) || 'OPEN',
      unread: !!r.unread, first: r.first || 0, ackAt: r.ackAt || 0,
      cr: cr[id] || null, isdImg: r.isdImg || [], rMs: r.rMs > 0 ? r.rMs : ((r.detail || {}).respMs || 0), cMs: r.cMs || 0,
      ups: ups.map(u => ({ n: u.n || '', s: u.status || 'OPEN', t: u.saved || 0, d: u.date || '' })),
    });
}
function updatesJson(s, updates, id) {
  return (updates[id] || []).slice().reverse().map(u => ({
    date: u.date || '', note: u.note || '', status: u.status || 'OPEN', n: u.n || '', saved: fmtDT(u.saved || 0),
    images: u.images || [], sn: u.sn || '', key: u.saved || 0, edited: u.edited ? fmtDT(u.edited) : '',
    canDel: isRootOrA(s) || u.u === s.phone,
  }));
}
/** Kemas kini untuk tiket dalam skop sahaja (dihantar ke pelayar). */
function scopedUpdates(s, tickets, updates) {
  const o = {}; for (const id of Object.keys(updates || {})) if (visible(s, tickets, id)) o[id] = updatesJson(s, updates, id);
  return o;
}
/** Data ringkas semua tiket untuk Laporan Prestasi (Master Root). */
function perfData(tickets, updates, cr) {
  const recs = tickets.records || {}; const cur = new Set([...(tickets.cur_pending || []), ...(tickets.cur_overdue || [])].map(String));
  return Object.keys(recs).filter(id => /^\d{4,8}$/.test(id)).map(id => {
    const r = recs[id], d = r.detail || {};
    const pv = (...ks) => { for (const k of ks) for (const x of d.props || []) if (String(x[0]).toLowerCase() === k.toLowerCase() && x[1] && x[1] !== '-') return x[1]; return ''; };
    return { id, neg: r.negeri || '', dae: r.daerah || '', sek: r.sekolah || '', sub: col(r.cols, 'SUBJECT'),
      c: r.cMs > 0 ? r.cMs : (d.createdMs || 0), r: r.rMs > 0 ? r.rMs : (d.respMs || 0), due: r.dMs > 0 ? r.dMs : (d.dueMs || 0),
      cat: pv('Subcategory', 'Category'), item: pv('Item'), kat: pv('Category'), skat: pv('Subcategory'), rt: pv('Request Type'),
      ups: (updates[id] || []).map(u => ({ n: u.n || '', u: u.u || '', s: u.status || 'OPEN', t: u.saved || 0, dec: !!u.dec, rq: !!u.closeReq })),
      cr: cr[id] || null, cur: cur.has(id) };
  });
}
function meta(s, tickets) {
  const r = role(s);
  const scope = (r === 'ROOT' || r === 'ADMIN_A') ? 'Semua negeri'
    : r === 'ADMIN_B' ? `Zon ${s.zone} • ` + (states(s) || []).join(', ')
    : (states(s) || []).join(', ') + (districts(s).length ? ' • ' + districts(s).join(', ') : '');
  const last = tickets.lastSync || 0;
  return {
    last: last ? fmtDT(last) : '-', note: '', today: today(), name: s.name, phone: s.phone,
    role: r, roleName: ROLES[r] || r, admin: isRootOrA(s), root: isRoot(s), master: !!s._master, scope,
    states: states(s) || ['Perak', 'Putrajaya', 'Melaka', 'Negeri Sembilan', 'Lain-lain'], roles: ROLES, targets: TARGETS,
    tab: '', theme: 'glass', online: true, web: true,
  };
}

async function crDoc() { return (await getJson(F.CLOSEREQ)).obj || {}; }
const today = () => { const d = new Date(), p = n => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`; };

/* ------------------------------------------------------------------ Notifikasi (port dari Notices.kt) */
function forMe(s, n) {
  if (!s) return false; const r = role(s);
  if (r === 'ROOT') return true;
  const t = n.target;
  if (t === 'ALL') return true;
  if (t === 'Z3' || t === 'Z5') { const zs = ZONES[t.slice(1)] || []; return (r === 'ADMIN_B' && s.zone === t.slice(1)) || zs.includes(ROLE_STATE[r]) || r === 'ADMIN_A'; }
  return t === r;
}
async function listNotices(s) {
  const all = ((await getJson(F.NOTICES)).obj || {}).list || [];
  const admin = isRootOrA(s);
  const users = admin ? (((await getJson(F.USERS, 20000)).obj || {}).users || {}) : null;
  const out = [];
  for (let i = all.length - 1; i >= 0; i--) {
    const n = all[i]; const mine = n.from === s.phone;
    if (!forMe(s, n) && !mine) continue;
    const recv = n.recv || {}, read = n.read || {};
    const o = { id: n.id, time: n.time, from: n.from, fromName: n.fromName, title: n.title, msg: n.msg, target: n.target, mine, meRead: !!read[s.phone] || mine, canDel: isRoot(s) || (mine && admin) };
    if (admin && users) {
      const tot = [], rd = [], rc = [];
      for (const k of Object.keys(users)) {
        const u = users[k]; if (!u || !u.active || k === n.from || !forMe(u, n)) continue;
        tot.push(u.name); if (read[k]) rd.push(u.name); else if (recv[k]) rc.push(u.name);
      }
      o.tot = tot.length; o.readBy = rd; o.recvBy = rc; o.pendBy = tot.filter(x => !rd.includes(x) && !rc.includes(x));
    }
    out.push(o);
  }
  return out;
}

/* ------------------------------------------------------------------ CSV (sama seperti app: ISD_Data.csv) */
function csv(rows) { return '\uFEFF' + rows.map(r => r.map(v => { v = String(v ?? ''); return /[",\n\r]/.test(v) ? '"' + v.replace(/"/g, '""') + '"' : v; }).join(',')).join('\r\n'); }
function ticketsCsv(tickets, updates, s) {
  const recs = tickets.records || {}; const pend = new Set((tickets.cur_pending || []).map(String)); const over = new Set((tickets.cur_overdue || []).map(String));
  const out = [['ID', 'Senarai', 'Status Kerja', 'Negeri', 'Sekolah', 'Daerah', 'Isu', 'Subjek', 'Pemohon', 'Due By', 'Status ISD', 'Bil Update', 'Tarikh Update Terakhir', 'Nota Terakhir', 'Dikemas kini oleh', 'Kali Pertama Dilihat', 'Kali Terakhir Dilihat', 'No. Siri Notebook']];
  for (const id of Object.keys(recs).filter(k => /^\d{4,8}$/.test(k)).sort()) {
    if (s && !visible(s, tickets, id)) continue;
    const r = recs[id], c = r.cols; const lists = [pend.has(id) ? 'Pending' : null, over.has(id) ? 'Overdue' : null].filter(Boolean);
    const ups = updates[id] || []; const lu = ups.length ? ups[ups.length - 1] : null;
    out.push([id, lists.length ? lists.join(' + ') : 'Tiada dalam senarai', (lu && lu.status) || 'OPEN', r.negeri, r.sekolah, r.daerah, r.isu,
      col(c, 'SUBJECT'), col(c, 'REQUESTER'), col(c, 'DUE'), col(c, 'STATUS'), ups.length, lu ? lu.date : '', lu ? lu.note : '', lu ? lu.n : '',
      r.first ? fmtDT(r.first) : '', r.last ? fmtDT(r.last) : '', (ups.slice().reverse().find(x => x.sn) || {}).sn || '']);
  }
  return csv(out);
}
async function pushCsv() {
  try {
    const t = (await getJson(F.TICKETS)).obj || {}, u = (await getJson(F.UPDATES)).obj || {};
    await dav(MAIN, 'PUT', BOX_CSV, Buffer.from(ticketsCsv(t, u, null), 'utf8'), { 'Content-Type': 'text/csv' });
  } catch (e) { console.warn('CSV:', e.message); }
}

/* ------------------------------------------------------------------ HTTP */
function send(res, code, body, type = 'application/json; charset=utf-8', extra = {}) {
  const b = Buffer.isBuffer(body) ? body : Buffer.from(typeof body === 'string' ? body : JSON.stringify(body));
  res.writeHead(code, { 'Content-Type': type, 'Content-Length': b.length, 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', 'X-ISD-Version': VERSION, ...extra });
  res.end(b);
}
const J = (res, o, code = 200) => send(res, code, o);
function readBody(req, limit = 60 * 1024 * 1024) {
  return new Promise((ok, no) => {
    const ch = []; let n = 0;
    req.on('data', d => { n += d.length; if (n > limit) { no(new Error('Saiz terlalu besar')); req.destroy(); } else ch.push(d); });
    req.on('end', () => { try { ok(ch.length ? JSON.parse(Buffer.concat(ch).toString('utf8')) : {}); } catch (e) { no(new Error('JSON tak sah')); } });
    req.on('error', no);
  });
}
const MIME = { '.html': 'text/html; charset=utf-8', '.js': 'application/javascript; charset=utf-8', '.css': 'text/css', '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.gif': 'image/gif', '.webp': 'image/webp', '.pdf': 'application/pdf', '.svg': 'image/svg+xml', '.ico': 'image/x-icon',
  '.doc': 'application/msword', '.docx': 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', '.xls': 'application/vnd.ms-excel', '.xlsx': 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet', '.csv': 'text/csv', '.txt': 'text/plain; charset=utf-8' };
const mimeOf = n => MIME[path.extname(n).toLowerCase()] || 'application/octet-stream';
const stamp = () => { const d = new Date(), p = x => String(x).padStart(2, '0'); return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}_${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}`; };
const safeName = s => String(s || 'fail').replace(/[^A-Za-z0-9._-]/g, '_').slice(-80);

let hubCache = null;
function hubHtml() {
  if (hubCache && process.env.NODE_ENV === 'production') return hubCache;
  const f1 = path.join(PUB, 'hub.html'), f2 = path.join(__dirname, '..', 'app', 'src', 'main', 'assets', 'hub.html');
  let h = fs.readFileSync(fs.existsSync(f1) ? f1 : f2, 'utf8');
  // shim menggantikan antara muka Android (window.Android) dengan panggilan ke pelayan
  h = h.replace('</head>', `<script>window.ISD_BASE=${JSON.stringify(BASE)};</script><script src="${BASE}/shim.js"></script></head>`);
  hubCache = h; return h;
}

const routes = {
  /* ---- tanpa sesi ---- */
  'POST /api/login': async (req, res) => {
    const b = await readBody(req); const p = norm(b.phone), pin = String(b.pin || '');
    console.log(new Date().toISOString(), 'login', p ? p.slice(0, 3) + '****' + p.slice(-2) : '(kosong)');
    if (!p || !pin) return J(res, { err: 'Isi no. telefon dan PIN' });
    const us = ((await getJson(F.USERS)).obj || {}).users || {};
    const u = us[p];
    if (!u) return J(res, { err: 'No. telefon belum didaftarkan' });
    if (sha((u.salt || '') + ':' + pin) !== u.hash) return J(res, { err: 'PIN salah' });
    if (!u.active) return J(res, { err: 'Akaun belum diaktifkan oleh root' });
    const token = setSession(req, res, p); J(res, { ok: true, token });
  },
  'POST /api/register': async (req, res) => {
    const b = await readBody(req); const p = norm(b.phone), pin = String(b.pin || ''), name = String(b.name || '').trim();
    if (!name || p.length < 9) return J(res, { err: 'Isi nama dan no. telefon yang sah' });
    if (!/^\d{4,6}$/.test(pin)) return J(res, { err: 'PIN mesti 4-6 digit' });
    let exists = false;
    await mutate(F.USERS, d => {
      d.users = d.users || {};
      if (d.users[p]) { exists = true; return false; }
      const salt = newSalt();
      d.users[p] = { phone: p, name, agency: String(b.agency || '').trim(), note: '', want: String(b.want || ''), role: '', active: false, salt, hash: sha(`${salt}:${pin}`), created: Date.now() };
    });
    J(res, exists ? { err: 'No. telefon sudah didaftarkan' } : { ok: true });
  },
  'POST /api/whoami': async (req, res) => { const s = await currentUser(req); J(res, s ? { ok: true, name: s.name } : { ok: false }); },
  'POST /api/logout': async (req, res) => { res.setHeader('Set-Cookie', `isd_sess=; Path=${BASE || '/'}; Max-Age=0`); J(res, { ok: true }); },
};
/* ---- perlu sesi ---- */
const auth = {
  'POST /api/init': async (s) => {
    const tickets = (await getJson(F.TICKETS)).obj || {}; const updates = (await getJson(F.UPDATES)).obj || {};
    const cr = await crDoc(); const m = meta(s, tickets); if (s._master) m.perf = perfData(tickets, updates, cr);
    return { data: buildData(s, tickets, updates, cr), meta: m, users: isRootOrA(s) ? await listUsers() : [], notices: await listNotices(s), updates: scopedUpdates(s, tickets, updates) };
  },
  'POST /api/notices': async (s) => ({ notices: await listNotices(s) }),
  'POST /api/done': async (s) => {
    const tickets = (await getJson(F.TICKETS, 60000)).obj || {}; const updates = (await getJson(F.UPDATES, 30000)).obj || {};
    return { done: doneData(s, tickets, updates, await crDoc()) };
  },
  'POST /api/update/save': async (s, b) => {
    const id = String(b.id || '');
    const tickets = (await getJson(F.TICKETS, 30000)).obj || {};
    if (!visible(s, tickets, id)) throw new Error('Tiket di luar skop anda');
    const cur0 = (((await getJson(F.UPDATES)).obj || {})[id] || []).slice(-1)[0];
    const cur = (cur0 && cur0.status) || 'OPEN';
    const status = isRootOrA(s) ? (b.status === 'CLOSE' ? 'CLOSE' : 'OPEN') : cur;   // hanya Root / Admin-A tukar status
    const names = [];
    for (const [i, f] of (b.files || []).entries()) {
      const buf = Buffer.from(String(f.data || ''), 'base64'); if (!buf.length) continue;
      if (buf.length > 25 * 1024 * 1024) throw new Error('Fail melebihi 25 MB');
      const nm = f.doc ? `UPD_${id}_${stamp()}_${i}__${safeName(f.label)}` : `UPD_${id}_${stamp()}_${i}.jpg`;
      const r = await dav(MAIN, 'PUT', nm, buf, { 'Content-Type': mimeOf(nm) });
      if (r.code < 200 || r.code >= 300) throw new Error(`${f.doc ? 'Fail' : 'Gambar'} gagal dihantar ke Box (HTTP ${r.code})`);
      names.push(nm);
    }
    const entry = { u: s.phone, n: s.name, date: isRootOrA(s) ? String(b.date || '') : today(), note: String(b.note || ''), status, images: names, saved: Date.now(), via: 'web' };
    if (String(b.sn || '').trim()) entry.sn = String(b.sn).trim().slice(0, 80);
    const updates = await mutate(F.UPDATES, d => { (d[id] = d[id] || []).push(entry); });
    pushCsv();
    return { id, ups: updatesJson(s, updates, id), data: buildData(s, tickets, updates, await crDoc()), updates: scopedUpdates(s, tickets, updates) };
  },
  'POST /api/update/delete': async (s, b) => {
    const id = String(b.id), k = +b.key; let err = null;
    const updates = await mutate(F.UPDATES, d => {
      const a = d[id]; if (!a) { err = 'Update tiada'; return false; }
      const i = a.findIndex(u => +u.saved === k); if (i < 0) { err = 'Update tiada'; return false; }
      if (!isRootOrA(s) && a[i].u !== s.phone) { err = 'Hanya boleh padam update sendiri'; return false; }
      a.splice(i, 1); if (!a.length) delete d[id];
    });
    if (err) throw new Error(err);
    pushCsv();
    const tickets = (await getJson(F.TICKETS, 30000)).obj || {};
    return { id, ups: updatesJson(s, updates, id), data: buildData(s, tickets, updates, await crDoc()), updates: scopedUpdates(s, tickets, updates), msg: 'Update dipadam' };
  },
  'POST /api/update/edit': async (s, b) => {
    const id = String(b.id), k = +b.key; let err = null;
    const updates = await mutate(F.UPDATES, d => {
      const e = (d[id] || []).find(u => +u.saved === k); if (!e) { err = 'Update tiada'; return false; }
      if (!isRootOrA(s) && e.u !== s.phone) { err = 'Hanya boleh edit update sendiri'; return false; }
      if (isRootOrA(s)) e.date = String(b.date || ''); e.note = String(b.note || ''); e.edited = Date.now();
      if (String(b.sn || '').trim()) e.sn = String(b.sn).trim().slice(0, 80); else delete e.sn; e.editedBy = s.name;
      if (isRootOrA(s)) e.status = b.status === 'CLOSE' ? 'CLOSE' : 'OPEN';
    });
    if (err) throw new Error(err);
    pushCsv();
    const tickets = (await getJson(F.TICKETS, 30000)).obj || {};
    return { id, ups: updatesJson(s, updates, id), data: buildData(s, tickets, updates, await crDoc()), updates: scopedUpdates(s, tickets, updates), msg: 'Update dikemas kini' };
  },
  /** Admin-B / pengguna negeri: mohon CLOSE tiket. */
  'POST /api/close/request': async (s, b) => {
    const id = String(b.id || ''), note = String(b.note || '').trim();
    if (isRootOrA(s)) throw new Error('Root / Admin-A boleh terus tukar status');
    const tickets = (await getJson(F.TICKETS, 30000)).obj || {};
    if (!visible(s, tickets, id)) throw new Error('Tiket di luar skop anda');
    if (!note) throw new Error('Catatan kosong');
    const now = Date.now(); let err = null;
    await mutate(F.CLOSEREQ, d => { if (d[id] && d[id].st === 'PENDING') { err = 'Permohonan sudah dihantar'; return false; }
      d[id] = { by: s.phone, n: s.name, time: now, note, st: 'PENDING' }; });
    if (err) throw new Error(err);
    const updates = await mutate(F.UPDATES, d => { const a = d[id] = d[id] || []; const cur = (a[a.length - 1] || {}).status || 'OPEN';
      a.push({ u: s.phone, n: s.name, date: today(), note: '📨 Mohon CLOSE tiket: ' + note, status: cur, images: [], saved: now, closeReq: true, via: 'web' }); });
    pushCsv();
    return { data: buildData(s, tickets, updates, await crDoc()), updates: scopedUpdates(s, tickets, updates), msg: 'Permohonan CLOSE dihantar kepada Root / Admin-A' };
  },
  /** Root / Admin-A: luluskan (CLOSE) atau tolak permohonan. */
  'POST /api/close/decide': async (s, b) => {
    if (!isRootOrA(s)) throw new Error('Hanya Root / Admin-A');
    const id = String(b.id || ''), ok = String(b.accept) === '1', reason = String(b.reason || '').trim();
    if (!ok && !reason) throw new Error('Nyatakan sebab ditolak');
    const now = Date.now(); let err = null;
    await mutate(F.CLOSEREQ, d => { const r = d[id]; if (!r) { err = 'Permohonan tiada'; return false; }
      if (r.st !== 'PENDING') { err = 'Permohonan sudah diproses'; return false; }
      Object.assign(r, { st: ok ? 'APPROVED' : 'REJECTED', dBy: s.name, dAt: now, reason }); });
    if (err) throw new Error(err);
    const updates = await mutate(F.UPDATES, d => { const a = d[id] = d[id] || []; const cur = (a[a.length - 1] || {}).status || 'OPEN';
      a.push({ u: s.phone, n: s.name, date: today(), note: ok ? '✅ Permohonan CLOSE diluluskan' + (reason ? ': ' + reason : '') : '✖ Permohonan CLOSE ditolak: ' + reason,
        status: ok ? 'CLOSE' : cur, images: [], saved: now, via: 'web', dec: true }); });
    pushCsv();
    const tickets = (await getJson(F.TICKETS, 30000)).obj || {};
    return { data: buildData(s, tickets, updates, await crDoc()), updates: scopedUpdates(s, tickets, updates), msg: ok ? `Diluluskan — tiket #${id} CLOSE` : 'Permohonan ditolak' };
  },
  /** Root / Admin-A: tinjau permohonan CLOSE baharu. */
  'POST /api/crpoll': async (s, b) => {
    if (!isRootOrA(s)) return {};
    const cr = await crDoc(); const sig = crypto.createHash('md5').update(JSON.stringify(cr)).digest('hex');
    if (sig === b.sig) return { sig };
    const tickets = (await getJson(F.TICKETS, 30000)).obj || {}, updates = (await getJson(F.UPDATES)).obj || {};
    return { sig, data: buildData(s, tickets, updates, cr), updates: scopedUpdates(s, tickets, updates) };
  },
  /** Master Root: penilaian prestasi & bottleneck oleh Claude AI. */
  'POST /api/ai/eval': async (s, b) => {
    if (!s._master) throw new Error('Hanya Master Root');
    const key = process.env.ANTHROPIC_API_KEY || '';
    if (!key) throw new Error('ANTHROPIC_API_KEY belum ditetapkan dalam docker-compose.yml');
    const r = await fetch('https://api.anthropic.com/v1/messages', { method: 'POST', signal: AbortSignal.timeout(300000),
      headers: { 'content-type': 'application/json', 'x-api-key': key, 'anthropic-version': '2023-06-01' },
      body: JSON.stringify({ model: process.env.CLAUDE_MODEL || 'claude-sonnet-5-5', max_tokens: 6000, system: String(b.system || ''),
        messages: [{ role: 'user', content: String(b.prompt || '').slice(0, 400000) }] }) });
    const j = await r.json().catch(() => ({}));
    if (!r.ok) throw new Error(`Claude HTTP ${r.status} ${(j.error && j.error.message) || ''}`);
    return { text: (j.content || []).filter(c => c.type === 'text').map(c => c.text).join('') };
  },
  'POST /api/user/action': async (s, a) => {
    if (!isRootOrA(s)) throw new Error('Tiada kebenaran');
    const target = norm(a.phone); let err = null;
    await mutate(F.USERS, d => {
      const us = d.users = d.users || {}; const u = us[target]; if (!u) { err = 'Pengguna tiada'; return false; }
      if (target === masterPhone(us) && a.op !== 'districts') { err = 'Master Root tidak boleh diubah'; return false; }
      if (u.role === 'ROOT' && !isRoot(s)) { err = 'Hanya Root boleh ubah akaun Root'; return false; }
      switch (a.op) {
        case 'districts': u.districts = a.districts || []; break;
        case 'save':
          if (!isRoot(s)) { err = 'Hanya root boleh ubah peranan / aktifkan'; return false; }
          u.role = a.role || ''; u.zone = a.zone || ''; u.active = !!a.active; u.districts = a.districts || [];
          if (a.active && !u.approvedBy) u.approvedBy = s.name; break;
        case 'delete': if (!isRoot(s)) { err = 'Hanya root'; return false; } delete us[target]; break;
        case 'resetpin': {
          if (!isRoot(s)) { err = 'Hanya root'; return false; }
          const pin = String(a.pin || ''); if (!/^\d{4,6}$/.test(pin)) { err = 'PIN 4-6 digit'; return false; }
          const salt = newSalt(); u.salt = salt; u.hash = sha(`${salt}:${pin}`); break;
        }
        default: return false;
      }
    });
    return { users: await listUsers(), msg: err || 'Disimpan' };
  },
  'POST /api/notice/send': async (s, b) => {
    if (!isRootOrA(s)) throw new Error('Tiada kebenaran');
    if (!String(b.msg || '').trim()) throw new Error('Mesej kosong');
    await mutate(F.NOTICES, d => {
      const l = d.list = d.list || [];
      l.push({ id: String(Date.now()), time: Date.now(), from: s.phone, fromName: s.name, title: String(b.title || '').trim() || 'Makluman', msg: String(b.msg), target: String(b.target || 'ALL'), recv: {}, read: {} });
      while (l.length > 300) l.shift();
    });
    return { notices: await listNotices(s), msg: 'Notifikasi dihantar' };
  },
  'POST /api/notice/delete': async (s, b) => {
    let err = null;
    await mutate(F.NOTICES, d => {
      const l = d.list || []; const i = l.findIndex(n => n.id === String(b.id)); if (i < 0) return false;
      if (!isRoot(s) && !(isRootOrA(s) && l[i].from === s.phone)) { err = 'Tiada kebenaran'; return false; }
      l.splice(i, 1);
    });
    return { notices: await listNotices(s), msg: err || 'Notifikasi dipadam' };
  },
  'POST /api/notice/ack': async (s, b) => {
    const ids = (b.ids || []).map(String); if (!ids.length) return { ok: true };
    await mutate(F.NOTICES, d => {
      const now = Date.now(); let ch = false;
      for (const n of d.list || []) { if (!ids.includes(n.id)) continue; n.recv = n.recv || {}; n.read = n.read || {};
        if (!n.recv[s.phone]) { n.recv[s.phone] = now; ch = true; } if (!n.read[s.phone]) { n.read[s.phone] = now; ch = true; } }
      if (!ch) return false;
    });
    return { ok: true };
  },
  'POST /api/pin': async (s, b) => {
    if (!/^\d{4,6}$/.test(String(b.new || ''))) throw new Error('PIN baharu mesti 4-6 digit');
    let err = null;
    await mutate(F.USERS, d => {
      const u = ((d.users || {})[s.phone]); if (!u) { err = 'Pengguna tiada'; return false; }
      if (sha((u.salt || '') + ':' + b.old) !== u.hash) { err = 'PIN lama salah'; return false; }
      const salt = newSalt(); u.salt = salt; u.hash = sha(`${salt}:${b.new}`);
    });
    return { msg: err || 'PIN ditukar' };
  },
  'POST /api/rename': async (s, b) => {
    const name = String(b.name || '').trim(); if (!name) throw new Error('Nama kosong');
    await mutate(F.USERS, d => { const u = (d.users || {})[s.phone]; if (!u) return false; u.name = name; });
    return { msg: 'Nama dikemas kini' };
  },
  /** Koordinat sekolah / daerah (Root sahaja) — OpenStreetMap Nominatim, cache dalam Box. */
  'POST /api/geo': async (s, b) => {
    if (!isRoot(s)) throw new Error('Root sahaja');
    const cacheG = (await getJson(F.GEO)).obj || {}; const added = {}; const out = {};
    for (const it of (b.items || []).slice(0, 400)) {
      const qs = it.q || [], lv = it.lv || [];
      for (let k = 0; k < qs.length; k++) {
        const key = String(qs[k]).toLowerCase().trim(); let r = cacheG[key];
        if (!r) {
          r = { none: true };
          try {
            const j = await (await fetch('https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=my&q=' + encodeURIComponent(qs[k] + ', Malaysia'),
              { headers: { 'User-Agent': 'ANUAR-ISD-web (FHSB internal)' }, signal: AbortSignal.timeout(20000) })).json();
            if (j.length) r = { lat: +j[0].lat, lng: +j[0].lon };
          } catch {}
          cacheG[key] = r; added[key] = r; await new Promise(z => setTimeout(z, 1100));
        }
        if (r && r.lat != null) { out[it.id] = { lat: r.lat, lng: r.lng, lvl: lv[k] ?? 2 }; break; }
      }
    }
    if (Object.keys(added).length) mutate(F.GEO, d => { Object.assign(d, added); }).catch(() => {});
    return { geo: out };
  },
};

async function handle(req, res) {
  let url = new URL(req.url, 'http://x'); let p = url.pathname;
  if (BASE && p.startsWith(BASE)) p = p.slice(BASE.length) || '/';
  const key = `${req.method} ${p}`;
  try {
    if (p === '/health') return send(res, 200, 'ok v' + VERSION, 'text/plain');
    if (p === '/api/version') return send(res, 200, { v: VERSION });
    if (p === '/diag') {   // semakan sambungan Box (tiada data sensitif)
      const out = { versi: VERSION, masa: new Date().toISOString(), box: MAIN.base, boxOrigin: BOX_ORIGIN || '(domain awam)', tlsInsecure: process.env.BOX_TLS_INSECURE === '1' };
      try { const r = await dav(MAIN, 'GET', F.USERS); out.users = r.code === 200 ? 'OK' : 'HTTP ' + r.code; } catch (e) { out.users = 'GAGAL: ' + e.message; }
      try { const r = await dav(ATT, 'GET', 'tiada.txt'); out.attachment = 'OK (HTTP ' + r.code + ')'; } catch (e) { out.attachment = 'GAGAL: ' + e.message; }
      return J(res, out);
    }
    if (routes[key]) return await routes[key](req, res);
    if (p === '/login' || p === '/login.html') return send(res, 200, fs.readFileSync(path.join(PUB, 'login.html')), MIME['.html']);
    if (p === '/shim.js') return send(res, 200, fs.readFileSync(path.join(PUB, 'shim.js')), MIME['.js']);

    const s = await currentUser(req);
    if (auth[key]) {
      if (!s) return J(res, { err: 'Sesi tamat', relogin: true }, 401);
      try { const b = await readBody(req); return J(res, await auth[key](s, b)); }
      catch (e) { return J(res, { err: e.message || 'ralat' }); }
    }
    if (req.method === 'GET' && (p === '/' || p === '/index.html')) {
      return send(res, 200, hubHtml(), MIME['.html']);
    }
    if (!s) return send(res, 401, 'Sesi tamat', 'text/plain');
    // Fail update (UPD_<id>_...) dan gambar lampiran ISD (ISD_<id>_...) — hanya tiket dalam skop
    let m = p.match(/^\/file\/(UPD_(\d{4,8})_[^/]+)$/) || p.match(/^\/isdimg\/(ISD_(\d{4,8})_[^/]+)$/);
    if (req.method === 'GET' && m) {
      const name = decodeURIComponent(m[1]); const id = m[2];
      const tickets = (await getJson(F.TICKETS, 60000)).obj || {};
      if (!visible(s, tickets, id)) return send(res, 403, 'Di luar skop', 'text/plain');
      const r = await dav(p.startsWith('/isdimg/') ? ATT : MAIN, 'GET', name);
      if (r.code !== 200) return send(res, 404, 'Tiada', 'text/plain');
      const dl = url.searchParams.get('dl') ? `attachment; filename="${safeName(name.split('__').pop())}"` : 'inline';
      return send(res, 200, r.body, name.startsWith('ISD_') ? 'image/jpeg' : mimeOf(name), { 'Cache-Control': 'private, max-age=86400', 'Content-Disposition': dl });
    }
    if (req.method === 'GET' && p === '/csv') {
      const t = (await getJson(F.TICKETS)).obj || {}, u = (await getJson(F.UPDATES)).obj || {};
      return send(res, 200, ticketsCsv(t, u, s), 'text/csv; charset=utf-8', { 'Content-Disposition': `attachment; filename="ISD_Data_${stamp()}.csv"` });
    }
    send(res, 404, 'Tiada', 'text/plain');
  } catch (e) {
    console.error(key, e);
    if (p.startsWith('/api/')) J(res, { err: e.message || 'ralat pelayan' }, 500); else send(res, 503, '<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="refresh" content="6"><title>ANUAR ISD</title>' +
      '<body style="background:#161412;color:#eee;font-family:sans-serif;display:flex;align-items:center;justify-content:center;min-height:90vh;text-align:center"><div><h2>ANUAR ISD</h2>' +
      '<p>Pelayan sedang menyambung semula ke Box…</p><p style="opacity:.6;font-size:13px">' + String(e.message).replace(/[<>&]/g, '') + '</p><p style="opacity:.6;font-size:13px">Halaman akan dimuat semula sendiri.</p></div>', 'text/html; charset=utf-8');
  }
}

http.createServer(handle).listen(PORT, () => console.log(`ANUAR ISD web: port ${PORT}${BASE ? ' base ' + BASE : ''} • Box ${MAIN.base}`));
