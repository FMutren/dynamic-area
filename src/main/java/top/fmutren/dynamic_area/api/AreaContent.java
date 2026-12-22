package top.fmutren.dynamic_area.api;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

/**
 * 一个新的“领域界面”。实现本接口即可把任意界面接入灵动领域。
 * <p>
 * 常见做法是使用 {@link SimpleAreaContent} 声明标准布局；需要完全自定义时直接实现
 * 本接口，在 {@link #measure(AreaMeasureContext)} 里根据内容返回胶囊/详细尺寸，并在
 * {@link #render(AreaCanvas)} 里用 {@link AreaCanvas#ageMs()} 与
 * {@link AreaCanvas#expandProgress()} 驱动自己的动画。
 */
@OnlyIn(Dist.CLIENT)
public interface AreaContent {
    /**
     * 内容的呈现方式。默认作为普通岛参与主岛/子岛队列；{@link Presentation#SIDE_QUEUE}
     * 表示内容使用独立的右侧常驻队列，不占用主岛/子岛槽位。
     * 核心按该属性分派，不依赖具体内容类型；内容可以结合自身配置动态返回不同呈现方式
     * （例如药水内容只在“始终显示药水岛”配置生效时返回 {@code SIDE_QUEUE}）。
     */
    enum Presentation {
        NORMAL,
        SIDE_QUEUE
    }

    /** 唯一标识，用于日志、命令与热加载覆盖。 */
    ResourceLocation id();

    /** 队列呈现方式；默认 {@link Presentation#NORMAL}。 */
    default Presentation presentation() {
        return Presentation.NORMAL;
    }

    /**
     * 测量目标尺寸。管理器会分别以 {@code expanded=false} 与 {@code expanded=true} 调用，
     * 并平滑过渡到返回的尺寸。尺寸完全由内容决定。
     */
    AreaSize measure(AreaMeasureContext context);

    /** 绘制内容。坐标原点为领域本体左上角，已裁剪在领域本体范围内。 */
    void render(AreaCanvas canvas);

    /** 兼容保留的优先级字段；当前队列按入队顺序排列并由左右按键切换主岛。 */
    default int priority() {
        return AreaPriority.NORMAL;
    }

    /** 是否允许通过按键展开为详细界面。 */
    default boolean canExpand() {
        return true;
    }

    /**
     * 可选：沿领域本体外轮廓绘制一圈边框（如教程提示的边框条设计）。
     *
     * @return ARGB 边框颜色；返回 0 或透明度为 0 时不绘制边框
     */
    default int borderColor() {
        return 0;
    }

    /**
     * 可选：由内容自己提供的贴岛内侧进度环颜色（ARGB）。返回 0 或透明度为 0 时不绘制。
     * 进度环紧贴岛边缘内侧绘制，不向外超出岛。
     * <p>
     * 与 {@link DynamicAreaApi#setProgress(int, float)} 不同，内容提供的进度会在每一帧按当前值绘制，
     * 即使岛缩小为子岛也能继续同步进展。若当前岛通过 API 设置了进度环，则以 API 进度为准。
     */
    default int progressRingColor() {
        return 0;
    }

    /**
     * 可选：由内容自己提供的进度环百分比（0~100）。与 {@link #progressRingColor()} 配合使用。
     */
    default float progressRingPercent() {
        return 0.0F;
    }

    /**
     * 可选：作为子岛时沿圆形边缘绘制的进度环颜色（ARGB）。默认沿用 {@link #progressRingColor()}，
     * 因此只重写主岛进度环的内容仍会在子岛显示同样的环。返回 0 时不绘制。
     */
    default int subIslandProgressRingColor() {
        return progressRingColor();
    }

    /**
     * 可选：作为子岛时的进度环百分比（0~100）。默认沿用 {@link #progressRingPercent()}。
     */
    default float subIslandProgressRingPercent() {
        return progressRingPercent();
    }

    /**
     * 可选：进度环动画配置，可组合贝塞尔缓动与出现/离开时的填充缩回动画。
     * 由管理器统一执行；默认根据 {@link #subIslandProgressRingAnimated()} 兼容转换为
     * {@link ProgressRingAnimation#FILL} 或 {@link ProgressRingAnimation#NONE}。
     *
     * @see ProgressRingAnimation
     */
    default ProgressRingAnimation progressRingAnimation() {
        return this.subIslandProgressRingAnimated() ? ProgressRingAnimation.FILL : ProgressRingAnimation.NONE;
    }

    /**
     * 兼容旧实现的开关：主岛收缩成子岛时，子岛进度环是否从 0 动画到当前百分比。
     * 新实现应改用 {@link #progressRingAnimation()}（例如返回
     * {@link ProgressRingAnimation#FILL} 或 {@link ProgressRingAnimation#EASE_AND_FILL}）；
     * 只覆盖本方法时管理器也会按 {@link ProgressRingAnimation#FILL} 处理。
     */
    default boolean subIslandProgressRingAnimated() {
        return false;
    }

    /**
     * 自动收起前的显示时长（毫秒）。
     * <ul>
     *     <li>{@code > 0}：使用该时长；</li>
     *     <li>{@code 0}：永不自动收起，只能被替换或手动隐藏；</li>
     *     <li>{@code < 0}（默认）：使用配置中的“默认显示时长”。</li>
     * </ul>
     * 展开为详细界面期间不会自动收起，但计时会继续；退回缩略状态时若时长已到会立即收起，
     * 否则继续显示剩余时间。
     */
    default long displayDurationMs() {
        return -1L;
    }

    /** 仅对当前主岛内容每个客户端 tick 调用一次，可用于更新音乐、进度等动态数据；子岛与隐藏岛不会收到调用。 */
    default void tick() {
    }

    /** 内容开始显示时调用（在主线程）。 */
    default void onShow() {
    }

    /** 内容停止显示时调用（自动收起完成、被替换或调用 {@code clear()} 时，在主线程）。 */
    default void onHide() {
    }

    /**
     * 被后来的内容“让位”后，缩略右侧子岛中显示的紧凑图标。
     *
     * @param ageMs 该内容自成为岛内当前内容起已经显示的实时毫秒数（每帧传入，而非让位时冻结的值），
     *              可用于返回当前状态的图标
     * @return 子岛图标；返回 {@code null}（默认）时显示一个白色占位标记
     */
    @Nullable
    default AreaIcon subIslandIcon(long ageMs) {
        return null;
    }

    /** 子岛中图标的着色，默认白色。 */
    default int subIslandAccentColor() {
        return 0xFFFFFFFF;
    }
}
