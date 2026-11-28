# MIMU Pro

> **Beta1** · 面向搭载 MIMU UI 的插卡智能手表的本地增强工具集

MIMU Pro 为搭载 MIMU UI 的插卡智能手表提供一套本地增强能力：
性能调度、充电控制、通知管理、系统级 UI 注入等。所有功能均在本机完成，不依赖任何云端服务。

- **包名**：`com.mimu.ui.pro`
- **版本**：`Beta1`（versionCode 1）
- **最低系统**：Android 8.1（API 27）
- **技术栈**：Kotlin · Jetpack Compose · miuix · YukiHookAPI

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
| Vector（或兼容框架） | 注入系统设置 / SystemUI / system_server | 设置注入、无障碍守护、UI 增强不生效 |
| 通知使用权 | 灵动通知读取通知内容 | 灵动通知不显示 |

> 已在 Vector 2.1 环境下完成功能验证。

---

## 安装

1. 安装 APK
2. 授予悬浮窗权限（灵动通知、护眼模式、侧边栏需要）
3. 授予通知使用权（灵动通知需要）
4. 若使用 Vector：启用模块，作用域勾选
   - `com.android.settings`
   - `com.android.systemui`
   - `android`（系统框架，无障碍守护与部分注入需要）
5. 重启设备使系统进程中的 Hook 生效

---

## 构建

```bash
# 需要 JDK 21 与 Android SDK（build-tools 36.0.0）
bash tools/build.sh              # 构建 + 签名
bash tools/build.sh --clean      # 全量重建（KSP 缓存异常时使用）
```

产物：`app/build/outputs/apk/release/app-release.apk`


---

## 项目结构

```
app/src/main/java/com/mimu/ui/pro/
├── MainActivity.kt          # Compose 宿主与路由
├── core/                    # 业务逻辑（无 UI 依赖）
│   ├── IslandOverlay.kt     # 灵动通知悬浮窗
│   ├── PerfEngine.kt        # 性能调度
│   ├── ChargeBoost.kt       # 充电加速
│   └── Credits.kt           # 致谢数据源
├── hook/                    # Xposed 模块代码
│   ├── HookEntry.kt         # legacy 入口 + Hook 注册
│   ├── MimuXposedModule.kt  # libxposed 101 入口
│   └── xp/                  # Hook 门面与双引擎
└── ui/
    ├── design/Hx.kt         # 设计系统（miuix 官方组件的封装）
    ├── AppRoot.kt           # 路由与设置页
    ├── SubScreens.kt        # 各功能页
    └── wear/                # 手表适配版与 AI 风格
```

---

## 开源致谢

本项目使用了以下开源项目与工具：

**界面与运行时**：miuix for Compose、Jetpack Compose、AndroidX Activity / Lifecycle、Material Icons Extended、Kotlin Standard Library、kotlinx-coroutines

**Hook 与模块框架**：YukiHookAPI、Xposed API 82、libxposed API 101、Vector

**编译与构建工具链**：Gradle、Android Gradle Plugin、Kotlin / Compose Compiler、KSP、R8 / D8、AAPT2 / apksigner、OpenJDK 21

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
