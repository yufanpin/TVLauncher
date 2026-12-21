# 客厅桌面（TV Launcher）

一个用 Kotlin 从零写的 Android TV 桌面启动器，遥控器优先，附带局域网 Web 管理后台。

桌面由本项目自行设计与实现：全屏壁纸 + 半透明信息卡片 + 白色圆角焦点环 + 固定 5 个收藏位；后台是一个单文件渲染的网页（无前端框架），跑在设备本机的 8080 端口，用 6 位配对码换取访问令牌。

- 适用设备：Android 7.0 及以上（`minSdk 24`，`targetSdk 34`）的智能电视、电视盒子、投影
- 目标场景：给电视换一个干净、可远程管理的桌面；家里老人小孩只用遥控器也能操作
- 需要 root 才能完整发挥（静默安装卸载、任意目录读写、内核日志），非 root 也能正常当桌面用，只是部分能力会降级

---

## 界面预览

**桌面**：左侧当前天气，右侧未来 5 天；应用行固定 5 个收藏位，位置在屏幕上完全固定——切换焦点时整行纹丝不动。

<img src="docs/screenshots/desktop.jpg" width="860" alt="桌面：5 个收藏应用与 5 天天气">

**焦点细节**：选中项为完整闭合的白色圆角环（四边等宽、顶部横线同样清晰）+ 深色内衬；右上角「设置」为标准药丸按钮，聚焦时白底深字，形状保持不变。

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/focus-ring.png" alt="应用焦点环特写"><br><sub>应用焦点环：完整闭合的圆角矩形，白色描边 + 深色内衬</sub></td>
    <td width="50%"><img src="docs/screenshots/settings-pill.png" alt="设置按钮药丸特写"><br><sub>设置按钮：聚焦态为标准药丸形，两端完整圆弧</sub></td>
  </tr>
</table>

**全部应用**：遥控器下键呼出，深色玻璃卡片 + 6 列网格，返回键关闭。

<img src="docs/screenshots/all-apps.png" width="860" alt="全部应用面板">

**管理后台**（浏览器访问 `http://电视IP:8080`）：

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/admin-apps.png" alt="应用管理"><br><sub>应用管理：5 个收藏位的增删与排序、全部应用列表、全部应用开关</sub></td>
    <td width="50%"><img src="docs/screenshots/admin-weather.png" alt="天气设置"><br><sub>天气设置：当前天气与未来 15 天预览、数据新鲜度提示、城市检索与切换</sub></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/admin-perms.png" alt="系统权限"><br><sub>系统权限：root 与默认桌面状态、桌面显示开关、批量授权</sub></td>
    <td><img src="docs/screenshots/admin-files.png" alt="存储与文件"><br><sub>存储与文件：内存磁盘占用、APK 上传安装、目录浏览与删除</sub></td>
  </tr>
</table>

> 以上为真机（Android 9 电视盒子，1920×1080）与浏览器实际截图。

---

## 一、桌面端功能（全部可只用遥控器完成）

### 1. 固定 5 个收藏应用

桌面应用行只显示**后台选定的最多 5 个应用**，顺序由后台决定，不再把几十个应用平铺上去。

- 后台没选过时，自动取前 5 个可启动应用并写回配置，避免首次安装是空桌面
- 收藏的应用被卸载后自动跳过，剩余不足 5 个时按实际数量居中排列（左右留白一致）
- 图标不垫底板，直接浮在壁纸上；名称带轻微阴影保证亮壁纸下也能读

### 2. 「全部应用」面板（遥控器下键呼出）

桌面不放大堆图标，需要时再叫出来：

- 前提：后台「允许遥控器呼出『全部应用』」开关已打开；关闭后完全无法呼出
- 操作：焦点停在桌面任一应用上，按**下键**弹出面板；6 列网格，方向键选择，OK 直接启动，返回键关闭
- 关闭后焦点自动回到原来的应用，不会出现"没有焦点、遥控器失灵"的状态
- 面板是深色半透明卡片 + 壁纸模糊背景，高度贴合内容（应用少时不会撑满全屏）
- 只列有启动入口的应用，**包含只有 LEANBACK 入口的电视专用应用**（很多 TV 应用没有普通 LAUNCHER 入口，不会漏）
- **秒开**：桌面启动时后台已一次性枚举应用并缓存图标，按下键时面板直接读缓存，不再遍历系统、不再逐条取图标（这是面板打开慢的根因）

