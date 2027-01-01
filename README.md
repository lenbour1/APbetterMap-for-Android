# 星原随行 · APbetterMap for Android

>
> ### 年前赶工做出来了，~~也算是49年入国军（哭笑）~~，欢迎各位来玩，闲聊游戏群：
>
> # [828947560](https://qm.qq.com/q/LXhsDg98MC "点击加入 QQ 群")
>

**[下载 Android v0.3.4 APK](https://github.com/lenbour1/APbetterMap-for-Android/releases/download/android-v0.3.4/APbetterMap-Android-v0.3.4.apk)** · [发布说明](https://github.com/lenbour1/APbetterMap-for-Android/releases/tag/android-v0.3.4) · [制作个人地图包](android/README.md#准备个人地图包) · [地图接口与示例](android/MAP-API.md)

星原随行是《蓝色星原：旅谣》的非官方安卓外置地图。本仓库是 KaCarl19 的 APbetterMap 安卓适配分支，基于电脑版 v1.9.2 开发。在手机上查看点位、跟着悬浮地图跑路线，也能回看自己走过的地方。[上游仓库](https://github.com/KaCarl19/APbetterMap) · [分支起点](https://github.com/KaCarl19/APbetterMap/commit/f7f317748f9d3655f41d281e437ee58ac77de0c5) · [电脑版原文与鸣谢](WINDOWS.md)

**需要 Android 10 或更高版本。** v0.3.4 正式安装包已经内置三张地图、点位、图标与预设路线，安装后直接打开即可离线查图。地图包制作说明供源码构建和地图数据开发使用。

<p align="center">
  <img src="android/screenshots/world-map.png" width="31%" alt="新芽山谷主地图，顶部可切换地图和搜索，底部可查看足迹或开启悬浮定位">
  <img src="android/screenshots/layers.png" width="31%" alt="按八类玩法筛选图层，可选整组、隐藏已完成或全不选">
  <img src="android/screenshots/portraits.png" width="31%" alt="倚风林地的同一处栖息地显示两种奇波头像，黄线为已走轨迹">
</p>

## 第一次使用

1. **安装应用。** 在手机上下载并安装 `APbetterMap-Android-v0.3.4.apk`。需要核对文件时，使用对应的 SHA-256。[校验文件](https://github.com/lenbour1/APbetterMap-for-Android/releases/download/android-v0.3.4/SHA256SUMS)
2. **直接打开地图。** 正式包内置新芽山谷、弗利斯城邦、夏露露村和预设路线。打开应用即可查图，点地图名称切换区域。
3. **了解地图数据制作。** 需要读取点位、核对地图来源或为源码版本制作地图包时，可使用仓库制图工具。想补充奇波头像和对决图标，制图时加上 `--extra-icons`。[制图步骤和命令](android/README.md#准备个人地图包)
4. **开启悬浮定位。** 在游戏里将小地图设为「锁定方向」，回到星原随行点「悬浮定位」，允许悬浮窗和系统屏幕共享。支持单应用共享时选择《蓝色星原》。横屏进入游戏，保持左上角小地图完整可见。

悬浮窗显示区域名、中心点随移动更新时，定位已经生效。若一直等待定位，轻点浮窗，打开「悬浮窗设置 → 校准小地图」，调整圆心和半径。结束时点浮窗右上角的红色 ×。[手机定位与采样频率](android/README.md#手机定位)

## 找奇波和筛选点位

在右侧点「筛选图层」。各地图按已有点位显示宝箱与收集、挑战与解谜、奇波与生物、地区首领、传送与设施、野外采集、资源建筑、任务与互动。可以选整组，也可以点「细分」按名称查找。

**只找一种奇波**时，依次点「全不选 → 奇波与生物 → 可捕捉奇波 → 细分」，搜索并勾选目标，再点「确定 → 应用」。同一刷新点可显示多个头像。部分普通生物和场景点位使用通用图标。

**遇到特殊奇波**时，应用识别小地图上的标志，将闪光、异色和星彩统一标记。贴边的金色箭头表示方向。首次确认新目标时会请求短震动，可在「足迹」中关闭或回看标记。

## 跑图路线和悬浮地图

<p align="center">
  <img src="android/screenshots/route-library.png" width="28%" alt="跑图路线列表，包含已导入的 OK-AP 巡游和地图预设路线">
  <img src="android/screenshots/minimap.png" width="36%" alt="圆形悬浮地图中的目标方向、距离、缩放、校准和暂停按钮">
  <img src="android/screenshots/appearance.png" width="28%" alt="地图外观面板，可用色盘、RGB 滑杆和线宽预览调整轨迹">
</p>

- **选路线。** 点「跑图路线」选择预设和路线段，或从「社区工坊」下载后点「导入路线」。定位后可选「从最近点开始」，根据引导线、方向和距离自行移动。应用会保存引导进度。[OK-AP 创意工坊](https://ok-ap-workshop.longersausage.com/)
- **摆放浮窗。** 拖动地图可贴边，拖动左下角或右下角可调整大小。轻点地图展开菜单，在「悬浮窗设置」里切换横向、方形细框、圆形细框，调节透明度。开启「4 秒后隐藏菜单」后，两个缩放提示也会收起。
- **调采样频率。** 在「定位设置」或「悬浮窗设置」拖动同一套 1–8 次/秒滑块，默认 2 次/秒。界面显示当前有效频率和限频原因。[方向稳定与预测](android/README.md#定位精度与方向稳定)
- **调颜色和线宽。** 打开「定位设置 → 地图外观」，用色盘或 RGB 滑杆调整轨迹、足迹、引导线和人物颜色。人物中心点可选箭头、圆点、圆环、十字或菱形。
- **调终点范围。** 在两处设置的「地图外观 → 引导线」调整段尾到达半径，范围 5–40 米。地图上的终点光圈采用相同的判定半径。

## 回看足迹和挑战

点「足迹 → 查看本区足迹」。图中黄线是走过的路径，青色区域按设定半径估算，可用来找还没走过的地方。截图中的 35 米是本次设置的足迹半径，游戏内的实际扫描范围尚待实测。

![新芽山谷足迹总览，黄色路径和青色估算范围](android/screenshots/footprints.png)

连续识别到挑战图标右下角的绿色对勾后，应用会记录完成状态。点「足迹 → 本区挑战与解谜记录」查看坐标、时间或撤销记录，在「筛选图层」勾选「隐藏已完成」即可收起已完成点位。

<details>
<summary>查看挑战记录界面</summary>

![已识别的挑战，按条目显示名称、地图坐标和识别时间](android/screenshots/challenge-log.png)

</details>

## 地图数据与开放接口

公开版 APK 内置基础离线地图，用户不必另外下载地图包。下列制图工具适用于源码构建、自制数据和读取地图结构。

- **做地图包或读取点位。** 电脑端制图工具把已有地图缓存、点位、图标和定位索引打成 ZIP。可按区域读取 `points.json`，用 `legend.json` 对照图层和图标。[制图参数、字段和读取示例](android/MAP-API.md#个人地图包)
- **分享跑图路线。** 把示例保存为 `demo.apbroute.json`，在「跑图路线 → 导入路线」打开即可。支持 APbetterMap 路线 JSON v1/v2、OK-AP 巡游 JSON 或 ZIP v1、工坊路线 ZIP v3。导入时会把工坊的世界坐标换算成地图像素。[路线示例与坐标换算](android/MAP-API.md#路线导入)
- **补充图标和分类。** 制图工具通过 `--extra-icons` 读取素素地图的 `apmap/4` 目录，用区域、点位编号和名称匹配图标。资料由电脑端获取。[数据来源、接口地址和回退方式](android/MAP-API.md#制图数据源)
- **使用实时数据。** Android v0.3.4 的实时坐标供应用内部使用。上游 Windows 版开启「手机同步」后，授权网页可通过 `/api/state` 查位置、`/api/pois` 读点位、`/events` 订阅变化。[安卓定位流程](android/MAP-API.md#安卓定位流程) · [电脑版 HTTP 接口](android/MAP-API.md#电脑版手机同步)

## 项目与致谢

感谢 **KaCarl19** 提供地图坐标基准、点位读取和预设路线。安卓分支采用 Java 和 Android 原生界面，增加了本机屏幕采集、悬浮定位、足迹、挑战记录和路线引导。[安卓源码与编译](android/README.md#编译) · [Windows 电脑版](https://github.com/KaCarl19/APbetterMap/releases)

截图来自安卓应用与悬浮窗测试。感谢蓝色星原：旅谣 WIKI、星原档案室、素素地图提供底图和点位资料，感谢故障杭州人、OK-AP 工坊作者提供路线，感谢 Lucide 提供界面图标。个人地图包仅供本人非商业使用，游戏美术归相应权利人所有。[完整来源与致谢](android/README.md#素材来源与致谢) · [素素地图](https://lsxy.susudesu.com/) · [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/deed.zh-hans)
