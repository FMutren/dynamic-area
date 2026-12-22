package top.fmutren.dynamic_area.api;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 传给 {@link AreaContent#render(AreaCanvas)} 的画布。
 * <p>
 * 绘制时坐标系已经被平移到领域的左上角，原点为领域本体左上角；{@link #width()} 与
 * {@link #height()} 是当前帧经过动画插值后的领域本体尺寸。管理器会先把内容裁剪在矩形领域本体
 * 范围内，因此内容在进出场时超出边缘的部分会被自动裁掉。整体缩放与偏移已经由管理器
 * 处理，自定义内容无需关心。
 */
@OnlyIn(Dist.CLIENT)
public interface AreaCanvas {
    /** 原版绘制入口，可用来绘制文本、物品图标等。 */
    GuiGraphics graphics();

    /** 客户端字体。 */
    default Font font() {
        return Minecraft.getInstance().font;
    }

    /** 当前帧领域本体宽度（逻辑像素）。 */
    float width();

    /** 当前帧领域本体高度（逻辑像素）。 */
    float height();

    /** 目标形态：用户是否已请求展开。 */
    boolean expanded();

    /** 展开动画进度：0 为胶囊，1 为详细圆角矩形，中间值正在过渡。 */
    float expandProgress();

    /**
     * 可选：主岛紧凑内容正在收缩成子岛图标的布局进度（0→1，已缓动）。
     * 子岛升回主岛时从 1 回到 0；普通主岛与详细态为 0。内容可用它在胶囊布局与子岛图标布局之间平滑过渡。
     */
    default float subIslandMorph() {
        return 0.0F;
    }

    /** 当前内容自出现起经过的毫秒数（不受暂停影响）。 */
    long ageMs();

    /** 出现动画进度（0→1，已缓动）。 */
    float appearProgress();

    /** 消失动画进度（0→1，已缓动；未消失时为 0）。 */
    float disappearProgress();

    /** 内容整体不透明度；会乘上内容自身的内部淡入淡出系数，通常可近似理解为出现进度 × (1 - 消失进度)。 */
    float alpha();
}
