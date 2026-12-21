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
/* 日志/终端自动滚动：悬浮回到底部按钮 */
.autoscroll{position:relative}
.autoscroll .tobottom{position:absolute;right:14px;bottom:14px;padding:5px 11px;font-size:11px;border-radius:14px;background:var(--acc);color:#111;display:none;z-index:2;box-shadow:0 2px 10px rgba(0,0,0,.5)}
.autoscroll .tobottom.show{display:block}
.autoscroll .tobottom.pause{background:var(--bad);color:#fff}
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
.app-search{width:100%;margin-bottom:12px;font-size:14px;padding:10px 12px}
.meter{margin:10px 0}
.meter .lbl{display:flex;justify-content:space-between;font-size:13px;color:var(--sub);margin-bottom:5px}
.meter .track{height:8px;background:#0d0f13;border-radius:5px;overflow:hidden}
.meter .fill{height:100%;background:var(--ok);border-radius:5px;transition:width .3s}
.meter .fill.warn{background:var(--acc)}
.meter .fill.bad{background:var(--bad)}
/* 使用统计与曲线图 */
.usage-sum{display:flex;gap:24px;flex-wrap:wrap;margin-bottom:12px}
.usage-sum .k{font-size:12px;color:var(--sub)}
.usage-sum .v{font-size:20px;font-weight:600;color:var(--acc)}
.chart-wrap{width:100%;overflow-x:auto;margin:8px 0 14px}
.chart-wrap svg{display:block;width:100%;min-width:520px;height:auto}
.chart-legend{display:flex;gap:16px;font-size:12px;color:var(--sub);margin-bottom:4px}
.chart-legend i{display:inline-block;width:10px;height:10px;border-radius:2px;margin-right:5px;vertical-align:-1px}
.day-picks{display:flex;gap:6px;flex-wrap:wrap;margin:6px 0 12px}
.day-pick{padding:4px 10px;border:1px solid var(--line);border-radius:8px;cursor:pointer;font-size:12px;color:var(--sub)}
.day-pick.on{background:var(--acc);color:#111;border-color:var(--acc)}
.hours-grid{display:grid;grid-template-columns:repeat(24,1fr);gap:2px;align-items:end;height:90px;margin:8px 0 4px}
.hour-bar{background:var(--acc);border-radius:2px 2px 0 0;min-height:2px;position:relative}
.hour-bar:hover{background:var(--ok)}
.hour-labels{display:grid;grid-template-columns:repeat(24,1fr);gap:2px;font-size:10px;color:var(--sub);text-align:center}
.hour-labels span:nth-child(odd){opacity:0}
.usage-row{cursor:pointer}
.usage-row:hover{background:#232731}
.usage-row.sel{background:#262c38}
.usage-row .dur{font-variant-numeric:tabular-nums;color:var(--acc)}
.usage-row .when{font-size:12px;color:var(--sub)}
.run-badge{font-size:12px;padding:2px 8px;border-radius:10px;background:#233;color:var(--ok)}
.run-badge.over{background:#3a2424;color:var(--bad)}
.file-row{display:flex;align-items:center;gap:10px;margin-bottom:10px;flex-wrap:wrap}
.file-row input[type=file]{font-size:12px;color:var(--sub)}
.pathbar{display:flex;gap:8px;margin-bottom:10px;align-items:center}
.pathInput{flex:1;font:12px/1.5 "SFMono-Regular",Consolas,monospace;padding:8px 10px}
.quick{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:10px}
.qk{font-size:12px;padding:4px 10px;border:1px solid var(--line);border-radius:6px;color:var(--sub);cursor:pointer;user-select:none}
.qk:hover{border-color:var(--acc);color:var(--acc)}
.dirlist{max-height:320px;overflow:auto;border:1px solid var(--line);border-radius:10px;background:#0d0f13}
.dir-item{display:flex;align-items:center;gap:8px;padding:9px 12px;border-bottom:1px solid #191c22;cursor:pointer;font-size:13px}
.dir-item:last-child{border:none}
.dir-item:hover{background:#1a1e26}
.dir-item .ic{width:16px;text-align:center}
.dir-item .nm2{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.dir-item.file{cursor:default;color:var(--sub)}
.dir-item.file:hover{background:transparent}
.dir-item .del{padding:3px 9px;font-size:11px;opacity:.7;flex:none}
.dir-item:hover .del{opacity:1}
.upbar{display:flex;align-items:center;gap:10px;margin-top:12px;flex-wrap:wrap}
.upinfo{font-size:12px;color:var(--sub)}
.upinfo b{color:var(--acc);font-family:"SFMono-Regular",Consolas,monospace;font-weight:600}
/* 终端 */
.termbox{background:#07080b;border:1px solid var(--line);border-radius:8px;height:360px;overflow:auto;padding:10px;font:12px/1.6 "SFMono-Regular",Consolas,monospace;white-space:pre-wrap;word-break:break-all;color:#d6dbe4}
.termbox .cmdline{color:var(--acc)}
.termbox .errline{color:var(--bad)}
.term-in{display:flex;gap:8px;margin-top:8px}
.term-in input{flex:1;font:13px/1.5 "SFMono-Regular",Consolas,monospace}
.term-prompt{color:var(--acc);font:13px/1.5 "SFMono-Regular",Consolas,monospace;white-space:nowrap;align-self:center;max-width:40%;overflow:hidden;text-overflow:ellipsis}
/* 安装（单个与多个共用） */
.install-row{display:flex;align-items:center;gap:10px;padding:10px 0;border-bottom:1px solid var(--line);font-size:13px}
.install-row:last-child{border:none}
.install-row .nm{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.install-row .bar{width:120px;height:7px;background:#0d0f13;border-radius:5px;overflow:hidden;flex:none}
.install-row .bar i{display:block;height:100%;background:var(--ok);width:0;transition:width .2s}
.install-row .bar i.run{background:var(--acc)}
.install-row .bar i.fail{background:var(--bad)}
/* 安装中：条纹动画表示"进行中但无百分比" */
.install-row .bar i.anim{background:linear-gradient(90deg,var(--acc) 25%,#7a5a12 50%,var(--acc) 75%);background-size:24px 100%;animation:barflow 1s linear infinite}
@keyframes barflow{from{background-position:0 0}to{background-position:24px 0}}
.install-row .pct{width:44px;text-align:right;color:var(--sub);flex:none;font-size:12px;font-family:"SFMono-Regular",Consolas,monospace}
.install-row .st{width:88px;text-align:right;color:var(--sub);flex:none;font-size:12px}
.install-row .st.ok{color:var(--ok)}
.install-row .st.bad{color:var(--bad)}
.dropzone{margin-top:10px;border:1px dashed var(--line);border-radius:10px;padding:16px;text-align:center;color:var(--sub);font-size:12px;transition:.15s}
.dropzone.hot{border-color:var(--acc);color:var(--acc);background:#221d14}
.sw{position:relative;display:inline-block;width:48px;height:26px;flex:none;margin-left:auto}
.sw input{opacity:0;width:0;height:0;position:absolute}
.sw .track{position:absolute;inset:0;background:#333844;border-radius:26px;transition:.2s;cursor:pointer}
.sw .track::before{content:"";position:absolute;width:20px;height:20px;left:3px;top:3px;background:#fff;border-radius:50%;transition:.2s}
.sw input:checked+.track{background:var(--acc)}
.sw input:checked+.track::before{transform:translateX(22px)}
.forecast{display:flex;gap:10px;flex-wrap:wrap}
.fc{flex:1;min-width:120px;text-align:center;background:#14171d;border:1px solid var(--line);border-radius:10px;padding:10px 6px}
.fc .w{font-size:13px;font-weight:600;color:var(--txt)}
.fc .d{font-size:11px;color:var(--sub);margin-top:2px}
.fc .s{font-size:13px;color:var(--txt);margin-top:6px}
.fc .t{font-size:12px;color:var(--sub);margin-top:2px}
.fc.today{border-color:var(--acc);background:#221d14}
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
  <div class="tab" data-t="audit">应用审计</div>
  <div class="tab" data-t="weather">天气设置</div>
  <div class="tab" data-t="logs">实时日志</div>
  <div class="tab" data-t="cmd">远程指令与终端</div>
  <div class="tab" data-t="perms">系统权限</div>
  <div class="tab" data-t="system">存储与文件</div>
</div>

<div class="panel active" id="p-apps">
  <div class="card">
    <h2>桌面显示的应用（最多 5 个）</h2>
    <div id="favList">加载中…</div>
    <div class="app-item" style="border:none;padding:10px 0 0">
      <span class="nm">允许遥控器呼出「全部应用」</span>
      <label class="sw"><input type="checkbox" id="allAppsSw" onchange="setAllApps(this.checked)"><span class="track"></span></label>
    </div>
    <div class="note">桌面只显示上面这 5 个应用，顺序按此处排列。开启开关后，桌面应用行末会出现「全部应用」磁贴，按遥控器下键也能弹出全部应用面板；关闭后完全不可见。</div>
  </div>
  <div class="card">
    <h2>全部应用（加入桌面 / 隐藏 / 禁用 / 卸载） <button class="ghost sm" onclick="loadApps(true)">刷新</button> <button class="ghost sm" onclick="unhideAll()">全部显示</button></h2>
    <input id="appSearch" class="app-search" placeholder="搜索应用名称或包名…" oninput="renderApps()">
    <div id="appList">加载中…</div>
    <div class="note">「加入桌面」把应用放进上面的 5 个位置；「隐藏」会让应用在桌面和全部应用面板里都不出现；「禁用」是可逆的强制停用（需 root），禁用后应用立即从桌面消失、图标变灰且无法启动，数据保留，随时可「启用」恢复。</div>
  </div>
</div>

<div class="panel" id="p-audit">
  <div class="card">
    <h2>应用使用时长 <button class="ghost sm" onclick="loadUsage(true)">刷新</button></h2>
    <div id="usageBox">加载中…</div>
    <div class="note">数据来自系统使用统计（UsageStats），按天聚合；点击某个应用可查看它自己的曲线。未 root 时需在系统设置里授予「使用情况访问权限」。</div>
  </div>
</div>

<div class="panel" id="p-weather">
  <div class="city-current">
    <span class="ct" id="curTemp">--°C</span>
    <span class="cd" id="curDesc">获取中</span>
    <span class="cl" id="curCity">--</span>
  </div>
  <div id="cacheNote" class="note" style="display:none"></div>
  <div class="card">
    <h2>设置天气城市</h2>
    <div class="searchbox">
      <input id="citySearch" placeholder="输入城市名，如 江西会昌 / 杭州 / 北京" onkeydown="if(event.key==='Enter')searchCity()">
      <button onclick="searchCity()">搜索</button>
    </div>
    <div id="cityResults"><div class="note">支持全国市县中文名，输入后点搜索选择即可，桌面天气会立即更新。</div></div>
    <h2 style="margin-top:16px">未来 15 天</h2>
    <div id="forecastRow" class="forecast"><div class="note">加载中…</div></div>
  </div>
</div>

<div class="panel" id="p-logs">
  <div class="card">
    <h2>系统日志 (logcat) <button class="ghost sm" onclick="clearLog('sysLog')">清空</button></h2>
    <div class="autoscroll">
      <div class="logbox" id="sysLog"></div>
      <button class="tobottom" id="bot-sysLog" onclick="scrollToBottom('sysLog')">↓ 回到底部</button>
    </div>
  </div>
  <div class="card">
    <h2>内核日志 (dmesg) <button class="ghost sm" onclick="clearLog('kernLog')">清空</button></h2>
    <div class="autoscroll">
      <div class="logbox" id="kernLog"></div>
      <button class="tobottom" id="bot-kernLog" onclick="scrollToBottom('kernLog')">↓ 回到底部</button>
    </div>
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
  <div class="card">
    <h2>终端 <span id="termRoot" class="badge">检测中…</span>
      <button class="ghost sm" style="float:right" onclick="clearTerm()">清屏</button>
      <button class="ghost sm" style="float:right;margin-right:8px" onclick="resetTermSession()">重置会话</button></h2>
    <div class="autoscroll">
      <div class="termbox" id="termBox">客厅桌面终端 · root 权限（uid=0）· 会话持久化 · 支持完整 shell 语法
输入 help 查看命令示例。提示符显示当前目录，cd 会话内持续生效。
</div>
      <button class="tobottom" id="bot-termBox" onclick="scrollToBottom('termBox')">↓ 回到底部</button>
    </div>
    <div class="term-in">
      <span id="termPrompt" class="term-prompt">/ $</span>
      <input id="termInput" placeholder="输入命令，如 pm list packages -3" onkeydown="if(event.key==='Enter')runTerm()">
      <button onclick="runTerm()">执行</button>
    </div>
    <div class="note">
      ↑/↓ 切换历史命令。完整 root 权限：可挂载重写系统分区、修改系统属性、增删应用、读写 /data。
      支持管道 |、重定向 >、&&、后台 &。会话持久化（cd/export/alias 跨命令保留）。
      超时 <input type="number" id="termTimeout" value="30000" min="1000" step="1000" style="width:92px;padding:4px 7px;font-size:12px"> 毫秒。
    </div>
  </div>
</div>

<div class="panel" id="p-perms">
  <div class="card">
    <h2>系统权限状态 <button class="ghost sm" onclick="loadPerms()">刷新</button></h2>
    <div id="permList">加载中…</div>
    <div class="app-item">
      <span class="nm">桌面常显后台地址与配对码</span>
      <label class="sw"><input type="checkbox" id="adminInfoSw" onchange="setAdminInfo(this.checked)"><span class="track"></span></label>
    </div>
    <div class="app-item">
      <span class="nm">右上角显示「设置」按钮</span>
      <label class="sw"><input type="checkbox" id="settingsSw" onchange="setSettingsBtn(this.checked)"><span class="track"></span></label>
    </div>
    <div class="note">开启后桌面底部常显地址与配对码；关闭后桌面更干净，在电视上按遥控器「菜单」键可临时呼出 6 秒。右上角「设置」按钮也可在此关闭，关闭后遥控器上键不会跳到它。</div>
    <div class="row" style="margin-top:12px">
      <button onclick="permCmd('grant_all')">获取全部权限</button>
      <button onclick="permCmd('set_default_home')">设为默认桌面</button>
    </div>
    <div class="note">已 root 的设备可通过 su 静默授权、静默卸载、静默设为默认桌面；未 root 的真实电视需系统签名预装或用户手动确认。</div>
  </div>
</div>

<div class="panel" id="p-system">
  <div class="card">
    <h2>后台在线应用 <span id="runBadge" class="run-badge">加载中</span> <button class="ghost sm" onclick="loadRunning(true)">刷新</button></h2>
    <div class="row" style="margin-bottom:8px">
      <label><input type="checkbox" id="limitSw" onchange="saveRunningConfig()"> 启用数量上限</label>
      <span>最多</span><input id="limitMax" type="number" min="1" max="30" style="width:70px" onchange="saveRunningConfig()"><span>个应用</span>
    </div>
    <div id="runList">加载中…</div>
    <div class="note">「后台在线」指进程仍在运行的第三方应用（不含系统应用与本桌面）。上限默认关闭；开启后若超过上限且出现新应用，服务端会淘汰最久未使用的应用——<b>会中断被淘汰应用（如正在播放的视频），请谨慎开启</b>。白名单应用、当前前台应用、5 分钟内刚用过的应用永不被淘汰。</div>
  </div>
  <div class="card">
    <h2>资源占用 <button class="ghost sm" onclick="loadStorage()">刷新</button></h2>
    <div id="storageBox">加载中…</div>
  </div>
  <div class="card">
    <h2>安装应用（上传 APK） <button class="ghost sm" onclick="clearFinishedInstalls()">清除已完成</button>
      <button class="ghost sm" onclick="cleanupApkCache()">清理临时安装包</button></h2>
    <div class="file-row">
      <input type="file" id="apkFile" accept=".apk" multiple>
      <button onclick="installApk()">上传并安装</button>
    </div>
    <div class="dropzone" id="apkDrop" onmouseenter="LAST_DROP='install'" onfocus="LAST_DROP='install'">把 APK 拖到这里，即可上传并安装（支持多个）；也可在本页按 Ctrl+V 粘贴</div>
    <div class="note">可一次选择多个 APK。设备已 root 时静默安装，无需在电视上确认；上传并发进行、安装串行执行（避免 pm install 冲突），进度实时刷新。安装后如未出现在应用管理，点一次刷新。</div>
    <div id="installList" style="margin-top:12px"></div>
    <div class="note">安装完成后临时 APK 会自动删除；若安装中断或进程被杀可能留下残留，可用上方「清理临时安装包」清除（桌面启动时也会自动清理一次）。</div>
  </div>
  <div class="card">
    <h2>文件浏览与上传 <button class="ghost sm" onclick="refreshDir()">刷新</button></h2>
    <div class="pathbar">
      <button class="ghost sm" onclick="goUp()">↑ 上级</button>
      <input id="curPath" class="pathInput" placeholder="/sdcard" onkeydown="if(event.key==='Enter')gotoPath()">
      <button class="sm" onclick="gotoPath()">前往</button>
    </div>
    <div class="quick">
      <span class="qk" onclick="jumpTo('/sdcard')">内部存储</span>
      <span class="qk" onclick="jumpTo('/sdcard/Download')">Download</span>
      <span class="qk" onclick="jumpTo('/data/local/tmp')">tmp</span>
      <span class="qk" onclick="jumpTo('/data/app')">应用目录</span>
      <span class="qk" onclick="jumpTo('/')">根目录</span>
    </div>
    <div id="dirList" class="dirlist"><div class="note">加载中…</div></div>
    <div class="upbar">
      <div class="upinfo">上传到：<b id="upTarget">/sdcard</b></div>
      <input type="file" id="pickFiles" multiple style="display:none" onchange="uploadPicked()">
      <button onclick="document.getElementById('pickFiles').click()">选择文件上传</button>
    </div>
    <div class="dropzone" id="dropZone">把文件拖到这里，或在本页按 Ctrl+V 粘贴，即可上传到当前目录</div>
    <div class="note">目录列表取自电视本机文件系统，点目录进入下一级；已 root 时可浏览 /data、/system 等系统目录。</div>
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
        loadApps();loadCity();connectLogs();loadPerms();loadStorage();loadFilePanel();loadUsage();loadRunning();startRunningPoll();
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
  if(t.dataset.t==='system'){loadFilePanel();loadRunning()}
  if(t.dataset.t==='cmd')checkTermRoot();
  if(t.dataset.t==='apps')loadApps();
  if(t.dataset.t==='audit')loadUsage();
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
       loadApps();loadCity();connectLogs();loadPerms();loadStorage();loadFilePanel();loadUsage();loadRunning();startRunningPoll();
     }else toast(d.error||'配对失败');
   }).catch(()=>toast('配对请求失败'));
}
/* ===== 应用使用时长与曲线图 ===== */
let USAGE=null, USAGE_SEL='';
let RUNNING=null, RUN_POLL=null;
function fmtDur(ms){
  const s=Math.floor((ms||0)/1000);if(s<60)return s+'秒';
  const m=Math.floor(s/60);if(m<60)return m+'分'+(s%60)+'秒';
  const h=Math.floor(m/60);return h+'小时'+(m%60)+'分';
}
function fmtWhen(ts){
  if(!ts)return '—';
  const d=new Date(ts),n=new Date();
  const same=d.toDateString()===n.toDateString();
  return (same?'今天 ':'')+String(d.getHours()).padStart(2,'0')+':'+String(d.getMinutes()).padStart(2,'0');
}
/* 纯 SVG 折线图：不引入任何外部库，离线可用 */
function lineChart(series,labels){
  const W=680,H=200,L=52,R=36,T=18,B=42;
  const iw=W-L-R,ih=H-T-B;
  const max=Math.max(1,...series.flat());
  const x=i=>L+(series[0].length<=1?iw/2:i*iw/(series[0].length-1));
  const y=v=>T+ih-(v/max)*ih;
  let g='';
  for(let k=0;k<=3;k++){
    const yy=T+ih*k/3;
    g+='<line x1="'+L+'" y1="'+yy.toFixed(1)+'" x2="'+(W-R)+'" y2="'+yy.toFixed(1)+'" stroke="#2b2f38" stroke-width="1"/>';
    g+='<text x="'+(L-10)+'" y="'+(yy+4).toFixed(1)+'" text-anchor="end" fill="#9aa0ab" font-size="12">'+fmtTick(max*(3-k)/3)+'</text>';
  }
  series.forEach((vals,si)=>{
    const color=si===0?'#f5a623':'#3ecf8e';
    let d='';vals.forEach((v,i)=>{d+=(i?' L':'M')+x(i).toFixed(1)+' '+y(v).toFixed(1)});
    g+='<path d="'+d+'" fill="none" stroke="'+color+'" stroke-width="2"/>';
    vals.forEach((v,i)=>{g+='<circle cx="'+x(i).toFixed(1)+'" cy="'+y(v).toFixed(1)+'" r="3.5" fill="'+color+'"/>';});
  });
  labels.forEach((lb,i)=>{
    // 首尾标签按端点对齐、其余居中，避免贴边被裁
    const anchor=i===0?'start':(i===labels.length-1?'end':'middle');
    g+='<text x="'+x(i).toFixed(1)+'" y="'+(H-14)+'" text-anchor="'+anchor+'" fill="#9aa0ab" font-size="12">'+esc(lb.slice(5))+'</text>';
  });
  // 不加 preserveAspectRatio="none"：等比缩放，字体不会横向拉扁
  return '<svg viewBox="0 0 '+W+' '+H+'">'+g+'</svg>';
}
function fmtTick(ms){
  const m=Math.round(ms/60000);
  return m>=60?(m/60).toFixed(1)+'h':m+'m';
}
function loadUsage(force){
  if(force||!USAGE){
    api('/api/usage?days=7').then(r=>r.json()).then(d=>{
      if(!d.ok&&!d.granted){
        document.getElementById('usageBox').innerHTML='<div class="note">未获得使用统计权限。请在电视的系统设置中开启本应用的「使用情况访问权限」，或在已 root 的设备上重启桌面后自动授予。</div>';
        return;
      }
      USAGE=d;USAGE_SEL='';renderUsage();
    }).catch(()=>{document.getElementById('usageBox').textContent='读取失败';});
  }else renderUsage();
}
let USAGE_DAY='';
function hourChart(vals){
  const max=Math.max(1,...vals);
  let h='<div class="hours-grid">';
  vals.forEach((v,i)=>{
    const pct=Math.max(2,Math.round(v/max*100));
    h+='<div class="hour-bar" style="height:'+pct+'%" title="'+String(i).padStart(2,'0')+':00  '+fmtDur(v)+'"></div>';
  });
  h+='</div><div class="hour-labels">';
  for(let i=0;i<24;i++)h+='<span>'+String(i).padStart(2,'0')+'</span>';
  h+='</div>';
  return h;
}
function renderUsage(){
  if(!USAGE)return;
  const d=USAGE;
  const sel=d.items.find(x=>x.pkg===USAGE_SEL);
  const labels=d.totalDaily.map(p=>p.date);
  if(!USAGE_DAY||!labels.includes(USAGE_DAY))USAGE_DAY=labels[labels.length-1]||'';
  // 曲线：全部应用 + 可选单应用。点击日期按钮切换到"该日"视角（下方时段图随之变化）
  const series=[d.totalDaily.map(p=>p.ms)];
  if(sel)series.push(sel.daily.map(p=>p.ms));
  let h='<div class="usage-sum"><div><div class="k">今日合计</div><div class="v">'+fmtDur(d.totalTodayMs)+'</div></div>'+
    '<div><div class="k">近 '+d.days+' 天合计</div><div class="v">'+fmtDur(d.totalWeekMs)+'</div></div>'+
    '<div><div class="k">应用数</div><div class="v">'+d.items.length+'</div></div></div>';
  h+='<div class="chart-legend"><span><i style="background:#f5a623"></i>全部应用</span>'+
     (sel?'<span><i style="background:#3ecf8e"></i>'+esc(sel.label)+'</span>':'')+
     '<span>点击应用行切换曲线 · 点击日期看时段</span></div>';
  h+='<div class="chart-wrap">'+lineChart(series,labels)+'</div>';
  // 日期选择：显示每天的观看时长，点击切换
  h+='<div class="day-picks">'+labels.map(p=>{
    const ms=d.totalDaily.find(x=>x.date===p).ms;
    return '<span class="day-pick'+(p===USAGE_DAY?' on':'')+'" onclick="pickDay(\''+p+'\')">'+p.slice(5)+' · '+fmtDur(ms)+'</span>';
  }).join('')+'</div>';
  // 时段分布：选中日期的 24 小时柱状图
  const hv=(d.hoursByDate&&d.hoursByDate[USAGE_DAY])||Array(24).fill(0);
  const hsum=hv.reduce((a,b)=>a+b,0);
  h+='<div class="chart-legend"><span>'+USAGE_DAY+' 时段分布（本地采样）</span><span>合计 '+fmtDur(hsum)+'</span></div>';
  h+=(hsum>0?hourChart(hv):'<div class="note">该日期暂无时段采样数据（采样每 30 秒一次，需运行一段时间）</div>');
  h+='<div class="app-item" style="border:none;color:var(--sub);font-size:12px"><span class="nm">应用</span><span style="width:100px;text-align:right">今日</span><span style="width:100px;text-align:right">近 '+d.days+' 天</span><span style="width:90px;text-align:right">最近使用</span></div>';
  h+=d.items.slice(0,30).map(a=>
    '<div class="app-item usage-row'+(a.pkg===USAGE_SEL?' sel':'')+'" onclick="pickUsage(\''+esc(a.pkg)+'\')">'+
    '<span class="nm">'+esc(a.label)+' <span class="tag">'+esc(a.pkg)+'</span></span>'+
    '<span class="dur" style="width:100px;text-align:right">'+fmtDur(a.todayMs)+'</span>'+
    '<span style="width:100px;text-align:right">'+fmtDur(a.weekMs)+'</span>'+
    '<span class="when" style="width:90px;text-align:right">'+fmtWhen(a.lastUsedAt)+'</span></div>'
  ).join('');
  if(!d.items.length)h+='<div class="note">暂无使用记录</div>';
  document.getElementById('usageBox').innerHTML=h;
}
function pickUsage(pkg){USAGE_SEL=(USAGE_SEL===pkg?'':pkg);renderUsage();}
function pickDay(date){USAGE_DAY=date;renderUsage();}

/* ===== 后台在线应用与数量上限 ===== */
function loadRunning(force){
  api('/api/running'+(force?'?force=1':'')).then(r=>r.json()).then(d=>{
    if(!d.ok){document.getElementById('runList').textContent=d.error||'读取失败';return}
    RUNNING=d;
    const badge=document.getElementById('runBadge');
    badge.textContent=d.count+' / '+d.limit;
    badge.className='run-badge'+(d.count>d.limit&&d.limitEnabled?' over':'');
    const sw=document.getElementById('limitSw');if(sw&&document.activeElement!==sw)sw.checked=!!d.limitEnabled;
    const mx=document.getElementById('limitMax');if(mx&&document.activeElement!==mx)mx.value=d.limit;
    document.getElementById('runList').innerHTML=(d.items.length?d.items.map(a=>
      '<div class="app-item"><span class="nm">'+esc(a.label)+' <span class="tag">'+esc(a.pkg)+'</span></span>'+
      '<span class="tag">'+a.processes+' 进程</span>'+
      '<button class="sm ghost" onclick="killRunning(\''+esc(a.pkg)+'\')">停止</button></div>'
    ).join(''):'<div class="note">当前没有后台在线的第三方应用</div>');
  }).catch(()=>{});
}
function saveRunningConfig(){
  const sw=document.getElementById('limitSw'),mx=document.getElementById('limitMax');
  api('/api/running/config',{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({enabled:sw.checked,max:parseInt(mx.value||'8',10)})})
   .then(r=>r.json()).then(d=>{toast(d.ok?'已保存':'保存失败');loadRunning()}).catch(()=>toast('保存失败，请检查连接'));
}
function killRunning(pkg){
  if(!confirm('停止 '+pkg+'？该应用会被强制退出。'))return;
  api('/api/running/kill',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pkg})})
   .then(r=>r.json()).then(d=>{toast(d.result||'已停止');loadRunning()}).catch(()=>toast('操作失败'));
}
function startRunningPoll(){
  if(RUN_POLL)clearInterval(RUN_POLL);
  RUN_POLL=setInterval(()=>{
    const p=document.querySelector('.panel.active');
    if(p&&p.id==='p-system')loadRunning();
  },10000);
}

let ALL_APPS=[];
let FAVS=[];
let SELF_PKG='';
function loadApps(force){
  // 注意：必须串行。先取 /api/apps 再取 /api/config，
  // 否则 renderFavs 里的 labelOf 找不到 ALL_APPS，收藏位会显示包名而不是应用名
  // force=true 时带 ?force=1 跳过服务端缓存（手动刷新或外部刚装应用）
  api('/api/apps'+(force?'?force=1':'')).then(r=>r.json()).then(list=>{
    ALL_APPS=list;renderApps();
    return api('/api/config');
  }).then(r=>r.json()).then(c=>{
    FAVS=c.favorites||[];
    SELF_PKG=c.selfPkg||'';
    const sw=document.getElementById('allAppsSw');
    if(sw) sw.checked=!!c.allAppsEnabled;
    renderFavs();
    renderApps();   // 收藏状态可能变化，重绘以更新「桌面」标记
  }).catch(()=>{});
}
function labelOf(pkg){const a=ALL_APPS.find(x=>x.pkg===pkg);return a?a.label:pkg}
function renderFavs(){
  const el=document.getElementById('favList');
  if(!el)return;
  if(!FAVS.length){el.innerHTML='<div class="note">还没有选应用，到下面「全部应用」里点「加入桌面」</div>';return}
  el.innerHTML='';
  FAVS.forEach((pkg,i)=>{
    const d=document.createElement('div');d.className='app-item';
    d.innerHTML='<span class="tag" style="background:#3a3320;color:var(--acc)">'+(i+1)+'</span>'+
      '<span class="nm">'+esc(labelOf(pkg))+' <span class="tag">'+esc(pkg)+'</span></span>'+
      '<button class="sm ghost" onclick="favMove('+i+',-1)">上移</button>'+
      '<button class="sm ghost" onclick="favMove('+i+',1)">下移</button>'+
      '<button class="sm danger" onclick="favRemoveAt('+i+')">移出</button>';
    el.appendChild(d);
  });
}
function saveFavs(){
  api('/api/favorites',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pkgs:FAVS})})
   .then(r=>r.json()).then(()=>{toast('已更新桌面应用');loadApps()})
   .catch(()=>toast('保存失败，请检查连接'));
}
function unhideAll(){
  if(!confirm('把所有被隐藏的应用恢复显示？'))return;
  api('/api/unhideall',{method:'POST'}).then(r=>r.json()).then(()=>{toast('已全部恢复');loadApps()})
   .catch(()=>toast('操作失败，请检查连接'));
}
function favAdd(pkg){
  if(FAVS.length>=5){toast('最多 5 个，请先移出一个');return}
  if(FAVS.indexOf(pkg)<0){FAVS.push(pkg);saveFavs()}
}
function favRemoveAt(i){FAVS.splice(i,1);saveFavs()}
function favRemoveByPkg(pkg){const i=FAVS.indexOf(pkg);if(i>=0)favRemoveAt(i)}
function favMove(i,d){
  const j=i+d;if(j<0||j>=FAVS.length)return;
  const t=FAVS[i];FAVS[i]=FAVS[j];FAVS[j]=t;saveFavs();
}
function setAllApps(v){
  api('/api/allapps',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({enabled:v})})
   .then(r=>r.json()).then(()=>toast(v?'已开启：桌面可呼出全部应用':'已关闭：只能看到桌面的 5 个应用'))
   .catch(()=>toast('设置失败，请检查连接'));
}
function renderApps(){
  const q=(document.getElementById('appSearch').value||'').toLowerCase().trim();
  const el=document.getElementById('appList');el.innerHTML='';
  const list=ALL_APPS.filter(a=>!q||a.label.toLowerCase().includes(q)||a.pkg.toLowerCase().includes(q));
  if(!list.length){el.innerHTML='<div class="note">没有匹配的应用</div>';return}
  list.forEach(a=>{
    const d=document.createElement('div');d.className='app-item'+((a.hidden||a.disabled)?' hidden':'');
    const sys=a.system?'<span class="tag badge">系统</span>':'';
    const isFav=FAVS.indexOf(a.pkg)>=0?'<span class="tag badge">桌面</span>':'';
    const dis=a.disabled?'<span class="tag badge">已禁用</span>':'';
    const noLaunch=a.launchable?'':'<span class="tag">无入口</span>';
    const disBtn=(a.pkg===SELF_PKG)?'':'<button class="sm '+(a.disabled?'':'danger')+'" onclick="toggleDisable(\''+a.pkg+'\','+(!!a.disabled)+')">'+(a.disabled?'启用':'禁用')+'</button>';
    const openBtn=(a.launchable&&!a.disabled&&a.pkg!==SELF_PKG)?'<button class="sm" onclick="openApp(\''+a.pkg+'\')">打开</button>':'';
    d.innerHTML='<span class="nm">'+esc(a.label)+sys+isFav+dis+noLaunch+' <span class="tag">'+esc(a.pkg)+'</span></span>'+
      openBtn+
      (a.launchable?((FAVS.indexOf(a.pkg)>=0)
        ?'<button class="sm ghost" onclick="favRemoveByPkg(\''+a.pkg+'\')">移出桌面</button>'
        :'<button class="sm" onclick="favAdd(\''+a.pkg+'\')">加入桌面</button>')
        +'<button class="sm '+(a.hidden?'':'danger')+'" onclick="toggleHide(\''+a.pkg+'\','+a.hidden+')">'+(a.hidden?'显示':'隐藏')+'</button>':'')+
      disBtn+
      '<button class="sm danger" onclick="uninstallApp(\''+a.pkg+'\')">卸载</button>';
    el.appendChild(d);
  });
}
function openApp(p){
  api('/api/open',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pkg:p})})
    .then(r=>r.json()).then(d=>toast(d.result||'已下发打开指令'))
    .catch(()=>toast('打开失败，请检查连接'));
}
function toggleDisable(p,dis){
  const tip=dis?('启用（恢复） '+p+'？'):('禁用 '+p+'？禁用后应用立即从桌面消失且无法启动，数据保留，可随时点「启用」恢复。');
  if(!confirm(tip))return;
  api('/api/disable',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pkg:p,disable:!dis})})
   .then(r=>r.json()).then(d=>{
     if(d.error){toast('失败：'+d.error)}
     else{toast(d.result||'已更新');loadApps()}
   }).catch(()=>toast('操作失败，请检查连接'));
}
function esc(s){return String(s).replace(/[&<>]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;'}[c]))}
function move(pkg,dir){api('/api/order',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pkg,dir})}).then(r=>r.json()).then(()=>{toast('已调整');loadApps()})}
function toggleHide(pkg,h){api('/api/hidden',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({pkg,hide:!h})}).then(r=>r.json()).then(()=>{toast('已更新');loadApps()})}
function loadCity(){
  api('/api/config').then(r=>r.json()).then(d=>{
    document.getElementById('curCity').textContent=d.city||'--';
    return api('/api/weather').then(w=>w.json()).then(renderWeather);
  }).catch(()=>{});
}
/* 渲染天气到后台面板（切城市后与常规刷新共用） */
function renderWeather(w){
  document.getElementById('curTemp').textContent=w.temperature||'--°C';
  document.getElementById('curDesc').textContent=w.description||'';
  // 数据新鲜度提示（仅后台显示，桌面不显示）
  const note=document.getElementById('cacheNote');
  if(note){
    const h=w.cacheAgeHours, m=w.cacheAgeMinutes, upd=w.updatedAt||'';
    if(typeof h==='number'&&h>=0&&upd){
      if(typeof m==='number'&&m<60){note.textContent='数据更新于 '+upd+'（'+Math.max(1,m)+' 分钟前获取）';note.style.display=''}
      else if(h<24){note.textContent='数据更新于 '+upd+'（'+Math.round(h)+' 小时前获取）';note.style.display=''}
      else{const d=Math.floor(h/24);note.textContent='数据更新于 '+upd+'（'+d+' 天前获取的本地缓存，仅供参考）';note.style.display=''}
    }else{note.style.display='none'}
  }
  const el=document.getElementById('forecastRow');
  if(el){
    const list=w.daily||[];
    if(!list.length){el.innerHTML='<div class="note">暂无预报数据</div>'}
    else{
      el.innerHTML='';
      list.forEach((d,i)=>{
        const c=document.createElement('div');
        c.className='fc'+(i===0?' today':'');
        c.innerHTML='<div class="w">'+esc(d.weekday)+'</div>'+
          '<div class="d">'+esc(d.date)+'</div>'+
          '<div class="s">'+esc(d.desc)+'</div>'+
          '<div class="t">'+d.max+'° / '+d.min+'°</div>';
        el.appendChild(c);
      });
    }
  }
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
  document.getElementById('curCity').textContent=c.name;
  toast('已设为天气城市：'+c.name);
  // 关键：必须等后端确认城市已写入，再轮询天气。
  // 原来 fire-and-forget 直接开始轮询，竞态下 post 还没落地，
  // /api/weather 读到的还是旧城市，会一直轮询到超时后兜底显示旧数据
  api('/api/city',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({city:c.name,lat:c.lat,lon:c.lon})})
   .then(r=>r.json()).then(()=>{waitCityWeather(c.name,0)})
   .catch(()=>{waitCityWeather(c.name,0);toast('城市设置失败，请检查连接')});
}
/* 轮询等待指定城市的天气就绪；超时后按旧数据兜底展示 */
function waitCityWeather(city,tryCount){
  if(tryCount>12){loadCity();return}
  api('/api/weather').then(w=>w.json()).then(w=>{
    if(w.city===city){renderWeather(w);return}
    setTimeout(()=>waitCityWeather(city,tryCount+1),1500);
  }).catch(()=>setTimeout(()=>waitCityWeather(city,tryCount+1),1500));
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
    return api('/api/config').then(r=>r.json()).then(c=>{
      const sw=document.getElementById('adminInfoSw');
      if(sw) sw.checked=!!c.showAdminInfo;
      const sw2=document.getElementById('settingsSw');
      if(sw2) sw2.checked=(c.showSettingsButton!==false);
    }).catch(()=>{});
  }).catch(()=>{document.getElementById('permList').textContent='读取失败'});
}
function setSettingsBtn(v){
  api('/api/admininfo',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({showSettings:v})})
   .then(r=>r.json()).then(d=>toast(v?'已显示右上角「设置」按钮':'已隐藏右上角「设置」按钮'))
   .catch(()=>toast('设置失败，请检查连接'));
}
function setAdminInfo(v){
  api('/api/admininfo',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({show:v})})
   .then(r=>r.json()).then(d=>toast(v?'已开启：桌面常显后台地址与配对码':'已关闭：桌面不再显示，按菜单键可临时查看'))
   .catch(()=>toast('设置失败，请检查连接'));
}
function clearLog(id){document.getElementById(id).innerHTML=''}
function fmtSize(b){if(!b&&b!==0)return '--';const u=['B','KB','MB','GB','TB'];let i=0,n=b;while(n>=1024&&i<u.length-1){n/=1024;i++}return n.toFixed(1)+' '+u[i]}
function meter(label,used,total){
  const pct=total>0?Math.max(0,Math.min(100,used/total*100)):0;
  const cls=pct>90?'bad':(pct>75?'warn':'');
  return '<div class="meter"><div class="lbl"><span>'+label+'</span><span>'+fmtSize(used)+' / '+fmtSize(total)+'（'+pct.toFixed(0)+'% 已用）</span></div>'+
    '<div class="track"><div class="fill '+cls+'" style="width:'+pct+'%"></div></div></div>';
}
function loadStorage(){
  api('/api/storage').then(r=>r.json()).then(d=>{
    if(!d.ok){document.getElementById('storageBox').innerHTML='<div class="note">读取失败：'+esc(d.error||'未知')+'</div>';return}
    const memUsed=d.memTotal-d.memAvail, diskUsed=d.diskTotal-d.diskAvail;
    document.getElementById('storageBox').innerHTML=
      meter('内存（RAM）',memUsed,d.memTotal)+
      meter('内部存储',diskUsed,d.diskTotal)+
      (d.memLow?'<div class="note">系统提示内存不足</div>':'');
  }).catch(()=>{document.getElementById('storageBox').innerHTML='<div class="note">读取失败</div>'});
}
function installApk(){
  const files=Array.prototype.slice.call(document.getElementById('apkFile').files||[]);
  if(!files.length){toast('请先选择 APK 文件');return}
  // 单个与多个走同一套队列，进度条表现一致
  installBatchFiles(files);
}

