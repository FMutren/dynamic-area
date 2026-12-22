# Dynamic Area（灵动领域）

一个 NeoForge 1.21.1 客户端模组：在屏幕顶部居中显示类似 Apple 顶部悬浮通知的黑色圆角悬浮界面，支持胶囊缩略态与圆角矩形详细态之间的动画切换、拦截原版成就通知、热加载自定义界面，并提供面向其他模组的接入 API。

## 模组支持

该模组支持许多原版与部分模组的提示窗口，详见下表

| 支持内容 | 描述 |
| :--- | :--- |
|成就|成就提示会在灵动领域上显示|
|配方|配方解锁提示会在灵动领域上显示|
|教程|MC原版的教程会在领域上显示，并使用进度环显示进度|
|药水|药水效果会在领域上显示，使用进度环表示持续时间(默认不会占用子领域数量，且只有子岛缩略样式)|
|FTB Qusets(可选)|任务完成提示会在灵动领域上显示|
|Jade(可选)|Jade悬浮提示会被完全在灵动领域上显示|
|音乐(可选)|精妙背包唱片升级/Net Music: Better Experience 随声听播放音乐会在灵动领域中展示(由于限制，仅在安装服务端模组后可切歌)|
|AE2(可选)|灵动领域会显示玩家下单的任务合成进度(仅玩家携带终端时，且仅客户端只会有完成提示)|
|敌对神经网络(可选)|会在灵动领域展示当前正在训练的模型及其进度|

## 功能
- **信息展示**：玩家按下详细信息按键(默认Shift)可展开可展开的灵动领域，以查看更多相关内容
- **
- **全局显示下的指针交互**：
  - 点击主岛进入详细状态；点击灵动领域区域外恢复缩略状态（外部点击仍会正常传给下层界面）；主岛已展开时点击主岛不收起。
  - 在灵动领域区域按住鼠标左键水平滑动手势切换：向左滑动执行向左切换，向右滑动执行向右切换。
  - 点击右侧子岛可直接将该子岛切换为主岛，支持一次跨过多个子岛槽位直接选中被点击的子岛；可展开内容在详细状态下点击内部按钮（音乐岛上一首/暂停/下一首）仍优先响应按钮点击。
  - 普通点击（未形成滑动）在灵动领域区域内的间隙或独立药水队列上只消费事件，不触发切换。


## 环境与构建

| 项目 | 版本 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.268 |
| Java | 21 |
| Gradle | 8.8（已带 Wrapper） |

```powershell
# Windows
.\gradlew.bat build
# Linux / macOS
./gradlew build
```

不启动 Minecraft 的 JUnit4 回归测试（缓动/进度环状态、队列/过期/同 ID FIFO/导航/待上岛、API 转发与线程规则等）：

```powershell
.\gradlew.bat test --offline
```

测试已接入 Gradle 标准 `test`/`check`/`build` 生命周期；测试使用 Gradle 发行版自带的 JUnit4，运行时不依赖本地可选模组 JAR。

将构建好的 JAR 放入 Minecraft 客户端的 `mods` 文件夹即可。灵动领域仍是纯客户端界面模组，服务端不会显示 HUD，整合方也不要从服务端调用 `DynamicAreaApi`。服务端不安装本模组也能连接，但精妙背包唱片机不会进行本地预测切歌：关着背包时没有可用的远程切歌入口，只显示已同步到的真实状态；开着同一座精妙背包时会尝试使用它自己的背包按钮接口。若服务端同时安装本模组与精妙背包，则会通过可选网络包执行真实的暂停/播放/上一首/下一首并回传最新背包内容（单人游戏自动满足）。Better Experience 随身播放器的切歌由它自己的服务端包处理，需要服务端安装 Net Music 与 Better Experience（单人游戏自动满足）。AE2 合成任务岛在服务端同时安装本模组与 AE2 时可持续实时同步进度（单人游戏自动满足）；若服务端没有该可选通道，则退化为仅拦截 AE2 原版的完成提醒并显示“已完成”。

