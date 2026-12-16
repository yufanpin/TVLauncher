# 方案提议：应用使用时长 + 后台在线应用管理

> 状态：**待拍板**，尚未实现。本文给出设计、取舍与需要你决定的选项。
> 写于 2026-12-16，基于当前仓库代码（Android 12 / root 可用 / 单进程架构）。

---

## 术语约定

先把「后台在线」这个词定清楚，否则后面全乱：

- **前台应用**：当前屏幕上正在显示的应用（`topResumedActivity`）。
- **后台在线应用**：**没有显示在屏幕上、但进程仍活着**的第三方应用。
  - 典型：按 Home 回到桌面后，刚才的视频 App 进程还在（为了续播）。
  - 不包括：系统常驻进程（system_server、SurfaceFlinger 等）、本桌面自身。
- **在线数** = 满足上述条件的**去重包名数量**（同一应用的多个进程只算 1 个）。

---

## 功能一：应用使用时长记录

### 1. 数据从哪来（关键决策点 A）

| 方案 | 原理 | 优点 | 缺点 | 结论 |
|---|---|---|---|---|
| **A. UsageStatsManager**（推荐） | 系统 API `queryUsageStats()`，直接返回每个包当天/当周的前台累计时长 | 系统级准确，开机以来一直统计；**用户切走应用、按 Home、被电话打断都能正确记**；不影响性能 | 需要 `PACKAGE_USAGE_STATS` 权限（root 下可用 `appops` 自动授予）；Android 上首次授权需用户手动，但本设备已 root | ✅ 采用 |
| B. 自己埋点（launchApp + onWindowFocusChanged） | 在桌面 `launchApp()` 记开始时间，回到桌面记结束 | 无需特殊权限 | **只能统计「从本桌面启动」的应用**，用户用遥控器 Home 键、其他入口启动的统计不到；拿不到真正的后台/前台切换 | ❌ 不采用（数据残缺） |
| C. 轮询 `dumpsys activity` | root 下解析 topResumedActivity | 无权限问题 | 每秒轮询极耗电、解析文本脆弱；进程被杀时会漏记 | ❌ 不采用 |

**推荐 A**，并在 `LauncherApp.onCreate` 里 root 下自动授权：
```bash
cmd appops set com.yufanpin.tvlauncher GET_USAGE_STATS allow
```
未 root 时降级为 B（只在自身埋点），界面标注「统计可能不完整」。

### 2. 数据模型

新增 `data/UsageStatsStore.kt`（遵循现有 ConfigStore 单例风格）：

```kotlin
data class AppUsage(
    val pkg: String,
    val label: String,        // 从 AppRepository 查，缓存一份避免频繁 IPC
    val todayMs: Long,        // 今日前台时长
    val weekMs: Long,         // 近 7 天
    val lastUsedAt: Long      // 最后一次进入前台
)
```

**存储**：不写数据库（保持项目零依赖风格），用 SharedPreferences 存 JSON 数组：
- 键 `usage_cache`，值为 `JSONArray` 字符串
- 每次采集覆盖写入；历史按需保留（见决策点 B）

**注意**：UsageStatsManager 本身就是系统持久统计，**我们不需要自己累加秒数**——每次查询直接问系统「今天用了多久」，天然不怕进程被杀、不怕漏记。这是选 A 的最大好处。

### 3. 采集时机

- `LocalServerService` 里起一个 daemon 线程，**每 5 分钟**查询一次并写入缓存（耗电可忽略）。
- `/api/usage` 被调用时：若缓存 < 5 分钟直接返回缓存；否则**实时查一次**（用户打开后台时看到的是最新数据）。
- 桌面端不展示使用时长（保持桌面简洁），只 Web 后台展示。

### 4. 新增接口

| 方法 | 路径 | 返回 |
|---|---|---|
| GET | `/api/usage?range=today\|week` | `{ok, granted:Boolean, items:[{pkg,label,todayMs,weekMs,lastUsedAt}], updatedAt}` |

`granted=false` 时前端展示「未获得使用统计权限，数据不可用」而不是空白。

### 5. Web UI

在「应用管理」tab 顶部加一个折叠区「使用时长」：
- 表格：应用名 / 今日时长 / 7 天时长 / 最近使用
- 按今日时长降序，默认显示前 20，可搜索
- 时长格式：`2小时13分` / `48秒`

改动落点：`WebPage.kt` 的 `renderApps()` 前插入 `loadUsage()` + 一个 `<div id="usageBox">`。

---

## 功能二：Web 后台显示「后台在线应用数」

### 1. 怎么算「在线」（关键决策点 C）

| 口径 | 实现 | 严格程度 |
|---|---|---|
| C1. 有任意进程（推荐） | root 下 `ps -A`，取进程名 → 映射包名，排除系统 UID(<10000) 与自身 | 宽松：视频 App 播完退到后台也算 |
| C2. 有活跃 Activity/Service | `dumpsys activity processes` 解析，只看有 `Activities`/`Services` 记录的 | 严格：纯缓存进程不算 |
| C3. 有可见窗口 | `dumpsys window` 只看有窗口的 | 最严格：基本等于前台 |

**推荐 C1**，因为「后台在线」的直觉就是「进程还活着占着内存」。

实现细节：
- root 下 `ps -A -o PID,USER,NAME` 一次拿到全部进程。
- UID < 10000 的是系统进程，排除；`com.yufanpin.tvlauncher` 排除。
- 进程名 → 包名：多数情况进程名就是包名或 `包名:后缀`，去掉 `:xxx` 即可；少数自定义进程名映射不到，归入「其他」。
- 去重后计数。

