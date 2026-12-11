# NekoSkip（喵跳跳）— Phase 1 (MVP)

个人自用的 Android 开屏广告自动跳过应用，基于 **Kotlin + Jetpack Compose + Material 3 + DataStore** 构建，完全离线运行，不申请网络权限。

> 📦 **直接下载安装包**：前往 [Releases 页面](https://github.com/GUKOORI/NekoSkip/releases) 点击最新版本的 `NekoSkip-*.apk` 即可直接下载安装（无需解压）。

## 核心特性（Phase 1）

1. **工程配置**：`minSdk = 26`，`targetSdk = 34`，`compileSdk = 34`，采用 Gradle Version Catalog (`gradle/libs.versions.toml`) 与 Jetpack DataStore 持久化。
2. **应用切换时间窗机制 (`WindowSessionGuard`)**：
   - 监听 `TYPE_WINDOW_STATE_CHANGED` 与 `TYPE_WINDOW_CONTENT_CHANGED`。
   - 自动豁免本应用、系统桌面（Launcher）、SystemUI、输入法以及用户白名单应用。
   - 切入新目标应用后开启 **4500ms** 检测时间窗，超时自动休眠以省电并防止误触应用内正常控件。
   - 同一启动周期触发成功后加防重复点击冷却锁，应用内部 Activity 切换不会重置冷却锁。
3. **两级匹配引擎 (`AdRuleMatcher`)**：
   - **精准规则（JSON）**：按 `packageName` 优先匹配 `viewIds` / `texts` / 可选 `relativePoint` 相对坐标。
   - **通用关键词正则**：覆盖 `跳过 / 跳过广告 / 关闭广告 / Skip / 3s 跳过` 等常见变体，内置误触黑名单词，并强制校验 **文本长度 ≤ 12** 且 **控件宽高 ≤ 屏幕 1/3**。
4. **双通道点击与日志**：
   - 优先尝试目标节点及最多 3 层安全父容器的 `ACTION_CLICK`，不可用时自动降级为 `dispatchGesture` 坐标手势点击。
   - 每次触发异步记录时间、应用名、包名、命中文本、规则类型和点击通道，并累计总/今日跳过次数。
5. **Material 3 Compose UI**：
   - **首页**：无障碍状态检测与一键开启、应用内暂停开关、跳过统计、**Android 13+「允许受限设置」**引导卡、电池优化引导卡。
   - **规则与白名单页**：通用匹配开关、内置示例 JSON 规则列表、JSON 校验编辑器、已安装应用白名单选择器与手动包名添加。
   - **日志页**：最近 100 条跳过记录，支持一键将对应包名加入白名单。

## 目录结构

```text
SkipAdApp/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/default_rules.json
        │   ├── res/xml/accessibility_service_config.xml
        │   └── java/com/koori/skipad/
        │       ├── MainActivity.kt
        │       ├── data/
        │       │   ├── DefaultRulesProvider.kt
        │       │   ├── SkipRepository.kt
        │       │   └── model/SkipModels.kt
        │       ├── engine/AdRuleMatcher.kt
        │       ├── service/
        │       │   ├── AdSkipAccessibilityService.kt
        │       │   └── WindowSessionGuard.kt
        │       ├── ui/
        │       │   ├── MainViewModel.kt
        │       │   ├── screens/
        │       │   │   ├── HomeScreen.kt
        │       │   │   ├── LogsScreen.kt
        │       │   │   └── RulesWhitelistScreen.kt
        │       │   └── theme/Theme.kt
        │       └── util/SystemGuideHelper.kt
        └── test/java/com/koori/skipad/
            ├── engine/AdRuleMatcherTest.kt
            └── service/WindowSessionGuardTest.kt
```

## 编译与运行

### 方式一：Android Studio（推荐）
1. 安装 **Android Studio Ladybug (2024.2+)**（内置 JDK 17 与 Android SDK 管理）。
2. 在 Android Studio 中选择 **Open** -> 打开 `SkipAdApp` 目录。
3. 确保 SDK Manager 已安装 **Android 14.0 (API 34)** Platform 与对应 Build-Tools，等待 Gradle Sync 完成即可运行或打包 Debug APK。

### 方式二：命令行构建
在配置好 `JAVA_HOME` (JDK 17) 和 `ANDROID_HOME` (含 `platforms;android-34`) 的环境下：
```bash
# 如本地已安装 gradle，可先生成 wrapper 脚本（若未附带 gradlew）
gradle wrapper --gradle-version 8.9

# 运行单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug
```

## Android 13+ 侧载开启无障碍提示
通过 APK 直接安装到 Android 13 / 14 手机时，系统会默认禁止开启无障碍服务：
1. 在 App 首页点击 **「打开应用信息」**；
2. 点击右上角 **「⋮」** -> 选择 **「允许受限设置」** 并通过锁屏验证；
3. 返回系统 **无障碍** 设置即可正常启用 **「喵跳跳 · 开屏广告自动跳过」**。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源，欢迎自由 Fork、修改与二次开发（如定制长辈友好引导版等）。

> 免责声明：本项目仅供个人学习与无障碍辅助体验使用，完全本地离线运行、不收集任何用户数据；请遵守所在地区法律法规及目标应用的服务条款。