## 使用说明

### 按键

| 功能 | 默认按键 |
| --- | --- |
| 展开 / 缩回详细界面 | 左 Shift |
| 按住选中岛（主岛切换、锁定与切歌的前置） | 左 Alt |
| 切换主岛：左（旧主岛左收消失，右侧子岛成为新主岛） | 鼠标左键 |
| 切换主岛：右（主岛右移成子岛，左侧队列项成为新主岛） | 鼠标右键 |
| 锁定 / 解锁主岛（需按住选中岛） | 按住选中岛时同时按下两个切换按键 |

选中岛按键是**按住生效**：主岛切换、锁定和音乐岛详细界面切歌时，都需要在方向键触发时按住选中岛；松开即失效。若选中岛按键分配为空（解绑），则切换等按键可直接生效。按住选中岛期间，对应切换按键的其他交互会被拦截：默认鼠标左键不再攻击/破坏方块，右键不再使用/放置物品，也不会触发界面上的普通点击（灵动领域自身的 HUD 按钮和指针手势优先）。

也可以直接在模组设置界面打开“交互逻辑配置...”，再点击“按键绑定...”跳转到原版按键设置。

### 设置界面

进入方式：主菜单 / 暂停菜单的 **Mods → Dynamic Area → 配置（Config）**。

界面内可调整：

- 启用灵动领域；
- 全局显示灵动区域（默认开启；在其他非暂停界面上方继续显示灵动领域并恢复 HUD 按钮点击交互，ESC 打开的暂停/设置类界面除外）；
- 按钮：**上岛信息配置...**、**样式配置...**、**交互逻辑配置...**、**完成**。

“交互逻辑配置...”二级菜单中集中放置：

- **切歌需选中岛**（默认开启；选中岛按键绑定时，音乐岛详细界面需按住选中岛才能切歌；关闭后详细界面切歌无需按住选中岛）；
- **F3 调试时隐藏**；
- **反转←/→切换逻辑**（默认关闭；只反转主岛队列切换，不影响音乐岛详细界面的切歌方向）；
- **详细切换模式**（按住 / 切换，默认按住）；
- **按键绑定...**（跳转到原版按键设置）。

“上岛信息配置...”二级菜单中集中放置：可以单独控制各个模块是否在灵动领域显示

“样式配置...”二级菜单中集中放置：

滑块和开关**实时生效**；点击“完成”或按 Esc 关闭设置界面时写入配置文件并自动热重载 JSON 定义。测试功能可通过 `/dynamic_area demo` 等客户端命令使用。

- **热加载**：JSON 界面定义位于配置目录与资源包，支持 `/dynamic_area reload`、设置界面点击“完成”/关闭时自动热重载、F3+T / 资源包重载；配置文件由 NeoForge 自动热重载。

### 配置文件

