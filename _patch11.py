import io

p = "app/src/main/java/com/mimu/ui/pro/MainActivity.kt"
s = io.open(p, encoding="utf-8").read()

old = """                            CompositionLocalProvider(
                                LocalDensity provides Density(
                                    density = skinDensity.density * skinTheme.densityScale,
                                    fontScale = skinDensity.fontScale * skinTheme.fontScale
                                )
                            ) {"""

new = """                            // ★ 2026-12-06：楷体全局生效。
                            //   以前这里的注释写着"BasicText 不读 LocalTextStyle，换字体得逐处改"，
                            //   真机实测是错的：BasicText 的 style 默认值就是 LocalTextStyle.current，
                            //   所以在根部提供一次，所有没显式写 fontFamily 的文本都会继承。
                            //   字体没下好时给默认族，等于什么都没发生。
                            val kaiFamily = com.mimu.ui.pro.core.WenKaiFont.familyOrNull(this@MainActivity)
                            CompositionLocalProvider(
                                LocalDensity provides Density(
                                    density = skinDensity.density * skinTheme.densityScale,
                                    fontScale = skinDensity.fontScale * skinTheme.fontScale
                                ),
                                LocalTextStyle provides TextStyle(
                                    fontFamily = kaiFamily
                                        ?: androidx.compose.ui.text.font.FontFamily.Default
                                )
                            ) {"""

assert old in s
s = s.replace(old, new, 1)

if "import androidx.compose.material3.LocalTextStyle" not in s:
    anchor = "import androidx.compose.runtime.Composable"
    s = s.replace(anchor, "import androidx.compose.material3.LocalTextStyle\n" + anchor, 1)

if "import androidx.compose.ui.text.TextStyle" not in s:
    anchor2 = "import androidx.compose.ui.unit.dp"
    s = s.replace(anchor2, "import androidx.compose.ui.text.TextStyle\n" + anchor2, 1)

io.open(p, "w", encoding="utf-8").write(s)
print("patched")
