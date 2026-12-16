# 小鲸鱼（Deepy Pet）

从 DSH-Go 项目的桌宠提取并改写的**独立 Android 悬浮宠物**。
不依赖 Flutter、Compose、DSH 服务、AI 能力或电脑，安装后是一只可以悬浮在任意 App 上的桌宠；内置 Deepy 小鲸鱼、鲸娘、小粉鱼，并支持导入自定义宠物包。

## 已实现功能

- **显示总开关**：设置页顶部只有「显示桌宠」一个开关，按真实权限与隐藏状态显示未授权 / 已授权未开启 / 已开启 / 临时隐藏 / 隐藏至次日 / 权限被撤销六种文案；开启状态下直接关闭会停止服务并清除临时隐藏。
- **显示规则**：关闭、无悬浮窗权限、宠物包未加载、设置页在前台、临时隐藏时隐藏；息屏或锁屏时暂停窗口；其余情况正常显示。闲置时间、无任务、无气泡都不会隐藏桌宠。
- **设置页**：当前宠物大预览（132dp 高、胶囊站台、点击左右互动、双击 tickle、切换 180ms 淡入、极端尺寸自动缩小）、三列宠物选择网格（2dp 选中边框、勾选图标、按压缩放、长按删除导入宠物、导入按钮在分组标题右侧）、大小分段控件（小 / 中 / 大 / 自定义 15–90dp，滑块拖动只重绘主预览、松手保存并刷新悬浮窗一次，记住上次自定义尺寸）、互动与显示分组（安静模式、闲置时变淡、自动缩边）。宽屏内容限制 600dp 居中，适配系统栏安全区，支持浅色 / 深色资源与系统字号缩放。
- **动效**：新窗口第一帧就绪后播放 220ms 入场（alpha 0→1、scale 0.9→1、底部中心为轴）；闲置 10 秒后 400ms 变淡至 0.6，触摸按下立即开始 150ms 恢复；入场与变淡共用单一 alpha 控制。系统关闭动画时入场、变淡、菜单、气泡、吸附直接到位，玩家静帧、不逐帧刷新、不自动探头。
- **悬浮窗交互**：可连续拖拽、松手吸附屏幕边缘、按速度甩边、拖到「×」隐藏至次日；长按打开轻量菜单（换宠物 / 藏起来 1 小时 / 宠物设置），支持按住滑选、原地松手保留菜单、点击外部或 8 秒后关闭；气泡使用统一主题表面色，14sp，尾巴指向身体，出现 / 消失动画 200ms / 120ms；安静模式立即清除气泡。
- **隐藏与通知**：菜单「藏起来 1 小时」保留停靠位置；拖到「×」隐藏至次日；设置页与通知均可查看隐藏状态并恢复。前台常驻通知显示当前有效宠物名称和「桌宠已开启 / 桌宠已隐藏至 HH:mm / 桌宠将在明天恢复 / 宠物包加载失败」；点击通知打开设置页，「关闭桌宠」操作会停止服务并同步关闭设置开关。
- **宠物包**：内置 Deepy 小鲸鱼、鲸娘、小粉鱼；支持导入 zip 宠物包，同 ID 替换会强制重新加载运行时素材、图片缓存与设置页预览，导入失败保留原宠物与原选择，长按可删除导入宠物。加载失败时设置页展示恢复默认小鲸鱼的入口。
- **Agent 控制（MCP）**：设置页新增默认关闭的「允许 Agent 控制桌宠」开关；桌宠前台服务运行且开关开启时，在 `0.0.0.0:8765` 监听内置 Streamable HTTP MCP 服务。外部 Agent 可查询桌宠可见性 / 状态 / 气泡，设置任务阶段动画（`thinking`、`working`、`error` 等），或让桌宠显示短气泡；支持局域网直连与 `adb forward` 两种接入方式。隐藏或锁屏期间服务仍可用，关闭桌宠时一并停止监听。
- **数据迁移**：首次读取偏好前幂等迁移：移除 `always_show`；旧值 `pack_id=none` 恢复为 `deepy-whale` 并关闭悬浮；保留导入宠物、大小、停靠位置、隐藏截止时间、欢迎状态等其余偏好。

