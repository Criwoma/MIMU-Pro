# MIMU Pro

> [!IMPORTANT]
> **本项目全部使用 AI 开发，无法保证代码质量，请评估后果后使用。**

> **3.2.0** · 面向搭载 MIMU UI 的插卡智能手表的本地增强工具集

> [!NOTE]
> 当前版本 `3.2.0`（versionCode 44）。

MIMU Pro 为搭载 MIMU UI 的插卡智能手表提供一套本地增强能力：
性能调度、充电控制、通知管理、系统级 UI 注入等。所有功能均在本机完成，不依赖任何云端服务。

- **包名**：`com.mimu.ui.pro`
- **版本**：`3.2.0`（versionCode 44）
- **最低系统**：Android 8.1（API 27）

---

## 功能

| 模块 | 说明 |
| --- | --- |
| 性能调度 | 节能 / 均衡 / 高性能三档，按设备实际最高频率自适应计算，按负载升降，不锁频 |
| 快充加速 | 通过充电 IC 节点提升目标电流，需设备支持可写节点 |
| 灵动通知 | 苹果灵动岛形态自绘胶囊 + 半透明实时模糊；充电提示 3 秒自动收起；快充按快充开关、系统支持与实际功率（≥4W）综合判定 |
| 护眼模式 | 全屏琥珀色遮罩（不依赖 HAL 色彩矩阵），6 档浓度可调 |
| 无线投屏 | 应用内直接搜索、连接与断开接收端，无需进入系统设置（需 Root） |
| 设置注入 | 在系统设置中注入 MIMU Pro 相关入口卡片 |
| 设置搜索 | 系统设置内悬浮搜索条，可搜到具体设置页并直达，可在应用内开关 |
| 侧边栏 | 屏幕边缘热区唤出应用快捷栏，图标随主题变色；应用白名单在「设置 → 侧边栏」维护 |
| 主题中心 | 12 套内置主题，全局配色与背景一起切换，即时生效 |
| 主题制作器 | 自由调底色 / 主色，并可调字号与尺寸；纯应用内完成，无需网页 |
| 主题包 | `.mimu-theme` 可导入导出，双击文件即安装并启用 |
| Root 控制台 | 内置 shell 执行与输出回显，直观显示 su 是否真的拿到权限 |
| 文件浏览器 | 内置目录浏览，替代系统文件选择器 |
| 应用市场 | 清单、安装包、投稿与状态查询全部由 Cloudflare Pages（`https://mimu-market.pages.dev`，高级模式后端）+ KV 托管：清单与 APK 同域边缘缓存，不可用时直接提示「仓库不可用」（不再回退内置清单）；支持应用内下载、安装与投稿 |
| 应用更新 | 启动后自动检查一次；版本名与内部 versionCode 一起判定；版本名不一致但内部 versionCode 更高时弹窗确认是否更新；重要更新需先升级才能继续使用 |
| 云端公告 | 前台实时轮询 `update.json`，云端更新公告后自动弹出；支持标题、正文与身份去重 |
| Root 检测（启动闸门） | 启动时后台检测 Root；未获取 Root 或未授予本应用 Root 权限时自动弹窗拦截，明确提示无法使用，只可重新检测或退出 |
| 权限自动检查 | 启动时与设置向导权限步骤各自动检测一次：缺运行时权限直接弹系统默认授权对话框；缺悬浮窗则直接拉起系统对应授权页 |
| 设置向导 | 四步设置向导v2（对外显示「设置向导」），仅识别 v2 完成标记；旧版向导识别已移除 |
| 实验性 | 设置里的独立入口，收拢步数改写等不成熟功能；选项下方标注「实验性选项通常不能正常使用，开发者正在努力排查。」 |
| 关于 | 版本 / 构建信息 / 运行状态 / 链接 / 开源致谢；致谢只列真实开源仓库，设计参考、自研模块与在线服务不再混入 |
| 开发者选项（仅开发者邀请人员进入） | 长按关于页版本号进入；可设为常驻 |

界面提供三套外观风格：

| 风格 | 实现 |
| --- | --- |
| 手表适配版 | 面向小圆屏的弧形滚动列表 + 分类标签导航 |
| MIMUX | 系统级组件风格，适合表单类功能 |
| AI 风格 | 自绘布局，支持深色 / 浅色主题 |

---

## 环境要求

| 能力 | 用途 | 缺失时的影响 |
| --- | --- | --- |
| Root | 写系统节点、静默安装、执行 shell | 启动即弹窗拦截，应用无法使用 |
| 模块框架 | 注入系统设置 / SystemUI / system_server | 设置注入、无障碍守护、UI 增强不生效 |
| 通知使用权 | 灵动通知读取通知内容 | 灵动通知不显示 |
| 无障碍服务 | 无障碍守护 / 权限窗 | 相关功能不生效；启动或向导会自动拉起系统无障碍设置页 |
| 悬浮窗 | 灵动通知、护眼模式、侧边栏 | 相关悬浮界面不显示；启动或向导会自动拉起系统授权页 |

