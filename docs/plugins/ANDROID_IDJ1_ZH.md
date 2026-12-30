# Android idj1 通用规范：从单文件到发布

[总目录](README.md) · [视频](VIDEO_IDJ1_ZH.md) · [音乐](MUSIC_IDJ1_ZH.md) · [小说](NOVEL_IDJ1_ZH.md) · [听书](AUDIOBOOK_IDJ1_ZH.md) · [赛事](SPORTS_IDJ1_ZH.md)

以 `133127b` 的 Android 实现为准。以下区分三层：**安装校验**（不满足会拒绝）、**运行契约**（不满足可能显示为空或播放失败）、**作者建议**（保证升级和用户体验）。

## 1. 文件布局和入口

开发目录放两个 UTF-8 文件：`manifest.json` 和它引用的 `main.js`。发布形态任选：

|形态|内容|使用方式|
|---|---|---|
|单文件 `.idjplugin`|JSON 对象 `{ "manifest": <清单对象>, "files": { "main.js": <脚本完整字符串> } }`|本地文件安装，或托管该文件并导入链接。**不是 ZIP**，清单不是 JSON 字符串。|
|托管清单|清单和入口 JS 在同一 URL 目录|导入清单 URL，宿主相对该 URL 解析 `entry`，下载后组包。|
|订阅索引|`plugins` 数组，见第 8 节|订阅用于发现与更新，不等于安装或启用所有条目。|

只执行 `files[manifest.entry]`。开发时可以分模块，发布前必须打成一个无需加载器的 JS；不能指望 `files` 中其他文件可被 `import`、`require` 或本地路径访问。不要把 `.idjplugin` 放进 APK；用户在插件管理中安装。

## 2. manifest.json

下面是带可选项的完整清单示意。若直接使用某一分册的脚本，请配套使用该分册的清单，不要照抄这里的能力表。

```json
{
  "schema": 1,
  "compat": "idj1",
  "id": "org.example.cinema",
  "name": "示例影库",
  "version": "1.0.0",
  "author": {"name": "示例团队"},
  "description": "提供已授权的影片目录和点播服务",
  "type": "video",
  "adult": false,
  "minAppVersion": "1.6.50",
  "entry": "main.js",
  "permissions": {
    "http": ["api.example.org"],
    "media": ["img.example.org", "media.example.org"],
    "storage": true,
    "login": false,
    "cloudflare": false
  },
  "capabilities": ["home", "category", "search", "detail", "play"],
  "settings": [
    {"key":"region", "name":"地区", "type":"select", "options":["全部","本地"], "default":"全部"}
  ],
  "update": {"url":"https://api.example.org/plugins/cinema/manifest.json"}
}
```

### 2.1 必填与格式

|字段|约束 / 用途|
|---|---|
|`schema`|数字 `1`，不是字符串 `"idj1"`。可选 `compat` 如写只能用 `"idj1"`。|
|`id`|最多 100 字符，正则 `^[a-z0-9]+(\.[a-z0-9-]+){2,}$`，至少三段。是安装、存储和内容身份的根。不能随版本更名。|
|`name`、`author.name`|非空；名称最多 40 字。`author` 必须为对象。`description` 可选，写来源和实际支持范围。|
|`version`|三段整数 `x.y.z`，按数字逐段比。发布用非负整数，不加 `v`、日期后缀或预发布标签。|
|`minAppVersion`|一至三段数字。与 `PluginManifest.APP_VERSION` 比较；当前是 **`1.6.50`**，不是 APK 的 `versionName` `1.0.31-android`。填经验证支持的最低版本，勿虚报向下兼容。|
|`type`|精确小写类型，见[能力表](README.md)。一个包只能有一种类型。|
|`adult`|必填布尔值，按内容如实声明；宿主仍可过滤内容和入口。|
|`entry`|同目录文件名，正则 `^[A-Za-z0-9_-]+\.js$`，区分大小写，无路径、无查询串。|
|`permissions`|必填对象。无网络、无存储的本地夹具可用 `{}`。|
|`capabilities`|字符串数组，放**导出函数名**，不是 `host.has` 的能力名。各类型的必需项既要写进数组，也要真实导出。|

安装先解析清单和入口校验值，再启动临时 QuickJS 实例逐个查必需函数。**不调用全部业务函数验证返回值**。部分可选入口会静态检索源码，部分仅查清单或实际函数；不要利用正则碰运气。把实现与声明一起发布，一起移除。`account` 等历史总开关不代替具体方法。

