# Android 赛事 IA v2 实施方案

> 状态：历史方案，排名/资讯独立列表页面已被最新产品规则覆盖。当前工作区已有赛事 UI 重构、刷新/缓存与显式提醒的未提交实现；不得覆盖或回滚已有改动。
>
> **最新规则（优先级最高）：排名与资讯不得独立列表页面，必须在当前联赛首页分别以收纳层原地展示；默认排名 3 行、资讯 2 条，更多/收起不导航，展开呈现全部已加载内容。每个 `pluginId + leagueId` 面板独立加载缓存和真实 standings/news；资讯只接收当前 leagueId 或 null 来源通用条目，不按标题猜归属。NBA 保留真实东/西并排。完整赛程可进入 matches，单条新闻详情可保留真实回调。以下独立 standings/news 页面或导航方案均属过时内容，不再执行。**
>
> 核心目标：用户进入“赛事”后，立即来到插件提供的默认联赛赛程；顶部联赛导航固定在标题右侧的**单行横滑带**；首页按信息看板顺序展示今日赛程、排名收纳层和资讯收纳层，排名/资讯默认紧凑，点击“更多”在当前页原地展开。完整赛程仍可进入 matches；NBA 排名展开后仍按真实东、西部并排比较。

## 1. 已确认的产品决策

1. **默认联赛不是固定 NBA，也不展示“全部联赛”。**默认选择插件返回的第一个独立联赛；实现排序时，若有可用的非空 `sort`，按 `sort` 升序，再以原返回顺序稳定打破平局；没有 `sort` 的项仍按其原返回顺序排列在有排序项后。若产品/解析契约已有一致的排序规则，沿用其规则，不新造固定联赛表。
2. **顶部是一个水平标题行。**“赛事”在左侧，真实联赛 tab 在右侧，同一条横向滚动轨道；手机也保持单行，不换成两行或两列。首屏自然显示前几项，后续同轨道横滑。当前选择自动保持可见。没有“全部联赛”tab。
3. **每个联赛是一个独立上下文。**当前选择 `pluginId + leagueId`，当前页只呈现该联赛数据，不混入所有来源/联赛的赛程、排名或资讯。
4. **排名、资讯不再分属独立列表页面。**它们留在当前联赛首页的收纳层，默认展示摘要，点击“更多”原地展开、点击“收起”折叠；不导航到排名/资讯列表。完整赛程仍可由“更多赛程”进入独立 matches 页面，单条资讯详情可按真实 id 打开。
5. **Hero 是当前联赛的今日焦点赛程。**直播优先；没有直播时使用本联赛的真实待赛/回放候选；不能借其他联赛比赛填空或把待赛说成直播。
6. **NBA 排名保留东、西部横向并列对比布局。**顶部联赛导航的单行要求与排名布局是两项不同规则。其它联赛保持真实分组/通用排名，不冒充东、西部。
7. **屏幕变窄或字号变大时调整字号和可用空间，但联赛导航本身保持单行横滑。**它不换成网格、不拆成两列；不可通过把文字缩得不可读来硬塞更多联赛。
8. 本轮主要范围是 IA、route、导航、首页删减和排名并排容器；维持既有配色、比赛卡数据约束、刷新/缓存、主动提醒与 Dock 实现。未明确列出的行为不扩展。

## 2. 现有接缝与实现位置

| 关注点 | 现有位置 | 实施边界 |
|---|---|---|
| 赛事 root 入口与导航 | `android/app/src/main/java/com/iduanju/jiebudiao/ui/RootScreen.kt` | 赛事 tab 仍是主壳 tab；允许增加/调整联赛 section 路由接线，不重做 Dock。 |
| 当前赛事首页 | `android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsHomeStateScreen.kt` | 默认联赛选择、右侧 tab rail、当前联赛今日赛程 Hero/列表、空错态。 |
| 联赛/比赛内容 | `android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsExtendedScreens.kt` | 当前联赛赛程、排名、资讯 section 的独立路由内容；保留比赛、球队、球员、资讯和提醒的已有回调/行为。 |
| 路由生成 | `android/app/src/main/java/com/iduanju/jiebudiao/ui/Routes.kt` | route 参数使用 URI 编码；section key 使用稳定英文值。 |
| 首页/详情数据状态 | `android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsState.kt` | `SportsHomeSource` 与 `SportsLeagueState` 已按 pluginId/leagueId 提供数据；本轮尽量复用，不造数据 API。 |
| 赛事数据模型 | `android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginSports.kt` | tabs、比分、队徽、开赛时间、排名列和资讯均按可空/来源能力处理。 |
| 设计意图与原型说明 | `docs/ui/sports-redesign.md` | 保留现有内容；本文作为 v2 的执行规格。 |

