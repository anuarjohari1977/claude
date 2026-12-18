package com.anuar.isdsync

import org.json.JSONArray
import org.json.JSONObject

/** Skrip JavaScript ISD yang dikongsi antara skrin ISD (MainActivity) dan salinan latar belakang (BgSync). */
object IsdJs {
    private fun q(s: String) = JSONObject.quote(s)

    const val HOME_VIEW = "https://isd.moe.gov.my/ui/home?view_type=my_view"

    fun cands(name: String) = if (name == "overdue")
        listOf("My_Overdue_Requests", "Overdue_User", "My_Overdue_System", "Overdue_System", "Overdue_Requests", "All_Overdue_Requests", "My_Overdue")
    else listOf("My_Pending_Requests", "Pending_User", "My_Pending_System", "Pending_System", "Pending_Requests", "All_Pending_Requests", "My_Pending",
        "My_Open_Requests", "Open_User", "Open_System", "My_Open_System", "All_Pending_User", "All_Requests_Pending")

    fun login(u: String, p: String, d: String) = """
(function(){
 var pw=document.querySelector('input[type=password]'); if(!pw) return 'NOFORM';
 var root=pw.form||document;
 var us=root.querySelector('input[name=username],#username,input[name=j_username]')||root.querySelector('input[type=text],input[type=email]');
 if(!us) return 'NOUSER';
 function setv(el,v){var s=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;s.call(el,v);
  el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));}
 setv(us,${q(u)}); setv(pw,${q(p)});
 var want=${q(d)}.toUpperCase();
 document.querySelectorAll('select').forEach(function(s){for(var j=0;j<s.options.length;j++){
  if(s.options[j].text.trim().toUpperCase()==want){s.selectedIndex=j;s.dispatchEvent(new Event('change',{bubbles:true}));}}});
 var btn=null, bs=document.querySelectorAll('button,input[type=submit],input[type=button]');
 for(var k=0;k<bs.length;k++){var t=(bs[k].innerText||bs[k].value||'').trim().toLowerCase();if(t=='log in'||t=='login'||t=='sign in'){btn=bs[k];break;}}
 if(!btn) btn=root.querySelector('button[type=submit],input[type=submit]');
 setTimeout(function(){ if(btn) btn.click(); else if(pw.form) pw.form.submit(); },500);
 return 'OK';
})();"""

