# 方案提议：启动阶段显示「最近看电视时长」

> 状态：**待拍板**，尚未实现。写于 2026-12-16。
> 基于实测：targetSdk 34 / Android 12 设备上，冷启动 = ①系统 SplashScreen 纯色底（约 0.x 秒，App 代码无法放动态文本）→ ②`windowBackground` 壁纸 + MainActivity 首帧（实测 f2~f6 像素零差异）→ ③UI 内容。

---

## 先说结论：能，但**不能画在真正的"系统启动窗口"里**

两个硬约束（实测得出，不是推测）：

1. **Android 12+ 系统 SplashScreen 是纯色底**（当前未配置 `windowSplashScreen*`，实测 f1 帧就是纯深蓝）。这一帧由 system_server 画，**App 代码完全无法往里塞动态文本**——它只能显示静态的 `windowSplashScreenBackground`（颜色/drawable）和 `windowSplashScreenAnimatedIcon`（图标）。"时长"是运行时数据，启动时才算得出来，来不及变成静态资源。
2. **真正的壁纸窗口（`windowBackground`）也是静态 drawable**，同样不能动态写文本。

所以"在系统启动窗口上显示时长"**技术上做不到**。能做到的是下面两种"看起来像启动页"的效果。

---

## 三个可选方案

### 方案 A：桌面首帧显示时长条（推荐）

**做法**：不动启动窗口，在 `MainActivity.buildUI()` 的**首帧 UI** 里加一个"使用时长"小条目，位置在顶部信息栏（时钟/设置胶囊那一行）或天气卡下方。它随桌面一起出现——从用户视角，开机第一眼就能看到"今日已看 2小时13分"。

**数据来源**：`UsageStatsStore.query(context, 1)` 已有，冷启动热缓存约 8~35ms。

**关键实现约束**（保护现有首帧优化）：
- `queryUsageStats` 是同步 binder 调用，**必须放后台线程**，绝不能塞进 `onCreate` 或 `buildUI()` 的 UI 线程路径
- 首帧先显示占位（如 `今日 --小时--分` 或直接不显示该条目），`window.decorView.post { }` 里起线程查询，查回来 `handler.post` 更新 TextView
- 这样首帧时间不受影响（现有优化：桌面行 31ms 解析、61ms 出声）

**优点**：零额外等待、零新 Activity、不破坏现有启动速度；数据就是系统统计的真实时长。
**缺点**：不是"启动页"那种全屏仪式感，只是一个信息条目。

### 方案 B：自绘 SplashActivity（真正的"启动页"）

**做法**：新增 `SplashActivity` 作为 `MAIN/LAUNCHER` 入口，全屏显示壁纸（复用 `@drawable/wallpaper`）+ 居中的"今日使用时长 X小时Y分"，停留 1~2 秒（或点击跳过）后进入 `MainActivity`。

**必须处理的细节**：
- Android 12+ 的**系统 SplashScreen 仍会先出现**（纯色底那 0.x 秒无法消除，只能把 `windowSplashScreenBackground` 设成壁纸色/壁纸图来弱化）
- SplashActivity 自己的 `windowBackground` 也要设成同一张壁纸，否则从系统 Splash → SplashActivity 又会跳一次
- 时长查询同样放后台线程（但这里多 1~2 秒停留，时间充裕）
- 保留MainActivity的 HOME intent-filter；LAUNCHER 指向 SplashActivity

**优点**：真正的"启动页"，时长是全屏主角，仪式感强。
**缺点**：**人为增加 1~2 秒启动等待**（每次点图标都要等），与当前"首帧极速"的设计目标冲突；且系统 Splash 那一段纯色底依然在，无法做到真正从壁纸渐变。

### 方案 C：把时长画进 windowBackground（不可行，说明原因）

理论上可以在启动时用代码生成一张"壁纸+时长文字"的 Bitmap 设为 `windowBackground`——但：
- `windowBackground` 是在 Activity 创建**之前**由系统读取的，你的代码执行时它已经画完了
- 就算动态 `setWindowBackground` 也要等 Activity 起来，那时 splash 已经过去
- **结论：技术上不成立**，排除

---

## 数据口径：先确认"看电视时长"指什么

"最近看电视时长"有两种理解，请拍板：

| 口径 | 含义 | 数据来源 |
|---|---|---|
| **C1. 今日总使用时长**（推荐） | 今天所有应用前台时长之和（即已做的 `totalTodayMs`） | `UsageStatsStore.query(1).totalTodayMs` |
| **C2. 特定应用时长** | 只看某个/某类应用（如视频类：MiguTV、DIYP影音等）的时长 | 按包名过滤 `items`，需要你指定包名清单 |
| **C3. 本桌面使用时长** | 这个 Launcher 自己在前台的时长 | `items` 里 `pkg == 自身包名` 的那条 |

---

## 展示格式建议

- 简短：`今日已看 2小时13分` / `不足1分钟显示 48秒`
- 可选加一句：`近7天 15小时6分`
- 位置（方案 A）：顶部信息栏右侧、设置胶囊左边；或天气卡内温度下方小字

---

## 我的推荐

**方案 A + C1**：
- 不动启动窗口，把"今日已看 X小时Y分"加到桌面首帧的信息栏
- 用系统统计的今日总时长
- 后台线程查询，不破坏现有首帧速度
- 零额外等待、零新 Activity，风险最低

如果你要的是"开机仪式感的全屏启动页"，选方案 B，但要接受每次多等 1~2 秒。

---

## 需要你拍板

| # | 决策 | 推荐 |
|---|---|---|
| 1 | 方案 A / B | **A**（首帧信息条，不拖慢启动） |
| 2 | 时长口径 C1/C2/C3 | **C1**（今日总使用时长） |
| 3 | 显示位置 | 顶部信息栏（时钟那一行） |
| 4 | 是否显示近 7 天 | 可选，建议只显示今日，保持简洁 |

请回复选择（或"按推荐来"），我再实现。