### 3. 天气与 5 天预报

- 当前天气：温度（大字号）、天气现象、城市名
- 未来 5 天：星期、日期（月/日）、天气、最高/最低温，"今天"用强调色标出
- 数据来源 Open-Meteo，无需 API Key；当前天气与预报合并为一次请求，**一次取 15 天**
- **缓存机制**：每次请求成功，把当前天气 + 15 天预报（含每条的完整日期 `yyyy-MM-dd` 与获取时间戳）写入本地配置，旧数据直接覆盖
- **开机秒显**：桌面启动时**同步读出缓存即显示**，不等待网络；随后后台静默请求最新数据并刷新
- **按日期匹配**：缓存里的 15 天都带完整日期，开机时按日期筛出"今天及以后"的条目并重算星期——一周不开机后开机，显示的仍是**今天**对应的那条预报，日期与星期不会错位
- **刷新节奏**：时间每 30 秒、**天气每 10 分钟**
- **数据新鲜度提示只在 Web 后台**：桌面不显示"仅供参考"字样；后台天气面板会标注数据更新于多久之前（分钟/小时/天）
- **弱网/开机无网时的行为**：
  - 缓存 < 12 小时 → 秒显缓存，后台静默刷新
  - 缓存 > 1 天且**有网** → 不显示旧缓存，显示「获取中…」等新数据，避免误导
  - 缓存 > 1 天且**没网** → 显示缓存中按日期匹配的条目（桌面只显示天气本身，过期提示在后台）
  - 链路看似可用但请求失败（开机初期外网未通）→ 回退到按日期匹配的缓存
  - 请求失败按 10s → 20s → 40s → 60s → 60s 退避重试，最迟 1 分钟恢复；网络恢复时（`registerDefaultNetworkCallback`）立即刷新
- 已有天气数据时刷新不再把温度重置为「--°C / 获取中…」，避免每 10 分钟闪一下
- **日志与终端自动滚动**：系统日志、内核日志、终端输出在停在底部时自动跟随最新内容；手动上翻查看历史时自动暂停跟随并显示「↓ 回到底部」按钮，点击即回到底部继续跟随
- 天气卡整块**不参与焦点**，遥控器不会停在这上面，只作展示

### 4. 焦点与导航

- 选中态：完整闭合的圆角矩形描边——白色 4dp 内线 + 近黑 8dp 外轮廓（LayerDrawable 双层，亮壁纸和白色图标旁都清晰），四边等宽，顶部横线与左右、底部完全一致
- **位置固定**：5 个收藏位宽度和间距按可视区精确排布，整行恰好放下、滚动范围为 0，并拦截系统在焦点变化时的自动滚动——无论焦点移到哪个应用（包括最后一个），其他应用纹丝不动
- 焦点动画：仅选中项自身轻微放大上浮，不影响相邻项；焦点框完整留在自身布局边界内，不会被容器裁剪出"缺一边"的环
- 设置按钮：自绘药丸形（绘制半径恒为高度一半），聚焦时白底深字、形状不变，贴边放置也不会被裁出缺角
- 焦点记忆：打开应用再返回、后台改动后重载，都回到上次停留的应用
- 上键：跳到右上角「设置」按钮（该按钮可在后台隐藏，隐藏后上键不再跳转）
- 下键：呼出全部应用面板（需开关打开）
- 菜单键：临时显示后台地址与配对码，6 秒后自动收起
- 返回键：不退出桌面，保持在首页

### 5. 其他

- 壁纸全屏居中裁切
- 应用启动逻辑：优先普通 `LAUNCHER` 入口，取不到再回退 `LEANBACK` 入口
- 桌面元素尺寸按屏幕高度分档（≥700dp / ≥620dp / 更小），保证名称和图标都不被裁切

---

## 二、Web 管理后台

