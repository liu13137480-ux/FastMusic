# 极速音乐 FastMusic

> 一个本地优先的 Android 音乐播放器开源项目（v0.0.13 / versionCode 13）  
> 仅用于个人学习、技术研究与合法授权内容的播放管理。

> [!CAUTION]
> **使用前请完整阅读 [DISCLAIMER.md](DISCLAIMER.md)（免责声明）与 [PRIVACY.md](PRIVACY.md)（隐私说明）。**  
> 本项目与任何第三方音乐平台、唱片公司、版权机构均无关联、合作或背书关系；仓库不包含任何音频、歌词、封面内容，也不包含内置音源、音源脚本、账号或密钥。用户自行添加的音源与导入的内容，其合法性、安全性与使用后果由用户自行承担。

## 项目简介

极速音乐（FastMusic）是一款使用原生 Android Java 与系统 `MediaPlayer` 实现的本地音乐播放器，面向 Android 4.4（API 19）至 Android 14（API 34）设备。项目采用轻量自绘 UI 与自研构建脚本，适合作为 Android 音频应用、MediaSession、播放队列、歌词渲染与本地媒体管理的学习参考。

- 当前版本：**0.0.13**
- 包名：`com.fastmusic.app`
- 最低系统：Android 4.4（API 19）
- 目标系统：Android 14（API 34）
- 开发语言：Java 8（无第三方 UI 框架）
- 开源许可：GNU General Public License v3.0（见 [LICENSE](LICENSE)）

## 功能概览

### 本地播放
- 扫描本机音频文件，按歌曲、专辑、歌手、文件夹等维度浏览
- 支持列表 / 方格格子两种歌曲列表布局，带拼音/首字母快速索引
- 支持收藏、歌单新建与歌曲管理、播放历史与队列
- 后台播放、通知栏控制、锁屏媒体控制（MediaSession）、线控与蓝牙按键
- 支持列表循环、单曲循环、随机播放三种播放模式

### 歌词
- 支持本地歌词匹配、用户自备在线歌词接口与逐字/逐行高亮
- 歌词字号、歌词行数（1~20 行）、歌词行高（1~20dp）可调
- 行数/行高超出屏幕时自动压缩行高与字号，防止越界
- 纯音乐提示、双语歌词与卡拉 OK 渲染等展示效果

### 界面与主题
- 横屏 / 竖屏自适应布局
- 透明、磨砂、液态玻璃三种玻璃效果，各带 0~100% 滑条
- 流光动效背景、深色/浅色主题、自定义主题色
- 播放条、侧栏与菜单半透明风格；竖屏抽屉宽度自适应
- 方格列表显示格式角标、匹配状态与收藏心形

### 内容导入与播放匹配（用户自备来源）
- 支持从剪贴板/文本导入歌单链接或分享文本（需用户自行确保有权导入与使用）
- **不内置任何音源**；需用户在设置中手动添加并启用合法的音源脚本 / URL 模板后，才参与匹配
- 匹配按单首串行执行，失败不自动连跳；已匹配结果缓存复用
- 播放页、列表与方格统一展示匹配状态（匹配中 / 成功 / 失败）
- 下载功能仅针对用户手动添加的合法音源与有权下载的内容

### 其他
- 首次启动展示用户协议与免责声明，需确认后方可使用
- 关于页面展示完整免责声明与版本信息
- 应用内不接入统计、广告、账号或推送 SDK

## 重要声明（摘要）

完整条款以 [DISCLAIMER.md](DISCLAIMER.md) 为准，以下仅为便于理解的摘要：

1. **非官方项目**：本项目为独立开源技术项目，与任何音乐平台、唱片公司、版权集体管理组织或其他第三方均无关联，未获其授权、赞助或背书。
2. **不提供内容**：仓库及安装包不包含任何音乐文件、歌词数据库、封面素材、音源脚本、账号或密钥；不提供内容下载、分发或破解服务。
3. **用户责任**：用户应仅播放自己拥有合法权利或已获授权的内容，并自行确保所添加音源、导入链接与下载行为符合所在地法律法规、平台规则与版权要求。
4. **无担保与责任限制**：本项目按“现状（AS IS）”提供，不附带任何明示或默示担保；因使用或无法使用本项目造成的任何直接或间接损失，作者与贡献者不承担责任。
5. **学习研究用途**：建议仅用于个人学习、技术研究和合法授权内容的测试；如用于学习测试，请在测试结束后 24 小时内删除相关临时内容。
6. **侵权处理**：如权利人认为仓库内容侵犯其合法权益，请通过仓库 Issues 提交具体说明，维护者将在核实后及时处理。

## 仓库不包含的内容

为避免误解，本仓库**明确不包含**：

- 任何音频文件（MP3 / FLAC / M4A 等）与音乐下载地址
- 任何歌词文件、歌词数据库、专辑封面或艺人图片
- 任何内置音源、音源脚本、解析接口密钥或第三方平台账号 Cookie
- 任何官方平台 SDK、Logo、商标素材或官方文档
- 用于签名的私钥文件（`syskey/`、`*.pk8`、`*.pem`、`*.jks`、`*.keystore` 均已排除）
- 历史构建产物、测试截图、网络抓包、历史开发记录（`out/` 已排除）

## 构建

本项目不使用 Gradle，使用仓库内的 `build.ps1`（PowerShell 7）完成 `aapt2 → javac → R8 → 打包 → zipalign → apksigner` 全流程。

