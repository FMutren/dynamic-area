package top.fmutren.dynamic_area.api;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 灵动领域对外接口入口。其他模组通过本类把自定义界面显示到灵动领域上。
 * <p>
 * 本类只能在客户端使用：它依赖客户端注册的 {@link Backend}，不承诺在专用服务端调用是安全的空操作，
 * 整合方应确保调用发生在客户端（例如客户端事件监听器或 {@code Dist.CLIENT} 分支）。本类本身不标注
 * {@code @OnlyIn}，也不会直接引用客户端类，但最终操作的是客户端 HUD。
 * <p>
 * 线程约束：修改/重载类操作（{@code show/hide/clear/setProgress/clearProgress/replace/remove/removeImmediately/cancelRemove/reload}）
 * 在客户端主线程直接执行；从其他线程调用时会通过 {@link Backend#execute(Runnable)} 调度到客户端主线程。
 * 其中有返回值的 {@code replace/remove/removeImmediately/cancelRemove} 与 {@code reload} 在非主线程调用时立即返回
 * {@code false}/{@code 0}，请求仍会稍后在客户端主线程执行。查询与展开状态操作（{@code isShowing/isExpanded/
 * setExpanded/toggleExpanded/isMain/currentMainId/isMainLocked} 与带 ID 的查询）在非客户端主线程调用时直接返回
 * {@code false}/{@code null}，不会调度。建议始终在客户端主线程调用。
 *
 * <pre>{@code
 * SimpleAreaContent content = SimpleAreaContent.builder(
 *         ResourceLocation.fromNamespaceAndPath("mymod", "download"),
 *         Component.literal("下载完成"))
 *     .subtitle(Component.literal("my_mod_v2.zip"))
 *     .icon(AreaIcon.item(new ItemStack(Items.DIAMOND)))
 *     .accent(0xFF3DDC97)
 *     .progress(1.0F)
 *     .durationMs(6000)
 *     .build();
 * DynamicAreaApi.show(content);
 * }</pre>
 */
public final class DynamicAreaApi {
    private static final AtomicReference<Backend> BACKEND = new AtomicReference<>();
    private static final List<Runnable> RELOAD_HOOKS = new CopyOnWriteArrayList<>();

    private DynamicAreaApi() {
    }

    /**
     * 客户端内部实现桥接。由本模组在客户端初始化时设置，其他模组无需调用。
     */
    @ApiStatus.Internal
    public interface Backend {
        /** 当前是否位于客户端主线程；默认视为 true 以兼容既有实现。 */
        default boolean isOnClientThread() {
            return true;
        }

        /** 把任务调度到客户端主线程执行；默认直接执行以兼容既有实现。 */
        default void execute(Runnable task) {
            task.run();
        }

        void show(AreaContent content);

        void hide();

        void clear();

        boolean isShowing();

        boolean isExpanded();

        /** 返回是否成功切换。 */
        boolean setExpanded(boolean expanded);

        /** 返回是否成功切换。 */
        boolean toggleExpanded();

        /** 重新读取领域定义，返回加载到的定义数量。 */
        int reload();

        /** 在当前岛上设置进度环（颜色 ARGB、百分比 0~100）。 */
        void setProgress(int color, float percent);

        /** 清除当前岛的进度环。 */
        void clearProgress();

        /** 按 content.id() 原地替换已有岛或待上岛内容；找不到或不支持时返回 false。 */
        default boolean replace(AreaContent content) {
            return false;
        }

        /** 按 ID 移除岛或待上岛内容；成功返回 true。 */
        default boolean remove(ResourceLocation id) {
            return false;
        }

        /** 指定 ID 是否存在于外层队列或待上岛队列中。 */
        default boolean isShowing(ResourceLocation id) {
            return false;
        }

        /** 按 ID 立即移除，不播放收起或淡出动画。 */
        default boolean removeImmediately(ResourceLocation id) {
            return false;
        }

        /** 目标是否是当前主岛。 */
        default boolean isMain(ResourceLocation id) {
            return false;
        }

        /** 当前主岛的 ID；没有主岛时返回 null。 */
        @Nullable
        default ResourceLocation currentMainId() {
            return null;
        }

        /** 取消正在进行的居中收起；仅当目标是当前主岛且处于居中收起时返回 true。 */
        default boolean cancelRemove(ResourceLocation id) {
            return false;
        }

        /** 当前主岛锁定状态。 */
        default boolean isMainLocked() {
            return false;
        }

        /** 按 ID 给已有岛设置进度环。 */
        default void setProgress(ResourceLocation id, int color, float percent) {
        }

        /** 按 ID 清除已有岛的进度环。 */
        default void clearProgress(ResourceLocation id) {
        }
    }

    /** 内部：由客户端初始化代码调用。 */
    @ApiStatus.Internal
    public static void setBackend(Backend backend) {
        BACKEND.set(backend);
    }

    /**
     * 在灵动领域上显示一个内容：插入队列最左侧并成为当前主岛；已有队列时播放左侧入队转场。
     * 主岛正在收起时内容会先排队；若子岛正在接替主岛，则直接衔接当前画面，避免子岛被瞬间钉成主岛。
     * 若已有同 ID 的外层岛，内容会追加到该岛内部 FIFO 队列末尾；需要原地更新当前内容请使用
     * {@link #replace(AreaContent)}。非客户端主线程调用时会调度到客户端主线程执行。
     */
    public static void show(AreaContent content) {
        Backend backend = BACKEND.get();
        if (backend == null || content == null) {
            return;
        }
        if (backend.isOnClientThread()) {
            backend.show(content);
        } else {
            backend.execute(() -> backend.show(content));
        }
    }

    /**
     * 按 {@code content.id()} 原地替换已有岛或待上岛内容的当前内容，不进入该岛内部 FIFO 队列。
     * 已有岛会重置当前内容的计时，已有岛内部 FIFO 队列保持不变；主岛正在播放收起动画时拒绝替换并返回
     * false。主岛替换时，若新内容不支持展开会收回展开状态，新旧内容不同时先调用旧内容 {@code onHide()}
     * 再调用新内容 {@code onShow()}；替换子岛、隐藏岛或待上岛内容不触发这些回调。同 ID 的多条待上岛
     * 内容会合并为一条替换内容。找不到对应 ID 的岛或待上岛内容时返回 false。非客户端主线程调用时
     * 立即返回 false，并把替换请求调度到客户端主线程执行。
     */
    public static boolean replace(AreaContent content) {
        Backend backend = BACKEND.get();
        if (backend == null || content == null) {
            return false;
        }
        if (!backend.isOnClientThread()) {
            backend.execute(() -> backend.replace(content));
            return false;
        }
        return backend.replace(content);
    }

    /**
     * 按 ID 移除一座岛或待上岛内容：主岛播放收起动画，可见子岛淡出，隐藏项直接移除。
     * 转场或收起进行中时可能返回 false，调用方可在后续 tick 重试。
     * 非客户端主线程调用时立即返回 false，并把移除请求调度到客户端主线程执行。
     */
    public static boolean remove(ResourceLocation id) {
        Backend backend = BACKEND.get();
        if (backend == null || id == null) {
            return false;
        }
        if (!backend.isOnClientThread()) {
            backend.execute(() -> backend.remove(id));
            return false;
        }
        return backend.remove(id);
    }

    /**
     * 按 ID 立即移除一座岛或待上岛内容，不播放收起或淡出动画。
     * <p>
     * 与 {@link #remove(ResourceLocation)} 不同，本方法会结束引用该岛的转场/收起动画并直接删除；
     * 当前主岛被直接移除时会调用其 {@code onHide()}，其余子岛、隐藏项、侧边队列与内部排队项不会逐一触发
     * 生命周期回调。目标只存在于待上岛队列时会直接取消并返回 {@code true}；目标完全不存在时返回 {@code false}。
     * 目标只存在于旧转场快照中时也会结束该转场并返回 {@code true}。
     * 非客户端主线程调用时立即返回 {@code false}，并把请求调度到客户端主线程执行。
     */
    public static boolean removeImmediately(ResourceLocation id) {
        Backend backend = BACKEND.get();
        if (backend == null || id == null) {
            return false;
        }
        if (!backend.isOnClientThread()) {
            backend.execute(() -> backend.removeImmediately(id));
            return false;
        }
        return backend.removeImmediately(id);
    }

    /**
     * 当前主岛 ID 是否等于指定 ID；主岛正在播放收起动画时仍视为当前主岛。
     * 非客户端主线程调用时返回 {@code false}。
     */
    public static boolean isMain(ResourceLocation id) {
        Backend backend = BACKEND.get();
        return backend != null && id != null && backend.isOnClientThread() && backend.isMain(id);
    }

    /**
     * 当前主岛 ID；主岛正在播放收起动画时仍返回该 ID；没有主岛或非客户端主线程调用时返回 {@code null}。
     */
    @Nullable
    public static ResourceLocation currentMainId() {
        Backend backend = BACKEND.get();
        return backend != null && backend.isOnClientThread() ? backend.currentMainId() : null;
    }

    /**
     * 取消指定主岛正在进行的居中收起动画并恢复显示。仅当该 ID 是当前主岛且处于居中收起时生效。
     * 非客户端主线程调用时立即返回 {@code false}，并把请求调度到客户端主线程执行。
     */
    public static boolean cancelRemove(ResourceLocation id) {
        Backend backend = BACKEND.get();
        if (backend == null || id == null) {
            return false;
        }
        if (!backend.isOnClientThread()) {
            backend.execute(() -> backend.cancelRemove(id));
            return false;
        }
        return backend.cancelRemove(id);
    }

    /** 当前主岛是否被锁定。非客户端主线程调用时返回 {@code false}。 */
    public static boolean isMainLocked() {
        Backend backend = BACKEND.get();
        return backend != null && backend.isOnClientThread() && backend.isMainLocked();
    }

    /** 让当前主岛播放收起动画并从外层队列移除（含其内部排队内容）。非客户端主线程调用时会调度到客户端主线程。 */
    public static void hide() {
        Backend backend = BACKEND.get();
        if (backend == null) {
            return;
        }
        if (backend.isOnClientThread()) {
            backend.hide();
        } else {
            backend.execute(backend::hide);
        }
    }

    /**
     * 立即清空整个外层队列、各岛内部队列与当前转场，不播放收起/淡出动画。
     * <p>
     * 生命周期回调语义：只会对清空前的当前主岛调用 {@code onHide()}；子岛、隐藏岛、内部排队项与待上岛内容
     * 会被直接丢弃，不会逐一调用 {@code onHide()}。音乐岛、AE2 合成岛等持续存在的播放/任务源会在之后的
     * 更新周期里检测到界面已不存在并自动重建；第三方内容若被外部 {@code clear()} 清空，需要自行在数据源
     * 仍有效时重新 {@link #show(AreaContent)}。非客户端主线程调用时会调度到客户端主线程。
     */
    public static void clear() {
        Backend backend = BACKEND.get();
        if (backend == null) {
            return;
        }
        if (backend.isOnClientThread()) {
            backend.clear();
        } else {
            backend.execute(backend::clear);
        }
    }

    /** 当前是否有正在显示（或收起中）的领域内容。非客户端主线程调用时返回 false。 */
    public static boolean isShowing() {
        Backend backend = BACKEND.get();
        return backend != null && backend.isOnClientThread() && backend.isShowing();
    }

    /**
     * 指定 ID 是否存在于外层队列或待上岛队列中（包含内部排队与尚未上岛的内容）。
     * 非客户端主线程调用时返回 false。
     */
    public static boolean isShowing(ResourceLocation id) {
        Backend backend = BACKEND.get();
        return backend != null && id != null && backend.isOnClientThread() && backend.isShowing(id);
    }

    /** 当前是否处于展开（详细）状态。非客户端主线程调用时返回 false。 */
    public static boolean isExpanded() {
        Backend backend = BACKEND.get();
        return backend != null && backend.isOnClientThread() && backend.isExpanded();
    }

    /** 设置展开状态；当前内容不支持展开或没有内容时返回 false。非客户端主线程调用时返回 false 且不执行。 */
    public static boolean setExpanded(boolean expanded) {
        Backend backend = BACKEND.get();
        return backend != null && backend.isOnClientThread() && backend.setExpanded(expanded);
    }

    /** 在紧凑与详细状态之间切换；没有可展开内容时返回 false。非客户端主线程调用时返回 false 且不执行。 */
    public static boolean toggleExpanded() {
        Backend backend = BACKEND.get();
        return backend != null && backend.isOnClientThread() && backend.toggleExpanded();
    }

    /**
     * 沿当前主岛内侧边缘显示进度环（像一条描边，不超出岛）：从岛的中心上方开始，沿逆时针方向显示。
     * 进度环绑定到当前岛；岛变成右侧子岛后会继续跟随显示，岛被移除时消失。
     * 非客户端主线程调用时会调度到客户端主线程。
     *
     * @param color   ARGB 颜色（例如 {@code 0xFF5AD8FF}），也可以直接传 0xRRGGBB
     * @param percent 进度百分比，范围 0~100；超出范围会被限制
     */
    public static void setProgress(int color, float percent) {
        Backend backend = BACKEND.get();
        if (backend == null) {
            return;
        }
        if (backend.isOnClientThread()) {
            backend.setProgress(color, percent);
        } else {
            backend.execute(() -> backend.setProgress(color, percent));
        }
    }

    /** 清除当前岛的进度环。非客户端主线程调用时会调度到客户端主线程。 */
    public static void clearProgress() {
        Backend backend = BACKEND.get();
        if (backend == null) {
            return;
        }
        if (backend.isOnClientThread()) {
            backend.clearProgress();
        } else {
            backend.execute(backend::clearProgress);
        }
    }

    /**
     * 按内容 ID 给已有岛设置进度环，适用于异步更新时主岛已经切换的场景。
     * 目标不存在时不做任何事。非客户端主线程调用时会调度到客户端主线程。
     */
    public static void setProgress(ResourceLocation id, int color, float percent) {
        Backend backend = BACKEND.get();
        if (backend == null || id == null) {
            return;
        }
        if (backend.isOnClientThread()) {
            backend.setProgress(id, color, percent);
        } else {
            backend.execute(() -> backend.setProgress(id, color, percent));
        }
    }

    /** 按内容 ID 清除已有岛的进度环。非客户端主线程调用时会调度到客户端主线程。 */
    public static void clearProgress(ResourceLocation id) {
        Backend backend = BACKEND.get();
        if (backend == null || id == null) {
            return;
        }
        if (backend.isOnClientThread()) {
            backend.clearProgress(id);
        } else {
            backend.execute(() -> backend.clearProgress(id));
        }
    }

    /**
     * 热重载：重新读取 JSON 领域定义（配置目录与资源包），并依次调用通过
     * {@link #onReload(Runnable)} 注册的回调。返回新加载的定义数量。
     * 非客户端主线程调用时立即返回 0，并把重载与回调调度到客户端主线程执行。
     */
    public static int reload() {
        Backend backend = BACKEND.get();
        if (backend == null) {
            runReloadHooks();
            return 0;
        }
        if (!backend.isOnClientThread()) {
            backend.execute(() -> {
                backend.reload();
                runReloadHooks();
            });
            return 0;
        }
        int count = backend.reload();
        runReloadHooks();
        return count;
    }

    /**
     * 注册一个热重载回调。每次热重载（包括设置界面完成/关闭时的自动重载、客户端命令
     * {@code /dynamic_area reload} 与资源包重载）都会调用它，方便自定义界面刷新自身数据。
     */
    public static void onReload(Runnable hook) {
        if (hook != null) {
            RELOAD_HOOKS.add(hook);
        }
    }

    /** 注销之前通过 {@link #onReload(Runnable)} 注册的回调；重复注销无副作用。 */
    public static void removeReloadHook(Runnable hook) {
        if (hook != null) {
            RELOAD_HOOKS.remove(hook);
        }
    }

    /** 内部：由 {@link #reload()} 调用。 */
    @ApiStatus.Internal
    public static void runReloadHooks() {
        for (Runnable hook : RELOAD_HOOKS) {
            try {
                hook.run();
            } catch (RuntimeException e) {
                org.slf4j.LoggerFactory.getLogger("dynamic_area").error("灵动领域热重载回调执行失败", e);
            }
        }
    }
}
