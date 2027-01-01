# 星原随行地图接口与示例

Android v0.3.4 正式安装包已经内置三张地图、点位、图例、图标和预设路线，首次打开可直接查看。进入地图后，用「跑图路线 → 导入路线」添加自己的路线。个人地图 ZIP 格式供源码构建、兼容版本与地图数据开发使用。应用通过系统文件选择器读取路线文件，第三方工具可以直接生成兼容的 JSON 或 ZIP。

- 想查点位、地名和图标，读[个人地图包](#个人地图包)。想了解底图和补充图标的来源，读[制图数据源](#制图数据源)。
- 想把一串坐标画成引导线，直接保存[路线示例](#路线导入)。工坊坐标需要按[世界坐标换算](#世界坐标换算)转换。
- 想二次开发定位功能，读[安卓定位流程](#安卓定位流程)。本版定位结果只在应用内流转。局域网 HTTP 和实时事件由上游 Windows 版提供，见[电脑版手机同步](#电脑版手机同步)。

## 个人地图包

先在电脑版加载三张地图。在完整源码根目录运行以下命令，把 `--install` 换成含有 `maps` 的安装目录。Python 版本要求 3.12 或更高。[首次安装步骤](README.md#准备个人地图包)

```powershell
python -m pip install numpy opencv-python zstandard
python android/tools/prepare_atlas.py --install "D:\Games\APbetterMap" --extra-icons --output ".\APbetterMap-personal.zip"
```

- `--install` 必填。脚本读取 `maps/poi` 下的点位和图标，以及 `maps/cache` 下每张地图的 `{region}_z7_d2.png`，尺寸为 4096 × 4096。
- `--project` 可指定包含 `bsm` 和 `assets` 的源码根目录。默认使用脚本所在仓库。
- `--extra-icons` 可选。开启时由电脑联网补充头像、名称和分类。省略时使用本机已有的电脑版素材。
- `--output` 默认写入 `android/out/APbetterMap-personal.zip`。同名文件已存在时需要换一个文件名。

### 读取点位和图例

`region` 使用 `xysg`（新芽山谷）、`fls`（弗利斯城邦）或 `xll`（夏露露村）。每个区域的 `points.json` 是数组，每行依次为 `[点位 ID, 原名, 图层键, x, y, 可选显示名]`。坐标是 8192 × 8192 画布上的整数像素，原点在左上角，向右、向下为正，取值 0 至 8191。用区域和 ID 一起标识点位，完成进度由手机单独保存。

```json
[
  ["worldmap_100.json:300300", "坐骑挑战", "挑战", 2469, 5730],
  ["worldmap_100.json:300386", "玩法 10136", "挑战", 2801, 4978, "指路草引路"]
]
```

根目录的 `legend.json` 按图层键索引。制图工具输出的每项依次为 `[默认图标文件, 颜色, 默认可见, 类别, 名称到图标的映射]`。图层键用于查图例，类别用于分组。部分旧版图例只有前三项。缺少类别时沿用图层键，缺少名称映射时使用空对象。地名在各区的 `labels.json`，每行为 `[地名, x, y]`，允许空列表。

```json
{
  "挑战": ["mapnode_playable_01.png", "#6A44A3", true, "挑战", {}]
}
```

在个人 ZIP 所在目录运行这段 Python，可直接读取新芽山谷的一个挑战。优先使用第六项显示名，再按名称查专属图标。若没有匹配项，就用该图层的默认图标。

```python
import json
from zipfile import ZipFile

with ZipFile("APbetterMap-personal.zip") as atlas:
    legend = json.loads(atlas.read("legend.json"))
    points = json.loads(atlas.read("xysg/points.json"))
    for row in points:
        point_id, original, layer, x, y, *alias = row
        if layer != "挑战":
            continue
        name = alias[0] if alias else original
        style = legend[layer]
        variants = style[4] if len(style) > 4 else {}
        icon = variants.get(name, style[0])
        print(point_id, name, x, y, icon)
        break
    else:
        print("当前地图包没有挑战点位")
```

示例包中输出 `worldmap_100.json:300300 坐骑挑战 2469 5730 mapnode_playable_01.png`。不同素材版本的首条记录会有变化。处理「可捕捉奇波」时，`木灵苞、木灵朵` 表示两种奇波共享同一位置。按 `、` 拆分后分别查头像，地图最多叠放 4 个头像，点位只计一次。[点位加载与头像匹配](app/src/main/java/app/apbettermap/mobile/Atlas.java) · [分类筛选](app/src/main/java/app/apbettermap/mobile/LayerTypes.java)

### ZIP 结构与校验

正式 APK 内置一份可直接使用的地图包。下列 ZIP 结构供制图工具、源码构建和兼容版本开发者使用。根目录应能直接读到 `legend.json`，额外套一层文件夹会导致读取失败。

- 根目录包含 `legend.json`、图例引用的 PNG 或 WebP、512 字节的 `pairs.idx`、38 × 38 的 `special_kibo.png` 和 38 × 48 的 `mapnode_playable_01.png`。可附 `sources.txt` 和 `routes/gzhzr-*.apbroute.json` 预设路线。
- `xysg/`、`fls/`、`xll/` 各自包含 `points.json`、`labels.json`、1024 × 1024 的 `overview.webp`、`coarse.idx`、`terrain.atlas` 和 512 × 512 的 `列_行.webp` 瓦片。
- 每张瓦片覆盖画布的 1024 × 1024 像素。列号取 `x // 1024`，行号取 `y // 1024`。前两区的列、行均为 0 至 7，村庄为 3 至 4。点 `(2469, 5730)` 在 `xysg/2_5.webp`，图内位置约为 `(210.5, 305)`。
- `terrain.atlas` 保存缩小后的灰度地形，`coarse.idx` 保存粗定位索引。两者在前两区各为 4 MiB，在村庄各为 256 KiB。请用同一套底图生成索引和瓦片，避免定位偏移。
- 压缩数据读取上限 40 MiB，解压总量上限 48 MiB，最多 768 个条目，单文件上限 5 MiB。导入校验读取的图例、点位和地名 JSON 各限 2 MiB。允许 1 至 256 个图层，每区 1 至 40000 个点位。

手机先在临时目录校验整包，校验通过后安装到应用私有目录。自制路线可独立导入，使用下一节的路线入口即可。[制图脚本](tools/prepare_atlas.py) · [地图包校验](app/src/main/java/app/apbettermap/mobile/MapPackage.java) · [文件读取限制](app/src/main/java/app/apbettermap/mobile/ImportFiles.java)

## 路线导入

### APbetterMap 路线

把下面的内容保存为 UTF-8 文件 `demo.apbroute.json`，传到手机，点「跑图路线 → 导入路线」，选择文件，再打开「中心点示例」的第一段。切换到新芽山谷可查看引导线。示例用来检查坐标方向和导入是否成功。

```json
{
  "app": "APbetterMap",
  "version": 2,
  "kind": "route",
  "region": "xysg",
  "name": "中心点示例",
  "author": "地图作者",
  "strokes": [
    {"label": "第一段", "points": [[4096, 4096], [4135, 4096], [4135, 4135]]}
  ]
}
```

- 必填 `app`、`kind`、`version`、`region`、`strokes` 和每段的 `points`。支持版本 1 和 2。`name`、`author`、`label` 可省略。
- 每个路线点是两个有限数值组成的 `[x, y]`，沿用地图包像素坐标。前两区路线接受 0 至 8192，村庄接受 3072 至 5120，包含边界。已经从 `points.json` 取出的坐标可直接填入。
- 每段 1 至 3000 个点，整份文件最多 300 段、10 万个点。应用合并同一段内连续重复的点。

### OK-AP 巡游与路线包

从「社区工坊」用浏览器下载文件，回到「跑图路线」导入。安卓端提取区域、名称和路径坐标，跳过动作与图像字段。玩家按线手动移动。[社区工坊](https://ok-ap-workshop.longersausage.com/) · [上游格式说明](https://github.com/longer-sausage/ok-ap/blob/main/docs/workshop.md)

**巡游 v1** 可直接导入以下 `patrol.json`，也可把它放在 ZIP 根目录。多段巡游使用顶层 `subroutes` 数组，每段分别提供 `area` 和 `points`。

```json
{
  "version": 1,
  "name": "向东十米",
  "area": 100000,
  "points": [{"x": 11, "z": -44}, {"x": 21, "z": -44}]
}
```

**路线 v3** 需要整个 ZIP。单段最小示例包含根目录下的 `route.json` 和 `0001.jsonl` 两个文件。`route.json` 写入清单。

```json
{"version": 3, "name": "向东十米", "area": 100000}
```

`0001.jsonl` 每行是独立的 JSON 值。首行必须有 `start` 和 `end`。随后每行数组的第一项是 `[x, z]`，实际路线从这些采样行读取。

```jsonl
{"start":[11,-44],"end":[21,-44]}
[[11,-44]]
[[21,-44]]
```

同一段按 `0001.jsonl`、`0002.jsonl` 连续编号。多段清单中的 `subroutes` 各带 `id` 和 `area`，采样文件放在 `subroutes/{id}/0001.jsonl`。相邻文件的端点距离超过 25 米时，应用断开引导线，避免把传送前后两处连起来。

每个 ZIP 只放一个 `route.json` 或 `patrol.json` 清单。单独的 JSON 和压缩包内清单上限均为 2 MiB。路线 ZIP 压缩数据读取上限 40 MiB，解压总量上限 96 MiB，最多 1000 个条目。巡游和路线总点数上限为 10 万，最多 300 段。导入后按标准化内容去重，手机私有的 `.path` 用于本地保存。分享时请使用原始路线文件。[路线解析](app/src/main/java/app/apbettermap/mobile/RouteFiles.java) · [路线保存](app/src/main/java/app/apbettermap/mobile/RouteLibrary.java)

### 世界坐标换算

OK-AP 的 `x, z` 表示游戏世界坐标。下列 `u, v` 对应 APbetterMap 画布的 `x, y`。安卓端直接导入工坊文件时会自动换算。自制 AP 路线时只换算一次。

- **新芽山谷** `area=100000`，`region=xysg`。`u = 4096 + (x - 11) × 8192 / 2100`，`v = 4096 - (z + 44) × 8192 / 2100`。
- **弗利斯城邦** `area=101000`，`region=fls`。`u = 4096 + (x - 600) × 8192 / 2500`，`v = 4096 - (z - 600) × 8192 / 2500`。
- **夏露露村** `area=200000`，`region=xll`。村庄在画布中央，方向旋转了 180°。`u = 4096 - (x - 20) × 2048 / 350`，`v = 4096 + (z + 2.2894) × 2048 / 350`。

上面的巡游从 `(4096, 4096)` 到约 `(4135.01, 4096)`，向右约 39 个地图像素。把像素距离换成米时，三张图分别乘以 `2100/8192`、`2500/8192`、`350/2048`。这个比例用于估算路程，游戏扫描半径需要单独测量。[坐标换算实现](app/src/main/java/app/apbettermap/mobile/RouteFiles.java) · [距离计算](app/src/main/java/app/apbettermap/mobile/KiboTracker.java)

## 制图数据源

**电脑版准备底图与点位。** 新芽山谷和弗利斯城邦使用 B 站 Wiki 地图瓦片，夏露露村使用星原档案室的 `tex_minimap_200000.webp`。三张图的互动点位分别来自 `tc-100000.js`、`tc-101000.js`、`tc-200000.js`，地区轮廓和名称取自 `region-exploration-data.js`。安卓制图工具复用电脑版的 `POIIndex.load(region)`，从本地素材读取点位。[电脑版下载逻辑](../bsm/assets.py) · [点位读取](../bsm/poi.py) · [地图尺寸](../bsm/mapdata.py)

星原档案室点位的 `map.lng`、`map.lat` 是地图坐标。转换关系为 `x = lng + offset`、`y = height - lat + offset`。前两区的 `height` 为 8192、`offset` 为 0，村庄分别为 2048 和 3072。制图工具将转换结果取整写入 `points.json`。

**电脑端可选补充图标与分类。** `--extra-icons` 启用本分支的 `atlas_icons.py`。以下两个读取地址属于素素地图，服务和格式由该站维护。[素素地图](https://lsxy.susudesu.com/) · [适配代码](tools/atlas_icons.py)

1. `GET https://lsxy.susudesu.com/data/map.json` 读取 `apmap/4` 目录。脚本识别 Zstd 压缩，按 `$col` 和 `c` 还原列，按 `$d` 对差分列累加。`entities` 提供类型、名称和图标索引，`i18n.text` 的 `chs` 列提供中文名，`assets` 提供资源路径，`spots` 关联区域、点位与实体。
2. `GET https://lsxy.susudesu.com/assets/icon/{分类}/{图标名}.webp` 读取所需图标。支持 `PetPixelIcon`、`Item`、`Readings`、`PetEgg`、`HeroM`、`MapNode`。脚本按区域与点位编号关联名称，再根据类型和名称选择资源，部分头像与图框会合成。
3. 目录限 32 MiB，单图限 256 KiB、最长边 160 像素。脚本最多同时下载 3 张，单次请求超时 12 秒。补充图标缓存在 `android/generated/private-icons`。目录版本不兼容或补图失败时，使用已有的电脑版图例。

补充资料按来源注明署名和非商业使用条件。个人地图包仅供本人使用。发布自制工具或路线时，请保留相应来源与作者信息。[素材来源与致谢](README.md#素材来源与致谢) · [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/deed.zh-hans)

## 安卓定位流程

安卓的实时坐标属于应用内部数据。APK 只导出启动界面，屏幕共享服务设为 `exported=false`。其他应用可生成地图包或路线供用户选择导入。工坊网页交给外部浏览器打开。`INTERNET` 权限用于手动检查更新，读取所选来源的公开版本信息。地图匹配、画面处理与足迹记录均在本机进行。[应用清单](app/src/main/AndroidManifest.xml) · [更新请求](app/src/main/java/app/apbettermap/mobile/UpdatePanel.java)

1. 玩家同意系统屏幕共享后，`ProjectionService.process()` 通过 `acquireLatestImage()` 取最新帧，识别横屏游戏左上角的小地图。共用滑块设定每秒 1–8 次，默认 2 次。按采样开始时间调度下一拍，计算结束后最少让出 16 毫秒。搜索、画面供应和识别耗时会限制实际频率，系统省电或温控时上限为每秒 1 次。静止期间复用地形结果并继续读取朝向。[采集服务](app/src/main/java/app/apbettermap/mobile/ProjectionService.java) · [采样设置](app/src/main/java/app/apbettermap/mobile/SamplingControl.java)
2. `Tracker` 确定小地图圆心与半径，`TerrainMatcher` 用离线索引匹配地形。应用内的 `ProjectionService.location()` 返回当前 `Fix` 或 `null`。调用方需先判空。`region` 的 0、1、2 分别代表 `xysg`、`fls`、`xll`，`x, y` 为地图像素，`score` 为匹配得分，`scale` 为匹配尺度。[跟踪器](app/src/main/java/app/apbettermap/mobile/Tracker.java) · [地形匹配](app/src/main/java/app/apbettermap/mobile/TerrainMatcher.java)
3. 主线程中的 `TrackingState` 统一发布位置、状态、有效间隔和限频原因。主界面、两张 `MapCanvas`、浮窗和采样滑块订阅同一状态。采集代次检查会丢弃暂停、校准、尺寸切换和停止前排队的旧回调。[共享状态](app/src/main/java/app/apbettermap/mobile/TrackingState.java)
4. `PlayerMotion` 独立分析中心金色连通区域，用形状置信度、第二帧确认和环绕角平滑稳定朝向。最近 2.2 秒、最多 12 个位置作最小二乘速度拟合，合格后辅助方向和显示预测。预测上限 0.55 秒、6 米，短暂丢失时收起预测，换区、传送和长丢失重置。[人物方向与预测](app/src/main/java/app/apbettermap/mobile/PlayerMotion.java) · [1€ filter 参考](https://gery.casiez.net/1euro/)
5. `RouteGuide` 每拍使用实际定位评估进度。普通点半径 7 米，段尾使用 `finishRadius` 偏好，范围 5–40 米、默认 14 米，`RouteDrawing` 读取同一值绘制光圈。开启记录后，`TrailRecorder` 保存实际路径。特殊奇波按同一种标志记录，挑战依靠图标右下角的绿色对勾确认。足迹、完成状态和引导进度保存在本机。[路线判定](app/src/main/java/app/apbettermap/mobile/RouteGuide.java) · [足迹记录](app/src/main/java/app/apbettermap/mobile/TrailRecorder.java) · [特殊奇波](app/src/main/java/app/apbettermap/mobile/KiboTracker.java) · [挑战识别](app/src/main/java/app/apbettermap/mobile/ChallengeDetector.java)

## 电脑版手机同步

本节对应上游 APbetterMap Windows v1.9.2。先在电脑版开启手机同步，用本人设备打开软件生成的授权链接。端口默认是 `8765`，实际以界面显示为准。服务检查局域网来源及访问授权。下列路径相对该同步网页，数据来自电脑。请妥善保管带授权参数的链接和二维码。[同步服务](../bsm/lan.py) · [电脑版状态发布](../bsm/ui.py)

### 查询当前角色与点位

在已授权的同步网页中，可用以下同源 JavaScript 读取当前地图的角色位置和可见点位。`fix` 为真时才使用坐标。初次打开或等待游戏时，`x`、`y` 可能为空。

```javascript
async function readMap() {
  const get = async (path) => {
    const response = await fetch(path)
    if (!response.ok) throw new Error(path + " HTTP " + response.status)
    return response.json()
  }
  const state = await get("/api/state")
  if (!state.region) return { status: "等待地图" }
  const region = encodeURIComponent(state.region)
  const pois = await get("/api/pois?region=" + region)
  return {
    region: state.region,
    position: state.fix ? [state.x, state.y] : null,
    visiblePoints: pois.points.length,
    filtered: pois.filtered
  }
}
readMap().then(console.log).catch(console.error)
```

- `GET /api/state` 返回 `region`、`region_name`、`map_ready`、`fix`、`x`、`y`、`heading`、`score`、`state`、`trail` 和 `m_per_px` 等。`map_ready` 表示底图就绪，`fix` 表示角色已定位。
- `GET /api/pois?region=xysg` 返回 `version`、`points`、`categories` 和 `filtered`。每个点有 `id`、`name`、`category`、`x`、`y`、`done`。结果跟随电脑版图层筛选和隐藏已完成设置。`categories` 提供图标键、颜色与分组。
- `GET /api/regions?region=xysg` 返回 `outer` 外轮廓、`borders` 分界线和 `names` 地名。地名含 `name`、`x`、`y`、`w`。区域素材缺失时可以得到空数组。
- `GET /api/sweep?region=xysg` 返回扫图状态，包括 `enabled`、`visible`、`coverage_key`、`spawn_key`、`stats` 和 `version`。刷新覆盖图前先检查对应键是否可用。
- `GET /api/explore?region=xysg` 返回探索覆盖 PNG。`GET /api/spawn?region=xysg&v={spawn_key}&theme=dark` 返回刷新范围 PNG，`v` 填当前区域的 `spawn_key`。两者支持 ETag 条件读取。
- `GET /tiles/{region}/{level}/{tx}_{ty}.jpg` 返回 JPEG 瓦片。`level` 为 0 至 5，每边瓦片数为 `32 >> level`，行列从 0 开始。`GET /icons/{key}.png` 按 `categories` 提供的图标键返回 PNG。

### 实时更新

`GET /events` 使用服务器发送事件（SSE）。`state` 携带状态 JSON，`pois` 和 `sweep` 仅携带版本号，版本变化后重新读取相应数据。`ping` 是心跳。调试结束时调用 `stream.close()` 释放连接。

```javascript
const stream = new EventSource("/events")
stream.addEventListener("state", (event) => {
  const state = JSON.parse(event.data)
  if (state.fix) console.log(state.region, state.x, state.y)
})
stream.addEventListener("pois", (event) => console.log("点位版本", event.data))
stream.addEventListener("sweep", (event) => console.log("扫图版本", event.data))
```

### 更新电脑端记录

以下写入会改变电脑版进度。请求体使用 `application/json`，上限 4096 字节。

- `POST /api/done` 接收 `region`、可见的非自定义点位 `id` 和布尔值 `done`。`true` 设为完成，`false` 撤销。`202` 表示请求已入队。等 `pois` 事件后重新读取点位确认结果，开启隐藏已完成时该点可能从列表消失。
- `POST /api/sweep` 接收 `region` 与 `action`。`record` 搭配布尔值 `done` 设置记录开关，`visibility` 和 `spawn` 控制覆盖层与刷新范围显示。清空和撤销清空使用 `clear` 和 `undo_clear`，需携带最新 `day` 与 `revision`，遇到版本冲突时先重新读取扫图状态。

`204` 表示该瓦片没有内容，`304` 表示缓存仍有效。`400` 请检查字段与参数，`403` 检查局域网来源并重新打开授权页面，`404` 检查区域、点位、资源或刷新版本，`409` 重新读扫图状态，`413` 缩小请求体，`415` 检查内容类型，`503` 稍后重试或关闭多余的事件连接。[电脑版接口测试](../tests/test_lan.py)