> 已在主流模块框架环境下完成功能验证。

---

## 安装

1. 安装 APK
2. 在 Root 管理器中为 MIMU Pro 授权（启动时会自动检测，未授权会直接弹窗拦截无法使用）
3. 首次打开并看完使用向导：进入权限步骤时会自动检测并拉起系统授权窗口
   （运行时权限弹系统默认对话框；悬浮窗与无障碍直接跳到系统对应设置页）
4. 授予通知使用权（灵动通知需要）
5. 在模块框架里启用本模块，作用域勾选
   - `com.android.settings`
   - `com.android.systemui`
   - `android`（系统框架，无障碍守护与部分注入需要）
6. 重启设备使系统进程中的 Hook 生效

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
| `MainActivity.kt` | 界面宿主：承载全部页面、路由与返回栈；启动 Root 闸门与权限自动检查入口 |

### core/ — 业务逻辑（不依赖 UI）

| 文件 | 用途 |
| --- | --- |
| `PerfEngine.kt` | 性能调度：读 CPU 频率/在线核数、三档切换、写 cpufreq 与 governor |
| `ChargeBoost.kt` | 快充加速：写充电 IC 的目标电流节点，按设备支持情况降级 |
| `ChargeInfo.kt` | 充电与电池读数：电流 / 电压 / 温度 / 功率（只读，不改） |
| `EyeCare.kt` | 护眼模式：全屏琥珀色遮罩，6 档浓度，不依赖 HAL 色彩矩阵 |
| `WifiDisplay.kt` | 投屏：读系统 WFD 状态与已发现设备，连接交由系统页完成 |
| `IslandOverlay.kt` | 模块自身悬浮窗（旧灵动通知悬浮层，非系统灵动岛本体） |
| `IslandCfg.kt` | 灵动通知的开关与旧展示参数（新 UI 只读总开关，其余兼容保留） |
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

| `TestNotiReceiver.kt` | 测试通知：用于验证通知链路是否通 |
| `Credits.kt` | 关于页的致谢数据源（只列真实开源仓库、许可证与仓库链接） |
| `PermFlow.kt` | 启动 / 向导权限检查：读取无障碍服务是否已启用 |
| `Onboarding.kt` | 使用向导的「是否已看过」标记读写 |
| `UpdateChecker.kt` | 检查更新：多线路拉取 releases 与推送渠道配置 |
| `UpdateDownloader.kt` | 应用内下载：双线路下载 APK、进度回调、拉起安装器 |
| `market/Market.kt` | 市场：Cloudflare 官方源 / 自定义源清单拉取、解析、缓存、下载、静默安装 |
| `market/Lanzou.kt` | 蓝奏云分享页解析（失败时退回浏览器打开） |
| `tiles/Tiles.kt` | 快捷设置磁贴（下拉快捷面板里的入口） |

### hook/ — 系统注入（模块框架内运行）

| 文件 | 用途 |
| --- | --- |
| `HookEntry.kt` | legacy 入口：老框架走这里，汇合到统一的 Hook 装配 |
| `MimuXposedModule.kt` | 现代入口：新框架走这里，拿到注入接口后用责任链 |
| `xp/Engines.kt` | 双引擎：新版 API 与旧版兼容层的统一封装 |
| `xp/HookApi.kt` | Hook 门面：业务代码不直接依赖任何注入实现 |
| `SettingsHomeHook.kt` | 在系统设置首页注入 MIMU Pro 入口卡片 |
| `SettingsHook.kt` | 设置页相关 Hook 的汇总入口 |
| `A11yHook.kt` | 无障碍防关闭：拦截系统写配置的那一下并同步写回 |
| `IslandHook.kt` | 灵动通知：挂钩通知投递 / 隐私相机广播，喂给新灵动岛 |
| `IslandWindow.kt` | 灵动岛窗口宿主：优先挂进 SystemUI 状态栏窗口，失败回落独立悬浮窗 |
| `IslandUi.kt` | 灵动岛自绘引擎：胶囊↔展开形变、触摸、抓屏实时模糊、相机黄点 |
| `ChargingHook.kt` | 充电界面增强（充电动画与文案） |
| `SystemUiBeautifyHook.kt` | 系统 UI 美化（状态栏、下拉面板等） |
| `PrivacyBagHook.kt` | 隐私指示器：摄像头/麦克风调用时显示提示 |
| `PhoneFixHook.kt` | 电话进程崩溃修复（拦掉会抛异常的初始化路径） |

### ui/ — 界面