/* ===== 日志/终端自动滚动 =====
   规则：容器已停在底部 → 新内容自动跟随；
        用户手动上翻查看历史 → 暂停跟随并显示"回到底部"按钮，不打断阅读 */
const SCROLL_BOXES=['sysLog','kernLog','termBox'];
function isAtBottom(box){
  // 预留 24px 容差，避免因小数像素误判为"不在底部"
  return box.scrollHeight-box.scrollTop-box.clientHeight<=24;
}
function scrollToBottom(id){
  const box=document.getElementById(id);if(!box)return;
  box.scrollTop=box.scrollHeight;
  const btn=document.getElementById('bot-'+id);
  if(btn)btn.classList.remove('show');
}
function updateScrollBtn(id){
  const box=document.getElementById(id);if(!box)return;
  const btn=document.getElementById('bot-'+id);if(!btn)return;
  if(isAtBottom(box))btn.classList.remove('show');
  else btn.classList.add('show');
}
SCROLL_BOXES.forEach(id=>{
  const box=document.getElementById(id);if(!box)return;
  box.addEventListener('scroll',()=>updateScrollBtn(id));
});
/**
 * 往日志/终端容器追加内容，并按"智能跟随"规则滚动：
 * - 追加前用户停在底部 → 追加后跟随到最新
 * - 追加前用户已上翻查看历史 → 保持当前位置不动，并显示"回到底部"按钮
 */
