# AGENTS.md — 面向 AI Agent 的开发指南

> 给 AI agent 用的工程手册。目标：让一个从未见过本仓库的 agent 能在最少试错下安全修改代码。
> 面向人类的功能说明见 `README.md`；本文只讲「代码怎么组织、怎么改、哪里是坑」。

---

## 1. 项目一句话

一个跑在 Android TV / 模拟器上的**替代桌面（Launcher）**，自带一个局域网 Web 管理后台（HTTP 8080）。
桌面本体是 `MainActivity`，后台是一个 Foreground Service 里的裸 `ServerSocket` HTTP 服务，前端是所有逻辑内联在 Kotlin 字符串里的单文件 HTML/JS。

三件事要记住：
1. **无前端工程**：`WebPage.kt` 的 `HTML` 常量就是全部前端，改 JS 等于改 Kotlin 字符串。
2. **root 是前提**：多数高级功能（静默安装、禁用应用、任意路径文件管理、全权限终端）依赖 root（su）。
3. **设备通过 adb 连到开发机**：验证走 `127.0.0.1:18080 → adb forward → 设备 8080`。

---

## 2. 技术栈与构建

| 项 | 值 |
|---|---|
| 语言 | Kotlin（JVM target 17） |
| Android | compileSdk 34 / minSdk 24 / targetSdk 34 |
| UI | 纯代码构建 View，**无 Compose / 无 XML 布局**（除资源文件） |
| 网络 | 原生 `HttpURLConnection`（天气）、裸 `ServerSocket`（后台） |
| 依赖 | androidx.core / appcompat / recyclerview（仅此三个，无网络库/图片库） |
| 构建 | Gradle 8.7 + JDK 17，CI `.github/workflows/build.yml` |
| 产物 | `app/build/outputs/apk/{debug,release}/*.apk`，CI artifact 名 `tvlauncher-apk` |

构建命令：
```bash
gradle assembleDebug --no-daemon      # 本地
gh run list / gh run watch <id>       # CI
gh run download -R yufanpin/TVLauncher <id> --name tvlauncher-apk --dir temp/apk/vN
```

---

## 3. 模块地图（改哪里）

```
app/src/main/java/com/yufanpin/tvlauncher/
├─ LauncherApp.kt          Application 入口：ConfigStore.init、root 下自动设默认桌面、使用统计权限自动授予（不修改系统壁纸）
├─ MainActivity.kt         ★桌面 UI 全部逻辑（1219 行）：布局/焦点/天气卡/应用行/全部应用面板
├─ BootReceiver.kt         开机自启 LocalServerService
├─ PackageChangeReceiver.kt 安装/卸载广播 → 刷新桌面（动态注册，见 MainActivity.onStart）
├─ data/
│  ├─ AppInfo.kt           数据类(packageName, label, isSystem)
│  ├─ AppRepository.kt     应用枚举 + 启动入口解析（LAUNCHER 优先，回退 LEANBACK）+ 可启动/已安装/可用判断
│  └─ ConfigStore.kt       ★所有 SharedPreferences 配置（单例，必须 init，getter 都 ensure()）
│  │  └─ UsageStatsStore.kt   使用时长（系统按天聚合 + appops 授权 + 逐日曲线）
├─ server/
│  ├─ LocalHttpServer.kt   ★HTTP 服务 + 全部 /api 路由 + 请求分发（980 行）
│  ├─ WebPage.kt           ★后台 HTML/CSS/JS 全内联（894 行）
│  ├─ LocalServerService.kt 前台服务，持有 LocalHttpServer，开机/常驻
│  ├─ InstallQueue.kt      APK 串行安装队列（单 worker，状态 queued→installing→success/failed）
│  ├─ RunningApps.kt        后台在线应用（ps + pm list -3 求交）+ LRU 淘汰（默认关/白名单/冷却）
│  ├─ ShellRunner.kt       常驻 root shell 会话（cd/export 持久），命令超时与输出上限
│  ├─ RootHelper.kt        su 可用性检测与批量授权
│  ├─ LogHub.kt            全局共享 logcat/dmesg 流，多订阅者复用，最后一个离开即停
│  └─ RefreshBus.kt        后台→桌面的刷新信号（emit / emitWeather，带异常隔离）
└─ weather/
   ├─ WeatherRepository.kt Open-Meteo 请求、15 天解析、缓存、单飞、城市切换
   └─ CitySearch.kt        Nominatim 中文城市检索
```

