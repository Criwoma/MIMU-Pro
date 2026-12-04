package com.mimu.ui.pro.core

/**
 * MotionSpec —— 动效常量的唯一来源（纯 Kotlin，无 Android / Compose 依赖）。
 *
 * 为什么放在 core：Hook 代码跑在 SystemUI / 其它 App 进程里，不能为了拿一个时长
 * 去初始化 Compose；Compose 侧再从这里构造 CubicBezierEasing / spring。
 *
 * Apple 风门禁：
 *   · UI 动效一律 < 300ms；超过需要理由（本项目没有）。
 *   · 进场/退场 ease-out，屏上变形 ease-in-out；绝不用 ease-in。
 *   · 绝不 scale(0)：从 scale(0.95~0.98) + opacity 起步。
 *   · 只动 transform / opacity。
 */
object MotionSpec {

    // 时长（ms）
    const val PRESS_MS = 120L        // 按下反馈
    const val HINT_MS = 180L         // 小提示 / 圆点 / 滑块
    const val STANDARD_MS = 220L     // 标准进出场
    const val SHEET_MS = 280L        // 面板 / 抽屉
    const val FADE_MS = 200L         // 交叉淡入
    const val REDUCED_MS = 180L      // 减少动态效果时的短交叉淡入

    // 形变
    const val PRESS_SCALE = 0.97f
    const val ENTER_SCALE = 0.96f
    const val EXIT_SCALE = 0.98f
    /** 页面转场的横向位移比例（容器宽），两套界面共用。 */
    const val PAGE_SLIDE_FRACTION = 0.16f

    // 节奏同源：启动层、三环加载器、导航都从这几个基准推导

    /**
     * @deprecated 旧版写死 1.1 秒的加载延时，已由 LaunchGate 的
     * 「最短 LOADER_MIN_MS / 最长 anim_ms」取代。保留常量只是为了别处引用不炸。
     */
    @Deprecated("Use LOADER_MIN_MS / LOADER_CAP_MS")
    const val BOOT_LOADER_DELAY_MS = 1_100L

    // ── 启动加载态（LaunchGate + WatchRings）──
    /**
     * 三环一次填满的时长。有终点，使用者能预期它什么时候结束。
     *
     * ★ 2026-11-21 反馈「第一屏加载动画没了」，根因就在这里：
     *   上一轮把它压到 520ms，配上 260ms 的预热，整段只有 780ms ——
     *   三环还没转到第二圈就消失了，读起来像「根本没有动画」。
     *   调回 620ms：一圈半能看清，又不至于让人等。
     */
    const val LOADER_RING_MS = 380L
    /** 最短停留：低于这个数，使用者只看到"闪一下"，反而更差。 */
    const val LOADER_MIN_MS = 240L
    /**
     * 默认上限：预热卡住也不会挡超过这么久（设置里可调 300–2000）。
     *
     * ★ 900 → 1200：预热 420 + 填充 620 ≈ 1040ms，原来的 900 会把尾巴切掉。
     *   上限的作用是「兜底防卡死」，不该比正常时长还短。
     */
    const val LOADER_CAP_MS = 800L
    /** 上限的允许范围。 */
    const val LOADER_MAX_MS = 2_000L

    /**
     * 预热的最长耗时。
     *
     * ★ 真机教训（8541E / 0.77GHz 节能档）：预热读 sysfs 本身是毫秒级，
     *   但**首次**切到 Dispatchers.IO、读 SharedPreferences、建线程池，
     *   实测要 ~750ms。以前预热上限写的是 `cap - 200`（700ms），
     *   结果预热一卡就把整个预算吃光，ring 又被 `coerceAtLeast(220)` 强行
     *   补了 220ms，最终打出 `gate done in 975ms` —— **超了 cap=900**。
     *   预热只是"顺带帮首页一把"，给它 260ms 到这就够了；
     *   超时就直接放行，剩下的活首页自己的 IO 协程会补上。
     */
    const val LOADER_WARM_MS = 260L

    /**
     * 环形动画的最小有效时长。
     *
     * 预算（cap - 已用）低于这个值时不再放动画，直接把环画满 ——
     * 一段只剩 100ms 的填充看不出"从 0 到满"，只会像抖了一下。
     * 硬上限优先于动画完整性。
     */
    const val LOADER_RING_MIN_MS = 240L

    const val RING_LOOP_MS = 900
    const val RING_STAGGER_MS = 220
    // ★ 2026-11-28：2 秒改 1 秒。反馈「性能选择没有实时更新」——
    //   实际上是 2 秒才跳一次，看着像不动。1 秒一次读几个字节，功耗可忽略。
    const val UI_HEARTBEAT_MS = 1_000L

    // 强 ease-out：cubic-bezier(0.23, 1, 0.32, 1)
    const val EASE_OUT_X1 = 0.23f
    const val EASE_OUT_Y1 = 1f
    const val EASE_OUT_X2 = 0.32f
    const val EASE_OUT_Y2 = 1f

    // 强 ease-in-out：cubic-bezier(0.77, 0, 0.175, 1)
    const val EASE_INOUT_X1 = 0.77f
    const val EASE_INOUT_Y1 = 0f
    const val EASE_INOUT_X2 = 0.175f
    const val EASE_INOUT_Y2 = 1f

    /** 抽屉/面板的响应参数（Apple damping 0.8 / response 0.3 的近似）。 */
    const val SPRING_DAMPING_DRAWER = 0.80f
    const val SPRING_DAMPING_STILL = 1.00f
    const val SPRING_STIFFNESS = 420f

    /**
     * 列表卡片「走近时浮起」的弹簧（2026-12-04 收口）。
     *
     * ★ 原来这组参数直接硬编码在 AppRoot 的 animateFloatAsState 里，
     *   属于绕过 token 的散装动效。搬到这里之后，AI 版与 MIMUX 用同一组手感。
     *   damping 0.86 = 略欠阻尼，收尾会微微一顿（"像真的浮起来"）；
     *   stiffness 用 VeryLow（50）—— 刚度低才慢，快了就变成"啪"地一下。
     */
    const val SPRING_CARD_DAMPING = 0.86f
    const val SPRING_CARD_STIFFNESS = 50f
}
