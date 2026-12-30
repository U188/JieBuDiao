# 音乐插件编写规范

[总目录](README.md) · [通用契约和打包](ANDROID_IDJ1_ZH.md) · 实现：[PluginMusic.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/music/PluginMusic.kt)、[MusicCatalog.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/music/MusicCatalog.kt)、[MusicProviders.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/music/MusicProviders.kt)、[MusicModels.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/music/MusicModels.kt)

`type:"music"`，**安装必须声明并导出 `play`**。本页只讲原生 idj1 音源。MusicFree、LX、NAS 是其他入口，不能把它们的脚本、更换音源策略或本地索引直接作为 idj1 返回值。音乐和听书共享部分控件，不共享曲目身份、队列和播放参数。

## 1. 按产品入口选能力

|目标|最小可用组合|不提供时的结果|
|---|---|---|
|曲目搜索到播放|`search` + `play`|仅实现 `play` 不会产生曲库。搜索能力独立判断。|
|发现推荐|`daily` / `fm` / `charts` / `playlists` 至少一种，加 `play`|没有通用 `home` 自动生成发现页。宿主可能用榜单选曲，不能伪称用户个性化推荐。|
|歌单搜索及打开|`searchPlaylists` + `playlistDetail` + `play`|仅有摘要又没有展开能力的空歌单会被过滤。也可内嵌真实 `tracks`。|
|歌手、专辑与歌词|`artist`、`album`、`lyrics`，曲目给稳定关联 ID|只有一张封面或仅有名字不构成完整资料页。|
|登录后的云歌单|`accountProfile`、`accountPlaylists`，按需 `playlistDetail`，声明登录|本地收藏、下载、输出设备、定时和音量不由插件接管。|

音源浏览与播放来源可以不同。切换发现页音源、打开歌单或搜索不应在脚本内触发播放。不要注册搜索专属设置；来源能力与选项走统一的插件配置和音乐设置。

## 2. 函数一览

以下数字为当前入口常见请求量或适配器上限。按收到的 `limit` 返回，不要硬编码页面数量。**推荐所有列表返回对象**，只有标注的接口兼容裸数组。

|函数与输入|返回|预算与说明|
|---|---|---|
|`search({keyword,page,limit})`|`{items:Track[]}` 或数组|15 秒。适配器默认 20，当前目录入口取第 1 页、18 条。没有连续游标协议。|
|`searchPlaylists({keyword,page,limit})`|`{items:Playlist[]}` 或数组|18 秒，当前入口第 1 页、16 个。空关键词不会发起。|
|`charts({limit})`|`{items:Chart[]}` 或数组|20 秒，常取 10 个，每榜解析前 100 首。|
|`playlists({limit})`|`{items:Playlist[],personalized?}`|20 秒，常取 12 个，**不能只发裸数组**。|
|`playlistDetail({id})`|`{tracks:Track[]}`，兼容 `{items}` 或数组|20 秒，前 500 首。只有原始歌单 ID，不带分页参数。|
|`daily({limit})`|`{items:Track[],personalized?}`|20 秒，常取 30 首，必须对象。|
|`fm({limit})`|`{items:Track[],personalized?,sourceLabel?}`|20 秒，常取 15 首，必须对象；`sourceLabel` 最长 60 字。|
|`play({id,title,artist,quality,extraHash})`|`{url,headers?,quality?,entitlement?}` 或 `{streams:[...]}`|20 秒，见第 4 节。|
|`lyrics({id,title,artist,extraHash})`|LRC 字符串，或 `{lrc,tlyric?,romalrc?}`|12 秒。主文本也可用 `lyric`。|
|`artist({id,name})`|`ArtistDetail`|18 秒，ID 可能为空串。|
|`album({id,name,artist})`|`AlbumDetail`|18 秒，ID 可能为空串。|
|`accountPlaylists({})`|`{items:Playlist[]}` 或数组|20 秒，前 100 个云歌单，每单取前 300 首。|

`personalized:true` 只用于确实由该用户行为生成的内容。公开推荐、未登录热门列表或固定榜单均传 `false`。`search`、`lyrics`、`play` 等适配器可能把异常收敛成空列表或未解析；调试时先确认插件方法本身是否给出正确结果，不能只看最终界面。

