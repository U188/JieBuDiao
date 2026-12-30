# 小说插件编写规范

[总目录](README.md) · [通用契约和打包](ANDROID_IDJ1_ZH.md) · 实现：[PluginNovel.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginNovel.kt)、[NovelSources.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/novel/NovelSources.kt)、[NovelCache.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/novel/NovelCache.kt)、[发现页](../../android/app/src/main/java/com/iduanju/jiebudiao/novel/NovelDiscovery.kt)、[评论与音频](../../android/app/src/main/java/com/iduanju/jiebudiao/novel/PluginNovelPanels.kt)

`type:"novel"`，**安装必须声明并导出 `detail`、`chapters`、`content`**。建议同时实现 `search`；要进入重构后的发现分类，配套提供 `home` 和 `category`。这是 idj1 书源，不是阅读规则 JSON、RSS、网页脚本，也不要求作者生成 `bookSourceUrl`。启用后宿主为插件建立书源标识 `plugin:<插件ID>`。

## 1. 调用表

|导出|输入|返回|预算|
|---|---|---|---|
|`home`|`{}`|`{categories:Category[],items:Book[]}`|20 秒|
|`category`|`{id,page}`|`{items:Book[],hasMore}`，`id` 为分类 ID|25 秒|
|`search`|`{keyword,page}`|`{items:Book[]}`，关键词已裁空白，不传 `limit`|25 秒|
|`detail`|`{id}`|单本书详情；可选**完整**内联 `chapters`|25 秒|
|`chapters`|`{id,page,cursor?}`|`{chapters:Chapter[],hasMore,nextCursor?}`|每页 30 秒|
|`content`|`{bookId,chapterId}`|`{title?,text?,paragraphs?,images?,headers?,authorNote?}`|30 秒|
|`reviews`|`{bookId,page}`|`{items:Review[]}`|20 秒|
|`paragraphComments`|`{bookId,chapterId,paraIndex}`|`{items:Review[]}`|20 秒|
|`audioPlay`|`{bookId,chapterId,toneId?}`|`{url,headers?,format?,durationMs?,tones?}`|20 秒|
|`accountBookshelf`|`{page,group?}`|`{groups?,items,hasMore}`|25 秒|
|`accountSetBookshelf`|`{bookId,inShelf,groupId?}`|`{ok,message?}`|20 秒|
|`accountReportNovelProgress`|`{bookId,chapterId,chapterIndex,progressRatio,readAtMs}`|`{ok,message?}`|15 秒|

**全部返回对象**。裸数组可能变成空对象；正文也不能直接返回字符串。分类、搜索、目录页码都从 1 起；章节 `index` 和普通段落 `index` 从 0 起。不要把 `bookId`、`chapterId` 当页码或 URL 模板。

## 2. 发现、搜索和详情

### 2.1 发现页如何找到书

`home.categories` 按返回顺序读取前 60 个 `{id,name,group?,isRank?}`。`id`、`name` 不可空，建议整个源内唯一；名称 40、分组 30 字。没有分组时发现页显示为“分类”。解析器接受 `isRank`，当前书源分类桥主要映射 `id/name/group`；不要依赖该布尔值自动生成榜单布局。与视频和听书不同，这里**不递归读取 `children`，也不使用 `sections`**。不同组的同名分类用不同 ID。

|请求来源|实际选择|
|---|---|
|获取分类导航|调 `home()` 取 `categories`。仅给 `items` 不会生成分类导航。|
|非空搜索词|调 `search({keyword,page})`，不取分类结果。建议兼容书名和作者名；作者回跳也会按名字搜索。|
|选择了分类|调 `category({id,page})`，不要依赖前一次选项保存在全局。|
|空关键词且无指定分类|先用 `home.items`；没有书再用第一个分类调 `category`。|

书列表统一读 `items` 前 500 项，按书 ID 去重。`category` 适配器会读 `hasMore`，但当前发现页经 `NovelSources` 取列表，以**本批新增书的数量**决定是否继续。最后一页要返回 `hasMore:false`，并保证再请求越界页时 `items:[]`，不要重复最后一批。搜索适配器只取列表，不依赖 `nextCursor`。避免随机打乱同一页顺序。

### 2.2 Book 与详情字段

|字段|列表|详情|
|---|---|---|
|`id`|必填，最多 200 字。宿主内部以书的 `url` 字段保存这个**业务 ID**。|请求的 `id` 决定身份；不允许重定向成另一部书。|
|`title`、`author`|书名必填，200 字；作者 80 字。|再次完整提供。若从缓存或历史直接打开，宿主构建的基础条目可能只有 ID。|
|`cover`、`coverHeaders`|绝对地址及可选图片头。|同上，缺图直接省略。|
|`desc`|简介，最多 4000 字，兼容 `intro`。|最多 8000 字，纯文本。|
|`tags`、`badges`|两个字符串数组合并；各取前 30 个、单项 60 字。标题和标签参与过滤。|分类主要读 `tags`，不是 `kind` 字符串。|
|`latestChapter`|最近章节名，120 字，兼容 `remarks`。|返回真实最新章节名，不填更新广告。|
|`wordCount`|展示值，数字或字符串，最多 40 字。|可用 `"18.5万字"`，不要把字数当章节数。|
|`status`|不要靠此字段代替列表副标题。|精确值 `ongoing` → 连载中，`completed` → 已完结，其他值不显示对应状态。|

