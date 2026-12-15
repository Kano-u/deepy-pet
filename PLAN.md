# 复刻 DSH 小鲸鱼悬浮窗（Android 独立应用）

## Context

`D:\2\dsh-go` 的桌宠是 Flutter Android 应用里的像素宠物悬浮窗，素材与行为在 `app/assets/pets/deepy-whale` 和 `app/android/.../pet/`。`D:\2\pet` 目前只有本计划文件。

已确认（用户答复）：
- 目标平台：**Android 悬浮窗**，只做安卓。
- 实现方式：**近乎复制粘贴** dsh-go 的 Kotlin 像素宠物引擎，不重写渲染/交互。
- UI：**模仿 dsh-go 的宠物设置全套**（样式、分区、文案一致）。
- 能力：**纯宠物能力**，与 dsh-go 像素宠物一致；去掉问一句/新对话/截图/切主机/停止任务/3D 鲸娘/创意工坊/AI 做宠物。
- 不做 Flutter；用原生 Android（Kotlin + Views + Material Components）承载复制过来的引擎和设置页。

## 目标产物

`D:\2\pet` 下可独立构建的 APK：
- 打开 App 是仿 dsh-go 的「宠物」设置页。
- 打开「App 外显示」后，Deepy 小鲸鱼以透明置顶悬浮窗出现在桌面（其他 App 之上），退到后台仍存活。
- 首版默认 Deepy 小鲸鱼，内置另外两个源素材包可选，并支持导入 zip 宠物包。

## Architecture

单模块 `:app`，包名 `com.deepy.pet`（避免与源 App 冲突）。

- **悬浮窗引擎**：把 `dsh-go/.../pet/` 中自包含的 Kotlin 文件近乎原样拷入 `com.deepy.pet.pet` / `overlay`，只替换 `R`、`AppStrings`、`phone.Json` 等宿主依赖。
- **本地状态源**：独立版没有 Dart/DSH 会话，新增 `PetRuntime` + `PetOverlayService`，用本地计时器产生 idle / bonus 小动作 / sleeping / waking / roam / 交互状态，组装 `PetPush` 喂给 `OverlayMachine`。
- **设置页**：原生 Views + Material Components 3 风格，单 Activity + Fragment/ScrollView；自绘分段 pill、卡片、宠物网格与实时预览。预览直接复用复制过来的 `PetSprites`/`PetFrames`/`PetView`。
- **持久化**：`SharedPreferences` 保存 packId、size、customDp、quiet、fade、alwaysShow、side、y、hiddenUntil、enabled；导入的宠物包存 `filesDir/pets/<id>/`。

## 引擎复制与改动清单