> 宠物包里的睡觉 / 唤醒 / 游走 / 工作等素材保留在包格式中；独立版运行时默认待机，本地互动反应之外的 Agent 状态通过 MCP 设置，不会自动触发任务、会话或睡眠状态。

## 构建与测试

环境：JDK 17、Android SDK Platform 36、Gradle 9.7.1（AGP 9.1）。最低支持 Android 15（API 35），`targetSdk 35`，`compileSdk 36`。

```powershell
Set-Location D:\2\pet
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

APK 输出：`app/build/outputs/apk/debug/app-debug.apk`。

单元测试使用 JUnit 4，共 38 个用例：`app/src/test/java/com/deepy/pet/pet/PetInteractionTest.kt`（22 个，覆盖拖动、坐标、安全区、停靠、缩边、隐藏、变淡、宠物包与偏好迁移等）、`AgentPresenceTest.kt`（5 个，Agent 状态 TTL / 替换 / 清除 / 默认 tier）、`app/src/test/java/com/deepy/pet/mcp/McpProtocolTest.kt`（7 个，协议版本协商、工具列表与参数校验、工具错误与 JSON-RPC 错误）与 `McpHttpServerTest.kt`（4 个，真实随机端口启动、HTTP 状态码、64 KiB 上限、停止后拒绝连接、并发请求）。

## 安装与首次授权

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

打开「小鲸鱼」后：

1. 打开页面顶部 **显示桌宠** 开关（点击整行或开关走同一流程）。
2. 未授权时会进入系统「显示在其他应用的上层」页面，允许小鲸鱼；返回应用后自动完成刚才的开启请求，拒绝则保持关闭。待授权状态会跨屏幕旋转保存。
3. Android 13+ 会独立请求通知权限（用于前台服务常驻通知）；拒绝通知权限不影响桌宠显示。
4. 离开设置页回到桌面或其他 App 即可看到桌宠；在设置页前台时桌宠隐藏，离开后按新窗口重新播放入场动画。

> 部分国产 ROM 还需要在系统设置里允许「后台运行 / 自启动」，否则省电策略可能回收前台服务。

## 使用

- **拖动**：按住桌宠拖到任意位置；松手后吸附到最近屏幕边缘并保留相对高度；快速横甩按方向吸附。拖动时底部出现「×」目标，移入后放大并显示危险色与提示，松手隐藏至次日；移出或取消则不隐藏。
- **单击 / 双击**：点击左半身 / 右半身触发对应反应；快速双击触发 tickle；缩边状态下点击会拉回完整停靠。
- **长按菜单**：按住桌宠弹出菜单；继续滑动可高亮选项，松手执行一次；原地松手保留菜单供随后点击；点击外部或 8 秒自动关闭。
- **藏起来**：菜单「藏起来 1 小时」隐藏一小时并保留停靠位置；拖到「×」隐藏至次日。设置页辅助文案旁会显示唯一的「恢复显示」操作。
- **自动缩边**：设置页开启后，闲置 30 秒或快速横甩会缩到边缘藏起半个身子并偶尔探头；触摸、拖动、菜单、气泡或非待机反应会打断闲置缩边；关闭开关会取消缩边并立即恢复完整停靠。
- **安静模式 / 闲置变淡**：安静模式只做动作不冒气泡，开启后立即清除正在显示的气泡；变淡默认开启，闲置 10 秒后降到 60% 透明度但不移动位置。
- **系统关闭动画**：系统动画关闭时自动切换为无动画模式，所有交互仍可用。

## Agent 控制（MCP）

桌宠内置一个无第三方依赖的 **Streamable HTTP MCP** 服务，Agent 可以查询桌宠状态、设置任务阶段动画，以及让桌宠说出短消息。服务默认关闭，没有令牌鉴权，仅应在可信的局域网中使用。

### 开启与生命周期

1. 在设置页先开启「显示桌宠」。
2. 在「Agent 控制（MCP）」卡片打开「允许 Agent 控制桌宠」。卡片会显示服务是否正在监听 `0.0.0.0:8765`，并提供可复制的连接地址。
3. 仅当桌宠前台服务运行且该开关开启时监听。关闭桌宠会停止服务与 MCP 监听，但保留开关；下次开启桌宠会自动恢复监听。隐藏或锁屏期间服务仍在，仍可调用工具。默认关闭。

### 连接方式

- **同一局域网**：手机与 Agent 所在电脑连接到同一 Wi-Fi，访问 `http://<手机局域网 IP>:8765/mcp`。设置页会显示当前手机 IPv4 地址。
- **USB 转发**：执行 `adb forward tcp:8765 tcp:8765` 后访问 `http://127.0.0.1:8765/mcp`；完成后可用 `adb forward --remove tcp:8765` 清理。
- 通用 MCP 客户端配置示例（部分客户端字段名为 `streamableHttp`，或使用界面中的 Streamable HTTP / HTTP 选项）：

