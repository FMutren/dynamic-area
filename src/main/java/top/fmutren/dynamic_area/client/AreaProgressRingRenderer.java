package top.fmutren.dynamic_area.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;
import top.fmutren.dynamic_area.api.AreaDraw;

/**
 * 进度环几何与渲染：负责沿岛轮廓生成带羽化边缘的描边顶点并提交绘制。
 */
final class AreaProgressRingRenderer {
    /**
     * 进度环贴岛内侧绘制的线条粗细（本地坐标，会随整体缩放）。
     * 进度线向岛内缩进半个线宽，外缘正好落在岛轮廓上，不超出岛，看起来是一条描边。
     */
    private static final float RING_THICKNESS = 2.0F;

    private AreaProgressRingRenderer() {
    }

    /**
     * 绘制贴岛内侧的进度环：从岛的中心上方开始，沿逆时针方向按百分比推进。
     * 路径为贴边内缩的圆角矩形轮廓，线条外缘正好落在岛轮廓上，不向外超出岛，
     * 视觉上像一条沿岛边缘推进的描边。
     */
    static void draw(GuiGraphics graphics, float islandLeft, float islandTop, float islandWidth,
                     float islandHeight, float islandRadius, float alpha, int ringColor,
                     float ringPercent) {
        if (alpha <= 0.001F) {
            return;
        }
        float ratio = AreaDraw.clamp(ringPercent, 0.0F, 100.0F) / 100.0F;
        if (ratio <= 0.0001F) {
            return;
        }
        float colorAlpha = ((ringColor >>> 24) & 0xFF) / 255.0F;
        int color = AreaDraw.withAlpha(ringColor, colorAlpha * alpha);
        if (((color >>> 24) & 0xFF) == 0) {
            return;
        }

        // 线条向岛内收半个线宽；岛太小时等比例变细，保证整条环都留在岛内
        float thickness = Math.min(RING_THICKNESS, Math.min(islandWidth, islandHeight) / 2.0F);
        if (thickness <= 0.0F) {
            return;
        }
        float inset = thickness / 2.0F;
        float left = islandLeft + inset;
        float top = islandTop + inset;
        float width = islandWidth - thickness;
        float height = islandHeight - thickness;
        if (width <= 0.5F || height <= 0.5F) {
            return;
        }
        float radius = Math.min(Math.max(0.0F, islandRadius - inset), Math.min(width, height) / 2.0F);
        float perimeter = 2.0F * width + 2.0F * height - 8.0F * radius
                + (float) (Math.PI * 2.0 * radius);
        if (perimeter <= 0.01F) {
            return;
        }
        // 整条环直接提交 GPU 顶点：直线段只画一个四边形，圆角按约 2 像素弧长细分；
        // 线条两侧用顶点 alpha 羽化，整条环只刷新一次 GUI 批次。
        float remaining = perimeter * ratio;
        float centerX = left + width / 2.0F;
        float right = left + width;
        float bottomY = top + height;
        float topHalf = Math.max(0.0F, width / 2.0F - radius);
        float side = Math.max(0.0F, height - 2.0F * radius);
        float bottom = Math.max(0.0F, width - 2.0F * radius);
        float arc = (float) (Math.PI * 0.5 * radius);
        float feather = Math.min(0.5F, thickness * 0.25F);
        float[] endpoint = {centerX, top};
        VertexConsumer consumer = graphics.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = graphics.pose().last().pose();

        // 上边中点 → 左上角
        remaining = addRingStraight(consumer, pose, remaining, topHalf, centerX, top,
                left + radius, top, 0.0F, -1.0F, thickness, feather, color, endpoint);
        // 左上圆角
        remaining = addRingArc(consumer, pose, remaining, arc, left + radius, top + radius, radius,
                -(float) (Math.PI / 2.0F), thickness, feather, color, endpoint);
        // 左边
        remaining = addRingStraight(consumer, pose, remaining, side, left, top + radius,
                left, bottomY - radius, -1.0F, 0.0F, thickness, feather, color, endpoint);
        // 左下圆角
        remaining = addRingArc(consumer, pose, remaining, arc, left + radius, bottomY - radius, radius,
                (float) Math.PI, thickness, feather, color, endpoint);
        // 下边
        remaining = addRingStraight(consumer, pose, remaining, bottom, left + radius, bottomY,
                right - radius, bottomY, 0.0F, 1.0F, thickness, feather, color, endpoint);
        // 右下圆角
        remaining = addRingArc(consumer, pose, remaining, arc, right - radius, bottomY - radius, radius,
                (float) (Math.PI / 2.0F), thickness, feather, color, endpoint);
        // 右边
        remaining = addRingStraight(consumer, pose, remaining, side, right, bottomY - radius,
                right, top + radius, 1.0F, 0.0F, thickness, feather, color, endpoint);
        // 右上圆角
        remaining = addRingArc(consumer, pose, remaining, arc, right - radius, top + radius, radius,
                0.0F, thickness, feather, color, endpoint);
        // 右上角 → 上边中点
        addRingStraight(consumer, pose, remaining, topHalf, right - radius, top, centerX, top,
                0.0F, -1.0F, thickness, feather, color, endpoint);

        // 起点和进度末端做圆头收口
        addRingCap(consumer, pose, centerX, top, thickness / 2.0F, feather, color);
        if (Math.abs(endpoint[0] - centerX) + Math.abs(endpoint[1] - top) > 0.001F) {
            addRingCap(consumer, pose, endpoint[0], endpoint[1], thickness / 2.0F, feather, color);
        }
        graphics.flush();
    }

