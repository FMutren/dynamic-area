package top.fmutren.dynamic_area.client.ftb;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import top.fmutren.dynamic_area.client.IntegrationLoader;

/**
 * FTB Quests 客户端兼容的可选加载入口；未安装 FTB Quests 时不会解析任何 FTB 相关类。
 */
@OnlyIn(Dist.CLIENT)
public final class FtbQuestsIntegration {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/FTBQuests");
    private static boolean initialised;

    private FtbQuestsIntegration() {
    }

    public static void init() {
        if (initialised) {
            return;
        }
        initialised = true;
        if (!ModList.get().isLoaded("ftbquests")) {
            return;
        }
        IntegrationLoader.loadClientClass(
                "top.fmutren.dynamic_area.client.ftb.FtbQuestsClientHandler", "init", LOGGER.getName());
    }
}
