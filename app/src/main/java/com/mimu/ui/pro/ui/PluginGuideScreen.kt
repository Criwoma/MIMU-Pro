package com.mimu.ui.pro.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * PluginGuideScreen —— 插件开发指南（2026-12-05 新增）。
 *
 * ══════════════════════════════════════════════════════════════════════
 *  为什么要有这一页
 * ══════════════════════════════════════════════════════════════════════
 *  插件中心原来在「插件格式说明」里只丢了一句
 *  「manifest.json 的 actions：settings / prop / shell」。
 *  对一个想写插件的人来说，这句话等于什么都没说：从哪开始、字段叫什么、
 *  存哪儿、怎么打包、能做什么不能做什么，一个都没回答。
 *
 *  这一页是**离线可读的完整说明** —— 手表上不方便开浏览器，
 *  把该讲的讲全，比在 README 里写一大段更管用。
 *  完整版（带更多示例）在仓库 docs/PLUGIN-GUIDE.md。
 *
 *  ★ 维护约定：这里改字段说明时，同步改 docs/PLUGIN-GUIDE.md 与
 *    core/PluginManager.kt 的解析逻辑，三处必须一致。
 */
@Composable
fun PluginGuideScreen(a: Context, onBack: () -> Unit) {
    val c = MiuixTheme.colorScheme
    val ctx = LocalContext.current

    // 代码块：等宽 + 略小字号。手表屏窄，行太长会折得很碎
    val code = TextStyle(
        fontSize = 10.5.sp,
        color = c.onSurface,
        fontFamily = FontFamily.Monospace,
        lineHeight = 15.sp
    )
    val bodyStyle = TextStyle(
        fontSize = 11.5.sp,
        color = c.onSurfaceVariantSummary,
        lineHeight = 17.sp
    )

    Scaffold { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {

            item { SmallTitle("一句话说清") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        text = "插件就是一个 JSON 文件。它只「声明」要做什么，" +
                                "真正的动作由 MIMU Pro 用自己的权限执行 —— " +
                                "所以装插件不需要授权，插件也拿不到额外能力。",
                        modifier = Modifier.padding(14.dp),
                        style = bodyStyle
                    )
                }
            }

            item { SmallTitle("最小可用插件") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        text = "{\n" +
                                "  \"id\": \"screen_on\",\n" +
                                "  \"name\": \"屏幕常亮\",\n" +
                                "  \"version\": \"1.0\",\n" +
                                "  \"summary\": \"看表时不熄屏\",\n" +
                                "  \"actions\": [\n" +
                                "    {\n" +
                                "      \"type\": \"settings\",\n" +
                                "      \"ns\": \"system\",\n" +
                                "      \"key\": \"screen_off_timeout\",\n" +
                                "      \"value\": \"2147483647\"\n" +
                                "    }\n" +
                                "  ]\n" +
                                "}",
                        modifier = Modifier.padding(14.dp),
                        style = code
                    )
                }
            }
            item {
                Text(
                    text = "把这段存成 manifest.json，在插件中心「上传插件」里选中它就能装。",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = bodyStyle
                )
            }

            item { SmallTitle("字段说明") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    GuideRow("id", "唯一标识，只用小写字母、数字、下划线。换 id 等于换一个插件")
                    HorizontalDivider()
                    GuideRow("name", "显示名，插件中心列表里看到的就是它")
                    HorizontalDivider()
                    GuideRow("version", "版本号，建议 1.0 这种格式，目前只用于展示")
                    HorizontalDivider()
                    GuideRow("summary", "一句话说明，显示在名字下面")
                    HorizontalDivider()
                    GuideRow("actions", "要执行的动作数组，可以为空 —— 只声明 screen 也行")
                    HorizontalDivider()
                    GuideRow("screen", "可选。填 App 内已有页面路由名，点插件直接进那一页")
                }
            }

            item { SmallTitle("动作的三种类型") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    GuideRow("settings", "改系统设置项，需要 ns / key / value。最常用也最安全")
                    HorizontalDivider()
                    GuideRow("prop", "改系统属性，需要 key / value，例如 persist.xxx 开头")
                    HorizontalDivider()
                    GuideRow("shell", "执行任意 shell 命令，value 整段就是命令。谨慎使用")
                }
            }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        text = "// settings 等价于\n" +
                                "settings put <ns> <key> <value>\n\n" +
                                "// prop 等价于\n" +
                                "setprop <key> <value>\n\n" +
                                "// shell 等价于\n" +
                                "value 原样执行",
                        modifier = Modifier.padding(14.dp),
                        style = code
                    )
                }
            }

            item { SmallTitle("带资源的插件（zip）") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        text = "插件需要图标、脚本、配置等附带文件时，打成 zip：\n\n" +
                                "myplugin.zip\n" +
                                "├ manifest.json\n" +
                                "├ icon.png\n" +
                                "└ extra.conf\n\n" +
                                "manifest.json 放 zip 根目录即可。多包了一层文件夹也能识别" +
                                "（GitHub 直接下载的 zip 就是那样），会自动剥掉那一层。",
                        modifier = Modifier.padding(14.dp),
                        style = bodyStyle
                    )
                }
            }

            item { SmallTitle("能做什么、不能做什么") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        text = "能：改系统设置、改系统属性、执行 shell 命令、" +
                                "把「主题制作器」这类已有页面挂成入口。\n\n" +
                                "不能：联网、读你的文件、自己画界面、后台常驻。\n" +
                                "插件是纯声明式的，没有代码执行环境 —— " +
                                "这是刻意设计，换来的是「装上不用信任」。",
                        modifier = Modifier.padding(14.dp),
                        style = bodyStyle
                    )
                }
            }

            item { SmallTitle("写之前请先看") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        text = "· 改错了会直接影响系统。先到「Root 控制台」把同样的命令手动跑一遍，" +
                                "确认没问题再写进插件。\n\n" +
                                "· 反复改同一个 key 时，想清楚怎么恢复原值 —— " +
                                "插件没有「卸载时自动还原」这个机制。\n\n" +
                                "· shell 类型没有任何白名单，写什么就执行什么，" +
                                "分发前务必逐条看清楚。\n\n" +
                                "· 建议先装一个内置示例（插件中心 → 安装示例插件），" +
                                "照着改比从零写快得多。",
                        modifier = Modifier.padding(14.dp),
                        style = bodyStyle
                    )
                }
            }

            item { SmallTitle("更多") }
            item {
                Card(Modifier.fillMaxWidth()) {
                    BasicComponent(
                        title = "在浏览器里看完整文档",
                        summary = "docs/PLUGIN-GUIDE.md（含更多示例）",
                        onClick = {
                            com.mimu.ui.pro.core.Links.open(
                                ctx,
                                "https://github.com/Criwoma/MIMU-Pro/blob/main/docs/PLUGIN-GUIDE.md"
                            )
                        }
                    )
                    HorizontalDivider()
                    BasicComponent(
                        title = "回到插件中心",
                        summary = "去上传或启用插件",
                        onClick = onBack
                    )
                }
            }

            item {
                Text(
                    text = "字段说明若有改动会同步到仓库文档，以最新版为准。",
                    modifier = Modifier.padding(16.dp),
                    style = TextStyle(fontSize = 10.sp, color = c.onSurfaceVariantSummary)
                )
            }
        }
    }
}

/** 字段说明的一行：上面是等宽字段名，下面是解释。 */
@Composable
private fun GuideRow(name: String, desc: String) {
    val c = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Text(
            text = name,
            style = TextStyle(fontSize = 11.5.sp, color = c.primary, fontFamily = FontFamily.Monospace)
        )
        Text(
            text = desc,
            modifier = Modifier.padding(top = 2.dp),
            style = TextStyle(fontSize = 11.sp, color = c.onSurfaceVariantSummary, lineHeight = 16.sp)
        )
    }
}
