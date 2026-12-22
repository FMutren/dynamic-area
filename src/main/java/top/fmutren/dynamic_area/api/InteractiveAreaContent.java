package top.fmutren.dynamic_area.api;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 可选交互扩展：内容可以在详细界面中接收鼠标点击与 ← / → 方向键。
 * <p>
 * 只有当前主岛、处于展开状态且内容实现本接口时，管理器才会分发交互事件。
 * 鼠标坐标 ({@code localX}, {@code localY}) 是相对领域左上角的逻辑坐标（与内容
 * {@code measure} / {@code render} 使用的坐标系一致）；点击仅在指针位于内容范围内时调用。
 * <p>
 * 这是一个仅客户端 API，实现类可以同时实现 {@link AreaContent}。
 */
@OnlyIn(Dist.CLIENT)
public interface InteractiveAreaContent {
    /**
     * 详细界面中的鼠标左键点击。
     *
     * @param localX         相对领域左上角的逻辑 X 坐标
     * @param localY         相对领域左上角的逻辑 Y 坐标
     * @param expandProgress 当前展开进度（0~1）
     * @param width          当前领域逻辑宽度
     * @param height         当前领域逻辑高度
     * @return 是否已消费此次点击
     */
    default boolean onAreaClick(double localX, double localY, float expandProgress, float width, float height) {
        return false;
    }

    /**
     * 详细界面下按下 ← / → 时调用；{@code left} 为 true 表示 ←。
     *
     * @return true 表示消费该按键，不再执行主岛队列导航；false 表示继续执行导航
     */
    default boolean onAreaNavigation(boolean left) {
        return false;
    }
}
