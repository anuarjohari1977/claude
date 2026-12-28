/* AnuarDoc AI — in-app updates from GitHub Releases.
   The build bakes in the GitHub repo it was built from; the app compares the newest release tag
   (v1.0.<build>) with its own versionCode, downloads the APK and opens Android's installer. */
'use strict';
(function () {
  const NN = window.NovaNative;
  const updater = {
    builtInRepo() { return Nova.isNative && NN.updateRepo ? NN.updateRepo() : ''; },
    repo() { return (Nova.settings.get('updateRepo') || '').trim() || updater.builtInRepo(); },
    current() { return Nova.isNative && NN.versionCode ? parseInt(NN.versionCode(), 10) || 0 : 0; },

    async latest() {
      const repo = updater.repo();
      if (!/^[\w.-]+\/[\w.-]+$/.test(repo)) throw new Error('Update source is not set. Enter the GitHub repository (owner/name) in Settings → App updates.');
      const token = (Nova.settings.get('ghToken') || '').trim();
      const headers = { Accept: 'application/vnd.github+json', 'User-Agent': 'AnuarDoc', 'X-GitHub-Api-Version': '2022-11-28' };
      if (token) headers.Authorization = 'Bearer ' + token;
      // List recent releases and take the newest one that carries an AnuarDoc APK
      // (works in a dedicated repo and in a repo shared with another app).
      const r = await Nova.native.http({ url: `https://api.github.com/repos/${repo}/releases?per_page=30`, headers });
      if (r.status === 404) throw new Error(token ? `Repository ${repo} not found.` : `Repository ${repo} not found. If it is private, add a GitHub token in Settings → App updates.`);
      if (r.status === 401 || r.status === 403) throw new Error(`GitHub refused the request (HTTP ${r.status}). Check the token, or try again later.`);
      if (r.status !== 200) throw new Error('GitHub error HTTP ' + r.status);
      let best = null;
      for (const rel of JSON.parse(r.text)) {
        if (rel.draft) continue;
        const apk = (rel.assets || []).find((a) => /^AnuarDocAI.*\.apk$/i.test(a.name));
        const m = /(\d+)\s*$/.exec(rel.tag_name || '');
        if (!apk || !m) continue;
        const build = parseInt(m[1], 10);
        if (!best || build > best.build) best = { build, tag: rel.tag_name, name: rel.name || rel.tag_name, notes: rel.body || '', date: rel.published_at, url: token ? apk.url : apk.browser_download_url, size: apk.size, token };
      }
      if (!best) throw new Error(`No AnuarDoc release found in ${repo} yet — the first build may still be running.`);
      return best;
    },

    async check({ silent = false } = {}) {
      Nova.native.pref('lastUpdateCheck', String(Date.now()));
      let rel;
      try { rel = await updater.latest(); } catch (e) { if (!silent) Nova.error(e); return { error: e.message }; }
      const cur = updater.current();
      if (rel.build <= cur) { if (!silent) Nova.toast(`AnuarDoc is up to date (v1.0.${cur})`, 'ok'); return { upToDate: true, rel }; }
      if (silent && Nova.native.pref('skipBuild') === String(rel.build)) return { skipped: true, rel };
      const body = Nova.h('div', { class: 'body' },
        Nova.h('div', { style: { fontSize: '15px' } }, Nova.h('b', null, rel.name), ` is ready (you have v1.0.${cur || '?'}).`),
        Nova.h('div', { class: 'hint' }, [Nova.fmtSize(rel.size), rel.date ? Nova.fmtDate(Date.parse(rel.date)) : ''].filter(Boolean).join(' • ')),
        rel.notes ? Nova.h('div', { class: 'hint', style: { whiteSpace: 'pre-wrap', maxHeight: '30vh', overflowY: 'auto' } }, rel.notes.slice(0, 1500)) : null,
        Nova.h('div', { class: 'hint' }, 'Your documents and settings are kept. Save any open work first.'));
      const go = await Nova.modal({ title: '⟳ UPDATE AVAILABLE', body, actions: [{ label: 'Skip', value: 'skip' }, { label: 'Later', value: 'later' }, { label: 'Update now', primary: true, value: 'go' }] });
      if (go === 'skip') Nova.native.pref('skipBuild', String(rel.build));
      if (go === 'go') await updater.install(rel);
      return { available: true, rel };
    },

    async install(rel) {
      if (!Nova.isNative) { window.open(rel.url, '_blank'); return; }
      if (!NN.canInstallUpdates()) {
        const ok = await Nova.confirm('Allow AnuarDoc to install updates', 'Android needs your permission once. Turn on “Allow from this source” for AnuarDoc, come back, then tap Update now again.', 'Open settings');
        if (ok) NN.openInstallPermission();
        return;
      }
      Nova.loading('DOWNLOADING UPDATE 0%');
      window.__novaProgress = (id, pct) => Nova.loading('DOWNLOADING UPDATE ' + pct + '%');
      const res = await Nova._callNative('installUpdate', rel.url, rel.token || '');
      Nova.loading(false);
      window.__novaProgress = null;
      if (res && res.needPermission) return Nova.toast('Allow “Install unknown apps” for AnuarDoc, then try again');
      if (res && res.error) return Nova.error(new Error(res.error));
      Nova.toast('Tap “Update” in the Android installer to finish', 'ok');
    },

    /** Quiet check at start-up, at most every 6 hours. */
    autoCheck() {
      if (!Nova.isNative || Nova.settings.get('autoUpdate') === 'off' || !updater.repo()) return;
      const last = parseInt(Nova.native.pref('lastUpdateCheck') || '0', 10);
      if (Date.now() - last < 6 * 3600 * 1000) return;
      setTimeout(() => updater.check({ silent: true }), 4000);
    },
  };
  Nova.updater = updater;
})();