    /** 进度环的一段水平或垂直直线；只绘制当前进度实际经过的长度。 */
    private static float addRingStraight(VertexConsumer consumer, Matrix4f pose, float remaining, float available,
                                         float x0, float y0, float x1, float y1, float nx, float ny,
                                         float thickness, float feather, int color, float[] endpoint) {
        if (remaining <= 0.0001F || available <= 0.0001F) {
            return remaining;
        }
        float draw = Math.min(remaining, available);
        float currentX = x0 + (x1 - x0) * (draw / available);
        float currentY = y0 + (y1 - y0) * (draw / available);
        addRingStroke(consumer, pose, x0, y0, currentX, currentY, nx, ny, nx, ny,
                thickness, feather, color);
        endpoint[0] = currentX;
        endpoint[1] = currentY;
        return remaining - draw;
    }

    /** 进度环的一段圆弧（沿角度递减方向推进）；按弧长细分，使圆角始终平滑。 */
    private static float addRingArc(VertexConsumer consumer, Matrix4f pose, float remaining, float available,
                                    float centerX, float centerY, float radius, float startAngle,
                                    float thickness, float feather, int color, float[] endpoint) {
        if (remaining <= 0.0001F || available <= 0.0001F || radius <= 0.0001F) {
            return remaining;
        }
        float draw = Math.min(remaining, available);
        float swept = draw / radius;
        int segments = Math.max(1, (int) Math.ceil(draw / 2.0F));
        float angle = startAngle;
        float x = centerX + radius * (float) Math.cos(angle);
        float y = centerY + radius * (float) Math.sin(angle);
        for (int i = 1; i <= segments; i++) {
            float nextAngle = startAngle - swept * i / segments;
            float nextX = centerX + radius * (float) Math.cos(nextAngle);
            float nextY = centerY + radius * (float) Math.sin(nextAngle);
            addRingStroke(consumer, pose, x, y, nextX, nextY,
                    (float) Math.cos(angle), (float) Math.sin(angle),
                    (float) Math.cos(nextAngle), (float) Math.sin(nextAngle),
                    thickness, feather, color);
            angle = nextAngle;
            x = nextX;
            y = nextY;
        }
        endpoint[0] = x;
        endpoint[1] = y;
        return remaining - draw;
    }

