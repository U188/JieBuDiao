# 戒不掉 插件规范 idj1（给写源的人看）

> 版本：idj1 草案 · 2026-11-10（UTC+8）。App 还没有实现，这份是要冻结的格式。
> 字段的完整类型标注见同目录 `idj-plugin.d.ts`，可运行的示例见 `manga18fx/`，检查和测试工具见 `harness/idj.mjs`。

## 1. 一个插件长什么样

```
manga18fx/
├── manifest.json   必须：身份、类型、权限、更新地址
├── main.js         必须：入口脚本（manifest.entry）
└── icon.png        可选
```

插件只有一个脚本文件（不支持 import，包括相对路径 import）。分发时打成 `.idjplugin`：一个 JSON 文件 `{"manifest": {...}, "files": {"main.js": "..."}}`（不是 zip，`files` 里只能有入口脚本）。也可以直接给 `manifest.json` 的网址，App 按 `entry` 把同目录的脚本一起下回来。

## 2. manifest.json 逐项说明

| 字段 | 必填 | 说明 |
|---|---|---|
| `schema` | ✓ | 固定 `1` |
| `id` | ✓ | 反向域名，全局唯一，如 `com.yourname.manga18fx`。装好后不能改，改了算另一个插件 |
| `name` / `version` | ✓ | 显示名；版本号 `x.y.z`，升级必须变大 |
| `author` | ✓ | `{ "name": "...", "contact": "..." }` |
| `type` | ✓ | `video` 长视频 · `shortdrama` 短剧（竖屏、多集） · `comic` 漫画 · `live` 直播 · `music` 音乐 · `novel` 小说（见 §6.6） · `audiobook` 听书（Android，见 §6.7） |
| `adult` | ✓ | 必须显式写 `true/false`。`true` 的插件只在「片源管理」打开成人内容并通过 Face ID 后才出现 |
| `minAppVersion` | ✓ | 低于这个版本的 App 拒绝安装。地址声明（`permissions.http` / `permissions.media` / `permissions.endpoints`）为信息性字段（见 §2.1），不因声明数量、缺失或未覆盖实际地址拒装，无需为此抬高此值 |
| `entry` | ✓ | 入口脚本文件名 |
| `permissions.http` | | 信息性声明（兼容保留）：建议仍按 `a.com` 或 `*.a.com` 写明插件预计请求的域名，便于用户在安装确认时了解。不再是放行条件：缺失、为空或未覆盖实际请求地址都不拒装、不拦截（见 §2.1） |
| `permissions.endpoints` | | 信息性声明（兼容保留）：可按 `[{ "scheme": "http", "host": "1.2.3.4", "port": 8080 }]` 写明预计直连的 IP + 端口，便于用户在安装确认时了解。不再是放行条件：不设数量上限，无需逐个授权/撤销，缺失、为空、声明多个或未覆盖实际地址都不拒装、不拦截（见 §2.1） |
| `permissions.media` | | 信息性声明（兼容保留）：可写明播放器/图片加载器预计访问的域名（CDN 常和网页不同），便于用户在安装确认时了解。不再是放行条件：不写、为空或未覆盖实际媒体地址都不拒装、不拦截；播放、图片、下载（含缓存预热）全路径不做地址拦截（见 §2.1） |
| `permissions.cloudflare` | | `true` = 允许 App 在后台浏览器里替它过 CF 验证；不以 `permissions.http` 声明域名为适用条件（见 §2.1） |
| `permissions.storage` | | `true` = 可用 `host.storage`（每插件 1MB，互相看不到） |
| `permissions.login` | | `true` = 支持通用账号登录与云同步（独立 Cookie Jar 持久化、可选二维码登录或独立浏览器 `loginUrl` 登录） |
| `permissions.cookieShare` | | 可选：同体系 Cookie 转发 `[{ "from": "a.com", "to": ["api.b.com"], "names": ["sessionid"] }]`；须声明 `permissions.login: true`。`from`/`to` 不再要求写进 `permissions.http`，转发不因域名未声明、明文 http、非标准端口或 IP/私网地址被拦截（见 §2.1）；JS 不可读取原始 Cookie |
| `loginUrl` | | 可选：网页登录入口；用于无二维码接口时的通用 WebView 登录或作为扫码登录兜底。不做地址拦截：明文 http、非标准端口、IP/私网地址、userinfo 或未声明域名均放行，不要求写进 `permissions.http`（见 §2.1） |
| `loginUserAgent` | | 可选：通用网页登录容器使用的 UA；缺省由平台提供。宿主不得按站点 ID 推断 UA |
| `loginInstructions` | | 可选：通用登录容器向用户显示的操作说明；缺省使用平台通用文案 |
| `cookieDomains` | | 可选：网页登录完成后从 WebView 捕获并双向同步到该插件 Jar 的域名声明；缺省兼容使用 `permissions.http`，宿主不得按站点 ID 猜测 Cookie 域 |
| `capabilities` | ✓ | 实现了哪些函数。video/shortdrama 至少 `detail`+`play`；comic 至少 `detail`+`pages`；novel 至少 `detail`+`chapters`+`content`（见 §6.6） |
| `homeGroup` | | 顶栏自动组声明：字符串 key 或 `{key, label?}`，如 `{"key":"live","label":"直播"}`、`{"key":"uhd","label":"4K"}`。首次安装时宿主按 key 把同组插件收进同一顶栏文件夹（同 key 只有一个组，组名以宿主注册表或首个声明的 label 为准）；更新改键时迁移，用户手动移出/解散后记住不再自动加入。不写这个字段的插件行为与旧版完全一致（平铺/Android 按类型折叠/手动建组）。key 归一化为小写，只许 `[a-z0-9_-]`、≤32 字符，非法值按未声明处理、不拒绝安装 |
| `settings` | | 让用户填的配置项，如镜像地址、API key：`[{ "key": "mirror", "name": "镜像", "type": "text\|select\|secret", "default": "..." }]`。`secret` 类型脚本只拿到句柄，见安全说明 |
| `update.url` | | 新版 manifest 的地址。必须是 https |
| `integrity` | ✓(打包时) | 每个文件的 `sha256-…`，由 `idj pack` 填写；`signature` 可选（作者 Ed25519 签名） |