### 2.2 可选声明与安全边界

- `permissions.http: string[]` 为接口域名，`media: string[]` 为图片、媒体、字幕等域名，未给 `media` 时清单读者回用 `http`。写裸域名，不含路径；`*.example.org` 的域规则也包含根域。当前 Android 的 `DomainPolicy` 不把这两张表作为强制网络隔离；它们不能替代服务端权限、URL 校验和内容授权。应如实、最小化声明，只访问自己的服务或明确获授权的来源。
- `permissions.endpoints` 为可选对象数组，形如 `[{"scheme":"https","host":"api.example.org","port":443}]`；仅 `http` / `https`，端口整数 1–65535，同一规范化端点不可重复。安装下载与运行时请求不是同一条网络链路。
- `permissions.storage:true` 才能用 `host.storage`。`login:true` 用于有用户登录流程的服务，配合顶层 `loginUrl`、`loginUserAgent`、`loginInstructions`、`cookieDomains` 和账号接口。`cookieDomains` 只写有效域规则。跨域会话只在服务明确需要且用户授权时声明 `permissions.cookieShare`，每条含 `from`、非空 `to[]` 和 1–30 个具体 `names[]`，禁止空格和 `*`。不要把用户会话发给不相关的域名。
- `permissions.cloudflare:true` 表示允许宿主在需要时请**用户**完成站点验证；不是自动登录或后台授权。未完成时向用户报告并允许重试。
- `homeGroup` 可为短键或 `{key,label}`。键规范化为小写，1–32 字符，首位字母或数字，其余还可用 `_`、`-`；标签截到 20 字。它是分组提示，不是首页内容，不保证每种类型都展示。
- `update.url` 若给出必须以 `http://` 或 `https://` 开头。推荐 HTTPS，更新地址、订阅条目和包内 `id` 保持一致。不要假定所有安装方式都会定期轮询这个字段。

## 3. 脚本运行模型

- 入口按严格模式执行。独占一行开头写 **`export default {`**（可缩进，`default` 后留空格），只允许这一个默认导出。宿主用文本规则改写，不是完整 ESM 加载器。禁止其他导出、`import`、动态代码执行；不要依赖 Node、`fetch`、浏览器 DOM、`window`、定时器和文件系统。
- 每次调用只收到一个 JSON 对象。同步函数和 `async` 均可；用 `await host.http.get(...)`，按需处理空对象与缺省参数。结果经过 `JSON.stringify`；不要返回已字符串化的对象、`BigInt`、函数、循环引用、HTML 节点或未完成的 Promise。`undefined` 顶层会变成 `null`。
- 每个实例单线程排队。顶层仅做常量和纯函数定义，**不能依赖先调用 `home`**。搜索、收藏、续播、深链或升级恢复可能直接调用详情或播放。实例会被替换；内存缓存不是持久存储，也不要用全局 `currentBook` / `lastLine` 当路由。
- 实例初始化预算 15 秒，探测函数 5 秒，默认业务调用 30 秒；各适配器常用更短预算，见分册。排队、请求、重试、解析都消耗时间。超时实例会被标坏，不要用死循环、忙等待、无限翻页或批量探测来逼近上限。QuickJS 内存 64 MiB、栈 1 MiB。
- `host` 和 `host.settings` 是只读快照。`host.version` 是 `{app:"1.6.50",spec:"idj1"}`；`host.has("html")` 探测宿主能力，**不**判断某插件是否实现 `search`，也不代表 `storage` 已获许可。

## 4. 网络、解析与存储

### 4.1 HTTP

```js
async function loadPage(page) {
  const query = host.url.encodeForm({page, region: host.settings.region || "全部"});
  const response = await host.http.get("https://api.example.org/catalog?" + query, {
    responseType: "json", timeout: 7000, headers: {Accept: "application/json"}
  });
  if (response.status === 401) throw host.error("E_LOGIN_REQUIRED", "请先登录影库");
  if (response.status === 429) throw host.error("E_RATE_LIMIT", "请稍后再试");
  if (response.status < 200 || response.status >= 300) {
    throw host.error("E_HTTP", "目录请求失败：" + response.status);
  }
  if (!response.body || !Array.isArray(response.body.items)) {
    throw host.error("E_PARSE", "目录缺少 items");
  }
  return response.body;
}
```