    /**
     * 绘制一小段带羽化边缘的圆头线条。外缘顶点 alpha 为 0，核心顶点使用原始颜色，
     * 两个法线参数允许圆弧两端的法线不同，从而得到连续平滑的弯曲描边。
     */
    private static void addRingStroke(VertexConsumer consumer, Matrix4f pose,
                                      float ax, float ay, float bx, float by,
                                      float nax, float nay, float nbx, float nby,
                                      float thickness, float feather, int color) {
        float outer = thickness / 2.0F;
        float core = Math.max(0.0F, outer - feather);
        int transparent = color & 0x00FFFFFF;
        // 外缘羽化（四边形按 GUI 渲染类型的正面绕序填写）
        addRingVertex(consumer, pose, ax + nax * outer, ay + nay * outer, transparent);
        addRingVertex(consumer, pose, bx + nbx * outer, by + nby * outer, transparent);
        addRingVertex(consumer, pose, bx + nbx * core, by + nby * core, color);
        addRingVertex(consumer, pose, ax + nax * core, ay + nay * core, color);
        // 中间实心线芯
        addRingVertex(consumer, pose, ax + nax * core, ay + nay * core, color);
        addRingVertex(consumer, pose, bx + nbx * core, by + nby * core, color);
        addRingVertex(consumer, pose, bx - nbx * core, by - nby * core, color);
        addRingVertex(consumer, pose, ax - nax * core, ay - nay * core, color);
        // 内缘羽化
        addRingVertex(consumer, pose, ax - nax * core, ay - nay * core, color);
        addRingVertex(consumer, pose, bx - nbx * core, by - nby * core, color);
        addRingVertex(consumer, pose, bx - nbx * outer, by - nby * outer, transparent);
        addRingVertex(consumer, pose, ax - nax * outer, ay - nay * outer, transparent);
    }

    /** 进度环起止端的圆头；核心半径与线条的实心部分一致，外圈向透明羽化。 */
    private static void addRingCap(VertexConsumer consumer, Matrix4f pose, float centerX, float centerY,
                                   float radius, float feather, int color) {
        if (radius <= 0.0001F) {
            return;
        }
        float core = Math.max(0.0F, radius - feather);
        int transparent = color & 0x00FFFFFF;
        int segments = Math.max(6, Math.min(16, (int) Math.ceil(radius * 6.0F)));
        for (int i = 0; i < segments; i++) {
            float angle0 = (float) (Math.PI * 2.0 * i / segments);
            float angle1 = (float) (Math.PI * 2.0 * (i + 1) / segments);
            float cos0 = (float) Math.cos(angle0);
            float sin0 = (float) Math.sin(angle0);
            float cos1 = (float) Math.cos(angle1);
            float sin1 = (float) Math.sin(angle1);
            // 实心圆芯：中心重复两次，组成一个三角形
            addRingVertex(consumer, pose, centerX, centerY, color);
            addRingVertex(consumer, pose, centerX, centerY, color);
            addRingVertex(consumer, pose, centerX + core * cos1, centerY + core * sin1, color);
            addRingVertex(consumer, pose, centerX + core * cos0, centerY + core * sin0, color);
            // 外圈羽化
            addRingVertex(consumer, pose, centerX + core * cos0, centerY + core * sin0, color);
            addRingVertex(consumer, pose, centerX + core * cos1, centerY + core * sin1, color);
            addRingVertex(consumer, pose, centerX + radius * cos1, centerY + radius * sin1, transparent);
            addRingVertex(consumer, pose, centerX + radius * cos0, centerY + radius * sin0, transparent);
        }
    }

    private static void addRingVertex(VertexConsumer consumer, Matrix4f pose, float x, float y, int color) {
        consumer.addVertex(pose, x, y, 0.0F).setColor(color);
    }
}