```json
{
  "mcpServers": {
    "deepy-pet": {
      "type": "http",
      "url": "http://192.168.1.50:8765/mcp"
    }
  }
}
```

协议细节：仅 `POST /mcp`，返回 `application/json`，不建立会话也不提供 SSE 流（`GET /mcp` 返回 405），请求体上限 64 KiB。同时兼容旧版 `initialize` 握手（`2025-03-26`、`2025-06-18`、`2025-11-25`）与无状态的 `2026-07-28`（`server/discover` + 每请求 `_meta` 协议版本 / 客户端能力）。服务绑定 `0.0.0.0` 且没有鉴权，同一网络内的设备都能控制桌宠，请只在可信网络开启。

### 工具

| 工具 | 参数 | 行为 |
|---|---|---|
| `pet_get_state` | `{}` | 只读。返回宠物名 / `packId`、`visibility`（`shown` / `hidden` / `paused`）及原因、当前 `state` / `tier` / `stateExpiresInMs`、`quiet`，以及当前气泡 `{text, expiresInMs}`（无气泡为 `null`）。 |
| `pet_set_state` | `state` 必填，枚举 `idle`、`thinking`、`working`、`juggling`、`error`、`attention`、`notification`、`sweeping`、`carrying`、`sleeping`；`tier` 可选整数 1–3，默认 1；`ttlSeconds` 可选整数 1–86400 | 设置 Agent 状态及基础动画。`idle` 清除状态与计时器；省略 `ttlSeconds` 时保持到下一次设置或 `idle`，设置后到期自动回到 `idle`。隐藏时也会记录，恢复显示后生效。返回实际状态、剩余时间与当前可见性。 |
| `pet_say` | `text` 必填，去首尾空白后 1–200 字符；`ttlSeconds` 可选整数 1–30，默认 5 | 请求显示一条 Agent 气泡。实际无法显示时不排队：安静模式返回 `displayed:false, reason:"quiet"`；当前不是 `shown` 返回 `displayed:false` 和 `visibilityReason`；成功返回 `displayed:true, expiresInMs`。 |

### 状态与气泡规则

- Agent 状态作为基础动画状态；本地单击 / 双击反应仍可短暂覆盖动画，结束后回到 Agent 状态。
- 全局只有一个气泡，最新气泡覆盖旧气泡；本地随机气泡不会覆盖已有气泡。安静模式继续禁止一切气泡。
- 非 `idle` 状态会保持完全不透明并阻止自动缩边；回到 `idle` 后重新按闲置规则变淡 / 缩边。
- Agent 状态和气泡不会跨桌宠重启保留：关闭桌宠、服务销毁或隐藏重置后回到 `idle` 且清空气泡。
- 工具参数错误或执行失败时返回 `isError:true` 及可读错误，便于模型修正调用。

