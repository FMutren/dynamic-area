package top.fmutren.dynamic_area.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.client.ClientAreaRenderBridge;

/**
 * 在 GUI 最终刷新前绘制灵动领域，保证它位于界面、界面字体、HUD 叠加层和 Toast 之上。
 * 覆盖界面的规则仍然是：仅全局显示开启且不是 ESC 暂停/设置类界面时显示。
 */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
public abstract class GameRendererTopmostMixin {
    @Redirect(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphics;flush()V"))
    private void dynamicArea$renderTopmost(GuiGraphics graphics) {
        // 先把界面、字体、Toast 等尚未提交的批次绘制完，再绘制灵动领域。
        graphics.flush();
        Minecraft minecraft = Minecraft.getInstance();
        Screen screen = minecraft.screen;
        boolean visible = minecraft.level != null
                && minecraft.getOverlay() == null
                && (screen == null || (Config.values().globalAreaDisplay && !screen.isPauseScreen()));
        if (visible) {
            ClientAreaRenderBridge.renderTopmost(graphics);
            graphics.flush();
        }
    }
}
