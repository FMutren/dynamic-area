package top.fmutren.dynamic_area.client.hnn;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.client.IntegrationLoader;

/**
 * 敌对神经网络（Hostile Neural Networks）客户端兼容的可选加载入口；
 * 未安装该模组时不会解析任何 HNN 相关类。
 */
@OnlyIn(Dist.CLIENT)
public final class HnnIntegration {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/HNN");
    private static boolean initialised;

    private HnnIntegration() {
    }

    public static void init() {
        if (initialised) {
            return;
        }
        initialised = true;
        if (!ModList.get().isLoaded("hostilenetworks")) {
            return;
        }
        IntegrationLoader.loadClientClass(
                "top.fmutren.dynamic_area.client.hnn.HnnClient", "init", LOGGER.getName());
    }
}