**声明仍建议如实填写。** 安装时用户会看到完整列表并主动确认安装，这是地址访问唯一保留的授权环节；安装确认后不再按地址逐项授权或拦截，升级时地址声明增减也不再触发逐地址授权（见 §2.1）。

### 2.1 地址放行口径：安装确认后全不拦（Android 现状）

**总纲：用户主动确认安装插件后，插件的请求、播放、图片与下载全路径不做地址拦截。** 唯一保留的授权环节是用户主动安装确认；安装确认之后，不再有逐域名、逐端点或逐地址的授权弹窗，也没有撤销单个地址授权的环节。

全路径包括：`host.http` 请求（含每一跳重定向）、播放流（`streams` 及播放器拉取的 HLS 子列表/分段/密钥等后续请求）、图片（封面 `cover`、海报、blocks 图片、漫画页图等）、下载（含缓存预热），以及各类型插件返回的 `url`（音乐/小说音频/听书/直播/弹幕文件等）、`loginUrl` 与 `cookieShare` 转发。列表解析期与用户动作路径同一口径，不区分、不弹窗。

以下情形一律放行，宿主不因地址本身拦截：

- 私网/内网/保留地址，包括回环、链路本地、CGNAT 等，以及域名解析到私网地址；
- 网址携带 userinfo（如 `http://user:pass@host:port/`）；
- 未声明的域名或 IP 字面量，未声明、未逐个授权的端点；
- 非标准端口（任意合法端口 1–65535），明文 `http` 与 `https` 同等放行。

`permissions.http`、`permissions.media`、`permissions.endpoints` 等地址声明字段**保留兼容、仅为信息性**：建议仍如实填写（如 `"http": ["*.example.com"]`、`"endpoints": [{ "scheme": "http", "host": "1.2.3.4", "port": 8080 }]`），便于用户在安装确认时了解插件预计访问的地址；但它们不再是放行条件——缺失、为空、声明多个端点、或实际访问的地址未被声明覆盖，都不拒装、不拦截，也无需为地址声明抬高 `minAppVersion`。`host.http.allowed(url)` 等被动查询同样不以声明/授权状态为由返回拦截结论。

「放行」指宿主不做地址拦截，不保证源站可达、证书有效或协议受播放器/网络栈支持；网络不通、超时、非 2xx 等仍按 §6 的错误码处理。

**平台范围：Android 与 iOS 插件网络已同步此口径；desktop（桌面端）仍须按其实际实现验证。**

## 3. 要写哪些函数

`export default { ... }`，每个函数收**一个参数对象**，返回**普通对象**（可以 `async`）。

| 函数 | 参数 | 返回 | 何时调用 |
|---|---|---|---|
| `init` | `{}` | 无 | 每次加载插件 |
| `home` | `{}` | `{ categories, items? }` | 打开插件首页 |
| `category` | `{ id, page, filters }` | `{ items, page, hasMore }` | 分类翻页，`page` 从 1 开始 |
| `search` | `{ keyword, page }` | `{ items, page, hasMore }` | 全局搜索会并发调用所有开着的插件 |
| `detail` | `{ id }` | 视频：`{ title, cover, desc, lines:[{name, episodes:[{id,name}]}], blocks?, mode?, items? }`；漫画：`{ title, cover, desc, chapters:[{id,name}] }` | 进详情页或二级列表 |
| `play` | `{ line, episodeId, id }` | `{ streams:[{ url, format, headers, proxy? }], subtitles?, danmaku?, skip? }` | 点播放；`expiresAt` 到期前会再调 |
| `pages` | `{ chapterId }` | `{ images:[{ url, transform? }], headers? }`（图片 `url` 不做地址拦截：私网、userinfo、未声明域名/IP、非标准端口、明文 http 均放行，见 §2.1） | 漫画进章节 |
| `danmaku` | `{ episodeKey, episodeId, seriesId, id, line, title, episodeName, ep, url, from, to }` | `{ items:[{ time, text, color?, mode?, likes? }], truncated? }` 等 | 可选；支持独立 `danmaku()` 导出或由 `play()` 直接返回 |
| `filterPanel` | `{ genre? }` | `{ rows:[{ type, name, selectType?: "single"\|"multi"\|1\|2, items:[{ id, name }] }] }` | 可选；分类找片多维筛选面板（配合 `category({ id: "__filter", filters, offset, sessionId, seenIds })`） |
| `suggestions` | `{ keyword, limit? }` | `{ items:[{ id, title, cover?, remarks?, tags? }] }` | 可选；搜索输入联想 |
| `peopleRank` | `{ offset?, sessionId?, limit?, startRank? }` | `{ items:[{ id, name, avatar?, rank?, score?, intro?, subTitles?, change?, changeNum?, gender? }], rankDate?, hasMore, nextOffset?, sessionId? }` | 可选；演员/人物排行榜（剧星榜） |
| `person` | `{ id }` | `{ person:{ id, name, avatar?, role?, intro? }, related?:[...], works:[...], total? }` | 可选；演员/人物主页与参演作品（配合 `detail().cast`） |
| `authQrStart` / `authQrPoll` | `{}` / `{ token, extra? }` | `{ token, qrImage?, qrUrl?, expiresIn?, extra? }` / `{ status: "waiting"\|"scanned"\|"confirmed"\|"expired"\|"failed", message? }` | 可选（需 `permissions.login`）；纯 HTTP 扫码登录，宿主自动展示二维码并轮询 |
| `accountProfile` / `accountLogout` | `{}` | `{ loggedIn, id?, nickname?, avatar?, subtitle? }` / `{ ok }` | 可选（需 `permissions.login`）；查询登录态与退出登录（宿主同时清空 Cookie 与隔离 WebView） |
| `accountHistory` / `accountReportProgress` | `{ page? }` / `{ seriesId, episodeId, episodeNumber, positionMs, durationMs?, accumulatedMs? }` | `{ items:[{ seriesId, title, cover?, episodeNumber, episodeCount?, positionMs?, durationMs?, updatedAtMs? }] }` / `{ ok, message? }` | 可选（需 `permissions.login`）；云端观看历史拉取与播放进度上报（本地按 LWW 墓碑合并） |
| `accountFavorites` / `accountSetFavorite` | `{ page? }` / `{ seriesId, favorite }` | `{ items:[{ id, title, cover?, episodeCount?, remarks?, updatedAtMs? }] }` / `{ ok, message? }` | 可选（需 `permissions.login`）；云端收藏拉取与收藏状态同步 |

