/* ===== PC layer: desktop layout, keyboard, browser mic, PWA ===== */
(function(){
var ISPC=!(window.Android&&Android.startVoiceInput);
window.ISPC=ISPC;
function $id(i){return document.getElementById(i);}
function pcToast(t){try{var e=$id('toast');if(e){e.textContent=t;e.classList.add('show');setTimeout(function(){e.classList.remove('show');},1800);}else{console.log('[aura]',t);}}catch(x){}}
window.pcToast=pcToast;
function pcSetInput(){var o=$id('input');if(!o||o.tagName==='TEXTAREA'){return o;}
  var ta=document.createElement('textarea');ta.id='input';ta.rows=1;ta.placeholder='اكتب رسالتك... (Enter يرسل، Shift+Enter سطر جديد)';
  o.parentNode.replaceChild(ta,o);return ta;}
function pcWireInput(){
  var inp=$id('input');if(!inp||inp.__pc){return;}inp.__pc=1;
  inp.addEventListener('keydown',function(e){
    if(e.key==='Enter'&&!e.shiftKey&&!e.isComposing){e.preventDefault();e.stopPropagation();if(typeof send==='function'){send();}}
    else if(e.key==='Enter'&&e.shiftKey){e.stopPropagation();}
  },true);
  inp.addEventListener('input',function(){inp.style.height='auto';inp.style.height=Math.min(180,Math.max(46,inp.scrollHeight))+'px';});
  inp.focus();
}
var rec=null;
function pcMic(){
  var SR=window.SpeechRecognition||window.webkitSpeechRecognition;
  var b=$id('micBtn');
  if(!SR){pcToast('المتصفح ده مش بيدعم الكلام لنص. جرّب Chrome أو Edge.');return;}
  if(rec){try{rec.stop();}catch(e){}rec=null;if(b){b.classList.remove('on');}return;}
  rec=new SR();rec.lang='ar-EG';rec.interimResults=true;rec.continuous=false;
  var base=($id('input')&&$id('input').value)||'';
  rec.onresult=function(ev){var t='';for(var i=ev.resultIndex;i<ev.results.length;i++){t+=ev.results[i][0].transcript;}var el=$id('input');if(el){el.value=(base?base+' ':'')+t;el.dispatchEvent(new Event('input'));}};
  rec.onerror=function(e){pcToast('مشكلة في المايك: '+(e.error||'unknown'));};
  rec.onend=function(){rec=null;if(b){b.classList.remove('on');}};
  try{rec.start();if(b){b.classList.add('on');}pcToast('اتكلم...');}catch(e){pcToast('المايك مش متاح: '+e.message);}
}
function pcRebind(){
  var mb=$id('micBtn');if(mb){mb.onclick=pcMic;}
  var cb=$id('camBtn');if(cb){cb.style.display='none';}
  var sb=$id('studyBtn');if(sb){sb.style.display='none';}
}
var CMDS=[
  ['إعدادات','Ctrl+,',function(){toggleSettings();}],
  ['محادثة جديدة','Ctrl+Alt+N',function(){clearChat();}],
  ['الذاكرة','Alt+M',function(){openMemory();}],
  ['فتح ملف','Ctrl+O',function(){pcOpenFile();}],
  ['فتح مجلد','Ctrl+Shift+O',function(){pcOpenFolder();}],
  ['تثبيت التطبيق','',function(){pcInstall();}],
  ['الاختصارات','?',function(){pcKeys();}],
  ['وضع الصوت','',function(){toggleVoice();}]
];
function pcPal(show){
  var p=$id('pcPal');if(!p){return;}
  if(!show){p.style.display='none';return;}
  p.style.display='flex';var q=$id('pcPalQ');q.value='';pcPalFilter('');q.focus();
}
function pcPalFilter(q){
  var list=$id('pcPalList');if(!list){return;}list.innerHTML='';
  q=String(q||'').trim().toLowerCase();
  CMDS.filter(function(c){return !q||c[0].toLowerCase().indexOf(q)>=0;}).forEach(function(c,i){
    var d=document.createElement('div');d.className='it'+(i===0?' sel':'');
    var a=document.createElement('span'),b=document.createElement('span');b.className='k';
    a.textContent=c[0];b.textContent=c[1]||'';d.appendChild(a);d.appendChild(b);
    d.onclick=function(){pcPal(false);c[2]();};
    list.appendChild(d);
  });
}
function pcRunFirst(){var list=$id('pcPalList');if(list&&list.firstChild){list.firstChild.click();}}
function pcKeys(){
  var box=$id('pcKeysBox');if(!box){return;}box.style.display='flex';
  var rows=[['Enter','إرسال'],['Shift+Enter','سطر جديد'],['Ctrl+K','لوحة الأوامر'],['Ctrl+,','الإعدادات'],['Ctrl+O','فتح ملف'],['Ctrl+Shift+O','فتح مجلد'],['Alt+M','الذاكرة'],['Esc','إغلاق']];
  var t=$id('pcKeysList');t.innerHTML='';
  rows.forEach(function(r){var d=document.createElement('div');d.className='it';var a=document.createElement('span'),b=document.createElement('span');b.className='k';a.textContent=r[1];b.textContent=r[0];d.appendChild(a);d.appendChild(b);t.appendChild(d);});
}
document.addEventListener('keydown',function(e){
  var k=String(e.key||'').toLowerCase();
  if((e.ctrlKey||e.metaKey)&&k==='k'){e.preventDefault();pcPal(true);return;}
  if((e.ctrlKey||e.metaKey)&&e.key===','){e.preventDefault();toggleSettings();return;}
  if((e.ctrlKey||e.metaKey)&&k==='o'){e.preventDefault();if(e.shiftKey){pcOpenFolder();}else{pcOpenFile();}return;}
  if(e.altKey&&k==='m'){e.preventDefault();openMemory();return;}
  if(e.key==='Escape'){var p=$id('pcPal');if(p&&p.style.display==='flex'){pcPal(false);return;}var kb=$id('pcKeysBox');if(kb&&kb.style.display==='flex'){kb.style.display='none';return;}if(typeof setOpen!=='undefined'&&setOpen){toggleSettings();return;}try{closeDrawer();}catch(x){return;}}
  if(e.key==='?'&&!(e.target&&/INPUT|TEXTAREA/.test(e.target.tagName))){pcKeys();}
},true);
var deferred=null;
window.addEventListener('beforeinstallprompt',function(e){e.preventDefault();deferred=e;var b=$id('pcInstall');if(b){b.style.display='';}});
function pcInstall(){if(deferred){deferred.prompt();deferred=null;return;}pcToast('التثبيت بيشتغل لما الصفحة تتفتح من سيرفر (http/https) في Chrome أو Edge. من ملف مباشر مفيش تثبيت.');}
window.pcSpeak=function(text){
  if(window.Android&&Android.speak){try{Android.speak(text);return true;}catch(e){}}
  if('speechSynthesis' in window){try{var u=new SpeechSynthesisUtterance(String(text||'').slice(0,600));u.lang='ar-EG';u.rate=1;speechSynthesis.cancel();speechSynthesis.speak(u);return true;}catch(e){}}
  return false;
};

/* service worker: offline cache + install, only on http(s) */
if('serviceWorker' in navigator && location.protocol.indexOf('http')===0){
  window.addEventListener('load',function(){navigator.serviceWorker.register('sw.js').catch(function(e){console.log('[aura] sw',e&&e.message);});});
}

function pcBoot(){
  pcSetInput();pcWireInput();pcRebind();
  if(!$id('pcTip')){var t=document.createElement('div');t.id='pcTip';t.textContent='نسخة الكمبيوتر: Ctrl+K للأوامر، Enter يرسل، Shift+Enter سطر جديد';document.body.appendChild(t);setTimeout(function(){try{var e=$id('pcTip');if(e){e.style.opacity='0';setTimeout(function(){if(e&&e.parentNode){e.parentNode.removeChild(e);}},900);}}catch(x){}},7000);}
}

/* ===== skill pack from a local file (researcher idea: a loader, never a remote install) =====
   He picks a .md/.txt from his own computer and it is appended to his skills box.
   Nothing is fetched from the internet and nothing runs. */
window.pcLoadSkillsFile=function(){
  var inp=document.getElementById('pcSkillsFile');
  if(!inp){inp=document.createElement('input');inp.type='file';inp.id='pcSkillsFile';inp.accept='.md,.txt,text/plain,text/markdown';inp.style.display='none';document.body.appendChild(inp);
    inp.addEventListener('change',function(){
      var f=inp.files&&inp.files[0];
      if(!f){return;}
      if(f.size>200*1024){pcToast('الملف كبير أوي للمهارات (الحد 200 كيلو).');inp.value='';return;}
      var r=new FileReader();
      r.onload=function(){
        var txt=String(r.result||'').trim();
        if(!txt){pcToast('الملف فاضي.');inp.value='';return;}
        var box=document.getElementById('skills');
        if(!box){pcToast('مفيش خانة مهارات.');inp.value='';return;}
        var sep=box.value.trim()?'\n':'';
        box.value=box.value+sep+txt;
        try{if(typeof saveSettings==='function'){saveSettings();}}catch(e){}
        pcToast('اتضافت مهارات من '+f.name+' ('+txt.length+' حرف).');
        inp.value='';
      };
      r.onerror=function(){pcToast('مقدرتش أقرا الملف.');inp.value='';};
      r.readAsText(f,'utf-8');
    });
  }
  inp.click();
};
window.pcLoadSkills=window.pcLoadSkillsFile;

window.pcPal=pcPal;window.pcPalFilter=pcPalFilter;window.pcRunFirst=pcRunFirst;window.pcKeys=pcKeys;window.pcInstall=pcInstall;window.pcMic=pcMic;
if(!window.pcOpenFile){window.pcOpenFile=function(){pcToast('فتح الملفات هيتضاف في النسخة الجاية.');};}
if(!window.pcOpenFolder){window.pcOpenFolder=function(){pcToast('فتح المجلدات هيتضاف في النسخة الجاية.');};}
if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',pcBoot);}else{pcBoot();}
})();
