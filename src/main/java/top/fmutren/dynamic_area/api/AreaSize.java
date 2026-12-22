package top.fmutren.dynamic_area.api;

/**
 * 灵动领域在紧凑态与展开态下的目标尺寸（单位为逻辑像素，尚未乘配置的整体缩放）。
 *
 * @param width  宽度
 * @param height 高度
 */
public record AreaSize(float width, float height) {
    public static final AreaSize ZERO = new AreaSize(0.0F, 0.0F);

    public AreaSize {
        width = sanitize(width);
        height = sanitize(height);
    }

    private static float sanitize(float value) {
        return Float.isFinite(value) && value > 0.0F ? value : 0.0F;
    }
}
