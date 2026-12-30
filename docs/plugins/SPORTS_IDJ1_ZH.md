# 赛事插件编写规范

[总目录](README.md) · [通用契约和打包](ANDROID_IDJ1_ZH.md) · 实现：[PluginSports.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginSports.kt)、[SportsCenter.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsCenter.kt)、[SportsState.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsState.kt)、[Catalog.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/data/Catalog.kt)

`type:"sports"`。安装要求 **`leagues`、`matches`**。仅提供赛程、比分、数据的插件可以不实现 `play`；有媒体授权再接线路。独立体育频道直播、普通视频详情和赛事插件不是同一契约。所有导出都返回 **JSON 对象**。除 `play` 20 秒外，本分册接口当前均为 15 秒。

## 1. 先完成三方能力协商

安装时检查清单和必需函数；**打开赛事页还要成功调用 `leagues({})`**。有效能力是以下三个集合的交集，缺任何一处都不生效：

1. `manifest.capabilities` 中声明的函数名；
2. `leagues()` 返回对象顶层 `capabilities` 中的函数名；
3. 默认导出对象上实际存在且可调用的同名函数。

`leagues` 和 `matches` 自身也要同时出现三次。运行时能力数组只取前 40 项，每项 80 字。`tabs` 是**单个联赛的显示子集**，不能开通未协商的能力。不要把 `sports`、`schedule`、`live` 或 `lines` 当作独立能力代替 `matches/match/play`。

```json
{
  "capabilities":["leagues","matches","match","play","replays","standings","teams","team","player","news","newsDetail"],
  "matchesScope":"league",
  "refresh":{"liveRefreshSec":30,"idleRefreshSec":300,"minIntervalSec":20},
  "leagues":[{"id":"harbor","name":"海港篮球联赛","shortName":"海港联赛","sort":1,
              "tabs":["matches","standings","teams","news"]}]
}
```

### 能力矩阵

|导出|宿主输入|根返回字段与关联|
|---|---|---|
|`leagues`|`{}`|`capabilities,leagues,matchesScope?,refresh?`。初始化和重新协商都可能调用。|
|`matches`|`{leagueId?,date?,tz?}`|`matches:Match[]`，不是 `items`。赛程和按日筛选；不传页码。|
|`match`|`{matchId,leagueId?}`|`match:Match` 必需，另可带 `lines,periodScores,stats,roster,events,news,blocks`。不要导出 `matchDetail` 代替。|
|`play`|`{id,matchId,leagueId,episodeId,lineId,line}`|`streams[]`，按指定比赛和线路解析，不传直播地址给列表。|
|`replays`|`{leagueId,page}`|`{matches,page,hasMore}`；新版录像页还要协商 `match`，可播放需 `play`。|
|`standings`|`{leagueId}`|`{groups,updatedAt?}`；列定义驱动表格。|
|`teams`|`{leagueId}`|`{teams:Team[]}`；列表能力不自动包含球队详情。|
|`team`|`{teamId,leagueId?}`|`{team,desc?,venue?,coach?,roster?,matches?,news?,blocks?,followable?,failedSections?}`。|
|`player`|`{playerId,teamId?,leagueId?}`|`{player,team?,desc?,stats?,career?,blocks?}`。|
|`news`|`{leagueId?,page}`|`{items:Article[],page,hasMore}`；页码从 1 开始。|
|`newsDetail`|`{id}`|`{blocks:Block[]}`；入参为文章的 `detailId` 或 `id`。|

宿主负责聚合、过滤、关注、提醒、缓存和前后台刷新。这些不是 JS 需要实现的导出。不要创建后台定时器，也不要将 `search` 当作当前赛事全局搜索所必需的接口。

## 2. 联赛、日期和刷新

