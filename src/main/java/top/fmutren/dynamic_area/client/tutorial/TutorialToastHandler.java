package top.fmutren.dynamic_area.client.tutorial;

import net.minecraft.client.gui.components.toasts.TutorialToast;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 拦截原版教程 Toast（例如首次进入世界时的 WASD 移动提示），改为在灵动领域上显示。
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = DynamicArea.MODID, value = Dist.CLIENT)
public final class TutorialToastHandler {
    private TutorialToastHandler() {
    }

    @SubscribeEvent
    public static void onToastAdd(ToastAddEvent event) {
        if (!Config.values().enabled) {
            return;
        }
        if (!(event.getToast() instanceof TutorialToast toast)) {
            return;
        }
        TutorialToastAccess.Data data = TutorialToastAccess.read(toast);
        if (data == null) {
            return;
        }
        event.setCanceled(true);
        DynamicAreaApi.show(new TutorialAreaContent(data.icon(), data.title(), data.message(), toast,
                data.progressable()));
    }
}
