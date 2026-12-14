# 跨端功能对齐与整合方案

**评估日期：** 2026-12-14  
**评估范围：** 筛选面板、在线歌单搜索、后台/息屏视频播放、Android 音乐体验  
**本次工作边界：** 本文是现状评估与实施建议；本次只检查、不改代码，未运行测试。以下结论基于列出的代码与规范证据。对于尚未确认的行为，明确列为后续核验项。

## 总体结论与优先级

| 优先级 | 需求 | 结论 | 主要工作 |
|---|---|---|---|
| P0 | 在线歌单搜索 | 已有（主链路已接入） | 统一跨端搜索、去重、取消与详情错误/空态，确认分页行为 |
| P1 | 后台/息屏视频播放 | 部分具备 | 统一 iOS/Android 设置语义、引擎暂停路径、后台、锁屏、PiP 和恢复行为 |
| P1 | 筛选面板 | 部分具备 | 对齐筛选交互；裁定 `selectType` 多选契约与各端状态模型；补齐 Android 首页入口/内嵌面板评估 |
| P2 | Android 音乐体验 | 部分具备 | 先补情绪电台和系统媒体音量同步，再评估 Cover Flow、Backdrop 与迷你播放条 |

优先级考虑是先稳定已有的跨端数据链路和播放生命周期，再处理筛选契约与平台入口差异；Android 音乐的视觉与交互移植可在功能能力补齐后推进。各项目可并行调研，但应按下文阶段顺序控制契约和验收依赖。

## 跨端能力矩阵

| 能力 | iOS | Android 手机 | Android TV | Desktop | 评估 |
|---|---|---|---|---|---|
| 找剧筛选面板 | 已有面板、年份/年代下拉、选中高亮、逐项清除、重置、sticky 展开 | 已有筛选卡、逐项移除、重置、sticky；普通 ChipRow，无专用竖向年份下拉 | 遥控友好的常驻 chip 行 | 常驻横向 chip，支持高亮与整体重置 | 交互模式不一致；桌面/TV 不具备折叠与年份下拉形态 |
| 插件首页内嵌筛选 | 支持首页可展开内嵌面板，并复用年份下拉 | 未发现与 iOS 相同的内嵌面板 | 未发现 | 首页仅提供入口 | Android 首页是否需要内嵌模式需产品确认并评估 |
| 在线歌单搜索与详情 | 已接入规范能力 | 已接入规范能力 | 未在本次事实中单独核实 | UI、控制器与 Rust 状态层已接 | 主能力基本齐备，需对齐边界行为与分页 |
| 后台/息屏视频 | 有明确设置入口、后台播放配置及音频会话、前后台恢复路径；MPV 引擎另有后台暂停路径待统一 | 有开关，ON_STOP 按设置决定是否暂停；`queued` 内容豁免，TV 暂停和视频 MediaSessionService 边界待统一 | 有独立 TV 播放暂停路径，后台策略待统一 | 本次未单独核实 | iOS 入口已确认，但引擎暂停路径可能覆盖开关；Android 多播放形态与 MediaSession 边界仍需统一 |
| 音乐发现/播放/详情 | 情绪电台、横向 Cover Flow、Backdrop 等设计参照 | 四子 Tab、二级导航、播放页、服务和详情基本具备；电台、系统音量 UI 与部分视觉/迷你条有差异 | 本次未单独核实 | 本次仅确认在线歌单搜索相关链路 | 本项聚焦 Android 对 iOS 音乐体验的补齐，不代表未列端能力缺失 |

## 1. 筛选面板

### 结论

**部分具备。** iOS 找剧页与插件首页已有较完整筛选交互；Android 手机具备筛选卡基础能力；Android TV 与 Desktop 采用常驻 chip 行。各端筛选状态与 `selectType` 多选规范之间存在需要裁定的模型差异。

### 证据与当前行为

