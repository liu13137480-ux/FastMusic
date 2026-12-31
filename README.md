# 极速音乐 FastMusic

> 一个面向手机与安卓车机、原生 Java 编写的轻量音乐播放器（v0.0.62 / versionCode 62）  
> 仅用于个人学习、技术研究与合法授权内容的播放管理，按 GPL-3.0 开源。

> [!CAUTION]
> **使用前请完整阅读 [DISCLAIMER.md](DISCLAIMER.md)（免责声明）与 [PRIVACY.md](PRIVACY.md)（隐私说明）。**  
> 本项目与任何第三方音乐平台、唱片公司、版权机构均无关联、合作或背书关系；仓库不包含任何音频、歌词、封面内容，也不内置任何音源、音源脚本、账号或密钥。用户自行添加的音源、登录的账号与导入的内容，其合法性、安全性与使用后果由用户自行承担。  
> 项目优点与不足详见 [项目优缺点说明.md](项目优缺点说明.md)。

## 项目简介

极速音乐（FastMusic）是一款使用原生 Android Java 与系统 `MediaPlayer` 实现的轻量音乐播放器，面向 Android 4.4（API 19）至 Android 14（API 34）设备，针对安卓车机（横屏、小窗/画中画）和手机竖屏都做了布局适配。

- 当前版本：**0.0.62**（versionCode 62）
- 包名：`com.fastmusic.app`
- 最低系统：Android 4.4（API 19）
- 目标系统：Android 14（API 34）
- 开发语言：Java 8（无第三方 UI 框架、无 Gradle，使用自研 PowerShell 构建脚本）
- 开源许可：GNU General Public License v3.0（见 [LICENSE](LICENSE)）

## 功能概览

### 本地播放
- 扫描本机音频文件，按歌曲、专辑、歌手、文件夹等维度浏览；本地文件夹页支持下拉刷新、重命名/删除/复制歌曲等管理操作
- 列表 / 方格格子两种布局，带拼音/首字母快速索引与排序
- 收藏、歌单新建与歌曲管理、播放历史、队列；本地歌单支持排序
- 后台播放、通知栏控制、锁屏媒体控制（MediaSession）、线控与蓝牙按键
- 顺序播放 / 单曲循环 / 随机播放；随机与顺序模式都会自动预匹配下一曲的播放链接、封面和歌词

### 在线歌单、榜单与搜索
- 多平台榜单广场与平台歌单广场，支持下拉刷新、分页、数量按实际显示；每个平台第一格提供「每日推荐」入口
- 歌单/榜单内存 + 磁盘缓存：榜单歌曲、封面、数量与歌单列表跨启动先展示旧数据，再后台刷新
- 支持歌单分享文本/链接导入、在线搜索歌曲与歌单、本地搜索历史
- 搜索结果支持分页、平台圆钮与歌单覆盖层收起

### 双音源协议（用户自备合法音源）
- **不内置任何音源**；用户在设置中手动添加并启用合法音源后才参与匹配
- 同时兼容两种协议，首次启动让用户选择默认协议，设置中可切换且不删除已导入音源：
  - **LX 音源**：兼容 LX Music JS 音源脚本与 URL 模板
  - **MusicFree 音源**：兼容 MusicFree 插件 `.js`、订阅 `.json`、txt 地址列表，弹窗支持输入框、本地文件与手机扫码添加
- 多平台账号扫码登录（QQ 音乐、网易云、酷狗、酷我、咪咕等，具体可用性随平台风控变化）
- 候选匹配 + 多音源并发解析，按「匹配度最高 → 耗时最短」选优；支持手动锁定音源、换源、匹配失败不自动连跳、暂停/播放自动重试
- 匹配算法 V2（v0.0.62 起）：版本标签感知（Live/伴奏/DJ/Remix 等）+ 歌名 LCS 相似度 + 歌手/专辑/时长多因子打分 + 同平台加权；内置 `MATCH_V2` 开关可回退旧算法

