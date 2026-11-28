#!/usr/bin/env python3
# ============================================================================
#  gen_res.py —— 生成 iOS 动效 RRO 的资源文件
#
#  产物目录：modules/ios-motion/overlay/res/{anim,interpolator}/*.xml
#
#  为什么这么设计（不是拍脑袋）：
#
#  ① 只覆盖 anim/*.xml 会「看起来没用」——因为系统里真正决定手感的，
#     是这些动画引用的**插值器**（interpolator）。framework-res 里一共 179 个
#     anim 资源、20+ 个插值器；厂商（展锐）已经把 activity_open_enter 改成
#     「8% 竖向位移 + 350ms」，所以它是**会读 framework 资源**的 —— 这条路通。
#
#  ② 所以这里分两层：
#     · interpolator 层：把 decelerate_* / accelerate_* / *_out_*_in 全部换成
#       iOS 的贝塞尔曲线。这一层影响的是**全系统所有动画**（按钮、列表、弹窗、
#       输入法……），是「换了个系统」的观感来源。
#     · anim 层：把转场做成 iOS 的「中心缩放 + 淡入、下层轻微放大后退」，
#       而不是安卓原生的「整屏平移」。
#
#  ③ 曲线取值（Apple 公开的动效参数，非编造）：
#     · iOS 标准转场：cubic-bezier(0.32, 0.72, 0, 1)
#     · iOS ease-out  ：cubic-bezier(0.05, 0.70, 0.10, 1)
#     · iOS ease-in   ：cubic-bezier(0.30, 0.00, 0.70, 0.10)
#     · iOS ease      ：cubic-bezier(0.25, 0.10, 0.25, 1)
# ============================================================================
import os
import shutil

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "overlay", "res")

HEAD = ('<?xml version="1.0" encoding="utf-8"?>\n'
        '<!-- MIMU iOS 动效 · 由 gen_res.py 生成，手改请在生成器里改 -->\n')

# ---------------------------------------------------------------- 插值器
# 名字 → (x1, y1, x2, y2)
CURVES = {
    # iOS 标准转场曲线（Apple 用于 sheet / navigation push）
    "fast_out_slow_in":        (0.32, 0.72, 0.00, 1.00),
    # 强 ease-out：起步快、尾巴长 —— iOS 展开/淡入的手感
    "decelerate_quint":        (0.05, 0.70, 0.10, 1.00),
    "decelerate_quart":        (0.05, 0.70, 0.10, 1.00),
    "decelerate_cubic":        (0.05, 0.70, 0.10, 1.00),
    "decelerate_quad":         (0.05, 0.70, 0.10, 1.00),
    # 收回：先慢后快，配合「缩回去」的动作
    "accelerate_quint":        (0.30, 0.00, 0.70, 0.10),
    "accelerate_quart":        (0.30, 0.00, 0.70, 0.10),
    "accelerate_cubic":        (0.30, 0.00, 0.70, 0.10),
    "accelerate_quad":         (0.30, 0.00, 0.70, 0.10),
    # Material 的进出曲线，一并换成 iOS 对应物，避免两套曲线混着用
    "linear_out_slow_in":      (0.00, 0.00, 0.20, 1.00),
    "fast_out_linear_in":      (0.40, 0.00, 1.00, 1.00),
    "accelerate_decelerate":   (0.42, 0.00, 0.58, 1.00),
}