- iOS 找剧：[CategoryView.swift:314-342](/home/ubuntu/JieBuDiao/STV/Views/CategoryView.swift:314)、[CategoryView.swift:452-477](/home/ubuntu/JieBuDiao/STV/Views/CategoryView.swift:452)、[CategoryView.swift:542-609](/home/ubuntu/JieBuDiao/STV/Views/CategoryView.swift:542) 已有 `filterPanel`、年份/年代 `Menu` 下拉、选中高亮、逐项清除、重置和 sticky 展开。
- iOS 插件首页：[HomeFeedPages.swift:892-1187](/home/ubuntu/JieBuDiao/STV/Views/HomeFeedPages.swift:892) 支持 `filterPanel` 插件首页可展开内嵌面板，并复用年份下拉。
- Android 手机：[CategoryScreen.kt:426-464](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/category/CategoryScreen.kt:426) 有筛选卡、逐项移除、重置和 sticky；选项使用普通 `ChipRow`，年份/年代没有专用竖向下拉。
- Android TV：[TvDiscoverFilter.kt:40-125](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/tv/discover/TvDiscoverFilter.kt:40) 使用面向遥控操作的常驻 chip 行，没有 sticky/折叠模式。
- Desktop：[discover_screen.dart:321-429](/home/ubuntu/JieBuDiao/desktop/lib/screens/discover_screen.dart:321) 使用常驻横向 chip，支持选中高亮和整体重置，没有年份下拉/折叠；首页只是筛选入口。
- 契约：[SPEC_ZH.md:78](/home/ubuntu/JieBuDiao/docs/plugins/SPEC_ZH.md:78) 的 `selectType` 支持 `multi`；现有状态基本是 `Map<String,String>` 单值模型，需要明确补齐多选或收紧契约。

### 缺口

1. 手机端、TV、Desktop 与 iOS 的面板组织和展开方式不同；年份/年代选择组件也不统一。
2. `selectType=multi` 与单值 Map 状态模型之间有契约落差。若插件配置多选，可能出现 UI 显示、状态序列化或查询参数不一致。
3. Android 插件首页未发现与 iOS 一样的内嵌可展开面板；Desktop 首页也只是入口。
4. TV 常驻 chip 行的遥控操作形态有平台合理性，不能直接按手机 sticky 面板替换；应对齐能力和状态语义，而非强行统一布局。

### 推荐整合/移植方案

1. 先以插件规范为准确认 `selectType=multi` 的产品语义：若要支持多选，将筛选状态升级为可表达多个值的模型，并检查请求参数、恢复状态、清除单项和重置；若产品只允许单选，则修订规范并明确兼容策略。不能只改 UI。
2. 统一筛选状态与操作语义：选中值、单项移除、全部重置、空值处理、sticky 展开状态及筛选条件变化后的刷新时机。
3. iOS 作为手机端交互参考，将年份/年代专用选择器和展开式筛选面板适配到 Android 手机；保留 Android TV 的遥控友好常驻行，并为 Desktop 评估折叠入口与年份选择器，不必复制移动端布局。
4. 单独评估 Android 插件首页内嵌面板：对照插件 `filterPanel` 能力与首页容器布局，确认是否实现同一配置能力；若实现，复用筛选状态和组件逻辑，避免首页与找剧页出现两套筛选语义。

### 优化点

- 对筛选配置、当前选中值和结果刷新建立清晰的数据边界，避免控件本地状态与查询状态分叉。
- 面板收起时保留已选条件摘要；平台使用各自适合的展开控件，但清除/重置结果保持一致。
- 为多选提供明确的已选计数、逐值移除和完整重置反馈；空选项及无结果场景也应有稳定表现。
- 筛选变更应避免重复触发并发查询，必要时取消旧请求或以最新筛选结果为准。

### 分阶段实施顺序

1. **契约裁定：** 确认 `selectType=multi` 是必须能力还是规范待收紧；梳理插件配置与请求参数格式。
2. **状态层对齐：** 更新共享语义和平台状态映射，覆盖单选、多选、清除与重置。
3. **手机端补齐：** Android 手机对齐筛选面板与年份/年代选择交互；核实 Android 首页是否需要内嵌模式。
4. **桌面与 TV 适配：** Desktop 补足相应能力；TV 保持遥控友好呈现并验证相同筛选状态语义。
5. **联调验收：** 使用单选、多选及年份/年代筛选插件验证跨端结果一致性。

### 验收与测试清单

