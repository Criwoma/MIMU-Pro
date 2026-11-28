package com.mimu.ui.pro.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mimu.ui.pro.MainActivity
import kotlinx.coroutines.delay
import kotlin.math.sqrt
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * MoodScreen —— 「情绪测量」。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  它到底在测什么（先把话说清楚，免得数字被误读）
 * ══════════════════════════════════════════════════════════════════════
 *  真正被测量的是 **HRV（心率变异性）**，情绪只是它的一个通俗解释：
 *
 *    心情放松 → 副交感神经活跃 → 逐跳间隔（RRI）起伏大 → RMSSD 高
 *    紧张/疲劳 → 交感神经占优     → 心跳间隔很规整     → RMSSD 低
 *
 *  所以这里给的是 **平均心率 + RMSSD + 一个压力指数**，不是"你现在开心吗"。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  ★ 必须诚实说的硬件限制（这台表上尤其重要）
 * ══════════════════════════════════════════════════════════════════════
 *  手表的心率传感器是 bd1820，注册类型是标准 `TYPE_HEART_RATE`（21），
 *  它上报的是 **bpm**（每分钟多少次），不是逐跳的 RRI。
 *
 *  这里的 RRI 是**用相邻事件的 timestamp 差值推出来的**。这带来两个后果：
 *
 *   ① 如果厂商按 1Hz 固定上报，差值就恒等于 1000ms，RMSSD 会接近 0 ——
 *      算出来的"压力"是假的。所以下面有一道**数据质量闸门**：
 *      相邻间隔的标准差 < 8ms 时直接判为"该传感器不提供逐跳数据"，
 *      只显示心率，不给压力分数。宁可说测不了，也不给一个编的数字。
 *
 *   ② 即使能拿到逐跳数据，消费级 PPG 的抖动也在 ±10~30ms，
 *      会污染 RMSSD 里最敏感的那部分。所以结果标注为**参考值**。
 *
 *  真正的 RRI 通道是厂商私有传感器（type 65603），本机没有 —— 这是硬件差异，
 *  不是权限或代码能解决的。
 */