function appendAuto(box,node,maxNodes){
  const stick=isAtBottom(box);
  box.appendChild(node);
  if(box.childNodes.length>maxNodes)box.removeChild(box.firstChild);
  if(stick)box.scrollTop=box.scrollHeight;
  updateScrollBtn(box.id);
}
/* ===== 终端 ===== */
let TERM_HISTORY=[],TERM_IDX=-1;
function termAppend(text,cls){
  const b=document.getElementById('termBox');
  const d=document.createElement('div');if(cls)d.className=cls;d.textContent=text;
  appendAuto(b,d,600);
}
function clearTerm(){document.getElementById('termBox').innerHTML=''}
function runTerm(){
  const inp=document.getElementById('termInput');
  const cmd=inp.value.trim();if(!cmd)return;
  TERM_HISTORY.push(cmd);TERM_IDX=TERM_HISTORY.length;
  inp.value='';
  termAppend(TERM_CWD+' $ '+cmd,'cmdline');
  const toEl=document.getElementById('termTimeout');
  const timeout=toEl&&toEl.value?parseInt(toEl.value,10)||30000:30000;
  api('/api/shell',{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({cmd,timeout})})
   .then(r=>r.json()).then(d=>{
     if(d.cwd)TERM_CWD=d.cwd;
     if(d.denied){termAppend(d.output,'errline');return}
     termAppend(d.output||'(无输出)');
     if(d.timedOut)termAppend('[已超时终止，会话已重建]','errline');
     else if(d.exit!==0&&typeof d.exit==='number')termAppend('[exit '+d.exit+']','errline');
     updateTermPrompt();
   })
   .catch(e=>termAppend('请求失败：'+e,'errline'));
}
let TERM_CWD='/';
function updateTermPrompt(){
  const el=document.getElementById('termPrompt');
  if(el)el.textContent=TERM_CWD+' $';
}
document.addEventListener('keydown',e=>{
  if(document.activeElement&&document.activeElement.id==='termInput'){
    if(e.key==='ArrowUp'&&TERM_IDX>0){TERM_IDX--;document.getElementById('termInput').value=TERM_HISTORY[TERM_IDX];e.preventDefault()}
    if(e.key==='ArrowDown'&&TERM_IDX<TERM_HISTORY.length-1){TERM_IDX++;document.getElementById('termInput').value=TERM_HISTORY[TERM_IDX];e.preventDefault()}
  }
});
function checkTermRoot(){
  api('/api/install/status').then(r=>r.json()).then(d=>{
    document.getElementById('termRoot').textContent=d.root?'root 就绪 (uid=0)':'无 root';
  }).catch(()=>{});
}
/* 重置终端会话（清空 cd/export 等持久状态） */
function resetTermSession(){
  api('/api/shell/reset',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'})
   .then(()=>{TERM_CWD='/';updateTermPrompt();termAppend('[会话已重置]','cmdline')})
   .catch(()=>termAppend('重置失败','errline'));
}

/* ===== 安装（单个与多个共用） ===== */
let BATCH_ITEMS=[],BATCH_POLL=null;
function installBatchFiles(files){
  const list=document.getElementById('installList');list.innerHTML='';
  BATCH_ITEMS=files.map(f=>({name:f.name,file:f,uploadPct:0,status:'uploading',result:'',id:null}));
  renderInstallList();
  // 并发上传，服务端串行安装
  BATCH_ITEMS.forEach((it,idx)=>uploadBatchOne(it,idx));
  if(BATCH_POLL)clearInterval(BATCH_POLL);
  BATCH_POLL=setInterval(pollInstallStatus,1000);
}
function uploadBatchOne(it,idx){
  // 直接发送 File 对象：浏览器原生支持流式上传，
  // 不必像 FileReader.readAsArrayBuffer 那样先把整个文件读进内存
  // （大 APK 读取期间进度条会卡在 0%，看起来不实时）
  const xhr=new XMLHttpRequest();
  xhr.open('POST','/api/install?name='+encodeURIComponent(it.name));
  xhr.setRequestHeader('X-Token',TOKEN);
  xhr.setRequestHeader('Content-Type','application/octet-stream');
  xhr.upload.onprogress=e=>{
    if(e.lengthComputable){
      const pct=Math.round(e.loaded/e.total*100);
      if(pct!==it.uploadPct){it.uploadPct=pct;updateInstallRow(it)}
    }
  };
  // 浏览器字节发送完毕、服务端还在收尾时，给出明确状态
  xhr.upload.onload=()=>{
    if(it.status==='uploading'){it.status='sending';updateInstallRow(it)}
  };
  xhr.onload=()=>{
    try{const d=JSON.parse(xhr.responseText);if(d.ok){it.id=d.id;it.status='queued'}else{it.status='failed';it.result=d.result||'上传失败'}}
    catch(err){it.status='failed';it.result='响应解析失败'}
    updateInstallRow(it);
  };
  xhr.onerror=()=>{it.status='failed';it.result='上传失败';updateInstallRow(it)};
  xhr.onabort=()=>{it.status='failed';it.result='上传已取消';updateInstallRow(it)};
  it.xhr=xhr;
  xhr.send(it.file);
}
/* 增量更新单行进度：只改变化的属性，不重建 DOM（重建会让进度条动画每次从0重播） */
function updateInstallRow(it){
  const row=it.row;if(!row)return;
  const label={uploading:'上传中',sending:'接收中',queued:'排队中',installing:'安装中',success:'成功',failed:'失败'};
  let pct=0,barCls='run',pctText='';
  if(it.status==='uploading'){pct=Math.round(it.uploadPct*0.8);pctText=it.uploadPct+'%'}
  else if(it.status==='sending'){pct=82;pctText='接收中'}
  else if(it.status==='queued'){pct=85;pctText='85%'}
  else if(it.status==='installing'){pct=90;barCls='anim';pctText='安装中'}
  else if(it.status==='success'){pct=100;pctText='100%'}
  else {pct=100;barCls='fail';pctText='失败'}
  const bar=row.querySelector('.bar i');
  if(bar){bar.className=barCls;bar.style.width=pct+'%'}
  const pctEl=row.querySelector('.pct');
  if(pctEl)pctEl.textContent=pctText;
  const st=row.querySelector('.st');
  if(st){st.textContent=label[it.status];st.className='st '+(it.status==='success'?'ok':(it.status==='failed'?'bad':''))}
  let det=row.querySelector('.detail');
  if(it.result){
    if(!det){det=document.createElement('div');det.className='note detail';det.style.margin='0';row.after(det)}
    det.textContent=it.result;
  }else if(det){det.remove()}
}
function pollInstallStatus(){
  const active=BATCH_ITEMS.some(x=>x.status!=='success'&&x.status!=='failed');
  if(!active){
    if(BATCH_POLL){clearInterval(BATCH_POLL);BATCH_POLL=null}
    const okCount=BATCH_ITEMS.filter(x=>x.status==='success').length;
    const failCount=BATCH_ITEMS.filter(x=>x.status==='failed').length;
    toast(failCount?('安装完成：成功 '+okCount+' 个，失败 '+failCount+' 个'):('安装完成：成功 '+okCount+' 个'));
    // 安装成功后刷新应用列表与桌面
    if(okCount){loadApps();api('/api/command',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({cmd:'refresh'})}).catch(()=>{})}
    return;
  }
  api('/api/install/status').then(r=>r.json()).then(d=>{
    const map={};(d.tasks||[]).forEach(t=>map[t.id]=t);
    BATCH_ITEMS.forEach(it=>{
      if(!it.id)return;
      const t=map[it.id];if(!t)return;
      // 增量更新对应行，不重建整个列表（重建会让进度条动画从 0 重播）
      if(t.status!==it.status||(t.result&&t.result!==it.result)){
        it.status=t.status;if(t.result)it.result=t.result;
        updateInstallRow(it);
      }
    });
  }).catch(()=>{});
}
function renderInstallList(){
  const list=document.getElementById('installList');
  if(!BATCH_ITEMS.length){list.innerHTML='<div class="note">尚未开始安装</div>';return}
  const label={uploading:'上传中',sending:'接收中',queued:'排队中',installing:'安装中',success:'成功',failed:'失败'};
  // 已存在的行复用 DOM，只更新变化部分；重建会让进度条动画每次从 0 重播，看起来卡住
  const existing=new Map();
  Array.from(list.querySelectorAll('.install-row')).forEach(r=>{existing.set(r.dataset.idx,r)});
  list.innerHTML=BATCH_ITEMS.map((it,idx)=>{
    const key=String(idx);
    let pct=0,barCls='run',pctText='';
    if(it.status==='uploading'){pct=Math.round(it.uploadPct*0.8);pctText=it.uploadPct+'%'}
    else if(it.status==='sending'){pct=82;pctText='接收中'}
    else if(it.status==='queued'){pct=85;pctText='85%'}
    else if(it.status==='installing'){pct=90;barCls='anim';pctText='安装中'}
    else if(it.status==='success'){pct=100;pctText='100%'}
    else {pct=100;barCls='fail';pctText='失败'}
    const cls=it.status==='success'?'ok':(it.status==='failed'?'bad':'');
    const detail=it.result?('<div class="note detail" style="margin:0">'+esc(it.result)+'</div>'):'';
    return '<div class="install-row" data-idx="'+key+'"><span class="nm">'+esc(it.name)+'</span>'+
      '<span class="bar"><i class="'+barCls+'" style="width:'+pct+'%"></i></span>'+
      '<span class="pct">'+pctText+'</span>'+
      '<span class="st '+cls+'">'+label[it.status]+'</span></div>'+detail;
  }).join('');
  // 重新绑定行引用，后续增量更新直接操作这些节点
  BATCH_ITEMS.forEach((it,idx)=>{
    const r=list.querySelector('.install-row[data-idx="'+idx+'"]');
    if(r)it.row=r;
  });
}
function clearFinishedInstalls(){
  BATCH_ITEMS=BATCH_ITEMS.filter(x=>x.status!=='success'&&x.status!=='failed');
  renderInstallList();
}
/* 清理残留的临时安装包 */
function cleanupApkCache(){
  api('/api/install/cleanup',{method:'POST',headers:{'Content-Type':'application/json'},body:'{}'})
   .then(r=>r.json()).then(d=>toast(d.result||'清理完成'))
   .catch(()=>toast('清理失败'));
}
function trimSlash(p){while(p.length>1&&p.charAt(p.length-1)==='/')p=p.slice(0,p.length-1);return p}
function pjoin(a,b){const base=trimSlash(a);return base==='/'?('/'+b):(base+'/'+b)}
function pparent(p){const cur=trimSlash(p);if(cur==='/')return '/';const i=cur.lastIndexOf('/');return i<=0?'/':cur.slice(0,i)}
let CUR_DIR='/sdcard';
let DIR_INITED=false;
function loadFilePanel(){if(DIR_INITED)return;DIR_INITED=true;loadDir(CUR_DIR)}
function refreshDir(){loadDir(CUR_DIR)}
function goUp(){loadDir(pparent(CUR_DIR))}
function gotoPath(){const v=document.getElementById('curPath').value.trim();if(!v)return;loadDir(v)}
function jumpTo(p){loadDir(p)}
function loadDir(p){
  const el=document.getElementById('dirList');
  el.innerHTML='<div class="note">读取中…</div>';
  api('/api/files?path='+encodeURIComponent(p)).then(r=>r.json()).then(d=>{
    if(!d.ok){el.innerHTML='<div class="note">无法读取：'+esc(d.error||'未知错误')+'</div>';return}
    CUR_DIR=d.path;
    document.getElementById('curPath').value=d.path;
    document.getElementById('upTarget').textContent=d.path;
    el.innerHTML='';
    const mk=(name,isDir)=>{
      const row=document.createElement('div');row.className='dir-item'+(isDir?'':' file');
      const ic=document.createElement('span');ic.className='ic';ic.textContent=isDir?'📁':'📄';
      const nm=document.createElement('span');nm.className='nm2';nm.textContent=name;
      const tag=document.createElement('span');tag.className='tag';tag.textContent=isDir?'进入':'文件';
      const del=document.createElement('button');del.className='sm danger del';del.textContent='删除';
      del.onclick=(e)=>{e.stopPropagation();deleteEntry(name,isDir)};
      row.appendChild(ic);row.appendChild(nm);row.appendChild(tag);row.appendChild(del);
      if(isDir)row.onclick=()=>loadDir(pjoin(CUR_DIR,name));
      return row;
    };
    d.dirs.forEach(n=>el.appendChild(mk(n,true)));
    d.files.forEach(n=>el.appendChild(mk(n,false)));
    if(!d.dirs.length&&!d.files.length)el.innerHTML='<div class="note">当前目录为空</div>';
    if(d.truncated){const t=document.createElement('div');t.className='note';t.textContent='条目过多，仅显示前 800 项';el.appendChild(t)}
  }).catch(()=>{el.innerHTML='<div class="note">读取失败，请检查连接</div>'});
}
function deleteEntry(name,isDir){
  const target=pjoin(CUR_DIR,name);
  const msg='确定删除'+(isDir?'文件夹':'文件')+'？\n\n'+target+'\n\n'+(isDir?'该文件夹内的所有内容会一并删除，':'')+'删除后无法恢复。';
  if(!confirm(msg))return;
  toast('删除中…');
  api('/api/delete',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({path:target})})
   .then(r=>r.json()).then(d=>{toast(d.result||'已处理');loadDir(CUR_DIR)})
   .catch(()=>toast('删除失败，请检查连接'));
}
function uploadOne(file,dir){
  return new Promise(resolve=>{
    const fr=new FileReader();
    fr.onload=()=>{
      fetch('/api/upload?name='+encodeURIComponent(file.name)+'&path='+encodeURIComponent(dir),
        {method:'POST',headers:{'X-Token':TOKEN,'Content-Type':'application/octet-stream'},body:fr.result})
       .then(r=>r.json()).then(d=>resolve(d)).catch(()=>resolve({ok:false,result:'网络错误'}));
    };
    fr.onerror=()=>resolve({ok:false,result:'读取文件失败'});
    fr.readAsArrayBuffer(file);
  });
}
async function uploadFiles(list){
  const files=Array.prototype.slice.call(list||[]);
  if(!files.length){toast('没有检测到文件');return}
  const dir=CUR_DIR;
  let ok=0,fail=0,lastErr='';
  for(let i=0;i<files.length;i++){
    toast('上传中 '+(i+1)+'/'+files.length+'：'+files[i].name);
    const d=await uploadOne(files[i],dir);
    if(d&&d.ok)ok++;else{fail++;lastErr=(d&&d.result)||'上传失败'}
  }
  toast('上传完成：成功 '+ok+' 个'+(fail?('，失败 '+fail+' 个 · '+lastErr):'')+' → '+dir);
  loadDir(dir);
}
function uploadPicked(){const inp=document.getElementById('pickFiles');uploadFiles(inp.files);inp.value=''}
function isTextTarget(el){return el&&(el.tagName==='INPUT'||el.tagName==='TEXTAREA')}
let LAST_DROP='install'; // 粘贴分流：默认安装（用户主诉求）；鼠标进入文件浏览框后切为 upload
function apkOnly(list){
  const all=Array.prototype.slice.call(list||[]);
  const apks=all.filter(f=>/\.apk$/i.test(f.name));
  if(all.length&&!apks.length)toast('没有 APK 文件，已忽略');
  else if(apks.length<all.length)toast('已忽略 '+(all.length-apks.length)+' 个非 APK 文件');
  return apks;
}
document.addEventListener('paste',e=>{
  const files=e.clipboardData&&e.clipboardData.files;
  if(!files||!files.length)return;
  const sysActive=document.getElementById('p-system').classList.contains('active');
  if(!sysActive||isTextTarget(e.target))return;
  e.preventDefault();
  if(LAST_DROP==='upload'){uploadFiles(files)}
  else{const apks=apkOnly(files);if(apks.length)installBatchFiles(apks)}
});
// 安装投放框：拖 APK 进来直接走上传安装队列（复用现有进度/串行安装链路）
const apkDrop=document.getElementById('apkDrop');
if(apkDrop){
  ['dragenter','dragover'].forEach(ev=>apkDrop.addEventListener(ev,e=>{e.preventDefault();e.stopPropagation();apkDrop.classList.add('hot')}));
  ['dragleave','drop'].forEach(ev=>apkDrop.addEventListener(ev,e=>{e.preventDefault();e.stopPropagation();apkDrop.classList.remove('hot')}));
  apkDrop.addEventListener('mouseenter',()=>{LAST_DROP='install'});
  apkDrop.addEventListener('drop',e=>{
    LAST_DROP='install';
    const f=e.dataTransfer&&e.dataTransfer.files;
    if(!f||!f.length)return;
    const apks=apkOnly(f);
    if(apks.length)installBatchFiles(apks);
  });
}
const dz=document.getElementById('dropZone');
if(dz){
  dz.addEventListener('mouseenter',()=>{LAST_DROP='upload'});
  ['dragenter','dragover'].forEach(ev=>dz.addEventListener(ev,e=>{e.preventDefault();e.stopPropagation();dz.classList.add('hot');LAST_DROP='upload'}));
  ['dragleave','drop'].forEach(ev=>dz.addEventListener(ev,e=>{e.preventDefault();e.stopPropagation();dz.classList.remove('hot')}));
  dz.addEventListener('drop',e=>{const f=e.dataTransfer&&e.dataTransfer.files;if(f&&f.length){LAST_DROP='upload';uploadFiles(f)}});
  window.addEventListener('dragover',e=>e.preventDefault());
  window.addEventListener('drop',e=>e.preventDefault());
}
const logSources={};
/* 页面关闭/刷新时主动断开日志流：
   HTTP keep-alive 下浏览器不一定会立刻关闭 TCP 连接，
   服务端无法从 TCP 层感知"页面已关"，只能靠前端主动关闭 */
window.addEventListener('beforeunload',()=>{
  Object.keys(logSources).forEach(k=>{
    try{logSources[k].close()}catch(_){}
    delete logSources[k];
  });
});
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
    appendAuto(box,d,800);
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
