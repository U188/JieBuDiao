# 戒不掉 · 皮肤包编写指南

**Android 本机皮肤包 · `.idjskin` 格式 v1**

一套皮肤由两个 JSON 文件组成：`manifest.json` 写名称和版本，`skin.json` 写玻璃效果、浅色和深色。最简配色只需要每种明暗各 10 个颜色，不需要为每个页面单独配色。

> 在支持「导入皮肤」的 Android 版本中，从「我的 → 界面与导航 → 界面外观」管理本机皮肤。皮肤包不是 APK，也不要交给内容插件管理器。

## 导入、更新与移除

1. 下载[松间雾](examples/pine-mist.idjskin)，点「导入皮肤」，在系统文件选择器中选中原包，无需解压。校验通过后自动使用；提示中的「撤销」可恢复此前选择，并撤回这次安装或更新。取消选文件或校验失败不改变原状。
2. 同一 `id` 的新作品版本必须比已装版本高。更新会替换旧包并切换到新版；完全相同的文件再次导入只切换，不会多出一张卡片。同版本但文件不同（包括重新压缩）、旧版本、占用内置 ID 的包均不会覆盖。若希望两版共存，请为副本换一个 `id`。
3. 切换皮肤直接点卡片，明暗跟随系统，重启后仍使用上次选择。卡片下方显示本机包的版本及可选署名。「导出」通过系统文件选择器保存原包；要换设备，请导出后在另一台设备导入，不通过 WebDAV 同步。
4. 「删除」确认后只移除本机安装副本，不删除源文件或导出的文件。删除正在使用的皮肤会切回默认的拾色版，删除其他皮肤不切换。三套内置皮肤不提供导出或删除。若启动时已保存的皮肤缺失或损坏，则回到原版。

## 先改一份示例

[下载松间雾示例包](examples/pine-mist.idjskin?raw=true) · [查看清单](examples/pine-mist/manifest.json) · [查看完整明暗色表](examples/pine-mist/skin.json)