- 单选、多选配置均能正确渲染、选择、取消单项、重置，并生成预期查询条件。
- `selectType=multi` 与实际存储、序列化及插件请求参数一致；旧单选插件兼容。
- 年份/年代选项可打开、选择、关闭，重新展开时状态正确；空选项不会导致异常。
- iOS、Android 手机、Android TV、Desktop 的选中状态和结果集合一致；布局与操作方式可按平台不同。
- sticky 展开/收起、滚动与筛选刷新交互正确；首页内嵌面板（若纳入）与找剧页状态语义一致。
- 连续快速切换筛选项时，不出现旧请求覆盖新结果或重复提交造成的错误状态。

### 风险/兼容性

- 将单值状态直接改为多值可能影响持久化数据、插件参数及已有插件的单选行为；需要向后兼容解析。
- 规范若保留 `multi` 而客户端继续单值实现，插件之间仍会出现平台差异；需先定契约再分端实现。
- TV 的焦点移动、遥控器返回和常驻 chip 行与触屏展开面板不同，跨端验收应检查操作语义而不是像素布局。
- Android 首页内嵌模式尚未在现有事实中确认，实施前需补充页面容器与插件配置核验。

## 2. 在线歌单搜索

### 结论

**已有，主链路基本具备。** 规范、iOS、Android 与 Desktop/Rust 均已接入 `searchPlaylists` / `playlistDetail`。后续重点是跨端一致性、竞态控制与边界状态。

### 证据与当前行为

- 规范：[SPEC_ZH.md:250-252](/home/ubuntu/JieBuDiao/docs/plugins/SPEC_ZH.md:250) 定义 `searchPlaylists` 与 `playlistDetail`。
- iOS：[PluginRuntime.swift:376](/home/ubuntu/JieBuDiao/STV/Plugins/PluginRuntime.swift:376)、[PluginProviders.swift:1331-1359](/home/ubuntu/JieBuDiao/STV/Plugins/PluginProviders.swift:1331)、[MusicProviderSearchResolve.swift:43-51](/home/ubuntu/JieBuDiao/STV/Music/MusicProviderSearchResolve.swift:43)、[MusicHomeTabs.swift:20-50](/home/ubuntu/JieBuDiao/STV/Music/MusicHomeTabs.swift:20) 与 [MusicHomeTabs.swift:1424-1429](/home/ubuntu/JieBuDiao/STV/Music/MusicHomeTabs.swift:1424) 已接入搜索与解析链路。
- Android：[PluginStore.kt:762-763](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/plugin/PluginStore.kt:762)、[PluginMusic.kt:182-204](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/PluginMusic.kt:182)、[MusicProviders.kt:337-343](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicProviders.kt:337) 与 [MusicProviders.kt:549-552](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicProviders.kt:549) 已接入相关能力。
- Desktop：[music_screen.dart:113-193](/home/ubuntu/JieBuDiao/desktop/lib/screens/music_screen.dart:113)、[music_screen.dart:912-1049](/home/ubuntu/JieBuDiao/desktop/lib/screens/music_screen.dart:912)、[app_controller_comic_music.dart:277-365](/home/ubuntu/JieBuDiao/desktop/lib/core/controller/app_controller_comic_music.dart:277)、[music.rs:297-359](/home/ubuntu/JieBuDiao/desktop/rust/src/state/music.rs:297) 与 [mod.rs:1186-1200](/home/ubuntu/JieBuDiao/desktop/rust/src/state/mod.rs:1186) 已接入 UI、控制器与 Rust 状态层。

### 缺口

- 现有事实确认了主链路接入，但未确认各端对重复歌单的去重规则、分页边界、加载中与空结果状态是否一致。
- 搜索词快速变化或切换 Provider 时，旧请求取消与结果竞态需要核验。
- 详情获取失败、无效歌单及部分数据场景的错误反馈与恢复方式需要对齐。

### 推荐整合/移植方案

保留现有各端调用链，以规范作为字段和调用行为基线，建立一套跨端行为约定：搜索输入与提交时机、结果去重键、排序稳定性、分页游标、请求取消、详情失败处理及空态文案。先核实当前实现差异，再只补齐偏差；对插件返回字段的兼容处理应集中在 Provider/解析边界。