规则：
- **id 都是你自己定的字符串**，App 原样存、原样传回。不要把 cookie、token 塞进 id（会被存进观看历史）。
- 所有地址必须是 `http(s)` 绝对地址，相对地址自己补全。封面 `cover`、播放 `streams`、各类 `url` 等地址不做地址拦截（私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行，见 §2.1）。
- 列表里 `title` 和 `id` 不能空；没有封面就不写，别写占位图。
- 漫画 `chapters`、视频 `episodes` 一律**旧→新**。
- 出错用 `throw host.error('E_PARSE', '人能看懂的原因')`，不要吞掉错误返回空列表（空列表 App 会当成「真的没有」）。

分类对象支持可选的 `isHome: true`。当插件需要在最上方明确提供「首页」标签时，在对应分类上声明该字段；宿主不会再额外插入默认的「推荐」标签。未声明时行为与旧版完全一致。

分类对象还可选声明 `children`（子分类数组，同结构）与 `selectable`：
- 不写 `selectable` 时默认为 `true`，现有插件无需修改。
- `selectable: false` 表示该节点只用于展开子分类，宿主不会拿它的 `id` 调 `category()`，而是自动选中第一个子分类（记住上次选择时优先恢复）加载列表。
- 宿主最多展示 3 层分类，更深的层级会被截断；插件可用 `host.has('category.selectable')` 判断宿主是否支持分组，不支持时自行降级为扁平分类。

### 图文视频混合详情（可选）

视频插件的 `detail()` 可以额外返回 `blocks` 数组（纯只读声明式结构，不提供 DOM 或 WebView 能力）。App 严格按照数组顺序展示其中的文本、图片和视频卡片；旧插件不返回 `blocks` 时，100% 继续使用原来的 `desc / lines` 布局。使用 `blocks` 时，详情顶部不再显示独立的「立即播放」主按钮；视频块只显示封面与播放标识，绝不在详情页自动播放，用户点击后进入 App 现有的全屏播放器。

```js
blocks: [
  { type: 'text', text: '第一段正文' },
  { type: 'image', url: 'https://img.example.com/1.jpg', caption: '图片说明' },
  { type: 'text', text: '小标题', style: 'heading' },
  { type: 'video', url: 'https://cdn.example.com/1.m3u8', format: 'hls', poster: 'https://img.example.com/1.jpg', caption: '视频说明' },
  { type: 'image', url: 'https://img.example.com/2.jpg' },
  { type: 'text', text: '第二段正文' }
]
```

| 字段 | 说明 |
|---|---|
| `text.text` | 纯文本；保留换行。`style: "heading"` 使用标题样式，默认正文样式。 |
| `image.url` | 图片地址，不做地址拦截（私网、userinfo、未声明域名/IP、非标准端口、明文 http 均放行，见 §2.1）；`caption` 可选。`headers` 与 `transform` 沿用封面图片规则（支持 `aes` / `xor` / `stripes`）。 |
| `video.url` | 视频地址，不做地址拦截（私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行，见 §2.1）；`format` 可为 `hls` 或 `mp4`。可选提供 `poster`、`posterHeaders`、`posterTransform`、`headers`、`caption`（`poster` 同图片规则）。 |

约束：最多读取 80 个块；文本单块最多 12,000 字；图片和视频地址不做地址拦截（私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行，见 §2.1），详情/列表解析期与用户动作路径同一口径、不弹窗。单个块无效时 App 跳过该块，其余块正常渲染。

### 二级列表详情（可选）

App 点击任意卡片时都会先调用 `detail({ id })`，不会根据标题或封面猜测跳转类型。当 `detail()` 返回 `mode: "list"` 和有序 `items`（最多 120 条，沿用 `category()` 的条目结构与内容过滤规则）时，App 显示单列子列表卡片，隐藏顶部「立即播放」按钮；点击子卡片继续走同一个 `detail()` 流程，可递归打开下一级列表、图文混排详情或普通视频详情。未返回 `mode: "list"` 或无有效条目时按普通详情页处理，旧插件完全不受影响。

```js
return {
  title: '年度专题合集',
  mode: 'list',
  items: [
    { id: '/item/101', title: '第一篇', cover: 'https://img.example.com/101.jpg', remarks: '图文' },
    { id: '/item/102', title: '第二篇' }
  ]
};
```

## 4. 播放怎么描述（插件不碰播放器）

插件只告诉 App **去哪取、带什么请求头、要不要本地代理做什么处理**。播放、倍速、画质切换、预缓冲、弹幕渲染、字幕渲染、横竖屏，全在 App 里，插件不能也不需要控制。

```js
return {
  streams: [{
    name: '1080P', url: 'https://cdn.example.com/x/index.m3u8', format: 'hls',
    headers: { Referer: 'https://example.com/' },
    proxy: { stripFakeHeader: 'auto' }          // TS 段前有假 PNG 头时
  }],
  subtitles: [{ url: 'https://example.com/a.vtt', lang: 'zh', format: 'vtt' }],
  skip: { introEnd: 90 }
};
```

