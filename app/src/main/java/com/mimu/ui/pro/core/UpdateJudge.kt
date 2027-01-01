package com.mimu.ui.pro.core

/**
 * UpdateJudge —— 应用更新判断器（2026-12-31）。
 *
 * 更新判定不再只看 versionName，也不再只看 versionCode，而是两者一起比较：
 *   1. 先比较 versionName（沿用 [Version] 的规则：数字段按数值、正式版 > Beta）；
 *   2. versionName 完全相同，再比较内部版本号 versionCode，只有远端更大才算更新。
 *
 * 例如：
 *   本机 3.1.2 (43) → 远端 3.2.0 (44)：版本名更高，更新；
 *   本机 3.1.2 (43) → 远端 3.1.2 (44)：版本名相同但内部版本号更高，更新；
 *   本机 3.1.2 (43) → 远端 3.1.2 (43)：完全相同，不更新；
 *   本机 3.2.0 (44) → 远端 3.2.0 (43)：内部版本号更低，不更新。
 */
object UpdateJudge {

    /** 远端是否比本机更新。remoteCode 为 null / 0 时只按 versionName 判定。 */
    fun isNewer(
        localName: String,
        localCode: Int,
        remoteName: String,
        remoteCode: Int?
    ): Boolean {
        val remote = remoteCode ?: 0
        val nameCmp = Version.compare(remoteName, localName)
        if (nameCmp != 0) return nameCmp > 0
        return remote > localCode
    }

    /** 比较结果：>0 远端更新，<0 本机更新，0 完全相同。 */
    fun compare(
        localName: String,
        localCode: Int,
        remoteName: String,
        remoteCode: Int?
    ): Int {
        val nameCmp = Version.compare(remoteName, localName)
        if (nameCmp != 0) return nameCmp
        return (remoteCode ?: 0).compareTo(localCode)
    }

    /**
     * 是否应提示更新：版本名+内部版本号判定更新，或版本名不一致但远端内部版本号更高。
     * 后者覆盖 Beta/正式同一核心版本的改名发布（例如 3.2.0 → Beta3.2.0 且 versionCode 更高）。
     */
    fun isUpdateAvailable(
        localName: String,
        localCode: Int,
        remoteName: String,
        remoteCode: Int?
    ): Boolean = isNewer(localName, localCode, remoteName, remoteCode) ||
        isNameMismatchWithNewerCode(localName, localCode, remoteName, remoteCode)

    /** 版本名不同、但远端内部版本号更高（需要弹出「版本不匹配但内部版本更高」更新确认）。 */
    fun isNameMismatchWithNewerCode(
        localName: String,
        localCode: Int,
        remoteName: String,
        remoteCode: Int?
    ): Boolean = Version.compare(remoteName, localName) != 0 && (remoteCode ?: 0) > localCode

    private val CODE_PATTERNS = listOf(
        // 当前 GitHub Release 正文格式：## 3.1.2 (versionCode 43)
        Regex("""(?i)\bversionCode\s*[:=#\-]?\s*(\d{1,9})"""),
        // 中文写法：内部版本号 44 / 内部版本号：44
        Regex("""内部版本号\s*[：:=#\-]?\s*(\d{1,9})"""),
        // 其他常见写法：vc44 / build 44
        Regex("""(?i)\b(?:vc|build)\s*[：:=#\-]?\s*(\d{1,9})""")
    )

    /**
     * 从 Release 的 tag / 名称 / 正文里提取内部版本号。
     * 找不到返回 null（此时更新判断退化为只比较 versionName）。
     */
    fun parseReleaseVersionCode(tag: String, name: String, body: String): Int? {
        for (src in listOf(body, name, tag)) {
            if (src.isBlank()) continue
            for (p in CODE_PATTERNS) {
                val v = p.find(src)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (v != null && v > 0) return v
            }
        }
        // 兼容 tag 形如 3.2.0+44
        Regex("""\+(\d{1,9})(?:$|[^\d])""").find(tag)?.groupValues?.getOrNull(1)
            ?.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        return null
    }
}
