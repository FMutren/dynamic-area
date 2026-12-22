package top.fmutren.dynamic_area.client;

import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.ApiStatus;

/**
 * 内部渲染桥：Mixin 只通过这里调用最高层 HUD 渲染，不直接依赖管理器的其余内部状态。
 * 这不是公共 API。
 */
@OnlyIn(Dist.CLIENT)
@ApiStatus.Internal
public final class ClientAreaRenderBridge {
    private ClientAreaRenderBridge() {
    }

    public static void renderTopmost(GuiGraphics graphics) {
        AreaManager.INSTANCE.render(graphics);
    }
}