@Composable
fun MoodScreen(a: MainActivity) {
    val c = MiuixTheme.colorScheme
    val ctx = LocalContext.current

    // 0 = 未开始 / 1 = 测量中 / 2 = 完成
    var phase by remember { mutableStateOf(0) }
    var granted by remember {
        mutableStateOf(
            ctx.checkSelfPermission(Manifest.permission.BODY_SENSORS) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    var bpm by remember { mutableStateOf(0) }
    var err by remember { mutableStateOf("") }
    var left by remember { mutableStateOf(MEASURE_SECONDS) }
    var result by remember { mutableStateOf<MoodResult?>(null) }

    // 采到的 RRI（毫秒）。用 StateList 是为了让界面能实时显示"已采集多少拍"
    val rr = remember { mutableStateListOf<Long>() }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        granted = ok
        if (!ok) err = "没有身体传感器权限，读不到心率。请到系统设置里手动授予。"
    }

    fun start() {
        err = ""
        result = null
        rr.clear()
        bpm = 0
        left = MEASURE_SECONDS
        phase = 1
    }

    fun stop() {
        phase = 2
        result = analyze(rr.toList(), bpm)
    }

    // 传感器监听：只在测量中挂上，退出/结束时一定摘掉
    DisposableEffect(phase) {
        if (phase != 1) return@DisposableEffect onDispose { }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_HEART_RATE)
        if (sm == null || sensor == null) {
            err = "这台设备没有标准心率传感器（TYPE_HEART_RATE）。"
            phase = 0
            return@DisposableEffect onDispose { }
        }

        var lastTs = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val v = e.values.firstOrNull() ?: return
                if (v > 0) bpm = v.toInt()
                // timestamp 单位是纳秒，换算成毫秒
                val ts = e.timestamp
                if (lastTs > 0L) {
                    val d = (ts - lastTs) / 1_000_000L
                    // 300ms~2000ms 对应 30~200 bpm，超出范围的差值基本都是漏跳/多跳
                    if (d in 300L..2000L) {
                        rr.add(d)
                        // 采够 40 拍就够算 RMSSD 了，不用死等满 60 秒
                        if (rr.size >= NEED_BEATS) stop()
                    }
                }
                lastTs = ts
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }

        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        onDispose { sm.unregisterListener(listener) }
    }

    // 倒计时。不写成 while(true)，用 LaunchedEffect 的 key 控制生命周期
    LaunchedEffect(phase) {
        if (phase != 1) return@LaunchedEffect
        while (left > 0 && phase == 1) {
            delay(1_000)
            left -= 1
        }
        if (phase == 1) stop()
    }

    PageShell {
        InfoCard(
            "测的是 HRV（心率变异性），不是「你现在开不开心」。\n" +
                    "放松时逐跳间隔起伏大 → RMSSD 高；紧张时很规整 → RMSSD 低。\n" +
                    "全程 ${MEASURE_SECONDS} 秒，采满 ${NEED_BEATS} 拍会提前结束。"
        )

        // ── 权限 ──
        if (!granted) {
            SectionTitle("需要权限")
            Card(Modifier.fillMaxWidth()) {
                BasicText(
                    text = "读取心率需要「身体传感器」权限。\n这是系统级危险权限，只能由你手动授予。",
                    modifier = Modifier.padding(14.dp),
                    style = TextStyle(
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        color = c.onSurfaceVariantSummary
                    )
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { launcher.launch(Manifest.permission.BODY_SENSORS) },
                modifier = Modifier.fillMaxWidth()
            ) {
                BasicText("授予权限")
            }
        } else {
            // ── 实时心率 ──
            SectionTitle("测量")
            Card(Modifier.fillMaxWidth()) {
                androidx.compose.foundation.layout.Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                ) {
                    BasicText(
                        text = if (bpm > 0) "$bpm" else "--",
                        style = TextStyle(
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Light,
                            color = c.primary
                        )
                    )
                    BasicText(
                        text = "bpm",
                        style = TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                    )
                    Spacer(Modifier.height(8.dp))
                    BasicText(
                        text = when (phase) {
                            1 -> "已采集 ${rr.size}/$NEED_BEATS 拍 · 剩余 ${left}s"
                            2 -> "测量结束"
                            else -> "把手指按住表背，然后开始"
                        },
                        style = TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    when (phase) {
                        1 -> stop()          // 中途结束也算结果
                        else -> start()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                BasicText(
                    when (phase) {
                        1 -> "结束并查看结果"
                        else -> "开始测量"
                    }
                )
            }
        }

        if (err.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = err,
                style = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, color = c.error)
            )
        }

        // ── 结果 ──
        result?.let { r ->
            Spacer(Modifier.height(14.dp))
            SectionTitle("结果")
            Card(Modifier.fillMaxWidth()) {
                androidx.compose.foundation.layout.Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                ) {
                    // ★ 结论先给：一眼能看懂"我现在什么状态"，不用去解读 RMSSD
                    BasicText(
                        text = r.emotion,
                        style = TextStyle(
                            fontSize = 28.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (r.trustworthy) c.primary else c.onSurfaceVariantSummary
                        )
                    )
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        text = r.advice,
                        style = TextStyle(
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = c.onSurfaceVariantSummary
                        )
                    )

                    if (r.trustworthy) {
                        Spacer(Modifier.height(12.dp))
                        HxDivider()
                        Spacer(Modifier.height(10.dp))
                        // 依据放下面，愿意看的人能核对，不愿意看的看到上面一行就够了
                        RowKV("平均心率", "${r.avgBpm} bpm")
                        RowKV("采集拍数", "${r.beats} 拍")
                        RowKV("RMSSD", "%.1f ms".format(r.rmssd))
                        RowKV("压力指数", "${r.stress}")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            BasicText(
                text = r.note,
                style = TextStyle(
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = c.onSurfaceVariantSummary
                )
            )
        }

        Spacer(Modifier.height(14.dp))
    }
}

// =====================================================================
//  计算
// =====================================================================

private const val MEASURE_SECONDS = 60
private const val NEED_BEATS = 40

/** 一次测量的结果。trustworthy=false 时只显示心率，不给压力分。 */
private data class MoodResult(
    val avgBpm: Int,
    val beats: Int,
    val rmssd: Double,
    val stress: Int,
    val trustworthy: Boolean,
    val note: String,
    /**
     * ★ 2026-11-21 用户要求：**直接给情绪结论**，不要让用户自己看 RMSSD 猜。
     *   这里给出的是人话（放松 / 平静 / 略紧 / 紧张），
     *   RMSSD 只是背后的依据，摆在下面当参考。
     */
    val emotion: String,
    /** 一句可执行建议，跟着情绪一起给。 */
    val advice: String
)

/**
 * 把原始 RRI 序列变成结果。
 *
 * 三道处理缺一不可：
 *   ① 中值滤波（窗口 5）—— PPG 常见单点毛刺，直接算 RMSSD 会把方差撑大；
 *   ② 数据质量闸门 —— 间隔标准差太小说明传感器根本不提供逐跳数据；
 *   ③ RMSSD 用**差分平方均值再开方**，不是普通标准差（这是 HRV 的标准定义）。
 */
private fun analyze(raw: List<Long>, lastBpm: Int): MoodResult {
    if (raw.size < 6) {
        return MoodResult(
            avgBpm = lastBpm,
            beats = raw.size,
            rmssd = 0.0,
            stress = 0,
            trustworthy = false,
            note = "只采到 ${raw.size} 拍，不足以计算 HRV。至少需要 6 拍，" +
                    "建议保持手指稳定、再多测一会儿。",
            emotion = "数据不够",
            advice = "把手指轻压在表背，别用力、别移动，重新测一次。"
        )
    }

    val filt = medianFilter(raw, 2)

    // 平均心率：由 RRI 反推比读 bpm 更准（bpm 是 1Hz 刷新的整数）
    val avgRri = filt.average()
    val avgBpm = if (avgRri > 0) (60_000 / avgRri).toInt() else lastBpm

    // 数据质量闸门
    val mean = avgRri
    val sd = sqrt(filt.sumOf { (it - mean) * (it - mean) } / filt.size)
    if (sd < 8.0) {
        return MoodResult(
            avgBpm = avgBpm,
            beats = filt.size,
            rmssd = 0.0,
            stress = 0,
            trustworthy = false,
            note = "这台手表的心率传感器只上报 bpm，不提供逐跳间隔（相邻间隔标准差仅 " +
                    "%.1f ms）。HRV 需要逐跳数据，因此这里不给情绪结论 —— 心率是真实的，" +
                    "但情绪值算出来会是编的。".format(sd),
            emotion = "无法判定",
            advice = "换一台支持逐跳心率（RRI）的设备，或在系统设置里确认心率传感器可用。"
        )
    }

    // RMSSD = sqrt( mean( ΔRR² ) )
    var sum = 0.0
    for (i in 1 until filt.size) {
        val d = (filt[i] - filt[i - 1]).toDouble()
        sum += d * d
    }
    val rmssd = sqrt(sum / (filt.size - 1))

    // 压力指数：RMSSD 10ms→100（很紧张），70ms→约 4（很放松）
    val stress = (100 - (rmssd - 10) * 1.6).coerceIn(0.0, 100.0).toInt()

    return MoodResult(
        avgBpm = avgBpm,
        beats = filt.size,
        rmssd = rmssd,
        stress = stress,
        trustworthy = true,
        note = "参考值。消费级 PPG 的逐跳抖动约 ±10~30ms，会放大 RMSSD 的波动；" +
                "看趋势比看单次数值更有意义。",
        emotion = moodOf(stress).first,
        advice = moodOf(stress).second
    )
}

/** 中值滤波：窗口半径 r，窗口大小 2r+1。 */
private fun medianFilter(v: List<Long>, r: Int): List<Long> = v.mapIndexed { i, _ ->
    val from = (i - r).coerceAtLeast(0)
    val to = (i + r + 1).coerceAtMost(v.size)
    val w = v.subList(from, to).sorted()
    w[w.size / 2]
}

/**
 * 压力指数 → (情绪结论, 建议)。
 *
 * ★ 用户要求「直接显示情绪」：所以这里返回的是**人话**，不是指标名。
 *   阈值是按 RMSSD 常见区间划的，实际用下来偏保守 —— 宁可说「略紧」，
 *   也不要轻易给「紧张」，避免把一个正常的波动说得像病。
 */
private fun moodOf(s: Int): Pair<String, String> = when {
    s >= 80 -> "紧张" to "做几次深呼吸（4 秒吸、6 秒呼），或者站起来走两分钟。"
    s >= 60 -> "略紧" to "停一下手头的事，把注意力放回呼吸上，几十秒就能回落。"
    s >= 40 -> "平静" to "状态平稳，适合做需要专注的事。"
    s >= 20 -> "放松" to "身体在恢复状态，适合散步或轻活动。"
    else -> "很放松" to "副交感神经占优，适合睡前或冥想。"
}

@Composable
private fun RowKV(k: String, v: String) {
    val c = MiuixTheme.colorScheme
    androidx.compose.foundation.layout.Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
    ) {
        BasicText(
            text = k,
            modifier = Modifier.weight(1f),
            style = TextStyle(fontSize = 12.5.sp, color = c.onSurface)
        )
        BasicText(
            text = v,
            style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = c.primary)
        )
    }
}
