<div align="center">

<img src="docs/assets/app-icon.png" width="112" alt="互联服务图标" />

# 互联服务 · Interconnectivity

在平板上收发文件，打开手机桌面和应用。

![版本](https://img.shields.io/badge/版本-1.0.0-3382FF?style=flat-square)
![Android](https://img.shields.io/badge/Android-12%2B-3DDC84?style=flat-square)
![Kotlin](https://img.shields.io/badge/Kotlin-原生界面-7F52FF?style=flat-square)
![许可证](https://img.shields.io/badge/License-GPL--3.0-blue?style=flat-square)

[功能](#功能) · [开始使用](#开始使用) · [构建](#构建) · [常见问题](#常见问题) · [反馈问题](https://github.com/MartianJ666/InterConnectivityByXiaomi/issues)

</div>

---

互联服务是一款面向平板的小米设备互联兼容工具。通过小米互传发送和接收文件，登录小米账号后，可在平板上查看、操控手机，或将支持的手机应用打开为独立悬浮窗。

由 Quastars 独立开发，非小米官方应用。实际可用性取决于手机系统、小米互联组件版本、应用适配情况及网络环境。

## 功能

| 功能 | 使用方式 |
| --- | --- |
| 小米互传 | 从图库或文件 App 选择一项或多项文件，发现设备后发送；进入接收页等待手机发送 |
| 妙享桌面 | 扫码登录小米账号，与手机配对后显示画面，支持点击、滑动、长按和手机导航按键 |
| 跨 App 小窗 | 手机画面可拖动、按比例缩放；控制栏闲置后收起，拖向左右边缘可收为手机图标 |
| 独立应用窗口 | 支持的手机应用可分别打开、同时使用和独立关闭；再次打开会复用已有窗口 |
| 自定义应用 | 输入名称和包名，收到小窗画面后才保存预设；自动读取手机返回的图标，也可自选图片 |
| 设备资料 | 设置互传时显示的设备名称及识别型号 |

界面使用原生 Kotlin、Compose 和 Miuix，包含小米互传、妙享桌面、设置三个页面，并适配平行视界。窗口关闭后不保存上一次的位置和尺寸。

## 开始使用

### 使用条件

- 平板运行 Android 12 / API 31 或以上的 Android 兼容环境，妙享媒体运行库目前仅有 ARM64 接入。
- 手机具备可用的小米互传／小米互联及妙享能力。仅满足 Android 版本要求不代表手机支持这些功能。
- 手机和平板连接同一个 WLAN。访客网络、设备隔离及部分 VPN 配置可能影响发现与连接。

此前主要在华为鸿蒙 4.2 平板的 Android 兼容环境与小米手机之间验证，不代表所有设备均已适配；不适用于不支持 Android APK 的纯鸿蒙 NEXT 环境。

### 传送文件

1. 在手机上开启小米互传，按需要开启 Wi-Fi、蓝牙和位置信息，并允许附近设备权限。
2. 平板进入“小米互传”，选择“发送文件”或“接收文件”。
3. 发送时先选文件，再点选发现的设备；接收时保持等待页面，确认文件邀请即可。

平板收到的文件统一保存在公共 **Download** 目录。

### 连接手机

1. 在“妙享桌面”扫码登录与手机相同的小米账号。
2. 点击“连接手机”，选择发现的手机，并在手机上允许连接。
3. 允许“显示在其他应用上层”，即可跨 App 使用手机小窗。

手机主动断开、息屏或锁屏时，平板会结束相应连接并显示中断状态。更换网络后需要重新发现和连接，当前没有自动重连保证。

### 添加手机应用

点“手机应用”标题右侧的 **＋**，填写应用名称和完整包名，例如 `com.miui.calculator`。连接成功并显示小窗画面后，入口会保存到列表。

包名可以发起启动请求，但能否打开由手机决定。失败时可能是手机未安装、网络问题、应用未适配独立窗口，或同时打开的窗口数量达到上限。获取不到应用图标时，可自行选择图片。

## 构建

### 环境

| 依赖 | 当前配置 |
| --- | --- |
| JDK | 21 |
| Gradle | 9.5.1，使用仓库内 Wrapper |
| Android Gradle Plugin | 9.3.1 |
| Kotlin Compose 插件 | 2.4.20 |
| Android SDK | compileSdk 37 / minSdk 31 / targetSdk 32 |
| Miuix | 0.9.4 |
| applicationId | `com.quastars.xmconnect` |

Android Studio 可直接打开仓库根目录。首次同步需要访问 Google Maven、Maven Central 和 Gradle 分发服务。

```bash
git clone https://github.com/MartianJ666/InterConnectivityByXiaomi.git
cd InterConnectivityByXiaomi
```

通过 Android Studio 配置 SDK，或在本地 `local.properties` 中填写 `sdk.dir`。该文件不提交到 Git。

```powershell
# Windows
.\gradlew.bat :native-ui:assembleDebug
```

```bash
# macOS / Linux
./gradlew :native-ui:assembleDebug
```

调试包输出到 `native-ui/build/outputs/apk/debug/`，使用开发者本机的 Android debug key。

**妙享媒体依赖需要单独准备。** 仓库不包含原厂媒体 `.so`，缺少它们时仍能编译，但无法接收妙享画面。放置位置、兼容副本生成条件见 [本地媒体运行库说明](native-local/README.md)。文件互传不依赖该视频库。

### Release 签名

生产密钥和密码不在仓库中。需要签名时，通过环境变量传入：

| 环境变量 | 内容 |
| --- | --- |
| `XMCONNECT_KEYSTORE` | 密钥库的绝对路径 |
| `XMCONNECT_KEY_ALIAS` | 密钥别名 |
| `XMCONNECT_STORE_PASSWORD` | 密钥库密码 |
| `XMCONNECT_KEY_PASSWORD` | 私钥密码 |

```powershell
.\gradlew.bat :native-ui:assembleRelease
# 或使用检查签名变量的辅助脚本
pwsh -File tools/release.ps1
```

四项变量全部设置后生成签名 release；不提供密钥时，Gradle 可生成 unsigned release。构建输出位于 `native-ui/build/outputs/apk/release/`。

当前保留已经验证的 targetSdk 32，仅排除了 Google Play 上架目标版本检查；此配置面向直接安装 APK，不代表满足 Google Play 上架要求。

### 测试

```powershell
pwsh -File tools/test.ps1
```

该命令使用本机 JDK 运行 JVM 协议和传输测试，覆盖触控报文、应用窗口请求、数据边界、账号握手、文件传输及接收提交失败。部分测试通过本机回环网络验证，不访问小米账号服务，也不需要手机。

这些检查不能代替实机回归。当前实际验证范围见 [验证说明](docs/VERIFICATION.md)。

## 源码结构

```text
native-ui/          Kotlin / Compose / Miuix 界面与悬浮窗
src/local/         文件传输、设备发现、账号配对与妙享协议
src/com/           媒体运行库的 JNI 接口
res/               应用图标、插画、主题及 Android 资源
assets/            平行视界配置
native-local/      本地媒体依赖说明，二进制不随仓库分发
tests/             JVM 协议与传输测试
tools/             Release 构建与测试脚本
docs/              验证记录、第三方说明及 README 资源
```

安装包使用 `com.quastars.xmconnect`；源码命名空间仍保留 `local.tabletshare`，用于兼容现有代码结构，两者不需要相同。

## 常见问题

<details>
<summary>为什么登录后仍无法连接？</summary>

确认登录的是手机上的同一个小米账号，手机已解锁且开启互联功能，两台设备在同一个 WLAN。设备隔离、手机互联服务状态和系统版本都可能影响连接。

</details>

<details>
<summary>为什么知道包名也打不开应用？</summary>

包名只是请求参数。手机还会检查应用是否安装、是否支持独立窗口以及可用的窗口数量。主屏基础会话也可能计入手机允许的屏幕数量。

</details>

<details>
<summary>为什么源码编译成功，却没有手机画面？</summary>

检查本地 ARM64 媒体运行库是否已按说明放置。JNI 接口代码可以独立编译，但视频运行时不能由它代替。

</details>

<details>
<summary>升级需要卸载旧版吗？</summary>

包名与签名相同的版本可以覆盖安装。更换包名会作为另一个应用安装；换签名的 APK 不能直接覆盖原安装。自行构建的 debug 包通常不能覆盖生产签名版本。

</details>

## 隐私与反馈

账号凭据通过 Android Keystore 加密后保存在本机，退出账号会清除本机登录信息。仓库不包含账号凭据、设备证书、生产签名密钥或真实设备日志。

提交 [Issue](https://github.com/MartianJ666/InterConnectivityByXiaomi/issues) 时，请附上平板与手机型号、系统及应用版本、复现步骤和错误提示。不要上传登录二维码、Cookie、Token、证书私钥或包含个人内容的完整日志。

## 致谢与许可

项目使用 [Miuix](https://github.com/compose-miuix-ui/miuix)、AndroidX / Compose 等组件；互传互操作研究参考了 [CatShare](https://github.com/kmod-midori/CatShare)。第三方依赖与资源说明见 [THIRD_PARTY_NOTICES](docs/THIRD_PARTY_NOTICES.md)。

仓库沿用 [GNU GPL v3](LICENSE)。第三方组件、商标、图标和外部媒体运行库的权利归各自所有者；仓库许可证不替代其授权。

<div align="center">
<sub>Powered By</sub><br />
<img src="docs/assets/quastars.png" width="240" alt="Quastars" />
</div>