### 播放、缓存与下载
- 支持高品质音频选择、Exo/系统播放器兼容、音频焦点与输出兼容处理
- 音频流代理缓存（默认上限 5GB，可调 1GB~100GB），边听边缓存
- 封面内存/磁盘二级缓存、歌词缓存、匹配结果缓存、直链缓存
- 下载功能仅针对用户手动添加的合法音源与有权下载的内容，默认保存到 `Download/极速音乐`

### 歌词与视觉
- 本地歌词匹配 + 在线歌词搜索（QQ/网易云/LRCLIB 等），支持歌词缓存、长按删除已下载字幕
- 逐行/卡拉 OK 渲染，歌词颜色、字号、行数（1~20 行）、行高（1~20dp）可调，超出屏幕自动压缩
- 透明、磨砂、液态玻璃三种玻璃效果（0~100%）、浅色/深色主题、自定义主题色、流光背景
- 播放页适配手机竖屏与车机横屏/自由小窗；车机小窗按真实窗口高度与底部 inset 计算布局，避免按钮下方留白

### 本地加密音频解密（可选模块）
- 支持对用户本地已下载的部分加密音频文件做格式转换/解密，并补全内嵌封面与歌词
- 仅处理设备本地文件，不提供在线下载或绕过付费/DRM 的能力；相关法律与平台条款风险请自行评估

### 其他
- 首次启动展示用户协议与免责声明，需确认后方可使用
- 应用内不接入统计、广告、账号或推送 SDK；设置中可做权限检测、启动默认页、方控模式、开机自启等
- 局域网扫码填写链接（同一 Wi-Fi 下手机扫码打开页面，提交后回填到车机）

## 重要声明（摘要）

完整条款以 [DISCLAIMER.md](DISCLAIMER.md) 为准，以下仅为便于理解的摘要：

1. **非官方项目**：与任何音乐平台、唱片公司、版权集体管理组织或其他第三方均无关联，未获其授权、赞助或背书。
2. **不提供内容**：仓库及安装包不包含任何音乐文件、歌词数据库、封面素材、音源脚本、账号或密钥；不提供内容下载、分发或破解服务。
3. **用户责任**：用户应仅播放自己拥有合法权利或已获授权的内容，并自行确保所添加音源、导入链接、账号登录与下载行为符合所在地法律法规、平台规则与版权要求。
4. **无担保与责任限制**：本项目按“现状（AS IS）”提供，不附带任何明示或默示担保；因使用或无法使用本项目造成的任何直接或间接损失，作者与贡献者不承担责任。
5. **学习研究用途**：建议仅用于个人学习、技术研究和合法授权内容的测试。
6. **侵权处理**：如权利人认为仓库内容侵犯其合法权益，请通过仓库 Issues 提交具体说明，维护者将在核实后及时处理。

## 仓库不包含的内容

- 任何音频文件（MP3 / FLAC / M4A 等）与音乐下载地址
- 任何歌词文件、歌词数据库、专辑封面或艺人图片
- 任何内置音源、音源脚本、解析接口密钥或第三方平台账号 Cookie
- 任何官方平台 SDK、Logo、商标素材或官方文档
- 用于签名的私钥文件（`syskey/`、`*.pk8`、`*.pem`、`*.jks`、`*.keystore` 均已排除）
- 历史构建产物、测试截图、开发记录与构建日志（`out/`、`backup/`、`*.log`、`开发记录-*.md` 已排除）

> 说明：`assets/mf/` 下为运行 MusicFree 插件所需的通用 JS 运行库（axios、crypto-js、he、dayjs、qs、big-integer），`assets/kugou_key.lzma` 为本地加密音频格式兼容用的密钥表，均不是内置音源或内容。

## 构建

本项目不使用 Gradle，使用仓库内的 `build.ps1`（PowerShell 7）完成 `aapt2 → javac → R8 → 打包 → zipalign → apksigner` 全流程。

### 环境要求

| 工具 | 版本 / 说明 |
|---|---|
| 操作系统 | Windows 10 / 11（PowerShell 7） |
| JDK | JDK 8 或以上（`javac`、`jar`、`java` 在 PATH 中） |
| Android SDK | Platform `android-34`、Build-Tools（脚本自动选择已安装的最新版）、cmdline-tools 中的 `r8.jar` |
| Python | Python 3（用于合并 APK 中的 dex） |
| 第三方库 | `libs/core-3.5.3.jar`（ZXing Core 3.5.3，Apache-2.0） |

