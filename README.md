# NekoSkip（喵跳跳）— v0.2.0 (Phase 2)

个人自用 & 开源的 Android 开屏广告自动跳过应用，基于 **Kotlin + Jetpack Compose + Material 3 + DataStore** 构建，完全本地离线运行，**不申请任何网络权限**。

> 📦 **直接下载安装包**：前往 [Releases 页面](https://github.com/GUKOORI/NekoSkip/releases) 点击最新版本的 `NekoSkip-*.apk` 即可直接下载安装（无需解压）。

## 核心特性

### Phase 1 基础能力
1. **工程配置**：`minSdk = 26`，`targetSdk = 34`，`compileSdk = 34`，采用 Gradle Version Catalog (`gradle/libs.versions.toml`) 与 Jetpack DataStore 持久化。
2. **应用切换时间窗机制 (`WindowSessionGuard`)**：
   - 监听 `TYPE_WINDOW_STATE_CHANGED` 与 `TYPE_WINDOW_CONTENT_CHANGED`，并自动豁免本应用、系统桌面、SystemUI、输入法及用户白名单。
   - 切入新目标 App 后开启可调检测时间窗（默认 **4500ms**），超时自动休眠以省电防误触。
   - 支持热启动广告重开窗口（息屏/亮屏、切去白名单再切回、热启动 `Splash/Ad` 活动页）。
3. **两级匹配引擎 (`AdRuleMatcher`)**：
   - **JSON 精准规则**：按 `packageName` 优先匹配 `viewIds` / `texts` / 归一化 `relativePoint`。
   - **通用匹配**：系统原生文本索引穿透深层节点树 + 通用关键词正则 + 穿山甲/优量汇/快手等主流广告 SDK 通用 `viewId`，严格校验 **文本长度 ≤ 12** 且 **控件宽高 ≤ 屏幕 1/3**。
4. **双通道点击与真实高分屏坐标**：
   - 优先节点 / 安全父节点 `ACTION_CLICK`，遇到广告 SDK 拦截假成功时 650ms 后自动升级 `dispatchGesture` 坐标手势补刀；
   - 使用 `WindowManager.maximumWindowMetrics` + `rootNode` 边界最大值完整覆盖 1.5K（2712px）/ 2K（3200px）全面屏。

### Phase 2 进阶能力（v0.2.0）
5. **🎯 悬浮窗抓点准星器（`TYPE_ACCESSIBILITY_OVERLAY`）**：
   - 依托无障碍服务直接绘制双窗口准星与控制胶囊，**无需单独申请悬浮窗权限**；
   - 开启抓点器期间自动暂停跳过防止抢点，拖动红圈到硬碴跳过按钮上点「智能抓点」或「纯坐标」即可自动生成并生效精准规则。
6. **👴 厂商专属 3 步向导 & 长辈大字模式**：
   - 自动识别小米/红米、OPPO/一加、vivo/iQOO、华为/荣耀、三星等品牌，精准提示「已下载的应用」位置；
   - 首页右上角支持一键切换「长辈大字引导模式」。
7. **⚙️ 进阶运行设置 & 规则分享**：
   - 检测时间窗滑块（2.0s–8.0s）、跳过成功 Toast 轻提示开关、热启动检测开关；
   - 支持剪贴板一键复制/合并导入 JSON、本地 `.json` 文件导入导出（SAF 零存储权限）、表单新建与单条删除规则；日志页支持搜索筛选与一键复制包名。

## 固定签名配置（支持平滑覆盖更新）

GitHub Actions 默认在无 Secrets 时编译 Debug APK（每次云端临时签名不同，升级需先卸旧版）。若希望今后每次发布新版都能**直接覆盖安装、保留所有规则与无障碍权限**，只需在仓库 **Settings → Secrets and variables → Actions** 配置以下 4 个 Secret：

1. 本地生成一次密钥库：
   ```bash
   keytool -genkeypair -v -keystore nekoskip-release.jks -alias nekoskip -keyalg RSA -keysize 2048 -validity 10000
   ```
2. 将 `nekoskip-release.jks` 转为 Base64 并填入 Secrets：
   - `NEKOSKIP_KEYSTORE_BASE64`：`.jks` 文件的 Base64 文本
   - `NEKOSKIP_KEYSTORE_PASSWORD`：密钥库密码
   - `NEKOSKIP_KEY_ALIAS`：`nekoskip`
   - `NEKOSKIP_KEY_PASSWORD`：密钥密码

配置完成后，GitHub Actions 会自动切换为 `assembleRelease` 固定签名构建并挂载到 Releases。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源，欢迎自由 Fork、修改与二次开发（如定制长辈友好引导版等）。

> 免责声明：本项目仅供个人学习与无障碍辅助体验使用，完全本地离线运行、不收集任何用户数据；请遵守所在地区法律法规及目标应用的服务条款。
