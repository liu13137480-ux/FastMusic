# 第三方组件与许可 / Third-Party Notices

本项目包含或使用以下第三方组件。各组件的版权与许可归其各自权利人所有；本项目仅按原许可条款使用。

## 1. ZXing Core 3.5.3

- **组件**：ZXing ("Zebra Crossing") Core
- **文件**：`libs/core-3.5.3.jar`
- **用途**：二维码生成与解析（应用内扫码/局域网导入）
- **Maven 坐标**：`com.google.zxing:core:3.5.3`
- **许可证**：Apache License 2.0
- **项目主页**：https://github.com/zxing/zxing
- **版权**：Copyright © ZXing Authors

Apache License 2.0 全文：https://www.apache.org/licenses/LICENSE-2.0

根据 Apache License 2.0：

- 本项目的分发物中保留 ZXing 的版权声明与许可声明；
- 若对 ZXing 进行了修改，应在相关文件中注明修改；
- 不得使用 ZXing 的商标推广本项目；
- 本免责声明不改变 ZXing 的许可条款。

## 2. Android SDK / Android 平台

- **组件**：Android SDK Build-Tools、Android Platform、R8
- **用途**：仅作为构建工具与编译依赖，不随本仓库分发
- **版权**：Copyright © The Android Open Source Project
- **许可证**：Apache License 2.0 / Android SDK 许可协议
- **说明**：用户需自行从官方渠道安装 Android SDK，并遵守 Android SDK 条款。

## 3. JDK / OpenJDK

- **组件**：JDK（`javac`、`jar`、`java`）
- **用途**：仅作为构建工具，不随本仓库分发
- **说明**：请使用你所在环境合法获取的 JDK，并遵守其许可（如 GPL-2.0 with Classpath Exception / 商业许可）。

## 4. Python

- **组件**：Python 3
- **用途**：仅用于 `build.ps1` 中合并 APK 内 dex 的打包脚本，不随本仓库分发
- **许可**：PSF License

## 5. MusicFree 运行时 JS 库（`assets/mf/`）

以下文件用于在 WebView 中运行用户自行导入的 MusicFree 插件，均按各自原许可使用：

| 文件 | 组件 | 许可证 | 版权/项目 |
|---|---|---|---|
| `axios.min.js` | axios | MIT | Copyright © Axios Contributors，https://github.com/axios/axios |
| `big-integer.min.js` | big-integer | MIT | Copyright © Peter Olson，https://github.com/peterolson/BigInteger.js |
| `crypto-js.min.js` | crypto-js | MIT | Copyright © Evan Vosberg，https://github.com/brix/crypto-js |
| `dayjs.min.js` | Day.js | MIT | Copyright © iamkun，https://github.com/iamkun/dayjs |
| `he.min.js` | he | MIT | Copyright © Mathias Bynens，https://github.com/mathiasbynens/he |
| `qs.min.js` | qs | BSD-3-Clause | Copyright © Nathan LaFreniere / ljharb，https://github.com/ljharb/qs |

以上许可证全文可通过各项目仓库或许可文件获取；本列表不改变各组件原有许可条款。

## 6. 本地加密音频兼容密钥表（`assets/kugou_key.lzma`）

- **文件**：`assets/kugou_key.lzma`
- **用途**：仅用于对用户设备本地已下载的酷狗 KGM/VPR 等加密格式音频做本地格式兼容解密，运行时解压到内存（约 70MB），不联网上传，不提供内容下载或绕过付费/DRM 的服务。
- **说明**：该数据用于文件格式互操作研究；如相关权利人认为不适合随开源仓库分发，可通过仓库 Issues 联系维护者移除或替换为不包含该数据的构建选项。使用者应自行评估所在地法律与平台条款风险。

## 7. GNU General Public License v3.0

- **适用对象**：本项目自身源代码与文档（除非另有说明）
- **文件**：`LICENSE`
- **全文**：https://www.gnu.org/licenses/gpl-3.0.txt

## 说明

1. 本仓库不包含任何音乐平台官方 SDK、官方 Logo、官方文档或受版权保护的音频/歌词/封面素材。
2. 项目中使用的第三方名称、域名或接口地址仅用于技术兼容与元数据说明，不表示任何关联、赞助或背书。
3. 若你发现本仓库中包含不当使用的第三方内容，请通过 GitHub Issues 联系维护者，我们将及时核实处理。
4. 本列表可能随项目更新而变化；新增第三方组件时应同步更新本文件。