### 优化点

- 搜索词或 Provider 改变时取消旧请求，或忽略过期响应，保证结果对应当前条件。
- 明确跨页去重键和分页结束判定，避免重复项或漏项。
- 为无结果、加载失败、详情失效、部分字段缺失提供可恢复反馈。
- 搜索结果进入详情后返回时，合理保留搜索条件和滚动位置。

### 分阶段实施顺序

1. **行为盘点：** 对照规范逐端检查输入、字段解析、分页、去重、错误和取消行为。
2. **约定统一：** 确定统一数据语义与状态转换，不改变已兼容的插件调用格式。
3. **竞态与边界补齐：** 按端修复旧请求覆盖、重复项及详情错误/空态问题。
4. **回归验证：** 使用同一组插件样本覆盖三端主链路和异常响应。

### 验收与测试清单

- 搜索与歌单详情调用符合规范，三个端对同一插件结果的字段解释一致。
- 连续输入、快速切换 Provider、离开页面再返回时，过期响应不覆盖当前结果。
- 分页连续加载无重复项，结束条件正确；空页、重复页及缺失分页信息有确定处理。
- 无结果、网络错误、详情失效、字段缺失均有可理解状态且可继续搜索/重试。
- 打开详情后返回，搜索词与必要的列表位置保持合理。

### 风险/兼容性

- 不同插件可能采用不完整或不稳定的 ID；去重键需在可靠 ID 与 URL 等回退字段之间有明确规则。
- 过度严格的字段校验可能使历史插件结果消失；解析应维持已有容错并对缺字段降级。
- 取消请求不一定能中止底层网络调用，至少需要防止过期结果更新 UI。

## 3. 后台/息屏视频播放

### 结论

**部分具备。** Android 有明确设置开关，并按设置处理进入后台时的暂停；iOS 已有明确设置入口、配置、音频会话和前后台恢复相关实现。但两端仍存在引擎级无条件暂停、`queued` 豁免、TV 暂停策略和视频 MediaSessionService 缺失等边界未统一问题。

### 证据与当前行为

- Android 设置与生命周期：[PlaybackSettingsScreen.kt:60](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/profile/PlaybackSettingsScreen.kt:60)、[PlaybackSettingsScreen.kt:97-100](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/profile/PlaybackSettingsScreen.kt:97) 有开关；[PlayerScreen.kt:96-113](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/player/PlayerScreen.kt:96) 在 `ON_STOP` 根据开关决定暂停或继续，但 [PlayerScreen.kt:101](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/player/PlayerScreen.kt:101) 对 `session.queued` 内容有豁免。
- Android TV：[TvPlayerScreen.kt:208](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/tv/player/TvPlayerScreen.kt:208) 在 `ON_STOP` 直接暂停，需与手机端后台开关语义统一。
- iOS 设置入口：[SourcesView.swift:25](/home/ubuntu/JieBuDiao/STV/Views/SourcesView.swift:25)、[SourcesView.swift:132-135](/home/ubuntu/JieBuDiao/STV/Views/SourcesView.swift:132) 已提供“后台播放（熄屏听剧）”开关，并读写 `stv.player.backgroundPlay`。
- iOS 后台路径：[PlaybackCoordinator+PiP.swift:136-204](/home/ubuntu/JieBuDiao/STV/Playback/PlaybackCoordinator+PiP.swift:136) 有 `backgroundPlay` UserDefaults、`AVAudioSession`、`setBackgroundAudioOnly` 与前台恢复；[AVPlayerEngine.swift:364-373](/home/ubuntu/JieBuDiao/STV/Playback/Engine/AVPlayerEngine.swift:364) 处理画面层解绑/重绑。
- iOS MPV 引擎边界：[MPVPlayerEngine.swift:264-277](/home/ubuntu/JieBuDiao/STV/Playback/Engine/MPVPlayerEngine.swift:264) 进入后台时会在引擎层无条件设置 `pause` 并解绑视频轨道，可能与后台音频开关的预期冲突。
- [v1.0.22-release.md:5](/home/ubuntu/JieBuDiao/docs/releases/v1.0.22-release.md:5) 是历史声明，不作为当前行为或入口存在的证据。