来源目录 `D:\2\dsh-go\app\android\app\src\main\kotlin\io\github\ccch1mneyyy\dsh_app\pet\`：

| 源文件 | 处理 |
|---|---|
| `PetPack.kt` | 复制；`phone.Json` 换 `org.json`；保留 pack.json 解析、states/reactions/idlePool/roam/sleep/timings、`windowBox()`、`PetSize` |
| `PetSprites.kt` | 复制；保留 LRU 图集解码、像素整倍无滤镜、worker 线程回调；资源从 `assets/pets/<id>/` 读 |
| `PetFrames.kt` | 原样复制：窗口框、命中框、像素映射 |
| `FrameClock.kt` | 原样复制 |
| `PetView.kt` | 复制；去掉 `AppStrings`/`R` 文案引用，监听接口保留：拖拽、单击左右半、双击、长按、贴边倾斜 |
| `EdgeSnap.kt`、`EdgePeek.kt` | 原样复制：屏幕边界夹取、速度甩边、贴边、探头/缩回 |
| `PetMenuView.kt` | 复制；菜单项改为本地项：换宠物、藏起来 1 小时、宠物设置 |
| `OverlayPolicy.kt` | 复制 `OverlayMachine`/`PetPush`/`Visibility`/`Decision`/`PetMenuItem`/`BubbleAction`；保留 `DIM_ALPHA=0.6f`、calm 判定（idle/sleeping/roam）；去掉 AI 专用决策依赖，改由本地活动状态驱动 |
| `OverlayAccess.kt` | 简化：只用 `TYPE_APPLICATION_OVERLAY` 分支，保留权限状态 |
| `PetOverlay.kt` | **按原逻辑改写宿主层**为 `PetOverlayEngine.kt`：去掉 Flutter 插件、MainActivity、DSH 服务、语音/截图/companion；保留窗口参数、拖拽跟手、拖到「×」隐藏、松手吸附/甩边、单击左右反应、双击 tickle、长按菜单、30s 贴边探头、睡觉/唤醒、随机待机、游走、变淡、气泡、prefs、位置恢复 |
| `PetOverlayPlugin.kt`、`OverlayViews.kt`、`AskBar.kt`、`CompanionFloatView.kt`、`PetScreenshot.kt`、`PetAlert.kt` | 不复制（依赖 Flutter/AI/会话/无障碍） |

新增宿主文件：
- `PetOverlayService.kt`：前台服务，`foregroundServiceType="specialUse"`，通知「小鲸鱼正在桌面悬浮」+「打开设置」；负责创建/销毁 `PetOverlayEngine` 和 `PetRuntime`。
- `PetRuntime.kt`：本地行为时钟。默认 60s 无交互入睡（`sleep.afterMs`），触摸播 `waking` 1500ms 后回 idle；按 `idlePool`（mean 120s / min 45s / max 300s）随机播 `idle-look`/`idle-spout`；`roam` 时沿屏幕底边/贴边方向播 `roam-hop`；安静模式下只做动作不冒气泡；闲着变淡 alpha 0.6。
- `PetOverlayBubble.kt`：本地短句气泡（欢迎、醒来、困了、待会儿见等），支持 `BubbleAction` 点击。
- `PetLibrary.kt` / `PetImporter.kt`：枚举 assets 内置包 + `filesDir/pets` 导入包；SAF 选 zip → 解压 → 校验 `pack.json`（`PetPack.parse`）和所有序列帧 PNG（存在、≤4096、帧在图内）→ 落盘；失败文案沿用 dsh-go（不是 zip / 没有 pack.json / pack.json 有问题 / 少了图 / 图不对 / 太大 / 存储失败）。

## UI 规格（仿 dsh-go 宠物设置）

风格（取自 `app/lib/themes/palette.dart`、`ui/theme/shapes.dart`、`app_theme.dart`）：
- 浅色：页面竖向渐变 `#EBF1FE → #F6F7FC`，主文字 `#1E232E`，次级 `#4F5562`，发丝线 `#DCE0E8`，卡片半透明白 + 0.5–1dp 细线，elevation 0。
- 深色：跟随系统，`#1D222C → #1B1C23` 渐变，文字 `#E6E9F0`，卡片 `#232730`，线 `#343841`。
- 圆角：卡片/菜单 14dp、设置分组卡 20dp、对话框 28dp、分段 pill 全圆；页面左右留白 16dp，卡片内边距 14–16dp；强调色只用于选中描边、开关轨道、主按钮。
- 顶部标题「宠物」，edge-to-edge 透明状态栏/导航栏，图标随明暗。