### 2. 展示

在「存储与文件」tab 的资源占用条下面加一行：
```
后台在线应用：12 个   [查看详情 ▾]
```
点开列出：包名 / 应用名 / 进程数 / 内存占用（可选，`dumpsys meminfo` 逐个查太慢，建议不查）。

新增接口：
| GET | `/api/running` | `{count, items:[{pkg,label,processes}], updatedAt}` |

前端每 10 秒轮询一次（只在「存储与文件」tab 可见时轮询，切走就停）。

---

## 功能三：限制后台在线应用数量（关键决策点 D）

这是**有副作用**的功能，必须你拍板才能做。先说清楚后果：

> 杀掉后台应用进程 = 应用被强制停止，正在播放的视频会中断、未保存的表单会丢失、游戏进度可能丢失。Android 系统自己也会在内存不足时做类似的事（LMK），但我们主动做会更频繁、更可预期。

### 方案设计（推荐：软限制 + LRU 淘汰 + 白名单）

**触发时机**：只在「有新的第三方应用进入前台」时检查（用 UsageStatsManager 的 `lastUsedAt` 变化检测，或 `AccessibilityService` 监听窗口变化）。
> 不在定时循环里检查——否则用户什么都没干，后台应用被 periodic 杀掉，体验很怪。

**超限策略**（三种，选一个）：

| 选项 | 行为 | 优点 | 缺点 |
|---|---|---|---|
| **D1. 只告警不干预**（最保守） | 超过阈值时在 Web 后台显示红色告警，不杀任何进程 | 零副作用，纯监控 | 达不到「限制」的效果 |
| **D2. LRU 淘汰**（推荐） | 超过 N 个时，杀掉**最久未使用**的后台应用，直到降到 N。用 `am force-stop <pkg>` | 符合直觉，保留最近用的 | 会中断被杀应用 |
| **D3. 拒绝新应用启动** | 超过 N 时，桌面阻止启动新应用并提示 | 不杀已有应用 | 需要拦截所有启动入口（含 Home 键、其他 App 拉起），**实际上做不到**，不可靠 |

**推荐 D2**，配套保护：
- **白名单**：桌面自身、系统应用、用户手动加入白名单的包（新增 ConfigStore `protected_apps`）。
- **保护「当前前台应用」**：永远不杀正在显示的那个。
- **冷却期**：刚进入前台的应用 5 分钟内不被淘汰。
- **可开关**：默认**关闭**，用户/后台手动开启后才生效（避免装完就杀应用引发困惑）。
- **阈值可配**：`max_running_apps`，默认 8，范围 1–30。

**配置项**（ConfigStore 新增）：
| 键 | 类型 | 默认 | 含义 |
|---|---|---|---|
| `usage_enabled` | bool | true | 是否统计使用时长 |
| `usage_retention_days` | int | 30 | 历史保留天数（见决策点 B） |
| `running_limit_enabled` | bool | false | 是否启用后台进程数限制（默认关） |
| `max_running_apps` | int | 8 | 后台在线应用上限 |
| `protected_apps` | string set | 空 | 永不淘汰的白名单 |

**新增接口**：
| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/running/config` | 读限制配置 |
| POST | `/api/running/config` | `{enabled,max,protected:[...]}` 写配置 |
| POST | `/api/running/kill` | `{"pkg":"..."}` 手动杀某个后台应用（立即生效） |

---

## 需要你拍板的 5 件事

| # | 决策点 | 我的推荐 | 备选 |
|---|---|---|---|
| **A** | 使用时长数据源 | UsageStatsManager（root 自动授权，数据最全） | 自己埋点（数据残缺但零权限） |
| **B** | 历史保留多久 | 只保留「今日 + 近 7 天」聚合值（够用、零膨胀） | 保留每日明细 30/90 天（能画图，但实现和存储复杂） |
| **C** | 「后台在线」口径 | 有进程就算（宽松，符合直觉） | 有活跃 Activity/Service 才算（严格） |
| **D** | 超限怎么办 | **默认关闭开关**；开启后 LRU 淘汰最久未用的，带白名单+5分钟冷却 | 只告警不杀 / 其他 |
| **E** | 上限默认值 | 8 个（电视场景通常 3–6 个够用） | 你定个数 |

---

## 风险与边界

1. **权限授予**：`cmd appops set ... GET_USAGE_STATS allow` 在部分 ROM 上可能失败，需实测；失败时前端明确提示「数据不可用」。
2. **进程名到包名映射**：自定义进程名的应用可能映射失败，显示为「未知进程」，不影响计数。
3. **UsageStats 延迟**：系统统计有秒级延迟，`lastUsedAt` 变化检测淘汰时机可能有 1–5 秒误差，可接受。
4. **杀进程的副作用**：D2 一定会中断被杀应用；必须默认关闭 + 白名单 + 冷却期，且在 README 明确警告。
5. **性能**：`ps -A` 与 `queryUsageStats` 都很轻（毫秒级），定时 5 分钟一次无压力；不要做每秒轮询。
6. **不新增第三方依赖**：全部用系统 API + root 命令，保持项目零依赖风格。

---

## 实施顺序（拍板后）

1. `UsageStatsStore.kt` + appops 自动授权 + `/api/usage` + Web 使用时长表
2. `/api/running` + Web 在线数展示（只读，零副作用）
3. 限制功能（写配置 + LRU 淘汰 + 白名单），**默认关闭**，充分测试后再考虑默认开启
4. 更新 README / AGENTS.md / 冒烟脚本

---

**请回复：A/B/C/D/E 各选什么（或直接说「按推荐来」），我再开始实现。**