`proxy` 能声明的处理（都由 App 原生代码执行，插件不在播放热路径里跑代码）：`stripFakeHeader`（去假头）、`hlsKey`（覆盖 AES-128 key）、`segmentDecrypt`（分段解密）、`drm: {type:'cenc-ctr', key}`（CENC MP4 解密）、`rewriteHosts`（段地址换 CDN）、`parallelRange: {connections, blockBytes}`（渐进式文件按块并发拉取、按序回送；上游不支持 Range 时自动回落单连接，未实现该声明的宿主忽略它）。

流对象还可带 `width`/`height`（整数，像素）：宿主原样透传到流模型，插件应只在有实测依据时填写（如文件名/转码响应中的分辨率），不要凭码率猜测。

图片同理：`transform: {type:'stripes', segments: 10}` 让 App 原生把打乱的横条拼回去（18comic 这类）；`{type:'aes', ...}` 解密加密图片（黄果封面这类）。

播放流 `streams`、图片（封面 `cover`/海报/漫画页图）与下载（含缓存预热）地址不做地址拦截：私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行，每一跳重定向与 HLS 子列表/分段/密钥等后续请求同口径（见 §2.1）。唯一保留的授权环节是用户主动安装确认，列表解析期与用户动作路径均不逐地址弹窗。

### 4.1 三方插件弹幕接口（参考红果插件实现）

插件可以通过以下**任一方式**接入 App 原生弹幕层（支持竖屏短剧与横屏长视频、字号/透明度/区域/屏蔽词/重复合并全套能力）：

1. **方式 A：导出 `danmaku(arg)` 函数（推荐，与 `iDuanJu-plugins/sources/hongguo/main.js` 一致）**
   - 在 `manifest.json` 的 `capabilities` 中加入 `"danmaku"`（未写但脚本实际导出了 `danmaku` 函数也会自动识别）。
   - App 播放分集时会调用 `danmaku(arg)`，入参同时提供：
     - `episodeKey` / `episodeId`：当前集 ID（与 `play()` 的 `episodeId` 相同）
     - `seriesId` / `id`：剧集 ID（与 `detail()` / `play()` 的 `id` 相同）
     - `line`：当前线路名称；`title`：剧名；`episodeName`：分集标题；`ep`：集数序号（从 1 开始）；`url`：当前选中的视频流地址
     - `from` / `to`：起止秒数（全量拉取时均为 `0`）
   - 支持的返回格式（上限 12,000 条，自动去重与按时间排序）：
     ```js
     // 1) 标准结构化列表（红果插件同款）
     return {
       items: [
         {
           time: 12.5,          // 秒（也兼容毫秒字段 progress: 12500）
           text: '前方高能',     // 弹幕文本（<=200 字）
           color: '#FFFFFF',    // 可选：#RRGGBB 或十进制整数如 16777215
           mode: 'scroll',      // 可选：'scroll' | 'top' | 'bottom'（或 B 站 1/5/4）
           likes: 0             // 可选：点赞数（>=50 高亮加粗）
         }
       ],
       truncated: false
     };

     // 2) 直接透传 B 站 XML 或弹弹Play / DPlayer JSON 文本
     const res = await host.http.get('https://comment.example.com/123.xml');
     return { xml: res.body };

     // 3) 返回弹幕文件地址（不做地址拦截，见 §2.1；自动附带插件 Cookie 与自定义请求头）
     return { url: 'https://comment.example.com/123.xml', headers: { Referer: 'https://example.com/' } };
     ```

2. **方式 B：在 `play()` 返回值中直接附带 `danmaku` 字段**
   - 适合在解析播放地址时就能一并拿到弹幕链接或内联弹幕数据的站点：
     ```js
     return {
       streams: [{ name: '1080P', url: m3u8Url, format: 'hls' }],
       danmaku: 'https://comment.example.com/ep1.xml' // 或 { url, headers } / { items: [...] } / { xml: '...' }
     };
     ```

3. **直播实时弹幕（Android，`type: "live"`）**：在 `play()` 中与 `streams` 同级返回 `liveDanmaku: { protocol, roomId, wsUrl?, params? }`，无需导出同名函数。有效声明优先于点播弹幕；无效声明不影响取流。仅此原生长连使用独立的 WSS 域名和端口限制，不套用 §2.1 的 HTTP 放行规则。详见[实时弹幕宿主适配规格](REALTIME_DANMAKU_HOST_SPEC_ZH.md)。

## 5. 宿主能力 host.*

