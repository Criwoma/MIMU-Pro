package com.mimu.ui.pro.core

/**
 * Version —— 版本号比较器（2026-11-29 独立成一个程序）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么单独抽出来
 * ══════════════════════════════════════════════════════════════════════
 *  用户原话：「接入一个程序，从第一位开始识别，Beta 小于正式版；
 *            第二位就比数字，一直比数字。但 2.10 和 2.1 别算错 —— 10 比 1 大。」
 *
 *  之前 UpdateChecker 里的比较是"能用就行"的实现，有两个坑：
 *    ① `Beta2.1` 被解析成 [1]（"Beta2" 这一段 toIntOrNull 失败被丢掉）；
 *    ② 只看数字段，不看"谁带 beta 前缀"，于是 Beta2.2 和 2.2 分不出大小。
 *
 *  现在按「语义化版本(SemVer)」的规则重写，规则只有四条：
 *    1. **先比数字段**：从头开始一位一位比，**按数值比**（10 > 9，不是按字符比）。
 *       缺的位当 0（2.1 == 2.1.0）。
 *    2. 数字段全一样时：**不带预发布标记的更大**
 *       （2.2 正式版 > Beta2.2 / 2.2-beta）。
 *    3. 两个都带预发布标记时，逐段比标记：
 *       纯数字段按数值、字母段按字典序，数字段 < 字母段（SemVer 规定）。
 *    4. 标记段全都相同则视为相等。
 *
 *  典型结果（也是这套规则的验收用例）：
 *    Beta2.1  <  Beta2.2      （数字 1 < 2）
 *    Beta2.2  <  Beta2.10     （**10 > 2，按数值**，不是按字符串）
 *    Beta2.10 <  Beta2.11
 *    2.1      <  2.10
 *    Beta2.2  <  2.2          （Beta 小于正式版）
 *    2.2-beta <  2.2
 *    1.0-alpha < 1.0-alpha.1  （段数少的小）
 *    v1.0-beta1 < 1.0.1
 */
object Version {

    /**
     * 解析后的版本：[nums] 是数字段，[pre] 是预发布标记段（空 = 正式版）。
     * 例：Beta2.10 → nums=[2,10], pre=["beta"]
     *     2.2-beta → nums=[2,2],  pre=["beta"]
     *     1.0.0-alpha.1 → nums=[1,0,0], pre=["alpha","1"]
     */
    data class Ver(val nums: List<Int>, val pre: List<String>)

    private val TAG_PREFIX = Regex("^(alpha|beta|rc|pre|preview|dev|snapshot|canary|nightly)", RegexOption.IGNORE_CASE)

    /**
     * 解析。
     *
     * ★ 关键点：**不能把字母段直接丢掉**。`Beta2.10` 里的 "Beta" 一旦被丢，
     *   它就变成"2.10 正式版"，会比真正的正式版 2.10 还大 —— 这正是老实现的毛病。
     */
    fun parse(raw: String): Ver {
        var s = (raw ?: "").trim()
        // 允许 v1.0 / V1.0 / release-1.0 这类前缀
        s = s.replace(Regex("^[vV]"), "")
        s = s.replace(Regex("^(release|rel)[-_]?", RegexOption.IGNORE_CASE), "")

        val pre = ArrayList<String>()
        // 开头的字母前缀（Beta / alpha / rc …）就是预发布标记
        val m = TAG_PREFIX.find(s)
        if (m != null) {
            pre.add(m.value.lowercase())
            s = s.substring(m.range.last + 1)
        }
        // 去掉紧跟着的分隔符：Beta-2 / Beta 2 / Beta2
        s = s.trimStart('-', '_', '.', ' ', '+')

        // 主版本 + 可能存在的 -beta 后缀
        var core = s
        var tail = ""
        val cut = s.indexOfFirst { it == '-' || it == '+' || it == '_' }
        if (cut >= 0) {
            core = s.substring(0, cut)
            tail = s.substring(cut + 1)
        }

        val nums = ArrayList<Int>()
        core.split('.').forEach { part ->
            // "2a" / "3b1" 这种：数字部分进 nums，剩下的字母进 pre
            val digits = part.takeWhile { it.isDigit() }
            val rest = part.dropWhile { it.isDigit() }
            if (digits.isNotEmpty()) nums.add(digits.toIntOrNull() ?: 0)
            if (rest.isNotEmpty()) rest.split('.', '-', '_')
                .filter { it.isNotBlank() }
                .forEach { pre.add(it.lowercase()) }
        }
        if (tail.isNotBlank()) {
            tail.split('.', '-', '_')
                .filter { it.isNotBlank() }
                .forEach { pre.add(it.lowercase()) }
        }
        return Ver(nums, pre)
    }

    /**
     * 比较：返回 >0 表示 [a] 更新，<0 表示 [b] 更新，0 表示相等。
     */
    fun compare(a: String, b: String): Int {
        val x = parse(a)
        val y = parse(b)

        // ① 数字段：逐位按数值比，缺位当 0
        val n = maxOf(x.nums.size, y.nums.size)
        for (i in 0 until n) {
            val p = x.nums.getOrElse(i) { 0 }
            val q = y.nums.getOrElse(i) { 0 }
            if (p != q) return if (p > q) 1 else -1
        }

        // ② 数字段相同：正式版 > 预发布
        if (x.pre.isEmpty() && y.pre.isNotEmpty()) return 1
        if (x.pre.isNotEmpty() && y.pre.isEmpty()) return -1
        if (x.pre.isEmpty() && y.pre.isEmpty()) return 0

        // ③ 都带预发布标记：逐段比
        val m = maxOf(x.pre.size, y.pre.size)
        for (i in 0 until m) {
            // 段数少的一方更小：1.0-alpha < 1.0-alpha.1
            if (i >= x.pre.size) return -1
            if (i >= y.pre.size) return 1
            val p = x.pre[i]
            val q = y.pre[i]
            val pn = p.toIntOrNull()
            val qn = q.toIntOrNull()
            when {
                // 纯数字段按数值
                pn != null && qn != null -> if (pn != qn) return if (pn > qn) 1 else -1
                // 数字段 < 字母段（SemVer：1.0-alpha.1 < 1.0-alpha.beta）
                pn != null && qn == null -> return -1
                pn == null && qn != null -> return 1
                // 都是字母：字典序
                else -> {
                    val c = p.compareTo(q)
                    if (c != 0) return if (c > 0) 1 else -1
                }
            }
        }
        return 0
    }

    /** 远端 [remote] 是否比当前 [current] 更新。 */
    fun isNewer(current: String, remote: String): Boolean = compare(remote, current) > 0

    /** 从一堆版本号里挑出最大的（空列表返回 null）。 */
    fun greatest(all: List<String>): String? {
        var best: String? = null
        all.forEach { v ->
            if (best == null || isNewer(best!!, v)) best = v
        }
        return best
    }
}
