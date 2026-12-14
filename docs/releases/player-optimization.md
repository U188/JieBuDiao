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
