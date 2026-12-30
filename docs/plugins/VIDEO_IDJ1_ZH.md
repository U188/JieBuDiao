# 视频与短剧插件编写规范

[总目录](README.md) · [通用契约和打包](ANDROID_IDJ1_ZH.md) · 实现：[PluginVideo.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginVideo.kt)、[StreamFormat.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/StreamFormat.kt)、[Catalog.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/data/Catalog.kt)

`type:"video"` 用于点播影片、剧集；`shortdrama` 用于短剧，两者共用解析器。独立频道直播 `live` 和以联赛为入口的 [sports](SPORTS_IDJ1_ZH.md) 不是这里的线路类型。**安装要求：`detail`、`play`**。面向普通用户建议同时提供 `home`、`category`、`search`。没有分类时直接返回首页条目，不要发出点不开的分类。

## 1. 页面调用与分页

|导出|输入|返回及消费位置|
|---|---|---|
|`home`|`{}`|`{categories:Category[],items:Series[]}`。推荐入口只取第 1 页；若原始 `items` 缺失或长度 0，会用**第一个**分类请求 `category` 第 1 页。不要只交不可查询的父节点。|
|`category`|`{id,page,filters:{}}`|普通分类 `Page`，页码从 1 开始。榜单可能再带 `offset?`、`sessionId?`、`seenIds?`，首批不保证带 `offset`。|
|`search`|`{keyword,page,cursor?}`|`Page`。首批一般无游标；返回 `nextCursor` 而不是原样返回请求的 `cursor`。|
|`suggestions`|`{keyword,limit}`|`{items:Series[]}` 或数组，按 `limit` 截取再按作品 ID 去重；不是字符串数组。默认 10 条，10 秒。|
|`filterPanel`|`{genre}`|筛选维度 `rows`，需配套下文 `category({id:"__filter",...})`。|
|`peopleRank` / `person`|见第 5 节|演员榜 / 人物主页，单独声明，均 20 秒。|
|`detail`|`{id}`|单个 `Detail`，不包 `data`、`item` 或 `detail`。|
|`play`|`{id,episodeId,line}`|单集 `PlayResult`，至少一个有效 `streams[]`。|
|`danmaku`|见第 5 节|按集拉取点播弹幕，27 秒。|

**Page**：`{items,hasMore,nextOffset?,nextCursor?,sessionId?}`。最多读前 500 个对象；只有显式 `hasMore:true` 且清洗后有结果才继续。普通分页没给 `nextOffset` 时采用当前页号 + 1；传偏移量的场景默认取当前偏移 + 有效数量。`nextCursor/sessionId` 各最多 500 字，`seenIds` 至多 200 项，仅作去重提示，不是完整历史。首页要继续浏览请提供可翻页的分类。

**Category**：`{id,name,group?,isRank?,isHome?,selectable?,children?}`。`id` 非空，`name` 最多 40 字，`group` 30 字；最多 3 层，每个数组前 60 项、总计 500 个节点。`selectable` 默认真；纯分组设假并给可点子项。分类名称与 ID 会参与过滤。`isRank` 表示榜单语义，`isHome` 不代替 `home()`。

**Series**（推荐卡片、搜索、演员作品、分季及子列表共用）：

|字段|规则|
|---|---|
|`id`、`title`|必需，分别最多 300、200 字。宿主会封装插件命名空间，详情回传原始 ID。标题和标签可能被内容过滤。|
|`cover`、`coverHeaders`|真实封面绝对 URL，各图需要的头单独给。`orientation` 只认 `portrait`、`landscape`，不要传宽高比字符串。|
|`remarks`、`actors`、`author`|短说明最多 40 字；`actors` 是字符串数组，优先于 `author`（80 字）。不要把演职员对象放这里。|
|`tags`、`badges`|各最多 30 个字符串、每个最多 60 字，宿主合并。避免重复、营销标语和无效标签。|
|`episodeCount`、`playCount`、`followCount`、`rank`、`isNew`|前四项传非负数字，最后一项传布尔值。未知省略，不要造排名或把“万”拼进数字。|

### 多维筛选

`filterPanel({genre:""})` 可返回：

```json
{"rows":[
  {"type":"genre","name":"类型","selectType":"multi","items":[{"id":"g:doc","name":"纪录"}]},
  {"type":"year","name":"年份","selectType":"single","items":[{"id":"y:2026","name":"2026"}]}
]}
```

最多 20 行，每行 100 个选项。行 `type` 最多 60 字且非空；选项 `id` 最多 80 字、`name` 最多 40 字，两者必填。`multi` 或数字 `1` 为多选；`single` 或数字 `2` 为单选，默认单选。选中后调用 `category({id:"__filter",page,filters:["g:doc","y:2026"],offset,sessionId?,seenIds})`。**此时 `filters` 是 ID 数组，普通分类是对象**。不同维度的选项 ID 应全局可区分。清空条件、换条件、到尾页都应独立处理。

## 2. detail：先建立可恢复的身份

