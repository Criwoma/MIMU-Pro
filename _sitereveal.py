import io

p = "docs/index.html"
s = io.open(p, encoding="utf-8").read()

# 1) 删掉"默认透明 + 等脚本加类"的一套规则，换成不依赖 JS 的位移动画
old_css = """/* ── 入场：必须 html.js 才隐藏，脚本挂了也不会白屏 ────────── */
html.js .up{opacity:0;transform:translateY(10px)}
html.js .up.in{opacity:1;transform:none;transition:opacity .52s var(--ease),transform .52s var(--ease)}
@media (prefers-reduced-motion:reduce){
  html.js .up{opacity:1!important;transform:none!important;transition:none!important}
  .watch .face,.watch .hand{animation:none!important}
  html{scroll-behavior:auto}
}"""
new_css = """/* ── 入场：只做位移，不做透明度 ─────────────────────────────
   透明度入场一旦依赖脚本（IntersectionObserver / 加类），脚本没跑或被拦，
   内容就永久停在 opacity:0 —— 表现就是"只有开头结尾能看见"。
   这里改成纯 CSS 的位移动画：元素任何时刻都是可见的，最差也只是不动。 */
@keyframes rise{from{transform:translateY(10px)}to{transform:none}}
.up{animation:rise .55s var(--ease) both}
@media (prefers-reduced-motion:reduce){
  .up{animation:none!important}
  .watch .face,.watch .hand{animation:none!important}
  html{scroll-behavior:auto}
}"""
assert old_css in s
s = s.replace(old_css, new_css, 1)

# 2) 移除滚动观察脚本（保留进度条与章节高亮）
start = s.index("<script>\n/* 入场：html.js 才隐藏")
end = s.index("/* 阅读进度 + 当前章节高亮 */")
s = s[:start] + "<script>\n" + s[end:]
s = s.replace("<script>\n\n/* 阅读进度", "<script>\n/* 阅读进度", 1)

io.open(p, "w", encoding="utf-8").write(s)
print("reveal removed")
