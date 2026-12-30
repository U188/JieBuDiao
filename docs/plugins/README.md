# 戒不掉 · Android 插件编写规范

适用基线：`133127b`，Android `1.0.31-android`（147），插件协议 **idj1 / schema 1**。这是插件作者手册，不是 UI 设计稿。重构改变了数据在哪些页面被使用，没有引入 `idj2`，也没有把 JS 插件变成页面脚本。

## 从哪里开始

1. 先读[通用规范：清单、运行时、权限、打包、订阅和排错](ANDROID_IDJ1_ZH.md)。
2. 按内容类型选一册。每册结尾都给出一对可配套使用的 `manifest.json` 和 `main.js`，可以先离线跑通数据，再接自己的已授权服务。
3. 按分册的调用顺序验证**从列表到目标内容**，再验证刷新、切换来源、空数据和错误。能安装不等于所有入口都能用。

|分册|`type`|安装时必须声明并导出的函数|编写时首先打通|
|---|---|---|---|
|[视频、短剧](VIDEO_IDJ1_ZH.md)|`video` / `shortdrama`|`detail`、`play`|首页 / 分类 / 搜索 → 详情 → 线路与选集 → 多清晰度播放|
|[音乐](MUSIC_IDJ1_ZH.md)|`music`|`play`|发现 / 搜索 → 曲目 → 指定音质解析 → 歌词、歌单和资料|
|[小说](NOVEL_IDJ1_ZH.md)|`novel`|`detail`、`chapters`、`content`|发现 / 搜索 → 书籍 → 全目录 → 正文、缓存与续读|
|[听书](AUDIOBOOK_IDJ1_ZH.md)|`audiobook`|`detail`、`chapters`、`play`|发现 / 搜索 → 书籍与演播版本 → 章节 → 按章播放和续听|
|[赛事](SPORTS_IDJ1_ZH.md)|`sports`|`leagues`、`matches`|联赛 → 指定日期赛程 → 比赛 → 线路、阵容、积分与资讯|

**术语约定**：`fn({a,b?}) → {items:[T]}` 表示宿主只传一个对象，`a` 为常用入参，`b?` 表示可能缺省，函数返回对象或解析为该对象的 Promise。`?` 不是字段名的一部分。`T[]` 代表数组。表格列的是推荐写法；“兼容”指已实现的读取分支，不鼓励新插件同时发几套字段。“建议”不是安装校验。“上限”是可能被截断或拒绝的边界，不是应当填满的数量。

## 重构迁移清单

- **先保住历史数据。** 同一服务升级沿用 `manifest.id`，保持作品、曲目、书、章节、联赛、比赛和线路的远端 ID 稳定。不要把宿主拼装后的路由、缓存键、队列键反写成远端 ID。不同类型发布为不同插件 ID。
- **接口由插件提供，布局由宿主负责。** 用真实的标题、作者、主播、队伍、图像和时间填字段；不要返回页面 HTML、按钮脚本、图标名称、主题色或菜单配置来模拟新版 UI。支持富文本的地方按分册的结构化格式返回。
- **不要用一种分页或播放结构套五类。** 视频的线路与音质、音乐的音质选择、听书的章节、小说的正文、赛事的线路是五条不同路径。分别检查 ID 回传、秒与毫秒、页号与游标、根对象与数组。
- **缺什么就不声明什么。** 没有搜索时不一定能在搜索页被发现；只有播放接口也不会凭空有内容。没有封面省略，不放假网址；没有下一页明确结束；上游故障不能伪装成正常空列表。
- **按可见能力验收。** 新装、同 ID 升级、禁用和重新启用各走一次；检查历史跳转、收藏、登录前后、弱网重试和跨来源同 ID。插件不负责抢播、抢焦点、修改本地队列或直接写宿主数据库。

## 核对实现

以下路径均相对仓库根目录。改宿主接口时同步更新对应分册、示例和验收项。

|范围|实现依据|
|---|---|
|协议与安装|[PluginManifest.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginManifest.kt)、[PluginStore.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/plugin/PluginStore.kt)、[PluginSubscription.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginSubscription.kt)|
|脚本与宿主桥|[PluginRuntime.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginRuntime.kt)、[PluginHost.kt](../../android/core/src/main/kotlin/com/iduanju/jiebudiao/core/plugin/PluginHost.kt)、[QuickJSEngine.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/plugin/QuickJSEngine.kt)|
|账号与设置|[PluginAccountManager.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/plugin/PluginAccountManager.kt)、[PluginSettings.kt](../../android/app/src/main/java/com/iduanju/jiebudiao/plugin/PluginSettings.kt)|

[旧跨端总稿](SPEC_ZH.md)、[小说阶段记录](NOVEL-PLUGIN-PLAN_ZH.md)、[赛事早期扩展](SPORTS_MATCH_CENTER_ZH.md)用于追溯历史。本套规范不涵盖独立 `live`、`comic`、TVBox、CMS、阅读规则或 LX 脚本格式。文中示例均为虚构夹具，`.example` / `example.org` 地址只展示结构，不提供在线内容或播放授权。
