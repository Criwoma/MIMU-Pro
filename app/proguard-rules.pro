# ============================================================================
#  MIMU Pro 混淆/R8 规则
#
#  ★ 为什么必须开 R8：
#    这个 APK 同时是「普通应用」和「Xposed 模块」。LSPosed 在每个被注入的
#    进程里都要先把模块的 dex 挂成一个 PathClassLoader 才会回调 onHook ——
#    实测未混淆时 dex 有 42MB（Compose + material-icons-extended 的全量图标），
#    每一步都要 5~8 秒。开机高峰期加上系统忙，AMS 的进程启动硬超时是 10 秒，
#    桌面/设置进程就会「failed to attach → start timeout」，
#    整机卡在开机动画（第二屏），用户看到的就是「系统卡死」。
#    R8 把没用的 Compose/图标代码全部删掉后，加载时间成倍下降。
#
#  ★ 别删下面任何一条 keep：模块入口是靠 assets/xposed_init 里的**类名字符串**
#    反射加载的，混淆掉就再也装不上 hook（历史事故：装包后完全没生效）。
# ============================================================================

# ── Xposed 入口：assets/xposed_init 里写的是 com.mimu.ui.pro.hook.HookEntry_YukiHookXposedInit
-keep class com.mimu.ui.pro.hook.** { *; }

# ── YukiHookAPI 内部大量反射（配置、入口装载、日志），整包保留
-keep class com.highcapable.yukihookapi.** { *; }

# ── Xposed API 由 LSPosed 在运行时提供（compileOnly），R8 分析时看不到实现
-dontwarn de.robv.android.xposed.**
-keep class de.robv.android.xposed.** { *; }

# ── libxposed API 101（现代入口）。compileOnly，运行时由 LSPosed 2.x 提供
-dontwarn io.github.libxposed.**
-keep class io.github.libxposed.api.** { *; }
# 入口类名写在 META-INF/xposed/java_init.list 里，靠反射加载；
# 混淆时 R8 必须同步改写这个文件，否则框架找不到入口。
-adaptresourcefilecontents META-INF/xposed/java_init.list
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>(...);
}
# 双保险：入口与 xp 包整体保留（Hook 回调大量按类名反射）
-keep class com.mimu.ui.pro.hook.MimuXposedModule { *; }
-keep class com.mimu.ui.pro.hook.xp.** { *; }

# ── 宿主 ROM 的类（newsettings.* 等）不在我们包里，按字符串找，别警告
-dontwarn com.android.internal.**

# ── 通用元信息：泛型签名/注解保留，避免反射取字段类型失败
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses

# ── 系统组件由 Manifest 声明，AGP 会自动 keep；这里再兜一层
-keep class com.mimu.ui.pro.core.BootFix { *; }
-keep class com.mimu.ui.pro.core.SidebarService { *; }
# ── 灵动岛配置：常量字符串被 SystemUI 侧按属性名读取，别让 R8 改掉/内联掉
-keep class com.mimu.ui.pro.core.IslandCfg { *; }
-keep class com.mimu.ui.pro.core.IslandCfg$Style { *; }
# ── 无障碍守护：属性名 / 落盘路径被 system_server 侧按字符串读取
-keep class com.mimu.ui.pro.core.A11yCfg { *; }
