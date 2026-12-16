# Android 音乐登录修复

汽水音乐插件通过通用的 `PluginLoginDialog` 登录。音乐插件统一使用 idj1 的 `authQrStart` / `authQrPoll`、`accountProfile` 和手动 Cookie 导入能力，不需要重新导入插件。

## 二维码

原 `LocalQrCode` 只支持 QR Version 4/5、最多 106 个 UTF-8 字节。汽水登录链接的固定部分已达 89 字节，实测 35 字符 token 拼接后的内容为 124 字节；接口成功时也会因图片编码返回 null 而一直显示转圈。

现在使用 ZXing Core 3.5.3 在本机编码，自动选择 QR 版本，保留完整 UTF-8 内容及四模块静区。汽水二维码分别处理请求失败、编码失败、等待扫码、已扫码、过期及拒绝；过期/失败提供刷新入口，不继续显示加载转圈。错误信息不包含响应正文、token 或 Cookie。

## 网页登录

`music.douyin.com` 返回 `width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no`。仅设置 `useWideViewPort` / `loadWithOverviewMode` 不足以适配桌面布局。

插件账号统一由 `PluginLoginDialog` 承载，使用 manifest 的登录说明与二维码/手动 Cookie 验证；系统浏览器不与应用共享 Cookie，登录后由用户导入，并以 `accountProfile` 确认账号身份。Android 当前不提供插件级隔离网页登录容器；插件网页登录页适配组件已随站点专用音乐登录界面移除。

## 验证入口

```sh
cd android
./gradlew :app:testDebugUnitTest --tests '*MusicLoginTest'
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
```

`MusicLoginTest` 覆盖超过旧容量的链接、长 token、UTF-8 解码一致性，以及接口异常与缺失字段。

`MusicLoginSmokeTest` 留有历史站点网页登录适配回归记录；当前 UI 已改为通用插件登录弹窗，本测试中旧的 viewport 页面适配场景不再代表当前产品登录流程。

2026-12-04 验证完成：4 项 JVM 回归及 1 项真机插桩测试通过。官方二维码实际内容为 124 字节，刷新后二维码可重新解码为新会话；普通窗口、展开窗口及 1440px 测试页面的可见宽度/内容宽度分别为 0.9997、1.0003、1.0004。完整 APK 与测试 APK 均构建通过，已保留数据覆盖安装到 `com.iduanju.jiebudiao.audiobooktest`（版本代码 116，`1.0.12-android-audiobook-test-r5`）。原版 `com.iduanju.jiebudiao` 的版本与更新时间未变。实际扫码确认及授权后账号同步未由测试执行。