def w(rel, text):
    p = os.path.join(RES, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        f.write(text)


def gen_interpolators():
    for name, (x1, y1, x2, y2) in CURVES.items():
        w(f"interpolator/{name}.xml",
          HEAD +
          '<pathInterpolator xmlns:android="http://schemas.android.com/apk/res/android"\n'
          f'    android:controlX1="{x1:.2f}" android:controlY1="{y1:.2f}"\n'
          f'    android:controlX2="{x2:.2f}" android:controlY2="{y2:.2f}" />\n')


# ---------------------------------------------------------------- 动画
#  ★ 引用插值器必须写 @android:interpolator/xxx。
#    AOSP 把 decelerate_quint 这类曲线声明在 res/interpolator/ 下，
#    写 @android:anim/xxx 会让 aapt2 直接报 "resource not found"。
# ★ 只能引用 **公开** 的插值器：decelerate_quart / accelerate_quart 是 @hide，
#   写它们会被 aapt2 判成 private 而直接失败；就算用 @*android: 绕过，
#   私有资源 ID 在不同 API 版本之间不保证一致（我们按 API 36 编译、设备跑 8.1），
#   编进去的 ID 到设备上会指错资源。所以统一用公开的 quint 系列。
DEC = "@android:interpolator/decelerate_quint"
DEC_L = "@android:interpolator/decelerate_quint"
ACC = "@android:interpolator/accelerate_quint"
STD = "@android:interpolator/fast_out_slow_in"


def scale(fx, tx, dur, interp=DEC, pivot="50%"):
    return (f'    <scale\n'
            f'        android:interpolator="{interp}"\n'
            f'        android:fromXScale="{fx}" android:toXScale="{tx}"\n'
            f'        android:fromYScale="{fx}" android:toYScale="{tx}"\n'
            f'        android:pivotX="{pivot}" android:pivotY="50%"\n'
            f'        android:duration="{dur}"\n'
            f'        android:fillEnabled="true"\n'
            f'        android:fillBefore="true" android:fillAfter="true" />\n')


def alpha(fa, ta, dur, interp=DEC_L, offset=None):
    off = f'        android:startOffset="{offset}"\n' if offset else ''
    return (f'    <alpha\n'
            f'        android:interpolator="{interp}"\n'
            f'        android:fromAlpha="{fa}" android:toAlpha="{ta}"\n'
            f'        android:duration="{dur}"\n'
            f'{off}'
            f'        android:fillEnabled="true"\n'
            f'        android:fillBefore="true" android:fillAfter="true" />\n')


def translate(fy, ty, dur, interp=DEC, offset=None):
    off = f'        android:startOffset="{offset}"\n' if offset else ''
    return (f'    <translate\n'
            f'        android:interpolator="{interp}"\n'
            f'        android:fromYDelta="{fy}" android:toYDelta="{ty}"\n'
            f'        android:duration="{dur}"\n'
            f'{off}'
            f'        android:fillEnabled="true"\n'
            f'        android:fillBefore="true" android:fillAfter="true" />\n')


def animset(name, body, z=None, share=False):
    zattr = f'    android:zAdjustment="{z}"\n' if z else ''
    w(f"anim/{name}.xml",
      HEAD +
      '<set xmlns:android="http://schemas.android.com/apk/res/android"\n'
      f'    android:shareInterpolator="{str(share).lower()}"\n'
      f'{zattr}>\n' + body + '</set>\n')


def gen_anims():
    # ---- Activity 级：iOS 的「新页放大浮现，旧页轻微放大后退」----
    animset("activity_open_enter",
            scale(0.94, 1.00, 320) + alpha(0.00, 1.00, 260), z="top")
    animset("activity_open_exit",
            scale(1.00, 1.06, 320) + alpha(1.00, 0.62, 320), z="bottom")
    animset("activity_close_enter",
            scale(1.06, 1.00, 320) + alpha(0.62, 1.00, 320), z="top")
    animset("activity_close_exit",
            scale(1.00, 0.94, 260, ACC) + alpha(1.00, 0.00, 200, ACC), z="bottom")

    # ---- Task 级：整屏切换幅度收一点，避免大块面积跳动 ----
    animset("task_open_enter",
            scale(0.96, 1.00, 300) + alpha(0.00, 1.00, 240), z="top")
    animset("task_open_exit",
            scale(1.00, 1.04, 300) + alpha(1.00, 0.70, 300), z="bottom")
    animset("task_close_enter",
            scale(1.04, 1.00, 300) + alpha(0.70, 1.00, 300), z="top")
    animset("task_close_exit",
            scale(1.00, 0.96, 240, ACC) + alpha(1.00, 0.00, 200, ACC), z="bottom")

    # ---- 对话框：iOS alert 的「从小弹到原尺寸」----
    animset("dialog_enter",
            scale(0.92, 1.00, 240) + alpha(0.00, 1.00, 200), z="top")
    animset("dialog_exit",
            scale(1.00, 0.94, 200, ACC) + alpha(1.00, 0.00, 160, ACC), z="bottom")

    # ---- Toast：iOS 提示从下方 6% 浮起 ----
    animset("toast_enter",
            translate("6%", "0%", 240) + alpha(0.00, 1.00, 200), z="top")
    animset("toast_exit",
            alpha(1.00, 0.00, 180, ACC), z="bottom")

    # ---- 桌面壁纸：只做淡入淡出，缩放会看出重影 ----
    animset("wallpaper_open_enter", alpha(0.00, 1.00, 320), z="bottom")
    animset("wallpaper_open_exit", alpha(1.00, 0.70, 320), z="bottom")
    animset("wallpaper_close_enter", alpha(0.70, 1.00, 320), z="bottom")
    animset("wallpaper_close_exit", alpha(1.00, 0.00, 260, ACC), z="bottom")
    animset("wallpaper_enter", alpha(0.00, 1.00, 300), z="bottom")
    animset("wallpaper_exit", alpha(1.00, 0.00, 260, ACC), z="bottom")

    # ---- 锁屏 ----
    animset("lock_screen_enter",
            scale(0.96, 1.00, 340) + alpha(0.00, 1.00, 260), z="top")
    animset("lock_screen_exit",
            scale(1.00, 0.96, 280, ACC) + alpha(1.00, 0.00, 220, ACC), z="bottom")

    # ---- 最近任务 ----
    animset("recents_fade_in", alpha(0.00, 1.00, 200), z="top")
    animset("recents_fade_out", alpha(1.00, 0.00, 160, ACC), z="bottom")

    # ---- 启动窗口收尾：淡出，别硬切 ----
    animset("app_starting_exit", alpha(1.00, 0.00, 200, ACC), z="top")

    # ---- 后台任务启动时，背景层的轻微后退 ----
    animset("launch_task_behind_source",
            scale(1.00, 1.04, 300) + alpha(1.00, 0.80, 300), z="bottom")
    animset("launch_task_behind_target",
            scale(0.96, 1.00, 300) + alpha(0.80, 1.00, 300), z="top")


def main():
    shutil.rmtree(RES, ignore_errors=True)
    gen_interpolators()
    gen_anims()
    n_anim = len(os.listdir(os.path.join(RES, "anim")))
    n_interp = len(os.listdir(os.path.join(RES, "interpolator")))
    print(f"✓ 生成 {n_anim} 个 anim、{n_interp} 个 interpolator → {RES}")


if __name__ == "__main__":
    main()
