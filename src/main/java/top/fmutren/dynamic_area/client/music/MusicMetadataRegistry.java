package top.fmutren.dynamic_area.client.music;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 唱片元数据解析器注册表。顺序有意义：更具体的兼容解析器必须先于原版兜底解析器注册。
 */
public final class MusicMetadataRegistry {
    private static final Logger LOGGER = LoggerFactory.getLogger("DynamicArea/MusicMetadata");
    private static final List<MusicMetadataResolver> RESOLVERS = new CopyOnWriteArrayList<>();

    private MusicMetadataRegistry() {
    }

    public static void register(MusicMetadataResolver resolver) {
        if (resolver != null) {
            RESOLVERS.add(resolver);
        }
    }

    @Nullable
    public static MusicDiscMetadata resolve(ItemStack stack, Level level) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        for (MusicMetadataResolver resolver : RESOLVERS) {
            try {
                MusicDiscMetadata metadata = resolver.resolve(stack, level);
                if (metadata != null) {
                    return metadata;
                }
            } catch (RuntimeException e) {
                LOGGER.error("解析唱片元数据时发生异常，已跳过解析器 {}", resolver.getClass().getName(), e);
            }
        }
        return null;
    }
}
