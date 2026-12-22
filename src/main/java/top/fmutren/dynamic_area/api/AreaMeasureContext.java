package top.fmutren.dynamic_area.api;

import net.minecraft.client.gui.Font;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 测量回调的上下文。
 *
 * @param font            客户端字体，用于计算文本宽度
 * @param expanded        当前正在测量哪一种形态；{@code false} 为胶囊，{@code true} 为详细圆角矩形
 * @param ageMs           当前内容自出现起经过的毫秒数
 * @param expandProgress  展开进度（0 为紧凑态，1 为详细态）
 */
@OnlyIn(Dist.CLIENT)
public record AreaMeasureContext(Font font, boolean expanded, long ageMs, float expandProgress) {
}