浏览器打开 `http://电视IP:8080`，首次访问需要输入电视上显示的 6 位配对码，之后令牌存在浏览器 `localStorage`。

| 页签 | 能做什么 |
|---|---|
| **应用管理** | ⓪ 每个应用有「**打开**」按钮，点击后远程拉起该应用到前台（含仅 TV 入口的应用，无需 root）；① 桌面 5 个应用：加入、移出、上移、下移；② 全部应用：搜索、加入桌面、隐藏/显示、**强制禁用/启用**（可逆，需 root）、卸载；③ 「允许遥控器呼出全部应用」开关；④「全部显示」一键取消所有隐藏。卸载后自动从桌面收藏位移除并从列表消失；禁用的应用从桌面隐藏但保留收藏位，启用后自动回到原位 |
| **应用审计** | 应用使用时长：今日/近 7 天汇总 + 逐日曲线（橙色=全部应用，点击应用切绿色单应用曲线）；**日期选择器**显示每天时长并可点选，**24 小时柱状图**显示所选日期"什么时间段观看的"；逐应用显示今日/7天/最近使用。双数据源：系统 UsageStats（含小时统计）+ 本地 30 秒采样兜底（Android 9 部分 ROM 重启清空系统统计时历史不丢） |
| **天气设置** | 当前天气与未来 15 天预览、数据新鲜度提示；按中文名搜索城市（支持县级市）并切换，桌面立即更新 |
| **实时日志** | 系统日志 `logcat`、内核日志 `dmesg`，**SSE 实时推送**（多标签页共享单个进程，不重复起 logcat），可清屏；页面关闭时自动断开流 |
| **远程指令与终端** | ① 常用指令：打开系统设置、返回桌面、刷新桌面；② 终端：**完整 root 权限（uid=0）**，等价于电视上 `adb shell` 里执行 `su`——可挂载重写系统分区、修改系统属性、增删应用、读写 `/data`；**会话持久化**（`cd`/`export`/`alias`/变量跨命令保留，提示符显示当前目录）；支持管道 `|`、重定向 `>`、`&&`、后台 `&` 等完整 shell 语法；内置 `help`；超时可调（默认 30 秒）；↑/↓ 历史命令；「重置会话」可清空持久状态 |
| **系统权限** | root 状态、是否系统应用、是否当前默认桌面、包名；「获取全部权限」「设为默认桌面」；「桌面常显后台地址与配对码」开关；「右上角显示设置按钮」开关 |
| **存储与文件** | ⓪ **后台在线应用**：实时统计有进程存活的第三方应用（10 秒轮询），可停止单个应用；可设置数量上限（默认关闭），超限且出现新应用时按最久未使用淘汰（白名单/前台/5 分钟内用过的不杀）；① 资源占用条；② **APK 安装**（安装完成后临时 APK 自动删除；服务启动时自动清理上次残留；也可手动点「清理临时安装包」）：可一次选择多个 APK，也可**把 APK 直接拖到安装卡片里的投放框**（或在本页按 Ctrl+V 粘贴）即自动上传安装，非 APK 文件自动忽略；**单个与多个、选择与拖拽粘贴完全同路**（同一队列、同一进度条）；上传并发、安装由服务端串行队列执行（避免 `pm install` 冲突），逐项显示进度条与百分比（上传 0→80% 为真实上传进度，排队 85%，安装 90% 显示条纹动画，完成 100%）；③ 目录浏览与跳转；④ 上传文件（选择 / 拖拽 / 页面内 Ctrl+V 粘贴）；⑤ 删除文件或文件夹（递归删除，带安全护栏）。桌面应用自身不支持在此安装（会中断安装队列） |

删除的安全护栏：拒绝删除 `/`、`/sdcard`、`/data` 等根目录与一级目录，拒绝删除本应用自身的数据目录；删除后会用文件系统真实状态复核，共享挂载或只读分区会明确提示原因。

**强制禁用（可逆）**：「应用管理 → 全部应用」里每个应用有「禁用/启用」按钮。禁用走 `pm disable-user --user 0`（需 root），应用立即从桌面和全部应用面板消失、无法启动，但**数据保留**，点「启用」（`pm enable`）随时恢复，桌面收藏位也会自动回到原位（禁用只隐藏，不清除收藏位）。服务端不信任命令回显，执行后用 `pm list packages -d` 复核真实状态；桌面自身不允许被禁用；未 root 时按钮会明确提示不可用，可改用「隐藏」。

