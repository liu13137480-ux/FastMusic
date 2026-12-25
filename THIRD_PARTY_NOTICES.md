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

## 5. GNU General Public License v3.0

- **适用对象**：本项目自身源代码与文档（除非另有说明）
- **文件**：`LICENSE`
- **全文**：https://www.gnu.org/licenses/gpl-3.0.txt

## 说明

1. 本仓库不包含任何音乐平台官方 SDK、官方 Logo、官方文档或受版权保护的音频/歌词/封面素材。
2. 项目中使用的第三方名称、域名或接口地址仅用于技术兼容与元数据说明，不表示任何关联、赞助或背书。
3. 若你发现本仓库中包含不当使用的第三方内容，请通过 GitHub Issues 联系维护者，我们将及时核实处理。
4. 本列表可能随项目更新而变化；新增第三方组件时应同步更新本文件。