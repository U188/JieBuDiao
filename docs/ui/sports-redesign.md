# 赛事体验重做（Android / Compose）方向与验收要点

> 面向客户的主任务：快速找到比赛 → 看清双方与比分/开赛状态 → 进入比赛详情或按线路契约播放。
> 平台约定：Android 返回栏、Material 语义与 `48dp` 最小触控、`sp` 字体缩放；仅借鉴 Apple HIG 的层级、对比、语义色、 Reduce Motion 与内容/功能分层原则（`accessibility.md › Vision/Mobility`、`layout.md › Visual hierarchy/Adaptability`、`typography.md › Ensuring legibility/Supporting Dynamic Type`、`color.md › Best practices/Inclusive color`、`buttons.md › Best practices/Style`、`motion.md › Best practices/Providing feedback`）。不使用 iOS 导航或玻璃内容卡。

## 组件与线框

### IA v2（本轮确认，覆盖下文旧版首页/联赛辅助区描述）

> **最新收尾规则（优先于本文及旧方案）：**排名与资讯不得作为独立列表页入口；它们只在当前联赛首页用两个收纳区原地展示。“更多/收起”仅展开/折叠当前区，不导航。排名默认 3 行、资讯默认 2 条，展开显示该联赛所有已加载真实内容；NBA 只有真实东/西分组时**默认**按比例并排缩入一页、随页面上下滑动（不横滑、不依赖点击“更多”）。完整赛程入口可进入 matches，单条新闻可打开真实文章详情。下文排名/资讯独立 section 导航和完整列表页方案均已被此规则覆盖。

- `sports` 直接展示插件联赛的首个独立赛程上下文：优先最小 `sort`，均缺省则采用返回顺序；没有联赛保留加载/安装/空/错态，不混合来源。
- 顶部左侧“赛事”、右侧联赛导航必须在同一行。右侧只有一个单行横滑视口，前四项自然占据视口，后续继续在同一条导航滑动；稳定 key 为 `pluginId + leagueId`，当前项自动可见，触控至少 48dp。窄窗/大字只调整 sp 字号、留白和高度，绝不换行或网格化。
- 联赛 tab 在首页原地切换；完整赛程入口可进入 `matches`。排名/资讯仅在当前首页收纳区展示，更多/收起原地工作；单条资讯详情仍可打开。
- Hero 与轻量赛程行只用当前来源、当前联赛真实比赛；保留 Pager、按压、Reduce Motion、真实详情/播放回调和缺失数据降级。移除首页常驻状态筛选、全部联赛、关注重复列表、来源大标题、联赛大标题、排名/资讯辅助长区及“联赛速览”chips；刷新、旧内容、进度与离线/错误反馈保留。
- 排名只加载当前联赛真实 standings。NBA 仅凭真实东/西 group 名识别并横向双列对比，无法识别保持通用分组；320dp/大字体保留双列并整体横滑，不猜球队归属、不裁数据。球队跳转要求真实 id 与能力。资讯有真实 cover 才占图像空间。
- 保留缓存、提醒、Dock/glyph 与真实业务回调；赛事插件可按 `docs/plugins/sports-plugin-authoring.md` 扩展回放、球队和球员能力。沿用 `SportsPageContainer` 单次顶部 inset、`sportsContentPadding` 与 mini-player/Dock 底部预留，刷新不重播整页动画。
- 今日赛程首页默认只露出 3 条，超过部分在赛程区域内上下滑动；排名摘要的球队行在插件返回真实 `team.id` 且声明 `team` 能力时可直接进入球队详情，不能猜 ID。
- 验证范围：静态调用/路由/预览核对与 `git diff --check`；本轮不执行 Gradle、安装、root 或提交。320dp / 390dp / 宽窗 / fontScale 2.0 真机与预览渲染留待构建环境验证。

- 内容层统一 `surface`/`card` 实色或近实色表面 + `1dp cardBorder`，圆角 14–16dp；不套 `dsCard` 虚线，不做玻璃卡。每屏仅主 CTA 使用 `accent`，直播状态用 `danger` + 明确“直播中”文字/圆点，不仅靠颜色。
- 展示层字体破例使用 `FontFamily.Serif`（与 `NovelRedesign` / `MusicHomeTabs` 已有的系统衬线一致，不新增字体依赖）：页标题 34sp、联赛 tab 11sp（靠右、紧凑字距）、分区标题 20sp、Hero 比分/对阵 30–32sp、赛程对阵 15sp、排名数值 13sp、资讯标题 18sp；密集辅助信息、状态与联赛描边标沿用系统无衬线 11–14sp。比分与数值统一 `tnum`，保留系统 `fontScale`，大字体下横向比分布局切换为双行球队 + 对齐比分。
- 队徽/头像/封面/联赛图标均用 Coil `AsyncImage`；空 URL 或加载失败下方保留中性首字/矢量占位。没有封面时不预留封面空洞。

### 首页（有 Dock）

