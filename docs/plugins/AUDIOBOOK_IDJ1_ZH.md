# 听书插件编写规范

[总目录](README.md) · [通用契约和打包](ANDROID_IDJ1_ZH.md) · 实现：[PluginAudiobook.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginAudiobook.kt)、[AudiobookDiscoveryModel.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/audiobook/AudiobookDiscoveryModel.kt)、[AudiobookPlayerController.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/audiobook/AudiobookPlayerController.kt)

`type:"audiobook"`，安装必须声明并导出 **`detail`、`chapters`、`play`**。建议至少再给 `search` 或 `home`。这是按书籍、演播版本和章节播放的协议，不是音乐的 `Track`，也不是小说的 `audioPlay`。所有函数返回 **JSON 对象**，调用上限均为 25 秒。

## 1. 六个导出与调用顺序

|函数|返回|关键点|
|---|---|---|
|`home({})`|`BrowsePage`|发现页起点。没有它但有搜索时可作为仅搜索来源。|
|`category({id,page,cursor?})`|`BrowsePage`|从第 1 页开始；可带上一页 `nextCursor`，换类、刷新时重置。|
|`search({keyword,page})`|`{items:Book[],hasMore}`|关键词已去两端空白，只有页码，不带 `limit` 或游标。建议同时匹配书名、作者和主播。|
|`detail({id})`|单个 `Book`|直接返回书对象，不要包 `{book:...}`。可独立于首页调用。|
|`chapters({id,page,cursor?})`|`{chapters:Chapter[],hasMore,nextCursor?}`|这里 **`id` 是演播版书 ID**，不是 `bookId`，不是 `chapterId`。|
|`play({bookId,chapterId})`|`{url,headers?,format?}`|这里才叫 `bookId`，没有音质、章节序号或主播参数。|

进入详情、浏览目录、切主播、切来源、切书仅改变用户查看的对象。**不能**在这些调用中提前起播、持久化“已听”、清空其他书的进度或修改播放队列。即使播放器预取或重试 `play`，也只解析媒体，不据此认定用户已经听完。

## 2. Book、演播版本与章节身份

|字段|类型与上限|用途|
|---|---|---|
|`id`|非空字符串，4096 字|一个确定的可播放版本。详情如省略该键会补请求 ID；如果给出不同值会报 `E_PARSE`。|
|`title`|非空字符串，300 字|书名。主播名和简介不要全部拼进书名。|
|`author`、`narrator`|字符串，各 200 字|原作者与演播者分开。主播栏、搜索副标题、锁屏信息会使用 `narrator`。不要用 `artist`、`speaker` 或数组替代。|
|`cover`、`coverHeaders`|绝对图片地址、可选头映射|无图省略。封面请求头不自动用于音频。|
|`desc`|字符串，12000 字|书籍介绍，字段不是 `description`。|
|`chapterCount`|非负整数|整个演播版有效章节数量，未知可省略或为 0；不是当前分页条数。|

同名书不同播讲版本应当给**不同书 ID**，例如 `river:v1` 和 `river:v2`，而非只改 `narrator`。同一演播版在首页、分类、搜索、详情和下次安装更新后沿用同一个 ID。宿主以 **插件 ID + 书 ID** 构成书籍键，不按书名、作者或主播自动合并进度。没有 `versions()`、`narrator()` 或 `setVoice()` 必需导出；多个演播版作为多本可独立打开的 Book 提供。一个多人演播版本也可用一个真实的组合署名。

## 3. 发现页与搜索

`BrowsePage` 至少包含 `categories`、`sections`、`items` 之一。没有数据可返回 `{"items":[],"hasMore":false}`。给了字段就必须是数组，不能写 `null`。下面是结构示意：

```json
{
  "categories":[{"id":"story","name":"故事","children":[{"id":"river","name":"河岸"}]},
                {"id":"weekly","name":"本周榜","group":"榜单","isRank":true}],
  "sections":[{"id":"editors","title":"编辑选听","categoryId":"river",
               "items":[{"id":"river:v1","title":"沿河记","author":"小河","narrator":"小舟"}]}],
  "items":[{"id":"harbor:v1","title":"港口日记","narrator":"晚帆"}],
  "hasMore":false
}
```

- **分类**：`{id,name,children?,group?,isRank?}`。ID 4096、名字 300、分组 100 字。整棵树 ID 唯一，一次不超过 2000 个节点。根深度从 0 计，超过 16 的非空层拒绝。作者建议最多两三层；父节点也有可能被选择，须能响应 `category`。
- **分区**：`{id,title,categoryId?,items}`。每页最多 100 区，区 ID 在本页唯一且非空，标题非空。`categoryId` 是点入更大集合的 ID；若不在现有分类里，宿主可把它补成一个入口。只有真正支持 `category` 才提供这种跳转。
- **书列表**：顶层 `items` 和每个分区自己的 `items` 分别最多 200 本，错误类型、缺书 ID 或标题可能导致整页失败。列表内按书 ID 去重。标题、作者、主播可能被内容过滤。不要把相同书机械地复制到所有分区。
- **首屏选择**：首页有书或分区内有书时展示推荐；只有分类时优先取无父级的非榜单分类，再退到第一个可选项。主播候选按顶层书、分区书顺序提取，排除指定书、空主播、重复书和同名主播，最多取 3 个。榜单和非初始分类不保证有该主推区。`narrator` 应是真实署名，不是“主播 1/2/3”。
- **分类翻页**：当前宿主只给已选分类加载更多，追加的是顶层 `items`，不是把后页的 `sections` 合并进首页。第二页起若还称有下一页却重复游标或没有新增书，会报错。第 1 页就应提供稳定的进度策略。刷新同一页可安全重放。
- **搜索**：必须返回 `items` 数组，超过 200 条直接失败；无效条目可被过滤。只有 `hasMore:true` 且有有效结果才继续。不要把 `nextCursor` 作为搜索唯一翻页依据。相同作品的不同演播版不可因标题相同就去重。