### 构建步骤

1. 安装 Android SDK，并设置环境变量 `ANDROID_HOME`（或 `ANDROID_SDK_ROOT`），也可以运行时传 `-SdkRoot`。
2. 准备**你自己的**签名文件，仓库不提供任何签名私钥。可通过环境变量传入：

   ```powershell
   $env:FASTMUSIC_KEYSTORE  = 'D:\keys\your-release.jks'
   $env:FASTMUSIC_KEY_ALIAS = 'youralias'
   $env:FASTMUSIC_STORE_PASS = 'your-store-password'
   $env:FASTMUSIC_KEY_PASS   = 'your-key-password'
   pwsh -NoProfile -File .\build.ps1
   ```

   或直接传参：

   ```powershell
   pwsh -NoProfile -File .\build.ps1 `
     -SdkRoot 'C:\Android\Sdk' `
     -Keystore 'D:\keys\your-release.jks' -KeyAlias 'youralias' `
     -StorePass 'your-store-password' -KeyPass 'your-key-password'
   ```

3. 构建输出位于 `out/FastMusic-0.0.62.apk`（产物目录已排除，不进入 Git）。
4. 可选参数：`-BuildToolsVersion 34.0.0`、`-Platform android-34`、`-BuildDir <临时构建目录>`。

> 如果使用 Android Studio，也可以自行创建 Gradle 工程并迁移 `src/`、`res/`、`assets/`、`AndroidManifest.xml`；请保持包名与 `AndroidManifest.xml` 中的权限声明一致，并遵守 GPL-3.0。

## 使用与配置

1. **首次启动**：阅读并同意用户协议与免责声明后方可进入应用。
2. **本地音乐**：授予音频读取权限，应用会扫描本机音频文件；所有本地数据仅保存在设备内。
3. **导入歌单**：仅导入你本人创建或已获授权使用的歌单文本/链接；导入过程中请遵守对应平台的服务条款。
4. **添加音源**：设置页不预置任何音源。你需要自行准备合法的音源脚本/插件或 URL 模板，并确保其来源合法、不含侵权内容、不绕过任何付费或 DRM 保护。
5. **下载/缓存**：仅在拥有合法下载权限且音源允许的前提下使用；缓存与下载文件可在设置中调整目录与上限。
6. **学习测试后清理**：如仅用于技术研究，建议在测试完成后删除测试音频、缓存与导入数据。

## 权限说明

| 权限 | 用途 |
|---|---|
| `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE` | 访问用户自行配置的音源/歌词接口、平台公开元数据，以及应用内局域网扫码连接 |
| `READ_MEDIA_AUDIO`、`READ_EXTERNAL_STORAGE`、`WRITE_EXTERNAL_STORAGE` | 扫描与读取本地音频，保存用户下载的合法文件 |
| `MANAGE_EXTERNAL_STORAGE` | 在 Android 11+ 上读取全部本地音频与保存下载文件（仅本地处理） |
| `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`WAKE_LOCK` | 后台播放与保持播放状态 |
| `POST_NOTIFICATIONS` | 显示播放控制通知 |
| `SYSTEM_ALERT_WINDOW` | 应用内悬浮播放条/歌词悬浮显示（如启用） |
| `RECEIVE_BOOT_COMPLETED` | 可选的开机自启动恢复播放 |
| `MODIFY_AUDIO_SETTINGS` | 音频输出与音量相关设置 |

应用不收集、不上传设备通讯录、位置、照片、IMEI 等个人信息，也不集成第三方统计或广告 SDK。详见 [PRIVACY.md](PRIVACY.md)。

## 项目结构