|调用 / 选项|实际语义|
|---|---|
|`await host.http.request({url,method,...})`|`method` 默认 `GET`。简写 `get(url, options)`、`post(url, body, options)`，不要把第二个参数误作 POST 配置。|
|`headers`|字符串映射。宿主提供默认 UA、语言，过滤 `Cookie`、`Cookie2`、`Host`、`Proxy-Authorization`、`Connection`、`Content-Length`、`Transfer-Encoding`、`TE`、`Upgrade`、`Proxy-Connection`、`Keep-Alive`。不要把请求头规则与播放返回头混淆。|
|`body`、`bodyType`|字符串默认 `text`，对象默认 `json`；`form` 用平面对象，按键排序再表单编码；`base64` 表示请求体由 Base64 解码。JSON 对象不必再次序列化。|
|`responseType`|默认 `text`；`json` 解析失败时 `body` 可为 `null`；`base64` 返回编码字符串。响应对象为 `{status,url,headers,body}`，`url` 是最终地址。HTTP 非 2xx 也可能正常返回，先判状态再读数据。|
|`timeout`|单位毫秒，默认 20000，按整秒截取后限制为 1–60 秒；不能延长外层调用预算。|
|`redirect`、`cloudflare`|默认跟随，`"manual"` 关闭自动跳转；最多跟随 10 跳。跨源会移除敏感头和临时会话信息。验证模式默认 `auto`，`off` 不主动请求宿主验证。|
|会话|优先使用宿主管理的站点会话；`cookies` 仅用于本次同源请求的合法业务参数。`host.cookie.get/set` 属于受信站点会话接口，不把会话数据返回列表、写入日志、打进文件或带到其他插件。|

单次导出调用最多 60 次 HTTP 请求；宿主滑动窗口每分钟 360 次，跳转和重试也会占窗口。单次响应上限 20 MiB，解压后也有限制。**不要下载媒体再从 JS 回传**；交给宿主直连合法媒体 URL。只取当页数据，详情按需查，失败时避免对每条结果重复重试。

### 4.2 解析工具

|接口|用途与边界|
|---|---|
|`host.html.parse(text,baseUrl)`|返回节点；`select(css)` → 节点数组，`selectFirst(css)` → 节点或 `null`；`text()`、`html()`、`outerHtml()`、`attr("href")`、`attr("abs:href")`。节点在本次调用结束后释放，最多 300000 个，提取字符串后立即丢弃。|
|`host.url.resolve(base,relative)`、`host.url.encodeForm(obj)`|解析相对 URL 和编码查询串。以最终响应地址作基准，避免双重编码。|
|`host.codec`|`base64Encode/Decode`、`hexEncode`、`convert(data,from,to)`、`deflate(options)`、`inflate(options)`、`gunzip(base64)` 等格式转换；不要把二进制当 UTF-8；inflate 输出上限 16 MiB。|
|`host.m3u8.parse(text,baseUrl)`|解析已授权的播放清单，不能替代 `play` 的返回结构。|
|`host.crypto`|宿主提供摘要、HMAC、随机数等桥接能力。只使用服务方公开且已授权的协议；不在插件内嵌私钥或依赖动态下载的代码。完整函数签名见 `PluginRuntime.kt` 的 `PRELUDE`。|
|`host.log(...values)` / `console.log/info/warn/error`|每条宿主日志最多取 500 字。只记录函数、页号、数量、耗时、状态，不输出正文、带参数的私有 URL、登录资料或个人信息。|

```js
function extractLinks(response) {
  const root = host.html.parse(response.body, response.url);
  return root.select("article a[href]").map(node => ({
    title: node.text().trim(), url: node.attr("abs:href")
  })).filter(row => row.title && row.url);
}
```

### 4.3 设置、缓存和账号

