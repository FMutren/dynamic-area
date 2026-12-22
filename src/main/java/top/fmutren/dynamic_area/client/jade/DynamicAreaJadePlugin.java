package top.fmutren.dynamic_area.client.jade;

import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import top.fmutren.dynamic_area.DynamicArea;

/**
 * Jade 插件入口；仅当游戏安装了 Jade 时由 Jade 的插件扫描加载。
 * 无 Jade 的环境不会加载本类，相关兼容代码也不会出现在运行流程中。
 */
@WailaPlugin
public final class DynamicAreaJadePlugin implements IWailaPlugin {
    @Override
    public void registerClient(IWailaClientRegistration registration) {
        DynamicArea.LOGGER.info("Jade compatibility loaded");
        registration.addBeforeRenderCallback((root, rect, graphics, accessor) ->
                JadeIntegration.hideOriginalOverlay(accessor));
        // Jade 自己用普通优先级监听 ClientTickEvent.Post；放到 LOWEST 可确保它收集完当前目标后再处理。
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ClientTickEvent.Post.class, JadeIntegration::onClientTick);
    }
}