- `leagues` 必须是数组，最多读 64 个，按 `id` 去重。每项 `id` 最长 160 字，`name` 200 字，均非空。可选 `shortName`（80，默认全名）、`icon`（HTTP(S)）、`accent`（16 字提示）、`sort`（整数）。不要指望颜色字段控制宿主品牌色。
- `tabs` 取前 20 项，允许 `matches`、`standings`、`teams`、`news`，仅保留已协商能力并去重。**每个有效联赛都必须保留 `matches`**，缺少时丢弃整个联赛。`replays`、`match`、`team`、`player`、`play` 不是页签名。数组非空却无有效联赛会报 `E_PARSE`；确实暂无联赛时用 `leagues:[]` 并保留能力声明。
- `matchesScope:"league"` 为默认值。宿主需全量赛程且未指定联赛时，会逐联赛调用，再按比赛 ID 去重。`"all"` 表示插件能一次处理**不传 `leagueId`** 的全量查询；指定了仍必须筛选。不支持全量不要声明 `all`。未知值按 `league`。不要给同一插件不同联赛的比赛重复使用局部 ID。
- 查指定日时 `date` 为 `YYYY-MM-DD`，`tz` 为设备时区 ID，例如 `Asia/Shanghai`。首页、今日或旧调用可能两者都缺省。`date` 是该时区的自然日，不是 UTC 零点，当前宿主还会按开赛时间对应的设备本地日过滤。不要按固定时差加减 24 小时。`startAt` 缺失的条目只能有限度地进入今日视图，不适合历史或未来赛程。
- `refresh` 以**秒**为单位，三个值先各限于 0–3600。对应时段基础值 `<=0` 表示不请求该轮自动刷新；直播间隔限制在 15–300，空闲在 120–3600，再与 `minIntervalSec` 取较大值。宿主还受缓存、新鲜度和前后台限制，并非固定轮询承诺。详见[刷新策略](../../android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsSchedulePolicy.kt)。

## 3. Match、比分与多源身份

```json
{
  "id":"harbor-2026-018","leagueId":"harbor","leagueName":"海港篮球联赛",
  "sport":"basketball","globalId":"harbor-official:2026-018",
  "status":"finished","startAt":1770000000000,"updatedAt":1770007200000,
  "round":"第 18 轮","period":"完场","venue":"港湾体育馆",
  "home":{"id":"north","name":"北岸","score":86,"winner":true},
  "away":{"id":"south","name":"南岸","score":81,"winner":false},
  "hasReplay":true,"lines":[{"id":"full","name":"全场回放","kind":"replay","quality":"高清"}]
}
```

### 必需、推荐与单位

|字段|写法与限制|
|---|---|
|`id`、`status`|非空，最长 160、40 字。单次 `matches` 读前 500 个对象，按 ID 保留第一次出现的行，不能靠后一行补全前面坏行。原数组非空却全部无效会报错。|
|`title`|最多 200 字。没有标题时需要同时有 `home`、`away` 名称以合成标题。推荐仍给两侧结构化对象，便于比分、球队和关注入口。|
|`leagueId/leagueName`|最长 160/200 字。指定联赛的查询缺 `leagueId` 时适配器能补，全量查询务必逐行返回正确归属。|
|`home/away`|推荐 `Side={id?,name,shortName?,logo?,score?,scoreText?,winner?}`，也兼容纯队名字符串。对象必须有 `name`。ID 160，名称 200，短名 100；`logo` 绝对 URL，`score` 数字或字符串最多 40 字，`scoreText` 80 字，`winner` 布尔。未开赛不伪造 0:0，平局或未知不标胜者。|
|`startAt,updatedAt,publishedAt`|推荐 Unix 毫秒整数。比赛开始、比赛更新时间和文章发布时间允许数字串，正数小于 `100000000000` 会按秒乘 1000；ISO 字符串不会转时间。积分榜 `updatedAt` 直接取整数，统一用毫秒。|
|`period,round,venue,note,cover`|当前阶段 100 字、轮次 120、场馆 200、备注 500、封面绝对 URL。`period` 写真实比赛阶段，不能用它替代 `status`。不要向备注写宿主内部标记。|
|`hasLive,hasReplay,lines`|布尔值仅提示可以再取详情，不会生成线路。若详情里才有线路，列表要给对应提示并实现 `match`。|
|`replayDate`|可选，建议 `YYYY-MM-DD`，最多 10 字。回放归档提示，不能代替真实 `startAt`。|

### 状态表

|推荐 `status`|兼容输入|播放语义|
|---|---|---|
|`scheduled`|`pre`、`upcoming`|未开赛，不开放直播。|
|`live`|`inplay`、`playing`|比赛进行中。|
|`halftime`|`half_time`、`half-time`、`ht`、`break`|中场，仍属活跃比赛。|
|`extra_time`|`extratime`、`overtime`、`et`|加时，仍属活跃比赛。|
|`penalties`|`penalty_shootout`、`shootout`|点球，仍属活跃比赛。|
|`paused`|`suspended`、`interrupted`|暂停，仍属活跃比赛。|
|`finished`|`ended`、`complete`、`completed`、`ft`|完赛，使用回放线路。|
|`postponed` / `cancelled`|取消另兼容 `canceled`|延期 / 取消，不继续推送直播线路。|
|`unknown`|其他无法识别的非空值|无明确阶段；不要依赖未知状态开启播放。|