|字段|写法|
|---|---|
|`title,cover,coverHeaders,tags`|与列表保持一致。`desc` 最多 4000 字，会解 HTML 实体和折叠空白，建议纯文本。|
|`director` / `author`、`actors`、`cast`|导演优先。`cast` 最多 40 项 `{id,name,avatar?,role?,intro?}`，必须有 `name`，`id/name/role` 各 80 字，`intro` 500 字；有有效 `cast` 时从中取演员名称。可点击演员需要 ID 和 `person`。|
|`totalEps`、`episodeLabel`|总数至少取第一条有效线路集数；标签最多 40 字。没有时按集数、短剧或长视频生成。不要用列表的 `episodeCount` 代替详情总数。|
|`onlineTime`、`favoriteCount`、`rating`、`ratingCount`、`hotText`|前两者为长整数；评分为数值，后两者为展示文本，各最多 40 字。不确定时间时省略。|
|`lines`|最多 20 条 `{name,episodes:[{id,name,duration?}]}`。每条最多 3000 集，`duration` 单位秒。线路名 40 字、集 ID 2000 字、集名 80 字。空集 ID 和空线路被丢弃。|
|`seasons`|最多 30 个 `Series`，按作品去重。标题存在明确季号时宿主可重排；普通点播不要把任意推荐塞进分季。`related` 在直播房间且无分季时读取，最多 60 条。|

**线路 ≠ 清晰度。** 线路放在 `detail.lines`；同一集的画质放在 `play.streams`。每条线路有独立集表。宿主取第一条有效线路的集表作为默认列表，可能根据名称纠正点播乱序。请按正序、连续集名返回。缺集名用“第 N 集”，缺线路名用“线路 N”。

**关键回传规则**：传入 `play.line` 的是线路的 **`name`**，不是数组下标，也不是自定义的 `line.id`。集 ID 进入持久化身份；如两个来源的同序号集需要不同解析，应给不同且稳定的 `episodeId`。`danmaku` 不带线路名，不能依赖用户上次打开的线路。不要把几分钟后就会过期的地址当集 ID。

### 非标准详情形态

- 二级列表：`{mode:"list",title,items:[Series...]}`，最多 120 项，按 ID 去重。点击子项仍以它自己的 ID 调用 `detail`。父子不能互相无限跳转；子项最终应到具体内容。仅有 `items` 而无 `mode:"list"` 不会解析为二级列表。
- 图文混排：`blocks` 保持顺序，取前 80 个对象。`{type:"text",text,style?:"heading"}` 文本上限 12000；`{type:"image",url,headers?,caption?}`；`{type:"video",url,format?,poster?,posterHeaders?,headers?,caption?}`。说明最多 300 字。视频块是直达媒体，缺省格式按 `.m3u8` 判断 HLS，否则 MP4。未知类型、非法地址、空文本和被过滤内容跳过。不要用块伪造常规选集。
- 图片另有可选 `coverTransform`、块级 `transform` / `posterTransform` 兼容字段；普通图片一律省略，不能把任意 JS 当转换器。

## 3. play：按用户选集解析

```json
{
  "streams":[
    {"name":"高清","url":"https://media.example.org/series/part1.m3u8","format":"hls","width":1280,"height":720,
     "headers":{"Referer":"https://www.example.org/"}},
    {"name":"标清","url":"https://media.example.org/series/part1.mp4","format":"mp4","width":854,"height":480}
  ],
  "subtitles":[{"name":"中文","lang":"zh","format":"vtt","url":"https://media.example.org/sub/part1.vtt"}]
}
```

- `streams` 最多 12 个对象，首个有效地址作为默认；只有顶层 `url` 无效。每项 `url` 必须有 HTTP(S) 协议和可解析的主机，即使提供内联清单也需要基准地址。`name` 最多 40 字，`preview` 布尔值表示试看；`size` 是字节，`width/height` 是像素。不要把试看排成唯一的“正片”。
- `format` 推荐 `hls` / `mp4` / `dash`；兼容 `m3u8`、`mpd`、`mkv`、`flv`、`ts`、`webm` 等。地址扩展、实际容器与声明冲突时格式提示可能被忽略。能识别容器不保证设备能解码其内容。`headers` 放每条流上，见通用白名单。
- 需要内联 HLS 时，在该流给 `hlsManifest` 或 `hls.manifest`，必须含 `#EXTM3U`、长度不超过 2097152 字符。普通 HLS 用可直接播放的清单 URL。`proxy.parallelRange` 是可选传输提示，`connections` 限 0–96，`blockBytes` 限 0–4194304；不确定服务是否支持范围读取时省略。
- 单流 `subtitles` 优先，清洗后为空再继承根级；兼容 `subs`。每处最多 20 个字幕对象，`url` 必须有效；`name` 最多 40 字，`lang` 或 `language` 最多 20 字，`format` 最多 40 字。不要把字幕 URL 当弹幕。
- 根字段 `expiresAt` 按 Unix 秒传，未知省略；需要时重新请求。根 `danmaku` 是合法弹幕地址字符串，不是数组。点播不通过 `liveDanmaku` 建立实时连接。

