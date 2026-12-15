/* Jambatan app Android untuk dashboard SLA ISD.
 * Dimuat sebelum skrip dashboard (disisip oleh tools/prepare_web.py).
 *  - window.__APP_CFG : scriptUrl/scriptKey Apps Script daripada Tetapan App
 *  - window.claude.use('downloads') : simpan laporan PDF/XLSX ke folder Download telefon
 *  - pautan <a download> blob/data juga disimpan melalui app
 *  - butang "Tetapan App" dalam bar data; pautan folder Drive disembunyikan
 */
(function () {
  'use strict';
  var B = window.AndroidApp;
  if (!B) return;

  var cfg = {};
  try { cfg = JSON.parse(B.getConfig() || '{}'); } catch (e) { cfg = {}; }
  window.__APP_CFG = cfg;
  document.documentElement.classList.add('in-android-app');

  function blobToB64(blob) {
    return new Promise(function (ok, no) {
      var r = new FileReader();
      r.onload = function () { var s = String(r.result || ''); ok(s.slice(s.indexOf(',') + 1)); };
      r.onerror = function () { no(r.error || new Error('Fail tidak dapat dibaca')); };
      r.readAsDataURL(blob);
    });
  }
  function saveBlob(name, blob) {
    return blobToB64(blob).then(function (b64) {
      var res = B.saveFile(String(name || 'fail'), blob.type || '', b64);
      if (res !== 'ok') throw new Error(res || 'Fail tidak dapat disimpan');
    });
  }

  // Ganti capability 'downloads' claude.ai: dashboard memanggil dl.save({ filename, data })
  var downloads = {
    save: function (o) {
      o = o || {};
      var d = o.data;
      if (!(d instanceof Blob)) d = new Blob([d == null ? '' : d], { type: o.mimeType || o.type || '' });
      return saveBlob(o.filename || o.name || 'fail', d);
    }
  };
  var notHere = function () { var e = new Error('Tidak tersedia dalam app Android'); e.code = 'not_granted'; return Promise.reject(e); };
  window.claude = { use: function (name) { return name === 'downloads' ? Promise.resolve(downloads) : notHere(); } };

  // Sandaran: <a download href="blob:..."> (contoh jsPDF doc.save / FileSaver)
  function grab(a) {
    var href = a && a.href;
    if (!href || !a.hasAttribute('download') || !/^(blob|data):/i.test(href)) return false;
    var name = a.getAttribute('download') || 'fail';
    fetch(href).then(function (r) { return r.blob(); }).then(function (b) { return saveBlob(name, b); })
      .catch(function (e) { B.toast('Gagal simpan fail: ' + ((e && e.message) || e)); });
    return true;
  }
  var aClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function () { if (grab(this)) return; return aClick.apply(this, arguments); };
  var dispatch = EventTarget.prototype.dispatchEvent;
  EventTarget.prototype.dispatchEvent = function (ev) {
    if (this instanceof HTMLAnchorElement && ev && ev.type === 'click' && grab(this)) return false;
    return dispatch.apply(this, arguments);
  };
  document.addEventListener('click', function (ev) {
    var a = ev.target && ev.target.closest ? ev.target.closest('a[download]') : null;
    if (a && grab(a)) ev.preventDefault();
  }, true);

  // Tidak ada pautan terus ke Google Drive dalam app
  var css = document.createElement('style');
  css.textContent = '#drive-link{display:none!important}' +
    '.app-set-btn{appearance:none;font:inherit;display:inline-flex;align-items:center;gap:.35rem;cursor:pointer;border:1px solid var(--color-border-line);background:var(--color-bg);color:var(--color-fg);border-radius:999px;padding:.3rem .8rem;font-weight:500}' +
    '.app-set-btn:focus-visible{outline:2px solid var(--color-fg);outline-offset:2px}';
  document.head.appendChild(css);

  document.addEventListener('DOMContentLoaded', function () {
    var bar = document.getElementById('data-bar');
    if (!bar || document.getElementById('app-settings')) return;
    var btn = document.createElement('button');
    btn.type = 'button'; btn.id = 'app-settings'; btn.className = 'app-set-btn';
    btn.innerHTML = '<svg width="15" height="15" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/></svg><span>Tetapan App</span>';
    btn.addEventListener('click', function () { B.openSettings(); });
    var reload = document.getElementById('drive-reload');
    if (reload && reload.parentNode === bar) reload.insertAdjacentElement('afterend', btn); else bar.appendChild(btn);
  });
})();