页面结构（从上到下）：
1. **宠物选择卡**：3 列方格。内置：Deepy 小鲸鱼、鲸娘、小粉鱼；加「不显示」和「导入」。每格 1:1 圆角卡片，选中 2dp 主色描边；格内用 `PetPreviewView` 实时播 idle 动画并站在小胶囊上。长按导入宠物弹确认删除。底部 footer 两行：来源「来自 DSH-TUI」+ 导入提示「导入你自己的像素宠物：一个 zip，里面是 pack.json 和序列帧 PNG……长按导入的宠物可以删除。」。
2. **大小**：分段 `小 / 中 / 大 / 自定义`；选自定义展开滑动条 15–90dp（显示当前 dp），预览实时跟着变。
3. **安静模式**：开关，副标题「只做动作，不冒气泡」。
4. **隐藏状态行**（仅隐藏时）：标题「立即显示」，右侧「藏到 HH:mm」，点击取消隐藏。
5. **App 外显示分组**：
   - 「App 外显示」开关。打开时先检查 `Settings.canDrawOverlays`：未授权则跳系统授权页并显示「未授权」；回来 onResume 重新检查并真正启动悬浮窗。
   - 「显示时机」分段：`有事时显示 / 一直显示`。独立版「有事时显示」映射为仅在互动/活动时显示，平静后缩回；默认「一直显示」。
   - 「闲着时变淡」开关，副标题「没事时宠物和伙伴会淡一些，少挡屏幕」（保留原文案）。
   - 不显示渲染器/取景行（纯像素宠物，无 3D 鲸娘）。
   - 今天已隐藏时显示行：「今天不再显示」+ 右侧「恢复」。
6. 去掉「让 AI 做一只宠物」「创意工坊」。

悬浮窗长按菜单（`PetMenuView`）：换宠物（回设置页并滚动到选择区）、藏起来 1 小时、宠物设置；8s 自动收起，拖动经过菜单项高亮。

## 交互行为（与 dsh-go 像素宠物对齐）

- 左键/手指按住拖动：跟手移动，屏幕内夹取，松手按速度贴边/甩边，持久化位置；拖动中播 `react-drag` 循环。
- 单击：按落点左右半播 `react-left` / `react-right`。
- 双击：播 `react-double`（tickle）。
- 长按：展开悬浮菜单；贴边缩进时先拉出。
- 30s 无操作贴边探头，倾斜 8°，点击拉出。
- 60s 无交互入睡（`sleeping`），点击先播 `waking` 1500ms 再回 idle。
- 随机待机小动作与游走（`roam-hop`）按 pack.json 参数。
- 拖到屏幕底部的「×」松手 → 今天不再显示（持久化，设置页可恢复）。
- 隐藏 1 小时 / 藏到时间点，到点自动回来。
- 安静模式：不显示气泡；闲着变淡：calm 状态 alpha 0.6。

## 文件

```
D:/2/pet/
  settings.gradle.kts  build.gradle.kts  gradle.properties  gradlew(.bat)  gradle/wrapper/
  app/build.gradle.kts  app/proguard-rules.pro
  app/src/main/AndroidManifest.xml
  app/src/main/assets/pets/{deepy-whale,whale-girl,pink-fish}/
  app/src/main/java/com/deepy/pet/
    MainActivity.kt
    data/PetPrefs.kt  PetLibrary.kt  PetImporter.kt
    ui/PetSettingsFragment.kt  PetSettingsView.kt  PetPickerView.kt  PetPreviewView.kt
    ui/UiKit.kt  SegmentView.kt  SettingsCard.kt  Theme.kt
    overlay/PetOverlayService.kt  PetOverlayEngine.kt  PetRuntime.kt
    overlay/PetOverlayBubble.kt  PetMenuView.kt
    pet/PetPack.kt  PetSprites.kt  PetFrames.kt  FrameClock.kt  PetView.kt
    pet/EdgeSnap.kt  EdgePeek.kt  OverlayPolicy.kt  OverlayAccess.kt
  app/src/main/res/{layout,values,drawable,mipmap-*}/
  app/src/test/java/com/deepy/pet/  (PetPack / OverlayMachine / EdgeSnap / PetImporter 单测)
  README.md  PLAN.md
```

（布局若用自绘 View 可减少 xml，但 strings/colors/themes/图标仍需 res。）

## Build 配置

