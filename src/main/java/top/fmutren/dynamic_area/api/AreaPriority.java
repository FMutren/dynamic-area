package top.fmutren.dynamic_area.api;

/**
 * 推荐的优先级常量（兼容保留）。当前队列按入队顺序（从左侧入）排列并由左右按键切换主岛，优先级暂不参与排序。
 */
public final class AreaPriority {
    public static final int LOW = -100;
    public static final int NORMAL = 0;
    public static final int HIGH = 100;

    private AreaPriority() {
    }
}
