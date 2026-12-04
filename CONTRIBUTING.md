# 贡献指南

## 项目背景

本项目是照着 **JMComic Android 客户端**与**禁漫天堂（18comic）站点**重写的原生客户端，
仅保留看漫画必需的功能。提交改动前请先读 README 里的「关于本项目」与「免责」两节。

## 提 issue

说清楚三件事就行：**你做了什么 → 你期望什么 → 实际发生了什么**。如果是界面问题，附截图；如果是崩溃，附 `crash.txt` 的内容（应用私有目录下，主界面启动时会以覆盖层显示，可以直接复制）。

## 改代码

这个工程不用 Gradle，全靠 `build.sh` 七步。动手前先读 README 里「构建链上的三个坑」——尤其是 `strip_params.py` 那一条，它看起来像 hack，但拿掉就构建不出来。

几条约定：

- **不加第三方库。** 没有 AndroidX，所有控件都是手写的 framework 控件。引入 AppCompat / Material / RecyclerView 会让构建链失效。
- **颜色走主题。** 不要硬编码 `Color.WHITE` / `0xFF212121` 之类，用 `Ui.bg()` / `Ui.card()` / `Ui.fg()` / `Ui.fg2()` / `Ui.divider()` / `Ui.placeholder()`，否则暗色主题会漏掉你的界面。
- **网络请求走 `Api`。** 不要在界面层自己拼 URL 或加解密。
- **图片加载走 `Img`。** 它负责内存/磁盘缓存、线程池和打乱还原；绕过去会踩到 `RejectedExecutionException`。
- **改了偏好的 key 要兼容旧值。** `ReaderPrefs` 里的字段可能已经在用户机器上了。

## 提交

一个 commit 做一件事，信息写清楚改了什么、为什么改。不需要签名，不需要改版本号——版本号在发版时统一改 `AndroidManifest.xml` 和 `SettingsActivity` 的关于文案。