### 推荐 route 形状

当前 route 已有：

```text
sports
sports/league/{pluginId}/{leagueId}
sports/match/{pluginId}/{matchId}?leagueId=...
sports/team/{pluginId}/{teamId}?leagueId=...
sports/player/{pluginId}/{playerId}?teamId=...&leagueId=...
sports/news/{pluginId}/{newsId}?leagueId=...
```

实施后，联赛功能页使用同一个联赛路径并显式带 section：

```text
sports/league/{pluginId}/{leagueId}?section=matches
sports/league/{pluginId}/{leagueId}?section=standings
sports/league/{pluginId}/{leagueId}?section=news
sports/league/{pluginId}/{leagueId}?section=teams
```

- 新增 section 参数设 `nullable/defaultValue`，深链兼容旧的无 query 路由。
- `matches` 为缺省 section；route 构造器应只序列化允许值。
- 菜单/tab 点击真实导航到对应 section route；返回行为、保留每个联赛/section 状态遵循 Navigation 当前 save/restore 语义。
- 当前 UI wrapper 的公开播放/匹配/球队/球员/资讯回调签名保持不变。
- 不新增或变更插件/网络/API 契约。

## 3. 首页和联赛导航

### 3.1 数据准备与默认联赛

从 `SportsHomeState.sources` 中按来源返回顺序合并 `source.leagues.data`，每项持有：

```text
LeagueTabItem(pluginId, sourceDisplayName, league)
stableKey = SportsLeagueKey(pluginId, league.id)
```

排序规则：

1. 只显示实际返回的联赛；不硬编码 NBA/CBA/英超/欧冠。
2. 有 `sort` 的联赛先按数字升序；无 `sort` 或 null 按原来源/数组顺序稳定显示。不要用 locale 对联赛名排序替代插件排序。
3. 默认 key：当前有效的 `savedSelection`；没有保存时取排序后的第一个 key。
4. 若所选联赛在刷新后消失，回退到新的默认 key；空列表回到现有无插件/无赛程空态。
5. 同名联赛来自不同 plugin 时是两项，不能按名字去重；显示名称可包含可读的来源辅助提示，但不重复堆大标题。
6. 持久选择是偏好，不是数据：可考虑 `rememberSaveable`；不要在预览 fixture 或状态模型里写死 NBA。

### 3.2 顶部单行横向 tab rail

```text
┌───────────────────────────────────────┐
│ 赛事                     NBA CBA 英超… │
│                          ───           │
└───────────────────────────────────────┘
```

- 同一行：左侧标题；右侧 `weight(1f)`、水平滚动 tab 区；标题与 tab 不上下叠放。
- 无“全部联赛”项。默认选择是真实联赛项。
- 前几个真实 tab 根据可用空间自然可见；其余同一条水平滚动带中可达。不要实现“锁死四个 + 第二条 overflow bar”。
- `ScrollableTabRow` 或自定义单行 `LazyRow/Row.horizontalScroll` 均可；需确保当前项能被程序滚入可见区，键/语义提供 selected 状态。
- 单项至少 48dp 高，文字默认建议 14–16sp，标题 26–32sp；具体通过窗口宽度/字体缩放调整，不自创只为省空间的 9–11sp tab。
- 手机屏幕小或 `fontScale` 上升时仍是单行横滑；导航行可按需要增高，但 tab 仍保持横向。
- 字号至少用项目系统 `sp` 并尊重系统 font scale；不硬编码 px 或禁用系统缩放。
- 联赛选择后即时更新当前 route/context；内容通过当前联赛 key 过滤，不再用“selectedLeague == null => allItems”。
- `LocalReduceMotion` 开启时选中指示器静止切换或短淡变；关闭时使用统一 `Motion` 的短促指示器过渡，不做无限动画。

