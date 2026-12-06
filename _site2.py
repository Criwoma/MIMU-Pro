import io

p = "docs/index.html"
s = io.open(p, encoding="utf-8").read()

s = s.replace(
    "<h1>把这块 <em>368×448</em> 的圆角屏，<br>收拾得更称手一点。</h1>",
    "<h1>让这块手表，<br>再<em>称手</em>一点。</h1>",
    1,
)

old_lead = """          一台插卡手表能做的事，不该只有"能用"。MIMU Pro 把散在系统各处的性能、快充、护眼、
          通知、主题与市场收进一处，并给这块小屏单独排了三套界面 —— 功能清单共用一份，
          切来切去不会丢东西。"""
new_lead = """          它只有 368×448，圆角还吃掉四个角。系统能做的事很多，界面却只给了一小半。
          MIMU Pro 把性能、快充、护眼、通知、主题与市场收进一处，并按这块屏重排了三套界面；
          功能清单共用一份，换来换去也不会丢东西。"""
assert old_lead in s
s = s.replace(old_lead, new_lead, 1)

s = s.replace(
    "section{padding:56px 0}",
    """section{padding:56px 0}
section.alt{background:var(--card);border-top:1px solid var(--line);border-bottom:1px solid var(--line)}
.quote{margin:0 0 18px;font-size:clamp(19px,2.5vw,28px);line-height:1.7;color:var(--t1);max-width:24em}
.quote em{font-style:normal;color:var(--p)}
@media (min-width:960px){ .grid .wide{grid-column:span 2} }""",
    1,
)

s = s.replace('<section id="faces">', '<section id="faces" class="alt">', 1)
s = s.replace('<section id="logs">', '<section id="logs" class="alt">', 1)

s = s.replace(
    '<div class="card up"><div class="ico">◍</div><h3>三套界面</h3>',
    '<div class="card up wide"><div class="ico">◍</div><h3>三套界面</h3>',
    1,
)

s = s.replace(
    """      <div class="grid">
        <div class="card up wide">""",
    """      <p class="quote up">同一份清单，三种排法。<em>切过去，不会少一格。</em></p>

      <div class="grid">
        <div class="card up wide">""",
    1,
)

io.open(p, "w", encoding="utf-8").write(s)
print("visual+copy ok")
