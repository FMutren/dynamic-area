package top.fmutren.dynamic_area.client.ftb;

import dev.ftb.mods.ftblibrary.icon.Icon;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.api.AreaDraw;
import top.fmutren.dynamic_area.api.AreaIcon;

/**
 * FTB Library 图标的灵动领域适配器，支持物品图标、贴图图标及其他 FTB 图标类型。
 */
@OnlyIn(Dist.CLIENT)
final class FtbQuestIcon implements AreaIcon {
    private final Icon icon;

    FtbQuestIcon(Icon icon) {
        this.icon = icon;
    }

    @Override
    public void render(GuiGraphics graphics, float x, float y, float size, int color, float alpha) {
        if (this.icon == null || this.icon.isEmpty() || size <= 0.1F) {
            return;
        }
        float clampedAlpha = AreaDraw.clamp(alpha, 0.0F, 1.0F);
        if (clampedAlpha <= 0.001F) {
            return;
        }
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0.0F);
            float scale = size / 16.0F;
            graphics.pose().scale(scale, scale, 1.0F);
            graphics.setColor(1.0F, 1.0F, 1.0F, clampedAlpha);
            this.icon.draw(graphics, 0, 0, 16, 16);
        } finally {
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        }
    }
}
