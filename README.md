# JMReader

一个干净的漫画阅读客户端，用原生 Android 手写（无第三方 UI 库）。

**没有广告，没有视频，没有小说，没有游戏，没有签到。** 只有漫画：浏览、搜索、阅读、下载。

[![最新版本](https://img.shields.io/github/v/release/WHITEJRCK/JMreader?label=%E4%B8%8B%E8%BD%BD)](https://github.com/WHITEJRCK/JMreader/releases/latest)
[![License](https://img.shields.io/github/license/WHITEJRCK/JMreader)](LICENSE)

---

## 关于本项目

**这个软件是照着 JMComic 这款 App 和它所对接的漫画站点开发的。**

具体来说：

- **数据来源**：本客户端不生产、不存储、不托管任何内容。所有漫画、图片、评论、账号数据都来自
  禁漫天堂（18comic）及其移动端所对接的站点。客户端本身只是一个访问层。
- **开发参照**：功能与接口是照着 **JMComic 移动客户端**（Android 版，`com.a7m3p9xv.t6qk2z8.app`，
  Capacitor + React 打包）逆向分析出来的。站点没有公开的 API 文档，主机发现、请求签名、
  响应加密、图床地址规则、图片打乱算法等全部是从该客户端的运行时行为中观察并复刻的，
  目的是做出一个与站点兼容的客户端。
- **界面参照**：界面布局与交互参考 **[EhViewer](https://github.com/Ehviewer-Overhauled/Ehviewer)**
  的开源实现思路（多板块横滑推荐、抽屉式侧栏、三向阅读器、跟手翻页等），但代码全部重写。
- **为什么重做**：原客户端内置大量广告位、短视频入口、小说、小游戏、签到、一番赏等与看漫画
  无关的模块。本项目只保留看漫画必需的那部分功能，用原生控件重写，因此体积极小、启动快、
  没有广告和追踪。

### 免责

- 本站点的内容版权归原作者及站点所有，本项目**不提供、不分发、不托管任何漫画内容**。
- 站点协议细节是从公开的客户端网络行为中观察得到，仅用于实现兼容客户端；如有侵权或违反
  站点条款之处，请联系删除。
- 请遵守你所在地区的法律法规以及所访问站点自身的服务条款。使用本项目产生的任何后果由
  使用者自行承担。

---

## 功能

- **首页**：多板块横滑推荐 + 最新上架无限滚动
- **分类**：分类 / 子分类 / 排序（最新、最多爱心、总排行、月排行、图片最多、最旧）级联筛选
- **搜索**：关键词搜索，支持站点 / 作品 / 作者 / 标签 / 角色五类；带过滤面板（分类 + 自定义标签，热标签快捷添加）
- **详情**：封面、作者、统计、标签、简介、相关作品、分卷章节、预览缩略图、评论区
- **阅读器**：三种翻页方向（上下 / 左开 / 右开）、三种页面缩放、双指缩放 1–3 倍、放大后拖动看图、放大后不松手跟手翻页、双击缩放、音量键翻页（可反转方向）、进度记忆、自动翻页
- **离线下载**：整本下载、断点续传、离线阅读（下载时即完成图片还原，阅读零解压开销）
- **账号**：登录后收藏、追更、评论
- **主题**：亮色 / 暗色 / 跟随系统，全界面即时生效
- **设置**：翻页方式、页面缩放、自动翻页、屏幕常亮、显示进度 / 时钟 / 电量、音量键翻页与方向、屏幕方向、全屏、列表列数、阅读缓存大小、下载路径
- **翻译**：阅读页自动识别并翻译画面文字（日文 / 中文 / 英文 / 韩文），译文可按原文位置盖在气泡上、贴在旁边、或列在页面下方；支持竖排、字色、底板透明度调节

## 界面

主色 `#1E88E5`，卡片式布局，圆角封面，底部两个主 tab（首页 / 分类），右侧滑出抽屉放收藏、追更、历史、下载、翻译设置、设置。

## 下载

安装包在 [Releases](https://github.com/WHITEJRCK/JMreader/releases/latest)：

| 版本 | 大小 | 说明 |
| --- | --- | --- |
| v1.0.34 | 405 KB | 内嵌画面翻译（竖排 / 字色 / 底板透明度）、下载诊断加固、线路重试 |
| v1.0.31 | 385 KB | 新图标、JM 号直达 |

要求 Android 5.0（API 21）及以上。

## 构建

不需要 Android Studio，也不需要 Gradle。依赖只有 JDK 与 Android SDK 的 `build-tools`。

```bash
# 1. 准备签名密钥（首次，只需一次）
mkdir -p keystore
keytool -genkeypair -keystore keystore/jmreader.jks -alias jmreader \
        -keyalg RSA -keysize 2048 -validity 10950 \
        -storepass android -keypass android \
        -dname "CN=JMReader, OU=Dev, O=Dev, L=NA, S=NA, C=CN"

# 2. 构建（自动从 ANDROID_HOME 定位 SDK 与 build-tools）
ANDROID_HOME=/path/to/android-sdk ./build.sh
# 产物：build/jmclient.apk
```

路径找不对时可以逐项覆盖：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `ANDROID_HOME` | 依次尝试 `~/Android/Sdk`、`~/Library/Android/sdk`、`/usr/lib/android-sdk`、`/opt/android-sdk` | SDK 根目录 |
| `BT` | `$ANDROID_HOME/build-tools` 下版本号最大的一个 | `aapt2` / `zipalign` / `apksigner` 所在目录 |
| `SDKJAR` | `$ANDROID_HOME/platforms/android-27/android.jar`（找不到则往上试） | 编译用 `android.jar` |
| `D8JAR` | `$BT/lib/d8.jar` | d8 的 jar |
| `KS` | `keystore/jmreader.jks` | 签名密钥 |

### 构建链上的三个坑

这套工程不用 Gradle，所以每一步都自己跑。踩过的坑记录在这里，改构建脚本时别踩回去：

1. **javac 用 `-classpath` 而不是 `-bootclasspath`**
   用 `-bootclasspath` 时 javac 解析不到 `LambdaMetafactory`，报
   `Fatal Error: Unable to find method metafactory`。这个工程大量用 lambda，会直接编译失败。

2. **d8 必须是 8.x 版本**
   老版 `d8.jar`（1.0.35）处理不了本工程的 dex。若 build-tools 自带的 `lib/d8.jar` 版本过老，
   换成 8.x 的 d8（如 8.2.2）并通过 `D8JAR` 指定。另外 d8 的 `--output`
   目录必须**预先存在**，否则报 `Invalid output: ... must be a .zip or .jar archive or an existing directory`。

3. **javac 21 生成的 `MethodParameters` 会让 r8/d8 崩溃**
   javac 21 给 lambda 合成参数写入无名 `MethodParameters` 条目，d8/r8 解析时抛
   `NullPointerException: ... DexString.<init>`。`-g:none` / `-g` 都无效（该属性与调试信息无关）。
   解法是 `tools/strip_params.py`：直接对 `.class` 做二进制补丁，删掉每个成员的
   `MethodParameters` 属性并把 `attributes_count` 减一。
   **实现要点：必须按成员在文件中出现的顺序从后往前处理**，否则前面的偏移会全部错位、class 文件被写坏。

## 项目结构

```
src/com/jmreader/app/
  App.java               Application：崩溃日志落盘（无 logcat 环境下排查用）
  Api.java               网络层：主机发现、签名、AES 解密、全部业务接口
  Img.java               图片加载：内存 LRU + 磁盘缓存 + 线程池 + 打乱还原
  Ui.java                主题取色、dp、圆角、常用控件
  RoundImageView.java    圆角图片（clipPath + CENTER_CROP）
  MainActivity.java      主界面 + 右滑抽屉
  HomeView.java          首页 / 分类 tab
  ComicGrid.java         自适应列数封面网格（分页加载）
  ComicActivity.java     详情页
  ReaderView.java        阅读器视图（三种翻页模式、缩放、平移、跟手翻页）
  ReaderActivity.java    阅读页 + 工具栏 + 菜单
  Downloader.java        离线下载（多线程、断点续传、原子写）
  DownloadActivity.java  离线列表（封面 + 标题 + 标签）
  SearchActivity.java    搜索 + 过滤面板
  ListActivity.java      收藏 / 追更 / 历史 列表
  LoginActivity.java     登录
  SettingsActivity.java  设置（阅读 / 显示 / 首页 / 下载）
  TransActivity.java     翻译设置（抽屉进入）
  Trans.java             翻译：OCR + 翻译接口 + 行框归一化
  ReaderPrefs.java       阅读、界面与翻译偏好（SharedPreferences）
tools/strip_params.py    剥离 javac 21 的 MethodParameters
tools/jmfetch.py         协议复现（主机发现 / 解密 / 取章节图），排查接口用
tools/unstrip.py         打乱还原的参考实现（与 App 内算法一致）
res/                     资源（主题、启动图标）
```

约 9000 行 Java，`minSdk 21` / `targetSdk 30`，APK 约 400 KB。

## 一些实现说明

**图片打乱还原。** 站点返回的章节图是纵向打乱切片，需要按规则重排。切条数由
`md5(图片目录 id + 文件名主干)` 的末字符决定，且只有当作品 id 大于等于站点给出的
`scramble_id` 时才需要还原。还原必须在**全尺寸位图**上做整数像素搬运，再缩放：
用 `Canvas.drawBitmap` 会因为密度插值产生横向接缝，先降采样再还原则会因高度变化让条带错位。

**下载时即还原。** 离线下载把图片还原后再以 JPEG 存盘，`info.json` 里记 `fixed=true`，
离线阅读时不再做第二次还原——否则几百页每页都要全尺寸解码再重排，打开就是黑屏等半天。
落盘走 `.tmp` → rename 的原子写，并做长度与可解码性校验，中断不会留下半张图。

**无 logcat 的排查方式。** 开发环境拿不到 logcat，所以 `App.java` 装了全局
`UncaughtExceptionHandler`，把栈写进应用私有目录的 `crash.txt`，主界面启动时以覆盖层显示。

## 翻译

阅读页会把当前页交给 OCR 识别出文字行与它们的坐标，再把每行送去翻译，最后按原坐标
贴回画面上。**不申请悬浮窗权限，不录屏，不读取其他应用的画面**——只处理阅读器自己
加载的这一页图片，所以不需要任何系统级屏幕权限。

- **引擎**：识别用 [ocr.space](https://ocr.space/ocrapi) 的云端接口（免费额度每月 25000 次），
  翻译用 [MyMemory](https://mymemory.translated.net/) 的公开接口。两者都不需要注册即可试用；
  内置的公共 Key 有频率限制，若提示失败可在 `ocr.space/ocrapi/freekey` 用邮箱申请一个填进设置里。
- **只翻本页**：图片本身就在内存里，直接送识别，不经过系统截屏通道。
- **三种呈现**：盖在原文气泡上（白底可调透明度）、贴在原文旁边、列在页面下方。
- **竖排**：日漫气泡多为竖排，译文可切换为从右往左、单列自上而下的日式排版。
- **自动**：翻到新的一页自动识别翻译，可设置连续翻译 1 / 2 / 3 / 5 / 10 页。
- **不落盘**：译文不写磁盘，每翻到一页现识别现翻译。

实现见 `Trans.java`（接口与坐标归一化）、`ReaderView.java`（贴回画面的绘制）、
`TransActivity.java`（设置页）。

## 说明

- 本工程不含任何广告 SDK、统计 SDK 或第三方 UI 库。
- 开发参照与免责声明见上文「关于本项目」。

## License

MIT