鉴权：除 `/api/ping`、`/api/pair` 外，所有接口都要带请求头 `X-Token`。

---

## 三、系统集成

- **默认桌面**：Manifest 声明 `category.HOME`；已 root 且 `auto_set_home` 为真时，应用启动后自动把自己设为默认桌面（`cmd package set-home-activity`）
- **不修改系统壁纸**：开机时 SystemUI 显示用户自己的系统壁纸，桌面窗口起来后由主题 `windowBackground` 显示本桌面壁纸。不覆盖用户的系统壁纸——系统壁纸与桌面背景的裁剪策略不同（viewport 缩放 vs FIT_CENTER），非 16:9 屏幕上强行对齐反而会导致过渡错位
- **城市切换实时生效（两端同步）**：Web 后台切换天气城市后 → 立即通知桌面重新拉取（桌面同步更新，无需等下一个刷新周期或重启）→ 后台前端轮询直到返回的城市与所选城市一致后再渲染 → 服务端把新数据写回本地缓存，保证后台与桌面读到同一份数据，温度、天气现象、城市、预报完全一致

- **开机无缝过渡**：① 主题 `windowBackground` 设为壁纸（系统拉起 Activity 时会先用它画"启动窗口"，设成黑色就会出现"壁纸之后黑屏一段"）；② 窗口声明 `FLAG_SHOW_WALLPAPER`，窗口 surface 出现前系统壁纸继续垫底；③ 应用列表/图标/天气等耗时初始化移到首帧之后
- **启动提速（两段式加载）**：桌面行不再等"枚举全部应用（65 个包逐个查启动入口）"，而是先按配置里的收藏包名直接解析 5 个图标并渲染（实测首帧后 31ms 解析、61ms 出声），后台再全量枚举做校验与兜底；同时去掉内容层对同一张壁纸的二次解码，壁纸资源预裁为 16:9 的 1920×1080 JPEG（2.2MB PNG → 403KB）
- **开机自启**：接收 `BOOT_COMPLETED` / `LOCKED_BOOT_COMPLETED`，拉起桌面与后台服务
- **常驻服务**：`LocalServerService` 前台服务承载 HTTP 服务，端口 8080
- **root 增强**：静默卸载（`pm uninstall -k --user 0`）、批量授权运行时权限、读取内核日志、读写 `/sdcard` 与系统目录

---

## 四、快速开始

### 1. 拿到 APK

推送到 `main` 后由 GitHub Actions 自动编译，到 Actions 页面下载产物 `tvlauncher-apk`（含 debug 与 release）：

```bash
git clone <本仓库地址>
cd TVLauncher
git push origin main      # 触发 .github/workflows/build.yml
```

本地手动构建（非必须，需要 Android SDK 34 + JDK 17）：

```bash
gradle assembleDebug
```

### 2. 安装

```bash
adb connect 电视IP:5555           # 电视需开启网络调试
adb install -r app-debug.apk
```

也可以用 U 盘拷进去用电视上的文件管理器安装。

### 3. 设为默认桌面

- 已 root：装好后直接打开应用，会自动设为默认桌面
- 未 root：按 Home 键，在系统弹窗里选择「客厅桌面」并勾选"始终"

### 4. 配对后台

1. 电视桌面底部会显示「管理后台: http://<IP>:8080」和 6 位配对码；若后台关掉了常显，在电视上按**菜单键**临时唤出
2. 电脑/手机连同一个局域网，打开该地址
3. 输入配对码 → 配对成功后即可管理

### 5. 配置桌面

进入「应用管理」：把想放桌面的应用点「加入桌面」（最多 5 个，可上移下移），再按需要打开「允许遥控器呼出全部应用」。

---

