<p align="center">
  <img src="android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="96" height="96" alt="戒不掉应用图标">
</p>

<h1 align="center">戒不掉 2.0</h1>

<p align="center">在 Android 上看剧、听歌、读小说、听书、追比赛。</p>

<p align="center">
  <a href="https://github.com/U188/JieBuDiao/releases/download/2.0/JieBuDiao-2.0-android.apk"><strong>下载 Android 2.0 正式版 APK</strong></a> ·
  <a href="https://github.com/U188/JieBuDiao/releases/tag/2.0">发布说明</a> ·
  <a href="docs/plugins/README.md">插件编写指南</a> ·
  <a href="docs/skins/README.md">皮肤包编写与导入指南</a> ·
  <a href="android/README.md">从源码构建</a>
</p>

**安装要求**：Android 5.0（API 21）及以上，支持 `arm64-v8a` 和 `armeabi-v7a`。两种架构共用一个 APK，版本为 `2.0-android`（`versionCode` 150）。

**从 1.0.33 正式版升级**：直接打开下载的 APK 覆盖安装，无需卸载旧版。正式版与 Debug 版签名不同，不能互相覆盖。

<details>
<summary>校验安装包（SHA-256）</summary>

将 <a href="https://github.com/U188/JieBuDiao/releases/download/2.0/SHA256SUMS.txt">SHA256SUMS.txt</a> 和 `JieBuDiao-2.0-android.apk` 放在同一目录，在该目录运行 `sha256sum -c SHA256SUMS.txt`，或手动比对 APK 的 SHA-256：

```text
746c228c0262b6a42253b2a2d32e7754eb22f2c27f3aac359f3ed40d9609c1f2
```

</details>

## 2.0 更新亮点

- **视频**：按剧标记片头和片尾，标记后可以微调或撤销。片尾自动连播倒计时出现时，点「继续观看」即可看完本集。
- **音乐**：歌单、搜索结果和推荐列表可以分页加载，左右滑动即可切换榜单。改进了 NAS 大曲库同步和暂停后的播放恢复。
- **赛事**：同一场比赛有多个观赛入口时，可在详情页选择线路。优化了切换线路时的播放衔接和开赛提醒。
- **数据与设置**：修复部分列表、历史记录和备份被截断的问题，改进跨设备同步。现在可在「我的 → 界面与导航」关闭「首页双次返回退出」。

## 第一次打开

**想先读本地书？** 在「小说」的空书架点「导入」（已有书籍时点「＋」），选择「本地书籍 → 选择文件并阅读」，即可打开手机里的 TXT 文件，无需安装插件。如果底栏没有「小说」，可在「我的 → 界面与导航 → 导航入口」开启。

**想接入在线内容？** APK 不附带第三方内容插件。打开「我的 → 插件 → 添加插件」，按手头的材料选择入口：

| 你已有的内容 | 选择入口 | 接下来怎么做 |
| --- | --- | --- |
| `.idjplugin` 文件 | 本地导入 | 选中一个或多个插件包 |
| 插件包或清单链接 | 从网址添加 | 输入插件包或 `manifest.json` 的 HTTPS 地址 |
| 订阅地址 | 添加订阅 | 输入订阅列表的 HTTPS 地址，再从列表中挑选插件安装 |

添加订阅不会自动安装其中的插件。如果页面仍然没有内容，先在「我的 → 插件」确认对应插件已安装并启用。请只使用可信来源，访问你有权使用的内容。

## 从上次停下的地方继续

看了一半的剧可以从观看历史接着播。听到一半的书可以先浏览其他主播或版本，直到你点下播放，才会切换正在听的内容。

| 模块 | 可以做什么 |
| --- | --- |
| **视频** | 浏览分类、搜索作品、选集，播放时切换线路和清晰度。 |
| **音乐** | 从榜单、歌单或专辑找歌，查看滚动歌词，管理播放队列和音乐库。 |
| **小说** | 管理书架，按目录跳转章节，阅读本地 TXT 或通过插件获取的作品。 |
| **听书** | 挑选演播版本，按章续听，前后跳转 15 秒，或设置播完本章后暂停。 |
| **赛事** | 按联赛和日期查赛程，进入比赛查看阵容、积分和可用的直播线路。 |
| **我的** | 管理插件和订阅，导出本地备份，或配置 WebDAV 同步。 |

音乐和听书共用迷你播放条与全屏播放控件。收起播放器不会停止播放，歌曲队列和听书章节进度各自保留。在线内容、音质、线路及赛事数据取决于所用插件。

换设备前，可以在「我的 → 备份与同步」导出本地备份。**备份可能包含登录信息**，请妥善保管，不要作为问题反馈附件公开上传。

## 编写插件

插件负责提供数据，应用负责界面、阅读和播放。编写一个 `idj1` 插件，从 `manifest.json` 和 `main.js` 两个文件开始，不需要修改 Android 工程。

先读[通用规范](docs/plugins/ANDROID_IDJ1_ZH.md)，了解清单、权限、脚本运行环境和打包方式。再用对应分册的离线示例验证数据结构。测试实际播放时，请换用有权访问的媒体地址。

| 分册 | 建议先跑通的流程 |
| --- | --- |
| [视频与短剧](docs/plugins/VIDEO_IDJ1_ZH.md) | 作品详情 → 线路与选集 → 播放 |
| [音乐](docs/plugins/MUSIC_IDJ1_ZH.md) | 歌单 → 曲目 → 指定音质播放 |
| [小说](docs/plugins/NOVEL_IDJ1_ZH.md) | 书籍详情 → 章节目录 → 正文 |
| [听书](docs/plugins/AUDIOBOOK_IDJ1_ZH.md) | 演播版本 → 章节目录 → 音频播放 |
| [赛事](docs/plugins/SPORTS_IDJ1_ZH.md) | 联赛 → 指定日期的赛程 → 比赛详情 |

已有插件需要适配？参阅[插件手册中的迁移清单](docs/plugins/README.md#重构迁移清单)。

## 从源码构建

Android 宿主使用 Kotlin 和 Jetpack Compose。准备好 JDK 21、Android SDK Platform 36 和 Build Tools 36.0.0 后，从仓库根目录执行：

```bash
cd android
./gradlew :core:test :app:assembleDebug
```

构建产物位于 `android/app/build/outputs/apk/debug/`。测试命令和不含 Python 运行时的构建方式见 [Android 构建指南](android/README.md)。

## 许可

本项目采用 [GNU GPL v3](LICENSE)。第三方组件及其许可见[第三方声明](THIRD_PARTY_NOTICES.md)。