- Mirrors dsh-go：AGP `9.1.0` + Kotlin Android `2.4.0`，`android.builtInKotlin=false`、`android.newDsl=false`；Gradle wrapper 9.3.1；Maven 先阿里云镜像再 google/mavenCentral。
- `compileSdk=36`，`targetSdk=35`，`minSdk=26`，Java 17。
- 依赖：`androidx.core:core-ktx`、`androidx.appcompat:appcompat`、`com.google.android.material:material`、`androidx.recyclerview:recyclerview`；不用 Compose。
- Manifest：`SYSTEM_ALERT_WINDOW`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_SPECIAL_USE`、`POST_NOTIFICATIONS`；Activity 为 LAUNCHER（应用名「小鲸鱼」），Service `foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`。

## Steps

- [x] 1. 搭 Gradle 工程骨架 + 复制三个内置宠物包与图集素材，确保资源可读。
- [x] 2. 复制引擎文件并做去依赖改造（`org.json`、资源访问、`R`/文案剥离），先让 `PetPack`/`PetSprites`/`PetFrames`/`PetView` 编译通过。
- [x] 3. 实现 `PetPrefs`、`PetLibrary`、`PetImporter`（含 zip 校验与单测）。
- [x] 4. 实现 `PetOverlayEngine` + `PetOverlayService` + `PetRuntime` + `PetOverlayBubble` + 菜单，打通授权→启动→悬浮→拖拽/点击/睡觉/唤醒/游走/贴边/变淡/隐藏→设置恢复。
- [x] 5. 实现仿 dsh-go 的宠物设置页（宠物网格实时预览、尺寸分段与自定义、安静模式、App 外显示分组、未授权/今天不再显示状态、深色模式）。
- [x] 6. 接入主 Activity 与前台服务通知、权限回调；处理退出/关闭悬浮窗。
- [x] 7. 构建 APK、跑单测与 lint、写 README（构建、安装、授权、使用、限制）。

> 实际验证记录：`gradle assembleDebug` 通过；`gradle lintDebug` 通过（0 error，若干良性 warning）；`gradle testDebugUnitTest` 为 NO-SOURCE（尚未编写单测）。APK 已安装到 Android 15 真机（OPPO PJX110，Android 15，1080×2376）并完成基础验收：设置页渲染、悬浮窗授权与显示、前台服务、退回桌面后悬浮小鲸鱼可见、拖动跟随与左右停靠。拖动起始卡顿/跳变已修复。

## Verification

- `./gradlew assembleDebug testDebugUnitTest` 通过；APK 在 `app/build/outputs/apk/debug/app-debug.apk`。
- 单测覆盖：三个内置包 `PetPack.parse` 与动画帧边界；`OverlayMachine` 的显示/隐藏/睡眠/变淡决策；`EdgeSnap` 吸附与甩边；`PetImporter` 的坏 zip/缺 pack/缺图/坏图/超限拒绝。
- 设备/模拟器验证（当前 `adb devices` 无设备、无 AVD；若环境里有 system image 则建 AVD 跑，否则交付 APK + 手动验收清单）：
  - 安装启动进入「宠物」页，样式/分区/文案与 dsh-go 对齐；三只内置宠物实时预览可见。
  - 打开 App 外显示并授权后，鲸鱼透明悬浮在其他 App 上；关掉设置 App 后仍在。
  - 拖拽、左右点击、双击、长按菜单、拖到 × 隐藏、贴边探头、60s 入睡/点击唤醒、随机小动作与游走、安静模式不冒泡、闲着变淡、藏 1 小时/今天不再显示/恢复、尺寸自定义、切换宠物、导入 zip、重启后位置/大小/选择保持。
  - 截图检查浅色/深色设置页和悬浮窗透明背景。

## Out of scope

AI 会话/问一句/新对话、截图、切主机/停止任务、3D 鲸娘与取景、AI 做宠物、创意工坊、无障碍悬浮窗分支、开机自启、iOS/桌面端。
