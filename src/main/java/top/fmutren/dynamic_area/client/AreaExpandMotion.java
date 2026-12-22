package top.fmutren.dynamic_area.client;

import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix4f;
import top.fmutren.dynamic_area.api.AreaDraw;

/**
 * 成就 / 配方展开时共用的图标动画：
 * 图标从紧凑胶囊位置平滑移动到详细界面左上角并放大；
 * 在原先单轴翻转的基础上加入另一方向的轴，绕 X、Y 两轴旋转（最大 90° 到侧立）并切换图标，再反翻回正面。
 * <p>
 * 这里不会把完整的 3D 旋转矩阵压到 PoseStack 上，而只取旋转在屏幕平面的 2×2 投影、保持 Z / 深度轴不变。
 * 这样旋转中心始终固定在图标中心，物品图标渲染内部使用的 Z 偏移不会被旋转到屏幕 X/Y 上，
 * 避免图标从领域本体/游戏窗口外被甩进来并被裁剪。图标全程位于领域本体内部，旋转后的包围盒也不会超出原图标范围。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaExpandMotion {
    public static final float COMPACT_ICON_SIZE = 16.0F;
    public static final float DETAIL_ICON_SIZE = 24.0F;
    /** 紧凑胶囊图标中心（相对于领域本体左上角）。 */
    public static final float COMPACT_ICON_CENTER_X = 18.0F;
    public static final float COMPACT_ICON_CENTER_Y = 15.0F;
    /** 详细界面左上角图标中心。 */
    public static final float DETAIL_ICON_CENTER_X = 26.0F;
    public static final float DETAIL_ICON_CENTER_Y = 24.0F;

    private static final float SLIDE_IN_DISTANCE = 14.0F;
    private static final float HALF_FLIP = (float) (Math.PI / 2.0);

    private AreaExpandMotion() {
    }

    /** 图标图层的绘制回调，坐标为以图标中心为原点的左上角坐标。 */
    @FunctionalInterface
    public interface IconLayer {
        void paint(GuiGraphics graphics, float x, float y, float size, float alpha);
    }

    /**
     * 绘制展开/收起过程中的翻转图标。
     *
     * @param graphics 绘制入口
     * @param expandProgress 展开进度 0~1（向内收起时从 1 回到 0，动画自然反向）
     * @param appearProgress 出现进度 0~1，用于从左侧滑出
     * @param alpha          整体不透明度
     * @param before         展开进度 &lt; 0.5 时绘制的旧图标（如奖杯、锁）
     * @param after          展开进度 &ge; 0.5 时绘制的新图标（如成就物品、解锁物品）
     */
    public static void renderIcon(GuiGraphics graphics, float expandProgress, float appearProgress, float alpha,
                                  IconLayer before, IconLayer after) {
        float t = AreaDraw.clamp(expandProgress, 0.0F, 1.0F);
        float slide = 1.0F - AreaDraw.clamp(appearProgress, 0.0F, 1.0F);

        // 图标只在领域本体内部从胶囊位置平滑移动到详细界面左上角位置（无向外甩出的弧线位移）
        float centerX = AreaDraw.lerp(COMPACT_ICON_CENTER_X, DETAIL_ICON_CENTER_X, t) - slide * SLIDE_IN_DISTANCE;
        float centerY = AreaDraw.lerp(COMPACT_ICON_CENTER_Y, DETAIL_ICON_CENTER_Y, t);
        float size = AreaDraw.lerp(COMPACT_ICON_SIZE, DETAIL_ICON_SIZE, t);

        // X、Y 两轴旋转，最大 90°（侧立）时切换图标；只应用旋转在屏幕平面的 2×2 投影，
        // 保持 Z 轴不变，旋转中心固定在图标中心，避免物品渲染的 Z 偏移被旋进屏幕坐标。
        float angle = t < 0.5F ? HALF_FLIP * (t * 2.0F) : HALF_FLIP * ((1.0F - t) * 2.0F);
        Matrix4f rotation = new Matrix4f().rotationXYZ(angle, -angle, 0.0F);
        Matrix4f projection = new Matrix4f().identity()
                .m00(rotation.m00()).m01(rotation.m01())
                .m10(rotation.m10()).m11(rotation.m11());

        graphics.pose().pushPose();
        graphics.pose().translate(centerX, centerY, 0.0F);
        if (angle > 0.0001F) {
            graphics.pose().mulPose(projection);
        }
        IconLayer layer = t < 0.5F ? before : after;
        layer.paint(graphics, -size / 2.0F, -size / 2.0F, size, alpha);
        graphics.pose().popPose();
    }
}