### 3.3 今日赛程页

页面只包含当前联赛的主任务：

1. 当前联赛名可做紧凑说明，不能重复做大标题。
2. 小型功能导航入口：`今日赛程 / 排名 / 资讯`，只列出 `league.tabs` 支持的能力；当前 section 明确 selected。
3. 刷新按钮、加载进度和来源提示继续保留。已有快照后台更新时不清屏；离线/错误摘要按来源最多一次。
4. 当前联赛 Hero：从当前 `pluginId + leagueId` 的数据派生。优先直播，其次当天/最近 scheduled，再按真实 hasReplay/finished fallback；有候选时不凭空造 Hero 数据，无候选时跳过焦点卡而不造空英雄。
5. 今日赛程按本地日历分组，最多展示当前联赛列表；未返回时间放“时间待定”。不在跨所有联赛的巨大赛事长表中展示。
6. 普通赛程使用轻列表/细分隔线，禁止每场一张厚重独立卡；通过行高和点击区维持至少 48dp。
7. 不显示状态 filter chips 常驻行；若已有状态过滤需要保留，可通过轻量 `筛选` bottom sheet/菜单打开；不得增加“全部联赛”。关注可以用状态筛选/比赛详情入口，不另重复输出相同比赛列表。
8. 不在赛程页末尾继续追加排名/资讯。这两类必须经独立 section route 打开。

## 4. 独立功能页面

### 4.1 排名页

- 通过 `section=standings` 独立渲染；只有 `league.tabs` 包含 standings 时显示入口。
- 数据按明确 `pluginId + leagueId` 查询；禁止从来源的“第一个联赛”推断当前排名归属。
- **NBA 的东、西分区并排显示，维持用户此前决定**。这和顶部手机联赛 tab 单行不是同一个布局。
- NBA 两分区识别只依赖 `SportsStandingGroup.name` 的真实区名（如 East/东部、West/西部的规范映射）；缺少可靠分组名时不得猜球队归属，改为保留来源的真实组名/通用分组显示并记录能力降级。
- 每个分区独立自适应小表：排名和球队列对齐；其余字段保留相同定义的同一列宽，数值按 `SportsColumn.align`/语义对齐。
- 320dp 或 `fontScale≈2.0` 时，两个真实分区仍并排对比，可将**整个分区容器**横向滚动，而不是擅自改成上下两个独立排名页；允许内部数字列水平滚动。
- 只对当前联赛有效的排行榜求值。完整数据允许按来源返回展示；首页只不展示排名摘要。
- 球队行可点击的条件：有稳定 team `id` 且运行时支持 `team`；否则以非按钮行显示并保留所有可读字段，不伪造回调。
- 0/空值/字段不支持用 `—` 或直接省略；不合成胜场/负场/胜率。

### 4.2 资讯页

- 通过 `section=news` 独立渲染；仅支持能力真实存在且 `league.tabs` 声明 news 时显示。
- 仅当前联赛资讯，保持 source/league 归属。
- 有真实 `cover` 才显示缩略图；图片不可用时有小型中性 placeholder 或直接无图文本行，禁止大面积空图。
- 标题自然换行；正文/来源/时间层级清楚；点击仍用 `onOpenNews(pluginId, newsId, leagueId)`。
- 首次空态、离线缓存、部分错误保留可用列表并显示单一提示；不要把资讯重新加回赛程首页。

### 4.3 球队、球员、比赛与资讯详情

- 保持当前已有路线与回调签名，不破坏实际能力门控。
- 当前插件没实现 `team/player` 时，宿主不造数据或假详情；能力存在时真实 id 点击进入详情。
- 比赛详情里播放仅当 `canPlay && lines.isNotEmpty()`，线路选择用真实 `line.id`。
- 开赛提醒仍然只在未来 scheduled、有效 `kickoffMs` 的比赛详情里主动 opt-in；关注球队与提醒完全分开。