修改定位速查：
- 改桌面显示/遥控器导航 → `MainActivity.kt`
- 改后台页面/按钮/前端交互 → `WebPage.kt`（`HTML` 常量内的 `<script>`）
- 加接口 → `LocalHttpServer.kt` 的 `when` 路由 + 一个 `handleXxx`
- 加配置项 → `ConfigStore.kt` 一个属性 + `handleConfig` 输出 + README 配置表
- 改应用列表字段 → `LocalHttpServer.handleApps`
- 改天气逻辑 → `WeatherRepository`（注意单飞缓存必须绑定城市）
- 应用启动埋点 → `MainActivity.launchApp()`（全 App 唯一 `startActivity(launch)` 点）

---

## 4. 关键架构与不变量（改代码前必须理解）

### 4.1 后台 HTTP 服务
- `ServerSocket(8080)` + `Executors.newFixedThreadPool(16)` 处理普通请求；**SSE 日志流单独 `ssePool`**，否则长连接会占满工作线程。
- 每个请求 `finally` 里关闭 socket/writer；`soTimeout=30s` 防慢连接；**已移交 SSE 的连接不能关**（`handedOff` 标志）。
- 鉴权：`/api/ping`、`/api/pair` 免鉴权；其余 `/api/*` 必须 `X-Token` 匹配 `ConfigStore.adminToken`。token 在浏览器 localStorage。
- 响应统一 `respondJson/respondHtml`，都带 `Cache-Control: no-store`（**不要去掉**，否则浏览器缓存旧 JS 导致功能失踪）。
- 请求体按 `Content-Length` 从同一个 `InputStream` 读（头是逐字节读的，不能用 BufferedReader 混读）。

### 4.2 前端（WebPage.kt）
- 全部 HTML/CSS/JS 在 `object WebPage { const val HTML = """...""" }` 里。
- **Kotlin 三引号字符串里的 `'` 和 `$` 要小心**：
  - JS 里嵌入包名到 onclick：用 `onclick="fn(\''+pkg+'\')"` 这种「属性双引号 + JS 转义单引号」写法。**不要**把属性改成单引号——会和外层 JS 单引号字符串冲突，导致整个 `<script>` 语法错误、页面全废。
  - Kotlin 字符串模板 `$xxx` 会插值；JS 里需要字面 `$` 时写成 `${'$'}` 或避免。
- **CI 有 JS 语法检查** `tools/check_webpage_js.py`（node --check + 元素 ID + 事件函数 + 引号配对），构建前自动跑。改前端务必本地先跑：`python3 tools/check_webpage_js.py`。
- 前端 `api()` 给所有 fetch 加 `X-Token`；`TOKEN` 是模块级变量，从 localStorage 读。401 会清空 token 并显示配对框。
- 主要 tab：`apps / weather / logs / cmd / perms / system`，切 tab 只切 `.panel.active`，**不重新加载数据**（数据在各 `loadXxx()` 里，由 `check()` 成功后一次性加载）。

### 4.3 配置（ConfigStore）
- 单例，`LauncherApp.onCreate` 与 `LocalServerService.onCreate` 都会 `init`。
- `getStringSet` 返回内部实例 → getter 用 `.toSet()` 拷贝（已修，勿改回）。
- `favorites`（桌面 5 个）与 `appOrder`（旧版全量排序）是**两套独立配置**；桌面顺序以 `favorites` 为准，`/api/order` 改的是 `appOrder`，前端已不调用（死接口，保留兼容）。
- `hiddenApps` 隐藏 = 桌面与全部应用面板都不出现，但保留收藏位；`pm disable-user` 禁用 = 也隐藏但可恢复，两者语义不同。