### 环境要求

| 工具 | 版本 / 说明 |
|---|---|
| 操作系统 | Windows 10 / 11（PowerShell 7） |
| JDK | JDK 8 或以上（`javac`、`jar`、`java` 在 PATH 中） |
| Android SDK | Build-Tools `36.1.0`、Platform `android-34` |
| Android R8 | Android SDK cmdline-tools 中的 `r8.jar` |
| Python | Python 3（用于合并 APK 中的 dex） |
| 第三方库 | `libs/core-3.5.3.jar`（ZXing Core 3.5.3，Apache-2.0） |

### 构建步骤

1. 安装 Android SDK，并确保存在：
   - `build-tools/36.1.0`
   - `platforms/android-34/android.jar`
   - `cmdline-tools/latest/lib/r8.jar`
2. 打开 `build.ps1`，将 `$SDK` 改为你的 Android SDK 路径；如构建工具版本不同，同步修改 `$BT` 与 `$ANDROID_JAR`。
3. 准备**你自己的**签名文件。仓库不提供任何签名私钥。`build.ps1` 默认读取 `syskey/platform.pk8` 与 `syskey/platform.x509.pem`（已在 `.gitignore` 中排除）。你可以用 `keytool` / `openssl` 生成并转换自己的签名文件，或修改脚本末尾的 `apksigner` 命令改用 `.jks` / `.keystore`。
4. 运行构建：

   ```powershell
   pwsh -NoProfile -File .\build.ps1
   ```

5. 构建输出位于 `out/FastMusic-0.0.13.apk`（产物目录同样已排除，不进入 Git）。

> 提示：如果你使用 Android Studio，也可以自行创建 Gradle 工程并迁移 `src/`、`res/`、`AndroidManifest.xml`；请保持包名与 `AndroidManifest.xml` 中的权限声明一致，并遵守 GPL-3.0。

## 使用与配置

1. **首次启动**：阅读并同意用户协议与免责声明后方可进入应用。
2. **本地音乐**：授予音频读取权限，应用会扫描本机音频文件；所有本地数据仅保存在设备内。
3. **导入歌单**：仅导入你本人创建或已获授权使用的歌单文本/链接；导入过程中请遵守对应平台的服务条款。
4. **添加音源**：设置页不预置任何音源。你需要自行准备合法的音源脚本或 URL 模板，并确保其来源合法、不含侵权内容、不绕过任何付费或 DRM 保护。
5. **下载**：仅在拥有合法下载权限且音源允许的前提下使用；下载文件默认保存到系统 `Download/极速音乐` 目录。
6. **学习测试后清理**：如仅用于技术研究，建议在测试完成后 24 小时内删除测试音频、缓存与导入数据。

## 权限说明

| 权限 | 用途 |
|---|---|
| `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE` | 访问用户自行配置的音源/歌词接口，以及应用内局域网扫码连接 |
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
├── build.ps1                    # 免 Gradle 的 Windows 构建脚本
├── r8-rules.txt                 # R8 混淆/保留规则
├── libs/
│   └── core-3.5.3.jar           # ZXing Core 3.5.3（Apache-2.0）
├── res/
│   ├── drawable*/               # 图标与矢量资源
│   ├── values*/                 # 主题、样式与字符串
│   └── anim/                    # 页面过渡动画
├── src/com/fastmusic/app/
│   ├── MainActivity.java        # 主界面、设置、歌单、收藏、导入等
│   ├── PlayerActivity.java      # 播放页（封面、歌词、队列、模式切换）
│   ├── PlaybackService.java     # 播放服务、MediaSession、队列与歌词加载
│   ├── SourceApi.java           # 用户手动音源管理、候选匹配与健康统计
│   ├── LxApi.java               # 歌单/榜单元数据导入辅助
│   ├── LxJsEngine.java          # 用户音源脚本（JS）执行桥接
│   ├── OnlineApi.java           # 网络请求与公开元数据检索
│   ├── LyricsView.java          # 歌词渲染（行数/行高/自动压缩）
│   ├── LyricFx.java / KaraokeTextView.java
│   ├── FlowBgView.java / FlowDrawable.java
│   ├── Downloader.java          # 合法内容下载
│   ├── CacheProxy.java          # 本地音频代理缓存
│   ├── Prefs.java / Theme.java  # 本地设置与主题
│   └── ...                      # 其余 UI、存储与工具类
├── tools/gen_legacy_icons.py    # 生成低版本 Android PNG 图标
├── LICENSE                      # GPL-3.0
├── DISCLAIMER.md                # 免责声明（中文 + English）
├── PRIVACY.md                   # 隐私说明
├── SECURITY.md                  # 安全策略
├── CONTRIBUTING.md              # 贡献指南
├── THIRD_PARTY_NOTICES.md       # 第三方组件与许可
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

**FastMusic** is an open-source, local-first Android music player written in Java. It is provided **for personal learning and lawful use only**. This project is **not affiliated with, endorsed by, or sponsored by any music platform, record label, or copyright owner**. The repository contains **no audio files, lyrics, cover art, built-in audio sources, API keys, or credentials**. Users are solely responsible for ensuring that any sources they add, links they import, and content they play or download comply with applicable laws and third-party terms. The software is provided **"AS IS", without warranty of any kind**, and the authors shall not be liable for any damages arising from its use. See [DISCLAIMER.md](DISCLAIMER.md) for the full disclaimer (Chinese version prevails where permitted by law).