    fun details(ids: List<String>) = """
(async function(ids){
 var ck=(document.cookie.match(/sdpcsrfcookie=([^;]+)/)||[])[1]||'';
 var HS=[{'Accept':'application/vnd.manageengine.sdp.v3+json','X-ZCSRF-TOKEN':'sdpcsrfparam='+ck,'X-Requested-With':'XMLHttpRequest'},
         {'Accept':'application/vnd.manageengine.sdp.v3+json','X-ZCSRF-TOKEN':ck,'X-Requested-With':'XMLHttpRequest'}];
 var hk=0, out={}, done=0;
 async function api(p){ for(var t=0;t<HS.length;t++){ var k=(hk+t)%HS.length; try{
   var r=await fetch(p,{credentials:'include',headers:HS[k]}); if(r.ok){ hk=k; return await r.json(); } if(r.status==404) return null;
  }catch(e){} } return null; }
 function nm(o){ if(o==null) return ''; if(typeof o!='object') return String(o);
  if(Array.isArray(o)) return o.map(nm).filter(Boolean).join(', ');
  return String(o.display_value||o.name||o.value||o.email_id||''); }
 function plain(h){ return String(h||'').replace(/<(br|\/p|\/div|\/li|\/tr)[^>]*>/gi,'\n').replace(/<[^>]+>/g,' ')
  .replace(/&nbsp;/g,' ').replace(/&amp;/g,'&').replace(/&lt;/g,'<').replace(/&gt;/g,'>').replace(/&quot;/g,'"').replace(/&#39;/g,"'")
  .replace(/[ \t]+/g,' ').replace(/\n\s*\n+/g,'\n').trim(); }
 // label udf_* daripada _metainfo
 function labels(meta){ var m={}; (function walk(o,d){ if(!o||typeof o!='object'||d>8) return;
   for(var k in o){ var v=o[k]; if(/^udf_/.test(k)&&v&&typeof v=='object'&&(v.display_name||v.name)) m[k]=v.display_name||v.name; walk(v,d+1); } })(meta,0); return m; }
 var LQ=labels(await api('/api/v3/requests/_metainfo'));
 var LU=labels(await api('/api/v3/users/_metainfo')); var LR=labels(await api('/api/v3/requesters/_metainfo'));
 for(var k in LR) if(!LU[k]) LU[k]=LR[k];
 function udf(o,L){ var a=[]; if(!o) return a; for(var k in o){ var v=nm(o[k]); a.push([L[k]||k.replace(/^udf_[a-z]+_/,'Medan '),v||'-']); } return a; }
 function att(list){ return (list||[]).map(function(x){return {n:x.name||x.file_name||'',s:nm(x.size),u:x.content_url||x.download_url||'',i:String(x.id||'')}}); }
 var ucache={};
 async function user(q){ var rq=q.requester||{}, id=rq.id; var u={}, got=0;
  if(id){ if(ucache[id]) return ucache[id];
   var eps=['/api/v3/users/'+id,'/api/v3/requesters/'+id,'/api/v3/technicians/'+id];
   for(var e=0;e<eps.length;e++){ var j=await api(eps[e]); var x=j&&(j.user||j.requester||j.technician);
    if(x){ got++; for(var k in x){ if(k=='udf_fields'){ u.udf_fields=u.udf_fields||{}; for(var f in x.udf_fields) if(x.udf_fields[f]!=null&&x.udf_fields[f]!=='') u.udf_fields[f]=x.udf_fields[f]; }
      else if(x[k]!=null&&x[k]!==''&&(u[k]==null||u[k]==='')) u[k]=x[k]; } } } }
  for(var k2 in rq) if(u[k2]==null||u[k2]==='') u[k2]=rq[k2];
  var dep=nm(u.department), site=nm(u.site);
  var U=udf(u.udf_fields,LU), uv=function(l){for(var i=0;i<U.length;i++) if(U[i][0].toLowerCase()==l.toLowerCase()) return U[i][1]; return ''};
  // susunan sama seperti panel pemohon ISD
  var a=[['Nama',nm(u.name)],['E-mel',u.email_id||''],['Employee ID',nm(u.employee_id)||'-'],
   ['Department Name',(dep&&site&&dep.indexOf(site)<0?dep+', '+site:dep)||'-'],['Phone',nm(u.phone)||'-'],
   ['Additional Description',plain(u.description)||'-'],['State',uv('State')||'-'],['School Name',uv('School Name')||'-'],
   ['Section / Unit',uv('Section / Unit')||uv('Section/Unit')||'-'],['Job title',nm(u.job_title)||'-'],['Reporting To',nm(u.reporting_to)||'-'],
   ['Mobile',nm(u.mobile)||'-'],['School Code',uv('School Code')||'-'],['Level',uv('Level')||'-'],['Department',uv('Department')||'-'],
   ['Grade',uv('Grade')||'-'],['Associated User Groups',nm(u.user_groups)||nm(u.associated_user_groups)||'-']];
  var have={}; a.forEach(function(x){have[x[0].toLowerCase()]=1});
  U.forEach(function(x){ if(!have[x[0].toLowerCase()]) a.push(x); });
  if(id) ucache[id]=a; return a; }
 async function notes(id){ var j=await api('/api/v3/requests/'+id+'/notes?input_data='+encodeURIComponent(JSON.stringify({list_info:{row_count:50}})));
  var L=(j&&j.notes)||[], o=[];
  for(var i=0;i<L.length&&i<30;i++){ var n=L[i], d=n.description;
   if(d==null&&n.id){ var x=await api('/api/v3/requests/'+id+'/notes/'+n.id); if(x&&x.note){ n=x.note; d=n.description; } }
   o.push({k:'note',by:nm(n.created_by),t:nm(n.created_time),tm:+((n.created_time||{}).value||0),x:plain(d).slice(0,2500),a:att(n.attachments)}); }
  return o; }
 async function convs(id){ var j=await api('/api/v3/requests/'+id+'/conversations'); var L=(j&&j.conversations)||[], o=[];
  for(var i=0;i<L.length&&i<15;i++){ var c=L[i]; var t=c.description||c.content||'';
   if(!t&&c.content_url){ var x=await api(c.content_url.replace(/^https?:\/\/[^\/]+/,'')); var cc=x&&(x.notification||x.conversation||x.content||x); t=cc&&(cc.description||cc.content)||''; }
   o.push({k:'mail',by:nm(c.from)||nm(c.created_by)||nm(c.sender),to:nm(c.to),sub:c.subject||c.title||'',t:nm(c.created_time)||nm(c.sent_time),
    tm:+(((c.created_time||c.sent_time)||{}).value||0),x:plain(t).slice(0,2500),a:att(c.attachments)}); }
  return o; }
 async function one(id){ try{
  var j=await api('/api/v3/requests/'+id); var q=j&&j.request; if(!q) return;
  var P=[['Site',nm(q.site)],['Status',nm(q.status)],['Mode',nm(q.mode)],['Priority',nm(q.priority)],['Level',nm(q.level)],
   ['Group',nm(q.group)],['Technician',nm(q.technician)],['Resolved By',nm(q.resolved_by)],['Request Type',nm(q.request_type)],
   ['Category',nm(q.category)],['Subcategory',nm(q.subcategory)],['Item',nm(q.item)]]
   .map(function(x){return [x[0],x[1]||'-']}).concat(udf(q.udf_fields,LQ))
   .concat([['Impact',nm(q.impact)||'-'],['Urgency',nm(q.urgency)||'-'],['Created',nm(q.created_time)||'-'],['Due By',nm(q.due_by_time)||'-'],
    ['Responded Date',nm(q.responded_time)||'-'],['Response DueBy Time',nm(q.first_response_due_by_time)||'-']]);
  var ns=await notes(id), cs=[]; try{ cs=await convs(id); }catch(e){}
  var conv=ns.concat(cs).sort(function(a,b){return (b.tm||0)-(a.tm||0)});
  var desc=plain(q.description);
  var pv=function(l){for(var i=0;i<P.length;i++) if(P[i][0].toLowerCase()==l.toLowerCase()&&P[i][1]!='-') return P[i][1]; return ''};
  out[id]={v:2,subject:q.subject||'',site:nm(q.site),department:nm(q.department),group:nm(q.group),status:nm(q.status),
   category:nm(q.category),requester:nm(q.requester),created:nm(q.created_time),due:nm(q.due_by_time),
   dueMs:+((q.due_by_time||{}).value||0),respMs:+((q.responded_time||{}).value||0),resp:nm(q.responded_time),createdMs:+((q.created_time||{}).value||0),description:desc.slice(0,600),desc:desc.slice(0,5000),
   props:P,req:await user(q),conv:conv,nn:ns.length,att:att(q.attachments),
   negeri:pv('Negeri'),daerah:pv('Daerah'),sekolah:pv('Nama Sekolah'),hasNotes:q.has_notes};
 }catch(e){} finally{ done++; try{AnuarBridge.prog(done,ids.length)}catch(e){} } }
 for(var i=0;i<ids.length;i+=4){ await Promise.all(ids.slice(i,i+4).map(one)); }
 AnuarBridge.details(JSON.stringify(out));
})(${JSONArray(ids)});"""

