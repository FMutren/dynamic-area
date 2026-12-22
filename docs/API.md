# 灵动领域开发接入指南（API）

本文档面向需要把自定义界面接入 Dynamic Area 的模组开发者。

- 模组版本：`dynamic_area` `0.1`
- 适用环境：Minecraft `1.21.1` / NeoForge `21.1.268` / Java 21
- API 包：`top.fmutren.dynamic_area.api`
- API 均为**客户端专用**：整合方必须只在客户端调用，不要依赖服务端空操作。`DynamicAreaApi` 本身未标注 `@OnlyIn(Dist.CLIENT)`，也不导入 Minecraft 客户端实现类，但公开签名使用客户端专用的 `AreaContent` 等类型，并依赖客户端注册的后端实现，因此不应在专用服务端调用。
- 公开扩展入口包括 `DynamicAreaApi`、`AreaContent`（含 `Presentation`）、`SimpleAreaContent`、`InteractiveAreaContent`、`AreaCanvas`、`AreaIcon`、`AreaDraw` 等。标有 `@ApiStatus.Internal` 的 `DynamicAreaApi.Backend`、`setBackend(...)`、`runReloadHooks()` 以及内部渲染桥 `ClientAreaRenderBridge` 均不属于公共 API，外部模组不应调用或依赖；鼠标手势、主岛导航、锁定写入、渲染驱动与 tick 驱动同样保持内部。

## 目录

