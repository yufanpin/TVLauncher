package com.yufanpin.tvlauncher.server

object WebPage {
    val HTML = """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>客厅桌面 · 管理后台</title>
<style>
:root{--bg:#0f1115;--card:#1c1f26;--line:#2b2f38;--txt:#e8eaf0;--sub:#9aa0ab;--acc:#f5a623;--ok:#3ecf8e;--bad:#f06a6a}
*{box-sizing:border-box;margin:0;padding:0}
body{background:var(--bg);color:var(--txt);font:14px/1.6 -apple-system,"PingFang SC","Microsoft YaHei",sans-serif;padding:20px;max-width:1100px;margin:0 auto}
h1{font-size:20px;font-weight:600;margin-bottom:4px}
.sub{color:var(--sub);font-size:13px;margin-bottom:20px}
.tabs{display:flex;gap:8px;margin-bottom:16px;flex-wrap:wrap}
.tab{padding:8px 16px;border:1px solid var(--line);border-radius:8px;cursor:pointer;color:var(--sub);user-select:none}
.tab.active{background:var(--acc);color:#111;border-color:var(--acc);font-weight:600}
.panel{display:none}.panel.active{display:block}
.card{background:var(--card);border:1px solid var(--line);border-radius:12px;padding:16px;margin-bottom:14px}
.card h2{font-size:15px;font-weight:600;margin-bottom:12px}
.row{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
input,select{background:#0d0f13;border:1px solid var(--line);color:var(--txt);padding:8px 10px;border-radius:8px;outline:none}
input:focus{border-color:var(--acc)}
button{background:var(--acc);color:#111;border:none;padding:8px 14px;border-radius:8px;cursor:pointer;font-weight:600}
button.ghost{background:transparent;color:var(--txt);border:1px solid var(--line)}
button.sm{padding:4px 9px;font-size:12px}
button.danger{background:var(--bad);color:#fff}
.app-item{display:flex;align-items:center;gap:10px;padding:10px 0;border-bottom:1px solid var(--line)}
.app-item:last-child{border:none}
.app-item .nm{flex:1}
.tag{font-size:11px;padding:2px 7px;border-radius:5px;background:#2a2e37;color:var(--sub)}
.hidden{opacity:.4}
.logbox{background:#08090c;border:1px solid var(--line);border-radius:8px;height:320px;overflow:auto;padding:10px;font:12px/1.5 "SFMono-Regular",Consolas,monospace;white-space:pre-wrap;word-break:break-all}
.logbox .line{border-bottom:1px solid #14161b}
.stat{display:inline-flex;align-items:center;gap:6px;font-size:12px;color:var(--sub)}
.dot{width:8px;height:8px;border-radius:50%;background:var(--bad)}
.dot.on{background:var(--ok)}
.note{color:var(--sub);font-size:12px;margin-top:8px}
#toast{position:fixed;bottom:24px;left:50%;transform:translateX(-50%);background:#000;color:#fff;padding:10px 18px;border-radius:8px;opacity:0;transition:.25s;pointer-events:none;z-index:9}
#toast.show{opacity:1}
.city-item{display:flex;align-items:center;gap:10px;padding:12px;border:1px solid var(--line);border-radius:10px;margin-bottom:8px;cursor:pointer;transition:.15s}
.city-item:hover{border-color:var(--acc);background:#22262e}
.city-item .cn{font-size:15px;font-weight:600}
.city-item .cr{font-size:12px;color:var(--sub)}
.city-current{display:flex;align-items:baseline;gap:14px;padding:18px;background:linear-gradient(135deg,#2a2118,#1c1f26);border:1px solid #3a2f20;border-radius:12px;margin-bottom:14px}
.city-current .ct{font-size:34px;font-weight:700;color:var(--acc)}
.city-current .cd{font-size:15px;color:var(--txt)}
.city-current .cl{font-size:13px;color:var(--sub);margin-left:auto}
.searchbox{display:flex;gap:8px;margin-bottom:12px}
.searchbox input{flex:1;font-size:15px;padding:11px 13px}
.badge{font-size:10px;padding:2px 6px;border-radius:4px;background:#3a3320;color:var(--acc);margin-left:6px}
</style>
</head>
<body>
<h1>客厅桌面 · 管理后台</h1>
<div class="sub">仅局域网访问 · 数据不出本机 · <span class="stat"><span class="dot" id="conn"></span><span id="connTxt">连接状态检测中</span></span></div>
<div id="pairBox" class="card" style="display:none">
  <h2>首次配对</h2>
  <div class="row"><input id="pairInput" placeholder="输入电视屏幕上显示的 6 位配对码" maxlength="6"><button onclick="doPair()">配对</button></div>
</div>
<div class="tabs">
  <div class="tab active" data-t="apps">应用管理</div>
  <div class="tab" data-t="weather">天气设置</div>
  <div class="tab" data-t="logs">实时日志</div>
  <div class="tab" data-t="cmd">远程指令</div>
  <div class="tab" data-t="perms">系统权限</div>
</div>

<div class="panel active" id="p-apps">
  <div class="card">
    <h2>桌面应用（拖动顺序 / 隐藏）</h2>
    <div id="appList">加载中…</div>
    <div class="note">点“隐藏”后图标从桌面消失，但应用仍保留在系统中；“上移/下移”调整桌面排列顺序。</div>
  </div>
</div>

<div class="panel" id="p-weather">
  <div class="city-current">
    <span class="ct" id="curTemp">--°C</span>
    <span class="cd" id="curDesc">获取中</span>
    <span class="cl" id="curCity">--</span>
  </div>
  <div class="card">
    <h2>设置天气城市</h2>
    <div class="searchbox">
      <input id="citySearch" placeholder="输入城市名，如 江西会昌 / 杭州 / 北京" onkeydown="if(event.key==='Enter')searchCity()">
      <button onclick="searchCity()">搜索</button>
    </div>
    <div id="cityResults"><div class="note">支持全国市县中文名，输入后点搜索选择即可，桌面天气会立即更新。</div></div>
  </div>
</div>

<div class="panel" id="p-logs">
  <div class="card">
    <h2>系统日志 (logcat) <button class="ghost sm" onclick="clearLog('sysLog')">清空</button></h2>
    <div class="logbox" id="sysLog"></div>
  </div>
  <div class="card">
    <h2>内核日志 (dmesg) <button class="ghost sm" onclick="clearLog('kernLog')">清空</button></h2>
    <div class="logbox" id="kernLog"></div>
    <div class="note">内核日志需要设备已 root（模拟器通常可用）；未授权时会显示提示。</div>
  </div>
</div>

<div class="panel" id="p-cmd">
  <div class="card">
    <h2>远程指令</h2>
    <div class="row" style="margin-bottom:10px">
      <button onclick="cmd('open_settings')">打开系统设置</button>
      <button onclick="cmd('home')">返回桌面</button>
      <button onclick="cmd('refresh')">刷新桌面</button>
    </div>
    <div class="note">卸载应用请用「应用管理」里每个应用右侧的卸载按钮。</div>
  </div>
</div>

<div class="panel" id="p-perms">
  <div class="card">
    <h2>系统权限状态 <button class="ghost sm" onclick="loadPerms()">刷新</button></h2>
    <div id="permList">加载中…</div>
    <div class="row" style="margin-top:12px">
      <button onclick="permCmd('grant_all')">获取全部权限</button>
      <button onclick="permCmd('set_default_home')">设为默认桌面</button>
    </div>
    <div class="note">已 root 的设备可通过 su 静默授权、静默卸载、静默设为默认桌面；未 root 的真实电视需系统签名预装或用户手动确认。</div>
  </div>
</div>

<div id="toast"></div>
<script>
let TOKEN = localStorage.getItem('tv_token') || '';
const conn = document.getElementById('conn');
const connTxt = document.getElementById('connTxt');
function toast(m){const t=document.getElementById('toast');t.textContent=m;t.className='show';setTimeout(()=>t.className='',2000)}
function api(path,opt){opt=opt||{};opt.headers=opt.headers||{};opt.headers['X-Token']=TOKEN;return fetch(path,opt)}
function check(){
  fetch('/api/ping').then(r=>r.json()).then(d=>{
    conn.className='dot on';connTxt.textContent='已连接';
    return api('/api/config').then(r=>{
      if(r.status===401){
        TOKEN='';localStorage.removeItem('tv_token');
        document.getElementById('pairBox').style.display='block';
        connTxt.textContent='已连接 · 待配对';
        return false;
      }
      if(r.ok){
        document.getElementById('pairBox').style.display='none';
        connTxt.textContent='已连接 · 已授权';
        loadApps();loadCity();connectLogs();loadPerms();
        return true;
      }
      document.getElementById('pairBox').style.display='block';
      return false;
    });
  }).catch(()=>{conn.className='dot';connTxt.textContent='未连接'});
}
document.querySelectorAll('.tab').forEach(t=>t.onclick=()=>{
  document.querySelectorAll('.tab').forEach(x=>x.classList.remove('active'));
  document.querySelectorAll('.panel').forEach(x=>x.classList.remove('active'));
  t.classList.add('active');
  document.getElementById('p-'+t.dataset.t).classList.add('active');
});
function doPair(){
  const code=document.getElementById('pairInput').value.trim();
  if(code.length!==6){toast('请输入 6 位配对码');return}
  fetch('/api/pair',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({code})})
   .then(r=>r.json()).then(d=>{
     if(d.token){
       TOKEN=d.token;localStorage.setItem('tv_token',TOKEN);
       toast('配对成功');
       document.getElementById('pairBox').style.display='none';
       connTxt.textContent='已连接 · 已授权';
       loadApps();loadCity();connectLogs();loadPerms();
     }else toast(d.error||'配对失败');
   }).catch(()=>toast('配对请求失败'));
}
function loadApps(){
  api('/api/apps').then(r=>r.json()).then(list=>{
    const el=document.getElementById('appList');el.innerHTML='';
    list.forEach(a=>{
      const d=document.createElement('div');d.className='app-item'+(a.hidden?' hidden':'');
      const sys=a.system?'<span class="tag badge">系统</span>':'';
      const noLaunch=a.launchable?'':'<span class="tag">无入口</span>';
      d.innerHTML='<span class="nm">'+esc(a.label)+sys+noLaunch+' <span class="tag">'+esc(a.pkg)+'</span></span>'+
        (a.launchable?'<button class="sm ghost" onclick="move(\''+a.pkg+'\',-1)">上移</button><button class="sm ghost" onclick="move(\''+a.pkg+'\',1)">下移</button><button class="sm '+(a.hidden?'':'danger')+'" onclick="toggleHide(\''+a.pkg+'\','+a.hidden+')">'+(a.hidden?'显示':'隐藏')+'</button>':'')+
        '<button class="sm danger" onclick="uninstallApp(\''+a.pkg+'\')">卸载</button>';
      el.appendChild(d);
    });
  });
}
function esc(s){return String(s).replace(/[&<>]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;'}[c]))}
function move(pkg,dir){api('/api/order',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pkg,dir})}).then(r=>r.json()).then(()=>{toast('已调整');loadApps()})}
function toggleHide(pkg,h){api('/api/hidden',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pkg,hide:!h})}).then(r=>r.json()).then(()=>{toast('已更新');loadApps()})}
function loadCity(){
  api('/api/config').then(r=>r.json()).then(d=>{
    document.getElementById('curCity').textContent=d.city||'--';
    return api('/api/weather').then(w=>w.json()).then(w=>{
      document.getElementById('curTemp').textContent=w.temperature||'--°C';
      document.getElementById('curDesc').textContent=w.description||'';
    });
  }).catch(()=>{});
}
function searchCity(){
  const q=document.getElementById('citySearch').value.trim();
  if(!q){toast('请输入城市名');return}
  const el=document.getElementById('cityResults');
  el.innerHTML='<div class="note">搜索中…</div>';
  fetch('/api/city/search?q='+encodeURIComponent(q),{headers:{'X-Token':TOKEN}}).then(r=>r.json()).then(list=>{
    if(!list.length){el.innerHTML='<div class="note">未找到该城市，请换个关键词试试</div>';return}
    el.innerHTML='';
    list.forEach(c=>{
      const d=document.createElement('div');d.className='city-item';
      d.onclick=()=>chooseCity(c);
      d.innerHTML='<div><div class="cn">'+esc(c.name)+'</div><div class="cr">'+esc(c.region)+'</div></div><button class="sm" style="margin-left:auto">设为天气城市</button>';
      el.appendChild(d);
    });
  }).catch(()=>{el.innerHTML='<div class="note">搜索失败，请检查网络</div>'});
}
function chooseCity(c){
  api('/api/city',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({city:c.name,lat:c.lat,lon:c.lon})})
   .then(r=>r.json()).then(()=>{
     toast('已设为天气城市：'+c.name);
     document.getElementById('curCity').textContent=c.name;
     setTimeout(loadCity,800);
   });
}
function cmd(c){api('/api/command',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({cmd:c})}).then(r=>r.json()).then(d=>toast(d.result||'已下发'))}
function sendCmd(c,pkg){api('/api/command',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(pkg?{cmd:c,pkg}:{cmd:c})}).then(r=>r.json()).then(d=>{toast(d.result||'已下发');if(c==='uninstall'||c==='grant_all'||c==='set_default_home')setTimeout(()=>{loadApps();loadPerms()},600)})}
function uninstallApp(p){if(!confirm('确定卸载 '+p+'？'))return;sendCmd('uninstall',p)}
function permCmd(c){sendCmd(c)}
function loadPerms(){
  api('/api/permissions').then(r=>r.json()).then(d=>{
    const el=document.getElementById('permList');
    const tag=(v)=>'<span class="tag" style="background:'+(v?'#1d4a35':'#4a2a2a')+';color:'+(v?'#3ecf8e':'#f06a6a')+'">'+(v?'是':'否')+'</span>';
    el.innerHTML='<div class="app-item"><span class="nm">ROOT 权限（su 提权）</span>'+tag(d.root)+'</div>'+
      '<div class="app-item"><span class="nm">系统应用（priv-app）</span>'+tag(d.systemApp)+'</div>'+
      '<div class="app-item"><span class="nm">当前默认桌面</span>'+tag(d.defaultHome)+'</div>'+
      '<div class="app-item"><span class="nm">包名</span><span class="tag">'+esc(d.package)+'</span></div>';
  }).catch(()=>{document.getElementById('permList').textContent='读取失败'});
}
function clearLog(id){document.getElementById(id).innerHTML=''}
const logSources={};
function connectLogs(){
  if(!TOKEN)return;
  streamLog('sysLog','/api/logs?type=system');
  streamLog('kernLog','/api/logs?type=kernel');
}
function streamLog(elId,path){
  const box=document.getElementById(elId);
  const url=path+'&token='+encodeURIComponent(TOKEN);
  if(logSources[elId] && logSources[elId]._url===url)return;
  if(logSources[elId]){logSources[elId].close();delete logSources[elId]}
  const es=new EventSource(url);es._url=url;logSources[elId]=es;
  es.onmessage=e=>{
    const d=document.createElement('div');d.className='line';d.textContent=e.data;
    box.appendChild(d);
    box.scrollTop=box.scrollHeight;
    if(box.childNodes.length>800)box.removeChild(box.firstChild);
  };
  es.onerror=()=>{};
}
check();
setInterval(check,15000);
</script>
</body>
</html>
""".trimIndent()
}
