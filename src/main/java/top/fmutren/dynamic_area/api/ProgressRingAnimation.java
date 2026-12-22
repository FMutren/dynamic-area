package top.fmutren.dynamic_area.api;

/**
 * 进度环动画配置项，可分别或组合启用两种动画：
 * <ul>
 *     <li>{@link #EASE}：进度百分比变化时使用三次贝塞尔曲线缓动，从当前显示值平滑过渡到新目标；</li>
 *     <li>{@link #FILL}：进度环出现/离开显示时从 0 填充到当前进度、或缩回到 0。
 *         主岛有进度环的内容（环常驻，如药水、AE2 合成岛）在岛整体加入或离开显示时播放；
 *         只有子岛进度环的内容（如音乐岛）在子岛出现、升回主岛时播放。</li>
 * </ul>
 * 由 {@link AreaContent#progressRingAnimation()} 返回，管理器统一执行。
 */
public enum ProgressRingAnimation {
    /** 不使用进度环动画。 */
    NONE(false, false),
    /** 仅使用贝塞尔曲线缓动。 */
    EASE(true, false),
    /** 仅使用出现/离开时的填充缩回动画。 */
    FILL(false, true),
    /** 同时使用贝塞尔缓动与填充缩回动画。 */
    EASE_AND_FILL(true, true);

    private final boolean easing;
    private final boolean fill;

    ProgressRingAnimation(boolean easing, boolean fill) {
        this.easing = easing;
        this.fill = fill;
    }

    /** 是否对进度百分比的变化使用贝塞尔缓动。 */
    public boolean usesEasing() {
        return this.easing;
    }

    /** 是否在进度环出现/离开显示时播放填充缩回动画。 */
    public boolean usesFill() {
        return this.fill;
    }
}
