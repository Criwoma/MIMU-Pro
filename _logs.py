import io

p = "docs/index.html"
s = io.open(p, encoding="utf-8").read()

start = s.index('      <div class="logs" id="logList">')
end = s.index("    </div>\n  </section>", start)

body = '''      <div class="logs" id="logList">
        <div class="log up">
          <div class="head"><span class="ver">Beta3.0</span><time>2026-12-05</time></div>
          <div class="body">第三轮大改：三套界面统一到同一份功能清单，切过去不再缺页；
主题中心、市场与使用向导成形；性能档恢复节能 / 均衡 / 高性能三档，并修正取档方向。
底栏与设置页按这块屏重排。</div>
        </div>
        <div class="log up">
          <div class="head"><span class="ver">Beta2.8.1</span><time>2026-11-29</time></div>
          <div class="body">修复轮：不新增功能，集中处理上一版留下的边角问题
（版本比较、设置搜索、灵动通知的显示条件）。</div>
        </div>
        <div class="log up">
          <div class="head"><span class="ver">Beta2.2</span><time>2026-11-29</time></div>
          <div class="body">更新识别修复与设置搜索重做；把「关于」与「诊断」合并成一页，
避免同一类信息散在多个入口。</div>
        </div>
        <div class="log up">
          <div class="head"><span class="ver">Beta1</span><time>2026-11-29</time></div>
          <div class="body">首个公开发行版本（v1.0-beta1）：性能调度、快充加速、护眼、投屏、
无障碍守护、设置注入、侧边栏与市场；三套可切换界面自此起步。GPL-3.0 开源，
仅限学习与技术研究。</div>
        </div>
'''
s = s[:start] + body + s[end:]

io.open(p, "w", encoding="utf-8").write(s)
print("logs rewritten")
