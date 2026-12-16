# PLAN — 鲸鱼式跳跳游走 + 开关

## Context
用户要求：「添加宠物动作。像鲸鱼一样一跳一跳，四处在屏幕活动。并给这个功能一个开关键」。目标是在现有桌宠悬浮窗上增加一个**默认关闭**的「跳跳游走」功能：开启后宠物每隔一段时间像鲸鱼一样跳到屏幕安全区内的随机位置，关闭后完全停止。

现状：
- 三个内置宠物包的 `pack.json` 已定义 `roam` 动画（`deepy-whale` 的 `roam-hop`、`pink-fish`/`whale-girl` 的 `swim`），`PetPack.kt:309` 已解析 `ref(it, "roam")`，`states` 中含 `"roam"`；但运行时从不播放它。
- `PetFrames.kt:114-118` 与 `PetPack.kt:189` 明确跳过 roam（设计文档原规则「悬浮窗不游走」），需按新开关有意识地推翻这条规则。
- 引擎已有移动能力 `PetOverlayEngine.animateRest(target, duration, onEnd)`，几何能力 `EdgeSnap.minX/maxX/minY/maxY`、`PetFrames.restOf`，以及设置开关 + 即时刷新模式（`interactionRow` → prefs → `PetOverlayService.refresh(activity)`）。

用户确认（m00051）：默认关闭；全屏安全区内随机游走；稀疏定时跳跃；开关放在设置页。

## Approach
1. **开关**：在 `PetPrefs` 加 `roamEnabled`（默认 `false`，新 key `roam_enabled`），在设置页「互动与显示」分组加一行开关，沿用 `interactionRow(...)` 与 `PetOverlayService.refresh(activity)`；关闭时引擎立即取消进行中的游走并停止后续调度。
2. **游走调度**：在 `PetOverlayEngine` 内实现引擎本地漫游器（不新增运行时状态机）：仅当 `prefs.roamEnabled && animationsOn() && !dragging && menu/bubble/reaction 均不存在 && 当前可见` 时，闲置后稀疏（约 15–40 秒随机）触发一次跳跃；跳跃期间抑制自动缩边；落点用 `EdgeSnap.minX/maxX/minY/maxY` 在安全区内随机取点，并用 `PetFrames.restOf` 修正为 rest 坐标。
3. **跳跃表现**：用 `PetPlayer.react(roamAnim, loop = true, now)` 播放包里的 roam 动画；用 `animateRest` 在约 700 ms 内把宠物从当前位置移到新落点；保留 `PetFrames` 现有的 `frameFor` 动画尺寸切换逻辑，不需要复杂抛物线轨迹（动画本身是跳跃循环，位移采用起点→终点的平滑移动，近似「一跳一跳」）。
4. **帧格兼容**：`PetFrames.of(...)` 取消无条件跳过 roam（内置包的 roam 帧格都不大于现有 wide box，内存/窗口开销可忽略）。不做 `roam.faces` 翻转变换（新增渲染复杂度，内置动画均为跳跃/游泳循环，方向性不影响效果）。
5. **互斥与生命周期**：开关键关闭 / `refresh(reloadPack)` / `destroy()` / 配置变更 / 开始拖拽时调用 `cancelRoam()`（`player.endReaction()` + `cancelMove()` + 清空调度）；气泡、菜单、交互反应出现时跳过或延后本次游走；reduce motion 下不游走。

## Files to modify
- `app/src/main/java/com/deepy/pet/data/PetPrefs.kt` — 新增 `K_ROAM_ENABLED = "roam_enabled"` 与 `var roamEnabled: Boolean`（默认 false）
- `app/src/main/java/com/deepy/pet/ui/PetSettingsView.kt` — 在 `buildInteractionSection()` 增加 `roamSwitch`（`interactionRow`，回调写 prefs 并 `PetOverlayService.refresh(activity)`），`refreshUi()` 同步勾选状态
- `app/src/main/res/values/strings.xml` — 新增开关标题/副标题字符串（如 `roam_hop`、`roam_hop_hint`）
- `app/src/main/java/com/deepy/pet/overlay/PetOverlayEngine.kt` — 核心：游走调度、随机落点、roam 动画播放、`cancelRoam()`、与 tuck/drag/refresh/destroy 的互斥
- `app/src/main/java/com/deepy/pet/pet/PetFrames.kt` — 移除 `skipStates = setOf("roam")`，让 roam 动画纳入 grown 帧格
- `docs/design/pets.md` — 更新「悬浮窗不游走」相关描述，注明新开关默认关闭、开启后的行为（若需保持文档与实现一致）

## Reuse
- `PetOverlayEngine.animateRest(target, duration, onEnd)` — 平滑位移，复用其 `moveAnim` 取消逻辑
- `PetOverlayEngine.scheduleNext(decision, now)` / `evaluate()` — 接入现有唤醒调度，roam 触发后刷新 decision
- `EdgeSnap.minX/maxX/minY/maxY(area, ...)`、`PetFrames.restOf(...)` — 计算安全区内随机落点
- `PetPlayer.react(..., loop = true, now)` / `endReaction()` — 播放/结束 roam 动画，复用反应帧调度
- `PetPrefs` + `PetOverlayService.refresh(activity)` — 开关持久化与即时生效
- `PetSettingsView.interactionRow(...)` — 开关行 UI 模板
- `PetPack.states["roam"]` / `primary("roam", 0)` — 取当前包的 roam 动画（无需新建解析器）

## Steps
- [x] 1. `PetPrefs`：加 `roam_enabled`（默认 false）及访问器
- [x] 2. `strings.xml` + `PetSettingsView`：加开关行与刷新逻辑
- [x] 3. `PetFrames.of`：纳入 roam 动画帧格
- [x] 4. `PetOverlayEngine`：实现 `scheduleRoam/cancelRoam/startRoam`（稀疏随机间隔、动画+位移、落点计算），接入 `scheduleNext`/`evaluate` 与 `refresh`/`destroy`/`onConfigurationChanged`/拖拽等清理点；开启/关闭开关即时生效
- [x] 5. 抑制逻辑：roam 期间跳过 tuck，遇气泡/菜单/拖拽/reduce motion 不启动或提前结束
- [x] 6. 更新 `docs/design/pets.md` 的相关规则说明
- [x] 7. 验证

## Verification
- 手动：安装/运行到模拟器或真机，进入设置打开「跳跳游走」→ 观察宠物每隔约 15–40 秒跳到安全区内随机位置；播放 roam 动画且不被裁切；关闭开关后立即停止（含中止进行中的跳跃）；拖拽、气泡、菜单出现时不跳；系统开启「移除动画」时不跳。
- 编译：`./gradlew assembleDebug`（Windows 可用 `gradlew.bat assembleDebug`）。
- 测试：`./gradlew test`（若项目含单测）。