位置：`config/dynamic_area-client.toml`。保存后由 NeoForge 自动热重载。

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `enabled` | `true` | 是否启用灵动领域 |
| `interceptAchievementToasts` | `true` | 是否拦截原版成就通知（设置界面显示为“成就”） |
| `interceptRecipeToasts` | `true` | 是否拦截原版配方解锁通知（设置界面显示为“配方解锁”） |
| `potionEffects` | `true` | 是否把玩家当前药水效果显示为灵动领域通知；开启时隐藏原版右上角药水效果图标（设置界面显示为“药水”） |
| `potionColors` | 空列表 | 药水环颜色覆盖列表，每项格式为 `effect_id=#RRGGBB`；未列出的效果使用药水自身颜色 |
| `hideInDebugScreen` | `false` | 打开 F3 调试界面时隐藏灵动领域 |
| `achievementSound` | `true` | 拦截的成就 / 配方通知在灵动领域上显示时播放原版提示音 |
| `toggleMode` | `HOLD` | 详细界面切换模式：`HOLD` 按住展开、松开缩回；`TOGGLE` 按一下切换并保持 |
| `defaultDurationMs` | `5000` | 普通内容在缩略胶囊状态下自动收起的显示时长（毫秒） |
| `achievementDurationMs` | `5000` | 成就通知在缩略胶囊状态下自动收起的显示时长（毫秒） |
| `enterDurationMs` | `380` | 出现（向两侧展开）动画时长（毫秒） |
| `exitDurationMs` | `260` | 收起动画时长（毫秒） |
| `toggleDurationMs` | `340` | 缩略 ↔ 详细切换动画时长（毫秒） |
| `animationSpeed` | `1.0` | 动画速度倍率（0.5~2.0，越大越快） |
| `backgroundOpacity` | `0.92` | 黑色背景不透明度（0.2~1.0） |
| `scale` | `1.0` | 整体缩放（0.75~1.5） |
| `offsetX` | `0` | 水平偏移（像素，正数向右） |
| `offsetY` | `8` | 距离屏幕顶部的偏移（像素） |
| `cornerRadius` | `16` | 详细界面圆角半径（像素） |
| `subIslandCount` | `1` | 主岛右侧显示的子岛数量（0~5；默认 1 即只显示右侧第一项） |
| `jadeIntegration` | `true` | 安装 Jade 时把 Jade 的提示显示到灵动领域上，并隐藏 Jade 原有 HUD（设置界面显示为“Jade”） |
| `swapNavigationLogic` | `false` | 反转主岛切换按键的左右逻辑；不影响音乐岛详细界面的切歌方向 |
| `musicSwitchNeedsSelection` | `true` | 音乐岛详细界面切歌时是否需要按住选中岛；选中岛按键未绑定时不生效 |
| `ftbQuestsIntegration` | `true` | 安装 FTB Quests 时拦截任务完成 Toast 并改为灵动领域任务通知（设置界面显示为“FTB任务”） |
| `ae2TerminalCompatibility` | `true` | AE2界面兼容：开启后仅 AE2 终端最长样式（FULL）减少 2 行高度，其他样式不变（设置界面显示为“AE2界面兼容”，需要安装 AE2，重新打开终端生效） |
| `hostileNeuralNetworksIntegration` | `true` | 敌对神经网络兼容：携带生物学习机时将 HNN 左上角 HUD 改为灵动领域岛显示（设置界面显示为“敌对神经网络”） |
| `globalAreaDisplay` | `true` | 全局显示灵动区域：在其他界面上方继续显示并支持 HUD 点击交互（ESC 打开的暂停/设置类界面除外） |
| `ae2CraftingIntegration` | `true` | 安装 AE2 时把携带终端时自己发起的合成任务显示到灵动领域；无服务端通道时仅拦截原版完成提醒（设置界面显示为“AE合成进度”） |
| `backpackMusic` | `true` | 是否显示精妙背包 / Better Experience 音乐岛；关闭时移除已有音乐岛并恢复 Better Experience 自带 HUD（设置界面显示为“背包音乐”） |
| `disablePotionMainIsland` | `false` | 禁用药水主岛：药水岛只以子岛圆形缩略样式显示，不显示主岛胶囊与时间文字（设置界面位于“样式配置 → 禁用药水主岛”） |
| `alwaysShowPotionIslands` | `false` | 始终显示药水岛：药水岛不占用主岛/子岛队列，使用独立的右侧队列始终显示在其他岛右侧（设置界面位于“样式配置 → 始终显示药水岛”）。仅在 `disablePotionMainIsland` 为 `true` 时有效，否则读取配置时会被强制关闭 |

> 自动收起计时从内容出现时开始累计，展开为详细界面期间**不会收起但计时继续**：退回缩略胶囊后，若尚未满 5 秒则继续显示剩余时间；若已满 5 秒则在退回时立即收起。

### 客户端命令

命令仅对本地客户端生效，在聊天栏输入：

