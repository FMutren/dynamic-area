package top.fmutren.dynamic_area.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import top.fmutren.dynamic_area.DynamicArea;

/**
 * 模组事件总线上的客户端注册。
 */
@EventBusSubscriber(modid = DynamicArea.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientModEvents {
    private ClientModEvents() {
    }

    @SubscribeEvent
    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(DynamicAreaClient.TOGGLE_KEY);
        event.register(DynamicAreaClient.SELECT_KEY);
        event.register(DynamicAreaClient.LEFT_KEY);
        event.register(DynamicAreaClient.RIGHT_KEY);
    }

    @SubscribeEvent
    public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new AreaReloadListener());
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(DynamicAreaClient::init);
    }
}