### 4.4 桌面加载（MainActivity.loadApps）
- **双路径**：快速路径直接按 `favorites` 包名解析（秒显），后台线程跑完整路径校验并预热 `allAppsCache`。
- 两条路径都要过滤 `hidden`（否则隐藏的应用会「先出现再消失」闪烁）。
- 完整路径结果用 `currentRowPkgs` 比较，相同则不重建，避免焦点抖动；`loadSeq` 自增丢弃过期结果。
- 用 `RefreshBus` 接收后台改动：`emit()` → `loadApps()`；`emitWeather()` → `loadWeather()`。Activity 销毁时必须 clear 两个 listener + 注销网络回调。

### 4.5 天气
- `loadCached()` 校验缓存城市 == 当前 `ConfigStore.weatherCity`，不匹配返回 null（切城市秒显不会显旧数据）。
- `fetchBundle()` 有 **5 秒单飞**，缓存 key = `城市|lat|lon`。**新增任何影响天气目标的配置必须加入 key**，否则会出现 Web/桌面不同步。
- `handleWeather` 缓存 10 分钟内直接返回缓存（后台展示的是桌面那一份，不主动刷新时间戳）。
- 前端 `chooseCity` 必须先 `await /api/city` 再轮询 `/api/weather`（竞态教训）。

### 4.6 使用时长与后台在线应用
- `UsageStatsStore` **双轨**：主源系统 `UsageStatsManager.INTERVAL_DAILY`，兜底 `UsageTracker` 本地 30 秒采样（SP 按日期存）。查询时两源取较大值。**Android 9 部分 ROM 重启会清空 `/data/system/usagestats/`**，没有本地兜底就会永久丢失历史（已实测修复）。
- Manifest 已声明 `PACKAGE_USAGE_STATS`（tools:ignore ProtectedPermissions）+ root 下 `appops set GET_USAGE_STATS allow`；缺 Manifest 声明时部分 Android 9 ROM 重启会重置 appops 授权。
- 单飞 key 与天气同理：`/api/usage` 5 分钟缓存，按 days 区分。
- 时段分布：`INTERVAL_BEST` 系统小时数据 + `UsageTracker` 本地 30 秒小时桶取较大；`hoursByDate` 返回每天 24 小时数组，前端日期选择器 + 柱状图。**注意 UsageStats 无 INTERVAL_HOURLY 常量，也无公开 beginTime getter，用 lastTimeUsed 归小时**。
- 卡顿修复：`/api/apps`（逐包 IPC 0.5~1.6s）与 `/api/running`（root 命令 0.5s）加缓存（15s/5s），缓存命中 ~10ms。**三层失效**：① 所有 POST 调 `invalidateAppCache()`；② `LocalServerService` 常驻注册 PACKAGE_ADDED/REMOVED/REPLACED 广播（MainActivity 的只在前台有效，不能依赖）；③ `?force=1` 前端手动刷新跳过缓存。实测广播后缓存被清、下次重建 560ms。
- 曲线图是**纯 SVG 手绘**（`lineChart()`），不引入任何外部库，离线可用；点击应用行追加第二条绿色曲线。
- `RunningApps` 用 `pm list packages -3` 与 `ps -A -o PID,USER,NAME` 求交（USER 是 `u0_aXXX` 文本，**不能按数字 UID 过滤**），按包名去重、去掉 `:suffix`。
- 限额**默认关闭**；只在检测到新应用进入前台时触发淘汰（`LocalServerService` 10 秒轮询 + 20 秒冷却）；保护白名单、前台应用、5 分钟内用过的应用。杀进程用 `am force-stop`。