### 缺口

1. iOS 设置入口已存在，但 `MPVPlayerEngine.swift:264-277` 的后台处理会无条件暂停，可能覆盖 `backgroundPlay` 开启时的音频继续播放预期。
2. Android 手机 [PlayerScreen.kt:101](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/player/PlayerScreen.kt:101) 对 `queued` 内容豁免后台暂停；TV [TvPlayerScreen.kt:208](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/tv/player/TvPlayerScreen.kt:208) 直接暂停，两种边界需要统一定义。
3. Android 当前有音乐/小说等 `MediaSessionService`，但本次证据中未见视频专用 `MediaSessionService`；视频后台控制、通知和系统媒体键是否应纳入该服务需要产品与架构决策。
4. 两端开关命名和“普通后台、息屏、PiP”所控制的范围可能不同，需要统一产品定义。
5. 音频中断、系统回收、回前台后视频层恢复等边界需逐项验收；代码路径存在不等于用户场景已验证。

### 推荐整合/移植方案

保留已确认的 iOS 设置入口和 `backgroundPlay` 读写链路，优先梳理 MPV 引擎 `handleDidEnterBackground` 与协调器后台策略的调用关系，避免引擎层无条件暂停覆盖开关语义。随后统一 Android 手机 `queued` 豁免、TV 直接暂停及视频是否接入 `MediaSessionService` 的边界，再按播放生命周期定义行为矩阵：普通进入后台、锁屏、PiP、系统音频中断、用户关闭后台播放、回前台恢复。各端继续使用本地平台播放机制，但以相同用户可观察行为验收。

### 优化点

- 设置文案明确说明后台音频播放对视频画面、PiP 的影响，避免开关语义含糊。
- 用户关闭后台播放后，进入后台或锁屏应按同一规则暂停；回前台可按产品定义恢复。
- 音频中断恢复应尊重用户主动暂停/关闭开关的状态，避免意外自动续播。
- 回前台时校验播放状态、进度和画面层绑定一致，避免黑屏或音画状态分离。

### 分阶段实施顺序

1. **冲突核验：** 继续检查 iOS `SourcesView`、`PlaybackCoordinator+PiP` 与 `MPVPlayerEngine` 的状态转移，确定无条件暂停是否应受 `backgroundPlay` 约束。
2. **Android 边界裁定：** 明确 `queued` 内容、TV 播放和视频 `MediaSessionService` 的后台行为，以及与手机开关的关系。
3. **语义对齐：** 定义设置开关覆盖的场景与两端状态转移，确定音频中断和 PiP 的优先关系。
4. **生命周期验收：** 在真实设备上覆盖后台、锁屏、PiP、中断及回前台恢复。

### 验收与测试清单

- 分别测试普通进入后台、锁屏、PiP；记录开关开启与关闭时的预期播放/暂停行为。
- 播放过程中接听电话、触发系统音频中断或切换音频路由，验证中断和恢复状态。
- 用户主动暂停后发生后台切换或中断，不应错误自动续播。
- 从后台/PiP 返回后，播放进度连续，视频画面层恢复，控制状态与实际播放一致。
- 重启应用后检查设置持久化；核验 iOS [SourcesView.swift:132-135](/home/ubuntu/JieBuDiao/STV/Views/SourcesView.swift:132) 设置项可发现、可更改且与 AVPlayer/MPV 播放器行为一致。
- Android 分别验证普通视频、`queued` 内容和 TV 播放在开关开启/关闭时的后台行为；确认是否需要视频专用 `MediaSessionService` 承载通知、媒体键和后台播放。
- 测试设备/系统版本覆盖项目声明支持范围，并记录权限、系统后台策略对结果的影响。

### 风险/兼容性

- iOS 后台音频会话、PiP 和屏幕熄灭行为受系统版本及应用能力配置影响；应在目标系统版本和真实设备验证。
- `backgroundPlay` key、默认值或历史设置若与 Android 不同，迁移时避免静默改变用户偏好。
- 将“后台播放”泛化为“息屏播放”可能掩盖 PiP 等不同状态，产品定义需覆盖具体场景。
- iOS 设置入口虽已确认，但 `MPVPlayerEngine.swift:264-277` 的无条件暂停可能造成配置与实际行为不一致；需以当前代码路径和真实设备操作共同验收。
- Android `queued` 豁免、TV 暂停和缺少视频 `MediaSessionService` 可能导致不同内容类型的后台行为不一致。

