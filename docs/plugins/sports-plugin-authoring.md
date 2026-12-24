# 赛事插件开发契约

本文是 JieBuDiao 赛事插件的完整开发契约。插件不是只提供几条比赛标题：宿主会依据能力声明决定是否显示「全部录像」、排名球队入口、球队详情和球员详情。**所有 ID、比分、时间、线路和统计必须来自真实来源；无法确认时省略字段，不要猜测。**

## 1. 最小插件结构

```json
{
  "schema": 1,
  "id": "com.example.sports",
  "name": "示例赛事源",
  "version": "1.0.0",
  "type": "sports",
  "entry": "main.js",
  "capabilities": ["leagues", "matches", "match", "play"]
}
```

`main.js` 使用 ESM default export。插件通过 `host.http` 请求真实来源，宿主负责缓存、路由、播放和 Compose UI。

## 2. 能力清单

| 能力 | 必需导出 | 用途 |
| --- | --- | --- |
| `leagues` | `leagues()` | 返回联赛和每个联赛可用 tab |
| `matches` | `matches({ leagueId?, date?, tz? })` | 返回今日/联赛赛程，Hero 和赛程列表使用 |
| `match` | `match({ matchId, leagueId? })` | 比赛详情、线路、阶段比分、阵容、相关资讯 |
| `play` | `play({ id, matchId, lineId, episodeId })` | 将真实线路解析为播放器 streams |
| `replays` | `replays({ leagueId, page })` | 全部录像分页；返回 `hasMore` 才会显示加载更多 |
| `standings` | `standings({ leagueId })` | 真实积分榜，支持 East/West 等真实分组 |
| `teams` | `teams({ leagueId })` | 联赛球队列表 |
| `team` | `team({ teamId, leagueId? })` | 球队详情、真实 roster、球队比赛 |
| `player` | `player({ playerId, teamId?, leagueId? })` | 球员详情、统计、生涯字段 |
| `news` | `news({ leagueId?, page })` | 联赛资讯分页 |
| `newsDetail` | `newsDetail({ id })` | 资讯正文 blocks |

声明能力后，`leagues()` 的 `capabilities` 必须同时返回该能力，且对应 export 必须存在。宿主取三者交集：manifest 声明、运行时 capabilities、实际 export。只声明不实现不会解锁入口。

## 3. `leagues()` 返回值

```js
{
  schemaVersion: 1,
  capabilities: ["leagues", "matches", "match", "play", "replays", "standings", "teams", "team", "player"],
  matchesScope: "league", // "league" 或 "all"
  refresh: { liveRefreshSec: 60, idleRefreshSec: 600, minIntervalSec: 30 },
  leagues: [{
    id: "nba",
    name: "NBA",
    shortName: "NBA",
    tabs: ["matches", "standings", "teams"],
    icon: "https://…",
    sort: 1
  }]
}
```

`tabs` 只填写真实支持的 tab。声明 `team/player/replays` 后，宿主会在联赛页/首页提供相应入口。

## 4. 比赛模型：`matches()` / `replays()`

```js
{
  matches: [{
    id: "R12345",
    leagueId: "nba",
    leagueName: "NBA",
    title: "掘金 vs 雄鹿",
    status: "scheduled | live | finished | postponed | cancelled | unknown",
    startAt: 1766548800000, // 真实 ISO/秒/毫秒转换后的时间；未知时省略
    home: {
      id: "real-team-id", // 确认过的真实 ID；未知时省略
      name: "掘金",
      shortName: "掘金",
      logo: "https://…",
      score: "108",
      scoreText: "108",
      winner: true
    },
    away: { "name": "雄鹿" },
    period: "第4节 02:14",
    round: "常规赛",
    venue: "Ball Arena",
    cover: "https://…",
    hasLive: false,
    hasReplay: true,
    lines: [{ "id": "R12345|0", "name": "全场回放", "kind": "replay", "quality": "1080P" }]
  }]
}
```

### 今日完赛比赛

今日完赛仍必须返回在 `matches()` 中。宿主会按本地自然日筛选，`status: "finished"` 不会被排除；只要 `hasReplay=true` 或存在 `kind: "replay"` 的线路，Hero 和赛程行会显示「看录像」。

### 时间规则

- 有真实开赛时间：返回 `startAt`。
- 只有标题日期、没有明确时分：只保留标题日期，不要把日期猜成开赛时间。
- 无法确定：省略 `startAt`，宿主显示「待定」，不会把 0 当作 1970 年。

### `replays({ leagueId, page })`

```js
{
  matches: [/* 与 matches 相同的 SportsMatch 结构，status 通常为 finished */],
  page: 1,
  hasMore: true
}
```

录像列表必须保留稳定的 `R` 前缀 ID，并且 `line.id` 必须能被 `play()` 识别。宿主的「全部录像」页面按页追加，点击每一条进入比赛详情，而不是直接伪造播放 URL。

## 5. 比赛详情和播放线路

`match()` 推荐返回：

```js
{
  match: { /* SportsMatch */ },
  lines: [/* 可与 match.lines 相同，宿主会合并顶层 lines */],
  periodScores: { /* 可选，结构化 JSON */ },
  stats: [{ "label": "篮板", "home": "…", "away": "…" }],
  roster: { "home": [/* SportsPlayer 原始对象 */], "away": [] },
  news: [/* SportsNews */],
  blocks: [/* SportsBlock */]
}
```

播放结果：

```js
{
  streams: [{
    name: "高清线路",
    url: "https://…m3u8",
    format: "hls",
    headers: { "User-Agent": "…" }
  }]
}
```

不能播放的线路不要返回空 URL；没有线路时返回明确的 `host.error('E_NOT_FOUND', '…')`。

## 6. 球队和球员详情

### 球队

`team({ teamId, leagueId })`：

```js
{
  team: { id, name, shortName, logo, record, rank },
  roster: [{ id, name, avatar, position, number }],
  desc, venue, coach,
  matches: [/* SportsMatch */],
  news: [/* SportsNews */],
  blocks: [],
  followable: true
}
```

### 球员

`player({ playerId, teamId, leagueId })`：

```js
{
  player: { id, name, avatar, position, number },
  team: { id, name, shortName, logo },
  desc,
  stats: [{ label, value, sub }],
  career: [{ label, value }],
  blocks: []
}
```

只有真实来源返回的球队/球员 ID 才能产生点击入口。队名映射只用于查找候选，不得直接把队名当 ID。

## 7. 真实 ID、降级和安全边界

- `team.id` / `player.id` / `match.id` 必须稳定且可回查。
- ESPN、懂球帝或其他外部源匹配失败时，返回队名即可，不补假 ID。
- 外部补充数据失败不能阻塞基础赛程/录像；采用“基础比赛可用，详情能力缺失”的降级。
- 不返回 0:0、不把未知时间写成 1970、不把 `line.kind` 当作用户文案直接展示。
- 不在插件里生成静态假排名、假阵容或假播放线路。

## 8. 验证与打包

当前 kq88 插件：

```bash
node --check android/plugins/sources/com.iduanju.sports.kq88/main.js
node scripts/build-sports-plugin.mjs --check
```

打包脚本会重新计算 manifest integrity 并生成：

```text
android/plugins/com.iduanju.sports.kq88-1.0.8.idjplugin
```

新增能力时必须同时更新：

1. `manifest.json.capabilities`
2. `main.js` 的 runtime `capabilities`
3. `main.js` 对应 export
4. `leagues().leagues[].tabs`
5. 本文对应的数据结构和降级规则