## 3. Track 是所有页面之间的连接点

|字段|规则及影响|
|---|---|
|`id`|必需，字符串最多 200 字；同一音源内区分具体录音、现场版、伴奏、重制版。相同录音跨歌单沿用同一 ID，单个列表按 ID 去重。|
|`title`|必需，最多 200 字；缺键兼容 `name`。不要把艺人、音质、试听提示全堆到标题。|
|`artist`、`album`|均为字符串，最多 160 字，不是对象数组。艺人空时显示“未知歌手”。建议保留准确的主艺人和版本名。|
|`artistId`、`albumId`|各 120 字，供资料页路由。不要填写歌曲 ID 顶替。|
|`cover`、`coverHeaders`|绝对图片 URL 与可选请求头，宿主再包装为插件图片引用。不要回传 `idjimg` 等内部表示。|
|`duration`|**秒**，允许小数。历史兼容：大于 10000 才除以 1000。正好 10000 不会换算；短片段不要传毫秒。缺失为 0，长节目更适合听书协议。|
|`quality`|列表音质标签，最多 40 字，默认“标准”。不是请求枚举，也不会按标签在返回数组里自动选音质。|
|`entitlement`|`full` 完整、`preview` 试听、`unavailable` 列表映射为未知权益；其余默认完整。没有合法播放权时不要返回媒体地址。|
|`extraHash`|可选，最多 200 字，供 `play` 和 `lyrics` 关联原录音。缺失回传空串。不要依赖自定义 `extra` 对象被保留。|
|`lxPlatform`|可选兼容标识，最多 20 字、转小写；无对应平台时省略。原生插件不依赖这个字段。|
|`url`、`headers`|可选预解析直链。宿主可能**直接使用而不调用 `play`**。时效短、按用户授权或按音质解析的歌曲应省略 `url`，在 `play` 返回地址。|

宿主内部曲目 ID 为 `plugin:<插件ID>:<原始曲号>`，调用 `play/lyrics` 仍给原始曲号。不同插件即使都返回 `"42"` 也应各自解析。播放参数不保证再次附上 `albumId`、封面、原始响应或 `duration`；必要数据必须能靠 `id` 和 `extraHash` 查回。

## 4. 播放、音质与歌词

请求的 `quality` 只会使用以下四个 ID。插件自行在**已授权**规格中做选择，返回真实规格而非把请求值原样写成标签。

|请求 ID|含义|不应返回|
|---|---|---|
|`standard`|标准音质|默认上最高码率且伪称省流。|
|`exhigh`|高品质有损|把低码率源标 320k。|
|`lossless`|无损|有损转码后标无损。|
|`hires`|高解析度|把普通无损标成高解析度。|

```json
{"streams":[
  {"url":"https://media.example.org/t42.flac","quality":"FLAC","entitlement":"full"},
  {"url":"https://media.example.org/t42.mp3","quality":"标准","entitlement":"full"}
]}
```

1. 有顶层 `url` 时先试顶层，其次按顺序读 `streams` 的前 8 个对象。取**第一个合法 HTTP(S) 地址**，不逐条试听、不自动按 `quality` 排序，也不保证某地址播放失败后轮到下一条。要返回多候选，应把首选放在前面，避免顶层放旧直链。
2. 每个候选独立给 `headers`、`quality`（流内兼容 `name`）、`entitlement`。顶层头和权益不会自动继承给子流。质量文案由宿主追加来源名；插件不必重复。`play` 中只有 `preview` 会被识别成试听，**`unavailable` 加有效地址会被当成完整版**。不可用时抛业务错误，不返回误导地址。
3. 缓存、曲目直链、用户指定的解析优先级和其他已启用来源都可能影响最终路由。不要在插件内擅自搜索其他站点或播放相似歌曲。换质、重试可能再请求同一个 ID，不能依赖进程里只有一首“当前歌”。
4. `lyrics` 推荐返回对象：`lrc` 为原文，`tlyric` 为译文，`romalrc` 为音译；时间标签采用 `[mm:ss.xx]`。只交付有权分发的歌词，缺少附属轨就省略，不要发 HTML、逐行对象数组或把个人提示当歌词。浏览推荐时也可能只取歌词预览，不应改变播放状态。