    fun apiList(cands: List<String>, want: Int, approx: Boolean) = """
(async function(cands,want,approx){
 var ck=(document.cookie.match(/sdpcsrfcookie=([^;]+)/)||[])[1]||'';
 var H={'Accept':'application/vnd.manageengine.sdp.v3+json','X-ZCSRF-TOKEN':'sdpcsrfparam='+ck,'X-Requested-With':'XMLHttpRequest'};
 function nm(o){return (o&&(o.name||o.display_value))||'';}
 async function page(f,start){
  var li={list_info:{row_count:100,start_index:start,get_total_count:true,filter_by:{name:f},sort_field:'id',sort_order:'asc'}};
  var r=await fetch('/api/v3/requests?input_data='+encodeURIComponent(JSON.stringify(li)),{credentials:'include',headers:H});
  if(!r.ok) return null; return await r.json(); }
 var log=[], best=null;
 // cari juga nama penapis sebenar ISD (jika API membenarkan)
 try{ var kw=cands[0].toLowerCase().indexOf('overdue')>=0?/overdue/i:/pending|open/i;
  var lf=await fetch('/api/v3/list_view_filters/show_all?input_data='+encodeURIComponent(JSON.stringify({module:'request'})),{credentials:'include',headers:H});
  if(lf.ok){ var lj=await lf.json(); var ex=[]; (function walk(o,d){ if(!o||typeof o!='object'||d>6) return; if(typeof o.name=='string'&&kw.test(o.name+' '+(o.display_name||''))) ex.push(o.name); for(var k in o) walk(o[k],d+1); })(lj,0);
   ex.forEach(function(n){ if(cands.indexOf(n)<0) cands.push(n); }); log.push('filters:'+ex.length); } }catch(e){}
 async function grab(f,tot,j){ var all=j.requests||[], st=101;
   while(all.length<tot && st<3000){ var k=await page(f,st); if(!k||!k.requests||!k.requests.length) break; all=all.concat(k.requests); st+=100; }
   var rows=all.map(function(q){return [String(q.id),q.subject||'',nm(q.requester),nm(q.technician)||nm(q.group),nm(q.due_by_time),nm(q.status),nm(q.created_time),nm(q.responded_time),nm(q.site),nm(q.priority),nm(q.group)]});
   var fl=all.map(function(q){if(q.is_read===undefined&&q.unread===undefined) return '?'; return (q.is_read===false||q.is_read==='false'||q.unread===true)?'U':''});
   var tm=all.map(function(q){function v(o){return o&&o.value?+o.value:0} return [v(q.created_time),v(q.responded_time),v(q.due_by_time)]});
   AnuarBridge.list(JSON.stringify({ok:true,f:f,approx:tot!=want,h:['ID','SUBJECT','REQUESTER','ASSIGNED TO','DUEBY DATE','STATUS','CREATED DATE','RESPONDED DATE','SITE','PRIORITY','GROUP'],r:rows,fl:fl,tm:tm,log:log})); }
 for(var i=0;i<cands.length;i++){ var f=cands[i];
  try{ var j=await page(f,1); if(!j||!j.list_info){log.push(f+':x');continue}
   var tot=j.list_info.total_count; log.push(f+':'+tot); if(!(tot>0)) continue;
   if(want>0&&tot!=want){ if(!best||Math.abs(tot-want)<Math.abs(best[1]-want)) best=[f,tot,j]; continue; }
   await grab(f,tot,j); return;
  }catch(e){log.push(f+':'+e.message)} }
 if(approx&&best){ await grab(best[0],best[1],best[2]); return; }
 AnuarBridge.list(JSON.stringify({ok:false,log:log}));
})(${JSONArray(cands)},$want,$approx);"""