## 4. 从推荐到回放的对照

|阶段|具体值|不要做|
|---|---|---|
|列表与详情|`items[0].id="film-7"` → `detail({id:"film-7"})`|不要加 `plugin:` 前缀。|
|选集与播放|`lines[0].name="主线"`，`episodes[0].id="film-7-a"` → `play({id:"film-7",episodeId:"film-7-a",line:"主线"})`|不要把 `id` 当成集 ID。|
|切画质|同一次 `play` 返回多个 `streams`|不要按画质重复整部剧。|
|退出再续播|允许不经 `home` 直接重取详情、定位同集、重新解析|不要依赖模块内临时变量记录当前选集。|

## 5. 人物、弹幕和账号（按需）

|能力|精确约定|
|---|---|
|`peopleRank`|`{offset,sessionId,limit,startRank}` → `{items,rankDate?,hasMore,nextOffset?,sessionId?}`。最多 100 人。每项 `id,name` 必填，另可给 `rank,avatar,avatarHeaders,score,subTitles,intro,change,changeNum`。无 `rank` 则从 `startRank+1` 编，`score` 兼容 `heat`，代表作 `subTitles` 最多 10 条。|
|`person`|`{id}` → `{person:{id,name,avatar,avatarHeaders?,role?,intro?},related:[人物],works:[Series],total}`。资料也可平铺在根；主介绍最多 2000 字，相关人物 40 个，作品 300 部并去重。|
|`danmaku`|`{id,seriesId,episodeId,episodeKey,from:0,to:0}`，前两个相等，后两个相等，0/0 不是空区间。推荐 `{items:[{time:12.5,text:"雨停了",mode:"top",color:"#FFFFFF",likes:2}],truncated:false}`。`time` 为秒；仅给 `progress` 时按毫秒。`mode` 为 `scroll/top/bottom`，数字 `5/4` 对应顶/底。文本截到 200 字，时间 0–604800 秒；JSON 列表最多扫描 24000、保留 12000，按时间和文本去重，排序。兼容裸数组、XML 字符串或 `{xml}`。|
|`accountHistory`|`{page:1}` → `{items:[{seriesId,title,cover?,episodeNumber,positionMs,durationMs,updatedAtMs}]}`，最多 200。集号从 1 开始，进度、时长、更新时间均毫秒。|
|`accountFavorites`|`{page:1}` → `{items:[{id,title,cover?,updatedAtMs}]}`，最多 200，ID 可兼容 `seriesId`。|
|`accountReportProgress`|`{seriesId,episodeId,episodeNumber,positionMs,durationMs,accumulatedMs}` → `{ok:true,message?}`；`accumulatedMs` 是累计观看量，不能当作当前播放位置。|
|`accountSetFavorite`|`{seriesId,favorite}`，约定返回 `{ok:true}`；重复设为 `true` 不得反向取消。账号身份、授权与退出见通用规范。|

## 6. 可打包的最小浏览示例

`manifest.json`：

```json
{
  "schema":1,"id":"org.example.video.demo","name":"影库示例","version":"1.0.0",
  "author":{"name":"示例团队"},"type":"video","adult":false,"minAppVersion":"1.6.50",
  "entry":"main.js","permissions":{"media":["media.example.org"]},
  "capabilities":["home","category","search","detail","play"]
}
```

`main.js`：

```js
const film = {id:"film-7",title:"雨后的小站",remarks:"全 1 集",episodeCount:1,orientation:"landscape"};
const listing = visible => ({items:visible ? [film] : [],hasMore:false});
export default {
  home() {
    return {categories:[{id:"docs",name:"纪录片"}],items:[film]};
  },
  category({id,page=1}) {
    return listing(id === "docs" && page === 1);
  },
  search({keyword="",page=1}) {
    return listing(page === 1 && film.title.includes(keyword.trim()));
  },
  detail({id}) {
    if (id !== film.id) throw host.error("E_NOT_FOUND","影片不存在");
    return {...film,desc:"一座小站的清晨。",totalEps:1,
      lines:[{name:"主线",episodes:[{id:"film-7-a",name:"正片",duration:180}]}]};
  },
  play({id,episodeId,line}) {
    if (id !== film.id || episodeId !== "film-7-a" || line !== "主线") {
      throw host.error("E_NOT_FOUND","请返回重新选集");
    }
    return {streams:[{name:"高清",url:"https://media.example.org/film-7-a.mp4",format:"mp4"}]};
  }
};
```

测试时用“雨后”应命中一条，第 2 页应为空。将示例媒体替换为合法测试文件再验首帧、拖动、切集和续播。扩展回归：两个同名不同 ID 作品、两条线路集数不同、过期地址重取、缺图、字幕继承、筛选重置、演员作品回跳。若详情有集却提示无地址，先查 `line` 是否用名称、`episodeId` 是否来自对应线路，再查 `streams` 层级和 URL。
