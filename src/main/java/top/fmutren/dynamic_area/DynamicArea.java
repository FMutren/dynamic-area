package top.fmutren.dynamic_area;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import top.fmutren.dynamic_area.client.DynamicAreaClient;
import top.fmutren.dynamic_area.network.DynamicAreaNetwork;

/**
 * Dynamic Area：类似 Apple 顶部悬浮通知风格的 Minecraft 客户端界面模组。
 * <p>
 * 模组主体、接口与文档见项目根目录的 README 与 docs/API.md。
 */
@Mod(DynamicArea.MODID)
public class DynamicArea {
    public static final String MODID = "dynamic_area";
    public static final Logger LOGGER = LogUtils.getLogger();

    public DynamicArea(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.CLIENT, Config.SPEC);
        modEventBus.addListener(DynamicAreaNetwork::register);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            DynamicAreaClient.registerConfigScreen(modContainer);
        }
    }

    /** 以模组命名空间构造 ResourceLocation 的便捷方法。 */
    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
