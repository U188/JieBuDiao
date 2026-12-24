# 跨端 UI 交互契约

这份契约定义 Android Compose 的交互语义。

## 主壳

- `IdjNavigation` 在桌面端使用 rail，在手机端使用底部浮动导航，在平板和宽窗口使用 rail，在 TV 使用固定侧栏和可见焦点框。
- 导航切换保留已访问页面、滚动位置和媒体播放上下文。
- `IdjMediaDock` 在模块切换后仍然可见；展开到完整播放器时复用封面、标题和进度的视觉起点。

## 展示上下文

进入详情或播放器时，调用方可以提供 `contentID`、来源矩形和来源圆角。没有来源矩形时使用中心淡入，适用于键盘、深链和恢复场景。

## 媒体会话

展示模式固定为 `compact`、`focused`、`immersive`；播放状态固定为 `playing`、`paused`、`loading`、`error`、`noSource`。

切换展示模式不能重置媒体 ID、播放位置、选集、质量或错误上下文。播放失败和无源状态只刷新媒体区域。

## 动效

| 语义 | 默认时长 | 用途 |
| --- | ---: | --- |
| `pressMotion` | 160ms | 按下、收藏、播放、开关 |
| `selectionMotion` | 320ms | 导航、分类、筛选、胶囊移动 |
| `panelMotion` | 420ms | 抽屉、侧栏、命令面板、设置 |
| `heroExpandMotion` | 520ms | 海报到详情、Dock 到播放器 |
| `stateMotion` | 220ms | 加载、同步、缓冲、错误恢复 |
| `reducedMotion` | 150ms | 透明度反馈和明确状态变化 |

Reduce Motion 开启时，禁止位移、缩放、弹簧和共享元素几何插值，只保留透明度反馈与状态变化。
