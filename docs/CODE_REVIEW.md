# Dynamic Area 代码架构复审（第五轮：自检、呈现方式与 API 收敛）

- 复审方式：只读静态阅读源码、资源与文档；未修改任何源码。
- 复审时间点：2026-12-22 13:39 之后，重点核对 13:28–13:38 的改动。
- 构建说明：`build/libs/dynamic_area-0.1.jar` 仍为 12-20 22:24 的旧产物；本环境未能执行 Gradle，新增的 `logicSelfTest` 尚未实际运行验证。

## 总体结论

**架构与耦合现状良好，上一轮提出的遗留项基本都已处理。**

- 上一轮提到的 `SIDE_QUEUE` 药水配置耦合已消除：`AreaManager` 不再读取 `Config.potionSideQueueEnabled()`，只根据 `AreaContent.presentation()` 分派；`PotionAreaContent` 自己根据药水配置返回 `SIDE_QUEUE` 或 `NORMAL`。
- `removeImmediately(id)` 补齐了“目标只存在于旧转场快照”的处理，实现与文档一致。
- 新增了 `src/test/.../AreaLogicSelfTest.java` 和 `logicSelfTest` Gradle 任务；`build.gradle` 配置了测试源集的编译/运行类路径。
- `PotionAreaContent` 改为固定紧凑胶囊、不可展开，并增加时间文字渐入动画；README/API 文档已同步。
- `AreaManager` 中侧边队列已重命名为 `sideEntries` / `showSideQueue` / `syncSideQueueMode` 等，不再保留药水专属命名。

剩余问题主要是工程完善：自检不算标准单元测试、未接入 `build`/`check`；构建产物仍是旧的；`AreaManager` 仍约 3019 行；`Config` 仍是全局静态双真源。

## 一、上一轮剩余项的状态