状态按英文小写规范化，不能直接填中文“直播中”。即便上游标为直播，若开赛时间在未来或阶段明确显示“未开始”“延期”“取消”“完场”等，页面可纠正状态并收起直播。不要以 `hasLive:true` 强行覆盖。

### 同场比赛跨源聚合

`id` 是**本插件的路由主键**；`globalId` 是**不同插件共享的可信赛事标识**。不要把它们混用。只有开赛时间大于 0、`sport` 是长度 1–50 的字符串、`globalId` 是长度 3–200 且冒号两侧非空的命名空间标识，才有跨源候选。`sport` 转小写，`globalId` 应精确一致。缺少权威映射就省略，不按两队名字猜。

同一候选组按开赛时间排序，与该时间窗首场相差最多 **10 分钟** 才在同窗；同窗出现一个插件的多条记录时会拆开，避免错误合并。主展示优先新鲜在线的数据，再考虑双方比分齐全、更新时间。线路仍保留各自的插件、比赛、联赛身份；不能把另一个插件的 `lineId` 交给本插件解析。

## 4. 比赛详情、选线与录像

### 4.1 match

`match({matchId,leagueId?})` 必须返回 `{match:{...}}` 而不是裸比赛。嵌套对象仍需有效 `id/status/title` 或双方名称。比赛 ID 必须等于请求值；若请求与响应都给联赛 ID，必须相等。**根级 `lines` 若存在必须为数组，优先级高于 `match.lines`，即使是空数组也会覆盖**。不要同时给不一致的两套线路。

下列字段优先在根读取，缺失时可读 `match` 内对应字段。无数据直接省略，不要空数组占位后指望回退。

```json
{
  "match":{"id":"harbor-2026-018","leagueId":"harbor","title":"北岸对南岸","status":"finished"},
  "lines":[{"id":"full","name":"全场回放","kind":"replay"}],
  "periodScores":{"columns":["上半场","下半场"],"home":[40,46],"away":[39,42]},
  "stats":[{"label":"篮板","home":36,"away":32}],
  "roster":{"home":[{"id":"p7","name":"七号队员","number":"7"}],"away":[]},
  "events":[{"minute":"末节 00:12","title":"两分命中","team":"北岸","player":"七号队员"}],
  "blocks":[{"type":"text","v":1,"text":"主队在末节保持领先。"}]
}
```

- 分节比分 `columns/home/away` 按下标一一对应，或用 `periods:[{label,home,away}]`。比较统计 `stats` 最多 100 项，使用 `label/home/away`，与球员页的 `label/value` 不同。
- `roster.home/away` 各最多 100 名 Player。`events` 最多 300 项，按需要展示的顺序提供；`title` 是事件文本，`minute/time/period/clock` 标时间，`team/player` 可为名称或含 `name` 的对象。`news` 与 `blocks` 见第 6 节。

### 4.2 线路到播放

`Line={id,name,kind,quality?}`。每场取前 32 项；ID 和名称非空且最长 160/120 字；`kind` 只认精确小写 `live` 或 `replay`，质量提示最多 60 字。每场内线路 ID 唯一，直播和录像也不重用。页面按 ID 去重。线路只描述“可选什么”，不是最终媒体 URL。

1. 活跃状态可用 `live`，完赛可用 `replay`。底层还允许 `unknown` 且有 `hasReplay` 时筛出回放线，但首页以明确阶段决定播放入口，已完赛录像应写 `finished`。离线缓存不保证开放播放。
2. 提供 `match` 时，播放前会重新查详情；未提供时宿主可按联赛、日期重新查 `matches` 寻找本场，**不能保证历史回放还能在今天的列表中找到**。详情或重查结果必须保留用户选择的那条 ID。失效时让用户重选，不能偷偷替成别场或其他线路。
3. `play` 收到 `id === matchId`、`episodeId === lineId`、`line` 为线路名、`leagueId` 可能为 `null`。按 `matchId + lineId` 精确解析，不以展示名称或列表序号定位。返回示例：

```json
{"streams":[{"name":"高清","url":"https://media.example.org/archive/018.m3u8","format":"hls",
             "headers":{"Referer":"https://www.example.org/"}}]}
```