## 4. 目录翻页是严格协议

`Chapter = {id,title,durationMs?,isVip?}`。ID 最多 4096 字，标题 300 字，两者都不可空。`durationMs` 为**毫秒**，例如 3 分钟用 `180000`；未知传 0 或省略。`isVip` 为布尔，目录用于标示付费章节，不是授权凭证。章节只给元数据，最终音频在 `play` 中取得。

|步骤|收到的参数|正确返回|
|---|---|---|
|首次|`{id:"river:v1",page:1}`|`{chapters:[{id:"a1",title:"出发"}],hasMore:true,nextCursor:"after-a1"}`|
|继续|`{id:"river:v1",page:2,cursor:"after-a1"}`|`{chapters:[{id:"a2",title:"靠岸"}],hasMore:false}`|
|续听|`{bookId:"river:v1",chapterId:"a2"}`|返回这一章当前可用的音频 URL，不回到第 1 章。|

- 支持纯页码或页码加游标。首请求无游标；若使用游标，返回非空 `nextCursor`（最多 4096 字），下一次输入键叫 `cursor`。不要把 `page` 当成从 0 开始的偏移，也不要以全局变量记下一章。
- `chapters` **不是** `items`。每页最多 5000 章，超过是错误而非截断；累计最多 100000 个不同章节，最多 2000 页。页内及跨页按 ID 去重，保留首次出现的顺序；`hasMore:true` 时必须新增章节且不能重复已用游标，否则报“目录分页没有前进”。末页必须 `hasMore:false`。
- 章节按播出顺序排列，宿主不根据名字自动排回正序。旧章节插入番外或更名不要改变 ID，不能用数组位置、下载地址或每天变化的签名当 ID。删除或转为受限时明确报错，不能悄悄播放相邻章节。

## 5. 音频和续听

```json
{"url":"https://media.example.org/books/river/a1.m3u8","format":"hls","headers":{"Referer":"https://www.example.org/"}}
```

必须是顶层 `url`，不能只发 `streams`、`audio.url` 或 `playUrl`。地址应为带主机名的 HTTP(S) 直达音频；媒体头见通用规范。`format` 最多 30 字，播放器会识别小写 `hls` 或去掉查询部分后以 `.m3u8` 结尾的地址。普通音频可标真实格式如 `mp3`，最终以设备实际解码为准。付费章节无权限时返回相应错误，不以空串、试看或下一章冒充正片。

宿主记录 `book`、`chapterId`、`chapterTitle`、`positionMs`、`durationMs`、`updatedAtMs`、`completed` 等进度。它们不是 `play` 入参。续听由宿主定位章节再跳到时间点；插件只需保证同一 ID 始终指向同一版本的同一章，媒体支持正常定位。不要自行切上一章、下一章或追加用户进度到 URL；不要把视频、小说的账号上报接口写成听书必需项。

## 6. 可打包示例：两个版本、两页目录

`manifest.json`：

```json
{
  "schema":1,"id":"org.example.audiobook.demo","name":"有声书示例","version":"1.0.0",
  "author":{"name":"示例团队"},"type":"audiobook","adult":false,"minAppVersion":"1.6.50",
  "entry":"main.js","permissions":{"media":["media.example.org"]},
  "capabilities":["home","category","search","detail","chapters","play"]
}
```

`main.js`：

```js
const books = [
  {id:"river-v1",title:"沿河记",author:"小河",narrator:"小舟",chapterCount:2},
  {id:"river-v2",title:"沿河记",author:"小河",narrator:"晚帆",chapterCount:2}
];
function version(id) {
  const book = books.find(item => item.id === id);
  if (!book) throw host.error("E_NOT_FOUND","演播版本已下架");
  return book;
}
export default {
  home() {
    return {categories:[{id:"stories",name:"故事"}],items:books};
  },
  category({id,page=1}) {
    return {items:id === "stories" && page === 1 ? books : [],hasMore:false};
  },
  search({keyword="",page=1}) {
    const hits = books.filter(book => [book.title,book.author,book.narrator].some(text => text.includes(keyword)));
    return {items:page === 1 ? hits : [],hasMore:false};
  },
  detail({id}) {
    return {...version(id),desc:"沿着河流走过两个小镇。"};
  },
  chapters({id,page=1,cursor}) {
    version(id);
    if (page === 1) return {chapters:[{id:"a1",title:"出发",durationMs:180000}],hasMore:true,nextCursor:"after-a1"};
    if (page === 2 && cursor === "after-a1") return {chapters:[{id:"a2",title:"靠岸",durationMs:204000}],hasMore:false};
    throw host.error("E_PARSE","目录页码或游标错误");
  },
  play({bookId,chapterId}) {
    version(bookId);
    if (!["a1","a2"].includes(chapterId)) throw host.error("E_NOT_FOUND","章节不存在");
    return {url:`https://media.example.org/${bookId}/${chapterId}.mp3`,format:"mp3"};
  }
};
```

**验收**：搜“沿河”得到两版，搜“晚帆”只得第二版；两版同为 `a1` 也必须解析到不同 URL。翻到 `a2`、暂停、换来源再返回，续听位置不串版。另验首页只有分类、分区扩展、重复游标、空末页、付费章和目标章消失。只有换成自有可播放地址后才能检查真实起播、拖动、断网恢复、锁屏、倍速和定时停止。