### 故障排查

- **设置页显示启动失败 / 端口被占用**：`8765` 已被其他进程占用，关闭占用程序或重启桌宠后再试。
- **开关已开但提示需要显示桌宠**：先开启「显示桌宠」并授予悬浮窗权限；MCP 跟随桌宠前台服务运行。
- **`pet_say` 返回 `displayed:false`**：检查 `reason`（安静模式）与 `visibilityReason`（桌宠隐藏、锁屏暂停或设置页在前台）；这些情况不会排队补发气泡。
- **局域网连不上**：确认手机与电脑同一网段、路由器未开启 AP 隔离或防火墙未拦截 8765 端口；USB 场景改用 `adb forward` 并确认转发仍存在。
- **关闭桌宠或强制停止应用后无法连接**：这是预期行为，重新开启桌宠后 MCP 会按开关状态自动恢复。

## 导入自定义宠物

设置页 → **宠物** 分组标题右侧「＋ 导入」，选择 zip。zip 需要包含 `pack.json` 和序列帧 PNG（格式参考 `docs/design/pets.md` 或从 `assets/pets/` 中任一内置包复制修改）。导入的宠物保存在应用私有目录 `files/pets/<id>/`，在宠物列表中长按可删除（内置宠物禁止删除）。导入大量宠物时列表使用 RecyclerView 仅解析、解码和保留可见项预览。

## 目录结构

```
app/src/main/java/com/deepy/pet/
  MainActivity.kt          设置页宿主、权限回调、导入文件选择
  Motion.kt                公共动效时长、缩放与插值器
  data/                    PetPrefs、PetMigration、PetLibrary、PetImporter
  pet/                     PetPack、PetFrames、PetSprites、FrameClock、PetRuntime、AgentPresence、
                          DragPolicy、EdgeSnap、EdgePeek、OverlayPolicy、RequestGate
  overlay/                 PetOverlayEngine、PetOverlayService、PetOverlayBubble、PetAgentControl、
                          PetMenuView、PetDismissTargetView
  mcp/                     McpProtocol、McpHttpServer（Streamable HTTP MCP 服务）
  ui/                      PetSettingsView、PetPickerView、PetPreviewView、SegmentView、UiKit
app/src/main/assets/pets/  内置宠物包（deepy-whale、whale-girl、pink-fish）
app/src/test/java/         纯 Kotlin 规则单元测试
docs/design/               独立版设计与上游参考资料
```

核心悬浮逻辑按原 DSH-Go 宿主层行为改写，已移除 Flutter 推送解析、对话会话、主机切换、审批、任务停止与 companion 模式等独立版没有数据来源的业务，保留宠物包解析、动画状态映射、拖动、安全区、帧计算、触摸命中与缩边能力。

## 已知限制与验证情况

- 悬浮窗无法显示在锁屏、系统安全界面及部分全屏系统页面之上，这是 Android 限制。
- 已通过 `gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`（38 项单元测试通过，Lint 0 error、仅提示级 warning，Debug APK 构建成功）。
- 设置页颜色、间距、浅色 / 深色主题与 `docs/design/standalone-pet-optimization.md` 一致；真机升级安装后已确认旧偏好迁移（移除 `always_show`、保留原宠物 / 自定义大小 / 停靠位置并记住上次自定义尺寸）。
- 完整真机 UI、动画与交互验收矩阵仍需在解锁设备的真机上配合截图 / 录屏人工复核，详见 `docs/design/standalone-pet-optimization.md`。

## 致谢

宠物素材与核心交互灵感来自 DSH-Go 项目的桌宠实现及 DSH-TUI 内置像素宠物包。上游设计说明见 `docs/design/pets.md`。
