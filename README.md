# 扫码助手（GameQr）

[![minSdk](https://img.shields.io/badge/minSdk-24-blue.svg)](https://developer.android.com/studio)
[![targetSdk](https://img.shields.io/badge/targetSdk-35-blue.svg)](https://developer.android.com/studio)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.2.20-7F52FF.svg)](https://kotlinlang.org/)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)

`com.lihua.gameqr` — 微信扫码登录辅助工具的独立 Android 工程（原生 View + Kotlin）。
通过内置 WebView 加载微信官方扫码授权页，捕获 OAuth 回调后将授权结果投递给目标游戏的 `WXEntryActivity`。

## 功能

- **游戏目录**：内置 274 条游戏列表（`assets/games.json`），每次启动自动从服务器拉取最新列表并缓存；点击「更新列表」手动刷新并给出结果提示
- **检索与分页**：按游戏名搜索（兼容包名匹配），每页 20 条，底部显示页码与翻页按钮
- **扫码登录**：WebView 加载 `open.weixin.qq.com/connect/app/qrconnect`，注入 JS 监听二维码变更，拦截 `wx*oauth?code` 回调，生成 `SendAuth.Resp` 兼容的 Bundle（含 `_mmessage_checksum`）并显式启动 `<bundleid>.wxapi.WXEntryActivity`
- **倒计时刷新**：二维码加载成功后启动 300 秒倒计时，归零自动刷新；支持手动「刷新二维码」
- **启动风险提示**：每次启动弹出风险确认，未勾选不能继续，拒绝直接退出
- **界面**：暖纸色编辑索引风格（朱红刊头、等宽序号、分页页码），竖屏锁定

## 环境要求

| 项 | 版本 |
|---|---|
| JDK | 17（`JAVA_HOME` 指向 JDK 17） |
| Android SDK | Platform 35、Build-Tools 35.0.0 |
| Gradle | 8.13（Wrapper 已附带） |
| Android Gradle Plugin | 8.13.2 |
| Kotlin | 2.2.20 |

`local.properties` 为本地配置（`sdk.dir=...`），不纳入版本控制；首次用命令行构建前请按本机 SDK 路径创建该文件（Android Studio 打开工程会自动生成），或设置环境变量 `ANDROID_HOME`。

## 构建与测试

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home   # macOS 示例
./gradlew testDebugUnitTest assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 验证

- JVM 单元测试：`./gradlew testDebugUnitTest`（`QrCodeLogicTest`，覆盖二维码 URL、checksum、授权载荷字段、回调解析、注入脚本契约、状态机/倒计时/刷新、列表解析与内置数据完整性）

## 目录结构

```
.
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── assets/games.json            # 内置全量游戏列表快照
│       │   ├── java/com/lihua/gameqr/
│       │   │   ├── MainActivity.kt          # 主界面：列表/搜索/分页/更新
│       │   │   ├── QrCodeActivity.kt        # 扫码页：WebView/注入/授权投递
│       │   │   ├── RiskNoticeDialog.kt      # 启动风险确认弹窗
│       │   │   ├── AtmosphereView.kt        # 暖纸透光氛围层
│       │   │   ├── core/WxAuthProtocol.kt   # 二维码 URL/checksum/回调解析/JS 脚本
│       │   │   ├── data/GameRepository.kt   # 本地/网络列表仓库
│       │   │   └── qrcode/
│       │   │       ├── QrCodeController.kt  # 状态机与 300s 倒计时
│       │   │       └── QrCodeWebViewClient.kt # JS 桥与 OAuth 拦截
│       │   └── res/                         # 布局、样式、字体、图标
│       └── test/java/com/lihua/gameqr/QrCodeLogicTest.kt
├── gradle/wrapper/
├── .gitignore / .gitattributes
├── LICENSE
├── build.gradle.kts
├── gradlew / gradlew.bat
├── settings.gradle.kts
└── README.md
```

## 协议要点

- 扫码页 URL：`https://open.weixin.qq.com/connect/app/qrconnect?appid={appid}&bundleid={bundleid}&scope=snsapi_base%2Csnsapi_userinfo%2Csnsapi_friend%2Csnsapi_message&state=weixin`
- 校验摘要：`md5(("") + 621086720 + "com.tencent.mm" + "mMcShCsTr").substring(1, 9)` 的 MD5 十六进制串（UTF-8 字节）作为 `_mmessage_checksum`
- 授权投递：显式组件 `<bundleid>.wxapi.WXEntryActivity`，附带 15 个 `_wxapi_*` / `_mmessage_*` Bundle 字段
- 特例：`com.rivergame.ap.worldbattle` 投递后延迟 500ms 额外拉起启动页

## 注意

- 游戏列表使用静态 JSON 格式，支持顶层数组或 `{"data":[...]}` 两种形式
- 未复刻原版的友盟统计、开屏广告及 Room 缓存
- 授权链路是否被目标游戏接受取决于其微信 SDK 版本与 `WXEntryActivity` 的校验逻辑

## 开源协议

本项目采用 [GNU General Public License v3.0](LICENSE)（GPL-3.0）开源。

- 你可以自由使用、修改和分发本项目的源代码与二进制文件
- **衍生作品必须以相同协议（GPL-3.0）开源**：任何基于本项目的修改版、移植版或再分发版本，都必须公开完整对应源代码并沿用 GPL-3.0，不得闭源发布
- 分发软件或修改版 APK 时，请附带协议文本并保留原始版权与协议声明
- 本软件按「现状」提供，不附带任何明示或暗示的担保