- `settings` 为数组，每项 `{key,name,type,default?,options?}`。`key` 符合 `^[a-zA-Z][a-zA-Z0-9_]{0,31}$`，同一清单内保持唯一。类型仅 `text`、`select`、`secret`；`select` 用非空字符串选项，默认值也用字符串。`host.settings.key` 读取；无普通值时取默认或空串。`secret` 只提供宿主代填标记，不是明文；不要读取、记录、持久化或自行拼接敏感值。
- `host.storage.get(key)`、`set(key,jsonValue)`、`remove(key)` 同步执行；`set(key,null)` 删除。每插件整个 JSON 文件最多 1 MiB；禁止存整本书、图片或媒体。缓存键按接口版本、用户范围、查询、语言、页码区分，记录过期时间，账号切换后不能复用个人列表。
- 需要登录时声明 `permissions.login`、具体账号能力和登录地址。`accountProfile({...}) → {loggedIn:true,id,nickname,avatar?,subtitle?}`；`loggedIn` 必须是布尔值，稳定 ID 优先，至少给 ID 或昵称；未登录返回 `{loggedIn:false}`。可选 `accountLogout({})` 清理服务端状态。资料获取预算 15 秒，退出 10 秒。不要因一次网络失败把用户标为已退出。
- 账号写接口应基于“设置为某状态”，而非“翻转一次”。进度写入用稳定 ID、时间戳和明确单位，重试不重复建记录。视频历史与收藏、音乐云歌单、小说书架见分册；不要假设其他模块也会调用这些方法。

账号接口按需启用，不能要求匿名浏览也先登录。`accountProfile` 实际参数为 `{fresh}`，`fresh:true` 要求刷新资料。若服务正式支持扫码授权，须同时实现 `authQrStart({}) → {token,qrImage?,qrUrl?,expiresIn?,extra?}` 和 `authQrPoll({token,extra}) → {status,message?}`，各 15 秒。前者提供可展示的 Base64 图片或 HTTP(S) 二维码 URL，`expiresIn` 单位秒，默认 180、下限 30；`extra` 是宿主原样传回的对象。后者状态为 `waiting`、`scanned`、`confirmed`、`expired`，其他值按失败处理。仅在用户确认且站点授权成功后返回 `confirmed`，随后资料接口应能确认账号；不得在示例、日志和错误文案中泄露授权信息。

## 5. 输出清洗与身份

1. ID 使用短且不变的字符串。不要用标题、下标、页码、临时签名 URL、随机数或 JS 不安全大整数。区分业务身份与临时播放 URL。上游大整数应在服务端转字符串，不能先丢精度再 `String()`。
2. 通用 `PluginOut.s` 只接收字符串或数值，去两端空白并按字段截断（默认 300）。`PluginOut.url` 只认小写 `https://` / `http://` 开头、最多 2000 字符。相对地址先补全；部分专用解析器有不同上限。不要把 `null` 转成字符串 `"null"`。
3. 经 `PluginOut.headers` 的图片与媒体头只保留 `Referer`、`User-Agent`、`Origin`、`Accept`、`Accept-Language`（键忽略大小写），值最多 500 字且不允许控制符。不要假设列表请求的头会自动传入播放器，也不要把敏感凭据放在返回对象中。
4. 数组上限通常是**先截取再过滤**，前面大量坏行会挤掉好行。返回前去掉缺 ID、缺标题、重复和越界项。区分“合法空集”和“上游结构已改”。时间按字段写秒、毫秒或本地日期，不全局换算。布尔值使用 `true/false`，不能用字符串代替。
5. 分页要可重复：同条件同页顺序稳定，最后一页结束标记为假，空页不要回送原游标。宿主可能重复请求上一页或跳过中间页；不能只靠一个全局翻页指针。不要伪造总数或把试看伪装成完整内容。

## 6. 异常契约

用 **`throw host.error(code, message)`**，不是 `return {error:...}`。错误文案短且可操作，不含敏感数据。未给 `code` 的异常通常归为 `E_INTERNAL`；不同页面可能折叠成空态或下一来源，调试先看最初的函数返回值。

|情况|推荐处理|
|---|---|
|成功但无匹配|按该函数返回合法空数组或空页，结束分页；不是 `E_NOT_FOUND`。|
|作品、章节或指定线路已删除|`E_NOT_FOUND`，提示返回刷新。明确不支持的操作用 `E_UNSUPPORTED`。|
|需要用户登录或验证|`E_LOGIN_REQUIRED`、`E_CF_REQUIRED`，等待用户操作；不要无休止重试。|
|非预期状态、连接失败、结构变化|`E_HTTP`、`E_NETWORK`、`E_PARSE`，分别保留安全的状态、阶段或缺失字段。|
|频率过高、调用太慢|`E_RATE_LIMIT`、`E_TIMEOUT`；缩小请求规模，检查外层预算。|
|资源或权限错误|`E_PERMISSION`、`E_STORAGE_FULL`、`E_MEMORY`；核对清单、清理自己过期的数据或减少解析量。|
|装不上 / 未知异常|`E_INSTALL` 查 JSON、版本、入口、摘要及必需导出；`E_INTERNAL` 查类型错误、未完成 Promise 和原始调用栈。|