播放器读取每条流的 `url/name/format/headers`，默认第一条有效流，名称 60、格式 32 字。顶层只有 `url` 无效。不要照搬视频的 `subtitles`、内联清单、代理或音乐的 `entitlement` 期望获得同等处理。禁止把失效线路、付费提示页或网页地址伪装成媒体。

### 4.3 独立回放页

`replays({leagueId,page}) → {matches:[...],page:1,hasMore:false}`。必须**数字页码且与请求一致**、真正的布尔 `hasMore`、真正的数组 `matches`。页码从 1 开始。每页最多解析前 500 个，宿主跨页按比赛 ID 去重；末页即使为空也要回传页码和 `false`。

每项必须属于请求联赛，不能是活跃比赛，不能混入直播线。适配器会补缺失的联赛 ID 和 `hasReplay:true`。支持 `replays` 而没有 `match` 时当前录像页会判为不支持。详情必须能独立找回旧比赛，按回放线路播放。详见[录像页实现](../../android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsReplays.kt)。

## 5. 积分、球队和球员

### 积分表

```json
{"groups":[{"name":"北区",
  "columns":[{"key":"games","label":"场","width":"narrow"},{"key":"wins","label":"胜","emphasis":true}],
  "rows":[{"rank":1,"team":{"id":"north","name":"北岸"},"values":{"games":12,"wins":9},"zone":"晋级区"}]
}],"updatedAt":1770007200000}
```

`groups` 最多 16 组，每组最多 12 列、200 行；空列或空行的组会被丢弃。列 `key/label` 非空且各 80 字，`align` 为 `start/center/end`，`width` 为 `narrow/normal/wide`，`emphasis` 布尔。每行 `team` 为 Side 对象，`rank` 为正整数，`zone` 最多 80 字。`values` 用列 `key` 而不是展示名索引，取前 12 个键，值为字符串或数字（显示上限 100 字）。未知值留空，不用 0 伪造。排名和列顺序由数据提供者确定。

### 球队与球员资料

|对象|字段及一致性|
|---|---|
|`Team`|`{id,name,shortName?,logo?,record?,rank?,group?,winPercent?}`。`teams` 上限 200，按非空 ID 去重。名称必需；可展示无 ID 的资料行，但不能据此稳定导航。`record` 100、`group` 120、`winPercent` 40 字。|
|`team` 详情|推荐 `{team:Team,...}`；无 `team` 键时可平铺主体。根级 `desc` 2000、`venue/coach` 各 200 字；`roster` 最多 100 人；`matches/news/blocks` 使用本册同名结构。`followable` 默认真。某部分加载失败可在 `failedSections` 标 `matches/standings/news`，正常无数据不要报失败。|
|`Player`|`{id,name,avatar?,position?,number?}`，ID 160、姓名 200、位置 80、号码 40 字，号码可用字符串保留前导零。和 `roster`、事件中的身份一致。|
|`player` 详情|推荐 `{player:Player,team?:Side,desc?,stats?,career?,blocks?}`。`stats` 最多 100 项 `{label,value,sub?}` 各 100 字，`career` 最多 100 项 `{label,value}` 上限 100/200 字。两者标签和值都不可缺。|

`team`、`player` 详情 ID 必须非空且匹配请求；根和主体若给 `leagueId` 都不得与请求矛盾。请求提供 `teamId` 时，球员返回的所属球队 ID 也要匹配。不要拿“当前热门球队”代替找不到的目标。

## 6. 资讯与结构化内容块

`news({leagueId?,page})` 读 `items` 前 100 项并按 `id` 去重。`Article={id,title,summary?,cover?,source?,publishedAt?,leagueId?,detailId?,blocks?}`。ID 和标题必需，最多 160/200 字；摘要 2000 字、来源 120 字。多联赛聚合时务必提供准确 `leagueId`。分页要有稳定顺序和末页标志。

正文有两条路径：列表条目直接携带有效 `blocks`，或发 `detailId` 并实现 `newsDetail({id}) → {blocks}`。缺 `detailId` 时用文章 ID。已有有效内联段落且不是强制刷新时，宿主可不查详情。**文章页只把 `type:"text",v:1` 的块当段落**；会剔除标题、封面地址、空行和相邻重复行，只有摘要副本不能充当全文。不能只发 `content` 根字段、网页链接或 `newsCard` 让宿主抓正文。

通用块 `{type,v:1,id?,title?,...}`，数据字段直接放块上，不包 `raw`。核心解析每数组取前 100 块，通用 `SportsBlocks` 组件最多遍历 64 块；不支持的类型、版本或坏块可被略过。按[块渲染器](../../android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsBlocks.kt)和[文章逻辑](../../android/app/src/main/java/com/iduanju/jiebudiao/ui/sports/SportsArticles.kt)分别核对。

