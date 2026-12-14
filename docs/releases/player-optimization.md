# 播放器与 iOS 界面优化

## 播放体验

- **iOS 智能选核与恢复**：Auto 模式按容器和编码特征选择 AVPlayer 或 MPVKit；手动选择仍优先使用指定内核并保留跨核兜底。对解码失败按系列、CDN 和画质记忆，优先尝试更低画质，并改善首帧及黑屏检测。
- **Android Auto 选核与恢复**：在用户开启 MPV 实验选项且片源通过现有设备和安全路由检查后，按编码能力选择播放器。区分视频解码失败与音频/网络故障，按画质降档；MPV 失败后恢复到 ExoPlayer。
- **保留现有缓冲链路**：继续使用已有预缓冲、预加载、代理、缓存与并行 Range 下载逻辑。
- **强制片源身份匹配**：恢复偏好和已尝试流使用完整 episode、线路、stream ID 与 URL 身份，避免 URL 哈希碰撞或同 ID 不同 URL 导致错误复用。

## iOS 界面与适配

- 改进折叠屏/大画布方向判断与播放器布局。
- 优化封面图片解密、映射及缓存处理。
- 为首页分类/筛选刷新增加状态保护，避免过期请求覆盖最新筛选结果。

## 验证

- Android 播放器目标单测：DecoderCapsPick 16 项、MpvRoutePolicy 1 项、RecoveryIdentity 1 项及 ForcedStreamPolicy 2 项均通过。
- Android `compileDebugKotlin` 与 Debug APK 构建通过。
- iOS 测试需在 macOS/Xcode 环境执行；当前 Linux 环境不可运行。
- iOS 分类筛选切换 genre、插件或重置时同步失效旧面板及其 bindings；新面板只保留仍有效的筛选选项。
- Desktop Rust 与 Dart 对字符串 selectType 统一大小写不敏感解析；Rust 同时拒绝超出 i32 范围的数值。

## 跨端对齐补充（2026-12-15，工作区待提交）

- iOS、Android 手机/TV、Desktop 筛选支持 `selectType=multi` 的多值选择；genre 保持单选，切换或移除时清除依赖筛选。插件请求保持平铺 ID 数组。
- Desktop 支持字符串/数字 selectType，并为筛选面板、结果和分页加入过期响应保护；面板加载期间忽略旧选项点击，返回后清理无效选择。
- Android 小说视频按后台播放偏好及 PiP 状态限制播放；关闭播放门会暂停，章节解析期间重新开门不会恢复旧媒体，用户暂停意图独立保留。
- Android 音乐新增关键词场景电台、系统媒体音量、横向 Cover Flow、迷你条上一首及进度拖动。场景搜索无结果不使用榜单替代。
- Android 常规构建默认包含 TVBox Python 运行时；受限构建仍可用 `-Pidj.python=false` 显式关闭。已检查 Debug APK 包含 Python 3.8、Chaquopy、标准库和站点执行脚本。
- iOS 后台音频意图会传递给替换引擎；MPV 后台播放保持视频轨关闭，恢复视频时保留用户暂停。首页摘要使用行类型和选项 ID 的组合身份，移除 genre 会重载面板。

### 本轮验证范围

- Desktop 筛选测试 12 项通过，包含旧结果、旧分页、旧面板响应和加载期间点击的竞态。
- Android 筛选/插件解析 6 项、音乐纯逻辑 3 项、小说视频播放门 2 项定向测试通过；Kotlin 编译成功。播放门单测不覆盖真实 ExoPlayer/MediaSession stop 的设备行为。
- 默认含 Python 的 Debug APK 构建成功；显式关闭 Python 的 Kotlin 编译成功。最终源码复审仍在进行，最终 APK 待全部修复合入后重建。
- iOS 增加后台播放/暂停、引擎替换及首页筛选身份测试源码；当前 Linux 无 Swift/Xcode，未验证编译和运行。Android/iOS 的息屏、PiP、系统中断和前台恢复仍需设备验证。