## 7. 打包、校验与复现

把任一分册的完整清单和入口分别保存为 `manifest.json`、`main.js`。在这两个文件所在目录运行以下命令（Node.js，仅打包阶段用，无第三方依赖）。生成新包，不改原文件。

```sh
node --input-type=module <<'NODE'
import {readFileSync, writeFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
const manifest = JSON.parse(readFileSync('manifest.json', 'utf8'));
const entry = manifest.entry;
if (!/^[A-Za-z0-9_-]+\.js$/.test(entry)) throw Error('entry 不合法');
if (!/^[a-z0-9]+(\.[a-z0-9-]+){2,}$/.test(manifest.id)) throw Error('id 不合法');
if (!/^\d+\.\d+\.\d+$/.test(manifest.version)) throw Error('version 不合法');
const source = readFileSync(entry, 'utf8');
const hash = 'sha256-' + createHash('sha256').update(source, 'utf8').digest('base64');
manifest.integrity = {files: {[entry]: hash}};
const target = `${manifest.id}-${manifest.version}.idjplugin`;
writeFileSync(target, JSON.stringify({manifest, files: {[entry]: source}}), 'utf8');
console.log(target, hash);
NODE
```

这里计算的是**入口文件 UTF-8 原文**的 SHA-256，标准 Base64 加 `sha256-` 前缀，不是十六进制，也不是整个包的摘要。换行、BOM、压缩或插入注释都会改变它。推荐 `integrity.files[entry]`；宿主也读旧式 `integrity` 字符串。托管裸清单时也要同步更新其中的摘要。`integrity.signature.alg` 若声明仅接受 `ed25519`，**格式检查和入口摘要比对不等于已验证发布者身份**。不要发布占位摘要或虚假签名。以上命令只打包，不等于通过安装或数据验收。

## 8. 订阅、升级与回归

```json
{
  "name": "示例目录",
  "plugins": [
    {"id":"org.example.cinema", "name":"示例影库", "type":"video", "adult":false,
     "version":"1.0.0", "manifest":"./cinema/manifest.json", "recommended":false}
  ]
}
```

- 路径相对订阅 URL 解析。条目至少给 `id` 和 `manifest`，建议再给 `name/type/adult/version/description`。可选 `hash` 填第 7 节产出的入口摘要。`recommended` 仅是推荐标记。索引不是单个插件清单，不能把站点配置、HTML 分享页面或 ZIP 当 JSON 返回。
- Android 下载器每个远程文件最大 2 MiB，最多跟随 5 次跳转，按 UTF-8 读，要求成功 HTTP 状态。先发布入口与清单，最后更新索引，避免用户在更新窗口取到不匹配的文件。最好按版本分目录托管。
- 订阅判新优先比较 `version`；同版只有当双方入口摘要均已知且不同才会判更新。正式修复应递增版本。保留旧业务 ID 和设置键，缓存结构变化时按版本迁移。不要通过更换插件 ID 给所有人制造重复来源。
- 验收顺序：离线夹具 → 自有测试站点 → 本地安装 → URL 安装 → 订阅发现 → 覆盖升级。至少确认必需函数、每个已声明的可选入口、历史恢复、末页、空态、用户取消、登录失效和超时。未测试的环节单独标记，不用“能安装”代替真机播放。

## 9. 快速定位

|症状|按顺序核对|
|---|---|
|包安装失败|是不是 JSON 包 → 数字 schema 与最低版本 → 入口文件名和字节 → 唯一默认导出 → 必需函数是否声明且真实存在。|
|装好了没有入口|是否启用、类型和内容限制 → 能力名大小写 → 是否有页面真正调用 → 根对象和必需字段 → 截断与过滤。|
|第一页正常，翻页重复|`page`、`offset`、`cursor` 是否混用 → 是否返回真正下一批 → 尾页标记 → 同一 ID 是否代表同一对象。|
|列表有内容，播放失败|比对详情 ID、章节或线路 ID、`play` 入参和响应层级 → 真实可访问的 URL、时效与头 → 格式、权限和是否仅试看。|
|升级后历史断开|核对 `manifest.id`、业务 ID、版本 ID 和章节 ID；不要用新排序下标替换旧身份。|
|只有部分页面空白|单独重放该页调用；检查空值、单条坏数据、超时、账号状态和内容过滤。先查适配器，再查 UI。|