```text
┌────────────────────────────────────────┐
│ 赛事(28sp)               [刷新48] [提醒48] │  单行；加载禁重复刷新+进度条
├────────────────────────────────────────┤
│ 状态筛选 chips: 全部 直播 待赛 完场 关注  │  横向/换行本地筛选
│ 联赛 chips: 全部联赛 [英超 ✓] [NBA] ...  │  key=pluginId+leagueId
│ [已选联赛：进入联赛详情]        [清除筛选] │  保留联赛详情入口
│ ┌────────────────────────────────────┐ │
│ │ 直播中·联赛              1 / 5  ‹ › │ │  HorizontalPager：手动+6s自动
│ │   (队徽) 主队   2 : 1   客队 (队徽) │ │  直播优先；无直播=赛程/回放不伪称LIVE
│ │            [ 看直播 / 查看比赛 ]     │ │  CTA只进 onOpenMatch 详情契约
│ └────────────────────────────────────┘ │
│ 各来源离线/错误提示每源至多1条（紧凑+重试）│
│ 赛程                         [日期分组] │
│  今天 · 12月24日 · N场                   │
│  ┌────────────────────────────────────┐ │
│  │ 联赛/轮次              直播中·68'   │ │  每场独立 Lazy item + 稳定key
│  │ [徽] 主队 A                   2   │ │
│  │ [徽] 客队 B                   1   │ │  时间无效显示“待定”，0不转1970
│  │ 19:30 · 阶段 · 来源名称            │ │
│  └────────────────────────────────────┘ │
│ 时间待定                                │
│ 辅助数据 [排名 | 资讯]（赛程之后、懒加载） │
└────────────────────────────────────────┘
```

- 分组：本地日历日升序，无效 `kickoffMs<=0` 归入末尾“时间待定”；同日内 `live` 优先再按开赛时间排序。
- 状态枚举依据 `PluginSports.parseMatch`：`scheduled/live/finished/postponed/cancelled`，其余 `unknown` 中性显示“状态待定”，不直出未知代码。
- 本地筛选只用内存 `sources`；全部/清除筛选可恢复，空结果提供“清除全部”与“仅切换状态/联赛”两个出口，不发远端日期查询。
- 排名/资讯放入赛程后的可切换辅助区（排名预览限前 6 行，完整表进联赛）；来源离线/错误按来源各提示至多一次，不重复刷板块头。
- 新增纯函数/格式化模块 `SportsFormatters.kt`（`SportsLeagueKey`、`sportsStatusLabel`、`sportsScorePair`、`sportsCleanNote`、`buildSportsScheduleEntries`、结构化 `periodScores`/`stats` 解析），赛程卡与焦点卡位于 `SportsMatchCard.kt`，通用表面/筛选/空态/图片占位位于 `SportsUiComponents.kt`，动效位于 `SportsMotion.kt`；路由文件保留有状态 wrapper，纯内容拆为 `SportsHomeContent` / `SportsLeagueContent` / `SportsMatchDetailContent` / `SportsTeamContent` / `SportsPlayerContent` / `SportsNewsContent` 供预览直接渲染。

### 联赛 / 排名与比赛详情（无 Dock）

```text
联赛页： [← 返回(≥48dp)]
        [联赛图标] 联赛全名 / 简称        + 来源显示名（不裸 pluginId）
        [赛程 | 排名 | 球队 | 资讯] ScrollableTabRow（只显示 league.tabs）
        内容 alpha 240ms 过渡（仅切 tab 触发；LazyColumn items 独立 key）
        - 赛程：复用 SportsMatchCard
        - 排名：横向滚动表格，固定 排名 + 球队 列，列宽/align/width 与表头一致，tnum，缺值“—”
        - 球队：队徽 + 队名 + record/rank；资讯：封面(有才显示) + 标题 + 摘要 + 来源/时间

详情页： [← 返回] 联赛名 · 状态
        ┌────────────────────────────────────┐
        │       状态胶囊 / 轮次               │
        │  [主队logo] 队名    2 : 1   队名 [客队logo] │  无比分用真实时间或 VS，不补 0
        │       period · venue · round · note  │  有值才渲染，FlowRow 防溢出
        └────────────────────────────────────┘
        [关注主队][关注客队]（FlowRow、48dp；toggle + rescheduleStored + 状态反馈）
        播放线路（仅 canPlay && lines.isNotEmpty）：
          每行：播放图标 + line.name + 中文类型(直播/回放) + quality(有才显示) + “播放”
          不可播：区分未开赛/无信号/无回放/来源不支持播放 + “刷新线路”
        阶段比分（解析 label/home/away 等字段成对齐表，不 dump JSONObject）
        统计（解析 label/value 或 home/away 等原始字段成对齐行） / 阵容 / 相关资讯 / SportsBlocksContent
```

## 动效契约（全部读取 `LocalReduceMotion` 与 `Motion`）