1. [引入依赖](#引入依赖)
2. [最小示例：声明式布局](#最小示例声明式布局)
3. [完全自定义界面](#完全自定义界面)
4. [API 参考](#api-参考)
5. [状态、队列与切换](#状态队列与切换)
6. [JSON 热加载定义](#json-热加载定义)
7. [热重载回调](#热重载回调)
8. [内建通知如何接入](#内建通知如何接入)
9. [注意事项](#注意事项)

---

## 引入依赖

构建本模组后，把 `build/libs/dynamic_area-0.1.jar` 放到你的 `libs/` 目录，在 `build.gradle` 中声明：

```groovy
dependencies {
    implementation files("libs/dynamic_area-0.1.jar")
}
```

并在你的 `neoforge.mods.toml` 中声明可选依赖（客户端）：

```toml
[[dependencies.yourmodid]]
modId = "dynamic_area"
type = "optional"
versionRange = "[0.1,)"
ordering = "AFTER"
side = "CLIENT"
```

接入代码必须在客户端执行。例如：

```java
if (FMLEnvironment.dist == Dist.CLIENT) {
    MyAreaClient.hook();
}
```

或在 `@EventBusSubscriber(modid = "yourmodid", value = Dist.CLIENT)` 的事件处理方法中调用。

---

## 最小示例：声明式布局

`SimpleAreaContent` 提供标准布局：紧凑态为“图标 + 标题”胶囊，展开态为“图标 + 标题 + 副标题 + 进度条”的圆角矩形，尺寸自动按内容计算。

```java
package com.example.mymod.client;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.SimpleAreaContent;

public final class DownloadAreas {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath("mymod", "download");

    public static void showDownloadFinished(String fileName) {
        SimpleAreaContent content = SimpleAreaContent.builder(
                        ID, Component.literal("下载完成"))
                .subtitle(Component.literal(fileName))
                .icon(AreaIcon.item(new ItemStack(Items.DIAMOND)))
                .accent(0xFF3DDC97)          // 图标、标题、进度条颜色
                .progress(1.0F)              // 详细界面底部进度条，0~1
                .durationMs(5000)            // 缩略胶囊显示 5 秒后自动收起
                .minExpandedWidth(180.0F)    // 可选：最小宽度
                .build();
        DynamicAreaApi.show(content);
    }

    public static void showDownloading(String fileName, float progress) {
        DynamicAreaApi.show(SimpleAreaContent.builder(
                        ResourceLocation.fromNamespaceAndPath("mymod", "download_progress"),
                        Component.literal("正在下载"))
                .subtitle(Component.literal(fileName))
                .icon(AreaIcon.item(new ItemStack(Items.DIAMOND)))
                .accent(0xFF3DDC97)
                .progress(progress)
                .durationMs(0)               // 0 = 不自动收起，由你自己更新（replace）或 hide
                .build());
    }
}
```

注意：对同一 ID 再次调用 `show` 会把新内容追加到该岛内部 FIFO 队列，而不是替换当前内容；需要原地更新当前内容时请使用 `DynamicAreaApi.replace(content)`（见下文 API 参考）。动态进度需要持续更新时，可以用 `tick()` 或每帧读取最新状态（见下文的完全自定义示例）。

常用 Builder 方法：

| 方法 | 说明 |
| --- | --- |
| `builder(ResourceLocation id, Component title)` / `builder(id, title, AreaIcon icon)` | 创建构造器，`id` 与 `title` 必填 |
| `.subtitle(Component)` | 详细界面副标题（灰色小字） |
| `.icon(AreaIcon)` | 图标；也可使用三参数 builder 传入 |
| `.accent(int argb)` | 强调色，默认白色 |
| `.progress(float)` | 0~1；小于 0 表示不显示进度条 |
| `.priority(int)` | 优先级，默认 `AreaPriority.NORMAL`（0） |
| `.durationMs(long)` | 自动收起时长；`0` 常驻，`-1`（默认）使用配置默认值 |
| `.expandable(boolean)` | 是否允许展开，默认 `true` |
| `.minCompactWidth(float)` / `.minExpandedWidth(float)` | 最小宽度 |
| `.expandedHeight(float)` | 详细界面高度，默认 58 |
| `.build()` | 生成 `SimpleAreaContent` |

标准布局尺寸计算方式：宽度 = 内边距 + 图标 + 间距 + 文本宽度（详细态取标题、副标题、最小进度条宽度中的最大值），高度为常量（紧凑 30 / 详细可配置）。

---

## 完全自定义界面

实现 `AreaContent` 即可完全控制测量与绘制。下面是一个自定义进度界面示例（假设由你的模组维护静态状态）：

```java
package com.example.mymod.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.api.AreaCanvas;
import top.fmutren.dynamic_area.api.AreaContent;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;
import top.fmutren.dynamic_area.api.AreaMeasureContext;
import top.fmutren.dynamic_area.api.AreaPriority;
import top.fmutren.dynamic_area.api.AreaSize;

public final class CustomProgressArea implements AreaContent {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath("mymod", "custom_progress");
    private static final int ACCENT = 0xFF3DDC97;

    private final AreaIcon icon = AreaIcon.item(new ItemStack(Items.COMPASS));
    private final String title = "正在同步";
    private final String subtitle = "资源包 3/10";
    private float progress = 0.35F;

    @Override
    public ResourceLocation id() {
        return ID;
    }

    @Override
    public int priority() {
        return AreaPriority.NORMAL;
    }

    @Override
    public boolean canExpand() {
        return true;
    }

    @Override
    public long displayDurationMs() {
        return 0L; // 常驻：由你的代码在完成时调用 DynamicAreaApi.hide()
    }

    @Override
    public void tick() {
        // 仅当前内容作为主岛时，每个客户端 tick（20 次/秒）调用；子岛与隐藏岛不会调用
        // progress = MySyncManager.progress();
    }

    @Override
    public AreaSize measure(AreaMeasureContext context) {
        Font font = context.font();
        float titleWidth = font.width(this.title);
        if (context.expanded()) {
            float subtitleWidth = font.width(this.subtitle) * 0.75F;
            float width = 14F + 24F + 8F + Math.max(titleWidth, Math.max(subtitleWidth, 96F)) + 14F;
            return new AreaSize(Math.max(140F, width), 56F);
        }
        return new AreaSize(10F + 16F + 6F + titleWidth + 10F, 30F);
    }

    @Override
    public void render(AreaCanvas canvas) {
        GuiGraphics graphics = canvas.graphics();
        Font font = canvas.font();
        float e = AreaDraw.clamp(canvas.expandProgress(), 0F, 1F);
        float alpha = canvas.alpha();
        if (alpha <= 0.001F) {
            return;
        }

        // 坐标原点在领域本体左上角；已整体缩放并裁剪在领域本体范围内
        float iconX = 10F;
        float iconY = AreaDraw.lerp(7F, 12F, e);
        float iconSize = AreaDraw.lerp(16F, 24F, e);
        this.icon.render(graphics, iconX, iconY, iconSize, 0xFFFFFFFF, alpha);

        float textX = AreaDraw.lerp(32F, 46F, e);
        float textY = AreaDraw.lerp(10.5F, 11F, e);
        graphics.pose().pushPose();
        graphics.pose().translate(textX, textY, 0F);
        graphics.drawString(font, this.title, 0, 0, AreaDraw.withAlpha(ACCENT, alpha), false);
        graphics.pose().popPose();

        if (e > 0.01F) {
            // 详细态：副标题与进度条
            graphics.pose().pushPose();
            graphics.pose().translate(46F, 24F, 0F);
            graphics.pose().scale(0.75F, 0.75F, 1F);
            graphics.drawString(font, this.subtitle, 0, 0,
                    AreaDraw.withAlpha(0xFFA0A0A0, alpha * e), false);
            graphics.pose().popPose();

            float barX = 46F;
            float barY = 44F;
            float barWidth = Math.max(40F, canvas.width() - 46F - 14F);
            AreaDraw.fillRounded(graphics, barX, barY, barWidth, 4F, 2F,
                    AreaDraw.withAlpha(0x55FFFFFF, alpha * e));
            AreaDraw.fillRounded(graphics, barX, barY, barWidth * this.progress, 4F, 2F,
                    AreaDraw.withAlpha(ACCENT, alpha * e));
        }
    }
}

// 显示：
DynamicAreaApi.show(new CustomProgressArea());
// 完成后：
DynamicAreaApi.hide();
```

要点：

- 管理器会在需要时（主要是当前主岛及转场涉及的旧/新主岛，子岛不单独测量）以 `expanded=false` 和 `expanded=true` 调用 `measure`，返回内容需要的目标尺寸。管理器会对目标尺寸做平滑过渡，所以内容尺寸变化（例如文字变长）不会瞬移。
- `render` 的坐标原点为当前帧领域本体的左上角，单位是逻辑像素；`canvas.width()/height()` 是当前帧经过动画插值后的实际领域本体尺寸。
- 管理器会先设置整体缩放与偏移，并把内容裁剪在矩形领域本体范围内；不需要也不应该自己再处理配置中的缩放、偏移。
- 用 `canvas.ageMs()` 驱动内容自身的时间线，用 `canvas.expandProgress()` 在紧凑与详细布局之间插值，用 `canvas.alpha()` 处理进出场淡入淡出。
- 持续时间很长的内容（如音乐播放器）可返回 `0` 常驻，并在不再需要时调用 `DynamicAreaApi.hide()`。

---

## API 参考

### `DynamicAreaApi`

入口类，所有方法均为静态。

| 方法 | 说明 |
| --- | --- |
| `show(AreaContent content)` | 显示一个内容。若 `content.presentation() == AreaContent.Presentation.SIDE_QUEUE`，内容进入独立的右侧侧边队列，按 ID 新增或原地刷新，不占主岛/子岛槽位；否则按普通队列处理：若已有同 ID 的外层岛，则把内容追加到该岛的内部 FIFO 队列末尾（不改变外层队列顺序与当前主岛，也不生成新子岛）；若想原地更新当前内容请使用 `replace(content)`；否则创建新岛插入外层队列最左侧并选为主岛，已有队列时播放“新主岛从左侧延伸、旧主岛与旧子岛移动/退场”的转场，队列为空时播放普通的出现动画。若当前主岛正在收起，新内容会先排队；若正处在“子岛接替主岛”的转场中，新主岛会从当前画面直接接续下一次转场，不会把上升中的子岛瞬间钉成主岛。其他转场中的新内容排队等待。`content` 为 `null` 或配置禁用了灵动领域时忽略。非客户端主线程调用时会调度到客户端主线程执行。 |
| `replace(AreaContent content)` | 按 `content.id()` 查找已有外层岛或待上岛内容，原地替换其当前内容，不进入该岛内部 FIFO 队列；找不到返回 `false`。若新内容仍为 `SIDE_QUEUE`，也支持原地刷新同 ID 的侧边队列条目。已有岛会重置当前内容的计时，已有岛内部 FIFO 队列保持不变；主岛正在收起时拒绝替换并返回 `false`。主岛替换时，若新内容不支持展开会收回展开状态，新旧内容不同时先调用旧内容 `onHide()` 再调用新内容 `onShow()`；替换子岛、隐藏岛或待上岛内容不触发这些回调。同 ID 的多条待上岛内容会合并为一条替换内容。`content` 为 `null` 或配置禁用时返回 `false`。非客户端主线程调用时立即返回 `false`，并把替换请求调度到客户端主线程执行。 |
| `remove(ResourceLocation id)` | 按 ID 移除一座岛、侧边队列项或待上岛内容：主岛播放收起动画后移除，可见子岛淡出，隐藏项直接移除，侧边队列项淡出后移除；转场或收起进行中时可能返回 `false`，可在后续 tick 重试。成功返回 `true`。非客户端主线程调用时立即返回 `false`，并把移除请求调度到客户端主线程执行。 |
| `removeImmediately(ResourceLocation id)` | 按 ID 立即移除岛、侧边队列项或待上岛内容，不播放收起或淡出动画。会先结束引用该岛的转场/收起动画并直接删除；目标只存在于待上岛队列时直接取消并返回 `true`，目标只保留在旧转场快照中时会结束该转场并返回 `true`，目标完全不存在时返回 `false`。当前主岛被直接移除时调用其 `onHide()`；其余被直接丢弃的条目（子岛、隐藏项、侧边队列项、内部排队项）不会逐一触发生命周期回调。若主岛移除后已有下一座岛，该岛会立即接替为主岛并触发其 `onShow()`。非客户端主线程调用时立即返回 `false`，并把请求调度到客户端主线程执行。 |
| `isShowing(ResourceLocation id)` | 指定 ID 是否存在于外层队列（包含主岛、子岛、隐藏岛及其内部 FIFO 排队内容）、侧边队列或待上岛队列中；语义与本模组内部原先的 `containsArea(id)` 一致。非客户端主线程调用时返回 `false`。 |
| `isMain(ResourceLocation id)` | 指定 ID 是否为当前主岛；侧边队列与待上岛内容不算主岛。主岛正在播放收起动画时仍视为当前主岛。非客户端主线程调用时返回 `false`。 |
| `currentMainId()` | 当前主岛的 ID；主岛正在播放收起动画时仍返回该 ID；没有主岛（包括只显示侧边队列）或非客户端主线程调用时返回 `null`。 |
| `cancelRemove(ResourceLocation id)` | 取消指定主岛正在进行的居中收起动画并恢复显示；仅当该 ID 是当前主岛且处于居中收起时返回 `true`，取消后从当前宽度平滑恢复。方向性滑出/边界退出不受影响，非主岛或非收起状态返回 `false`。非客户端主线程调用时立即返回 `false`，并把请求调度到客户端主线程执行。 |
| `isMainLocked()` | 当前主岛是否被锁定。非客户端主线程调用时返回 `false`。锁定/解锁仍由按键组合触发，公共 API 只提供查询。 |
| `hide()` | 让当前主岛播放收起动画并从外层队列移除（连同其内部排队内容）；其右侧的岛按位置接续为主岛（右侧为空时停在右空位）。非客户端主线程调用时会调度到客户端主线程执行。 |
| `clear()` | 立即清空整个外层队列、各岛内部队列、侧边队列、待上岛内容与进行中的转场/收起（不播放动画），并清除主岛锁定状态。生命周期回调边界：只对清空前的当前主岛调用 `onHide()`；子岛、隐藏岛、侧边队列项、内部排队项与待上岛内容会被直接丢弃，不会逐一触发 `onHide()`。音乐岛、AE2 合成岛等持续存在的播放/任务源会在之后的更新周期里检测到界面已不存在并自动重建；第三方内容若被外部 `clear()` 清空，需要自行在数据源仍有效时重新 `show`。非客户端主线程调用时会调度到客户端主线程执行。 |
| `isShowing()` | 当前是否有显示中或收起中的内容。非客户端主线程调用时返回 `false`。 |
| `isExpanded()` | 当前是否处于展开（详细）状态（且内容可展开）。非客户端主线程调用时返回 `false`。 |
| `setExpanded(boolean expanded)` | 设置展开状态。当前无内容、正在收起、转场中或内容不可展开时返回 `false`。非客户端主线程调用时返回 `false` 且不执行。 |
| `toggleExpanded()` | 在紧凑与详细间切换；成功返回 `true`，正在收起或转场中返回 `false`。非客户端主线程调用时返回 `false` 且不执行。 |
| `reload()` | 热重载：重新读取资源包与配置目录的 JSON 定义，然后调用所有 `onReload` 回调，返回加载数量。非客户端主线程调用时立即返回 `0`，并把重载与回调调度到客户端主线程执行。 |
| `setProgress(int color, float percent)` | 沿当前主岛内侧边缘显示进度环：`color` 为 ARGB 颜色，`percent` 为 0~100 的百分比。进度环从岛的中心上方开始，沿逆时针方向推进；超出范围会被限制。进度环紧贴岛边缘内侧绘制，不超出岛轮廓，看起来像一条描边。进度环绑定到调用时的当前主岛，岛变成右侧子岛时会继续跟随显示，岛被移除时消失。非客户端主线程调用时会调度到客户端主线程执行。 |
| `setProgress(ResourceLocation id, int color, float percent)` | 按内容 ID 给已有岛（外层队列或侧边队列）设置进度环，绑定到该 ID 对应的岛，避免异步更新时主岛已经切换导致的误绑定；目标不存在（含仅存在于待上岛队列）时不做任何事。颜色、百分比与绘制语义同上。非客户端主线程调用时会调度到客户端主线程执行。 |
| `clearProgress()` | 清除当前主岛的进度环。非客户端主线程调用时会调度到客户端主线程执行。 |
| `clearProgress(ResourceLocation id)` | 清除指定 ID 已有岛的进度环；目标不存在时不做任何事。非客户端主线程调用时会调度到客户端主线程执行。 |
| `onReload(Runnable hook)` | 注册热重载回调；每次热重载（命令、设置界面完成/关闭时、F3+T/资源包重载、其他模组调用 `reload()`）都会调用。 |
| `removeReloadHook(Runnable hook)` | 注销之前注册的热重载回调；重复注销无副作用。 |
| `setBackend(Backend backend)` | `@ApiStatus.Internal`，由客户端初始化时注册内部后端；**不是公共 API**，外部模组不要调用。 |
| `runReloadHooks()` | `@ApiStatus.Internal`，仅由 `reload()` 内部调用；**不是公共 API**，外部模组不要调用。 |
| `Backend`（嵌套接口） | `@ApiStatus.Internal`，内部桥接接口；**不是公共 API**，第三方不要实现或依赖。鼠标手势、主岛导航、锁定写入、渲染驱动与 tick 驱动等能力同样保持内部。 |

没有暴露“修改默认配置”的方法；配置由模组自己的设置界面管理。主岛锁定只提供 `isMainLocked()` 只读查询，没有公开的锁定写入 API；鼠标手势、主岛导航、渲染与 tick 驱动等由内部管理器处理，不通过 `DynamicAreaApi` 暴露。

#### 线程规则

- `DynamicAreaApi` 只应在客户端使用。`show`、`hide`、`clear`、`setProgress`（两个重载）、`clearProgress`（两个重载）、`replace`、`remove`、`removeImmediately`、`cancelRemove` 与 `reload` 在客户端主线程直接执行；从其他线程调用时会通过 `Backend.execute(Runnable)` 调度到客户端主线程。
- 有返回值的操作在非客户端主线程调用时不会阻塞等待结果：`replace`/`remove`/`removeImmediately`/`cancelRemove` 返回 `false`、`reload` 返回 `0`，请求仍会稍后在客户端主线程执行；`isShowing()`、`isShowing(id)`、`isExpanded()`、`setExpanded`、`toggleExpanded`、`isMain(id)`、`currentMainId()`、`isMainLocked()` 直接返回 `false`/`null`，不会调度。
- `Backend` 为兼容既有实现提供了默认方法：`isOnClientThread()` 默认返回 `true`，`execute(Runnable)` 默认直接执行，`replace`/`remove`/`removeImmediately`/`isShowing(ResourceLocation)` 与新增的主岛查询、取消收起、按 ID 进度环方法均有默认实现（返回 `false`/`null` 或空操作）；本模组注册的后端会使用 Minecraft 客户端主线程判断与调度。自定义后端如需支持跨线程调用，应覆盖这些方法。注意：`Backend` 及其桥接方法标为 `@ApiStatus.Internal`，不是公共 API。
- 建议始终在客户端主线程调用 API；`onReload` 回调在客户端主线程执行。

`setProgress(color, percent)` 绑定到调用时点的当前主岛，`clearProgress()` 清除该主岛的进度环，岛变为子岛后进度环也会跟随，一直显示到该岛被移除或调用 `clearProgress`。异步更新或可能发生主岛切换时，建议使用按 ID 绑定的 `setProgress(id, color, percent)` / `clearProgress(id)`：进度环绑定到该 ID 对应的已有岛（外层队列或侧边队列），目标不存在时不做任何事。可通过客户端命令 `/dynamic_area demo progress` 查看进度环演示岛（5 秒走完一圈，再保留 3 秒后消失）。如果内容需要逐帧自动更新进度（例如教程提示），也可以重写 `AreaContent` 的 `progressRingColor()` / `progressRingPercent()`。

### `AreaContent`

| 成员 | 默认值 | 说明 |
| --- | --- | --- |
| `ResourceLocation id()` | 必须实现 | 唯一标识，用于日志与报错定位 |
| `Presentation presentation()` | `Presentation.NORMAL` | 呈现方式。`NORMAL` 作为普通岛参与主岛/子岛队列；`SIDE_QUEUE` 表示使用独立的右侧常驻队列，不占用主岛/子岛槽位。核心按该属性分派，不再用 `instanceof` 判断具体药水类型；内容可结合自身配置动态返回不同值（药水内容只在“始终显示药水岛”配置生效时返回 `SIDE_QUEUE`） |
| `AreaSize measure(AreaMeasureContext context)` | 必须实现 | 返回当前帧目标尺寸（按 `context.expanded()` 分别给出胶囊与详细尺寸） |
| `void render(AreaCanvas canvas)` | 必须实现 | 在领域本体内绘制内容 |
| `int priority()` | `0`（`NORMAL`） | 兼容保留；当前队列按入队顺序排列，不参与主岛切换顺序 |
| `boolean canExpand()` | `true` | 是否允许展开为详细界面 |
| `int borderColor()` | `0` | 可选边框颜色（ARGB）；非 0 时沿岛的外轮廓绘制一圈边框。透明度为 0 时不绘制 |
| `int progressRingColor()` | `0` | 可选内容自定义进度环颜色（ARGB）；返回非 0 时每帧按 `progressRingPercent()` 绘制环形进度，岛缩小为子岛后仍会跟随显示。若当前岛通过 `DynamicAreaApi.setProgress` 设置了进度环，则以 API 设置为准 |
| `float progressRingPercent()` | `0` | 可选内容自定义进度环百分比（0~100），与 `progressRingColor()` 配合使用；每次渲染都会读取，适合随时间变化且需要在子岛上同步更新的进度 |
| `int subIslandProgressRingColor()` | 沿用 `progressRingColor()` | 可选：作为子岛时圆形边缘进度环的颜色（ARGB）；默认与主岛进度环颜色相同，返回 0 时不绘制 |
| `float subIslandProgressRingPercent()` | 沿用 `progressRingPercent()` | 可选：作为子岛时的进度环百分比（0~100）；默认与主岛进度相同 |
| `ProgressRingAnimation progressRingAnimation()` | `NONE`（或由旧开关转换为 `FILL`） | 可选进度环动画配置：`NONE` 无动画、`EASE` 百分比变化按三次贝塞尔曲线缓动、`FILL` 进度环出现/离开显示时从 0 填充或缩回、`EASE_AND_FILL` 同时启用。主岛有常驻进度环的内容（如药水、AE2）在岛整体加入/离开显示时播放 `FILL`；只有子岛进度环的内容（如音乐岛）在子岛出现、升回主岛时播放；与 `progressRingPercent()` 配合由管理器统一执行 |
| `boolean subIslandProgressRingAnimated()` | `false` | 兼容旧实现的开关；新实现请改用 `progressRingAnimation()`。只覆盖本方法时等价于返回 `FILL` 或 `NONE` |
| `long displayDurationMs()` | `-1` | 自身显示时间：`>0` 指定毫秒；`0` 永不自动消失；`<0` 使用配置默认时长（默认 5000 毫秒）。成为外层岛的当前内容（或同 ID 内部队列的队首）时开始计时；展开为详细界面期间不会自动收起，退回缩略时若已超时则立即收起 |
| `void tick()` | 空 | 仅对当前主岛内容每个客户端 tick 调用一次；子岛、隐藏岛与待上岛内容不会收到调用 |
| `void onShow()` | 空 | 成为当前主岛显示内容时在主线程调用（新岛成为主岛、导航切换、从空位返回、主岛内同 ID 队列切换到下一项，以及 `replace` 替换当前主岛内容且新旧内容不同时） |
| `void onHide()` | 空 | 离开当前主岛显示时在主线程调用（变为子岛/隐藏、被导航移开、主岛收起移除、主岛内容切换到下一项、`replace` 替换当前主岛内容且新旧内容不同时、`clear()`、`removeImmediately(id)` 直接移除当前主岛、配置禁用等） |
| `@Nullable AreaIcon subIslandIcon(long ageMs)` | `null` | 该岛位于主岛右侧成为子岛时，子岛内显示的紧凑图标；参数为该内容自成为岛内当前内容起已经显示的实时毫秒数（每帧传入，不是让位时冻结的值），每帧调用。返回 `null` 时子岛内显示白色占位标记 |
| `int subIslandAccentColor()` | 白色 | 子岛中图标的着色 |

内建的 `SimpleAreaContent` 使用自身图标与强调色作为子岛图标；成就通知使用奖杯图标并按稀有度着色；配方通知使用当前关闭锁/开锁图标。

`presentation()` 默认返回 `Presentation.NORMAL`。返回 `Presentation.SIDE_QUEUE` 时进入独立右侧常驻队列：该队列不占主岛/子岛槽位，以圆形缩略样式始终显示在其他岛右侧，按上岛顺序排列。核心根据该属性分派，不再用 `instanceof` 判断具体药水类型；第三方内容同样可以声明侧边呈现。药水内容会结合自身配置动态返回 `SIDE_QUEUE` 或 `NORMAL`（需同时开启“禁用药水主岛”与“始终显示药水岛”）。若 `presentation()` 抛出异常，核心按 `NORMAL` 处理并限频记录日志，不中断主岛队列。。

生命周期回调不保证与被直接丢弃的每个条目严格配对：`clear()` 只对清空前的当前主岛调用 `onHide()`；`removeImmediately(id)` 只对当前主岛调用 `onHide()`。子岛、隐藏岛、侧边队列项、内部排队项与待上岛内容被 `clear()` / `removeImmediately` 直接丢弃时不会逐一触发回调；若主岛被 `removeImmediately` 移除后已有下一座岛，该岛会立即接替为主岛并触发 `onShow()`。`removeImmediately` 与 `clear` 都不播放收起/淡出动画。`clear()` 后的自动恢复边界见上文 `DynamicAreaApi.clear()`：音乐岛、AE2 合成岛会自愈，第三方内容需自行重新 `show`。

内容按 `id` 归组：相同 `id` 的新内容通过 `show` 进入已有外层岛的内部 FIFO 队列，不会作为新的外层队列项；不同 `id` 才会创建新的外层岛。`replace(content)` 则按 `id` 原地替换已有岛（或待上岛内容）的当前内容，不进入内部 FIFO；没有匹配项时返回 `false`。

### `InteractiveAreaContent`

`top.fmutren.dynamic_area.api.InteractiveAreaContent`（`@OnlyIn(Dist.CLIENT)`）是可选的详细界面交互扩展，已移至 `api` 包并作为公共 API；实现类通常同时实现 `AreaContent`。只有**当前主岛、处于展开状态且内容实现了该接口**时，管理器才分发以下事件；子岛、隐藏岛、侧边队列内容不会收到。

| 方法 | 默认值 | 说明 |
| --- | --- | --- |
| `boolean onAreaClick(double localX, double localY, float expandProgress, float width, float height)` | `false` | 详细界面中的鼠标左键点击。`localX`/`localY` 是相对领域本体左上角的逻辑坐标（与 `measure`/`render` 的坐标系一致），已按整体缩放换算；`expandProgress` 为当前展开进度（0~1），`width`/`height` 为当前领域逻辑尺寸。内容按自身布局判断是否命中按钮等区域；返回 `true` 表示消费此次点击，管理器不会再把它传给下层界面。全局显示开启时，命中详细界面内部按钮的点击同样优先于主岛展开/收起等指针手势。 |
| `boolean onAreaNavigation(boolean left)` | `false` | 详细界面下按下 ←/→ 时调用，`left` 为 `true` 表示 ←，`false` 表示 →。返回 `true` 表示消费该方向键，不再执行主岛队列导航；返回 `false` 表示不消费，由管理器继续按自身规则处理（详细界面已展开期间通常不会切换主岛）。音乐岛通过本接口实现上一首/下一首切换，并在按钮灰显时仍消费方向键以避免误切主岛队列。 |

`onAreaClick` 的局部坐标可能落在内容范围之外，内容应按自身布局判断是否处于可点击区域，只在命中时返回 `true`。

### `AreaMeasureContext`

| 方法 | 说明 |
| --- | --- |
| `Font font()` | 客户端字体 |
| `boolean expanded()` | 为 `true` 时正在测量详细态，为 `false` 测量紧凑态 |
| `long ageMs()` | 当前内容自出现起经过的毫秒数 |
| `float expandProgress()` | 展开进度提示：测量紧凑态时为 `0`，测量详细态时为 `1` |

### `AreaCanvas`

| 方法 | 说明 |
| --- | --- |
| `GuiGraphics graphics()` | 原版绘制入口 |
| `Font font()` | 客户端字体（便捷方法） |
| `float width()` / `float height()` | 当前帧实际绘制尺寸（已包含进出场与形态插值） |
| `boolean expanded()` | 目标形态是否为展开 |
| `float expandProgress()` | 展开进度 0~1（已缓动）：0 胶囊，1 详细圆角矩形 |
| `float subIslandMorph()` | 主岛紧凑内容收缩成子岛图标的布局进度（0~1，已缓动）；子岛升回主岛时从 1 回到 0，普通主岛与详细态为 0。可用于让图标在胶囊布局与子岛图标布局之间平滑缩放、移动到目标位置 |
| `long ageMs()` | 当前内容自出现起经过的毫秒数 |
| `float appearProgress()` | 出现动画进度 0~1（已缓动） |
| `float disappearProgress()` | 消失动画进度 0~1（未消失为 0） |
| `float alpha()` | 内容整体不透明度；内部会再乘上内容自身的淡入淡出系数（通常可近似理解为出现进度 × (1 − 消失进度)） |

`expandProgress()` 与 `ageMs()` 是两个独立时间线：前者由按键切换驱动，后者用于成就通知等内建的时间序列动画。

### `AreaSize` / `AreaMeasureContext`

- `AreaSize(float width, float height)`：不可变 record；非法/负值会被归零。
- `AreaMeasureContext`：测量上下文 record，字段 `font`、`expanded`、`ageMs`、`expandProgress`。

### `AreaIcon`

| 方法 | 说明 |
| --- | --- |
| `AreaIcon.NONE` | 不绘制 |
| `AreaIcon.texture(ResourceLocation)` | 贴图图标，按 128×128 解释；贴图为白色剪影，会被传入颜色着色 |
| `AreaIcon.texture(ResourceLocation, int textureSize)` | 贴图图标，显式指定正方形贴图像素边长 |
| `AreaIcon.item(ItemStack)` | 物品图标，以物品原始外观绘制（不会着色） |
| `void render(GuiGraphics, float x, float y, float size, int argb, float alpha)` | 自定义图标实现入口 |

贴图路径示例：`ResourceLocation.fromNamespaceAndPath("mymod", "textures/gui/my_icon.png")`，对应 `assets/mymod/textures/gui/my_icon.png`。

### `SimpleAreaContent`

标准布局实现。常量：`DEFAULT_COMPACT_HEIGHT = 30F`，`DEFAULT_EXPANDED_HEIGHT = 58F`。通过 `SimpleAreaContent.builder(...)` 构造。

### `AreaPriority`

| 常量 | 值 | 用途 |
| --- | --- | --- |
| `LOW` | `-100` | 保留常量 |
| `NORMAL` | `0` | 默认 |
| `HIGH` | `100` | 内建通知使用（当前不参与队列排序） |

### `AreaDraw`

绘制/颜色/缓动工具：

| 方法 | 说明 |
| --- | --- |
| `fillRounded(GuiGraphics, x, y, width, height, radius, argb)` | 填充圆角矩形（GPU 顶点绘制：圆弧近似 + 边缘羽化抗锯齿，支持 alpha；不再逐像素生成填充） |
| `withAlpha(int color, float alpha)` | 替换透明度（0~1） |
| `lerpColor(int from, int to, float t)` | ARGB 颜色插值 |
| `parseColor(String, int fallback)` | 解析 `#RRGGBB` 或 `#AARRGGBB` |
| `easeInCubic / easeOutCubic / easeInOutCubic / smoothstep(float)` | 缓动 |
| `clamp(float, min, max)` / `lerp(float, float, float)` | 数值工具 |

---

## 状态、队列与切换

- 灵动领域维护一个**外层队列**，顺序为 **从左（最新）到右（较旧）**；每个 `id` 在外层队列中只占一座岛。此外还有一个独立的**侧边队列**，用于呈现声明 `Presentation.SIDE_QUEUE` 的内容（见下）。每次 `show(content)`（普通队列内容）：
  - 若已有相同 `id` 的外层岛：把内容追加到该岛的内部 FIFO 队列末尾，不改变外层队列顺序和当前主岛，不播放导航转场，也不会产生新子岛；
  - 若没有相同 `id` 的岛：创建新岛插入外层队列最左侧并选为主岛；已有队列时播放“新岛从左侧延伸、旧主岛与旧子岛移动/退场”的转场，队列为空时播放普通的出现动画。
  - 若主岛正在收起，`show` 会先把内容排入待上岛队列；若正处在“子岛接替主岛”的转场中，会从当前画面衔接下一次转场，新主岛进入时正在上升的子岛平滑回到子岛槽位，不会先钉成主岛再移动。其他转场中的新内容排队等待。
- **呈现方式与侧边队列**：`AreaContent.presentation()` 默认 `NORMAL`；声明 `SIDE_QUEUE` 的内容进入独立右侧队列，不占主岛/子岛槽位，以圆形缩略样式始终显示在其他岛右侧，按上岛顺序排列，不参与主岛导航。药水内容只在“始终显示药水岛”配置生效（需同时开启“禁用药水主岛”）时返回 `SIDE_QUEUE`，否则返回 `NORMAL`。`show` 对侧边队列按 ID 新增或原地刷新，`replace`、`remove`、`removeImmediately`、`isShowing`、`clear` 均覆盖侧边队列。核心按该属性分派，不依赖具体药水类型。
- 选区可以位于外层队列的实际岛，也可以位于队列两侧各一个的**空位**（`-1` 左空位、`entries.size()` 右空位）。主岛存在时显示为胶囊/详细圆角矩形，主岛右侧的队列项按配置 `subIslandCount` 显示为子岛（默认 1，可设为 0~5；每座子岛与缩略胶囊等高，只显示其当前内容的紧凑图标），其余岛隐藏。空位时不显示任何内容。
- **同 ID 岛内排队**：一座岛保存自己的内部 FIFO 队列，同一时刻只有其当前内容在显示。当前内容到期后，内部队首内容在同一个岛内接续成为当前内容并重新开始自身计时；轮播时不重置岛的出现/展开/尺寸状态，而是旧内容淡出、新内容淡入。岛内的内容不占用外层队列位置，不会触发外层导航转场。外层岛只有在内部队列耗尽且当前内容到期后才整体消失。
- **原地替换、移除与取消收起**：`replace(content)` 按 `id` 查找已有外层岛（优先）或待上岛内容，原地替换其当前内容，不进入内部 FIFO 队列；若新内容仍为 `SIDE_QUEUE`，也支持原地刷新同 ID 的侧边队列条目。已有岛会重置当前内容计时，但该岛已有的内部 FIFO 队列保持不变。主岛正在收起时 `replace` 返回 `false`；主岛替换时，若新内容不支持展开会收回展开状态；新旧内容不同时先调用旧内容 `onHide()`、再调用新内容 `onShow()`；替换子岛、隐藏岛或待上岛内容不触发这些回调。同 ID 的多条待上岛内容会合并为一条替换内容。`remove(id)` 按 ID 移除（主岛收起动画、子岛淡出、隐藏项直接移除、侧边队列项淡出；转场/收起中可稍后重试）。`removeImmediately(id)` 立即移除、不播放收起/淡出动画，并结束引用目标岛的转场/收起；当前主岛被直接移除时触发其 `onHide()`，其余被直接丢弃的条目不逐一回调，若已有下一座岛则会立即接替为主岛并触发其 `onShow()`。`cancelRemove(id)` 仅取消当前主岛的居中收起并从当前宽度平滑恢复，方向性滑出/边界退出不受影响。`isShowing(id)` 同时检查外层队列、侧边队列与待上岛队列。持续更新同一 ID 的内容应使用 `replace`，`show` 仍保持同 ID 追加内部 FIFO 的语义。
- 队列导航（默认选中岛按键为左 Alt、切换按键为鼠标左键/右键，可在原版按键绑定中修改；选中岛按键是按住生效，绑定时主岛切换、同时按下锁定及音乐岛详细界面切歌均要求在按键触发时按住选中岛，松开即失效；选中岛按键解绑后所有前置判定自动取消，行为与旧版本一致；按住选中岛期间，绑定为切换按键的物理键对应的原版攻击/使用/选择方块交互会被取消，在其他界面上方全局显示时对应鼠标点击也不会传递给下层界面）：
  - `←`：主岛向左收缩消失，右侧第一座子岛向左延伸成为新主岛；其余子岛依次向左移动一个槽位，右侧新露出的队列项在最后一个槽位渐入缩放成新子岛。旧主岛留在外层队列中，位于新主岛左侧。若当前主岛已是外层队列最右端，则主岛顺着 `←` 方向滑出并收缩消失，停在右空位。
  - `→`：主岛右移并缩成第一座子岛，主岛左侧的岛从左侧向右延伸成为新主岛；其余子岛依次向右移动一个槽位，原最右端子岛在 0.2 秒内按缓动曲线缩放淡出到没有（变为隐藏岛）。若当前主岛已是外层队列最左端，则主岛顺着 `→` 方向滑出并收缩消失，停在左空位；右侧子岛留在原位淡出，不跟随主岛移动。
  - 在左空位继续按 `→` 或在右空位继续按 `←` 不会有任何反应；在左空位按 `←` 或在右空位按 `→` 会返回并重新播放相邻的主岛。
  - 客户端配置 `swapNavigationLogic`（默认 `false`）开启后，反转主岛队列切换的两个按键逻辑：向左切换按键执行原本向右切换按键的切换，向右切换按键执行原本向左切换按键的切换。该配置只影响主岛队列切换，不影响音乐岛等交互式详细界面中的切歌/内容交互方向，也不影响同时按下两个切换按键锁定主岛。
  - 客户端配置 `musicSwitchNeedsSelection`（默认 `true`）控制音乐岛详细界面切歌是否要求按住选中岛；仅在选中岛按键绑定时生效，关闭后详细界面切歌按键无需按住选中岛即可切歌。
  - 切换主岛时按顺序执行：先调用旧内容的 `onHide()`，再把选中项指向新主岛，然后调用新内容的 `onShow()`，最后启动转场。因此在 `onShow()` 中调用 `DynamicAreaApi.setProgress(...)` 时，进度环会绑定到新主岛而不是旧主岛；需要避免歧义时请使用带 ID 的 `setProgress(id, color, percent)`。
- **独立计时**：每座岛的当前内容在成为当前内容时根据自己的 `displayDurationMs()` 计算消失时间（未知值使用配置默认时长，`0` 表示永不消失），不因成为子岛/隐藏/切换主岛而重置；内部排队内容在成为当前内容时才开始计时。到期时：隐藏岛若内部还有排队内容则切换，否则直接移除；子岛同理，内部耗尽则子岛缩小淡出，后续队列项依次补入可见子岛槽位；主岛若处于缩略状态则先切换内部下一项，耗尽后播放收起动画并移除外层岛；若右侧还有可见子岛，收起结束后第一座子岛会从右侧向左延伸成为新主岛；若正值详细模式则不收起，但退回缩略时若已到期会立即切换或收起。`hide()` 会立即让当前主岛播放收起动画并移除整个外层岛（含内部排队内容）；`clear()` 清空整个外层队列、内部队列、侧边队列、待上岛内容与转场/收起，并且只对清空前的当前主岛调用 `onHide()`；音乐岛、AE2 合成岛会在后续更新周期自动重建，第三方内容需自行重新 `show`。
- 进入详细模式时所有子岛随展开进度**缩小并渐隐**，完全展开后不显示；退回缩略时恢复。
- 收起可以通过自动超时、`hide()` 或 `clear()` 触发；导航转场使用配置 `toggleDurationMs` 并全程按缓动曲线推进，子岛会随转场移动，退出可见范围的子岛使用独立的 0.2 秒缓动缩小淡出。主岛动画、尺寸与展开进度仍由管理器统一驱动。
- 主岛始终绘制在最上层：正常显示与导航转场中，子岛、旧主岛等次要元素先绘制，主岛最后绘制并抬升 Z 层；发生重叠时主岛遮挡子岛，子岛里的方块预览也不会盖住主岛。
- 进度环由 `DynamicAreaApi.setProgress(color, percent)`（绑定调用时的当前主岛）或 `setProgress(id, color, percent)`（按内容 ID 绑定已有岛，避免主岛切换歧义）、内容自定义的 `progressRingColor()` / `progressRingPercent()` 控制：紧贴岛的内侧边缘绘制圆角轮廓进度线（外缘与岛轮廓重合，不向外超出岛，看起来像一条描边），起点为岛的中心上方，沿逆时针方向按百分比推进；`clearProgress()` / `clearProgress(id)` 清除 API 进度环，目标不存在时不做任何事。API 进度环绑定到对应岛，岛变成子岛后继续跟随显示；它不影响内容尺寸与队列。内容自定义进度每帧读取，适合教程进度、药水剩余时间等会持续变化的值，即使缩小为子岛也能继续同步。内容还可以用 `subIslandProgressRingColor()` / `subIslandProgressRingPercent()` 单独控制子岛圆形边缘的进度环（默认沿用主岛进度环）。进度环动画由 `progressRingAnimation()` 统一配置：`EASE` 让百分比变化按三次贝塞尔曲线（`cubic-bezier(0.4, 0, 0.2, 1)`）从当前显示值平滑过渡到新目标；`FILL` 让环在出现/离开显示时从 0 填充到当前进度或缩回到 0。主岛有常驻进度环的内容在岛整体加入/离开显示时播放 `FILL`（主岛与子岛互换时环保持常驻）；只有子岛进度环的内容（主岛没有进度环）在子岛出现/升回主岛时播放 `FILL`，动画时长与转场时长一致。旧的 `subIslandProgressRingAnimated()` 仅作为兼容开关，只覆盖它时等价于 `FILL`。
- 切换按键的行为由客户端配置 `toggleMode` 控制：默认 `HOLD`（按住展开、松开缩回），可改为 `TOGGLE`（按一次切换并保持）。`setExpanded` / `toggleExpanded` 直接控制状态，不受按键模式影响。
- 展开动画结束后，内建成就是静态画面，不会继续播放其他动画；外部内容如需动画应在自己的 `render` 中自行驱动。
- 出现动画、收起动画、导航转场与展开动画的时长来自模组客户端配置（`enterDurationMs`、`exitDurationMs`、`toggleDurationMs` 与 `animationSpeed` 倍率），由管理器统一驱动，内容无需自行实现这些动画。
- 外观（黑色无阴影圆角背景、整体缩放、偏移、透明度、圆角半径与抗锯齿边缘）由管理器统一绘制；背景、子岛和进度环均直接提交 GPU 顶点几何，使用圆弧细分与边缘羽化，不逐像素生成。

---

## JSON 热加载定义

除了 Java 代码接入，还可以用 JSON 声明标准布局的界面，热加载定义使用 `SimpleAreaContent`：

- 资源包路径：`assets/<namespace>/dynamic_area/areas/<name>.json` → ID 为 `<namespace>:<name>`；
- 配置目录：`config/dynamic_area/areas/<name>.json` → ID 为 `dynamic_area:<name>`；同名 ID 覆盖资源包；
- 触发重载：`/dynamic_area reload`、设置界面点击“完成”或关闭时自动重载、F3+T/资源包重载、`DynamicAreaApi.reload()`；
- 显示：`/dynamic_area show <id>`。

字段详情见 [README 的 JSON 定义章节](../README.md#json-界面定义)。

JSON 定义只覆盖声明式标准布局；需要逐帧动画、自定义布局或复杂绘制时使用 Java API。

---

## 热重载回调

若你的内容依赖自己的数据（例如配置文件、下载列表、音乐信息），可以注册回调，在灵动领域热重载或客户端资源重载时刷新：

```java
DynamicAreaApi.onReload(() -> {
    // 重新读取你自己的数据，并重建当前显示的内容（如果需要）
    MyDownloadAreaData.refresh();
});
```

回调在客户端主线程执行；异常会被捕获并记录日志，不会影响其他回调。

---

## 内建通知如何接入

成就、配方、教程提示和 FTB Quests 任务完成提示通过监听 NeoForge 的 `ToastAddEvent` 拦截原版 Toast，取消后转换信息并 `show` 对应的领域内容；药水、音乐、AE2、HNN 等由客户端 tick / 网络 / 渲染事件驱动，Jade 由 Jade 插件驱动。下面的接入方式同样可以作为第三方实现相应集成的参考。

### 可选集成加载（内部实现）

- 可选模组的客户端兼容类（音乐元数据解析 / 播放源、AE2、FTB Quests、HNN）统一由 `client/IntegrationLoader.java` 反射加载：`loadClientClass(...)` 调用静态无参初始化，`loadClientInstance(...)` 实例化并校验类型；反射或链接错误只记录日志，不影响主程序。Jade 通过自己的插件入口加载。
- 集成的初始化、每 tick 刷新与退出世界重置集中在 `client/ClientIntegrationRegistry.java`：`initAll()` 依次初始化音乐、AE2、FTB Quests、HNN，`tickAll(Minecraft)` 刷新药水与音乐，`resetAll()` 在退出世界时重置药水与音乐追踪状态。
- 精妙背包的服务端桥 `BackpackMusicServerBridge` 与操作载荷 `BackpackMusicActionPayload` 都已移至 `network` 包（不再是 `client.music`）；`DynamicAreaNetwork` 仅在对应模组（精妙背包 / AE2）存在时注册可选通道。
- 上述类以及内部渲染桥 `ClientAreaRenderBridge`、内部生命周期状态桥 `ClientAreaInternals`（均标 `@ApiStatus.Internal`）、包级私有的进度环辅助 `AreaProgressRingRenderer` 均属于内部实现，不是公共 API；第三方接入请使用 `DynamicAreaApi`、`AreaContent` / `InteractiveAreaContent` 等公共 API。

### 成就通知（`AdvancementToast`）

- 标题：`DisplayInfo.getTitle()`；
- 图标：`DisplayInfo.getIcon()`；
- 类型与配色：`DisplayInfo.getType()` → `TASK` 白色、`GOAL` 紫色、`CHALLENGE` 金色；
- 状态文字：`AdvancementType.getDisplayName()`（原版的“进度/目标/挑战已达成”翻译）；
- 来源：沿父级链向上查找，显示最后可达祖先的显示标题（父链中途断开时同样使用最后可达的祖先）；若本身没有可用父级或祖先标题缺失，则回退为美化命名空间；
- 优先级 `HIGH`，显示时长取配置 `achievementDurationMs`；
- 成就通知展开时图标在原先单轴翻转的基础上加入另一方向的轴，绕 X、Y 两轴翻转（旋转中心固定在图标中心，仅应用屏幕平面的旋转投影，图标全程留在领域本体内并从原位置平滑移动到左上角）；状态文字完整展示后在 0.2 秒内向左慢速滑动并淡出，退出完成后成就名称在 0.2 秒内向右滑入渐显；状态文字展示完成前即使展开详细界面也不会提前强制切换；
- 若关闭配置 `interceptAchievementToasts` 或读取成就信息失败，不取消事件，原版 Toast 正常显示。

### 配方解锁通知（`RecipeToast`）

- 配置 `interceptRecipeToasts` 开启时拦截原版配方解锁 Toast；即使某条配方读取不到产物也会先取消原版 Toast（仅不上岛该条内容），避免原版 RecipeToast 留在 ToastComponent 中被后续配方直接合并而绕过拦截；
- 从 `RecipeToast` 的配方列表读取产物 `Recipe.getResultItem(RegistryAccess)`，按物品与组件去重；
- 内容由 `RecipeAreaContent` 承担：缩略阶段先显示关闭的锁图标与“新的配方已解锁”，停留 0.5 秒后播放开锁动画（锁图标上下快速抖动，关闭的锁过渡为开锁图标）；展开后图标切换为解锁物品图标，解锁物品每 1 秒按列表上下翻动并渐出/渐入切换，下方灰色小字同步翻动渐隐渐显显示对应物品名称；
- 连续解锁多个配方时合并到同一个内容（正在显示或正在队列中），展开后依次轮换展示；
- 关闭配置或读取不到任何产物时保留原版 Toast。

### FTB Quests 任务完成通知（`ToastQuestObject`）

- FTB Quests 是可选依赖，位于 `client/ftb/` 的入口只在 `ftbquests` 模组存在时通过反射加载；未安装 FTB Quests 时不会解析 FTB 相关类；
- 监听 `ToastAddEvent`，拦截 `dev.ftb.mods.ftbquests.client.gui.ToastQuestObject`；仅处理封装 `Quest` 的任务完成提示，章节等其他 `QuestObject` 保留 FTB 原样；通过反射读取 Toast 中的任务对象；
- 配置 `ftbQuestsIntegration`（默认 `true`，设置界面“上岛信息配置 → FTB任务”）关闭时不拦截；
- 内容由 `FtbQuestAreaContent` 承担：缩略态左侧为随模组附带的“任务完成”勾选图标（`textures/gui/ftb_quest.png`），右侧先显示“任务已完成”，停留 0.5 秒后切换为任务名称；展开详细界面时图标双轴翻转为任务图标（通过 `Icon.draw` 适配 FTB Library 图标，空图标回退为完成图标），下方灰色小字显示该任务的描述（取任务描述中的文本行，最多两行并自动截断）；
- ID 使用 `ftbquest/<任务 ID>`，显示时长沿用 `achievementDurationMs`；开启通知提示音时播放原版提示音。

### 教程通知（`TutorialToast`）

- 监听 `ToastAddEvent`，拦截原版 `TutorialToast`（首次进入世界时的 WASD 提示等），读取图标、标题、说明和进度信息；
- 内容由 `TutorialAreaContent` 承担，采用边框条设计，可展开显示完整标题与说明；可进度的教程在岛内侧显示进度环；
- 读取失败时不取消事件，保留原版 Toast。

### 药水效果

- 每个客户端 tick 由 `PotionEffectTracker` 读取玩家当前生效效果，每个效果使用独立 ID（`potion/<namespace>/<path>`）；
- 效果出现时 `show` 一个 `PotionAreaContent`，效果结束时通过 `remove(id)` 进入灵动领域统一的移除流程；
- 药水显示时长设为 `0`（由效果本身存续驱动），内容在测量/渲染时读取剩余时间与等级，进度环按剩余时长反向推进；配置 `disablePotionMainIsland`（设置界面“样式配置 → 禁用药水主岛”）开启后，药水岛作为主岛时也只以子岛圆形缩略样式绘制（居中图标与圆形进度环），不显示主岛胶囊和剩余时间文字；配置 `alwaysShowPotionIslands`（设置界面“样式配置 → 始终显示药水岛”）开启后，药水岛不进入主岛/子岛队列，而是保存到管理器内部的独立右侧队列，始终以圆形缩略样式绘制在其他岛右侧，按上岛顺序排列，普通岛的主岛/子岛切换不会改变药水岛的位置或数量；该配置仅在 `disablePotionMainIsland` 开启时有效，关闭“禁用药水主岛”会自动关闭它，读取配置文件时也会强制关闭无效组合；普通主岛出现/消失时独立药水队列只做水平平滑平移；药水岛整体加入/离开显示时进度环按 `FILL` 配置从 0 填充/缩回，主岛与子岛切换时环保持常驻不变；剩余时间被刷新/延长时，时间文字以淡入方式更新，主岛与子岛转场时时间文字也会渐入/渐出（位置和样式不变）；颜色可在“上岛信息配置 → 药水自定义...”中按效果覆盖，开启“药水”上岛开关时原版右上角药水层会被隐藏。药水岛固定为紧凑胶囊，`canExpand()` 返回 `false`，不提供详细界面。

### Jade 集成

- Jade 是可选客户端依赖，位于 `client/jade/` 的插件入口只在 Jade 存在时加载；
- 插件在 Jade 目标更新后创建或刷新 Jade 岛：同一座岛存在期间只原地更新预览、标题和详细行，目标消失时使用灵动领域自己的收起/淡出动画；
- 目标因消失而开始的居中收起尚未完成时又重新出现，会取消这次收起并从当前宽度平滑恢复，不重建岛、不重新播放入场动画；
- 开启“上岛信息配置 → Jade”且 Jade HUD 可显示时，原版 Jade 提示会被隐藏；未安装 Jade 或关闭该开关时，不影响其他通知，原版 Jade 恢复显示；
- 详细态只有物品名称和图标由灵动领域带动画，其余提示行直接使用 Jade 自己的 `BoxElement`/`Tooltip` 布局；其他模组通过 Jade 追加的行、标题行额外元素和回调内容也会保留。Lite 模式额外收集完整内容，并补跑 `tooltipCollected` 回调；
- 挖掘方块时，Jade 岛复用灵动领域的进度环显示 Jade 的破坏进度，颜色使用 Jade 当前进度条调色板；停止挖掘后环消失，是否显示遵循 Jade 的破坏进度配置。

### AE2 合成集成

- AE2 是可选依赖，位于 `client/ae2/` 的客户端入口只在 AE2 存在时通过反射加载，`ae2/` 中的可选服务端实现也只在实际收到网络请求时加载；未安装 AE2 时不会解析这些类；
- 仅在玩家携带 AE2 终端（无线终端、无线合成终端以及 AE2 的各类终端部件）且任务由该玩家自己发起时显示；携带判定复用 AE2 的 `SearchInventoryEvent.getItems`（AE2 的完成提醒判定也使用这个事件，因此包含 Curios 等饰品栏），并额外检查副手；配置 `ae2CraftingIntegration` 默认开启；
- 服务端同时安装本模组与 AE2 时，客户端每 0.5 秒通过可选通道查询一次进行中的进度：`Ae2CraftingRequestPayload`（C→S）携带可选的详细任务 ID，`Ae2CraftingProgressPayload`（S→C）返回任务列表、任务完成/取消结果以及按需的步骤列表；
- 进度环实时显示合成进度，进度变化时以三次贝塞尔曲线缓动平滑过渡；缩略态左侧为目标物品图标，右侧在“合成中...”与目标物品名称之间轮播（取不到名称时回退为物品 ID）；详细态在轮播下方显示任务步骤（物品名与“正在合成 / 计划合成 / 可用数量”及数量，按 AE2 合成 CPU 界面的语义；最多显示 7 项步骤及 1 行剩余项提示）；步骤只在打开详细界面时请求和回传，关闭后继续只同步进度；
- 任务完成时用“已完成”内容替换同一座岛并保留 10 秒；取消时直接移除对应岛；
- 服务端没有该可选通道时，不显示正在合成的任务，只在 AE2 原版完成任务提醒 `FinishedJobToast` 出现时取消原版提示，并在灵动领域上显示 10 秒的“已完成”提醒（该提醒已由 AE2 按“需携带终端”的判定生成，灵动领域不再重复检查）；
- 玩家不再携带 AE2 终端、关闭功能配置或离开世界时移除所有 AE2 合成岛。
### 敌对神经网络兼容（Hostile Neural Networks）

- Hostile Neural Networks（HNN）与 Placebo 是可选依赖，位于 `client/hnn/` 的入口只在 `hostilenetworks` 模组存在时通过反射加载，未安装时不会解析 HNN 相关类；
- 玩家主手、副手或 Curios 槽位携带生物学习机（Deep Learner）时，隐藏 HNN 原本的左上角 `hostilenetworks:deep_learner` GUI 层；学习机内 4 个槽位中的每个有效数据模型对应一座独立岛（`hostilenetworks/model_<槽位>`，槽位 0 在最左作为主岛）；
- 岛内容由 `HnnModelAreaContent` 承担：左侧图标直接渲染数据模型物品（与 HNN HUD 相同，内部显示该模型对应的模拟生物），缩略态右侧在生物名称与“训练中...”之间轮播；详细态下方显示“xx模型 剩余 n”（xx 取自 HNN 的模型等级名称，n 为 `DataModelInstance.getActionsNeeded()` 的剩余击杀数；模型等级与“模型”字样使用 HNN 当前等级的字体颜色）；
- 进度环颜色取下一等级颜色（故障模型取基础模型绿色、基础取进阶蓝色、进阶取卓越紫色、卓越取自我意识金色），满级自我意识使用金色满环；轮播状态在满级时变为“训练完成”与生物名称；
- `progressRingAnimation()` 返回 `ProgressRingAnimation.EASE_AND_FILL`：环进度变化按三次贝塞尔曲线缓动，岛出现/离开时播放环填充/缩回动画；
- 配置 `hostileNeuralNetworksIntegration`（默认 `true`，设置界面“上岛信息配置 → 敌对神经网络”）关闭时保留 HNN 原 HUD；学习机不再携带或槽位模型移除时通过 `remove(id)` 正常离岛。

- 另有可选客户端兼容 `ae2TerminalCompatibility`（默认 `true`，设置界面“样式配置 → AE2界面兼容”）：通过可选 Mixin 拦截 AE2 `MEStorageScreen.init()` 中 `TerminalStyle.getRows(int)` 的返回值，开启时仅 `TerminalStyle.FULL`（最长样式）减少 2 行（最少 2 行），`SMALL`/`MEDIUM`/`TALL` 等其他样式保持不变，关闭时保持原始高度；未安装 AE2 时 Mixin 不会加载/应用，切换开关后需要重新打开 AE2 终端生效。该开关在设置界面提供悬浮提示“该选项会减少AE2终端最长样式两排以防止UI遮挡”。

如果要接入其他模组的 Toast，建议在每个模组的事件处理器中判断 `event.getToast()` 类型，取消事件并调用 `DynamicAreaApi.show(new SimpleAreaContent(...))`。

---

## 注意事项

1. **客户端与线程**：API 仅限客户端使用，不要放进会在专用服务端执行的路径。`AreaContent` 的回调（`measure`、`render`、`tick`、`onShow`、`onHide` 等）都在客户端主线程执行。修改/重载类 API 从其他线程调用时会调度到客户端主线程，其中 `replace`/`remove`/`removeImmediately`/`cancelRemove`/`reload` 会立即返回 `false`/`0`；查询与展开状态方法（含 `isMain`、`currentMainId`、`isMainLocked`）在非主线程直接返回 `false`/`null`，不会调度；详见上文“线程规则”。建议始终在客户端主线程调用 API。
2. **性能**：`measure` 与 `render` 每帧都会调用，避免在其中做 I/O、分配大量对象或复杂计算。字体宽度测量可以缓存。
3. **展开状态**：`canExpand() == false` 时按键与 `setExpanded` 对当前内容无效。
4. **绘制**：内容坐标原点在领域本体左上角，已应用全局缩放；`graphics.enableScissor` 使用的是未缩放的 GUI 坐标，通常无需也不建议在内容里自行裁剪。
5. **配置禁用**：`enabled = false` 时 `show` 被忽略，tick 会清空当前界面与队列（含侧边队列）；仅对清空前的当前主岛调用 `onHide()`，其余条目不会逐一回调。HUD 不再绘制。
6. **F1 隐藏界面**、**F3 调试界面（可由配置隐藏）** 生效时不会绘制；没有客户端世界/玩家时残留内容会被清除。
7. **内部实现**：`ClientAreaRenderBridge`、`ClientAreaInternals`、`AreaProgressRingRenderer`、`BackpackMusicActionPayload`、`BackpackMusicServerBridge`、`IntegrationLoader`、`ClientIntegrationRegistry` 以及 `AreaManager` 的包级私有辅助类均不是公共 API，可能随版本调整，第三方不要直接引用。