## 4. Android 音乐体验

### 结论

**部分具备。** Android 已有发现/排行/典藏/曲库四子 Tab、二级导航、播放页、播放服务与歌手/专辑/榜单/歌单详情。与 iOS 相比，情绪电台、系统媒体音量 UI、横向 Cover Flow、Backdrop 和迷你播放条能力存在差距。

### 证据与当前行为

- 信息架构：[MusicScreens.kt:155](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicScreens.kt:155) 有发现/排行/典藏/曲库四子 Tab；[MusicSecondaryScreens.kt:96](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicSecondaryScreens.kt:96) 有二级导航；[MusicNowPlayingViews.kt:160](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicNowPlayingViews.kt:160) 有播放页。
- 玻璃安全底座：[GlassRenderSafety.kt:62](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/components/GlassRenderSafety.kt:62)、[LiquidGlassEngine.kt:58](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/ui/components/LiquidGlassEngine.kt:58) 提供 API 31+/33+ 玻璃渲染安全底座；[MusicNowPlayingViews.kt:277](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicNowPlayingViews.kt:277)、[YimengMusicTheme.kt:323](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/YimengMusicTheme.kt:323) 的播放页背景为 `YMDreamField`，不是 backdrop。
- 唱片浏览：[MusicHomeTabs.kt:943](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicHomeTabs.kt:943) 是竖向可拖 3D 唱片栈，不是 iOS 横向 Cover Flow。
- 电台：[MusicProviders.kt:285](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicProviders.kt:285) 有 FM/日推回退；没有 iOS 14 情绪电台的对应能力。参照：[CodaMusicDesign.swift:675](/home/ubuntu/JieBuDiao/STV/Music/CodaMusicDesign.swift:675)、[MusicViews.swift:847](/home/ubuntu/JieBuDiao/STV/Music/MusicViews.swift:847) 与 [MusicViews.swift:1320](/home/ubuntu/JieBuDiao/STV/Music/MusicViews.swift:1320)。
- 播放服务：[MusicPlayerController.kt:60](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicPlayerController.kt:60)、[MusicPlaybackService.kt:10](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicPlaybackService.kt:10) 已有完整播放服务；[MusicEffects.kt:51](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicEffects.kt:51) 是输出设备监控，不是系统音量条。
- 迷你播放条：[MusicMiniPlayer.kt:159](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicMiniPlayer.kt:159) 已有迷你条，但缺上一首与进度拖动。
- 详情：[MusicDetailScreens.kt:97](/home/ubuntu/JieBuDiao/android/app/src/main/java/com/iduanju/jiebudiao/music/MusicDetailScreens.kt:97) 已有歌手/专辑/榜单/歌单详情，基本具备。

### 缺口

1. 缺少 iOS 14 情绪电台能力；FM/日推回退不能覆盖按情绪生成内容的体验。
2. 缺少与系统媒体音量同步、可视化的系统音量 UI；现有输出设备监控不能替代。
3. 唱片浏览与播放页视觉不同：当前为竖向 3D 唱片栈和 `YMDreamField`，与 iOS 横向 Cover Flow/Backdrop 不同。
4. 迷你播放条缺上一首和进度拖动；详情能力基本齐备，主要考虑视觉与交互一致性。

### 推荐整合/移植方案

按功能价值分层推进。首先实现情绪电台的 Android 数据与交互路径，并确认服务端/Provider 是否具备情绪标签或种子推荐接口；设计可用的 FM/日推回退。同步梳理 Android 系统媒体会话和音量读取/变更约束，形成符合 Android 系统行为的音量展示。随后以 iOS Cover Flow 与 Backdrop 为交互/视觉参照，适配 Android 的玻璃渲染安全底座和 `YMDreamField`，避免照搬可能不适合不同屏幕/系统版本的实现。最后补齐迷你播放条控制，并统一详情页关键层级与操作。