## 3. 目录：完整内联或独立翻页，二选一

**模式 A：短书完整内联。** `detail` 返回包含全部章节的 `chapters`。宿主只要解析出至少 1 个有效章节就直接采用，**不再请求 `chapters()`，也不追 `detail.hasMore`**。即便只采用内联方式，清单和默认导出仍必须包含可用的 `chapters`。单次内联同样只读取前 5000 行。

```json
{"title":"灯下札记","author":"小屿","status":"completed","chapters":[
  {"id":"c1","index":0,"title":"一盏灯"},
  {"id":"c2","index":1,"title":"街角"}
]}
```

**模式 B：长书分页。** `detail` 只给元数据，不发章节预览；宿主再从 `chapters({id,page:1})` 开始取完整目录。如果返回 `nextCursor`，下次同时传递递增的 `page` 与该 `cursor`。纯页码源直接省略游标。

- 每页只读取前 **5000** 个对象，整个循环最多 **50 页**。不要依赖第 51 页，也不能让单页被截断后跳过中间章节。按目录规模选择真实页长，避免一次加载整本正文。
- 每章 `{id,title,index?,isVip?,updatedAtMs?}`。ID 非空、最多 300 字，书内唯一；标题 160 字，省略时按 `index+1` 补章节名。`updatedAtMs` 用 Unix 毫秒，`isVip` 为布尔。当前插件目录映射把 `isVolume` 和 `isPay` 固定为假，不要以为缓存模型存在这两个字段就能从 JS 设置。
- 从旧到新，按**阅读顺序**返回。可以省略 `index` 让宿主从上页最后序号接续；显式给出时必须跨页连续且从 0 起，不能每页从零重算。宿主按遇到顺序追加，不能指望它按 `index` 重排。不要重复上一页末章以免自动序号产生空洞。
- 页内和跨页均按 ID 去重。`hasMore` 非真、没有新章节、重复非空游标，均会提前结束，可能只显示已取得的部分而不是报错。`nextCursor` 最长 200 字，前缀相同的超长游标可能截断后碰撞。
- 正文缓存按来源、书 ID 与章 ID 定位。重命名、重新排版或新增章节时，已存在的章节不要改 ID。对应内容被删除时明确失败，不能把相邻正文缓存到原 ID 下。

## 4. 正文、图片和段评

普通正文用 `{"title":"一盏灯","text":"第一段。\n第二段。"}`。要做段评，推荐：

```json
{
  "title":"一盏灯",
  "paragraphs":[{"index":0,"text":"夜里，街角还亮着一盏灯。","commentCount":2},
                {"index":1,"text":"远处传来收摊的铃声。","commentCount":0}],
  "images":[{"url":"https://img.example.org/notes/lamp.jpg"}],
  "authorNote":"写在初秋。"
}
```

|字段|解析及边界|
|---|---|
|`paragraphs`|最多 5000 项。允许字符串或对象，对象的 `text` 最多 20000 字。空段不参与计数；显式 `index` 用于回查段评，不一定等于过滤后的可见行号。无显式序号按下一编号递增；保持编号稳定。|
|`text`|最多 2000000 字。只有没有任何有效段落时才作为正文；按换行拆段，清理空白。不要把 JSON 或整张 HTML 页面作为正文。|
|`images`、`headers`|最多 200 张，元素为 URL 字符串或 `{url,headers?}`。公共图片头与单图头合并，同名后者优先。当前文本转换把图片依次追加在段落后，不保证任意段间位置。|
|`title`、`authorNote`|标题最多 200 字；若合并后正文未以该标题开头则在前面补上。作者附言最多 2000 字，安排在图片后。只有标题或附言不算有效正文。|

`paragraphs`、`text`、`images` 都为空时宿主报“插件没有返回正文”。登录失效或付费锁章应显式抛错，不要返回登录网页、“正在获取”或付费文案作为可缓存的正文章节。正文也可能因下载、预读或打开评论面板重复请求，不能把一次 `content()` 当作用户已读。

### 4.1 评论和章节音频

- `reviews` 是整书评论，`paragraphComments` 是某章某个 `paraIndex` 的段评。均返回 `{items:[{id,author,avatar?,avatarHeaders?,rating?,content,likes?,createdAtMs?}]}`，最多 200 项。`content` 必填，最长 4000 字；ID 200、作者 80 字。提供稳定评论 ID，时间为 Unix 毫秒。没有评论返回空数组。阅读器根据清单能力展示入口，不能只在代码里偷偷导出。
- 段评面板可重新调用 `content` 读取段序和数量。`commentCount` 是该段真实评论量；别在这次调用中改变分段方式。段评方法没有 `page` 参数。`reviews` 支持 `page`，当前面板会请求第 1 页。
- `audioPlay` 是**小说阅读器内部**的章节音频，不等于独立听书源，也不是本地 TTS。返回顶层有效 HTTP(S) `url`、可选 `headers`、`format`（20 字）、`durationMs` 和 `tones:[{id,name}]`。最多 50 种音色，ID 100、名称 40 字。第一次没有 `toneId` 也要给可用默认音频，不能只给音色表；换音色仍定位同一本书、同一章。按主播和演播版独立发现、收藏、续听时用[听书协议](AUDIOBOOK_IDJ1_ZH.md)。