### 4.7 Web 后台拖拽安装与远程打开应用
- **拖拽/粘贴安装**：安装卡片有 `#apkDrop` 投放框，拖 APK 进去（或本页 Ctrl+V 粘贴）直接走 `installBatchFiles()`（XHR 流式、真实进度、并发上传+串行安装）。粘贴分流变量 `LAST_DROP`：默认 `install`，鼠标进入文件浏览框切为 `upload`；非 `.apk` 文件用 `apkOnly()` 过滤。服务端大文件链路已支持 70MB+。
- **远程打开应用**：`/api/open`（POST `{"pkg":...}`）→ `handleOpen()` 用 `AppRepository.launchIntentFor()`（LAUNCHER 优先、回退 LEANBACK，覆盖 TV 应用）+ `FLAG_ACTIVITY_NEW_TASK`，无需 root；校验 `isAvailable` 与桌面自身，失败返回 400。前端应用行有"打开"按钮 → `openApp()`。
- **实测**：盒子上拖拽 3.8MB APK 成功入队安装；打开央视频TV 前台确实切换到该应用；不存在包返回 400。26MB 文件经 Playwright base64 注入 CDP 会失败（测试方法限制，非产品问题，curl 直传正常）。

### 4.8 安装队列
- `pm install` 不能并发 → 单 worker 串行。任务记录 5 分钟后清理（`purgeStaleTasks`），不要立即删刚完成的任务（前端还在轮询）。
- 临时 APK 在 `cacheDir/incoming`；`inFlight` 集合登记写入/安装中的文件，清理时跳过。

---

## 5. 常用开发/验证流程

### 5.1 设备与端口（最常见故障）
```bash
ADB="C:/Users/yu/Desktop/platform-tools/adb.exe"
$ADB connect 127.0.0.1:7555          # MuMu 默认
$ADB devices                          # 必须显示 device，不是 offline
$ADB forward tcp:18080 tcp:8080       # 掉线后必须重建，否则浏览器访问不了
curl -s http://127.0.0.1:18080/api/ping
```
**「后台访问不了」十有八九是 ADB 掉线导致 forward 丢失**，不是应用问题。
项目提供守护脚本 `tools/keep-alive.sh`（后台常驻，自动重连/重建转发/HTTP 健康检查），已在运行。

### 5.2 配对（重装后 token 必失效）
```bash
CODE=$($ADB -s 127.0.0.1:7555 shell "su -c 'grep pair_code /data/data/com.yufanpin.tvlauncher/shared_prefs/launcher_config.xml'" | sed -n 's/.*>\([0-9]*\)<.*/\1/p' | tr -d '\r')
TOKEN=$(curl -s -X POST -H "Content-Type: application/json" -d "{\"code\":\"$CODE\"}" http://127.0.0.1:18080/api/pair | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
echo "$TOKEN" > temp/token.txt
```

### 5.3 改代码后的验证顺序（**不要跳步**）
1. `python3 tools/check_webpage_js.py` —— 前端语法（改了 WebPage 必做）
2. `git commit && git push` → `gh run watch <id>` —— 等 CI 成功（可能遇到 Maven 429，重跑即可）
3. 下载 APK 装到 MuMu：`gh run download -R yufanpin/TVLauncher <id> --name tvlauncher-apk --dir temp/apk/vN`
4. `cd temp && TVL_CODE=<配对码> node smoke.js` —— **15 项冒烟**（tab 渲染、脚本执行、按钮生效、终端、天气、日志流）
5. 针对性脚本：`verify-fixes.sh`（路径穿越/超时/并发/输出上限）、`click-all.js`（点所有按钮查 JS 错误）、`thread-check.js`（SSE 线程回收）、`api-robustness.sh`（异常输入）
6. `temp/` 下的脚本都是本地验证工具，**不要提交进仓库**（已被 .gitignore 排除或未 add）