| 上轮剩余问题 | 现状 |
| --- | --- |
| 没有测试 | **已有自检**：[AreaLogicSelfTest.java](../src/test/java/top/fmutren/dynamic_area/client/AreaLogicSelfTest.java)（约 307 行），覆盖缓动/绘制数学、`RingAnimator`、`AreaEntry` 生命周期、公共 API 转发与线程调度、队列的简单入队/清理/侧边队列/取消收起、反射加载和背包处理器可见性；见下文覆盖面与接入方式的问题 |
| 构建产物过期 | **仍未更新**：`build/libs/dynamic_area-0.1.jar` 仍为 12-20 22:24 |
| `removeImmediately` 对旧转场快照的边界 | **已修复**：[AreaManager.java:918–939](../src/main/java/top/fmutren/dynamic_area/client/AreaManager.java#L918-L939) 在目标不在外层队列但存在于转场快照时结束转场并返回 `true`；文档同步 |
| `isMain`/`currentMainId` 在收起中的语义 | **已明确**：文档写明主岛正在收起时仍返回该 ID；自检也覆盖该行为（[AreaLogicSelfTest.java:151–156](../src/test/java/top/fmutren/dynamic_area/client/AreaLogicSelfTest.java#L151-L156)） |
| `SIDE_QUEUE` 与药水配置绑定、药水命名残留 | **已清理**：`PotionAreaContent.presentation()` 根据自身配置返回 [`PotionAreaContent.java:71–74`](../src/main/java/top/fmutren/dynamic_area/client/potion/PotionAreaContent.java#L71-L74)；核心只判断 `presentation()`（[AreaManager.java:488–493](../src/main/java/top/fmutren/dynamic_area/client/AreaManager.java#L488-L493)），侧边队列字段/方法已重命名为 `sideEntries`/`showSideQueue`/`syncSideQueueMode` |
| 药水可展开详情 | **产品行为变更**：药水岛改为固定紧凑胶囊，不能展开（[PotionAreaContent.java:76–79](../src/main/java/top/fmutren/dynamic_area/client/potion/PotionAreaContent.java#L76-L79)）；README（[README.md:21](../README.md#L21)、[README.md:139–150](../README.md#L139-L150)）和 API 文档已同步，并新增刷新时时间文字渐入 |

## 二、新增自检的质量评估

### 覆盖内容

- `AreaDraw` 的 clamp/lerp/smoothstep/缓动/`withAlpha`；
- `RingAnimator` 的夹取、端点和曲线单调性（含一次真实 `Thread.sleep`）；
- `AreaEntry` 的年龄、过期、内部排队、默认进度环状态；
- `DynamicAreaApi` 的 `isMain/currentMainId/isMainLocked/removeImmediately/cancelRemove/按 ID 进度环` 转发及非主线程调度；
- `AreaManager` 的简单队列操作、清空、侧边队列、取消居中收起的退出、立即移除；
- `IntegrationLoader.loadClientInstance` 的成功路径；
- `BackpackMusicActionHandler` 的 `public` 类/方法反射可见性。

### 需要注意的限制

1. **不是 JUnit 测试，未接入 `build`/`check`**：`logicSelfTest` 是独立的 `JavaExec` 任务（[build.gradle:149–156](../build.gradle#L149-L156)），`build` 不会自动执行它；需要手动运行 `.\gradlew.bat logicSelfTest --offline`（README 已写，[README.md:65](../README.md#L65)）。如果希望它作为回归门禁，建议增加 `tasks.check.dependsOn logicSelfTest` 或接入 CI。
2. **覆盖面仍有限**：没有覆盖自动过期、同 ID 内部 FIFO、导航转场、待上岛队列合并、转场中 `show/replace/remove`、`clear()` 自愈后的重建、`presentation()` 配置动态切换，以及 `removeImmediately` 的旧转场快照路径（这是本轮新增分支）。
3. **直接依赖全局状态**：自检在 `testDynamicAreaApi` 里把 `DynamicAreaApi` 的 backend 替换为伪造实现，最后设为 `null`（[AreaLogicSelfTest.java:94–124](../src/test/java/top/fmutren/dynamic_area/client/AreaLogicSelfTest.java#L94-L124)）；当前末尾不再调用 API，但若以后增加其他测试或在游戏进程中执行，必须保存并在 `finally` 恢复原 backend。
4. **真实时间等待**：`testRingAnimator` 使用 `Thread.sleep(750L)`（[AreaLogicSelfTest.java:59–64](../src/test/java/top/fmutren/dynamic_area/client/AreaLogicSelfTest.java#L59-L64)），慢且可能受系统时钟/负载影响；`RingAnimator` 也没有可注入时钟。
5. **未真正验证行为**：背包处理器测试只检查类/方法 `public`，不验证请求处理；`IntegrationLoader` 只测成功路径；`testAreaManagerQueue` 使用了包内 `AreaEntry` 并在未启动 Minecraft 的环境调用 `AreaManager.INSTANCE`，能够运行的前提是测试类路径加载完整；本环境尚未实际执行验证。
6. **依赖测试运行时补丁**：`build.gradle` 为背包处理器测试额外添加了 Sophisticated Backpacks/Core 的 `testRuntimeOnly`（[build.gradle:132–136](../build.gradle#L132-L136)），增加环境前提；若未放置这些本地 JAR，任务会失败。

## 三、当前耦合与架构状态

### 已解决

- 功能模块之间没有直接互相依赖（除共享 `Config` 与组合根）。
- 集成模块统一通过 `DynamicAreaApi`；只剩 `ClientGameEvents`、`ClientAreaRenderBridge`、`ClientAreaInternals` 三处内部直接访问 `AreaManager.INSTANCE`，符合内部边界设计。
- 核心不再引用任何具体功能类型（药水/音乐/AE2 等），只依赖 `AreaContent.Presentation` 和公共接口 `InteractiveAreaContent`。
- 公共 API 已覆盖：`show/replace/remove/removeImmediately/clear/hide`、`isShowing(id)`、`isMain(id)`、`currentMainId()`、`isExpanded()`、`setExpanded/toggleExpanded`、`cancelRemove`、`isMainLocked`、按当前主岛和按 ID 的进度环、`reload`/`onReload`/`removeReloadHook`、`InteractiveAreaContent` 交互接口。
- 内部桥接/渲染入口在文档中标为非公共 API；鼠标手势、导航、锁定写入保持内部，范围控制合理。

### 仍存在的结构问题

1. **`AreaManager` 仍约 3019 行**（[AreaManager.java](../src/main/java/top/fmutren/dynamic_area/client/AreaManager.java)），虽然拆出了 `AreaEntry`、`Transition`、`Canvas`、`RingAnimator`、`AreaProgressRingRenderer` 等类，但仍同时负责队列、状态机、转场衔接、侧边队列迁移、鼠标手势命中、输入分发与渲染组合。建议继续把“队列/状态迁移”和“输入手势”拆成独立对象，并在拆分时把自检扩展到这些逻辑。
2. **`Config` 仍是全局静态双真源**：`ModConfigSpec` 与 `public static volatile` 字段并存（[Config.java](../src/main/java/top/fmutren/dynamic_area/Config.java)）；没有可注入配置快照，也没有线程模型说明。若要提升可测试性，可在状态机拆分时引入配置快照/接口，但这不影响当前客户端使用。
3. **侧边队列同步每 tick 遍历全队列**：`syncSideQueueMode`（[AreaManager.java:542–571](../src/main/java/top/fmutren/dynamic_area/client/AreaManager.java#L542-L571)）每 tick 检查 `presentation()` 变化并迁移条目，当前队列规模下开销可接受；如果队列可能很长，可改为仅在配置/内容变更时刷新。这不是阻塞问题。
4. **`ClientIntegrationRegistry.resetAll()` 只重置药水与音乐**（[ClientIntegrationRegistry.java:38–41](../src/main/java/top/fmutren/dynamic_area/client/ClientIntegrationRegistry.java#L38-L41)）；AE2/HNN/Jade 依靠各自在世界为空时的事件自清理，当前行为正确但规则分散。将来增加集成时需要记得分别处理。
5. **可测试性**：`AreaManager` 与 `RingAnimator` 使用墙钟时间（`Util.getMillis()`/`System.currentTimeMillis()`），无法做确定性时间测试；自检因此不得不 `sleep`。

## 四、结论

- **耦合**：功能之间不严重；核心与集成模块的边界已收敛，`Presentation` 和公共接口消除了核心对具体功能的类型依赖。剩余的是核心类职责集中、配置全局化等内部架构债务。
- **API**：上一轮建议的能力已全部进入公共 API，且内部集成已迁移；当前不需要再扩大 API 表面。如需扩展，仅建议对音乐源等特化能力做独立的功能级 SPI。
- **下一步优先级**：1) 将 `logicSelfTest` 接入 `check`/构建流程并补充状态机关键路径测试；2) 运行一次完整构建，更新过期 JAR；3) 继续拆分 `AreaManager` 的状态机与输入层；4) 视需要引入可注入时钟/配置快照，使测试不再依赖真实时间和全局状态。
