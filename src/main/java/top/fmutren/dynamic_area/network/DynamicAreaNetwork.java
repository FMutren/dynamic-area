package top.fmutren.dynamic_area.network;

import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import top.fmutren.dynamic_area.ae2.Ae2CraftingProgressPayload;
import top.fmutren.dynamic_area.ae2.Ae2CraftingRequestPayload;

/**
 * 灵动领域的可选网络包：
 * <ul>
 *     <li>装有精妙背包的服务端：执行唱片机操作；</li>
 *     <li>同时装有 AE2 的服务端：读取并同步玩家本人的合成任务进度（可选附带当前打开的步骤详情）。</li>
 * </ul>
 * 每个通道只在对应模组存在时注册；服务端缺少某通道时客户端走各自的降级逻辑。
 */
public final class DynamicAreaNetwork {
    private DynamicAreaNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        boolean backpacks = ModList.get().isLoaded("sophisticatedbackpacks");
        boolean ae2 = ModList.get().isLoaded("ae2");
        if (!backpacks && !ae2) {
            return;
        }
        PayloadRegistrar registrar = event.registrar("1").optional();
        if (backpacks) {
            registrar.playToServer(BackpackMusicActionPayload.TYPE,
                    BackpackMusicActionPayload.STREAM_CODEC,
                    BackpackMusicActionPayload::handle);
        }
        if (ae2) {
            registrar.playToServer(Ae2CraftingRequestPayload.TYPE,
                    Ae2CraftingRequestPayload.STREAM_CODEC,
                    Ae2CraftingRequestPayload::handle);
            registrar.playToClient(Ae2CraftingProgressPayload.TYPE,
                    Ae2CraftingProgressPayload.STREAM_CODEC,
                    Ae2CraftingProgressPayload::handle);
        }
    }
}
