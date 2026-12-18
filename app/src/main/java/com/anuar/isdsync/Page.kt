package com.anuar.isdsync

/** Antara muka hab utama (HTML/JS). */
object Page {
    const val HTML = """<!doctype html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>
*{box-sizing:border-box}
body{margin:0;background:#0b1220;color:#e6edf7;font-family:sans-serif}
header{padding:12px 14px 0;background:linear-gradient(135deg,#0f2a4a,#0b1220);border-bottom:1px solid #1f3a5f}
.hrow{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
h1{margin:0;font-size:17px;letter-spacing:1px;flex:1;min-width:120px}
.scope{font-size:12px;color:#8fb3d9;margin-top:4px}
.me{padding:7px 12px;border-radius:16px;background:#13233d;border:1px solid #2a5080;font-size:12px;color:#cfe1f7}
.hb{padding:9px 12px;border-radius:12px;border:1px solid #2a5080;background:#13233d;color:#cfe1f7;font-size:13px;font-weight:bold;white-space:nowrap}
.hb.on{background:#1a73c8;border-color:#1a73c8;color:#fff}
.hb.ov.on{background:#d9534f;border-color:#d9534f}
.hb.rs{background:#0e3b2f;border-color:#1f8a66;color:#7ff0c4}
.nav{display:flex;gap:4px;margin-top:10px;overflow-x:auto}
.nv{flex:none;padding:11px 14px;color:#8fb3d9;font-size:14px;border-bottom:3px solid transparent}
.nv.on{color:#fff;border-bottom-color:#38e1ff;font-weight:bold}
.badge{background:#d9534f;color:#fff;border-radius:10px;padding:1px 6px;font-size:11px;margin-left:4px}
.view{display:none}.view.on{display:block}
.bar{display:flex;gap:8px;flex-wrap:wrap;padding:12px 12px 0}
.stats{display:grid;grid-template-columns:repeat(auto-fit,minmax(120px,1fr));gap:8px;padding:12px}
.stat{background:#111c30;border:1px solid #1c3557;border-radius:12px;padding:10px;text-align:center}
.stat b{display:block;font-size:22px}.stat span{font-size:11px;color:#9fb6d3}.stat small{display:block;font-size:11px;margin-top:4px}
.tabs{display:flex;gap:8px;overflow-x:auto;padding:4px 12px 10px;position:sticky;top:0;background:#0b1220;z-index:2}
.tab{flex:none;padding:8px 12px;border-radius:18px;border:1px solid #24476f;color:#9fc6ee;font-size:13px}
.tab.on{background:#1a73c8;color:#fff;border-color:#1a73c8}
.tab.r.on{background:#c62828;border-color:#c62828}.tab.g.on{background:#2e7d32;border-color:#2e7d32}
#q{display:block;width:calc(100% - 24px);margin:0 12px 6px;padding:10px;border-radius:10px;border:1px solid #24476f;background:#101a2d;color:#fff;font-size:14px}
.card{margin:8px 12px;padding:12px;border-radius:12px;background:#111c30;border:1px solid #1c3557;border-left-width:5px;overflow-wrap:anywhere}
.row{display:flex;justify-content:space-between;align-items:center;gap:6px}
.id{color:#5fb0ff;font-weight:bold}
.chip{font-size:11px;padding:3px 8px;border-radius:10px;color:#0b1220;font-weight:bold}
.tg{font-size:10px;padding:2px 6px;border-radius:8px;margin-left:4px;font-weight:bold}
.tg.o{background:#5a1f1f;color:#ff9c9c}.tg.u{background:#4a3a0a;color:#ffd166}
.ws{display:inline-flex;align-items:center;gap:5px;font-size:11px;font-weight:bold;padding:3px 9px;border-radius:10px}
.ws i{width:9px;height:9px;border-radius:50%;display:inline-block}
.ws.OPEN{background:#3a1212;color:#ff6b6b}.ws.OPEN i{background:#ff3b3b;box-shadow:0 0 6px #ff3b3b}
.ws.CLOSE{background:#0f3317;color:#6ee68a}.ws.CLOSE i{background:#2ecc55;box-shadow:0 0 6px #2ecc55}
.sek{font-size:15px;margin:6px 0 2px}.isu{font-size:13px;color:#c8d6e8}
.meta{font-size:12px;color:#7f97b5;margin-top:6px;line-height:1.5}
.empty{text-align:center;color:#7f97b5;padding:40px}
.modal{display:none;position:fixed;inset:0;background:rgba(3,8,18,.93);z-index:9;overflow-y:auto}
.mbox{margin:18px 12px 40px;background:#111c30;border:1px solid #2a5080;border-radius:16px;padding:16px;box-shadow:0 0 24px rgba(26,115,200,.35)}
.mtop{display:flex;justify-content:space-between;align-items:center;margin-bottom:10px;gap:8px;flex-wrap:wrap}
.mid{font-size:20px;color:#5fb0ff;font-weight:bold}
.kv{display:flex;gap:10px;padding:8px 0;border-bottom:1px solid #1c3557;font-size:13px}
.k{flex:0 0 34%;color:#7f97b5;text-transform:uppercase;font-size:11px;padding-top:2px}
.v{flex:1;overflow-wrap:anywhere}
.btns{display:flex;gap:10px;margin-top:16px}
.btn{flex:1;text-align:center;padding:12px;border-radius:10px;font-size:14px;font-weight:bold}
.b1{background:#24324a;color:#cfe1f7}.b2{background:#1a73c8;color:#fff}.b3{background:#c62828;color:#fff}.b4{background:#2e7d32;color:#fff}
.up{margin-top:18px;border:1px solid #8a6a1a;border-radius:16px;overflow:hidden;background:#0b1220}
.uph{padding:14px;border-bottom:1px solid #1c3557;display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap}
.upt{display:inline-block;background:#f5b324;color:#1b1200;font-weight:bold;letter-spacing:3px;padding:10px 16px;border-radius:12px;font-family:monospace;font-size:15px}
.upb{padding:14px}
.none{border:1px dashed #2a4466;border-radius:12px;padding:16px;text-align:center;color:#9fb6d3;font-size:14px}
.ui{border:1px solid #1c3557;border-left-width:4px;border-radius:12px;padding:10px;margin-bottom:10px;background:#101a2d}
.ui.OPEN{border-left-color:#ff3b3b}.ui.CLOSE{border-left-color:#2ecc55}
.ud{color:#f5b324;font-family:monospace;font-size:13px}.us{color:#6f87a5;font-size:11px}
.un{margin-top:6px;font-size:14px;white-space:pre-wrap}
.th{display:flex;flex-wrap:wrap;gap:8px;margin-top:8px}
.th div{position:relative}
.th img{width:72px;height:72px;object-fit:cover;border-radius:8px;border:1px solid #2a4466;background:#1a2a44}
.th span{position:absolute;top:-6px;right:-6px;background:#d9534f;color:#fff;border-radius:50%;width:20px;height:20px;text-align:center;font-size:13px;line-height:20px}
.lbl{color:#f5b324;letter-spacing:4px;font-family:monospace;font-size:15px;margin:16px 0 10px;border-top:1px solid #1c3557;padding-top:14px}
.dt{display:inline-flex;align-items:center;gap:6px;border:2px solid #1f6f80;border-radius:22px;padding:8px 14px;color:#38e1ff;font-family:monospace;font-size:15px}
.dt input{background:transparent;border:0;color:#38e1ff;font-family:monospace;font-size:15px;color-scheme:dark}
.stsel{display:flex;gap:10px;margin-top:12px}
.sb{flex:1;text-align:center;padding:12px;border-radius:12px;border:2px solid #2a4466;color:#9fb6d3;font-weight:bold}
.sb.OPEN.on{border-color:#ff3b3b;background:#3a1212;color:#ff8a8a}
.stro{margin-top:12px;padding:12px;border:2px dashed #2a4466;border-radius:12px;color:#cfe1f7;font-size:14px}
.sb.CLOSE.on{border-color:#2ecc55;background:#0f3317;color:#7df09a}
textarea,.in,select{width:100%;margin-top:12px;background:#111c30;border:2px solid #1f3a5f;border-radius:12px;color:#fff;padding:12px;font-size:15px}
textarea{min-height:110px}
.pk{display:flex;gap:10px;margin-top:12px}
.pb{flex:1;text-align:center;border:2px solid #1f6f80;border-radius:26px;padding:12px;color:#38e1ff;font-weight:bold;font-size:14px}
.gl{margin-top:12px;font-size:15px}
.sv{margin-top:16px;background:#00e5ff;color:#001018;text-align:center;padding:15px;border-radius:30px;font-weight:bold;letter-spacing:4px;font-family:monospace;font-size:16px}
.sv.dis{opacity:.5}
.sec{margin:14px 12px;background:#111c30;border:1px solid #1c3557;border-radius:14px;padding:12px;overflow-x:auto}
.sec h3{margin:0 0 10px;font-size:15px;color:#38e1ff}
table{border-collapse:collapse;width:100%;font-size:12.5px}
th{background:#1a3a5f;color:#fff;text-align:left;padding:7px 8px;white-space:nowrap}
td{padding:7px 8px;border-bottom:1px solid #1c3557;vertical-align:top}
tr:nth-child(even) td{background:#0f182a}
td.OPEN{color:#ff6b6b;font-weight:bold}td.CLOSE{color:#6ee68a;font-weight:bold}
.bar2{height:8px;background:#24324a;border-radius:5px;overflow:hidden;min-width:60px}.bar2 i{display:block;height:100%;background:#2ecc55}
.usr{margin:10px 12px;background:#111c30;border:1px solid #1c3557;border-radius:12px;padding:12px}
.usr.pend{border-color:#f5b324}
.usr .nm{font-weight:bold;font-size:15px}.usr .sm{font-size:12px;color:#8fb3d9;margin-top:3px}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:8px}
.ntc{margin:10px 12px;background:#111c30;border:1px solid #1c3557;border-left:4px solid #38e1ff;border-radius:12px;padding:12px}
.ntc b{font-size:15px}.ntc .sm{font-size:11px;color:#7f97b5;margin-top:6px}
.off{background:#4a3a0a;color:#ffd166;font-size:12px;padding:8px 12px;margin:10px 12px;border-radius:10px}
.load{text-align:center;color:#8fb3d9;padding:60px 20px}
.cb{display:flex;gap:10px;align-items:flex-start}.cl{flex:1;min-width:0}
.late{flex:none;min-width:84px;text-align:center;border-radius:12px;padding:8px 6px;margin-top:6px;border:2px solid}
.late b{display:block;font-size:24px;line-height:1.1}.late small{display:block;font-size:10.5px;margin-top:2px}
.late.over{border-color:#ff3b3b;background:#2a0f12;color:#ff6b6b}
.late.soon{border-color:#f5b324;background:#2a220c;color:#ffd166}
.late.done{border-color:#2ecc55;background:#0f2a17;color:#6ee68a}
#topbtn{position:fixed;right:16px;bottom:20px;z-index:8;background:#1a73c8;color:#fff;border-radius:26px;padding:12px 16px;font-weight:bold;font-size:14px;box-shadow:0 4px 16px rgba(0,0,0,.5);display:none}
.backbar{padding:12px 12px 0}

/* ===== Tema cerah: krim lembut ===== */
body.light{background:#f8f3e8;color:#3b3226}
body.light header{background:linear-gradient(135deg,#fffaf0,#f3ead8);border-bottom:1px solid #e3d5b8}
body.light h1{color:#5a4630}
body.light .scope,body.light .sub{color:#8a7558}
body.light .me,body.light .hb{background:#fffdf7;border-color:#dcc9a6;color:#5a4630}
body.light .hb.on{background:#2f6f8f;border-color:#2f6f8f;color:#fff}
body.light .hb.ov.on{background:#c94c4c;border-color:#c94c4c}
body.light .hb.rs{background:#e8f4ec;border-color:#8cc5a0;color:#2e7d4f}
body.light .nv{color:#8a7558}body.light .nv.on{color:#3b3226;border-bottom-color:#c98a2c}
body.light .stat,body.light .card,body.light .sec,body.light .usr,body.light .ntc,body.light .mbox{background:#fffdf8;border-color:#e8dcc4;box-shadow:0 1px 4px rgba(120,90,40,.08)}
body.light .stat span{color:#8a7558}
body.light .tabs{background:#f8f3e8}
body.light .tab{border-color:#dcc9a6;color:#6d5a40;background:#fffdf7}
body.light .tab.on{background:#2f6f8f;border-color:#2f6f8f;color:#fff}
body.light .tab.r.on{background:#c94c4c;border-color:#c94c4c}body.light .tab.g.on{background:#3d8b57;border-color:#3d8b57}
body.light #q,body.light .in,body.light select,body.light textarea{background:#fffdf8;border-color:#dcc9a6;color:#3b3226}
body.light .id,body.light .mid{color:#2f6f8f}
body.light .isu{color:#5a4a36}body.light .meta,body.light .us,body.light .sm,body.light .k{color:#8a7558}
body.light .kv{border-bottom-color:#efe4cf}
body.light .modal{background:rgba(90,70,40,.35)}
body.light .mbox{box-shadow:0 6px 30px rgba(120,90,40,.25)}
body.light .b1{background:#efe6d4;color:#5a4630}body.light .b2{background:#2f6f8f}
body.light .up{background:#fffaf0;border-color:#e0c48a}
body.light .uph,body.light .lbl{border-color:#efe4cf}
body.light .upt{background:#f2c35b;color:#4a3410}
body.light .lbl,body.light .ud{color:#b07a1f}
body.light .none,body.light .stro{border-color:#dcc9a6;color:#8a7558}
body.light .ui{background:#fffdf8;border-color:#e8dcc4}
body.light .dt,body.light .pb{border-color:#7fb3c4;color:#2f6f8f}
body.light .dt input{color:#2f6f8f;color-scheme:light}
body.light .sb{border-color:#dcc9a6;color:#8a7558}
body.light .sb.OPEN.on{background:#fbe5e2;border-color:#d9534f;color:#b3261e}
body.light .sb.CLOSE.on{background:#e3f4e7;border-color:#3d8b57;color:#2e7d4f}
body.light .sv{background:#2f8fa8;color:#fff}
body.light .ws.OPEN{background:#fbe5e2;color:#b3261e}body.light .ws.CLOSE{background:#e3f4e7;color:#2e7d4f}
body.light .tg.o{background:#fbe5e2;color:#b3261e}body.light .tg.u{background:#fbf0d3;color:#8a6510}
body.light th{background:#e9dcc3;color:#3b3226}
body.light td{border-bottom-color:#efe4cf}body.light tr:nth-child(even) td{background:#fbf6ec}
body.light .bar2{background:#efe6d4}
body.light .late.over,body.light .late.L{background:#fbe5e2;color:#b3261e;border-color:#e8a29b}
body.light .late.soon,body.light .late.D{background:#fbf0d3;color:#8a6510;border-color:#e6c875}
body.light .late.done,body.light .late.C{background:#e3f4e7;color:#2e7d4f;border-color:#9fd1ad}
body.light .usr.pend{border-color:#e0b04a}body.light .ntc{border-left-color:#2f8fa8}
body.light .off{background:#fbf0d3;color:#8a6510}
body.light .empty,body.light .load{color:#8a7558}
body.light #topbtn,body.light #topBtn{background:#2f6f8f}
#map{height:58vh;margin:10px 12px;border-radius:14px;overflow:hidden;border:1px solid #1c3557;background:#0f182a}
.mrow{cursor:pointer}.mdot{display:inline-block;width:10px;height:10px;border-radius:50%;margin-right:4px}
.leaflet-popup-content{font-size:13px;line-height:1.45;color:#222}
.leaflet-popup-content .pb2{display:inline-block;margin-top:6px;background:#1a73c8;color:#fff;padding:6px 10px;border-radius:8px;font-weight:bold}
.ntc.new{border-left-color:#ff9f1c;box-shadow:0 0 0 1px #ff9f1c55}
.dlv{display:flex;flex-wrap:wrap;gap:6px;margin-top:8px}
.dl{font-size:11.5px;padding:4px 8px;border-radius:10px;background:#1a2a44;color:#cfe1f7}
.dl.r{background:#0f3317;color:#6ee68a}.dl.v{background:#13304a;color:#7cc4ff}.dl.p{background:#3a2e0a;color:#ffd166}
.dd summary{font-size:12px;color:#38e1ff;margin-top:8px}
.dlb{padding:6px 10px;font-size:12px;background:#3a1212!important;border-color:#6b2020!important;color:#ff8a8a!important}
body.light .dl{background:#efe6d4;color:#5a4630}body.light .dl.r{background:#e3f4e7;color:#2e7d4f}body.light .dl.v{background:#e2eff7;color:#2f6f8f}body.light .dl.p{background:#fbf0d3;color:#8a6510}
body.light .dd summary{color:#2f6f8f}body.light .dlb{background:#fbe5e2!important;border-color:#e8a29b!important;color:#b3261e!important}
.thm{padding:7px 11px;border-radius:16px;font-size:14px;background:#13233d;border:1px solid #2a5080}
body.light .thm{background:#fffdf7;border-color:#dcc9a6}
body.light .sec h3{color:#2f6f8f}
body.light .stat b,body.light .stat small,body.light td.CLOSE,body.light td.OPEN{filter:brightness(.72) saturate(1.3)}

/* ================= ANIMASI (semua tema) ================= */
@keyframes viewIn{from{opacity:0;transform:translateY(12px);filter:blur(10px)}to{opacity:1;transform:none;filter:none}}
@keyframes itemIn{from{opacity:0;transform:translateY(14px) scale(.985);filter:blur(6px)}to{opacity:1;transform:none;filter:none}}
@keyframes pop{from{opacity:0;transform:translateY(16px) scale(.96);filter:blur(8px)}to{opacity:1;transform:none;filter:none}}
@keyframes grow{from{width:0}}
@keyframes shimmer{0%{background-position:-200px 0}100%{background-position:200px 0}}
.view.on.anim{animation:viewIn .5s cubic-bezier(.2,.8,.2,1)}
.ai{animation:itemIn .55s cubic-bezier(.2,.8,.2,1) both;animation-delay:calc(var(--i,0)*45ms)}
.mbox{animation:pop .42s cubic-bezier(.2,.8,.2,1)}
.bar2 i{animation:grow 1s cubic-bezier(.2,.8,.2,1)}
.hb,.tab,.card,.nv,.sb-it,.pb,.btn,.sv{transition:transform .15s,background-color .3s,color .3s,box-shadow .3s,border-color .3s}
.hb:active,.tab:active,.card:active,.btn:active,.sv:active,.pb:active{transform:scale(.97)}
.viz{display:flex;gap:10px;flex-wrap:wrap;padding:0 12px}
.vbox{flex:1 1 220px;background:#111c30;border:1px solid #1c3557;border-radius:14px;padding:14px;position:relative}
.vbox h4{margin:0 0 6px;font-size:13px;color:#9fb6d3;font-weight:normal}
.gauge{display:flex;align-items:center;gap:16px}
.gauge svg{width:132px;height:132px;transform:rotate(-90deg)}
.gauge .gt{position:absolute;left:14px;top:14px;width:132px;height:132px;display:flex;flex-direction:column;align-items:center;justify-content:center;margin-top:20px}
.gauge .gt b{font-size:26px}.gauge .gt span{font-size:11px;color:#9fb6d3}
.ring{transition:stroke-dashoffset 1.4s cubic-bezier(.2,.8,.2,1)}
.gleg div{font-size:13px;margin:6px 0}.gleg b{font-size:18px;display:block}
.chart path.ln{transition:stroke-dashoffset 1.6s cubic-bezier(.2,.8,.2,1)}
.chart path.ar{transition:opacity 1.2s .5s}
#side,#gtop,.ptitle,.scrim{display:none}

/* ================= TEMA KACA MERAH ================= */
body.glass{background:#141414;color:#ececec}
body.glass::before{content:'';position:fixed;inset:-40px;z-index:-1;
 background:radial-gradient(ellipse at 75% 8%,rgba(255,255,255,.09),transparent 45%),
  radial-gradient(ellipse at 15% 85%,rgba(224,53,43,.13),transparent 55%),
  radial-gradient(ellipse at 90% 70%,rgba(255,255,255,.04),transparent 40%),
  repeating-linear-gradient(90deg,rgba(255,255,255,.018) 0 2px,transparent 2px 160px),
  linear-gradient(160deg,#2b2b2b 0%,#1b1b1b 45%,#0e0e0e 100%);filter:blur(2px)}
body.glass header{display:none}
body.glass .stat,body.glass .card,body.glass .sec,body.glass .usr,body.glass .ntc,body.glass .mbox,body.glass .up,body.glass .vbox,body.glass .ui{
 background:rgba(255,255,255,.055);border:1px solid rgba(255,255,255,.085);border-radius:18px;
 -webkit-backdrop-filter:blur(18px);backdrop-filter:blur(18px);box-shadow:0 12px 34px rgba(0,0,0,.35),inset 0 1px 0 rgba(255,255,255,.06)}
body.glass .card{border-left-width:1px}
body.glass .card::before{content:'';position:absolute}
body.glass .tabs{background:transparent}
body.glass .tab,body.glass .hb{background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.09);color:#d6d6d6;border-radius:20px}
body.glass .tab.on,body.glass .hb.on,body.glass .hb.ov.on,body.glass .tab.r.on{background:#e0352b;border-color:#e0352b;color:#fff;box-shadow:0 6px 20px rgba(224,53,43,.45)}
body.glass .tab.g.on{background:#2fa35a;border-color:#2fa35a;box-shadow:0 6px 20px rgba(47,163,90,.35)}
body.glass .hb.rs{background:#e0352b;border-color:#e0352b;color:#fff;box-shadow:0 6px 20px rgba(224,53,43,.4)}
body.glass #q,body.glass .in,body.glass select,body.glass textarea{background:rgba(0,0,0,.28);border:1px solid rgba(255,255,255,.1);color:#eee;border-radius:14px}
body.glass .id,body.glass .mid{color:#ff7a6b}
body.glass .meta,body.glass .us,body.glass .sm,body.glass .k,body.glass .stat span,body.glass .scope,body.glass .vbox h4,body.glass .gauge .gt span{color:#9a9a9a}
body.glass .isu{color:#cfcfcf}
body.glass .kv{border-bottom-color:rgba(255,255,255,.07)}
body.glass .modal{background:rgba(10,10,10,.55);-webkit-backdrop-filter:blur(10px);backdrop-filter:blur(10px)}
body.glass .b1{background:rgba(255,255,255,.08);color:#ddd}body.glass .b2,body.glass .sv{background:#e0352b;color:#fff;box-shadow:0 6px 20px rgba(224,53,43,.4)}
body.glass .upt{background:#e0352b;color:#fff}body.glass .lbl,body.glass .ud{color:#ff8a7a}
body.glass .dt,body.glass .pb{border-color:rgba(255,255,255,.16);color:#f0f0f0}body.glass .dt input{color:#f0f0f0}
body.glass th{background:rgba(255,255,255,.08);color:#eee}body.glass td{border-bottom-color:rgba(255,255,255,.06)}
body.glass tr:nth-child(even) td{background:rgba(255,255,255,.025)}
body.glass .bar2{background:rgba(255,255,255,.08)}body.glass .bar2 i{background:#2fa35a}
body.glass .sec h3{color:#fff}
body.glass .none,body.glass .stro{border-color:rgba(255,255,255,.14);color:#aaa}
body.glass .late.L{background:rgba(224,53,43,.16);border-color:rgba(224,53,43,.35);color:#ff8a7a}
body.glass .late.D{background:rgba(240,168,48,.14);border-color:rgba(240,168,48,.35);color:#f3c26b}
body.glass .late.C{background:rgba(47,163,90,.16);border-color:rgba(47,163,90,.35);color:#7fe0a0}
body.glass .late.N{background:rgba(255,255,255,.05);border-color:rgba(255,255,255,.1);color:#999}
body.glass #topBtn,body.glass #topbtn{background:#e0352b}
body.glass .ptitle{display:block;padding:18px 16px 4px}
body.glass .ptitle h2{margin:0;font-size:30px;font-weight:600;letter-spacing:.3px;color:#f5f5f5}
body.glass .ptitle p{margin:6px 0 0;color:#9a9a9a;font-size:14px}
body.glass .ptitle.anim h2{animation:itemIn .5s cubic-bezier(.2,.8,.2,1)}
body.glass .ptitle.anim p{animation:itemIn .5s .08s cubic-bezier(.2,.8,.2,1) both}
/* bar atas */
body.glass #gtop{display:flex;align-items:center;gap:10px;position:sticky;top:0;z-index:6;padding:10px 12px;
 background:rgba(20,20,20,.55);-webkit-backdrop-filter:blur(16px);backdrop-filter:blur(16px);border-bottom:1px solid rgba(255,255,255,.06)}
#gtop .crumb{font-size:13px;color:#bdbdbd;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;min-width:0;flex:0 1 auto;max-width:42%}
#gtop .crumb i{font-style:normal;color:#7d7d7d;margin:0 6px}
#gtop .gs{flex:1;min-width:140px;display:flex;align-items:center;gap:6px;background:rgba(255,255,255,.07);border:1px solid rgba(255,255,255,.1);border-radius:22px;padding:7px 12px}
#gtop .gs input{flex:1;min-width:0;background:transparent;border:0;color:#eee;font-size:14px;outline:none}
.gi{width:36px;height:36px;flex:none;border-radius:50%;display:flex;align-items:center;justify-content:center;background:rgba(255,255,255,.07);border:1px solid rgba(255,255,255,.1);position:relative}
.gi svg{width:18px;height:18px;stroke:#ddd;fill:none;stroke-width:1.8}
.gi .dot{position:absolute;top:-3px;right:-3px;background:#e0352b;color:#fff;border-radius:9px;font-size:10px;padding:1px 5px}
.gnew{flex:none;background:#e0352b;color:#fff;font-weight:bold;font-size:13px;padding:9px 14px;border-radius:20px;box-shadow:0 6px 18px rgba(224,53,43,.45);white-space:nowrap}
.av{width:36px;height:36px;flex:none;border-radius:50%;background:#efdcae;color:#3b2f12;font-weight:bold;font-size:13px;display:flex;align-items:center;justify-content:center}
.burger{display:flex}
/* sidebar */
body.glass #side{display:flex;flex-direction:column;position:fixed;z-index:20;top:10px;bottom:10px;left:10px;width:218px;padding:14px 10px;
 background:rgba(30,30,30,.72);border:1px solid rgba(255,255,255,.09);border-radius:22px;-webkit-backdrop-filter:blur(22px);backdrop-filter:blur(22px);
 box-shadow:0 20px 50px rgba(0,0,0,.5);transform:translateX(-260px);transition:transform .45s cubic-bezier(.2,.8,.2,1);overflow-y:auto}
body.glass.drawer #side{transform:none}
body.glass.drawer .scrim{display:block;position:fixed;inset:0;z-index:19;background:rgba(0,0,0,.45);-webkit-backdrop-filter:blur(3px);backdrop-filter:blur(3px)}
@media(min-width:640px){
 body.glass{padding-left:238px}
 body.glass #side{transform:none}
 body.glass .burger{display:none}
 body.glass.drawer .scrim{display:none}
 body.glass .modal{padding-left:238px}
}
body.glass .modal{z-index:30}
.sb-logo{display:flex;align-items:center;gap:10px;padding:4px 6px 12px}
.sb-logo .lg{width:38px;height:38px;border-radius:11px;background:linear-gradient(145deg,#ff5a4a,#c8261c);display:flex;align-items:center;justify-content:center;box-shadow:0 6px 16px rgba(224,53,43,.5)}
.sb-logo .lg svg{width:20px;height:20px;stroke:#fff;fill:none;stroke-width:2}
.sb-logo b{display:block;font-size:17px;color:#fff}.sb-logo span{font-size:11px;color:#9a9a9a}
.sb-sec{font-size:10.5px;letter-spacing:1.6px;color:#7d7d7d;margin:14px 8px 6px}
.sb-nav{position:relative}
.sind{position:absolute;left:0;right:0;height:40px;border-radius:12px;background:linear-gradient(90deg,#e8392d,#c92a20);
 box-shadow:0 8px 24px rgba(224,53,43,.55);transition:transform .45s cubic-bezier(.3,1.25,.4,1),height .3s,opacity .3s;z-index:0}
.sb-it{position:relative;z-index:1;display:flex;align-items:center;gap:10px;padding:10px 10px;border-radius:12px;color:#cfcfcf;font-size:14px;height:40px;box-sizing:border-box}
.sb-it svg{width:17px;height:17px;stroke:currentColor;fill:none;stroke-width:1.8;flex:none}
.sb-it.on{color:#fff;font-weight:600}
.sb-it .bd{margin-left:auto;font-size:11px;min-width:20px;height:20px;border-radius:10px;display:flex;align-items:center;justify-content:center;background:rgba(255,255,255,.1);color:#ddd;padding:0 5px}
.sb-it .bd.r{background:#e0352b;color:#fff}
.sb-card{margin-top:auto;background:rgba(255,255,255,.05);border:1px solid rgba(255,255,255,.08);border-radius:14px;padding:12px}
.sb-card small{color:#9a9a9a;font-size:11px}.sb-card b{display:block;font-size:22px;color:#fff;margin:3px 0}
.sb-card i{font-style:normal;font-size:11px;color:#9a9a9a}.sb-card i:before{content:'';display:inline-block;width:7px;height:7px;border-radius:50%;background:#2fa35a;margin-right:5px}
.sb-sw{display:flex;align-items:center;justify-content:space-between;padding:12px 8px 6px;font-size:13px;color:#cfcfcf}
.sw{width:40px;height:22px;border-radius:12px;background:#555;position:relative;transition:background .3s}
.sw:after{content:'';position:absolute;top:3px;left:3px;width:16px;height:16px;border-radius:50%;background:#fff;transition:transform .3s cubic-bezier(.3,1.3,.5,1)}
.sw.on{background:#e0352b}.sw.on:after{transform:translateX(18px)}
.sb-user{display:flex;align-items:center;gap:10px;padding:10px 6px 2px}
.sb-user b{font-size:13px;color:#eee;display:block}.sb-user span{font-size:11px;color:#9a9a9a}
</style></head><body>
<div class="scrim" onclick="document.body.classList.remove('drawer')"></div>
<aside id="side"></aside>
<div id="gtop"></div>
<header>
 <div class="hrow"><h1>ANUAR ISD</h1><span class="thm" id="thm" onclick="toggleTheme()">☀️</span><span class="me" id="me" onclick="openM('pinM')"></span></div>
 <div class="scope" id="scope"></div>
 <div class="hrow" id="adm" style="margin-top:8px"></div>
 <div class="nav" id="nav"></div>
</header>
<div id="offline"></div>

<div class="ptitle" id="ptitle"><h2></h2><p></p></div>
<div class="view on" id="v_t">
 <div class="bar"><span class="hb ov" id="bO" onclick="setList('o')"></span><span class="hb" id="bP" onclick="setList('p')"></span></div>
 <div class="stats" id="stats"></div>
 <div class="tabs" id="tabs"></div>
 <div class="tabs" id="wtabs" style="position:static;padding-top:0"></div>
 <input id="q" placeholder="Cari ID, sekolah, pemohon, isu…">
 <div id="list"><div class="load">Memuatkan data…</div></div>
</div>
<div class="view" id="v_a"></div>
<div class="view" id="v_u"></div>
<div class="view" id="v_n"></div>
<div class="view" id="v_m"></div>

<div id="topbtn" onclick="toMenu()">⬆ Menu</div>
<div class="modal" id="modal" onclick="if(event.target.id=='modal')closeModal()"><div class="mbox" id="mbox"></div></div>
<div class="modal" id="npM"><div class="mbox">
 <div class="mid">🔔 Notifikasi baharu</div>
 <div id="npBody" style="margin-top:10px"></div>
 <div class="btns"><div class="btn b1" onclick="npOk();show('n')">Lihat semua</div><div class="btn b2" onclick="npOk()">OK, faham</div></div>
</div></div>
<div class="modal" id="pinM" onclick="if(event.target.id=='pinM')closeM('pinM')"><div class="mbox">
 <div class="mid" id="pinName"></div><div class="us" id="pinRole"></div>
 <div class="lbl">NAMA PAPARAN</div>
 <input class="in" id="pn" placeholder="Nama penuh">
 <div class="btns"><div class="btn b2" onclick="Android.rename(gv('pn'));closeM('pinM')">Simpan nama</div></div>
 <div class="lbl">TUKAR PIN</div>
 <input class="in" id="p0" type="password" inputmode="numeric" placeholder="PIN lama">
 <input class="in" id="p1" type="password" inputmode="numeric" placeholder="PIN baharu (4-6 digit)">
 <div class="btns"><div class="btn b2" onclick="Android.changePin(gv('p0'),gv('p1'));closeM('pinM')">Tukar PIN</div></div>
 <div class="btns"><div class="btn b1" onclick="closeM('pinM')">← Kembali</div><div class="btn b3" onclick="Android.logout()">⎋ Log keluar</div></div>
</div></div>

<script>
let DATA=[], META={}, USERS=[], NOTICES=[];
const ALLST=['Perak','Putrajaya','Melaka','Negeri Sembilan','Lain-lain'];
const CLR={'Perak':'#e8b931','Putrajaya':'#3fb6a8','Melaka':'#e05a5a','Negeri Sembilan':'#a48cf5','Lain-lain':'#6b7f99'};
let cur='Semua', lst='p', wf='Semua', view='t', curId=null, pending=[], newSt='OPEN', THUMBS={};
function gv(id){return document.getElementById(id).value.trim()}
function el(id){return document.getElementById(id)}
function col(o,k){for(const h in o){if(h.toUpperCase().indexOf(k)>=0)return o[h]}return ''}
function esc(s){return String(s==null?'':s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]))}
function st(d){return ALLST.indexOf(d.negeri)>=0?d.negeri:'Lain-lain'}
function wsb(s){return '<span class="ws '+s+'"><i></i>'+(s=='CLOSE'?'CLOSE':'OPEN')+'</span>'}
function openM(id){el(id).style.display='block'}
let THEME='dark';
function applyTheme(t){THEME=t; document.body.classList.toggle('light',t=='light'); document.body.classList.toggle('glass',t=='glass');
 const nx={dark:['☀️','Tema cerah (krim)'],light:['◆','Tema kaca merah'],glass:['🌙','Tema gelap']}[t]||['☀️',''];
 if(el('thm')){el('thm').textContent=nx[0]; el('thm').title=nx[1]}
 const sw=document.querySelector('.sb-sw .sw'); if(sw) sw.classList.toggle('on',t=='glass'); setTimeout(moveInd,30)}
function toggleTheme(){const t={dark:'light',light:'glass',glass:'dark'}[THEME]||'dark'; applyTheme(t); Android.setTheme(t)}
function setGlass(on){const t=on?'glass':'dark'; applyTheme(t); Android.setTheme(t)}
function goBack(){ if(closeModal()) return true; if(view!='t'){show('t');return true} if(window.scrollY>200){toMenu();return true} return false }
function toMenu(){ if(el('modal').style.display=='block'){closeModal()} window.scrollTo({top:0,behavior:'smooth'}) }
window.addEventListener('scroll',()=>{el('topbtn').style.display=window.scrollY>250?'block':'none'});
function back(){return '<div class="backbar"><span class="hb" onclick="show(\'t\')">← Kembali ke Tiket</span> <span class="hb" onclick="toMenu()">⬆ Menu atas</span></div>'}
function parseD0(s){const m=(s||'').match(/(\d{1,2})\/(\d{1,2})\/(\d{4})/); return m?new Date(+m[3],+m[2]-1,+m[1]):null}
function lateDays(d){const dd=parseD0(col(d.cols,'DUE')); if(!dd) return null; const t=new Date(); t.setHours(0,0,0,0); return Math.floor((t-dd)/864e5)}
function lateBox(d){const n=lateDays(d); if(n==null) return '';
 if(d.ws=='CLOSE') return '<div class="late done"><b>✔</b><small>Selesai</small></div>';
 if(n>0) return '<div class="late over"><b>'+n+'</b><small>hari lewat</small></div>';
 if(n==0) return '<div class="late soon"><b>0</b><small>due hari ini</small></div>';
 return '<div class="late soon"><b>'+(-n)+'</b><small>hari lagi</small></div>'}
function closeM(id){el(id).style.display='none'}

function init(d,m,u,n){
 DATA=d; META=m; USERS=u; NOTICES=n;
 el('me').textContent=META.name+' • '+META.roleName;
 el('pinName').textContent=META.name; el('pn').value=META.name||''; el('pinRole').textContent=META.roleName+' • '+META.phone;
 el('scope').textContent='Skop: '+META.scope+' • Kemas kini ISD: '+META.last+(META.note?' • '+META.note:'');
 el('offline').innerHTML=META.online===false?'<div class="off">⚠ Tiada sambungan ke Box — memaparkan data simpanan terakhir.</div>':'';
 el('adm').innerHTML=META.admin?'<span class="hb" onclick="Android.isd()">🌐 Skrin ISD</span><span class="hb rs" onclick="Android.resync()">⟳ Salin Semula</span>':'<span class="hb" onclick="Android.reload()">⟳ Muat semula</span>';
 let nav='<div class="nv" data-v="t">🎫 Tiket</div>';
 if(META.admin) nav+='<div class="nv" data-v="a">📊 Analisis</div><div class="nv" data-v="u">👥 Pengguna'+(USERS.filter(x=>!x.active).length?'<span class="badge">'+USERS.filter(x=>!x.active).length+'</span>':'')+'</div>';
 if(META.root) nav+='<div class="nv" data-v="m">🗺️ Peta</div>';
 nav+='<div class="nv" data-v="n">🔔 Notifikasi'+(unread().length?'<span class="badge">'+unread().length+'</span>':'')+'</div>';
 el('nav').innerHTML=nav;
 document.querySelectorAll('.nv').forEach(x=>x.onclick=()=>show(x.dataset.v));
 buildChrome(); applyTheme(META.theme||'glass');
 if(META.tab=='notice'){META.tab='';show('n')} else { show(view); setTimeout(noticePopup,600) }
}
function show(v){view=v;document.querySelectorAll('.nv').forEach(x=>x.classList.toggle('on',x.dataset.v==v));
 ['t','a','u','n','m'].forEach(x=>el('v_'+x).classList.toggle('on',x==v));
 ANIM=true;
 if(v=='m'){ if(META.root) mapView(); }
 if(v=='t')render(); if(v=='a')analysis(); if(v=='u')users(); if(v=='n')notices(); window.scrollTo(0,0)
 setTitle(v); moveInd(); animateView(v)}

// ---------------- TIKET ----------------
function inList(d){return lst=='o'?d.o:d.p}
function base(){return DATA.filter(d=>inList(d))}
function setList(x){lst=x;cur='Semua';ANIM=true;render();window.scrollTo(0,0)}
function render(){
 el('bO').textContent='⚠ Requests Overdue ('+DATA.filter(d=>d.o).length+')';
 el('bP').textContent='⏳ Pending Requests ('+DATA.filter(d=>d.p).length+')';
 el('bO').className='hb ov'+(lst=='o'?' on':''); el('bP').className='hb'+(lst=='p'?' on':'');
 const B=base(), S=META.states||ALLST;
 el('stats').innerHTML=S.map(s=>{const x=B.filter(d=>st(d)==s), o=x.filter(d=>d.ws!='CLOSE').length;
  return '<div class="stat" style="border-color:'+CLR[s]+'"><b style="color:'+CLR[s]+'">'+x.length+'</b><span>'+s+'</span><small><span style="color:#ff6b6b">● '+o+' OPEN</span> &nbsp;<span style="color:#6ee68a">● '+(x.length-o)+' CLOSE</span></small></div>'}).join('');
 const tabsS=(S.length>1?['Semua']:[]).concat(S); if(S.length==1)cur=S[0];
 el('tabs').innerHTML=tabsS.map(s=>'<div class="tab'+(s==cur?' on':'')+'" data-s="'+s+'">'+s+' ('+B.filter(d=>s=='Semua'||st(d)==s).length+')</div>').join('');
 document.querySelectorAll('#tabs .tab').forEach(t=>t.onclick=()=>{cur=t.dataset.s;ANIM=true;render()});
 const W=B.filter(d=>cur=='Semua'||st(d)==cur);
 el('wtabs').innerHTML=[['Semua','Semua ('+W.length+')',''],['OPEN','🔴 OPEN ('+W.filter(d=>d.ws!='CLOSE').length+')','r'],['CLOSE','🟢 CLOSE ('+W.filter(d=>d.ws=='CLOSE').length+')','g']]
  .map(a=>'<div class="tab '+a[2]+(wf==a[0]?' on':'')+'" data-w="'+a[0]+'">'+a[1]+'</div>').join('');
 document.querySelectorAll('#wtabs .tab').forEach(t=>t.onclick=()=>{wf=t.dataset.w;ANIM=true;render()});
 const q=el('q').value.toLowerCase();
 const list=W.filter(d=>(wf=='Semua'||(wf=='CLOSE'?d.ws=='CLOSE':d.ws!='CLOSE'))&&(!q||JSON.stringify(d).toLowerCase().indexOf(q)>=0));
 el('list').innerHTML=list.length?list.map(d=>{
  const c=d.cols||{}, s=st(d), lu=d.ups.length?d.ups[d.ups.length-1]:null;
  return '<div class="card" style="border-left-color:'+(d.ws=='CLOSE'?'#2ecc55':'#ff3b3b')+'" onclick="showModal(\''+esc(d.id)+'\')">'+
   '<div class="row"><span><span class="id">#'+esc(d.id)+'</span>'+(d.o?'<span class="tg o">OVERDUE</span>':'')+(d.ups.length?'<span class="tg u">📝 '+d.ups.length+'</span>':'')+'</span>'+
   '<span>'+wsb(d.ws)+' <span class="chip" style="background:'+CLR[s]+'">'+(d.negeri?s:'Belum dikelaskan')+'</span></span></div>'+
   '<div class="cb"><div class="cl"><div class="sek">'+esc(col(c,'SUBJECT')||d.sekolah)+'</div>'+
   (d.isu?'<div class="isu">'+esc(d.isu)+'</div>':'')+
   '<div class="meta">'+(d.daerah?'📍 '+esc(d.daerah)+'<br>':'')+'👤 '+esc(col(c,'REQUESTER'))+'<br>⏰ Due: '+esc(col(c,'DUE'))+
   (lu?'<br>📝 '+esc(lu.d)+' • '+esc(lu.n):'')+'</div></div>'+lateBox(d)+'</div></div>'
 }).join(''):'<div class="empty">Tiada tiket</div>';
 if(ANIM){stagger(el('list'));countUp(el('stats'))}
}
function kv(k,v){return v?'<div class="kv"><div class="k">'+esc(k)+'</div><div class="v">'+esc(v)+'</div></div>':''}
function fmt(iso){const p=(iso||'').split('-');return p.length==3?p[2]+'/'+p[1]+'/'+p[0]:iso}
function showModal(id){
 const d=DATA.find(x=>x.id==id); if(!d) return; curId=id; pending=[]; newSt=d.ws=='CLOSE'?'CLOSE':'OPEN';
 const s=st(d), c=d.cols||{}, t=d.detail||{};
 const ln=lateDays(d);
 let h='<div class="btns" style="margin:0 0 12px"><div class="btn b1" onclick="closeModal()">← Kembali ke senarai</div></div>';
 h+='<div class="mtop"><span class="mid">#'+esc(d.id)+(d.o?' <span class="tg o">OVERDUE</span>':'')+'</span><span id="mws">'+wsb(d.ws)+'</span><span class="chip" style="background:'+CLR[s]+'">'+(d.negeri?s:'Belum dikelaskan')+'</span></div>';
 h+=(ln!=null&&d.ws!='CLOSE'?kv('Hari lewat',ln>0?ln+' hari lewat dari Due By':(ln==0?'Due hari ini':(-ln)+' hari lagi')):'');
 h+=kv('Sekolah / Pejabat',d.sekolah)+kv('Daerah',d.daerah)+kv('Isu',d.isu);
 for(const k in c){ if(k.toUpperCase()!='ID') h+=kv(k,c[k]); }
 h+=kv('Jabatan',t.department)+kv('Kategori',t.category)+kv('Penerangan',t.description);
 h+='<div class="btns"><div class="btn b1" onclick="closeModal()">← Kembali</div>'+(META.admin?'<div class="btn b2" onclick="Android.open(\''+esc(d.id)+'\')">Buka dalam ISD</div>':'')+'</div>';
 h+='<div class="up"><div class="uph"><span class="upt">📝 NOTES / UPDATE</span><span id="ucount" class="us"></span></div><div class="upb">'+
    '<div id="ulist"></div>'+
    '<div class="lbl">TAMBAH UPDATE</div>'+
    '<label class="dt">Tarikh: <input type="date" id="udate" value="'+META.today+'"></label>'+
    (META.admin?'<div class="stsel"><div class="sb OPEN" id="sO" onclick="setSt(\'OPEN\')">🔴 Ticket OPEN</div><div class="sb CLOSE" id="sC" onclick="setSt(\'CLOSE\')">🟢 Ticket CLOSE</div></div>'
      :'<div class="stro">Status kerja semasa: '+wsb(d.ws)+'<div class="us" style="margin-top:6px">🔒 Status OPEN / CLOSE hanya boleh ditukar oleh Root dan Admin-A. Update anda akan disimpan dengan status semasa.</div></div>')+
    '<textarea id="unote" placeholder="Tulis notes / update tugasan…"></textarea>'+
    '<div class="pk"><div class="pb" onclick="Android.pick(\'camera\')">📷 Ambil Gambar</div><div class="pb" onclick="Android.pick(\'scan\')">📄 Scan Dokumen</div></div>'+
    '<div class="gl" onclick="Android.pick(\'gallery\')">🖼️ Pilih dari galeri</div>'+
    '<div class="th" id="uthumbs"></div>'+
    '<div class="sv" id="svb" onclick="saveUp()">SIMPAN UPDATE</div></div></div>';
 el('mbox').innerHTML=h; el('modal').style.display='block'; el('modal').scrollTop=0;
 setSt(newSt); showUpdates(JSON.parse(Android.getUpdates(id)));
}
function setSt(s){if(!META.admin)return; newSt=s; el('sO').classList.toggle('on',s=='OPEN'); el('sC').classList.toggle('on',s=='CLOSE')}
function showUpdates(u){
 el('ucount').textContent=u.length?u.length+' update':'';
 const need=[];
 el('ulist').innerHTML=u.length?u.map(x=>{x.images.forEach(n=>need.push(n));
  return '<div class="ui '+x.status+'"><div class="row"><span class="ud">'+esc(fmt(x.date))+'</span>'+wsb(x.status)+'</div>'+
  '<div class="us">oleh '+esc(x.n)+' • disimpan '+esc(x.saved)+'</div>'+
  (x.note?'<div class="un">'+esc(x.note)+'</div>':'')+(x.images.length?'<div class="th">'+x.images.map(n=>'<div><img data-n="'+esc(n)+'" src="'+(THUMBS[n]||'')+'" onclick="Android.viewImage(\''+esc(n)+'\')"></div>').join('')+'</div>':'')+'</div>'}).join('')
  :'<div class="none">Belum ada update. Tambah nota &amp; gambar di bawah.</div>';
 const miss=need.filter(n=>!THUMBS[n]); if(miss.length) Android.loadThumbs(JSON.stringify(miss));
}
function setThumbs(m){Object.assign(THUMBS,m);document.querySelectorAll('img[data-n]').forEach(i=>{if(m[i.dataset.n])i.src=m[i.dataset.n]})}
function onPicked(o){ pending.push(o); drawPending(); }
function drawPending(){const e=el('uthumbs'); if(!e) return;
 e.innerHTML=pending.map((p,i)=>'<div><img src="'+p.thumb+'"><span onclick="rmPic('+i+')">×</span></div>').join('')}
function rmPic(i){ Android.discard(pending[i].name); pending.splice(i,1); drawPending(); }
let saving=false;
function saveUp(){
 if(saving) return;
 const note=gv('unote'), date=el('udate').value;
 if(!note && !pending.length){ Android.msg('Tulis nota atau tambah gambar dulu'); return; }
 saving=true; el('svb').classList.add('dis'); el('svb').textContent='MENYIMPAN…';
 Android.saveUpdate(curId,date,note,newSt,JSON.stringify(pending.map(p=>p.name)));
}
function onSaved(id,u,data){
 saving=false; DATA=data; pending=[]; drawPending();
 if(el('unote')){el('unote').value=''; el('svb').classList.remove('dis'); el('svb').textContent='SIMPAN UPDATE';}
 const d=DATA.find(x=>x.id==id); if(d&&el('mws')) el('mws').innerHTML=wsb(d.ws);
 if(curId==id) showUpdates(u); render(); Android.msg('Update disimpan');
}
function onSaveErr(m){saving=false; if(el('svb')){el('svb').classList.remove('dis'); el('svb').textContent='SIMPAN UPDATE';} Android.msg('Gagal simpan: '+m)}
function closeModal(){
 for(const id of ['npM','pinM']) if(el(id).style.display=='block'){closeM(id);return true}
 const m=el('modal'); if(m.style.display=='block'){ pending.forEach(p=>Android.discard(p.name)); pending=[]; m.style.display='none'; return true} return false}
el('q').oninput=()=>{ANIM=false;render()};

// ---------------- ANALISIS ----------------
function parseD(s){const m=(s||'').match(/(\d{1,2})\/(\d{1,2})\/(\d{4})/); return m?new Date(+m[3],+m[2]-1,+m[1]):null}
function pct(a,b){return b?Math.round(a*100/b)+'%':'-'}
let SPEC=null;
function analysis(){
 const L=DATA, now=new Date(), secs=[];
 // 1. negeri
 const r1=[]; let T={t:0,o:0,c:0,ov:0,nu:0};
 ALLST.forEach(s=>{const x=L.filter(d=>st(d)==s); if(!x.length&&s=='Lain-lain')return;
  const o=x.filter(d=>d.ws!='CLOSE').length, c=x.length-o, ov=x.filter(d=>d.o).length, nu=x.filter(d=>!d.ups.length).length;
  T.t+=x.length;T.o+=o;T.c+=c;T.ov+=ov;T.nu+=nu; r1.push([s,x.length,o,c,ov,nu,pct(c,x.length)])});
 r1.push(['JUMLAH',T.t,T.o,T.c,T.ov,T.nu,pct(T.c,T.t)]);
 secs.push({title:'1. Ringkasan Status Kerja mengikut Negeri',head:['Negeri','Jumlah','OPEN','CLOSE','Overdue','Tiada Update','% Selesai'],rows:r1});
 // 2. status ISD
 const m2={}; L.forEach(d=>{const k=col(d.cols,'STATUS')||'(tiada)'; m2[k]=m2[k]||{t:0,o:0,c:0}; m2[k].t++; if(d.ws=='CLOSE')m2[k].c++; else m2[k].o++});
 secs.push({title:'2. Status ISD vs Status Kerja',head:['Status ISD','Jumlah','OPEN','CLOSE'],rows:Object.keys(m2).sort((a,b)=>m2[b].t-m2[a].t).map(k=>[k,m2[k].t,m2[k].o,m2[k].c])});
 // 3. prestasi pengguna
 const P={}; L.forEach(d=>d.ups.forEach(u=>{const k=u.n||'-'; P[k]=P[k]||{u:0,t:new Set(),c:new Set(),last:0,neg:new Set()};
  const p=P[k]; p.u++; p.t.add(d.id); p.neg.add(st(d)); if(u.s=='CLOSE')p.c.add(d.id); if(u.t>p.last)p.last=u.t}));
 const r3=Object.keys(P).sort((a,b)=>P[b].c.size-P[a].c.size||P[b].u-P[a].u).map(k=>{const p=P[k];
  return [k,[...p.neg].join(', '),p.u,p.t.size,p.c.size,pct(p.c.size,p.t.size),p.last?new Date(p.last).toLocaleString('en-GB'):'-']});
 secs.push({title:'3. Prestasi Kerja mengikut Pengguna',head:['Pengguna','Negeri','Bil Update','Tiket Disentuh','Tiket CLOSE','Kadar CLOSE','Update Terakhir'],rows:r3.length?r3:[['Belum ada update','','','','','','']]});
 // 4. umur tiket OPEN (dari Due By)
 const B=[['≤ 30 hari',0,30],['31 - 90 hari',31,90],['91 - 180 hari',91,180],['> 180 hari',181,1e9]];
 const r4=ALLST.map(s=>{const x=L.filter(d=>st(d)==s&&d.ws!='CLOSE'); if(!x.length)return null;
  return [s].concat(B.map(b=>x.filter(d=>{const dd=parseD(col(d.cols,'DUE')); if(!dd)return b[1]==0; const n=Math.floor((now-dd)/864e5); return n>=b[1]&&n<=b[2]}).length)).concat([x.length])}).filter(Boolean);
 secs.push({title:'4. Umur Tiket OPEN (hari lewat dari Due By)',head:['Negeri'].concat(B.map(b=>b[0])).concat(['Jumlah OPEN']),rows:r4});
 // 5. daerah
 const D={}; L.forEach(d=>{const k=st(d)+' • '+(d.daerah||'(tiada)'); D[k]=D[k]||{t:0,o:0}; D[k].t++; if(d.ws!='CLOSE')D[k].o++});
 secs.push({title:'5. Tiket mengikut Daerah',head:['Negeri • Daerah','Jumlah','OPEN','CLOSE','% Selesai'],rows:Object.keys(D).sort((a,b)=>D[b].o-D[a].o).map(k=>[k,D[k].t,D[k].o,D[k].t-D[k].o,pct(D[k].t-D[k].o,D[k].t)])});
 // 6. senarai status kerja
 secs.push({title:'6. Senarai Status Kerja',head:['ID','Negeri','Daerah','Subjek','Status ISD','Due By','Overdue','Status Kerja','Bil Update','Update Terakhir','Oleh'],
  rows:L.slice().sort((a,b)=>(a.ws=='CLOSE')-(b.ws=='CLOSE')||st(a).localeCompare(st(b))).map(d=>{const lu=d.ups.length?d.ups[d.ups.length-1]:null;
   return [d.id,st(d),d.daerah||'',col(d.cols,'SUBJECT'),col(d.cols,'STATUS'),col(d.cols,'DUE'),d.o?'Ya':'',d.ws,d.ups.length,lu?fmt(lu.d):'',lu?lu.n:'']})});
 SPEC={title:'Analisis Status & Prestasi Kerja Tiket ISD',sub:'Dijana '+now.toLocaleString('en-GB')+' oleh '+META.name+' • Kemas kini ISD: '+META.last+' • Jumlah tiket: '+L.length,sections:secs};
 let h='<div class="bar"><span class="hb" onclick="Android.pdf(JSON.stringify(SPEC),\'save\')">⬇ Muat turun PDF</span><span class="hb rs" onclick="Android.pdf(JSON.stringify(SPEC),\'share\')">↗ Kongsi PDF</span><span class="hb" onclick="Android.exportCsv()">⬇ CSV</span></div>';
 h+='<div class="stats">'+[['Jumlah',T.t,'#5fb0ff'],['OPEN',T.o,'#ff6b6b'],['CLOSE',T.c,'#6ee68a'],['Overdue',T.ov,'#f5b324'],['% Selesai',pct(T.c,T.t),'#38e1ff']].map(a=>'<div class="stat"><b style="color:'+a[2]+'">'+a[1]+'</b><span>'+a[0]+'</span></div>').join('')+'</div>';
 h+=vizHtml(L,T);
 secs.forEach(s=>{h+='<div class="sec"><h3>'+esc(s.title)+'</h3><table><tr>'+s.head.map(x=>'<th>'+esc(x)+'</th>').join('')+'</tr>'+
  s.rows.map(r=>'<tr>'+r.map((v,i)=>{const pc=(s.head[i]||'').indexOf('%')>=0||(s.head[i]||'').indexOf('Kadar')>=0;
   return '<td class="'+(v=='OPEN'||v=='CLOSE'?v:'')+'">'+(pc&&String(v).indexOf('%')>0?'<div class="bar2"><i style="width:'+v+'"></i></div>':'')+esc(v)+'</td>'}).join('')+'</tr>').join('')+'</table></div>'});
 el('v_a').innerHTML=back()+h;
}

// ---------------- PENGGUNA ----------------
function users(){
 const R=META.roles, pend=USERS.filter(u=>!u.active), act=USERS.filter(u=>u.active);
 const dist={}; DATA.forEach(d=>{if(d.daerah){dist[st(d)]=dist[st(d)]||new Set();dist[st(d)].add(d.daerah)}});
 function card(u){
  const ph=esc(u.phone), isR=!!u.master, curRole=(u.role||(u.want!='ADMIN'?u.want:''));
  const roleSel='<select id="r_'+ph+'" onchange="zv(\''+ph+'\')" '+(META.root&&!isR?'':'disabled')+'>'+['','ROOT','ADMIN_A','ADMIN_B','PERAK','PUTRAJAYA','MELAKA','NSEMBILAN'].map(k=>'<option value="'+k+'"'+((u.role||(u.want!='ADMIN'?u.want:''))==k?' selected':'')+'>'+(k?R[k]:'— pilih peranan —')+'</option>').join('')+'</select>';
  const zoneSel='<select id="z_'+ph+'" style="'+(curRole=='ADMIN_B'?'':'display:none')+'" '+(META.root&&!isR?'':'disabled')+'><option value="">Zon (Admin-B)</option><option value="3"'+(u.zone=='3'?' selected':'')+'>Zon 3 — Perak, Putrajaya</option><option value="5"'+(u.zone=='5'?' selected':'')+'>Zon 5 — Melaka, N. Sembilan</option></select>';
  const ds=(u.districts||[]).join(', ');
  const stName={PERAK:'Perak',PUTRAJAYA:'Putrajaya',MELAKA:'Melaka',NSEMBILAN:'Negeri Sembilan'}[u.role];
  const sug=stName&&dist[stName]?'<div class="us" style="margin-top:6px">Daerah dalam data: '+[...dist[stName]].map(x=>'<span class="tg u" onclick="addD(\''+ph+'\',\''+esc(x).replace(/&#39;/g,'')+'\')">+ '+esc(x)+'</span>').join(' ')+'</div>':'';
  return '<div class="usr'+(u.active?'':' pend')+'"><div class="row"><span class="nm">'+esc(u.name)+'</span>'+(u.active?'<span class="ws CLOSE"><i></i>AKTIF</span>':'<span class="ws OPEN"><i></i>MENUNGGU</span>')+'</div>'+
   '<div class="sm">📱 '+ph+' • '+esc(u.agency||'')+(u.want?' • pilihan: '+esc(u.want=='ADMIN'?'Admin':(R[u.want]||u.want)):'')+(u.note?' • '+esc(u.note):'')+'</div>'+
   (isR?'<div class="sm">👑 Master Root (tidak boleh diubah)</div>':(u.role=='ROOT'?'<div class="sm">👑 Root</div>':'')+'<div class="grid2">'+roleSel+zoneSel+'</div>'+
   '<input class="in" id="d_'+ph+'" placeholder="Daerah yang dibenarkan (pisah dengan koma, kosong = semua)" value="'+esc(ds)+'">'+sug+
   '<div class="btns">'+(META.root?(u.active?'<div class="btn b3" onclick="ua(\''+ph+'\',false)">Nyahaktif</div>':'<div class="btn b4" onclick="ua(\''+ph+'\',true)">✔ Aktifkan</div>')+
     '<div class="btn b2" onclick="ua(\''+ph+'\','+(u.active?'true':'false')+')">Simpan</div>':'<div class="btn b2" onclick="ud(\''+ph+'\')">Simpan daerah</div>')+'</div>'+
   (META.root?'<div class="grid2"><input class="in" id="pp_'+ph+'" type="password" inputmode="numeric" placeholder="PIN baharu (reset)"><div class="btn b1" style="margin-top:12px" onclick="rp(\''+ph+'\')">Set PIN</div></div><div class="btns"><div class="btn b1" onclick="del(\''+ph+'\')">Padam pengguna</div></div>':''))+'</div>';
 }
 let h='<div class="sec"><h3>Kebenaran</h3><div class="us">Root (boleh lebih daripada seorang): semua fungsi • Admin-A: edit, analisis, notifikasi, tetapkan daerah • Admin-B: edit &amp; update zon sendiri • Pengguna negeri: lihat &amp; update negeri sendiri (daerah ditetapkan)</div>'+(META.root?'':'<div class="us" style="margin-top:6px">Hanya Root boleh aktifkan pengguna dan tukar peranan.</div>')+'</div>';
 h+='<div class="sec"><h3>Menunggu kelulusan ('+pend.length+')</h3>'+(pend.length?'':'<div class="us">Tiada permohonan baharu.</div>')+'</div>'+pend.map(card).join('');
 h+='<div class="sec"><h3>Pengguna aktif ('+act.length+')</h3></div>'+act.map(card).join('');
 el('v_u').innerHTML=back()+h;
}
function zv(ph){const r=el('r_'+ph).value, z=el('z_'+ph); z.style.display=r=='ADMIN_B'?'':'none'; if(r!='ADMIN_B') z.value=''}
function dlist(ph){return gv('d_'+ph).split(',').map(x=>x.trim()).filter(Boolean)}
function addD(ph,x){const e=el('d_'+ph); const a=dlist(ph); if(a.indexOf(x)<0)a.push(x); e.value=a.join(', ')}
function ua(ph,active){const role=el('r_'+ph).value; if(active&&!role){Android.msg('Pilih peranan dulu');return}
 if(role=='ADMIN_B'&&!el('z_'+ph).value){Android.msg('Pilih zon untuk Admin-B');return}
 Android.userAction(JSON.stringify({op:'save',phone:ph,role:role,zone:el('z_'+ph).value,active:active,districts:dlist(ph)}))}
function ud(ph){Android.userAction(JSON.stringify({op:'districts',phone:ph,districts:dlist(ph)}))}
let delPh=null;
function rp(ph){const p=gv('pp_'+ph); if(!/^[0-9]{4,6}/.test(p)||p.length>6){Android.msg('PIN mesti 4-6 digit');return} Android.userAction(JSON.stringify({op:'resetpin',phone:ph,pin:p}))}
function del(ph){if(delPh==ph){Android.userAction(JSON.stringify({op:'delete',phone:ph}));delPh=null}else{delPh=ph;Android.msg('Tekan Padam sekali lagi untuk sahkan')}}
function onUsers(u,m){USERS=u;Android.msg(m);users()}

// ---------------- NOTIFIKASI ----------------
function unread(){return NOTICES.filter(n=>!n.mine&&!n.meRead)}
function badgeN(){const b=document.querySelector('.nv[data-v="n"]'); if(!b)return; const c=unread().length;
 b.innerHTML='🔔 Notifikasi'+(c?'<span class="badge">'+c+'</span>':'')}
function names(a){return a&&a.length?esc(a.join(', ')):'-'}
function notices(){
 let h='';
 if(META.admin) h+='<div class="sec"><h3>Hantar notifikasi</h3><select id="nt">'+Object.keys(META.targets).map(k=>'<option value="'+k+'">'+esc(META.targets[k])+'</option>').join('')+'</select>'+
  '<input class="in" id="nh" placeholder="Tajuk"><textarea id="nm" placeholder="Mesej…"></textarea>'+
  '<div class="sv" onclick="Android.sendNotice(gv(\'nh\'),gv(\'nm\'),el(\'nt\').value)">HANTAR</div></div>';
 h+=NOTICES.length?NOTICES.map(n=>{
  let st='';
  if(n.tot!=null){ const r=(n.readBy||[]).length, v=(n.recvBy||[]).length, p=(n.pendBy||[]).length;
   st='<div class="dlv"><span class="dl r">✅ Dibaca '+r+'</span><span class="dl v">📥 Diterima '+v+'</span><span class="dl p">⏳ Belum '+p+'</span><span class="dl t">📨 Penerima '+n.tot+'</span></div>'+
     '<details class="dd"><summary>Lihat penerima</summary><div class="sm">✅ Dibaca: '+names(n.readBy)+'</div><div class="sm">📥 Diterima (belum dibaca): '+names(n.recvBy)+'</div><div class="sm">⏳ Belum diterima: '+names(n.pendBy)+'</div></details>'; }
  return '<div class="ntc'+(!n.mine&&!n.meRead?' new':'')+'"><div class="row"><b>'+esc(n.title)+(!n.mine&&!n.meRead?' <span class="tg o">BAHARU</span>':'')+'</b>'+
   (n.canDel?'<span class="hb dlb" onclick="delN(\''+esc(n.id)+'\')">🗑 Padam</span>':'')+'</div>'+
   '<div class="un">'+esc(n.msg)+'</div><div class="sm">'+esc(n.fromName)+' • '+new Date(n.time).toLocaleString('en-GB')+' • kepada: '+esc(META.targets[n.target]||n.target)+'</div>'+st+'</div>'}).join('')
  :'<div class="empty">Tiada notifikasi.</div>';
 el('v_n').innerHTML=back()+h;
 const u=unread(); if(u.length){ Android.ackNotices(JSON.stringify(u.map(n=>n.id))); u.forEach(n=>n.meRead=true); setTimeout(badgeN,50) }
}
let delId=null;
function delN(id){ if(delId==id){Android.delNotice(id);delId=null} else {delId=id;Android.msg('Tekan Padam sekali lagi untuk sahkan')} }
function onNotices(n,m){NOTICES=n;Android.msg(m);notices();badgeN()}
let popped={};
function noticePopup(){
 const u=unread().filter(n=>!popped[n.id]); if(!u.length||view=='n') return;
 u.forEach(n=>popped[n.id]=1);
 el('npBody').innerHTML=u.map(n=>'<div class="ntc new"><b>'+esc(n.title)+'</b><div class="un">'+esc(n.msg)+'</div><div class="sm">'+esc(n.fromName)+' • '+new Date(n.time).toLocaleString('en-GB')+'</div></div>').join('');
 el('npM').dataset.ids=JSON.stringify(u.map(n=>n.id)); openM('npM');
}
function npOk(){ const ids=JSON.parse(el('npM').dataset.ids||'[]'); Android.ackNotices(JSON.stringify(ids));
 NOTICES.forEach(n=>{if(ids.indexOf(n.id)>=0)n.meRead=true}); closeM('npM'); badgeN(); if(view=='n')notices() }
function onNoticePoll(n){ NOTICES=n; badgeN(); if(view=='n'){notices()} else noticePopup() }

// ---------------- PETA (Root sahaja) ----------------
let MAP=null, MLAYER=null, MTILE=null, GEO={}, mapNeg='Semua', mapDae='Semua', geoBusy=false, partT=null;
const SBOX={'Semua':[[1.2,99.6],[6.8,104.6]],'Perak':[[3.65,100.3],[5.95,101.75]],'Putrajaya':[[2.87,101.64],[3.0,101.74]],
 'Melaka':[[2.05,101.95],[2.55,102.65]],'Negeri Sembilan':[[2.4,101.7],[3.25,102.6]],'Lain-lain':[[1.2,99.6],[6.8,104.6]]};
function fitState(){ if(MAP&&mapDae=='Semua'&&SBOX[mapNeg]) MAP.fitBounds(SBOX[mapNeg],{padding:[10,10]}) }
function geoPart(id,g){ GEO[id]=g; clearTimeout(partT); partT=setTimeout(()=>{ if(MAP){drawMap(true);mapTable()} },400) }
function loadLeaflet(cb){ if(window.L){cb();return}
 const c=document.createElement('link'); c.rel='stylesheet'; c.href='https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.css'; document.head.appendChild(c);
 const s=document.createElement('script'); s.src='https://cdnjs.cloudflare.com/ajax/libs/leaflet/1.9.4/leaflet.min.js'; s.onload=cb;
 s.onerror=()=>{el('mstat').textContent='Peta tidak dapat dimuat (tiada internet).'}; document.head.appendChild(s);}
function mapData(){return DATA.filter(d=>(mapNeg=='Semua'||st(d)==mapNeg)&&(mapDae=='Semua'||(d.daerah||'(tiada)')==mapDae))}
function mapView(){
 const S=ALLST.filter(s=>DATA.some(d=>st(d)==s));
 const daes=[...new Set(DATA.filter(d=>mapNeg=='Semua'||st(d)==mapNeg).map(d=>d.daerah||'(tiada)'))].sort();
 let h=back()+'<div class="tabs" style="position:static">'+['Semua'].concat(S).map(s=>'<div class="tab'+(s==mapNeg?' on':'')+'" onclick="mapNeg=\''+s+'\';mapDae=\'Semua\';mapView()">'+s+' ('+DATA.filter(d=>s=='Semua'||st(d)==s).length+')</div>').join('')+'</div>'+
  '<div style="padding:0 12px"><select id="mdae" onchange="mapDae=this.value;drawMap();mapTable()"><option value="Semua">Semua daerah</option>'+daes.map(x=>'<option'+(x==mapDae?' selected':'')+'>'+esc(x)+'</option>').join('')+'</select></div>'+
  '<div class="us" id="mstat" style="padding:8px 12px 0"></div><div id="map"></div>'+
  '<div class="us" style="padding:0 12px"><span class="mdot" style="background:#ff3b3b"></span>OPEN &nbsp; <span class="mdot" style="background:#2ecc55"></span>CLOSE &nbsp; Bulatan putus-putus = lokasi anggaran (pusat daerah/negeri)</div>'+
  '<div id="mtable"></div>';
 el('v_m').innerHTML=h; MAP=null;
 loadLeaflet(()=>{ initMap(); requestGeo(); });
}
function initMap(){
 MAP=L.map('map',{zoomControl:true}).setView([3.6,101.6],7);
 const light=document.body.classList.contains('light');
 // Peta tanpa API key: Esri (utama), OpenStreetMap (sandaran jika Esri gagal)
 const esri=light?'https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}'
                 :'https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/{z}/{y}/{x}';
 let errs=0, switched=false;
 MTILE=L.tileLayer(esri,{maxZoom:light?19:16,attribution:'Tiles &copy; Esri'}).addTo(MAP);
 MTILE.on('tileerror',()=>{ if(switched||++errs<4) return; switched=true; MAP.removeLayer(MTILE);
  MTILE=L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'&copy; OpenStreetMap'}).addTo(MAP); });
 MLAYER=L.layerGroup().addTo(MAP); setTimeout(()=>{MAP.invalidateSize();fitState();drawMap();},200); mapTable();
}
function requestGeo(){
 const need=DATA.filter(d=>!GEO[d.id]).map(d=>{const sub=col(d.cols,'SUBJECT'), n=st(d)=='Lain-lain'?'':st(d);
  const q=[],lv=[]; if(d.sekolah){q.push([d.sekolah,d.daerah,n].filter(Boolean).join(', '));lv.push(0)}
  if(d.daerah){q.push([d.daerah,n].filter(Boolean).join(', '));lv.push(1)} if(n){q.push(n);lv.push(2)} return {id:d.id,q:q,lv:lv}}).filter(x=>x.q.length);
 if(!need.length){el('mstat').textContent=mapData().length+' tiket dipaparkan';return}
 if(geoBusy) return; geoBusy=true; el('mstat').textContent='Mencari lokasi '+need.length+' tiket…';
 Android.geo(JSON.stringify(need));
}
function geoProgress(a,b){const e=el('mstat'); if(e) e.textContent='Mencari lokasi sekolah… '+a+' / '+b+' (kali pertama sahaja, disimpan dalam Box)'}
function geoDone(m){geoBusy=false; Object.assign(GEO,m); if(MAP){drawMap(true);mapTable()}}
function jit(id,k){let h=0;for(const c of id)h=(h*31+c.charCodeAt(0))%997;return ((h%100)/100-0.5)*k}
function drawMap(keep){ if(!MAP) return; MLAYER.clearLayers(); const pts=[];
 const L1=mapData(); let shown=0;
 L1.forEach(d=>{const g=GEO[d.id]; if(!g) return; shown++;
  const k=g.lvl==0?0:(g.lvl==1?0.04:0.25), lat=g.lat+jit(d.id,k), lng=g.lng+jit(d.id+'x',k), c=d.ws=='CLOSE'?'#2ecc55':'#ff3b3b';
  const m=L.circleMarker([lat,lng],{radius:g.lvl==0?9:8,color:'#fff',weight:g.lvl==0?2:1.5,dashArray:g.lvl==0?null:'3',fillColor:c,fillOpacity:.9});
  const n=lateDays(d);
  m.bindPopup('<b>#'+esc(d.id)+'</b> '+(d.ws=='CLOSE'?'🟢 CLOSE':'🔴 OPEN')+'<br>'+esc(d.sekolah||col(d.cols,'SUBJECT'))+'<br>📍 '+esc((d.daerah||'-')+', '+st(d))+
   (d.ws!='CLOSE'&&n!=null&&n>0?'<br>⏱ '+n+' hari lewat':'')+(g.lvl>0?'<br><i>Lokasi anggaran ('+(g.lvl==1?'pusat daerah':'pusat negeri')+')</i>':'')+
   '<br><span class="pb2" onclick="showModal(\''+esc(d.id)+'\')">Butiran tiket</span>');
  m.addTo(MLAYER); pts.push([lat,lng]); });
 if(!keep){ if(mapDae!='Semua'&&pts.length) MAP.fitBounds(pts,{padding:[30,30],maxZoom:13}); else fitState(); }
 const e=el('mstat'); if(e&&!geoBusy) e.textContent=shown+' / '+L1.length+' tiket dipaparkan pada peta';
}
function mapTable(){
 const G={}; mapData().forEach(d=>{const k=st(d)+'|'+(d.daerah||'(tiada)'); G[k]=G[k]||{t:0,o:0,c:0,l:0}; G[k].t++; if(d.ws=='CLOSE')G[k].c++; else G[k].o++; if(GEO[d.id]&&GEO[d.id].lvl==0)G[k].l++});
 const rows=Object.keys(G).sort((a,b)=>G[b].o-G[a].o);
 el('mtable').innerHTML='<div class="sec"><h3>Ringkasan Negeri / Daerah</h3><table><tr><th>Negeri</th><th>Daerah</th><th>Jumlah</th><th>OPEN</th><th>CLOSE</th><th>Lokasi tepat</th></tr>'+
  rows.map(k=>{const [n,dd]=k.split('|'),g=G[k];return '<tr class="mrow" onclick="mapNeg=\''+n+'\';mapDae=\''+esc(dd).replace(/&#39;/g,'')+'\';mapView()"><td>'+esc(n)+'</td><td>'+esc(dd)+'</td><td>'+g.t+'</td><td class="OPEN">'+g.o+'</td><td class="CLOSE">'+g.c+'</td><td>'+g.l+'</td></tr>'}).join('')+'</table><div class="us" style="margin-top:6px">Tekan baris untuk zum ke daerah.</div></div>';
}

// ================= KROM KACA MERAH: sidebar, bar atas, animasi =================
const ICO={t:'<path d="M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z"/>',a:'<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>',
 m:'<path d="M9 4 3 6v14l6-2 6 2 6-2V4l-6 2-6-2zM9 4v14M15 6v14"/>',u:'<circle cx="9" cy="8" r="3.2"/><path d="M3 20c0-3.3 2.7-5.5 6-5.5s6 2.2 6 5.5M16 4.5a3 3 0 0 1 0 6M21 20c0-2.6-1.6-4.6-4-5.2"/>',
 n:'<path d="M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 20a2 2 0 0 0 4 0"/>',isd:'<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c3 3.5 3 14.5 0 18M12 3c-3 3.5-3 14.5 0 18"/>',
 rs:'<path d="M20 12a8 8 0 1 1-2.4-5.7M20 4v5h-5"/>',out:'<path d="M15 4h4v16h-4M10 8l-4 4 4 4M6 12h10"/>',s:'<circle cx="11" cy="11" r="6"/><path d="M20 20l-4.5-4.5"/>',
 home:'<path d="M3 11 12 4l9 7v9h-6v-6H9v6H3z"/>',menu:'<path d="M4 7h16M4 12h16M4 17h16"/>'};
function svg(k){return '<svg viewBox="0 0 24 24">'+ICO[k]+'</svg>'}
const VT={t:['Tiket','Semua aduan ISD dalam skop anda, ikut negeri dan status kerja'],a:['Analisis','Status kerja, prestasi pengguna dan tiket lewat'],
 u:['Pengguna','Lulus, aktifkan dan tetapkan peranan pengguna'],m:['Peta','Lokasi sekolah mengikut negeri dan daerah'],n:['Notifikasi','Makluman kepada pasukan dan status penghantaran']};
function greet(){const h=new Date().getHours();return h<12?'Selamat pagi':h<14?'Selamat tengah hari':h<19?'Selamat petang':'Selamat malam'}
function inits(n){return (n||'?').split(/\s+/).filter(Boolean).slice(0,2).map(x=>x[0]).join('').toUpperCase()}
function buildChrome(){
 const open=DATA.filter(d=>d.ws!='CLOSE').length, pend=USERS.filter(x=>!x.active).length, un=unread().length;
 const it=(v,label,bd,red)=>'<div class="sb-it" data-v="'+v+'" onclick="show(\''+v+'\');document.body.classList.remove(\'drawer\')">'+svg(v)+label+(bd?'<span class="bd'+(red?' r':'')+'">'+bd+'</span>':'')+'</div>';
 let h='<div class="sb-logo"><div class="lg">'+svg('home')+'</div><div><b>ANUAR ISD</b><span>Pemantauan tiket ISD</span></div></div>';
 h+='<div class="sb-nav" id="sbnav"><div class="sind" id="sind"></div><div class="sb-sec">PANTAU</div>'+it('t','Tiket',open,true);
 if(META.admin) h+=it('a','Analisis');
 if(META.root) h+=it('m','Peta');
 h+='<div class="sb-sec">URUS</div>';
 if(META.admin) h+=it('u','Pengguna',pend,true);
 h+=it('n','Notifikasi',un,true)+'</div>';
 if(META.admin) h+='<div class="sb-sec">ISD</div><div class="sb-it" onclick="Android.isd()">'+svg('isd')+'Skrin ISD</div><div class="sb-it" onclick="Android.resync()">'+svg('rs')+'Salin Semula</div>';
 h+='<div class="sb-card"><small>Tiket OPEN dalam skop</small><b class="cu">'+open+'</b><i>'+(DATA.length-open)+' daripada '+DATA.length+' telah CLOSE</i></div>';
 h+='<div class="sb-sw"><span>Kaca gelap</span><span class="sw'+(THEME=='glass'?' on':'')+'" onclick="setGlass(THEME!=\'glass\')"></span></div>';
 h+='<div class="sb-user" onclick="openM(\'pinM\')"><div class="av">'+esc(inits(META.name))+'</div><div><b>'+esc(META.name)+'</b><span>'+esc(META.roleName)+'</span></div></div>';
 el('side').innerHTML=h;
 el('gtop').innerHTML='<div class="gi burger" onclick="document.body.classList.toggle(\'drawer\')">'+svg('menu')+'</div>'+
  '<div class="crumb" id="crumb"></div>'+
  '<div class="gs">'+svg('s').replace('<svg','<svg style="width:16px;height:16px;stroke:#999;fill:none;stroke-width:2"')+'<input id="gq" placeholder="Cari tiket, sekolah, pemohon…"></div>'+
  '<div class="gi" onclick="show(\'n\')">'+svg('n')+(un?'<span class="dot">'+un+'</span>':'')+'</div>'+
  (META.admin?'<div class="gnew" onclick="Android.resync()">＋ Salin</div>':'')+
  '<div class="av" onclick="openM(\'pinM\')">'+esc(inits(META.name))+'</div>';
 el('gq').oninput=function(){ if(view!='t') show('t'); el('q').value=this.value; ANIM=false; render(); };
}
function moveInd(){const nav=el('sbnav'), ind=el('sind'); if(!nav||!ind) return;
 const a=nav.querySelector('.sb-it[data-v="'+view+'"]'); document.querySelectorAll('.sb-it[data-v]').forEach(x=>x.classList.toggle('on',x.dataset.v==view));
 if(!a){ind.style.opacity=0;return} ind.style.opacity=1; ind.style.transform='translateY('+a.offsetTop+'px)'; ind.style.height=a.offsetHeight+'px'}
function setTitle(v){const t=VT[v]||['',''], p=el('ptitle'); p.querySelector('h2').textContent=t[0]; p.querySelector('p').textContent=t[1];
 p.classList.remove('anim'); void p.offsetWidth; p.classList.add('anim');
 const c=el('crumb'); if(c) c.innerHTML=esc(greet()+', '+(META.name||'').split(' ')[0])+'<i>/</i>ANUAR ISD<i>/</i>'+esc(t[0])}
let ANIM=true;
function stagger(root){ if(!ANIM) return; let i=0; root.querySelectorAll('.card,.stat,.sec,.usr,.ntc,.vbox').forEach(e=>{ if(i<24){e.classList.remove('ai'); void e.offsetWidth; e.style.setProperty('--i',i++); e.classList.add('ai')} }) }
function countUp(root){ root.querySelectorAll('.stat b,.cu,.late b,.gleg b').forEach(e=>{const m=e.textContent.trim().match(/^(\d[\d,]*)(\D*)$/); if(!m) return;
 const to=+m[1].replace(/,/g,''), suf=m[2]; if(to<2) return; const t0=performance.now();
 (function f(t){const p=Math.min(1,(t-t0)/900), k=1-Math.pow(1-p,3); e.textContent=Math.round(to*k).toLocaleString('en')+suf; if(p<1) requestAnimationFrame(f)})(t0)}) }
function animateView(v){const e=el('v_'+v); e.classList.remove('anim'); void e.offsetWidth; e.classList.add('anim'); ANIM=true; setTimeout(()=>{stagger(e);countUp(e);animViz(e)},10)}
function animViz(root){ root.querySelectorAll('.ring').forEach(r=>{const v=+r.dataset.v; requestAnimationFrame(()=>requestAnimationFrame(()=>{r.style.strokeDashoffset=v}))});
 root.querySelectorAll('.chart path.ln').forEach(p=>{const L=p.getTotalLength(); p.style.strokeDasharray=L; p.style.strokeDashoffset=L; requestAnimationFrame(()=>requestAnimationFrame(()=>{p.style.strokeDashoffset=0}))});
 root.querySelectorAll('.chart path.ar').forEach(p=>{p.style.opacity=0; requestAnimationFrame(()=>requestAnimationFrame(()=>{p.style.opacity=1}))}) }
function vizHtml(L,T){
 const p=T.t?T.c/T.t:0, C=2*Math.PI*54;
 let h='<div class="viz"><div class="vbox gauge"><svg viewBox="0 0 132 132"><circle cx="66" cy="66" r="54" stroke="rgba(128,128,128,.22)" stroke-width="12" fill="none"/>'+
  '<circle class="ring" cx="66" cy="66" r="54" stroke="#f0a830" stroke-width="12" fill="none" stroke-linecap="round" stroke-dasharray="'+C.toFixed(1)+'" stroke-dashoffset="'+C.toFixed(1)+'" data-v="'+(C*(1-p)).toFixed(1)+'"/></svg>'+
  '<div class="gt"><span>Selesai</span><b>'+Math.round(p*100)+'%</b><span>'+T.c+' / '+T.t+' tiket</span></div>'+
  '<div class="gleg"><div><span class="us">OPEN</span><b style="color:#ff6b6b">'+T.o+'</b></div><div><span class="us">CLOSE</span><b style="color:#5fd38a">'+T.c+'</b></div><div><span class="us">Overdue</span><b style="color:#f0a830">'+T.ov+'</b></div></div></div>';
 // graf: tiket OPEN ikut bulan Due By (12 bulan terakhir)
 const now=new Date(), M=[]; for(let i=11;i>=0;i--){const d=new Date(now.getFullYear(),now.getMonth()-i,1); M.push({k:d.getFullYear()*12+d.getMonth(),l:d.toLocaleString('en-GB',{month:'short'}),n:0})}
 L.forEach(d=>{ if(d.ws=='CLOSE') return; const dd=parseD(col(d.cols,'DUE')); if(!dd) return; const k=dd.getFullYear()*12+dd.getMonth(); const m=M.find(x=>x.k==k); if(m) m.n++; else if(k<M[0].k) M[0].n++ });
 const W=600,H=170,mx=Math.max(1,...M.map(x=>x.n)), pts=M.map((x,i)=>[20+i*(W-40)/11, H-24-(x.n/mx)*(H-50)]);
 let d='M'+pts[0][0]+' '+pts[0][1]; for(let i=1;i<pts.length;i++){const a=pts[i-1],b=pts[i],cx=(a[0]+b[0])/2; d+=' C'+cx+' '+a[1]+' '+cx+' '+b[1]+' '+b[0]+' '+b[1]}
 h+='<div class="vbox" style="flex:2 1 300px"><h4>Tiket OPEN mengikut bulan Due By (12 bulan)</h4><svg class="chart" viewBox="0 0 '+W+' '+H+'" style="width:100%;height:auto">'+
  '<defs><linearGradient id="gA" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#e0352b" stop-opacity=".45"/><stop offset="1" stop-color="#e0352b" stop-opacity="0"/></linearGradient></defs>'+
  '<path class="ar" d="'+d+' L'+pts[11][0]+' '+(H-24)+' L'+pts[0][0]+' '+(H-24)+' Z" fill="url(#gA)"/>'+
  '<path class="ln" d="'+d+'" stroke="#ff4d3d" stroke-width="3" fill="none" stroke-linecap="round"/>'+
  pts.map((q,i)=>'<circle cx="'+q[0]+'" cy="'+q[1]+'" r="3.5" fill="#ff4d3d"/><text x="'+q[0]+'" y="'+(H-6)+'" font-size="11" fill="#999" text-anchor="middle">'+M[i].l+'</text>'+(M[i].n?'<text x="'+q[0]+'" y="'+(q[1]-9)+'" font-size="11" fill="#ccc" text-anchor="middle">'+M[i].n+'</text>':'')).join('')+
  '</svg></div></div>';
 return h;
}
</script></body></html>"""
}