| 能力 | 说明 |
|---|---|
| `host.http.request(o)` | 唯一的联网方式。不做地址拦截：私网/内网/保留地址、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行，重定向落点同口径（见 §2.1）；`permissions.http`/`permissions.endpoints` 声明仅为信息性，不是放行条件。自动带本插件自己的 cookie（及声明的 `cookieShare` 规则）。支持 `direct: true` 绕过系统代理直连上游。`cloudflare:'auto'` 时遇到 CF 会由 App 在本插件专用的后台浏览器里过验证再重试 |
| `host.html.parse(text)` | 原生 HTML 解析，`select(css)` / `selectFirst(css)` / `text()` / `attr()` / `html()`。比在 JS 里用正则快得多 |
| `host.crypto.*` | md5 / sha1 / sha256 / hmac / aes(cbc/ecb/ctr/gcm) / rsa 公钥加密与验签 / 随机数 / `ecdh`（见下） |
| `host.crypto.ecdh.keygen(o?)` / `host.crypto.ecdh.derive(o)` | 两阶段 P-256 ECDH，时序与「先把本端公钥发给服务端、收到服务端公钥后再算共享密钥」的握手一致。第一阶段 `keygen({ curve? })`：宿主生成临时密钥对并**保留私钥**，返回 `{ handle, publicKey }`（`publicKey` 为未压缩 65B 公钥的 base64，`handle` 为不透明句柄）；插件先把 `publicKey` 发给对端。第二阶段 `derive({ handle, peerPublicKey, curve? })`：`peerPublicKey` 为之后收到的对端 SEC1 公钥 base64，未压缩 65B（`0x04‖X‖Y`）或压缩 33B（`0x02/0x03‖X`）均可；返回 `{ sharedSecret }`（32B 共享密钥的 base64，共享点的 X 坐标左补零），与对端用首个 `publicKey` 算出的共享密钥一致。`curve` 可省略，写了只能是 `P-256`/`secp256r1`/`prime256v1`。私钥不出宿主、不落盘；`derive` 成功后句柄即销毁、不可复用（对端公钥不合法被拒时句柄保留，可修正后重试）；句柄 5 分钟过期、同时最多保留 8 个（超限淘汰最旧），过期/未知句柄抛错、须重新 `keygen` 重新握手。用 `host.has('crypto.ecdh')` 探测；旧的一次性 `host.crypto.ecdh({ peerPublicKey })` 形态已移除（它返回的公钥对应私钥已被丢弃，无法完成上述时序） |
| `host.codec.*` | base64、hex、gunzip、`deflate`/`inflate`（见下）、`unpackPacker`（解 `eval(function(p,a,c,k,e,d)…)`，纯字符串替换，不执行） |
| `host.codec.deflate(o)` | 压缩。入参 `{ data, format?, level?, strategy?, in?, out? }`：`data` 为待压缩字节的编码字符串；`format` 为 `zlib`（带头，缺省）/`raw`（无头）/`gzip`；`level` 为 0–9 整数（缺省 6）；`strategy` 为 `default`（缺省）/`rle`/`filtered`/`huffman_only`（`rle` 宿主按默认策略产出合法 deflate 流，不保证与 zlib 的 RLE 输出逐字节一致）；`in`/`out` 为 `data`/返回值的编码，只接受 `base64`（缺省）或 `hex`。返回压缩后字节按 `out` 编码的字符串。用 `host.has('codec.deflate')` 探测 |
| `host.codec.inflate(o)` | 解压。入参 `{ data, format?, in?, out? }`：`format`/`in`/`out` 同 `deflate`（`format` 缺省 `zlib`，须与压缩时一致）。返回解压后字节按 `out` 编码的字符串。解压输出上限 16MiB，超限、数据损坏/截断或需要预置字典时抛错（防 zip bomb）。用 `host.has('codec.inflate')` 探测 |
| `host.m3u8.parse` | 解析 master/media playlist，地址自动补全 |
| `host.storage` | 本插件私有 KV（需 `permissions.storage`） |
| `host.settings` | 用户在插件设置里填的值 |
| `host.log` | 写入本插件日志（「片源管理 → 插件 → 日志」可看） |
| `host.error(code, msg)` | 构造标准错误 |

**没有的东西**：`eval` / `new Function` / 动态 `import()`、`fetch` / `XMLHttpRequest` / `WebSocket`、`document` / `window`、文件系统、剪贴板、通知、打开网页、Telegram/红果/其他插件的任何数据。

## 6. 错误码

| 码 | 含义 | App 怎么处理 |
|---|---|---|
| `E_NETWORK` / `E_TIMEOUT` | 网络不通 / 超时 | 提示重试，可自动换镜像（如果插件设置里有） |
| `E_HTTP` | 非 2xx | 显示状态码 |
| `E_CF_REQUIRED` | 后台过不了 CF | 弹出「去验证」 |
| `E_LOGIN_REQUIRED` | 需要登录 | 有 `login` 权限时弹出登录页 |
| `E_PARSE` | 页面结构变了 | 提示「源可能失效，去更新」 |
| `E_NOT_FOUND` / `E_GEO` / `E_RATE_LIMIT` | 不存在 / 地区限制 / 被限流 | 原样提示 |
| `E_UNSUPPORTED` | 这个操作本插件不支持 | 隐藏入口 |
| `E_PERMISSION` | 访问了未获授权的宿主能力（地址访问不再触发此错误：私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行，见 §2.1） | 宿主抛出，记日志 |
| `E_INTERNAL` | 其他 | 显示消息 |

### 6.5 音乐插件（`type: "music"`）标准导出接口

音乐插件至少导出 `play`，其余能力按需声明在 `capabilities`：

| 导出函数 | 入参 | 返回结构 |
| :--- | :--- | :--- |
| `play`（必需） | `{ id, title?, artist?, quality?, extraHash? }` | `{ url, headers?, quality?, entitlement?: "full"\|"preview" }` 或 `{ streams: [...] }`（`url`/`streams` 地址不做地址拦截：私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行，见 §2.1） |
| `search` | `{ keyword, page?, limit? }` | `{ items: [Track] }` |
| `trackDetail` | `{ id }` | `Track`；Android 可选，用于搜索候选的完整版本名、真实时长与 `extraHash`，返回 ID 必须与请求一致 |
| `charts` | `{ limit? }` | `{ items: [{ id, name, subtitle?, updatedLabel?, cover?, tracks: [Track] }] }` |
| `playlists` | `{ limit? }` | `{ items: [{ id, name, subtitle?, cover?, trackCount?, playCountText?, tracks?: [Track] }], personalized? }` |
| `searchPlaylists` | `{ keyword, page?, limit? }` | `{ items: [{ id, name, subtitle?, cover?, trackCount?, playCountText?, tracks?: [Track] }] }`（在线搜索歌单，点开后复用 `playlistDetail`） |
| `playlistDetail` | `{ id }` | `{ tracks: [Track] }` |
| `daily` | `{ limit? }` | `{ items: [Track], personalized? }` |
| `fm` | `{ limit? }` | `{ items: [Track], personalized?, sourceLabel? }` |
| `lyrics` | `{ id, title?, artist?, extraHash? }` | `{ lrc, tlyric?, romalrc? }` 或直接返回 LRC/KRC 字符串 |
| `artist` | `{ id?, name }` | `{ id, name, cover?, bio?, hotSongs: [Track], albums: [{ id, name, artist?, cover?, yearText?, trackCount? }] }` |
| `album` | `{ id?, name, artist? }` | `{ id, name, artist?, artistId?, cover?, releaseDate?, company?, description?, tracks: [Track] }` |
| `accountPlaylists` | `{}` | `{ items: [{ id, name, subtitle?, cover?, trackCount?, isSubscribed?, tracks?: [Track] }] }`（登录账号云歌单同步） |

