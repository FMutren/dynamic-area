package top.fmutren.dynamic_area.api;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix4f;

/**
 * 绘制与颜色工具。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaDraw {
    /** 圆角分段上限，用于固定复用缓冲的大小。 */
    private static final int MAX_SEGMENTS = 12;
    /** 圆角轮廓点数的上界：四段圆角 + 四条直边的端点。 */
    private static final int MAX_CONTOUR_POINTS = 4 * MAX_SEGMENTS + 8;
    /**
     * 每线程复用圆角轮廓缓冲，避免每帧为每个圆角矩形创建四个临时数组。
     * 渲染线程上只有一个调用者，ThreadLocal 同时避免其他线程调用时共享同一份数据。
     */
    private static final ThreadLocal<ContourBuffers> CONTOUR_BUFFERS =
            ThreadLocal.withInitial(ContourBuffers::new);

    private AreaDraw() {
    }

    /**
     * 绘制抗锯齿圆角矩形。几何体直接提交给 Minecraft 的 GPU 顶点缓冲：
     * 圆角用多段圆弧三角形近似，边缘用一圈由内向外渐隐的顶点色实现抗锯齿，
     * 不再逐像素做 4×4 超采样，也避免为每个像素单独触发一次 GUI 批次刷新。
     * 颜色支持 alpha。
     *
     * @param graphics 绘制入口
     * @param x        左上角 X
     * @param y        左上角 Y
     * @param width    宽度
     * @param height   高度
     * @param radius   圆角半径（自动限制在短边一半以内）
     * @param argb     ARGB 颜色
     */
    public static void fillRounded(GuiGraphics graphics, float x, float y, float width, float height, float radius, int argb) {
        if (width <= 0.0F || height <= 0.0F) {
            return;
        }
        int baseAlpha = (argb >>> 24) & 0xFF;
        if (baseAlpha == 0) {
            return;
        }
        float r = clamp(radius, 0.0F, Math.min(width, height) / 2.0F);
        // 抗锯齿羽化带。小尺寸形状按比例缩窄，避免把很小的图形整体羽化掉。
        float feather = Math.min(1.0F, Math.min(width, height) * 0.25F);
        if (feather <= 0.0001F) {
            return;
        }
        int segments = r > 0.0001F
                ? Math.max(3, Math.min(MAX_SEGMENTS, (int) Math.ceil(r)))
                : 0;

        // 复用本线程的临时缓冲，避免每次绘制都分配四个数组；构建轮廓时会覆盖所需的前 count 个位置。
        ContourBuffers buffers = CONTOUR_BUFFERS.get();
        float[] outerX = buffers.outerX;
        float[] outerY = buffers.outerY;
        float[] innerX = buffers.innerX;
        float[] innerY = buffers.innerY;
        int count = buildRoundedContour(x, y, width, height, r, segments, outerX, outerY);
        buildRoundedContour(x + feather, y + feather, width - feather * 2.0F, height - feather * 2.0F,
                Math.max(0.0F, r - feather), segments, innerX, innerY);

        VertexConsumer consumer = graphics.bufferSource().getBuffer(RenderType.gui());
        Matrix4f pose = graphics.pose().last().pose();
        float centerX = x + width / 2.0F;
        float centerY = y + height / 2.0F;
        int transparent = argb & 0x00FFFFFF;
        for (int i = 0; i < count; i++) {
            int next = i + 1 == count ? 0 : i + 1;
            // 内部不透明填充：以中心为扇心，每个边界段拆成一个退化四边形
            addGuiVertex(consumer, pose, centerX, centerY, argb);
            addGuiVertex(consumer, pose, centerX, centerY, argb);
            addGuiVertex(consumer, pose, innerX[next], innerY[next], argb);
            addGuiVertex(consumer, pose, innerX[i], innerY[i], argb);
            // 边缘羽化：内圈保持原色，外圈 alpha 降到 0
            addGuiVertex(consumer, pose, innerX[i], innerY[i], argb);
            addGuiVertex(consumer, pose, innerX[next], innerY[next], argb);
            addGuiVertex(consumer, pose, outerX[next], outerY[next], transparent);
            addGuiVertex(consumer, pose, outerX[i], outerY[i], transparent);
        }
        // 仍保留一次 flush：顶点直接提交到共享的 GUI 批次，而调用方随后可能切换剪裁、颜色或混合等 GL 状态，
        // 也可能绘制使用独立缓冲的几何体；GuiGraphics 在非托管模式下不会在每次状态切换前自动刷新。
        // 同时 flush 会在关闭深度测试的状态下绘制，与原先逐次 fill 的行为保持一致。
        graphics.flush();
    }

    /** 每个线程复用的圆角轮廓临时数组。 */
    private static final class ContourBuffers {
        private final float[] outerX = new float[MAX_CONTOUR_POINTS];
        private final float[] outerY = new float[MAX_CONTOUR_POINTS];
        private final float[] innerX = new float[MAX_CONTOUR_POINTS];
        private final float[] innerY = new float[MAX_CONTOUR_POINTS];
    }

    /**
     * 生成圆角矩形的顺时针轮廓点。起点是左上角圆弧的顶点；
     * 直线段只放两个端点，圆角按 segments 分段。
     */
    private static int buildRoundedContour(float x, float y, float width, float height, float radius,
                                           int segments, float[] outX, float[] outY) {
        float x1 = x + width;
        float y1 = y + height;
        float r = clamp(radius, 0.0F, Math.min(width, height) / 2.0F);
        float halfPi = (float) (Math.PI * 0.5);
        int n = 0;

        // 起点：左上角圆弧的顶点
        outX[n] = x + r;
        outY[n] = y;
        n++;
        // 上边
        outX[n] = x1 - r;
        outY[n] = y;
        n++;
        // 右上圆角
        for (int i = 1; i <= segments; i++) {
            float angle = -halfPi + halfPi * i / segments;
            outX[n] = x1 - r + r * (float) Math.cos(angle);
            outY[n] = y + r + r * (float) Math.sin(angle);
            n++;
        }
        // 右边
        outX[n] = x1;
        outY[n] = y1 - r;
        n++;
        // 右下圆角
        for (int i = 1; i <= segments; i++) {
            float angle = halfPi * i / segments;
            outX[n] = x1 - r + r * (float) Math.cos(angle);
            outY[n] = y1 - r + r * (float) Math.sin(angle);
            n++;
        }
        // 下边
        outX[n] = x + r;
        outY[n] = y1;
        n++;
        // 左下圆角
        for (int i = 1; i <= segments; i++) {
            float angle = halfPi + halfPi * i / segments;
            outX[n] = x + r + r * (float) Math.cos(angle);
            outY[n] = y1 - r + r * (float) Math.sin(angle);
            n++;
        }
        // 左边
        outX[n] = x;
        outY[n] = y + r;
        n++;
        // 左上圆角。最后一个点会回到起点，留到循环闭合，不重复写入。
        for (int i = 1; i < segments; i++) {
            float angle = (float) Math.PI + halfPi * i / segments;
            outX[n] = x + r + r * (float) Math.cos(angle);
            outY[n] = y + r + r * (float) Math.sin(angle);
            n++;
        }
        return n;
    }

    private static void addGuiVertex(VertexConsumer consumer, Matrix4f pose, float x, float y, int color) {
        consumer.addVertex(pose, x, y, 0.0F).setColor(color);
    }

    /** 将 RGB 颜色替换为指定透明度的 ARGB 颜色。 */
    public static int withAlpha(int rgbOrArgb, float alpha) {
        int a = normalizeTextAlpha(Math.round(clamp(alpha, 0.0F, 1.0F) * 255.0F));
        return (a << 24) | (rgbOrArgb & 0x00FFFFFF);
    }

    /**
     * Minecraft 的字体渲染 {@code Font.adjustColor} 会把 alpha 为 0~3 的颜色当成“未指定透明度”
     * 并强制改成不透明，导致文字在渐隐/渐显末尾突然闪回不透明。这里把非零的 0~3 提升为 4，
     * 实际不可见差异可以忽略，同时避免闪烁。
     */
    private static int normalizeTextAlpha(int alpha) {
        return alpha > 0 && alpha < 4 ? 4 : alpha;
    }

    /** 在两个颜色之间插值（包含 alpha）。 */
    public static int lerpColor(int from, int to, float t) {
        float f = clamp(t, 0.0F, 1.0F);
        int a = normalizeTextAlpha(Mth.lerpInt(f, (from >>> 24) & 0xFF, (to >>> 24) & 0xFF));
        int r = Mth.lerpInt(f, (from >> 16) & 0xFF, (to >> 16) & 0xFF);
        int g = Mth.lerpInt(f, (from >> 8) & 0xFF, (to >> 8) & 0xFF);
        int b = Mth.lerpInt(f, from & 0xFF, to & 0xFF);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** 解析 {@code #RRGGBB} 或 {@code #AARRGGBB}；失败时返回 {@code fallback}。 */
    public static int parseColor(String text, int fallback) {
        if (text == null) {
            return fallback;
        }
        String value = text.trim();
        if (value.startsWith("#")) {
            value = value.substring(1);
        }
        try {
            if (value.length() == 6) {
                return 0xFF000000 | Integer.parseInt(value, 16);
            }
            if (value.length() == 8) {
                return Integer.parseUnsignedInt(value, 16);
            }
        } catch (NumberFormatException ignored) {
        }
        return fallback;
    }

    /** 缓动：先慢后快。 */
    public static float easeInCubic(float t) {
        float f = clamp(t, 0.0F, 1.0F);
        return f * f * f;
    }

    /** 缓动：先快后慢。 */
    public static float easeOutCubic(float t) {
        float f = 1.0F - clamp(t, 0.0F, 1.0F);
        return 1.0F - f * f * f;
    }

    /** 缓动：两端慢中间快。 */
    public static float easeInOutCubic(float t) {
        float f = clamp(t, 0.0F, 1.0F);
        return f < 0.5F ? 4.0F * f * f * f : 1.0F - (float) Math.pow(-2.0F * f + 2.0F, 3.0F) / 2.0F;
    }

    /** 平滑阶跃曲线。 */
    public static float smoothstep(float t) {
        float f = clamp(t, 0.0F, 1.0F);
        return f * f * (3.0F - 2.0F * f);
    }

    /** 数值限制。 */
    public static float clamp(float value, float min, float max) {
        return value < min ? min : Math.min(value, max);
    }

    /** 线性插值。 */
    public static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }
}