|`type`|推荐的附加字段|
|---|---|
|`text`|`text:"纯文本段落"`，长文分段，不传 HTML 控件。|
|`statGrid`|`items:[{label:"投篮",value:"48%",sub:"全场"}]`。通用网格最多 24 项。|
|`periodScores`|`columns:["第一节"],home:[20],away:[18]`，或 `periods:[{label,home,away}]`，最多 24 项。|
|`newsCard`|`title,summary?,source?`，只作摘要卡。|
|`divider`|无额外字段，只分隔有效内容，不构成独立模块。|

## 7. 可打包示例：联赛、今日赛程、详情与回放

这是**离线协议夹具**，用固定 ID 和首次加载时的演示时间，不是真实比分。正式插件改用上游固定开赛时间，并使不同日期返回相应的比赛。示例 URL 不提供实际信号。

`manifest.json`：

```json
{
  "schema":1,"id":"org.example.sports.demo","name":"赛事示例","version":"1.0.0",
  "author":{"name":"示例团队"},"type":"sports","adult":false,"minAppVersion":"1.6.50",
  "entry":"main.js","permissions":{"media":["media.example.org"]},
  "capabilities":["leagues","matches","match","replays","play"]
}
```

`main.js`：

```js
const capabilities = ["leagues","matches","match","replays","play"];
const league = {id:"harbor",name:"海港联赛",tabs:["matches"]};
const line = {id:"full",name:"全场回放",kind:"replay"};
const start = new Date();
const today = [start.getFullYear(),String(start.getMonth()+1).padStart(2,"0"),String(start.getDate()).padStart(2,"0")].join("-");
const game = {id:"harbor-018",leagueId:league.id,leagueName:league.name,sport:"basketball",
  status:"finished",startAt:start.getTime(),hasReplay:true,
  home:{id:"north",name:"北岸",score:86},away:{id:"south",name:"南岸",score:81},lines:[line]};
function checkGame(matchId,leagueId) {
  if (matchId !== game.id || (leagueId && leagueId !== league.id)) {
    throw host.error("E_NOT_FOUND","比赛不存在");
  }
}
export default {
  leagues() {
    return {capabilities,matchesScope:"league",leagues:[league]};
  },
  matches({leagueId,date}) {
    const visible = (!leagueId || leagueId === league.id) && (!date || date === today);
    return {matches:visible ? [game] : []};
  },
  match({matchId,leagueId}) {
    checkGame(matchId,leagueId);
    return {match:game,stats:[{label:"篮板",home:36,away:32}]};
  },
  replays({leagueId,page}) {
    return {matches:leagueId === league.id && page === 1 ? [game] : [],page,hasMore:false};
  },
  play({matchId,leagueId,lineId}) {
    checkGame(matchId,leagueId);
    if (lineId !== line.id) throw host.error("E_NOT_FOUND","回放线路已下线");
    return {streams:[{name:"高清",format:"hls",url:"https://media.example.org/archive/018.m3u8"}]};
  }
};
```

## 8. 验收与常见故障

|现象|优先检查|
|---|---|
|安装成功，首页报无能力|三方交集、运行时 `capabilities` 是否缺失、联赛 `tabs` 是否含 `matches`。|
|今天有场次，换日为空|`matchesScope`、`date/tz`、本地跨午夜、`startAt` 单位和缺失值。|
|一场显示两次，或两场错误合并|同源 ID 稳定性、权威 `globalId` 和 `sport`、10 分钟窗口、同源重复。|
|显示比分但无法播放|是否声明 `play`、是否离线、状态与 `kind` 是否对应、详情是否用空 `lines` 覆盖、回查时 ID 是否变化。|
|录像入口不可用|`replays + match` 是否同时可用，分页类型、所属联赛、是否混有直播线；核实过期比赛仍能查到。|
|球队或球员打不开|实体 ID、所属联赛、球员球队 ID 及相应详情能力是否一致。|
|资讯只有摘要|检查 `detailId`、`newsDetail`、`blocks[].type/v`、正文是否只有重复标题和摘要。|

上线前分别验证空赛日、未开始 → 直播 → 中场 → 完赛 → 回放、延期、取消、跨时区、仅比分来源、多来源同场、线路失效、分页尾页、刷新失败后重试及账号权限变化。只有真实授权媒体才能完成播放验收。