其中 `Track` 字段：`{ id, title, artist, album?, cover?, duration?, quality?, entitlement?, url?, headers?, artistId?, albumId?, extraHash?, lxPlatform? }`；若设置 `lxPlatform`（如 `"wy"` / `"tx"` / `"kg"`），用户额外导入的洛雪自定义音源脚本（`.js`）可自动对该插件曲目提供补充解析。

歌曲时长未知时省略或返回 0，不使用固定占位秒数；完整版本名称（Remix、Live 等）应保留。Android 自动跨源匹配会比较歌手、版本和真实时长，必要时调用 `trackDetail` 补齐。只有兼容平台的已启用洛雪脚本才能解析该平台 ID；自动匹配到其他平台后使用新平台 ID，不重新标记原 ID。

## 6.6 小说插件（`type: "novel"`）标准导出接口

小说插件承载**发现/榜单 → 搜索 → 详情与目录 → 正文**的完整阅读链路，并可选接入只读书评/段评与听书音频。三端（Android / iOS / PC）共用同一份契约，宿主只维护 idj1 契约，站点协议留在插件里独立更新。

**必需能力**：`detail`、`chapters`、`content`（`chapters` 单独拆出的原因是千章长篇需要按需加载目录）。

**可选能力**：`home`、`category`、`filterPanel`、`search`、`suggestions`、`contentBatch`、`reviews`、`paragraphComments`、`audioPlay`；账号与云书架（须 `permissions.login: true`）：`authQrStart`、`authQrPoll`、`accountProfile`、`accountLogout`、`accountBookshelf`、`accountSetBookshelf`、`accountReportNovelProgress`。

| 导出函数 | 入参 | 返回结构 |
| :--- | :--- | :--- |
| `home` | `{}` | `{ categories: [{ id, name, group?, isRank? }], items?: [NovelItem] }`（`items` 为空时宿主自动拉第一个分类） |
| `category` | `{ id, page, filters?, offset?, sessionId? }` | `{ items: [NovelItem], page, hasMore, nextOffset?, sessionId? }` |
| `search` | `{ keyword, page, offset? }` | `{ items: [NovelItem], page, hasMore }` |
| `suggestions` | `{ keyword, limit? }` | `{ items: [{ id, title, author?, cover?, remarks? }] }` |
| `detail` | `{ id }` | `{ id, title, author?, cover?, desc?, status?: "ongoing"\|"completed", wordCount?, score?, tags?, chapterCount?, latestChapter?, supportsAudio?, chapters?: [ChapterItem] }` |
| `chapters` | `{ id, page?, cursor? }` | `{ chapters: [ChapterItem], hasMore?, nextCursor? }`；不分页时一次返回全部 |
| `content` | `{ bookId, chapterId }` | `{ title?, paragraphs?: [{ index, text, commentCount? }], text?, images?: [{ url, headers? }], authorNote? }` |
| `contentBatch` | `{ bookId, chapterIds: [string] }` | `{ chapters: [{ chapterId, paragraphs?, text?, images? }] }`（预取用；不支持时宿主逐章调用 `content`） |
| `reviews` | `{ bookId, page?, cursor? }` | `{ items: [{ id, author, avatar?, rating?, content, likes?, createdAtMs? }], hasMore, nextCursor? }` |
| `paragraphComments` | `{ bookId, chapterId, paraIndex, cursor? }` | `{ items: [{ id, author, avatar?, content, likes?, createdAtMs? }], hasMore, nextCursor? }` |
| `audioPlay` | `{ bookId, chapterId, toneId? }` | `{ url, headers?, format?, durationMs?, tones?: [{ id, name }] }`（`url` 不做地址拦截：私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行，见 §2.1） |
| `accountBookshelf` | `{ page?, group? }` | `{ groups?: [{ id, name, count? }], items: [{ id, title, author?, cover?, groupId?, groupName?, pinned?, sortOrder?, latestChapter?, chapterId?, chapterIndex?, progressRatio?, addedAtMs?, updatedAtMs?, readAtMs? }], hasMore? }` |
| `accountSetBookshelf` | `{ bookId, inShelf, groupId? }` | `{ ok, message? }` |
| `accountReportNovelProgress` | `{ bookId, chapterId, chapterIndex, progressRatio?, readAtMs? }` | `{ ok, message? }` |

数据结构：

```js
NovelItem  = { id, title, author?, cover?, coverHeaders?, remarks?, desc?, tags?: [string], status?, chapterCount?, score?, latestChapter? }
ChapterItem= { id, title, index?, volume?, isVip?, wordCount?, updatedAtMs? }
```

规则（与视频/漫画一致的部分不再重复）：