## 五、后台接口一览

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/`、`/admin` | 管理后台页面 |
| GET | `/api/ping` | 存活探测，无需鉴权 |
| POST | `/api/pair` | 用 `{"code":"123456"}` 换 `token`，无需鉴权 |
| GET | `/api/apps` | 全部应用，含 `label/system/launchable/hidden/favorite`；缓存 15s，`?force=1` 跳过缓存（包变更广播会自动失效） |
| GET | `/api/config` | 当前配置（城市、经纬度、收藏、各开关） |
| POST | `/api/favorites` | `{"pkgs":[...]}` 设置桌面 5 个应用及顺序 |
| POST | `/api/allapps` | `{"enabled":true}` 是否允许呼出全部应用 |
| POST | `/api/admininfo` | `{"show":true}` 常显地址；`{"showSettings":false}` 隐藏设置按钮 |
| POST | `/api/hidden` | `{"pkg":"...","hide":true}` 隐藏/显示应用 |
| POST | `/api/disable` | `{"pkg":"...","disable":true}` 强制禁用/启用应用（可逆，需 root） |
| POST | `/api/unhideall` | 取消全部隐藏 |
| POST | `/api/order` | 旧版排序接口（`{"pkg":"...","dir":1}`），收藏模型下桌面顺序以 `/api/favorites` 为准 |
| GET | `/api/weather` | 当前天气 + `daily` 数组（15 天：weekday/date/desc/max/min）+ `cachedAt` / `cacheAgeHours` / `fromCache`（数据新鲜度）。缓存 10 分钟内直接读缓存；超时则请求新数据，请求失败时回退显示缓存 |
| GET | `/api/city/search?q=` | 城市名检索（返回候选与经纬度） |
| POST | `/api/city` | `{"city":"会昌县","lat":...,"lon":...}` 切换城市 |
| GET | `/api/logs?type=system\|kernel` | SSE 实时日志流（system=logcat / kernel=dmesg），多标签页共享单个进程 |
| GET | `/api/usage?days=7` | 使用时长：`granted/totalTodayMs/totalWeekMs/totalDaily[date,ms]/items[{pkg,label,todayMs,weekMs,lastUsedAt,daily}]`，数据来自系统 UsageStats，5 分钟缓存 |
| POST | `/api/open` | `{"pkg":"..."}` 远程打开应用到前台（LAUNCHER/LEANBACK 入口，无需 root；不可用包返回 400） |
| GET | `/api/running` | 后台在线第三方应用：`count/limit/limitEnabled/protected/items[{pkg,label,processes}]`；缓存 5s，`?force=1` 跳过 |
| POST | `/api/running/config` | `{"enabled":true,"max":8,"protected":[...]}` 设置数量上限与白名单（**默认关闭**） |
| POST | `/api/running/kill` | `{"pkg":"..."}` 手动停止某个后台应用 |
| GET | `/api/permissions` | root / 系统应用 / 默认桌面 / 包名 |
| GET | `/api/storage` | 内存与磁盘占用 |
| GET | `/api/files?path=/sdcard` | 目录列表（目录与文件分开返回） |
| POST | `/api/delete` | `{"path":"/sdcard/Download/x.apk"}` 删除文件或文件夹 |
| POST | `/api/upload?name=&path=` | 原始二进制上传到指定目录 |
| POST | `/api/install?name=` | 上传 APK 入安装队列，返回任务 `id`（**单个与多个共用此接口**） |
| POST | `/api/install/cleanup` | 手动清理残留的临时安装包，返回清理数量与释放空间 |
| GET | `/api/install/status` | 安装进度：`tasks[{id,name,status,result}]`、`root` |
| POST | `/api/shell` | `{"cmd":"...","timeout":30000}` 执行 root shell 命令，返回 `output/exit/timedOut/denied/cwd` |
| POST | `/api/shell/reset` | 重置终端会话（清空 cd/export 等持久状态） |
| POST | `/api/command` | `{"cmd":"open_settings\|home\|refresh\|uninstall\|set_default_home\|grant_all","pkg":"可选"}` |

---

## 六、配置项

存放于 `SharedPreferences` 文件 `launcher_config`：

| 键 | 类型 | 默认 | 含义 |
|---|---|---|---|
| `favorites` | string | 空 | 桌面 5 个应用包名，逗号分隔，顺序即桌面顺序 |
| `all_apps_enabled` | bool | false | 是否允许遥控器下键呼出全部应用 |
| `hidden_apps` | string set | 空 | 被隐藏的应用（桌面与全部应用面板都不出现） |
| `app_order` | string | 空 | 旧版全量排序（保留兼容） |
| `weather_city` / `weather_lat` / `weather_lon` | string / float | Hangzhou / 30.27 / 120.15 | 天气城市与坐标 |
| `show_admin_info` | bool | false | 桌面是否常显地址与配对码（关闭时按菜单键临时显示） |
| `show_settings_button` | bool | true | 右上角「设置」按钮是否显示 |
| `last_focused_pkg` | string | 空 | 上次焦点所在应用，用于恢复选中位置 |
| `pair_code` | string | 空 | 6 位配对码（首次启动生成） |
| `admin_token` | string | 空 | 后台访问令牌 |
| `wallpaper_mode` | string | default | 壁纸模式（预留） |
| `system_wallpaper_synced` | bool | false | **已废弃**，仅兼容旧配置数据，代码不再使用 |
| `auto_set_home` | bool | true | root 下是否自动设为默认桌面 |
| `running_limit_enabled` | bool | false | 是否启用后台应用数量上限（**默认关闭**：淘汰会中断应用） |
| `max_running_apps` | int | 8 | 后台在线应用上限（1~30） |
| `protected_apps` | string set | 空 | 永不淘汰的白名单包名 |

---

## 七、目录结构

```
TVLauncher/
├─ .github/workflows/build.yml          # CI：JDK17 + Gradle 8.7，编 debug/release 并上传产物
├─ app/
│  ├─ build.gradle.kts                  # compileSdk 34 / minSdk 24 / targetSdk 34，versionName 1.0
│  └─ src/main/
│     ├─ AndroidManifest.xml            # HOME category、BOOT_COMPLETED、前台服务、权限声明
│     ├─ java/com/yufanpin/tvlauncher/
│     │  ├─ LauncherApp.kt              # Application：初始化配置、root 下自动设默认桌面
│     │  ├─ MainActivity.kt             # 桌面 UI 全部逻辑（布局、焦点、天气卡、全部应用面板）
│     │  ├─ BootReceiver.kt             # 开机自启
│     │  ├─ PackageChangeReceiver.kt    # 安装/卸载广播 → 刷新桌面
│     │  ├─ data/
│     │  │  ├─ AppInfo.kt               # 应用模型（包名/名称/是否系统）
│     │  │  ├─ AppRepository.kt         # 应用列表、启动入口（LAUNCHER 优先，回退 LEANBACK）
│     │  │  ├─ ConfigStore.kt           # SharedPreferences 配置封装
│     │  │  └─ UsageStatsStore.kt       # 系统使用时长统计（今日/7天/逐日曲线）
│     │  ├─ server/
│     │  │  ├─ LocalHttpServer.kt       # 后台 HTTP 服务与全部 /api 路由
│     │  │  ├─ LocalServerService.kt    # 承载 HTTP 服务的前台服务
│     │  │  ├─ WebPage.kt               # 后台页面（HTML/CSS/JS 全部内联，无前端框架）
│     │  │  ├─ InstallQueue.kt          # APK 串行安装队列与临时文件清理
│     │  │  ├─ RunningApps.kt           # 后台在线应用统计与 LRU 淘汰
│     │  │  ├─ ShellRunner.kt           # 常驻 root shell 会话（终端）
│     │  │  ├─ RootHelper.kt            # su 调用、root 检测、批量授权
│     │  │  ├─ LogHub.kt                # 全局共享 logcat / dmesg 流（多订阅者复用）
│     │  │  └─ RefreshBus.kt            # 后台改动通知桌面刷新
│     │  └─ weather/
│     │     ├─ WeatherRepository.kt     # Open-Meteo 请求、天气代码转中文、15 天预报解析、本地缓存与按日期匹配
│     │     └─ CitySearch.kt            # 中文城市名检索
│     └─ res/
│        ├─ drawable-nodpi/wallpaper.png
│        ├─ mipmap/ic_launcher.xml
│        ├─ values/{strings,styles}.xml
│        └─ xml/network_security_config.xml
├─ tools/
│  ├─ check_webpage_js.py                # CI 前置：后台内联 JS 语法/元素/事件检查
│  └─ keep-alive.sh                      # adb 断线自动重连 + 端口转发守护
├─ AGENTS.md                             # 面向 AI agent 的开发指南
├─ docs/screenshots/                     # README 用的界面截图
│  ├─ desktop.jpg / focus-ring.png / settings-pill.png / all-apps.png
│  └─ admin-apps.png / admin-weather.png / admin-perms.png / admin-files.png
├─ build.gradle.kts / settings.gradle.kts / gradle.properties
└─ README.md
```

---

## 八、实现要点

- **零第三方 UI 库**：桌面与后台界面都不用 Compose、不用 Glide/Coil，布局全部代码构建，图标直接取 `PackageManager` 的 drawable
- **后台页面单文件**：`WebPage.kt` 里内联 HTML/CSS/JS，服务端只输出字符串，改动无需重新打包前端资源
- **玻璃质感**：把壁纸缩小到 1/24 再放大做模糊当作卡片底，叠加半透明遮罩与 1px 描边；位图 drawable 需屏蔽固有尺寸，否则会把 `WRAP_CONTENT` 的卡片撑到全屏
- **焦点策略**：应用项自身可聚焦；焦点框是 `LayerDrawable` 双层描边（外层近黑轮廓、内层白线，同圆角同心），挂在视图 `foreground` 上避免被图标覆盖；上下内边距预留了放大余量，保证焦点变换后的描边完整落在布局边界内，不会被滚动容器裁出"顶部缺线"；5 个收藏位的总宽按可视区精确计算，滚动范围为 0，并拦截系统焦点滚动（`requestRectangleOnScreen` / `arrowScroll`），位置完全固定
- **设置按钮**：自绘 `PillDrawable`（`drawRoundRect` 半径恒取高度一半，任何尺寸都是标准胶囊），并实现 `getOutline` 让系统高亮/阴影同样按药丸取形；贴边元素不做放大动画，避免右半圆被父容器裁掉
- **面板高度按"实测单元格高度 × 行数"计算**，避免末行被裁
- **删除复核**：删除后不信任命令回显，用 `test -e` 复核真实状态；共享挂载 / 只读分区会给出针对性提示

---

## 九、权限说明

| 权限 | 用途 |
|---|---|
| `INTERNET` / `ACCESS_NETWORK_STATE` / `ACCESS_WIFI_STATE` | 天气请求、取本机 IP、后台服务 |
| `QUERY_ALL_PACKAGES` | 枚举已安装应用（Android 11+ 必需） |
| `PACKAGE_USAGE_STATS`（特殊权限，非 manifest 声明） | 读取应用使用时长；root 下由 `appops set ... GET_USAGE_STATS allow` 自动授予，非 root 需用户手动开启 |
| `RECEIVE_BOOT_COMPLETED` | 开机自启 |
| `FOREGROUND_SERVICE` / `WAKE_LOCK` / `POST_NOTIFICATIONS` | 保活后台 HTTP 服务 |
| `READ_LOGS` | 读取 logcat（非 root 常被系统拒绝） |
| `READ/WRITE_EXTERNAL_STORAGE` | 文件浏览与上传 |
| （已移除 `SET_WALLPAPER`） | 旧版曾用它覆盖系统壁纸，现不再修改用户系统壁纸 |
| `CALL_PHONE`、`CAMERA`、`READ_CONTACTS`、定位等 | 仅用于「获取全部权限」时批量授予其他应用，本应用自身不使用 |

---

## 十、稳定性与安全

- **Web 后台 JS 语法检查**：后台页面是内联在 `WebPage.kt` 里的 JS，Kotlin 编译器不会校验其语法。CI 构建前运行 `tools/check_webpage_js.py`（语法 + 元素 ID + 事件函数 + 引号配对），避免"页面看起来正常但脚本整体不执行"的隐性故障
- **路径穿越防护**：删除接口拒绝含 `..` 的路径并校验规范化结果，防止 `rm -rf /sdcard/../system` 误删系统分区
- **HTTP 服务资源保护**：有界工作线程池（16）+ 30 秒读超时（防慢连接耗尽线程）；每个请求 finally 关闭 socket；SSE 日志流用独立线程池，不占满普通请求
- **日志流共享**：全局单个 logcat/dmesg 进程（`LogHub`），多标签页共享；最后一个订阅者离开即停止进程；页面关闭时前端主动断开 EventSource
- **终端保护**：stdout/stderr 分别限制 512KB/256KB，截断提示只一次；会话串行化，避免并发请求抢读同一 shell 导致输出错乱
- **天气请求单飞**：5 秒窗口内并发请求复用同一结果，避免切城市时打出十几个外网请求
- **任务记录回收**：安装任务保留 5 分钟后自动清理，避免内存无限增长
- **网络回调注销**：Activity 销毁时注销网络监听并守护 UI 访问，避免对已销毁 Activity 操作

## 十一、已知限制

- 端口固定 **8080**，不与其它服务冲突时才能正常启动
- **非 root** 时：内核日志不可用、卸载会弹系统确认、**强制禁用/启用应用不可用**（可改用「隐藏」）、`/sdcard` 之外的路径无法读写、无法静默设为默认桌面
- **Android 11+ 分区存储**：对 `/sdcard` 的任意写入依赖 root；无 root 时文件管理只对应用自身可访问目录有效
- **MuMu 等模拟器**：`Download / Pictures / Music / Movies / Screenshots / DCIM·Camera` 会被挂载成宿主共享目录，该驱动只允许删除文件与一级空目录，删除嵌套文件夹会返回 `Text file busy`；另外模拟器 `screencap` 常返回全黑，这是模拟器行为，真机不受影响
- 界面语言目前只有简体中文
- 天气依赖外网访问 `api.open-meteo.com`，断网时显示本地缓存（开机秒显），完全无缓存时才显示「天气暂不可用」

---

## 十二、安全建议

- 后台只应在**可信局域网**内使用：配对码 + 令牌等于设备的完整控制权（可卸载应用、删任意文件、执行 root 命令）
- 不要做公网端口映射或内网穿透暴露 8080
- 配对的令牌保存在浏览器本地，公共设备上用完建议清理浏览器数据
- root 设备上「存储与文件」的删除是不可恢复的，操作前确认路径

---

## 十三、常见问题

**Q：桌面看不到后台地址和配对码？**
后台默认不常显。在电视上按遥控器**菜单键**，会临时显示 6 秒；也可以在后台「系统权限」里打开「桌面常显后台地址与配对码」。

**Q：按 Home 键没反应 / 回到别的桌面？**
没有设为默认桌面。root 设备打开一次本应用会自动设置；否则按 Home 键在弹窗里选「客厅桌面」并勾选"始终"。

**Q：某个电视应用在桌面/全部应用里找不到？**
先看是否被「隐藏」，用后台的「全部显示」恢复；如果仍然没有，说明该应用没有可启动入口（纯服务/库），属于正常过滤。

**Q：按下键没有弹出全部应用？**
后台「应用管理 → 允许遥控器呼出全部应用」开关未打开。

**Q：天气一直是「获取中…」？**
设备需要能访问 `api.open-meteo.com`；企业路由/软路由做了 DNS 拦截时会失败。

**Q：删除文件夹提示"仍然存在"？**
多数是共享挂载或只读分区（模拟器共享目录、系统分区）。提示里会写明原因，换到普通存储目录再试。

**Q：后台打不开？**
确认电视与电脑在同一网段、端口 8080 没被占用（可看桌面底部地址是否正常显示）；部分路由开启了 AP 隔离会导致互相访问不到。

---

## 十四、数据来源与致谢

- 天气与城市检索数据来自 [Open-Meteo](https://open-meteo.com/)，免费且无需 API Key
- 应用图标取自系统 `PackageManager`，不内置任何第三方图标资源

## 十五、许可

仓库暂未附带 LICENSE 文件，默认保留所有权利。转载、二次分发或商用前请先与作者联系。