### 5.4 皮试：新接口怎么验证
先用 curl 直接打接口（排除测试脚本自身问题），确认 `config`/`weather` 等状态真的变了，再写 Playwright 脚本。历史教训：曾因测试脚本 token 作用域错误误判产品 bug。

---

## 6. 常见坑（血泪史，别重踩）

| 坑 | 症状 | 正确做法 |
|---|---|---|
| 内联 JS 引号写错 | 页面正常显示但所有按钮失效、TOKEN 未定义 | 属性双引号 + JS 转义单引号；改后跑 `check_webpage_js.py` |
| 改了 WeatherRepository 但没动单飞 key | 切城市后 Web/桌面显示旧城市 | key 必须包含城市与坐标 |
| `favorites` 与 `appOrder` 混淆 | 上移/下移无效 | 桌面顺序看 `favorites` |
| SSE 连接只写不读 | 关闭页面后线程/进程泄漏 | 读 EOF + 短读超时 + 前端 beforeunload 主动 close |
| 快速路径忘记过滤 hidden | 隐藏应用闪一下才消失 | 两条渲染路径都过滤 |
| `getStringSet` 直接返回 | 修改破坏 SP 缓存 | getter `.toSet()` |
| Kotlin 里 `return@synchronized` / `break` 用在 `?:` / 单行 lambda try-catch | 编译失败 | 用 if/else 表达式、显式 null check、多行 try-catch |
| Kotlin 三引号里 `\'` | 字面保留反斜杠，JS 语法错 | 需要转义时用 JS 单引号字符串拼接的原始写法 |
| 删除接口只数路径段 | `/data/../system` 可删系统分区 | 拒绝 `..` + canonicalPath 校验 |
| ADB forward 丢失 | 浏览器打不开后台 | keep-alive 脚本自动重建 |

---

## 7. 修改约束（红线）

1. **不要**在没有 CI 语法检查通过的情况下改 `WebPage.kt` 的 JS。
2. **不要**把 `/api/*` 改成免鉴权（`ping`/`pair` 除外），后台等于设备 root 完整控制权。
3. **不要**去掉响应头的 `Cache-Control: no-store`。
4. **不要**把 InstallQueue 的清理改成「完成即删」——前端还在轮询最终状态。
5. **不要**让普通 HTTP 请求长期占线程（SSE 走独立池）。
6. **不要**用 `pm install` 并发（必须串行队列）。
7. 任何改动都要保证 `smoke.js` 15 项全过、零 JS 运行时错误。
8. 提交前更新 README 对应章节（功能/接口/配置/限制）。

---

## 8. 当前功能基线（供判断「新增」还是「修改」）

桌面：5 收藏位 + 遥控器焦点/导航、全部应用面板（6列网格）、天气卡（当前 + 5 天）、时钟、设置胶囊、root 自动设默认桌面。注意：不覆盖系统壁纸（历史版本曾覆盖，因非 16:9 屏幕裁剪策略不一致已移除）。

后台 6 个 tab：应用管理（收藏顺序/加入移出/隐藏显示/禁用启用/卸载）、天气设置（城市检索切换）、实时日志（SSE 双流）、远程指令与终端（常驻 root shell + 白名单命令）、系统权限（root/系统应用/默认桌面/批量授权）、存储与文件（容量表/浏览/上传/删除/APK 批量安装/清理）。

接口共 25 个，见 README 第五章。

---

## 9. 已知待改进 / 设计债

- `appOrder` / `/api/order` 是旧版遗留，前端不再使用，可考虑后续移除（当前保留兼容）。
- `wallpaper_mode` 配置项预留未使用。
- 设备验证强依赖 MuMu + adb forward；无设备时只能靠 CI 编译 + JS 语法检查。
- 使用时长与后台在线应用已实现（见 `docs/proposals/app-usage-and-running-apps.md`），后续可考虑：按时段统计、每周趋势对比、应用分类。
