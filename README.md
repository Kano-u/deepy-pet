# 小鲸鱼（Deepy Pet）

从 DSH-Go 项目的桌宠提取并改写的**独立 Android 悬浮宠物**。  
不依赖 Flutter、DSH 服务或电脑，安装后是一只可以悬浮在任意 App 上的像素小鲸鱼（也内置了鲸娘、小粉鱼，并支持导入自定义宠物包）。

## 已实现功能

- 悬浮窗：在其他 App 上层显示，可连续拖拽、松手吸附屏幕边缘、按速度甩边、拖到「×」隐藏
- 拖动：按下到拖动连续跟手，反向/快速短拖不冻结、不跳变；支持双击、长按菜单、取消手势恢复
- 自动缩边（默认关闭）：在「App 外显示」卡片中开启后，闲置 30 秒或快速横甩（1200 px/s）会缩到屏幕边缘藏起半个身子；偶尔用 8° 倾斜探头；单击可拉回完整停靠
- 互动：单击左右反应、双击 tickle、长按弹出菜单（换宠物 / 藏起来 1 小时 / 宠物设置）
- 状态：思考、工作、举手、睡觉 / 唤醒、随机待机、游走、变淡、气泡
- 大小：小 / 中 / 大 / 自定义（15–90dp）
- 安静模式（只做动作不冒气泡）、显示时机（有事时 / 一直显示）、闲置变淡
- 隐藏：拖到「×」或菜单「藏起来 1 小时」，支持设置页「今天不再显示」与「立即显示」恢复
- 宠物包：内置 Deepy 小鲸鱼、鲸娘、小粉鱼；支持导入 zip 宠物包与删除已导入宠物
- 前台服务保活 + Android 13+ 通知权限处理

> 注：宠物包里的睡觉 / 唤醒 / 游走素材是独立动画素材，不会都作为自动触发状态。

## 构建

环境：JDK 17、Android SDK Platform 36、Gradle 9.7.1（AGP 9.1）。最低支持 Android 15（API 35），`targetSdk 35`，`compileSdk 36`。

```bash
cd D:/2/pet
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

APK 输出：`app/build/outputs/apk/debug/app-debug.apk`。  
单元测试位于 `app/src/test/java/com/deepy/pet/pet/PetInteractionTest.kt`（JUnit 4，共 9 个用例，当前全部通过），覆盖拖动阈值/位移、坐标换算、安全区、停靠、速度阈值、闲置缩边时机、打断状态、拖拽隐藏判定与显示策略。

## 安装与首次授权

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

打开「小鲸鱼」后：

1. 在设置页打开 **App 外显示** 开关。
2. 按提示进入系统「显示在其他应用的上层」页面，允许小鲸鱼。
3. Android 13+ 会再请求通知权限（用于悬浮窗前台服务通知）。
4. 返回后回到桌面或其他 App 即可看到小鲸鱼。

> 在设置页前台时桌宠默认不在 App 内显示，回到桌面或其他 App 即可看到悬浮窗。  
> 部分国产 ROM 还需要在系统设置里允许「后台运行 / 自启动」，否则省电策略可能回收前台服务。

## 使用

- **拖动**：按住鲸鱼拖到任意位置；松手后自动吸附到最近的屏幕边缘，保留相对屏幕高度；快速横甩会按方向吸附边缘。
- **单击**：点左半身 / 右半身会有左右反应；快速双击触发 tickle；缩边状态下单击会拉回完整显示。
- **长按**：打开菜单，可换宠物、藏起来 1 小时、进入设置。
- **自动缩到屏幕边缘**：设置页「App 外显示」→ 开关（默认关闭）。开启后闲置 30 秒或快速横甩会藏起半个身子并偶尔探头；关闭会立即恢复完整停靠。
- **藏起来**：拖到屏幕上的「×」即隐藏；在设置页开启「今天不再显示」可在次日恢复，或点「立即显示」恢复并记住上次停靠位置。
- **睡眠 / 变淡**：长时间无操作会睡觉，叫醒即可恢复；开启「闲着时变淡」后闲置 10 秒会变淡但不移动位置。

## 导入自定义宠物

设置页 → 宠物卡片中的「导入」，选择一个 zip。zip 内需要包含 `pack.json` 和序列帧 PNG（目录结构参考 `docs/design/pets.md` 或从 `assets/pets/` 中任一内置包复制修改）。导入的宠物保存在应用私有目录 `files/pets/<id>/`，在宠物选择页长按可删除。

## 目录结构

```
app/src/main/java/com/deepy/pet/
  MainActivity.kt          设置页宿主、权限回调、导入文件选择
  data/                    PetPrefs、PetLibrary、PetImporter
  pet/                     PetPack、PetFrames、PetSprites、FrameClock、PetRuntime、
                           DragPolicy、EdgeSnap、EdgePeek、OverlayPolicy、OverlayMachine
  overlay/                 PetOverlayEngine、PetOverlayService、PetOverlayBubble、
                           PetMenuView、PetDismissTargetView
  ui/                      PetSettingsView、PetPickerView、PetPreviewView、SegmentView、UiKit
app/src/main/assets/pets/  内置宠物包（deepy-whale、whale-girl、pink-fish）
app/src/test/java/         纯 Kotlin 规则单元测试
docs/design/               设计文档
```

核心悬浮逻辑按原 DSH-Go 宿主层行为改写，去掉了 Flutter 插件、DSH 服务、语音 / 截图 / companion 等外部依赖。

## 已知限制与验证情况

- 悬浮窗无法显示在锁屏、系统安全界面及部分全屏系统页面之上，这是 Android 限制。
- 已通过 `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`，并安装到 Android 15 真机 OPPO PJX110（adb 串号 `4bbd4234`）。
- 已在真机上验证：升级后保留原宠物/大小/停靠/显示设置，新增「自动缩到屏幕边缘」开关默认关闭且位于「App 外显示」卡片内；桌宠在桌面/其他 App 正常显示，在设置页前台隐藏；窗口拖动可连续跟随、反向移动、松手停靠，拖动时出现「×」目标窗口。
- 其余完整真机矩阵项（多宠物尺寸、极限旋转/安全区、气泡安静模式完整流程、长时间缩边/探头计时等）尚未在本次自动化验收中逐项执行，需后续人工复核。
- Lint 仍有若干提示级 warning（未使用资源、系统 inset 资源提示等）。

## 致谢

宠物素材与核心交互灵感来自 DSH-Go 项目的桌宠实现及 DSH-TUI 内置像素宠物包。