    /** Baca panel pemohon pada halaman butiran tiket ISD (label → nilai, susunan sama seperti ISD). */
    val reqPanel = """
(function(){ try{
 var docs=[document]; document.querySelectorAll('iframe').forEach(function(f){try{if(f.contentDocument)docs.push(f.contentDocument)}catch(e){}});
 function T(e){return (e&&e.textContent||'').replace(/\s+/g,' ').trim()}
 for(var di=0;di<docs.length;di++){ var d=docs[di], all=d.querySelectorAll('div,section,aside,table,tbody,ul,dl'), box=null, bl=1e9;
  for(var i=0;i<all.length;i++){ var t=T(all[i]); if(t.indexOf('Employee ID')>=0&&/Associated User|School Code|Job title|Department Name/i.test(t)&&t.indexOf('MAKLUMAT MASALAH')<0&&t.length<bl){box=all[i];bl=t.length;} }
  if(!box) continue;
  var out=[], seen={};
  box.querySelectorAll('*').forEach(function(r){ var ch=r.children; if(ch.length!==2) return;
   if(ch[0].querySelector('div,td,li,dt')&&ch[0].children.length>1) return;
   var k=T(ch[0]).replace(/\s*:\s*$/,''), v=T(ch[1]).replace(/^:\s*/,'');
   if(!k||k.length>40||seen[k]||v.length>300) return; if(/^requests?\s*\(/i.test(k)) return;
   if(T(ch[1]).indexOf('Employee ID')>=0) return;
   seen[k]=1; out.push([k,v||'-']); });
  var em=''; box.querySelectorAll('*').forEach(function(x){ if(!em&&!x.children.length){ var m=T(x).match(/^[\w.+-]+@[\w-]+(\.[\w-]+)+$/); if(m) em=m[0]; } });
  return JSON.stringify({ok:out.length>=3,email:em,p:out});
 }
 return JSON.stringify({ok:false});
 }catch(e){ return JSON.stringify({ok:false,err:e.message}); }
})();"""

    /** Muat turun lampiran (sesi ISD yang sama) → base64 → AnuarBridge.att(kunci, dataUrl, mime). */
    fun attFetch(items: JSONArray) = """
(async function(L){
 var ck=(document.cookie.match(/sdpcsrfcookie=([^;]+)/)||[])[1]||'';
 for(var i=0;i<L.length;i++){ var it=L[i]; try{
  var u=String(it.u||'').replace(/^https?:\/\/[^\/]+/,''); if(u&&u.charAt(0)!='/') u='/'+u;
  var r=await fetch(u,{credentials:'include',headers:{'X-ZCSRF-TOKEN':'sdpcsrfparam='+ck,'X-Requested-With':'XMLHttpRequest'}});
  if(!r.ok){ AnuarBridge.att(it.k,'','HTTP '+r.status); continue; }
  var b=await r.blob(); if(b.size>10e6){ AnuarBridge.att(it.k,'','besar'); continue; }
  var d=await new Promise(function(res){ var fr=new FileReader(); fr.onload=function(){res(fr.result)}; fr.onerror=function(){res('')}; fr.readAsDataURL(b); });
  AnuarBridge.att(it.k,d,b.type||'');
 }catch(e){ AnuarBridge.att(it.k,'','ralat'); } }
 AnuarBridge.attDone();
})(${items});"""
}