- `chapters` 一律**旧 → 新**；`index` 缺省时宿主按返回顺序编号。目录超过一页时用 `page`/`cursor` 续拉，`hasMore` 必须准确，否则书架上会缺章。
- `content` 的正文二选一：`paragraphs`（推荐，段评按 `index` 绑定）或 `text`（整段纯文本，宿主自行分段）；两者都为空视为**解析失败**，请 `throw host.error('E_PARSE', …)`。
- `isVip` 章节若当前账号/游客无权访问，直接 `throw host.error('E_LOGIN_REQUIRED', …)` 或 `E_NOT_FOUND`。**插件不得内置绕过付费/会员校验的逻辑**，只展示当前身份本就有权访问的内容。
- `reviews` / `paragraphComments` **只读**：不发评、不点赞、不签到、不刷阅读时长。
- 封面 `cover`/插图/音频地址不做地址拦截：私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行（见 §2.1）；小说音频（`audioPlay`）的初始地址、每一跳重定向与 HLS 子列表/分段/密钥等后续请求同口径。带防盗链时在 `coverHeaders`/`headers` 里声明允许的请求头（`referer`/`user-agent`/`origin`/`accept`/`accept-language`）。
- 章节正文只在 **App 私有缓存目录**落地（单本清理、预取开关、阅读时前向预取 N 章都由宿主控制）；**不提供 TXT / EPUB 导出**，换设备只同步书架元数据与阅读进度。
- 阅读进度上报按宿主节流（默认 30 秒一次 + 退出阅读器时一次），插件不要自行计时或在 `content` 里上报。

账号书架合并口径（宿主侧，插件不需要实现）：

- 书架条目以 `id` 为键与本地 `web|plugin:<pluginId>|<bookId>` 合并，`readAtMs`/`updatedAtMs` 比本地新时才覆盖阅读位置。
- 本地移出书架时写入 LWW 墓碑并异步调用 `accountSetBookshelf({ inShelf: false })`，避免云端删书回弹。
- 云端拉取失败必须在 UI 显示「同步未生效：原因」，不静默吞错。

可运行的参考实现：`examples/plugins/novel-fanqie/`（番茄小说，只读、无登录）。三端宿主对 `type: "novel"` 的桥接分别见 iOS `STV/Plugins/PluginNovel.swift`、Android `core/.../plugin/PluginNovel.kt`、PC `desktop/rust/src/novel.rs`。

## 6.7 听书插件（`type: "audiobook"`，Android）

独立听书模块使用音频书籍契约。当前仅 Android 实现，iOS/桌面端和旧版 Android 会拒绝未知类型；不要将听书插件标为 `music` 或 `novel` 来规避类型校验。App 不内置听书源，用户通过现有插件管理导入 `.idjplugin` 文件、manifest 链接或 JSON 包。

必需能力：`detail`、`chapters`、`play`。可选能力：`home`、`category`、`search`、`filterPanel`。没有搜索能力时隐藏搜索入口；没有 `home` 时该插件页面显示占位说明，其他插件页面不受影响。分类、子分类、推荐分区的名称与归属全部由插件决定，宿主不内置任何题材或固定栏目。纯音频插件无需提供小说 `content`。

Android 宿主提供「全部源 / 当前插件」搜索，按插件分组并独立分页。manifest 可选字符串 `searchNotice` 用于说明实际搜索范围，宿主最多显示 300 字；仅支持部分目录检索的插件应明确说明，未提供该字段的旧插件保持兼容。

| 函数 | 参数 | 返回 |
|---|---|---|
| `home` | `{}` | `{ categories: [AudiobookCategory], sections?: [AudiobookSection], items?: [AudiobookItem] }`；推荐只返回导航，宿主自动按需加载首个分类 |
| `category` | `{ id, page, cursor? }`，页码从 1 开始 | `{ items: [AudiobookItem], hasMore?, page?, nextCursor? }` |
| `search` | `{ keyword, page }`，页码从 1 开始 | `{ items: [AudiobookItem], hasMore }` |
| `detail` | `{ id }` | `AudiobookItem`（`id` 必须与请求一致，可省略由宿主补齐） |
| `chapters` | `{ id, page, cursor? }` | `{ chapters: [AudioChapter], hasMore?, nextCursor? }` |
| `play` | `{ bookId, chapterId }` | `{ url, headers?, format? }`，`format: "hls"` 可用于没有 `.m3u8` 后缀的 HLS 地址 |

```js
AudiobookItem = { id, title, author?, narrator?, cover?, coverHeaders?, desc?, chapterCount? }
AudiobookCategory = { id, name, group?, isRank?, children?: [AudiobookCategory] }
AudiobookSection = { id, title, items: [AudiobookItem], categoryId? }
AudioChapter = { id, title, durationMs?, isVip? }
```

分类树允许嵌套；同一分区或分类可被多个入口引用，宿主按 `id` 保留每页的独立位置。分区 `categoryId` 和 `category({ id })` 的输入为不透明字符串，插件自行解析为题材、频道或筛选条件；`hasMore` 为 `true` 时必须能继续返回新页，重复游标或重复内容会中断加载并提示更新插件。

与小说发现页一致，平面分类的 `group` 会生成一级栏目、组内分类作为二级选项；无 `group` 的树形分类则由父级生成栏目、子节点生成二级选项，深层节点仍可继续进入。`isRank: true` 只用于明确的有序榜单，不能根据标题猜测排名。`home()` 没有推荐书籍时宿主会自动拉首个分类，插件无需串行抓取所有栏目才能打开页面。

- 书籍、章节 ID 为稳定、不透明字符串，不得塞入 Cookie/token 或短期签名地址。进度按插件＋书籍保存，恢复时以章节 ID 定位，目录序号不作为替代身份。
- 目录必须按旧到新返回；正倒序仅影响界面展示，自动连播仍按原目录顺序。单页最多 5000 章，建议分页 50–200 章。宿主按需续拉目录，重复页、重复游标且仍声称有后续时报告错误，不把缺章伪装成完整目录。
- `play` 返回的音频地址不做地址拦截：私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行（见 §2.1）；音频重定向、HLS 子列表、分段、密钥及下载/缓存预热同口径。允许的请求头沿用 `PluginOut.headers`；登录凭据由宿主隔离 Cookie Jar 注入。
- `isVip` 只是章节标记，不代表当前用户有权播放；需要登录/购买的章节应返回现有标准错误码，不得绕过访问控制。
- 播放、倍速、后台服务、锁屏控制、每 5 秒及暂停/切章进度落盘、睡眠定时均由宿主管理。音频 URL 不持久化，恢复时重新调用 `play`。
- 听书历史、收藏、已听章节与倍速保存在 Android 本机，并随 Android 完整备份/WebDAV 合并。历史和收藏删除带时间戳墓碑，防止旧备份恢复已删除项。已听章节仅由宿主在自然播放结束时记录，插件无需上报；尚无 iOS/桌面端听书进度契约。

