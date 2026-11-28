# MIMU Pro

> **Beta1** · 面向搭载 MIMU UI 的插卡智能手表的本地增强工具集

MIMU Pro 为搭载 MIMU UI 的插卡智能手表提供一套本地增强能力：
性能调度、充电控制、通知管理、系统级 UI 注入等。所有功能均在本机完成，不依赖任何云端服务。

- **包名**：`com.mimu.ui.pro`
- **版本**：`Beta1`（versionCode 1）
- **最低系统**：Android 8.1（API 27）

---

## 功能

| 模块 | 说明 |
| --- | --- |
| 性能调度 | 节能 / 均衡 / 高性能三档，按设备实际最高频率自适应计算，按负载升降，不锁频 |
| 快充加速 | 通过充电 IC 节点提升目标电流，需设备支持可写节点 |
| 灵动通知 | 悬浮窗胶囊展示系统通知，点击展开详情，支持多通知堆叠 |
| 护眼模式 | 全屏琥珀色遮罩（不依赖 HAL 色彩矩阵），6 档浓度可调 |
| 无线投屏 | 读取系统 WFD 状态与设备列表，连接由系统投屏页完成 |
| 系统伪装 | 临时改写设备型号 / 显示 ID / 固件版本（重启失效） |
| WebView 切换 | 查看并切换当前 WebView 实现 |
| 无障碍守护 | 拦截系统的无障碍自动关闭行为并写回，附完整调用栈 |
| 设置注入 | 在系统设置中注入 MIMU Pro 相关入口卡片 |
| 侧边栏 | 屏幕边缘热区唤出应用快捷栏，支持多组切换 |
| Root 控制台 | 内置 shell 执行与输出回显 |
| 诊断工具 | 注入自检、无障碍抓栈、通知测试、一键导出报告 |

界面提供三套彼此独立的外观：

| 风格 | 实现 |
| --- | --- |
| 手表适配版 | 官方 Wear Compose（ScalingLazyColumn + Chip 导航） |
| MIMUX | miuix 官方组件，适合表单类功能 |
| AI 风格 | Compose Foundation 手绘布局，支持深色 / 浅色主题 |

---

## 环境要求

| 能力 | 用途 | 缺失时的影响 |
| --- | --- | --- |
| Root | 写系统节点、静默安装、执行 shell | 所有功能均不可用 |
| 模块框架（Xposed 系） | 注入系统设置 / SystemUI / system_server | 设置注入、无障碍守护、UI 增强不生效 |
| 通知使用权 | 灵动通知读取通知内容 | 灵动通知不显示 |

> 已在主流模块框架环境下完成功能验证。

---

## 安装

1. 安装 APK
2. 授予悬浮窗权限（灵动通知、护眼模式、侧边栏需要）
3. 授予通知使用权（灵动通知需要）
4. 在模块框架里启用本模块，作用域勾选
   - `com.android.settings`
   - `com.android.systemui`
   - `android`（系统框架，无障碍守护与部分注入需要）
5. 重启设备使系统进程中的 Hook 生效

---

## 构建

```bash
# 需要 JDK 21 与 Android SDK（build-tools 36.0.0）
bash tools/build.sh              # 构建 + 签名
```

产物：`app/build/outputs/apk/release/app-release.apk`


---

## 文件说明

源码在 `app/src/main/java/com/mimu/ui/pro/`，按职责分成四层。
下面逐文件说明它**解决什么问题**。

### 入口

| 文件 | 用途 |
| --- | --- |
| `MainActivity.kt` | Compose 宿主：承载全部界面、页面路由与返回栈 |

### core/ — 业务逻辑（不依赖 UI）

| 文件 | 用途 |
| --- | --- |
| `PerfEngine.kt` | 性能调度：读 CPU 频率/在线核数、三档切换、写 cpufreq 与 governor |
| `ChargeBoost.kt` | 快充加速：写充电 IC 的目标电流节点，按设备支持情况降级 |
| `ChargeInfo.kt` | 充电与电池读数：电流 / 电压 / 温度 / 功率（只读，不改） |
| `EyeCare.kt` | 护眼模式：全屏琥珀色遮罩，6 档浓度，不依赖 HAL 色彩矩阵 |
| `WifiDisplay.kt` | 投屏：读系统 WFD 状态与已发现设备，连接交由系统页完成 |
| `IslandOverlay.kt` | 灵动通知悬浮窗：胶囊折叠、展开、多通知堆叠 |
| `IslandCfg.kt` | 灵动通知的开关与展示参数 |
| `A11yCfg.kt` | 无障碍服务的配置读写 |
| `KeepAliveA11yService.kt` | 无障碍保活：周期性校对并恢复被系统关掉的服务 |
| `Sidebar.kt` | 侧边栏的数据模型与分组配置 |
| `SidebarService.kt` | 侧边栏悬浮服务：边缘热区、图标栏、点击分发 |
| `Root.kt` | root 命令执行与输出收集（统一封装 su 调用） |
| `BootFix.kt` | 开机初始化：修正启动时需要的系统状态 |
| `SettingsShortcut.kt` | 创建系统设置里的快捷入口 |
| `StylePref.kt` | 界面风格偏好（三套风格的选择与持久化） |
| `Palette.kt` | 配色常量（护眼遮罩、强调色等） |
| `MotionSpec.kt` | 动画时长与刷新心跳的统一定义 |
| `Weather.kt` | 天气读取（灵动通知的场景信息） |
| `TestNotiReceiver.kt` | 测试通知：用于验证通知链路是否通 |
| `Credits.kt` | 关于页的致谢数据源（组件与许可） |
| `IosMotionModule.kt` | iOS 动效模块的安装状态与开关 |
| `UpdateChecker.kt` | 检查更新：多线路拉取 releases 与推送渠道配置 |
| `UpdateDownloader.kt` | 应用内下载：双线路下载 APK、进度回调、拉起安装器 |
| `market/Market.kt` | 市场：三源清单拉取、解析、缓存、下载、静默安装 |
| `market/Lanzou.kt` | 蓝奏云分享页解析（失败时退回浏览器打开） |
| `tiles/Tiles.kt` | 快捷设置磁贴（下拉快捷面板里的入口） |