```text
FastMusic/
├── AndroidManifest.xml          # 应用清单与权限声明
├── build.ps1                    # 免 Gradle 的 Windows 构建脚本（开源便携版，无硬编码密钥）
├── r8-rules.txt                 # R8 混淆/保留规则
├── libs/
│   └── core-3.5.3.jar           # ZXing Core 3.5.3（Apache-2.0）
├── assets/
│   ├── mf/                      # MusicFree 插件运行时 JS 库（axios/crypto-js/he/dayjs/qs/big-integer）
│   └── kugou_key.lzma           # 本地加密音频兼容密钥表
├── res/                         # 图标、布局样式、主题与动画资源
├── src/com/fastmusic/app/
│   ├── MainActivity.java        # 主界面、设置、歌单、榜单、收藏、弹窗与导入
│   ├── PlayerActivity.java      # 播放页（封面、歌词、队列、模式切换）
│   ├── PlaybackService.java     # 播放服务、MediaSession、队列、预取与歌词加载
│   ├── SourceApi.java           # 用户音源管理、候选匹配、匹配打分与多源并发解析
│   ├── MatchScheduler.java      # 列表匹配调度、取消令牌、手动匹配
│   ├── MusicFreeEngine.java / MusicFreeManager.java   # MusicFree 插件 WebView 运行时与管理
│   ├── LxJsEngine.java / LxApi.java / LxSourceStore.java  # LX 音源脚本执行、公开元数据与存储
│   ├── OnlineApi.java / OnlineCache.java / CacheProxy.java # 在线检索、缓存与本地音频代理
│   ├── Library.java / PlaylistStore.java / FavStore.java / Prefs.java # 本地曲库、歌单、收藏与设置
│   ├── LyricsView.java / LyricFx.java / KaraokeTextView.java / LyricFetch.java # 歌词渲染与获取
│   ├── MusicDecrypt.java / DecryptPanel.java / KugouKeys.java # 本地加密音频兼容模块
│   ├── FlowBgView.java / FlowDrawable.java / Theme.java # 流光背景与主题
│   ├── QrCode.java / QrcCipher.java / LanLinkServer.java # 扫码与局域网填写链接
│   └── ...                      # 其余 UI 工具、标签解析与兼容类
├── tools/gen_legacy_icons.py    # 生成低版本 Android PNG 图标
├── LICENSE                      # GPL-3.0
├── DISCLAIMER.md                # 免责声明（中文 + English）
├── PRIVACY.md                   # 隐私说明
├── SECURITY.md                  # 安全策略
├── CONTRIBUTING.md              # 贡献指南
├── THIRD_PARTY_NOTICES.md       # 第三方组件与许可
├── 项目优缺点说明.md             # 项目优点、缺点与适用场景说明
└── CHANGELOG.md                 # 版本变更摘要
```

## 贡献

欢迎提交 Issue 与 Pull Request，但请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。**禁止**提交任何音频内容、歌词数据库、音源脚本、密钥、Cookie、受版权保护的素材或用于绕过付费/DRM/访问控制的内容。

## 安全

- 仓库不保存任何签名私钥、账号令牌或生产环境凭据。
- 如发现安全漏洞，请按 [SECURITY.md](SECURITY.md) 私下报告，不要直接公开利用细节。
- 请只从本仓库的正式地址下载源码与发行物；第三方修改版与本项目无关。

## 版权与许可

- 项目源码依据 **GNU General Public License v3.0** 发布，详见 [LICENSE](LICENSE)。
- 第三方组件与许可详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 本文档及项目说明中提及的任何第三方名称、商标或服务标识仅用于技术说明或兼容性描述，其权利归各自权利人所有，不表示任何关联、赞助或背书。
- 版权所有 © 2026 FastMusic 贡献者。

## 联系方式

本项目仅通过 GitHub 仓库 Issues 交流问题、提交侵权通知或安全报告（安全漏洞请优先使用 GitHub Security Advisory 私密渠道）。

---

## English Summary

**FastMusic** is an open-source, lightweight Android music player written in native Java (v0.0.62), designed for phones and Android head units. It is provided **for personal learning and lawful use only**. This project is **not affiliated with, endorsed by, or sponsored by any music platform, record label, or copyright owner**. The repository contains **no audio files, lyrics, cover art, built-in audio sources, API keys, or credentials**. Users are solely responsible for ensuring that any sources they add, links they import, accounts they log in, and content they play or download comply with applicable laws and third-party terms. The software is provided **"AS IS", without warranty of any kind**. See [DISCLAIMER.md](DISCLAIMER.md) and [项目优缺点说明.md](项目优缺点说明.md).