## 5. 歌单、榜单和资料页

- **Chart**：`{id,name,subtitle?,updatedLabel?,cover?,coverHeaders?,tracks}`。ID、名称必填且各 120 字。`subtitle` 兼容 `updateFrequency`，更新提示各 60 字。曲目按榜位排序，宿主从榜封面与曲目补图；不另调 `chartDetail`。只返回一个排行榜 ID 而没有 `tracks` 不足以浏览榜单内容。
- **Playlist**：`{id,name,subtitle?,cover?,coverHeaders?,tracks?,trackCount?,playCountText?,isSubscribed?}`。ID 120、名称 160、说明 120、播放文案 40 字。推荐及搜索的内嵌 `tracks` 最多 200；`trackCount` 是总数提示，至少按已解析曲数显示。`isSubscribed` 为布尔。列表有曲目或提供 `playlistDetail` 且存在远端 ID 才能可靠打开；不应只给 `trackCount`。云歌单也要能以同一个远端 ID 查详情。
- **ArtistDetail**：`{id,name,cover?,coverHeaders?,bio?,hotSongs?,albums?}`。`bio` 最多 3000 字，`hotSongs` 兼容 `tracks`，上限 100 首。`albums` 前 50 个摘要 `{id,name,artist,cover?,coverHeaders?,yearText?,trackCount?}`，名称必需。简介、歌曲、专辑全空时整份资料视为无效。
- **AlbumDetail**：`{id,name,artist,artistId?,cover?,coverHeaders?,releaseDate?,company?,description?,tracks}`。`releaseDate` 40、`company` 120、`description` 3000 字。`tracks` 兼容 `items`，上限 200，清洗后为空则无详情。曲目应按盘号和曲序排好。两个资料接口缺主图时可取首曲封面。
- **云端同步**：登录配置见通用规范。`accountPlaylists` 真正空库返回 `{items:[]}`；鉴权或网络失败应抛错，不要以空库覆盖失败状态。该读取能力不等于插件可以操纵用户本地歌单或写回云端。

## 6. 可打包示例：搜索、榜单、歌单和按需播放

`manifest.json`：

```json
{
  "schema":1,"id":"org.example.music.demo","name":"音乐目录示例","version":"1.0.0",
  "author":{"name":"示例团队"},"type":"music","adult":false,"minAppVersion":"1.6.50",
  "entry":"main.js","permissions":{"media":["media.example.org"]},
  "capabilities":["search","charts","playlists","playlistDetail","play"]
}
```

`main.js`：

```js
const track = {id:"rec-42",title:"海岸采样",artist:"示例录音室",album:"环境记录",duration:95,entitlement:"full"};
const playlist = {id:"set-3",name:"沿海记录",trackCount:1};
export default {
  search({keyword="",page=1,limit=18}) {
    const match = [track.title,track.artist,track.album].some(value => value.includes(keyword.trim()));
    return {items:page === 1 && match && limit > 0 ? [track] : []};
  },
  charts({limit=10}) {
    return {items:[{id:"field",name:"环境录音榜",tracks:[track]}].slice(0,limit)};
  },
  playlists({limit=12}) {
    return {items:[playlist].slice(0,limit),personalized:false};
  },
  playlistDetail({id}) {
    if (id !== playlist.id) throw host.error("E_NOT_FOUND","歌单不存在");
    return {tracks:[track]};
  },
  play({id,quality}) {
    if (id !== track.id) throw host.error("E_NOT_FOUND","录音不存在");
    const lossless = quality === "lossless" || quality === "hires";
    return {url:lossless ? "https://media.example.org/rec-42.flac" : "https://media.example.org/rec-42.mp3",
      quality:lossless ? "FLAC" : "标准",entitlement:"full"};
  }
};
```

**验收路径**：搜索“海岸”得到 `rec-42`，榜单首项和 `set-3` 详情里的曲号应相同。`standard` 和 `lossless` 应得到不同候选，`hires` 降到普通无损时仍如实标 FLAC。真实接入后再验证试听、授权过期、无歌词、只搜歌单、清空关键词、同名不同录音、切源不抢播、恢复队列和另一插件的同曲号。示例只返回结构，不附带录音或歌词。