## 5. 真数据与展示降级

- 只显示插件返回数据；不解析比赛标题来猜队伍、分区、比分或时间。
- 结构化 scoreboard 增强仅当 side/score 字段真实有效时显示；没比分不补 `0`。
- `kickoffMs <= 0` 不得按 Unix epoch 日期格式化。
- `period` 是来源原始纯文案，允许多行；不假定它总是节次/倒计时。
- 当前运行时 capability/tab list 决定入口；插件 manifest 声明不保证当前运行时能提供内容。
- 当前项目示例 1.0.9：有多联赛、standings/news、队徽/比分/开赛时间；CBA 无免费比分。该事实用于实现降级测试，但不把联赛写死。
- 区分 `pluginName` 显示标签和 `pluginId` 稳定 key。key 严禁使用显示名。

## 6. 视觉、字体、触控和动效

### 视觉层级

- 继续使用现有 `IdjThemeColors` 与语义色；展示字体破例采用 `FontFamily.Serif`（页标题/联赛 tab/分区标题/Hero 比分/资讯标题），密集辅助信息保持系统无衬线；深浅色均适配。
- 联赛 tab 是顶栏导航，不是圆角大卡片；选中指示线/轻背景即可。
- Hero 是今日赛程的唯一强视觉焦点，可使用真实比赛数据；数据无图时用简洁表面，不装饰成假实况球场。
- 赛程 row 以时间、对阵、联赛短标、状态/比分有序对齐；来源名只在有歧义/错误/离线时辅助显示。
- 比赛 card 与普通赛程列表分清：Hero 可较重，列表保持轻量；资讯/排名在各自 route 内形成密集但清楚的独立界面。

### 字号和响应

- 设计起点：大标题 34sp（Serif）；section 标题 20sp（Serif）；联赛 tabs 16sp（Serif）；正文/球队名 15–16sp；比分 26–32sp（Serif、`tnum`）；辅助 11–14sp（无衬线）。
- 以上是项目设计 token 建议，不声称 Apple 指定值；最终自然支持 `fontScale`。
- Compact 下联赛 tab 固定单行横滑；宽度变窄只能减少可见联赛数量，不换行。
- 大字号下，比赛卡内部球队/比分可以变成两行/多行；但头部联赛导航不换两行。
- Wide layouts 按 `LocalLayoutMetrics` 使用 `maxWidth` 居中，不把手机固定宽度拉伸到不可读。

### 动效

- 保留单条 Hero pager；联赛选中指示短过渡、页面 section 路由短淡入、赛程行明确按压反馈。
- 页面刷新保持旧数据不重演全页入场；数据变化只更新相应内容。
- Reduce Motion 下取消 pager 自动滚动和几何缩放/位移，仅使用短淡变/静态状态。
- 不堆多个无限循环动画，不让动效承载唯一状态含义。

## 7. 实施分阶段与文件任务

### 阶段 A：导航/route 骨架

- `Routes.kt`：支持联赛 section route，旧 path 兼容。
- `RootScreen.kt`：读取 query section，并把独立 section route 正确映射到已有 league state destination；保留主 Dock 导航，仅新增相关 route 接线。
- 加 preview/route tests（若项目现有测试方式支持）覆盖 section 缺省 matches、standings/news 选择和 URI 编码。

### 阶段 B：首页当前联赛

- `SportsHomeStateScreen.kt`：移除“全部联赛”、总状态筛选常驻、all leagues list、首页排名/资讯连排、重复关注列表。
- 添加按插件真实排序的默认联赛与单行右侧滚动 tab。
- Hero/赛程从单一 current `SportsLeagueKey` 产生。
- 刷新、缓存旧数据、error/empty/retry、提醒移除和减少动态保持。

### 阶段 C：独立 section 页面

- `SportsExtendedScreens.kt`：支持 `section` 状态，内容只渲染一个 section；功能导航会导航到独立 route。
- 排名使用当前 leagueId；NBA East/West 并排容器，未知分组不猜。
- 资讯只显示当前联赛列表。
- 比赛/球队/球员/资讯详情和提醒沿现有入口工作。