1. 下载示例包，用压缩工具打开。工具若不识别扩展名，可以先把副本改名为 `pine-mist.zip` 再解压。
2. 在 `manifest.json` 把 `id` 改成自己的稳定标识，例如 `river-pine`，再改名称、署名和简介。新作品从 `version: 1` 开始。
3. 在 `skin.json` 先改 `light` 的 `accent` 和 `onAccent`，再改 `dark` 的同一对。前者是主按钮底色，后者是按钮上的文字和图标。别忘了 `accent` 还会用作选中项文字，要一起检查 `surfaceSelected`。
4. 按[对比度检查](#对比度检查)核对两套配色，再[打包](#打包)。同一作品下次改色时保留 `id`，只递增 `version`。

## 清单 manifest.json

```json
{
  "formatVersion": 1,
  "id": "pine-mist",
  "name": "松间雾",
  "author": "示例作者",
  "version": 1,
  "description": "浅色用薄雾绿，深色用松林绿。"
}
```

| 字段 | 填写规则 |
|---|---|
| `formatVersion` | 包格式版本，固定为数字 `1`。不随作品更新递增，也不是内置目录的 `schemaVersion`。 |
| `id` | 小写英文字母开头，后续可用小写字母、数字、连字符、下划线。不可占用内置 ID `original`、`palette`、`cinnabar`。文件名不是 ID。 |
| `name` | 非空显示名称，可以使用中文。改名不必换 ID。 |
| `author` | 可选署名，可用笔名；不署名时省略此项。 |
| `version` | 作品版本，正整数，例如 `1`、`2`。不要写成 `"1.0"`。 |
| `description` | 非空简短说明，写清这套皮肤的配色特点。 |

## 色表 skin.json

直接复制[完整示例](examples/pine-mist/skin.json)。根对象包含 `glass`、`light`、`dark`，不需要 `definitions`、`defaultId` 或第二份清单。

`glass` 明暗共用。`liquid` 为布尔值 `true` 或 `false`，控制是否使用液态玻璃；`strength` 是 `0` 到 `1` 之间的数字。两项都要写。示例用 `true` 和 `0.72`。实际观感还与 `tabbar` 的透明度及下方内容有关。

### 每个明暗分支的 10 个必填色

| 字段 | 改变什么 | 松间雾 · 浅色 | 松间雾 · 深色 |
|---|---|---|---|
| `bg` | 页面背景 | `#EDF4F0` | `#121F1B` |
| `surface` | 模块、卡片、弹层底色 | `#FCFEFD` | `#1E302A` |
| `surfaceSelected` | 普通选中项底色 | `#D9EBE2` | `#304B40` |
| `text` | 标题和正文 | `#192D26` | `#E6F4ED` |
| `secondary` | 副标题和说明 | `#38574B` | `#BED8CC` |
| `tertiary` | 时间、来源等辅助文字 | `#506B60` | `#9DBBAE` |
| `accent` | 主按钮底色、选中项前景、进度 | `#28614D` | `#9ED9BD` |
| `onAccent` | 主按钮文字和图标 | `#FFFFFF` | `#0F3627` |
| `hairline` | 分隔线和边界 | `#C4D8CE` | `#3C554B` |
| `tabbar` | 悬浮底栏和迷你播放器的材质底色 | `rgba(252,254,253,.94)` | `rgba(30,48,42,.94)` |

颜色写成字符串。纯色用六位 `#RRGGBB`，透明色用 `rgba(红,绿,蓝,透明度)`，前三项为 0–255 整数，透明度用 `0`、`1` 或小数，例如 `0.94`。不要写 `#FFF`、八位十六进制、百分数或 CSS 变量。建议页面背景和正文使用不透明颜色，深色单独配，不直接反相。

### 按需添加的颜色

以下字段都放在对应的 `light` 或 `dark` 内，和 `accent` 同级。没写的部分由宿主补齐，浅色不会自动复制到深色。

| 可选字段 | 用途与缺省行为 |
|---|---|
| `elevated`、`placeholder` | 高层表面、占位底；分别沿用 `surface`、`surfaceSelected`。 |
| `success`、`warning`、`danger`、`liveDot` | 成功、警告、危险操作、直播标记；省略时使用宿主对应明暗的状态色。 |
| `favorite`、`ornamentGold` | 收藏色默认使用 `accent`；装饰色沿用宿主默认值，不作普通正文色。 |

**只想让底栏淡一点？** 把下面的两个字段合入示例的 `light` 对象。`scopes.dock` 单独管理底栏，`contentAccents.music.wash` 只调整唱片区域。两组可独立使用，不需要的整组省略。不要用这段片段替换完整的 `light`。

```json
{
  "scopes": {
    "dock": {
      "selected": "#E2F0E9",
      "onSelected": "#315F50",
      "inactive": "#506B60"
    }
  },
  "contentAccents": {
    "music": { "wash": "#DCEDE4" }
  }
}
```

### 局部颜色与成组字段

`scopes` 和 `contentAccents` 都是可选对象，分别写在 `light` 或 `dark` 下。下表列出的 `scopes` 色组可以整组省略；一旦添加某组，就要写齐该行的必填颜色。每个字段都使用与基础色相同的颜色格式。

| `scopes` 下的组名 | 组内必填颜色 | 生效区域 |
|---|---|---|
| `dock` | `selected`、`onSelected` | 底栏选中背景和前景；未选前景 `inactive` 可选，默认取 `secondary`。 |
| `videoHeader` | `control`、`indicator`、`shadow` | 视频首页刊头控件、指示器和阴影。 |
| `musicSleeve` | `middle`、`text`、`secondary`、`button`、`onButton`、`vinyl`、`groove` | 音乐唱片套、唱片和纹路。 |
| `novelCover` | `start`、`end`、`text`、`secondary`、`button`、`onButton`、`frame` | 小说书封、边框及按钮，不改变阅读纸张。 |
| `audioHeader` | `middle`、`end`、`text`、`secondary`、`wave` | 听书页头和声波。 |
| `sportsArena` | `edge`、`shade`、`shadow` | 赛事场馆边缘、遮罩和阴影。 |
| `profileHero` | `start`、`middle`、`bottom`、`button`、`onButton`、`artTint` | 「我的」最近观看区、按钮和内置插画。 |

`contentAccents` 按模块提供局部颜色，可按需单独设置。例如 `video.hero` 和 `video.hero2` 控制刊头渐变，`music.wash` 调整唱片套，`novel.sage` 调整书封中间色，`audio.apricot` 调整听书页头，`sports.field` 调整球场，`mine.sea` 调整「我的」插画背景。点号表示对象层级，写法见上面的 `music` 示例。不要复制内置的 `scopes.legacy`，也不要用局部颜色替换普通页面的基础色。

## 对比度检查

每个明暗分支检查下列 **11 对**，每对至少 **4.5:1**。一行有多个背景时，前景必须分别与每个背景配对。使用透明色时，先将背景叠到 `bg` 上，再把前景叠到结果上计算。

| 前景 | 逐一检查的背景 |
|---|---|
| `text` | `bg`、`surface`、`surfaceSelected` |
| `secondary` | `bg`、`surface` |
| `tertiary` | `bg`、`surface` |
| `accent` | `bg`、`surface`、`surfaceSelected` |
| `onAccent` | `accent` |

松间雾的最低值：浅色 `tertiary/bg` 为 **5.203:1**，深色 `accent/surfaceSelected` 为 **5.944:1**。这 11 对只覆盖基础文字。自定义底栏、状态文字、图片与玻璃区域还要看实际背景，尤其要检查渐变的两端。

## 打包

两个文件都使用 UTF-8、标准 JSON，不加注释、重复键或尾逗号。整个 ZIP 最多 1 MiB，两份 JSON 解压后合计最多 512 KiB。在压缩工具中**选中两个文件本身**，按 ZIP 格式压缩，再将后缀改成 `.idjskin`。打开压缩包后应直接看到：

```text
pine-mist.idjskin
├── manifest.json
└── skin.json
```

使用命令行时，先进入两个 JSON 文件所在的目录。以下命令创建示例包并列出内容：

```sh
zip -X ../pine-mist.idjskin manifest.json skin.json
unzip -Z1 ../pine-mist.idjskin
```

使用新的输出文件名，避免旧压缩包残留多余条目。v1 每包只放一套皮肤，不放外层文件夹、图片、脚本、远程资源或布局文件。皮肤包只改变视觉，不改变页面组织、播放队列和阅读偏好。

## 常见问题

| 现象 | 应检查的内容 |
|---|---|
| 找不到 `manifest.json` | 压缩包是否多了一层 `pine-mist/`，或文件实际名为 `manifest.json.txt`？ |
| `pine-mist.dark.accent: 缺少颜色` | 深色分支也要独立填写 10 个基础色。 |
| `pine-mist.light.scopes.dock.onSelected: 缺少颜色` | 补齐底栏前景，或删掉整个 `dock`，不要只留选中底。 |
| `accent / surfaceSelected` 对比度不足 | 浅色可加深强调色、减淡选中底，深色反向调整；随后重新检查 `onAccent/accent`。 |
| 提示更新需要更高版本 | 保留 `id`，将清单中的 `version` 改为比卡片上更大的整数后重新打包，不要修改 `formatVersion`。 |
| 没有导入入口 | 在「界面与导航」中切换到「界面外观」页签。若仍没有「导入皮肤」，请确认当前安装的 Android 版本已支持本机皮肤包。 |

需要核对具体校验规则时，可查看 Android 宿主的[包格式校验](../../android/app/src/main/java/com/iduanju/jiebudiao/data/SkinPackage.kt)、[色表解析与对比度检查](../../android/app/src/main/java/com/iduanju/jiebudiao/ui/theme/SkinRegistry.kt)和[局部颜色映射](../../android/app/src/main/java/com/iduanju/jiebudiao/ui/theme/SkinSurfaces.kt)。
