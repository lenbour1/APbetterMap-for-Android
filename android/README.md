# 星原随行

**星原随行是 KaCarl19 的 APbetterMap 的非官方 Android 适配分支。** 感谢 KaCarl19 提供地图坐标系、点位读取、区域与路线数据。本分支基于电脑版 v1.9.2 开发，安卓端使用 Java 和 Android 原生界面，新增本机画面采集、离线定位、悬浮地图、足迹、分组图层和跑图引导。[上游仓库](https://github.com/KaCarl19/APbetterMap) · [基准提交 f7f3177](https://github.com/KaCarl19/APbetterMap/commit/f7f317748f9d3655f41d281e437ee58ac77de0c5)

想读取点位、制作路线或接入电脑版实时数据，可直接查看[地图接口与可运行示例](MAP-API.md)。[安卓图文首页](../README.md) · [地图包字段](MAP-API.md#个人地图包) · [路线格式](MAP-API.md#路线导入) · [制图数据源](MAP-API.md#制图数据源) · [电脑版手机同步](MAP-API.md#电脑版手机同步)

## 安装

1. 在 Android 10 或更高版本的手机上安装公开版。[下载 v0.3.4 APK](https://github.com/lenbour1/APbetterMap-for-Android/releases/download/android-v0.3.4/APbetterMap-Android-v0.3.4.apk) · [SHA-256 校验文件](https://github.com/lenbour1/APbetterMap-for-Android/releases/download/android-v0.3.4/SHA256SUMS) · [发布说明](https://github.com/lenbour1/APbetterMap-for-Android/releases/tag/android-v0.3.4)
2. 打开后即可查看内置的新芽山谷、弗利斯城邦和夏露露村地图，点左上角地名切换区域。首次使用不需要下载或导入地图文件。
3. 公开版首次使用不需要制作或导入地图包。下一节说明制图脚本与地图 ZIP 格式，供源码构建和地图数据开发使用。

公开版包名为 `app.apbettermap.mobile.release`，正式 APK 内含完整的离线基础地图。已由此前版本导入到应用私有目录的地图、筛选、足迹和路线进度仍优先使用，并会在更新时保留。开发版使用 `app.apbettermap.mobile` 包名，两种安装可共存。升级公开版时请使用正式签名的 APK。

## 准备个人地图包

1. 在 Windows 上运行电脑版 APbetterMap，准备好点位和图标素材。依次打开新芽山谷、弗利斯城邦和夏露露村，等底图加载完成。确认安装目录下有 `maps/poi` 和 `maps/cache`。[电脑版下载](https://github.com/KaCarl19/APbetterMap/releases)
2. 下载并解压本分支的完整源码，在包含 `android`、`bsm` 和 `assets` 的仓库根目录打开 PowerShell。准备 Python 3.12 或更新版本。[完整源码](https://github.com/lenbour1/APbetterMap-for-Android/archive/refs/heads/main.zip)
3. 将下面的安装路径换成第 1 步包含 `maps` 的目录，运行两条命令。

```powershell
python -m pip install numpy opencv-python zstandard
python android/tools/prepare_atlas.py --install "D:\Games\APbetterMap" --extra-icons --output ".\APbetterMap-personal.zip"
```

`--extra-icons` 会在电脑上从素素地图获取补充图标和点位对应关系，用于显示奇波头像、区分对决对手、补全挑战和卷册名称。离线制作可省略这个参数，此时图例和分类依赖已有的电脑版素材。已有同名 ZIP 时请换一个输出文件名。生成的地图包仅供本人非商业使用，请勿上传到公共仓库或二次分发。

如果提示缺少地图缓存，请检查 `maps/cache` 下的 `xysg_z7_d2.png`、`fls_z7_d2.png`、`xll_z7_d2.png`。若出现「导入失败」，请确认选择的是制图脚本生成的完整 ZIP，且手机有足够的可用空间。源码包、电脑版发布包和路线包各有不同的用途。

## 手机定位

1. 在游戏里横屏游玩，把左上角小地图设为「锁定方向」。
2. 回到星原随行，点「悬浮定位」，允许悬浮窗并确认系统屏幕共享。支持单应用共享的系统可直接选择《蓝色星原》。
3. 切回游戏，让小地图完整可见。浮窗显示地图区域且中心点随移动更新，表示已经定位。若一直等待小地图，轻点浮窗，从底栏最右侧的「悬浮窗设置 → 校准小地图」进入，调整圆心和半径后保存。
4. 结束时轻点浮窗，在右上角点红色 ×。暂停按钮可临时停止处理，暂停期间进入校准只读取一帧预览，关闭校准后继续保持暂停。

定位和图标识别在手机本机进行。应用通过 Android MediaProjection 读取画面，处理左上角小地图区域，保存点位、足迹和进度。导入地图后可离线使用，日常定位无需电脑或局域网。外部项目和工坊链接由浏览器打开。

点右上角「定位设置」或打开「悬浮窗设置」，用「采样更新频率」滑块选择每秒 1–8 次，默认 2 次。两处设置即时同步，旧版的省电、均衡、流畅会沿用为 1、2、4 次。当前有效频率显示在滑块下方，画面供应、搜索和识别耗时会影响实际速度。系统省电或温控期间上限为每秒 1 次。静止时复用地形匹配结果，同时按设定频率读取人物朝向。

### 定位精度与方向稳定

地形匹配会跳过小地图上的高亮图标遮挡，静止判断同时检查前后两帧的遮挡。人物箭头单独提取中心金色连通区域，结合主轴、尖端形状和置信度判断方向，使用环绕角平滑。超过 80° 的突变需要第二帧确认，原地快速转身可能有一拍确认延迟。[1€ filter 参考](https://gery.casiez.net/1euro/)

箭头不清晰时，使用最多 12 个、最近 2.2 秒的位置拟合移动方向。位移、速度和拟合残差均达标后才使用这个方向。短暂丢失定位时保留朝向记忆并收起预测，换区、传送或长时间丢失会重置。图标完全遮住中心或地形缺少特征时，界面会显示等待恢复。

「地图外观 → 人物 → 短程轨迹预测」控制预测提示点，最多向前显示 0.55 秒、6 米。提示点只参与绘制，足迹与路线进度使用实际定位。提高采样频率能缩短两帧之间的时间，识别精度仍受小地图缩放、遮挡和画面清晰度影响。[Android 画面采集](https://developer.android.com/media/grow/media-projection) · [最新帧读取](https://developer.android.com/reference/android/media/ImageReader#acquireLatestImage())

## 软件更新与关于

点右上角设置图标，打开「软件更新」，选择「国内加速 · gh-proxy.com」或「GitHub 官方源」，再点「检查更新」。系统会记住上次选择。首次使用还没导入地图时，也可以从导入页打开「软件更新」。

网络权限用于手动查询公开版的版本号和 SHA-256。点击下载后由浏览器打开所选来源的 APK 链接。国内加速使用第三方镜像，安装前可在发布页核对校验文件。公开版与个人体验版独立安装，各自保存地图和进度。[GitHub 发布页](https://github.com/lenbour1/APbetterMap-for-Android/releases)

「设置 → 关于」显示本机安装版本、安卓 GitHub 仓库、上游项目和作者致谢。点击「素材来源与致谢」可查看地图、点位、路线和图标的来源与许可。

## 筛选和地图标记

点右侧「筛选图层」展开分类。菜单只列出当前地图有点位的图层。可以选整组、清空组、全选或全不选，点「应用」保存。点「取消」放弃本次选择。

- **宝箱与收集** 包括各类宝箱、刷新候选、星律、乌咪、观景点和阅读物。
- **挑战与解谜** 包括挑战、奇波解谜、元素机关和场景玩法。
- **奇波与生物** 包括可捕捉奇波、奇波对决、普通生物、奇波蛋和投食点。
- **地区首领** 按首领名称显示对应头像和图框。
- **传送与设施** 包括星脉节点、简易节点、商店和旅行商人。
- **野外采集** 按矿石、树木、药材、花卉、食材等分类。
- **资源建筑** 包括伐木场、矿场、采集小屋和修复点。
- **任务与互动** 包括 NPC、支线任务、地区委托和交互点。

想单独找一种奇波时，先点「全不选」，展开「奇波与生物」，点「可捕捉奇波」右侧的「细分」，搜索并勾选名称，再点「确定」和「应用」。已筛选时点右侧的数量可再次修改。多种奇波共用同一刷新点时，按选中物种显示头像，位置只计一次。部分普通生物和场景点位沿用通用图例。

## 跑图与足迹

- **路线引导**　点右侧「跑图路线」选择预设路线和路线段。也可以从「社区工坊」下载文件后点「导入路线」。支持 APbetterMap 的 `.apbroute.json` v1/v2、OK-AP 路线 ZIP v3 和巡游 ZIP/JSON v1。跟随地图上的线和目标点自行移动，可从最近点开始、暂停或继续、切换点位和路线段。重启后可恢复当前进度。[OK-AP 创意工坊](https://ok-ap-workshop.longersausage.com/)
- **到达判定**　普通点半径为 7 米。段尾默认 14 米，可在「地图外观 → 引导线 → 段尾到达半径」调为 5–40 米。两张地图绘制相同世界半径的终点光圈，判定采用该光圈范围。连续定位的行进线穿过终点范围也算到达，连续窗口最多 2.5 秒。暂停、丢失定位或换区会断开前后两次位置。
- **足迹**　点底部「足迹 → 查看本区足迹」查看经过的地方。覆盖区域由轨迹和设定半径估算，游戏内的实际扫描范围仍受场景影响。
- **清除全部足迹**　在底部「足迹」里点「清除全部足迹」，确认后清除三张地图的轨迹线和足迹范围。特殊奇波标记、挑战与解谜记录和路线进度会保留。开启「自动记录轨迹」时，后续移动会继续留下新足迹。
- **每天自动清除足迹**　默认关闭。在「足迹」里开启后，从下一个手机本地时间 00:00 开始，每天清除一次全部地图的足迹。应用关闭期间跨天，下一次打开时补清。
- **特殊奇波**　连续识别到相应标志后统一标记闪光、异色和星彩。标志贴边时用金色箭头提示方向。首次确认新目标时请求短震动，可在「足迹 → 发现特殊奇波时震动」关闭。
- **挑战与解谜**　默认开启「自动记录挑战与解谜」。在游戏小地图内连续三次匹配到点位图标和它右下角的绿勾后，点「足迹 → 本区挑战与解谜记录」可回看或撤销。撤销后会保留手动选择。图层菜单可切换「隐藏已完成」。
- **识别范围**　挑战、探索挑战、奇波解谜、水雷风解谜、元素祭坛和场景玩法按地图包提供的图标匹配。图标贴边、相互遮挡或缺少对应模板时会跳过。

## 悬浮地图与外观

拖动地图可移动浮窗，拖动左下角或右下角可缩放。轻点地图可显示或收起菜单。启用「4 秒后隐藏菜单」时，菜单和两个缩放提示会一起隐藏。悬浮窗设置提供横向、方形细框、圆形细框和透明度调节。透明度同时作用于地图、边框、方位字和缩放提示。

在右上角「设置 → 地图外观」或「悬浮窗设置 → 地图外观」中使用同一套色盘和 RGB 滑杆。点「应用」后两张图一起更新。轨迹和引导线可调线宽，足迹范围可调半径和浓度，也可以直接选 35、80、100 米。两张图可以独立缩放，所以同一半径在屏幕上占的像素数会随比例变化。

「地图外观 → 人物」提供箭头、圆点、圆环、十字和菱形。触发彩蛋后，可从设置中的「UI 设置」启用像素探险与密叶、细枝边框。设置菜单、列表、输入框、开关和弹窗使用同一套主题，关闭后恢复默认外观。

## 编译

验证环境使用 JDK 21、Gradle 9.4.1、Android Gradle Plugin 9.2.0 和 Android SDK 36，Java 源码级别为 17。在仓库根目录用已安装的 Gradle 构建。

```powershell
gradle -p android :app:assembleDebug
gradle -p android :app:assembleRelease :app:lintRelease
```

APK 输出到 `android/app/build/outputs/apk/`。自行构建的 release 产物需要使用自己的签名。地图制作工具位于 [tools/prepare_atlas.py](tools/prepare_atlas.py)，图例映射位于 [tools/atlas_icons.py](tools/atlas_icons.py)。

### 编译 Rust 足迹内核

应用用 Rust 计算密集轨迹的覆盖范围。界面、地图、数据库和采集服务使用 Android 原生组件。首次载入或更改半径时后台重算，新增线段会合并进当前结果。缺少对应架构的库时由后台 Canvas 绘制。

构建带加速库的 APK 时，先配置 Rust、Android NDK 和 cargo-ndk。在仓库根目录运行以下 PowerShell 命令，再执行上面的 Gradle 构建。NDK r27 可通过链接器选项生成兼容 16 KB 内存页的动态库。

```powershell
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
cargo install cargo-ndk --locked
Push-Location android/trail-coverage
$env:RUSTFLAGS = "-C link-arg=-Wl,-z,max-page-size=16384"
cargo ndk -p 29 -t arm64-v8a -t armeabi-v7a -t x86_64 -t x86 -o ../generated/jniLibs build --release --locked
Pop-Location
```

Gradle 会从 `android/generated/jniLibs/<ABI>/libtrail_coverage.so` 打包动态库。源码和依赖版本见 [trail-coverage](trail-coverage)。

## 素材来源与致谢

- **KaCarl19 / APbetterMap**　提供地图数据结构、坐标基准、资源来源说明和预设路线。上游将代码用途说明为个人学习参考，素材另按各自来源的条款使用。[上游说明与鸣谢](https://github.com/KaCarl19/APbetterMap#-鸣谢)
- **蓝色星原：旅谣 WIKI**　新芽山谷和弗利斯城邦底图瓦片。[B 站 Wiki](https://wiki.biligame.com/ap)
- **星原档案室**　夏露露村底图、互动点位、区域轮廓与名称。[星原档案室](https://promilia.wiki/)
- **素素地图**　游戏图标和补充点位资料。安卓制图工具按区域、点位编号和名称合并分类，对部分头像和图框进行叠加。素材遵循署名、非商业性使用条件，游戏图片版权归上海蛮啾。[素素地图](https://lsxy.susudesu.com/) · [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/deed.zh-hans)
- **故障杭州人**　上游根据视频整理的完整扫图、极简扫图、首领和幻蝶与影蝠路线。[原视频](https://www.bilibili.com/video/BV1Db1rzeEpw/)
- **OK-AP 和工坊作者**　社区路线与巡游文件格式、各自发布的路线内容。应用导入路线数据，跑图由玩家操作。[OK-AP](https://github.com/longer-sausage/ok-ap) · [工坊说明](https://github.com/longer-sausage/ok-ap/blob/main/docs/workshop.md)
- **Lucide**　操作栏等界面图标。[许可全文](app/src/main/assets/Lucide-LICENSE.txt)
- **AzurPilot**　识别与性能测试思路参考。[项目主页](https://github.com/wess09/AzurPilot)
- **Xaero’s Minimap**　方形、圆形小地图布局参考。[模组介绍](https://www.mcmod.cn/class/1701.html)

《蓝色星原：旅谣》由积咪网络开发、蛮啾网络发行。游戏画面和美术资源归各自权利人所有。可通过「设置 → 关于 → 素材来源与致谢」查看分组说明和上游原文。

## 相关项目

供查阅的同类项目有 [ok-kibo](https://kacarl19.github.io/ok-kibo/)、[AzurAssistant](https://github.com/1848639272/AzurAssistant) 和 [AzurPromiliaCopilot](https://github.com/X-Zero-L/AzurPromiliaCopilot)。
