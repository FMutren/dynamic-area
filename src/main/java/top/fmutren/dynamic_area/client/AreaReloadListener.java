package top.fmutren.dynamic_area.client;

import com.mojang.logging.LogUtils;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 客户端资源重载监听器：按 F3+T、切换资源包或执行客户端重载时重新读取 JSON 定义。
 */
@OnlyIn(Dist.CLIENT)
public final class AreaReloadListener extends SimplePreparableReloadListener<Void> {
    private static final Logger LOGGER = LogUtils.getLogger();

    @Override
    protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
        return null;
    }

    @Override
    protected void apply(Void unused, ResourceManager resourceManager, ProfilerFiller profiler) {
        try {
            AreaDefinitions.reload(resourceManager);
            DynamicAreaApi.runReloadHooks();
        } catch (RuntimeException e) {
            LOGGER.error("灵动领域资源重载失败", e);
        }
    }
}