### 优化点

- 情绪电台提供清晰的情绪选择、加载、空结果和回退反馈；区分真实情绪推荐与通用 FM/日推回退。
- 系统媒体音量 UI 与当前输出设备及系统音量保持同步，外接设备切换时更新状态；避免将音效或设备监控误显示为音量状态。
- Cover Flow 支持触控、焦点与无障碍操作；玻璃/backdrop 效果按设备能力降级，保证文字对比和播放控制可读。
- 迷你播放条增加上一首与可拖动进度，明确点击主区域展开播放页、点击控件执行播放操作。
- 复用现有播放服务与详情数据，不在 UI 层重复维护播放状态。

### 分阶段实施顺序

1. **P2.1 情绪电台：** 核对接口与推荐数据来源，确定情绪分类、结果及回退策略，再实现交互和状态。
2. **P2.2 系统音量同步：** 设计基于 Android 系统媒体会话/音量的状态读取、变化监听与用户控制体验，处理输出路由切换。
3. **P2.3 Cover Flow 与 Backdrop：** 在现有玻璃安全底座上实现可降级的横向浏览和播放页背景效果，开展性能及可读性验证。
4. **P2.4 迷你条与详情视觉：** 补上一首、进度拖动及状态同步，随后统一详情页视觉层级。

### 验收与测试清单

- 情绪分类可选择并加载对应内容；无数据/失败时有明确反馈，回退内容可识别且可播放。
- 播放、暂停、切歌、系统音量变化及输出设备切换后，音量 UI 与真实系统状态一致；检查耳机、蓝牙和系统音频焦点场景。
- Cover Flow 的拖动、点选、焦点及无障碍操作正常；低能力设备或不支持效果时可平稳降级。
- Backdrop/玻璃背景在亮暗内容上保持控制文字和按钮可读；页面滚动及动画无明显卡顿。
- 迷你播放条上一首、播放/暂停、进度拖动与播放服务状态一致；切换歌曲后进度范围及时更新。
- 歌手、专辑、榜单、歌单详情入口与返回路径正常，已有详情能力不回退。
- 后台播放、通知控制与服务生命周期继续正常，新增 UI 不创建第二份播放状态。

### 风险/兼容性

- 情绪电台依赖可用的推荐接口或标签数据；若数据源不支持，需先定服务端/Provider 能力，回退策略不能冒充情绪推荐。
- Android 对系统音量和音频路由的控制受系统版本、权限、设备和外接设备影响；实现应遵循系统能力并在多设备验证。
- Backdrop、实时模糊和玻璃效果可能带来 GPU/内存成本；应保留现有安全底座和降级路径，关注低端设备表现。
- Cover Flow 与现有竖向 3D 唱片栈交互不同，切换设计需检查手势冲突、横竖屏及 TV/平板适配范围。
- 迷你条进度拖动要与后台播放服务同步，避免 UI 本地进度覆盖真实播放位置。

## 总体验收与交付建议

每个阶段完成后，先在目标端做功能验收，再执行跨端同数据/同场景对照。验收记录应至少包含设备与系统版本、插件样本或媒体来源、操作步骤、期望结果和实际结果。本文不代表这些测试已经运行。

实施前的必需决策有两项：筛选 `selectType=multi` 的契约取舍，以及后台播放开关与各端引擎/播放服务暂停路径的统一。iOS 设置入口已确认，当前重点不再是找入口，而是处理 `MPVPlayerEngine` 无条件暂停与 Android `queued`/TV/视频 MediaSessionService 边界。上述决策会影响后续兼容方案；其余工作可按总体优先级推进。建议的总顺序为：

1. 在线歌单搜索边界行为盘点与跨端一致性修复（P0）。
2. 视频后台播放语义对齐，处理 iOS MPV 无条件暂停并统一 Android `queued`、TV 和视频 MediaSessionService 边界（P1）。
3. 筛选多选契约裁定、状态模型对齐及手机/桌面交互补齐（P1）。
4. Android 音乐情绪电台与系统音量同步（P2 前半）。
5. Android Cover Flow、Backdrop、迷你播放条及详情视觉完善（P2 后半）。