| 命令 | 作用 |
| --- | --- |
| `/dynamic_area reload` | 重新读取 JSON 定义并调用热重载回调，返回加载数量 |
| `/dynamic_area hide` | 让当前主岛播放收起动画并从外层队列移除（含其内部排队内容），其右侧岛按位置接续主岛 |
| `/dynamic_area toggle` | 切换当前显示内容的缩略 / 详细状态 |
| `/dynamic_area show <界面ID>` | 显示指定 JSON 定义的界面，如 `/dynamic_area show dynamic_area:example`、`/dynamic_area show example` |
| `/dynamic_area demo [task\|goal\|challenge\|progress\|tutorial]` | 显示演示成就；不带参数时循环切换三种类型；`progress` 显示进度环测试岛；`tutorial` 显示 WASD 教学提示 |

### 热加载

以下操作均会重新读取 JSON 界面定义：

- 设置界面点击“完成”或关闭时（同时保存配置）；
- 客户端命令 `/dynamic_area reload`；
- 资源包重载 / F3+T / 切换资源包（通过客户端资源重载监听器）；
- 其他模组调用 `DynamicAreaApi.reload()`。

配置文件的修改由 NeoForge 配置监听自动热重载。

## JSON 界面定义

内置了一个示例定义 `dynamic_area:example`，可用 `/dynamic_area show dynamic_area:example` 查看。

定义读取位置（后加载的配置目录会覆盖同名资源包定义）：

1. **资源包**：`assets/<namespace>/dynamic_area/areas/<name>.json` → ID 为 `<namespace>:<name>`；
2. **配置目录**：`config/dynamic_area/areas/<name>.json` → ID 为 `dynamic_area:<name>`（文件名会被转为小写）。

示例：

```json
{
  "title": { "translate": "dynamic_area.example.title" },
  "subtitle": { "translate": "dynamic_area.example.subtitle" },
  "icon": { "item": "minecraft:clock" },
  "accent": "#5AD8FF",
  "priority": 0,
  "durationMs": 8000,
  "progress": 0.65,
  "minExpandedWidth": 190,
  "expandedHeight": 58
}
```

| 字段 | 类型 | 必填 | 默认 | 说明 |
| --- | --- | --- | --- | --- |
| `title` | 字符串或文本对象 | 是 | — | 标题。字符串按字面量处理；对象可为 `{"text":"..."}` 或 `{"translate":"..."}` |
| `subtitle` | 字符串或文本对象 | 否 | 无 | 详细界面副标题 |
| `icon` | 对象或字符串 | 否 | 无图标 | `{"item":"minecraft:diamond"}`、`{"builtin":"trophy"}`、`{"texture":"namespace:textures/xxx.png","textureSize":128}`；字符串等价于物品 ID |
| `accent` | 字符串 | 否 | `#FFFFFF` | 图标、标题、进度条强调色，支持 `#RRGGBB` 或 `#AARRGGBB` |
| `priority` | 整数 | 否 | `0` | 兼容保留字段；当前队列按入队顺序（从左侧入）排列，主岛位置由左右切换决定 |
| `durationMs` | 整数 | 否 | `-1` | 缩略胶囊自动收起时长；`0` 表示永不自动收起，`-1` 使用配置的默认时长（默认 5000 毫秒） |
| `progress` | 小数 | 否 | 不显示 | 进度条数值（0~1），只在详细界面显示 |
| `expandable` | 布尔 | 否 | `true` | 是否允许展开为详细界面 |
| `minCompactWidth` | 数值 | 否 | `0` | 胶囊最小宽度（尺寸默认按内容计算） |
| `minExpandedWidth` | 数值 | 否 | `0` | 详细界面最小宽度 |
| `expandedHeight` | 数值 | 否 | `58` | 详细界面高度 |

贴图图标约定：正方形贴图，白色剪影会被 `accent` 着色；`textureSize` 指定贴图像素边长（默认 `128`，内置奖杯为 128×128）。

文件读取或解析失败会记录警告日志并跳过该文件，不影响其他定义。

## 项目结构