### 阶段 D：响应式/无障碍/动效

- `SportsUiComponents.kt` / `SportsMotion.kt` / `SportsMatchCard.kt`：仅作必要最小调整。
- 320dp、390dp、宽屏；fontScale 1.0/2.0；明/暗；长联赛名；多联赛来源同名；横向 tab selected 可见。
- 保持可访问 label、Role.Tab/selected 语义、触控 ≥48dp、横向滚动正确 TalkBack 提示。

## 8. 验收矩阵（实现后逐条核对）

### 联赛选择和路由

- [ ] 插件联赛返回顺序决定默认联赛；有 sort 时按规定排序。
- [ ] 刷新后默认联赛仍有效；默认 key 不硬编码 NBA。
- [ ] 页面无“全部联赛”。
- [ ] 顶部“赛事”左、联赛 tab 右、同一水平单行；手机也不换行。
- [ ] 5 个及以上联赛可横向滚动；当前联赛 tab 自动可见。
- [ ] 同名联赛不同 pluginId 仍分开。
- [ ] 每个 league route 显示自己的 Hero/赛程，其他联赛比赛不出现。
- [ ] `standings/news` route 独立，返回后当前功能上下文/滚动状态按导航行为正确。
- [ ] 不支持 tab 的联赛不显示入口；直接深链显示兼容/空态而不是崩溃。

### 数据正确性

- [ ] 真实比分展示；缺比分不是 `0:0`。
- [ ] CBA 无比分能优雅显示对阵/状态。
- [ ] 无时间不会显示 1970 年。
- [ ] NBA 东西部以真实 group 名并排；未知分组不猜球队所属。
- [ ] 点真实球队 ID 进入支持的 team page；无 team capability 不创建假内容。
- [ ] 资讯详情使用真实 news id/league id。
- [ ] 关注状态不打开提醒；单场提醒使用 pluginId + matchId。

### 体验/设备

- [ ] 首次加载无缓存状态可读；回到赛事页面缓存先显，不整页空白闪烁。
- [ ] 离线、部分错误、无比赛和无插件各有单一清楚反馈。
- [ ] 320dp/大字号下联赛导航仍一行横滚，未压成网格。
- [ ] 390dp 下 Hero 主信息层级明显，赛程在首屏有足够可见行。
- [ ] 宽屏正文不过度拉伸。
- [ ] Reduce Motion、深浅色、语义点击区域合格。
- [ ] `:app:testDebugUnitTest` 成功。
- [ ] `:app:assembleDebug` 成功，核对产物存在和 SHA-256。
- [ ] 有设备时做一轮真机截图与横滑/路由/提醒交互；无设备时明确留项，不宣称已视觉验收。

## 9. 禁止事项

- 不加“全部联赛”。
- 不把联赛导航换成两行两列；“手机上也横向”只约束 NBA/CBA/欧冠等联赛 tab。
- 不把 NBA 东西部排名改成上下分区或普通单列。
- 不把 standings/news 重新放回赛程页底部。
- 不把 tab click 伪装成本地选中但内容仍是全部联赛。
- 不构造虚假比分/球队/球员/直播状态。
- 不因本轮 UI 改动清空持久缓存、抹掉刷新/提醒设置或改动推荐版已有业务逻辑。
- 不提交、推送或安装 APK；构建输出仅用于本地交付。

## 10. 需要产品决策时的默认答案

- 若插件 tabs 没有 standings/news：入口隐藏，不显示空的禁用 tab。
- 若系统有多来源：先以每个 `pluginId + leagueId` 作为独立联赛选项，不合并猜测。
- 若默认联赛被卸载/禁用：回到剩余排序第一项；没有项则显示安装/空状态。
- 若默认 league standings 缺失：排名 tab 不显示或显示明确来源不支持的空态，不能以别的联赛数据填补。
- 若用户从比赛/资讯/排名详情返回：回到进入时的 route/context，而非把当前联赛重置为第一个。
