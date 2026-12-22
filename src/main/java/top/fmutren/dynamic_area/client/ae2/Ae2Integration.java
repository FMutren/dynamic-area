package top.fmutren.dynamic_area.client.ae2;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.client.IntegrationLoader;

/**
 * AE2 客户端兼容的可选加载入口；未安装 AE2 时不会解析任何 AE2 相关类。
 */
@OnlyIn(Dist.CLIENT)
public final class Ae2Integration {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/AE2");
    private static boolean initialised;

    private Ae2Integration() {
    }

    public static void init() {
        if (initialised) {
            return;
        }
        initialised = true;
        if (!ModList.get().isLoaded("ae2")) {
            return;
        }
        IntegrationLoader.loadClientClass(
                "top.fmutren.dynamic_area.client.ae2.Ae2CraftingClient", "init", LOGGER.getName());
    }
}