本模块单元验证：在 `android/` 执行 `./gradlew :core:test --tests '*PluginAudiobookTest'`。核心契约测试不代表第三方源已完成实际播放验证。

## 6.8 直播插件（`type: "live"`，iOS / Android / 桌面）

直播插件出现在**首页顶栏频道**（与短剧、长视频插件并列，自动建组时归入「直播」），不占底部 Tab，也不进入 TVBox 页。播放复用宿主视频播放器的直播模式：无进度条、无倍速，「线路」按钮切换清晰度，不记录播放进度。官方四个直播插件已在 manifest 声明 `homeGroup: {key:"live", label:"直播"}`，安装即自动成组（三端一致）；未声明的 `type:"live"` 插件在 Android 仍按类型自动折叠（≥2 个），iOS/桌面走手动一键按类型建组，旧宿主忽略该字段。

必需能力（安装校验）：`play`。`detail` 为运行时必需（缺失时打开房间将报错）。可选：`home`、`category`、`search`、`danmaku`；仅声明了 `home` 的直播插件会出现在首页频道。

| 函数 | 参数 | 返回 |
|---|---|---|
| `home` | `{}` | `{ categories?: [Category], items?: [Room] }`，同视频插件 |
| `category` | `{ id, page }` | `{ items: [Room], hasMore }` |
| `search` | `{ keyword, page }` | `{ items: [Room], hasMore }` |
| `detail` | `{ id }` | `{ title, cover?, author?(主播), desc?, live: true, lines: [{ name: "直播", episodes: [{ id, name: "直播中" }] }], related?: [Room] }` |
| `play` | `{ id, episodeId, line }` | `{ streams: [{ name: "原画", url, format: "flv"\|"hls", headers? }], expiresAt?, liveDanmaku? }` |

```js
Room = { id, title, cover, author?, remarks?: "在线 1.2万", orientation: "landscape" }
```

- 分类层数由插件通过 `children` 自行定义（`home` 返回的 `categories` 可嵌套，每项 `{ id, name, children?, selectable? }`），宿主最多展示 3 层、超过部分截断；`selectable: false` 的节点只展开子分类，宿主自动选中第一个子分类加载房间列表。
- 房间 `id` 为稳定不透明字符串，不得包含签名或 token；流地址每次 `play` 现取，宿主不缓存、不持久化。
- `streams` 按清晰度从高到低排列，`name` 即界面显示的清晰度名；地址不做地址拦截（私网、userinfo、未声明域名/IP、未授权端点、非标准端口、明文 http 均放行；本口径为 Android 现状，iOS/desktop 未同步、存在平台差异，见 §2.1），FLV 由宿主自动交给 FFmpeg 内核播放。
- 主播未开播时 `play` 返回 `E_NOT_FOUND`（消息如「主播未开播」）；需要登录才有的清晰度应只在登录后返回，不得绕过平台权限。
- 打开房间时宿主拉取 `detail` 获取线路与 `related` 频道列表，详情页以频道列表呈现；`related` 用于播放器内上下滑换台（最多 60 条）。
- 沙箱不提供 WebSocket。用 `host.has('liveDanmaku')` 探测宿主桥接，在 `play()` 中声明斗鱼或虎牙实时源；接入示例、参数与限制见[实时弹幕宿主适配规格](REALTIME_DANMAKU_HOST_SPEC_ZH.md)。`danmaku` 仍仅用于 HTTP 弹幕。
- 旧宿主不认识直播桥接时会忽略该插件；需兼容旧版可另发 `type: "video"` 版本。

## 7. 只支持 idj1 格式

App 只接受本规范（idj1）的插件，不提供 FongMi / 影视TV（CatVod）兼容模式；manifest 里出现 `compat` 且不是 `idj1` 会被拒绝安装。老脚本需要按本规范改写（函数名和返回结构见上文）。苹果 CMS 采集站（`/api.php/provide/vod/`）不需要脚本：App 内置通用适配器，在「我的 → 插件 → 采集站」里填接口地址，或写进订阅列表的 `cms` 数组。

可从插件导入入口选择 TVBox JSON 配置。App 只映射 `sites` 里 `type: 1` 且 `api` 可规范化为公网 HTTPS 的站点到内置苹果 CMS 适配器，并逐个请求分类接口验证；单次最多处理 50 个站点。其它 type、无效/重复地址会跳过。`spider`/JAR、CatVod JavaScript、Python spider、直播规则和解析器不会下载或执行，也不因此获得兼容支持。映射后的 MacCMS API 仍受本应用安全检查及只播放直链 m3u8/mp4 的限制。

订阅列表格式：`{"name": "...", "plugins": [{"id","name","manifest","type","adult","version","description","hash"?}], "cms": [{"name","api","adult"}]}`，`manifest` 可以是相对订阅地址的路径。可选 `hash` 为入口脚本的 `sha256-<base64>`（与 manifest `integrity` 同算法）：宿主在版本相同时凭它识别同版本内容更新（界面显示“内容有更新”），缺失时仅按版本号判断。

## 8. 写完怎么自测

```
cd harness && npm i && node idj.mjs validate ../你的插件
node idj.mjs test ../你的插件 搜索词
```

`validate` 查 manifest 格式、禁用写法（eval / fetch / require / window…）；地址声明（`permissions.http` / `permissions.media` / `permissions.endpoints`）仅为信息性，脚本访问未声明域名/IP 不算校验失败（见 §2.1）。`test` 在和 App 同样的限制下（无 eval 等沙箱限制；地址不做拦截）实际跑 home → category → search → detail → pages/play，并校验返回结构。App 里也会有同样的「插件调试」页。