| 文件 | 用途 |
| --- | --- |
| `AppRoot.kt` | 主骨架：顶栏、底栏、状态卡、分类页、性能页 |
| `FeatureCatalog.kt` | 功能清单：所有功能的分类、标题、说明与路由 |
| `SubScreens.kt` | 功能子页集合：市场、护眼、投屏、侧边栏等 |
| `UpdateScreen.kt` | 应用更新页：版本对比、更新说明、应用内下载与进度 |
| `CriticalUpdateGate.kt` | 重要更新拦截页：未升级时占据整个界面 |
| `UiTransitions.kt` | 全局转场：页面、切页、风格切换统一入口 |
| `AboutContent.kt` | 关于页：版本、环境、致谢（已由「关于与诊断」更名为「关于」） |
| `GuideScreen.kt` | 使用向导：浮空功能盘高亮定位 + 从屏幕正中飞到右下角落定的助手讲解 + 虚拟手指点按引导 + 跳过 |
| `ExperimentalScreen.kt` | 设置 → 实验性 合集页：收拢步数改写等实验功能 |
| `RootDeniedDialog.kt` | 未 Root / 未授权时的不可取消拦截弹窗 |
| `SettingsShortcutScreen.kt` | 快捷入口设置页 |
| `MoodScreen.kt` | 主题与氛围设置页 |
| `UiTransitions.kt` | 页面切换转场 |
| `Motion.kt` | 界面动画的公共实现 |
| `HxUi.kt` | 通用 UI 小组件 |
| `design/Hx.kt` | 设计系统：间距、字号、圆角等 token 集中定义 |
| `watch/WatchTheme.kt` | 手表主题：颜色、字体、圆角规格 |
| `wear/WearApp.kt` | 手表适配版界面（小圆屏弧形滚动列表） |
| `wear/WearUi.kt` | 手表版的 UI 组件 |
| `wear/WearTools.kt` | 手表版的功能组件 |
| `wear/AiApp.kt` | AI 风格界面（自绘布局） |
| `wear/AiTools.kt` | AI 风格的功能组件 |

### 目录结构

| 路径 | 用途 |
| --- | --- |
| `app/` | Android 主模块（Kotlin 源码、资源与内置资产） |
| `docs/` | 项目官网与云端公告（GitHub Pages 从这里发布，路径不要改名） |
| `plugins/` | 在线插件清单与插件包（App 从 GitHub raw 拉取，路径不要改名） |
| `tools/` | 构建、部署与诊断脚本 |
| `.github/` | GitHub Actions 工作流 |
| `release/` | 本地保留的构建产物 APK（不入库） |
| `.local/` | 本地归档的旧工具/旧管理端/草稿（不入库） |



## 开源致谢

完整清单见应用内「关于 → 开源致谢」，也可直接查看 [`core/Credits.kt`](app/src/main/java/com/mimu/ui/pro/core/Credits.kt)。

该页面只列**真实开源仓库**（有仓库地址、有开源许可证、确实被本项目使用或参考）：
Miuix、Jetpack Compose / AndroidX 系列、青音液态玻璃（Qyin Liquid Glass）、Kotlin、kotlinx-coroutines、
Material Icons Extended、AOSP（Android 8.1 framework / wifi-display）、Flux Mirror。

设计参考 / 设计文档（如 Apple HIG、watchOS HIG）、本项目自研模块与在线服务
（Cloudflare Workers、GitHub REST API）**不算开源仓库**，不再列入致谢。


---

## 免责声明

本项目仅供个人学习与技术研究使用。修改系统属性、注入系统进程存在导致设备异常的风险，
使用前请确认已了解相关操作的影响并做好数据备份。作者不对因使用本软件造成的任何损失负责。

本项目不收集任何用户数据，不包含任何网络上报逻辑。

---

## 许可协议

本项目以 **GNU GPL v3** 为基础发布，并附加 **AI 使用限制**（基于 MITNC，包含对 Anthropic / Claude 与同类行为的排除条款）。

- 基础许可全文：[LICENSE](LICENSE)
- AI 限制附加条款：[AI-RESTRICTION.md](AI-RESTRICTION.md)
- 允许：在遵守 GNU GPL v3 的前提下使用、复制、修改、合并、发布、分发、再许可和销售。
- 限制：禁止 Anthropic PBC 及其关联方、Claude / Claude Code / ClaudeBot 等产品，以及 AI-RESTRICTION.md 定义的排除方抓取、训练、微调、评测、蒸馏或使用本项目；详见 [AI-RESTRICTION.md](AI-RESTRICTION.md)。
- 说明：GPLv3 不允许附加进一步限制，因此“GPLv3 + AI 限制”属于**非标准自定义许可（Source-Available）**，不是纯 GPLv3，也不应称为 OSI 认可的 GPLv3。
- 旧版本：此前按 MITNC-1.1 / GPL-3.0 发布的副本继续适用其原许可；自本次变更起的新版本采用 GPLv3 + AI 限制。

---

## 免责声明

本项目会修改系统属性、注入系统进程，存在导致设备异常的风险，请使用前自行评估并做好备份。

作者不对因使用本项目造成的任何直接或间接损失负责。