## 5. 云书架、删除与进度

以下为可选账号能力，先接[用户授权与账号资料](ANDROID_IDJ1_ZH.md)。区分**读书架、改变收藏、上报进度**三种操作；读接口不能改变云端状态。

```json
{
  "groups":[{"id":"essays","name":"随笔","count":1}],
  "items":[{"id":"notes","title":"灯下札记","author":"小屿","groupId":"essays","groupName":"随笔",
            "pinned":false,"sortOrder":1,"latestChapter":"街角","chapterId":"c2","chapterIndex":1,
            "progressRatio":1,"addedAtMs":1750000000000,"updatedAtMs":1750001000000,"readAtMs":1750001000000}],
  "hasMore":false
}
```

1. `accountBookshelf` 可按 `group` 筛选，默认必须给不指定组时的结果。组上限 50，ID 100、名称 40 字。每页前 500 本，按书 ID 去重，书名和 ID 必填，可给 `cover`。当前账号同步按页拉取、最多 20 页，遇无新书或不再分页即停。分组元数据不是要求页面生成分组控件的指令。
2. 云端已有本地书：宿主优先用 `chapterIndex`，缺失时按 `chapterId` 寻址，所以两者必须一致。`readAtMs` 优先，缺失可用 `updatedAtMs`；比本地记录新才合并，恢复到章节起点，不保证还原段内滚动。只有云端存在的书可进入待加入集合；旧于本地删除记录的条目不应复活。不要每次拉取都把全部行的时间改成“现在”。
3. `accountSetBookshelf({bookId,inShelf,groupId?})` 明确设为加入或移除；可重复请求。`accountReportNovelProgress` 中的 `chapterIndex` 为零基；`progressRatio` 在 0–1 之间，当前按 `(chapterIndex+1)/总章数` 计算，未知总数为 0，**不是本章滚动百分比**。`readAtMs` 为 Unix 毫秒。
4. 两个写接口都必须返回 `{ok:true}` 才代表成功，可附 `message`（200 字）。拒绝时 `{ok:false,message:"原因"}` 或抛准确错误。仅允许更新当前授权账号，用户切号后不能复用上一个账号的书架缓存。

## 6. 可打包示例：独立目录、两页续取、段落正文

`manifest.json`：

```json
{
  "schema":1,"id":"org.example.novel.demo","name":"随笔示例","version":"1.0.0",
  "author":{"name":"示例团队"},"type":"novel","adult":false,"minAppVersion":"1.6.50",
  "entry":"main.js","permissions":{},
  "capabilities":["home","category","search","detail","chapters","content"]
}
```

`main.js`：

```js
const book = {id:"notes",title:"灯下札记",author:"小屿",tags:["随笔"],latestChapter:"街角",status:"completed"};
const chapters = [{id:"c1",title:"一盏灯"},{id:"c2",title:"街角"}];
const bodies = {c1:"一盏灯照亮了小小的书桌。",c2:"街角的树影落在窗边。"};
function requireBook(id) {
  if (id !== book.id) throw host.error("E_NOT_FOUND","书籍不存在");
}
export default {
  home() {
    return {categories:[{id:"essays",name:"随笔",group:"文学"}],items:[book]};
  },
  category({id,page=1}) {
    return {items:id === "essays" && page === 1 ? [book] : [],hasMore:false};
  },
  search({keyword="",page=1}) {
    const match = book.title.includes(keyword) || book.author.includes(keyword);
    return {items:match && page === 1 ? [book] : []};
  },
  detail({id}) {
    requireBook(id);
    return {...book,desc:"两篇写在夜晚的随笔。"};
  },
  chapters({id,page=1,cursor}) {
    requireBook(id);
    if (page === 1) return {chapters:[chapters[0]],hasMore:true,nextCursor:"after-c1"};
    if (page === 2 && cursor === "after-c1") return {chapters:[chapters[1]],hasMore:false};
    return {chapters:[],hasMore:false};
  },
  content({bookId,chapterId}) {
    requireBook(bookId);
    const chapter = chapters.find(item => item.id === chapterId);
    if (!chapter) throw host.error("E_NOT_FOUND","章节不存在");
    return {title:chapter.title,paragraphs:[{index:0,text:bodies[chapterId]}]};
  }
};
```

**验收**：搜作者“小屿”或打开“随笔”，详情必须能看到两章。目录 `c2` 的逻辑序号应为 1；读完回书架再打开仍是该章。测试清空网络后读已缓存章节、更新旧章节标题、目录尾页、重复游标、无权章节、换源和删除后同步。只有第 1 页时先检查 `detail.chapters` 是否误塞目录预览、`hasMore` 是否为真、游标是否重复，而不是先改阅读器。
