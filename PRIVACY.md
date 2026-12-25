# 隐私说明 / Privacy Policy

**最后更新：2026-12-25**

本隐私说明说明「极速音乐 FastMusic」（以下简称“本应用”）如何处理信息。使用本应用即表示你已阅读并同意本说明及 [DISCLAIMER.md](DISCLAIMER.md)。

## 一、概述

1. 本应用是一款本地优先的 Android 音乐播放器，**不设由项目作者运营的服务器**，不要求注册账号，不接入广告、统计埋点、崩溃上报或推送 SDK。
2. 项目作者不会收集、存储、上传、出售或向第三方共享你的个人信息、播放记录、设备标识、位置信息或通讯录。
3. 应用内产生的设置、歌单、收藏、播放历史、歌词缓存与下载文件默认仅保存在你的设备本地。

## 二、应用会在本地处理的信息

| 信息类型 | 用途 | 保存位置 |
|---|---|---|
| 本地音频文件与媒体元数据（标题、歌手、专辑、时长、封面等） | 扫描、展示与播放本地音乐 | 仅设备本地 |
| 歌单、收藏、播放历史、当前队列 | 提供歌单管理与播放恢复 | 仅应用私有目录 |
| 应用设置（主题、歌词字号/行数/行高、音源配置、启动选项等） | 保存用户偏好 | 仅应用私有目录（SharedPreferences） |
| 用户手动添加的音源脚本或 URL 模板 | 在用户主动触发匹配时执行/访问 | 仅应用私有目录 |
| 歌词与封面缓存 | 减少重复网络请求、离线展示 | 仅应用私有目录/缓存目录 |
| 用户主动下载的合法音频文件 | 保存到设备指定下载目录 | 设备 `Download/极速音乐`（或用户选择的位置） |
| 剪贴板中的歌单文本/链接（仅在你主动粘贴或触发识别时） | 解析并导入用户提供的歌单 | 仅应用内处理，不上传至作者服务器 |

应用不会读取与功能无关的通讯录、短信、通话记录、照片、精确位置或传感器数据。

## 三、网络请求

1. 本应用自身不向项目作者控制的服务器发送任何数据。
2. 在以下情形，应用会直接从你的设备访问**你配置或提供的第三方地址**：
   - 你在设置中手动添加并启用音源脚本或 URL 模板后，触发歌曲匹配；
   - 你主动导入歌单链接、搜索公开元数据、获取歌词或封面；
   - 你使用下载功能访问你有权下载的内容；
   - 你主动使用局域网扫码/链接导入功能时，设备会在局域网内启动临时本地服务。
3. 上述请求会直接发送至相应第三方地址，第三方可能按其自身隐私政策收集请求信息（如 IP 地址、设备/客户端信息、请求内容等）。项目作者无法控制第三方的数据处理行为，也不对其隐私实践承担责任。
4. 应用不内置换卡、账号 Cookie 或凭据；应用不会自动上传通讯录、短信、设备标识或本地音乐列表。

## 四、权限说明

| 权限 | 用途 |
|---|---|
| `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE` | 访问用户自行配置的音源/歌词地址；局域网扫码导入 |
| `READ_MEDIA_AUDIO`、`READ_EXTERNAL_STORAGE`、`WRITE_EXTERNAL_STORAGE` | 扫描和读取本地音频；保存用户主动下载的合法文件 |
| `MANAGE_EXTERNAL_STORAGE` | Android 11+ 上读取本地音频与保存下载文件（不用于上传或分享） |
| `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`WAKE_LOCK` | 后台播放与保持播放状态 |
| `POST_NOTIFICATIONS` | 显示播放控制通知 |
| `SYSTEM_ALERT_WINDOW` | 可选的悬浮播放条/悬浮歌词显示 |
| `RECEIVE_BOOT_COMPLETED` | 可选的开机自启动恢复播放 |
| `MODIFY_AUDIO_SETTINGS` | 音频输出与音量相关设置 |

你可以在系统设置中随时撤销上述权限；撤销后部分功能可能无法使用。

## 五、数据保存、删除与安全

1. 应用不会将你的个人数据上传给项目作者；数据保存在你的设备上，其安全取决于你的设备与系统环境。
2. 你可以通过系统“清除数据”或卸载应用来删除应用私有数据、设置与缓存。
3. 主动下载的文件保存在设备下载目录，需要你自行在文件管理器中删除。
4. `AndroidManifest.xml` 中已设置 `android:allowBackup="false"`，应用数据不会自动备份到云端。
5. 请勿在音源脚本、URL 模板或反馈中写入他人的账号、密码、Cookie 或隐私信息；如你自行保存此类信息，风险由你自行承担。

## 六、未成年人

未成年人应在监护人同意与指导下使用本应用。若监护人发现未成年人未经同意使用，请通过清除应用数据或卸载应用进行处理。

## 七、第三方服务与外部链接

本应用可能访问由第三方控制的网络地址。第三方的隐私政策与数据处理行为独立于本应用。你应自行审阅并遵守相关第三方的条款与隐私政策。

## 八、隐私说明的更新

项目维护者可能根据功能变化或法律要求更新本隐私说明，更新后的版本发布于本仓库并自发布之日起生效。如本说明发生重大变化，会在显著位置提示。继续使用即视为接受更新后的说明。

## 九、联系我们

如对本隐私说明有疑问，请通过本仓库的 GitHub Issues 联系维护者。涉及安全漏洞的，请按 [SECURITY.md](SECURITY.md) 私密报告。

---

## English Summary

FastMusic is a local-first Android music player. The project authors do **not** operate any server, do **not** collect, upload, sell, or share personal data, and do **not** include analytics, ads, crash-reporting, or push SDKs. Local settings, playlists, favorites, caches, and downloads stay on the user's device. Network requests are sent directly from the user's device to third-party endpoints that the user configures or requests; those third parties' privacy practices are outside the maintainers' control. Permissions are used only for the stated app functions. Users can delete app data via Android settings or uninstall the app, and delete downloaded files from their device storage. Minors should use the app with parental consent and guidance. Questions may be raised via GitHub Issues.