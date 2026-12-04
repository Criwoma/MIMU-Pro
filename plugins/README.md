# MIMU Pro 插件仓库

App 的「插件中心 → 在线插件」直接读这里的 `index.json`（走
`raw.githubusercontent.com/Criwoma/MIMU-Pro/main/plugins/index.json`，失败自动切镜像）。

## 目录结构

```
plugins/
├── index.json          清单，App 唯一读取的文件
└── pkgs/
    ├── theme_maker.zip
    ├── screen_on.zip
    └── low_power.zip
```

## 怎么加一个插件

1. 在 `app/src/main/assets/plugins/<id>/manifest.json` 写清单（源只维护这一份）：

   ```json
   {
     "id": "my_plugin",
     "name": "我的插件",
     "version": "1.0",
     "summary": "一句话说明它做什么",
     "actions": [
       { "type": "settings", "ns": "system", "key": "screen_off_timeout", "value": "2147483647" }
     ]
   }
   ```

   - `type` 只认三种：`settings`（settings put ns key value）、`prop`（setprop key value）、
     `shell`（原样执行，作者自负）。
   - 需要界面的插件写 `"screen": "路由名"`（页面代码必须在 App 里才有，插件不能自己带代码）。
   - 需要网页的插件写 `"web": "xxx.html"`，并把页面放到 `app/src/main/assets/web/xxx.html`，
     打包时会自动塞进 zip。

2. 跑一次生成脚本：

   ```bash
   python tools/make_plugin_repo.py
   ```

   它会把每个插件打成 `plugins/pkgs/<id>.zip` 并重写 `index.json`（作者 / 体积 / 标签自动补）。

3. 提交 `plugins/` 目录，推上去。已安装 App 下次打开插件中心就能看到。

> 注意：`.gitignore` 默认忽略 `*.zip`，这里已经为 `plugins/pkgs/*.zip` 开了例外 ——
> 不要把例外删掉，否则插件装不上（清单在、包不在，下载 404）。

## 安全边界

插件包**只是数据**：`manifest.json` + 可选 html/图片。App 解压时会拦路径穿越、
限制单包 8 MB、解压后 24 MB 上限。插件拿不到任何额外权限——执行动作时用的是
App 自己的 root 权限，动作类型被白名单限死。