```text
src/main/java/top/fmutren/dynamic_area/
├── DynamicArea.java                    模组入口
├── ToggleMode.java                     详细界面切换模式
├── Config.java                         客户端配置
├── api/                                对外接入 API
│   ├── DynamicAreaApi.java             公共 API 入口与线程规则
│   ├── AreaContent.java                内容接口与呈现方式（Presentation / presentation()）
│   ├── InteractiveAreaContent.java     详细界面点击 / 方向键交互扩展（公共 API）
│   ├── SimpleAreaContent.java          声明式标准布局
│   ├── AreaCanvas.java / AreaDraw.java / AreaIcon.java / AreaSize.java
│   ├── AreaMeasureContext.java / AreaPriority.java
│   └── ProgressRingAnimation.java      进度环动画配置
├── ae2/                                AE2 可选服务端同步包与终端判断
├── network/                            可选网络通道注册与载荷
│   ├── DynamicAreaNetwork.java         按模组存在情况注册通道
│   ├── BackpackMusicActionPayload.java 精妙背包切歌操作包（原位于 client/music）
│   └── BackpackMusicServerBridge.java  精妙背包服务端处理器桥（反射延迟加载）
├── mixin/                              Mixin 接入
│   ├── GameRendererTopmostMixin.java   最终 GUI 刷新前绘制灵动领域
│   ├── AE2TerminalRowsMixin.java       AE2 终端行数兼容（可选）
│   └── DynamicAreaMixinPlugin.java     Mixin 条件应用插件
└── client/
    ├── DynamicAreaClient.java          客户端引导、按键与配置界面注册
    ├── ClientModEvents.java            注册按键、重载监听与客户端初始化
    ├── ClientGameEvents.java           tick 驱动、客户端命令与输入事件
    ├── ClientIntegrationRegistry.java  可选集成初始化 / tick / reset 组合根
    ├── IntegrationLoader.java          可选兼容类统一反射加载
    ├── ClientAreaRenderBridge.java     内部渲染桥（非公共 API）
├── ClientAreaInternals.java        内部生命周期状态桥（非公共 API）
    ├── AreaManager.java                队列、转场、状态机、渲染与进度环
    ├── AreaProgressRingRenderer.java   包级私有进度环几何 / 渲染辅助（非公共 API）
    ├── AreaEntry.java、RingAnimator.java、Transition.java、FadingSubIsland.java、
    │   Canvas.java、OldMainStart.java、SubIslandStart.java
    │                                   包级私有队列 / 转场 / 视图辅助类
    ├── AreaExpandMotion.java           展开时共用的双轴翻转动画
    ├── AreaDefinitions.java            JSON 热加载
    ├── AreaReloadListener.java         资源重载监听
    ├── command/AreaClientCommands.java
    ├── config/AreaConfigScreen.java    设置界面
    ├── config/AreaIslandInfoScreen.java 上岛信息配置二级菜单
    ├── config/AreaStyleConfigScreen.java 样式配置二级菜单
    ├── config/AreaInteractionConfigScreen.java 交互逻辑配置二级菜单
    ├── config/AreaPotionConfigScreen.java 药水自定义（颜色列表）
    ├── config/AreaPotionColorScreen.java 药水颜色编辑
    ├── achievement/                    成就拦截与成就通知动画
    ├── recipe/                         配方解锁拦截与配方通知动画
    ├── tutorial/                       教程提示拦截与边框条通知
    ├── potion/                         药水效果通知与追踪
    ├── music/                          音乐岛、精妙背包 / Net Music 集成与元数据
    ├── ae2/                            AE2 合成岛客户端逻辑与内容
    ├── ftb/                            FTB Quests 任务完成提示拦截与任务通知
    ├── hnn/                            敌对神经网络生物学习机 HUD 兼容岛
    ├── jade/                           Jade 集成与适配
    └── demo/ProgressRingDemoAreaContent.java 进度环测试岛
docs/API.md                            其他模组的开发接入文档
```

## 开发接入

其他模组接入方式与完整 API 参考见 [docs/API.md](docs/API.md)。