- 卡片按压：`Motion.QUICK`(120ms) 内 `scale 1→0.985` + 原生 ripple；Reduce Motion 关闭缩放（duration 0），仅保留 ripple。
- Pager：`HorizontalPager` 自带手势分页，外层 `pointerInput` 只在 `PointerEventPass.Initial` 观察按下状态、从不消费事件，不拦截竖向滚动；页内交叉透明度（最低 0.84）+ 短距离偏移（≤8dp），自动切换 `tween(Motion.MEDIUM, ContinuityEase)`。Reduce Motion 下 alpha 固定 1、偏移为 0 并取消自动轮播（手动分页与 ‹ › 按钮仍可用）。
- 自动轮播条件：页数 >1、非 Reduce Motion、非 TV、应用 RESUMED、非触摸/拖动；触摸结束 4 秒宽限后恢复，每 6 秒切换一页；`key = "$pluginId:${match.id}"` 保证刷新后当前页按 key 保持，不自动点击。
- chips：背景/描边/文字色 `Motion.LONG - 40`(280ms) 过渡 + `✓` 选中图标 + `selected` 语义；Reduce Motion 降为 `Motion.REDUCED_FADE`(150ms) 淡变。
- 分区切换：仅 `activeTab` 改变触发 240ms alpha 淡入（Reduce Motion 150ms），首次组合即为不透明 1f；数据刷新不重播入场，Lazy key 稳定；切换 tab 时列表回到顶部 `scrollToItem(0)`。
- 关注/刷新：关注色与图标即时反馈并给短文案确认；刷新按钮内进度指示 + 顶部进度条。无多个无限呼吸动画、无音效。

## 安全区与边界

- 顶部安全区：`RootScreen` 开启 edge-to-edge 且 `NavHost` 未统一加 `statusBarsPadding`（同 `HomeScreen`），因此统一由 `SportsPageContainer` 每页调用一次 `statusBarsPadding()`，不重复叠加。
- 首页底部 = `rootBottomInset()`（内部已含导航栏 + Dock / rail 分支）+ 16dp；若 Root 768–802 对应的全局音乐/有声 mini bar 可见，wrapper 计算再加 68dp 预留（纯内容通过 `extraBottom: Dp` 参数接收，预览不访问 `IdjApp`），使最后内容可滚出其上方。
- 联赛/比赛/球队/球员/资讯详情均无 Dock（`aboveDock = false`）：`navigationBars` 底 inset + 16dp，mini bar 存在时再加 68dp。
- 宽窗正文 `widthIn(max = 860.dp)` 居中（与布局安全约定一致）；320dp 与 `fontScale=2.0` 下关键 CTA 与返回/图标按钮均 `>= 48dp`，`fontScale >= 1.4f` 或窄宽下焦点卡/比分板自动切为双行球队 + 对齐比分，复杂元信息与关注按钮走 `FlowRow`；积分榜表头与数据行共享同一组 `Dp` 列宽置于固定宽 `Column` 横向滚动，队名换行不错位列。

## 数据降级与不变契约

- 不伪造后端数据；如插件具备真实能力，可通过 `PluginSports` typed API 扩展回放、球队、球员和详情数据。
- 保留公开入口与回调参数：
  - `SportsHomeStateScreen(onInstall, onOpenLeague, onOpenMatch, onOpenNews)`；`onOpenMatch` 不进播放。
  - `SportsStateDestinationScreen(pluginId, leagueId, matchId, onBack, onPlayLine, onOpenMatch, onOpenTeam, onOpenPlayer, onOpenNews)`；`onPlayLine(pluginId, match.id, line.id)` 仅可播线路触发。
  - `SportsTeamScreen`、`SportsPlayerScreen`、`SportsNewsScreen` 签名不变；关注沿用 `SportsFollowStore.toggle`，详情关注后调用 `SportsReminderScheduler.rescheduleStored()`。
- 后端限制：首页 `SportsHomeSource` 没有来源异常之外的聚合联赛状态字段；`loadLeague` 顶层异常时 VM 仅保留 `matches.loading`，UI 无法在无状态字段时区分该挂起原因，只能忠实显示加载态。`SportsBlocksContent` 保持原协议渲染器不动。

## 预览与静态验收

- `SportsPreviews.kt` 全部通过纯展示 composable + 文件注释显式声明“仅预览内存 fixture”（不访问 `IdjApp`、无网络/缓存写入）覆盖：浅/深色首页、有旧数据刷新、筛选空态、未安装插件、宽屏与联赛排名/大字体、直播详情/大字体详情/无信号待赛详情、球队/球员/资讯，以及 320dp、`fontScale=2.0` 预览参数；`PreviewShell` 同时包裹 `IdjTheme(dark=...)`、`LocalLayoutMetrics` 与 `LocalReduceMotion`。
- 无连接设备、不运行 Gradle/安装/重启/下载；视觉真机与 Android Studio 预览渲染留给构建环境。已执行的验证：
  1. 使用缓存的 `kotlin-compiler-embeddable:2.4.10` + `kotlin-compose-compiler-plugin-embeddable:2.4.10` 与现有 `build/tmp/kotlin-classes` 及 Compose/material3/Coil 缓存 jar 对 7 个 Kotlin 文件做独立编译（`-Xfriend-paths` 保持同模块 internal 可见性，输出在 `/tmp/sports-kc`，不写入仓库、不启动 Gradle）；
  2. `git diff --check`、公开入口签名与受限文件 diff 核对、禁止项（`dsCard`、裸 `line.kind` 文案、`periodScores.toString()`）检索。