### hook/ — 系统注入（模块框架内运行）

| 文件 | 用途 |
| --- | --- |
| `HookEntry.kt` | legacy 入口：老框架走这里，汇合到统一的 Hook 装配 |
| `MimuXposedModule.kt` | 现代入口：新框架走这里，拿到 XposedInterface 后用责任链 |
| `xp/Engines.kt` | 双引擎：新版 API 与旧版兼容层的统一封装 |
| `xp/HookApi.kt` | Hook 门面：业务代码不直接依赖任何注入实现 |
| `SettingsHomeHook.kt` | 在系统设置首页注入 MIMU Pro 入口卡片 |
| `SettingsHook.kt` | 设置页相关 Hook 的汇总入口 |
| `A11yHook.kt` | 无障碍防关闭：拦截系统写配置的那一下并同步写回 |
| `IslandHook.kt` | 灵动通知：挂钩通知投递，喂给悬浮窗 |
| `IslandWindow.kt` | 灵动岛窗口：自绘视图与触摸处理 |
| `ChargingHook.kt` | 充电界面增强（充电动画与文案） |
| `SystemUiBeautifyHook.kt` | 系统 UI 美化（状态栏、下拉面板等） |
| `PrivacyBagHook.kt` | 隐私指示器：摄像头/麦克风调用时显示提示 |
| `PhoneFixHook.kt` | 电话进程崩溃修复（拦掉会抛异常的初始化路径） |

### ui/ — 界面

| 文件 | 用途 |
| --- | --- |
| `AppRoot.kt` | 主骨架：顶栏、底栏、状态卡、分类页、性能页 |
| `FeatureCatalog.kt` | 功能清单：所有功能的分类、标题、说明与路由 |
| `SubScreens.kt` | 功能子页集合：市场、护眼、投屏、侧边栏、诊断等 |
| `UpdateScreen.kt` | 应用更新页：检查后弹窗、应用内下载 |
| `AboutContent.kt` | 关于页：版本、环境、致谢 |
| `IosMotionContent.kt` | iOS 动效模块的设置页 |
| `SettingsShortcutScreen.kt` | 快捷入口设置页 |
| `MoodScreen.kt` | 主题与氛围设置页 |
| `LaunchGate.kt` | 启动门：冷启动时的加载态与就绪判断 |
| `WatchLoader.kt` | 手表形态的加载动画 |
| `UiTransitions.kt` | 页面切换转场 |
| `Motion.kt` | 界面动画的公共实现 |
| `HxUi.kt` | 通用 UI 小组件 |
| `design/Hx.kt` | 设计系统：间距、字号、圆角等 token 集中定义 |
| `watch/WatchTheme.kt` | 手表主题：颜色、字体、圆角规格 |
| `wear/WearApp.kt` | 手表适配版界面（官方 Wear Compose） |
| `wear/WearUi.kt` | 手表版的 UI 组件 |
| `wear/WearTools.kt` | 手表版的功能组件 |
| `wear/AiApp.kt` | AI 风格界面（Compose Foundation 手绘布局） |
| `wear/AiTools.kt` | AI 风格的功能组件 |

### 其他目录

| 路径 | 用途 |
| --- | --- |
| `docs/` | 官网与控制台页面（GitHub Pages 从这里发布） |
| `market/` | 市场清单与 APK 存放目录 |
| `modules/ios-motion/` | iOS 动效的 RRO 覆盖层（独立打包成模块） |
| `tools/` | 构建与打包脚本 |



## 开源致谢

本项目使用了以下开源项目与工具：

**界面与运行时**：miuix for Compose、Jetpack Compose、AndroidX Activity / Lifecycle、Material Icons Extended、Kotlin Standard Library、kotlinx-coroutines



**设计参考**：Apple HIG（Designing Fluid Interfaces）、Wear OS Design Guidelines

**开发辅助 AI 模型**：DeepSeek-V4.1-Flash、GLM-5.3-Flash、Xiaomi MiMo-V2.6-Pro、Space-Bunny、MiniMax-M3.1-Flash、腾讯混元 3（Hunyuan 3）、腾讯混元 4（Hunyuan 4）


---

## 免责声明

本项目仅供个人学习与技术研究使用。修改系统属性、注入系统进程存在导致设备异常的风险，
使用前请确认已了解相关操作的影响并做好数据备份。作者不对因使用本软件造成的任何损失负责。

本项目不收集任何用户数据，不包含任何网络上报逻辑。

---

## 许可与使用声明

本项目采用 **GNU General Public License v3.0（GPL-3.0）** 发布，全文见 [LICENSE](LICENSE)。

**附加使用声明：**

本项目仅供**学习、研究和个人使用**。

- 允许：个人学习、技术研究、非商业的二次开发（衍生作品同样须以 GPL-3.0 开源）
- 不允许：**任何形式的商业盈利行为**，包括但不限于付费分发、捆绑销售、以本项目为基础提供收费服务
- 不允许：用于违反当地法律法规的用途

> 说明：GPL-3.0 本身不限制商业使用，上述「禁止盈利」是本项目维护者的**明确意图声明**。
> 如需商业授权，请先联系维护者。

---

## 免责声明

本项目会修改系统属性、注入系统进程，存在导致设备异常的风险，使用前请自行评估并做好备份。

作者不对因使用本项目造成的任何直接或间接损失负责。
