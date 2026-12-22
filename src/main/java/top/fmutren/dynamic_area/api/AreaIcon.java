package top.fmutren.dynamic_area.api;

import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 领域内图标。内置实现支持贴图与物品图标，也可以自行实现本接口绘制任意内容。
 */
@OnlyIn(Dist.CLIENT)
public interface AreaIcon {
    /** 不绘制任何内容。 */
    AreaIcon NONE = (graphics, x, y, size, color, alpha) -> {
    };

    /**
     * 在指定位置绘制图标。
     *
     * @param graphics 绘制入口
     * @param x        左上角 X
     * @param y        左上角 Y
     * @param size     图标边长
     * @param color    ARGB 颜色（贴图图标会按该颜色着色）
     * @param alpha    额外透明度（0~1）
     */
    void render(GuiGraphics graphics, float x, float y, float size, int color, float alpha);

    /**
     * 贴图图标：会以白色剪影的方式绘制并按 {@code color} 着色，适合单色图标。
     * 贴图应为正方形，默认按 128×128 解释。
     */
    static AreaIcon texture(net.minecraft.resources.ResourceLocation texture) {
        return texture(texture, 128);
    }

    /**
     * 贴图图标，显式指定正方形贴图的像素边长（例如 64 表示 64×64 贴图）。
     */
    static AreaIcon texture(net.minecraft.resources.ResourceLocation texture, int textureSize) {
        return new TextureIcon(texture, Math.max(1, textureSize));
    }

    /**
     * 物品图标：以物品原始外观绘制，不会被着色。
     */
    static AreaIcon item(net.minecraft.world.item.ItemStack stack) {
        return new ItemIcon(stack);
    }

    /** 贴图图标实现。 */
    @OnlyIn(Dist.CLIENT)
    final class TextureIcon implements AreaIcon {
        private final net.minecraft.resources.ResourceLocation texture;
        private final int textureSize;

        public TextureIcon(net.minecraft.resources.ResourceLocation texture, int textureSize) {
            this.texture = texture;
            this.textureSize = textureSize;
        }

        @Override
        public void render(GuiGraphics graphics, float x, float y, float size, int color, float alpha) {
            int argb = AreaDraw.withAlpha(color, alpha);
            float r = ((argb >> 16) & 0xFF) / 255.0F;
            float g = ((argb >> 8) & 0xFF) / 255.0F;
            float b = (argb & 0xFF) / 255.0F;
            float a = ((argb >>> 24) & 0xFF) / 255.0F;
            graphics.pose().pushPose();
            graphics.pose().translate(x, y, 0.0F);
            float scale = size / this.textureSize;
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.setColor(r, g, b, a);
            graphics.blit(this.texture, 0, 0, 0.0F, 0.0F, this.textureSize, this.textureSize,
                    this.textureSize, this.textureSize);
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        }
    }

    /** 物品图标实现。 */
    @OnlyIn(Dist.CLIENT)
    final class ItemIcon implements AreaIcon {
        private final net.minecraft.world.item.ItemStack stack;

        public ItemIcon(net.minecraft.world.item.ItemStack stack) {
            this.stack = stack.copy();
        }

        @Override
        public void render(GuiGraphics graphics, float x, float y, float size, int color, float alpha) {
            if (this.stack.isEmpty()) {
                return;
            }
            graphics.pose().pushPose();
            graphics.pose().translate(x, y, 0.0F);
            float scale = size / 16.0F;
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.setColor(1.0F, 1.0F, 1.0F, AreaDraw.clamp(alpha, 0.0F, 1.0F));
            graphics.renderFakeItem(this.stack, 0, 0);
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        }
    }
}
