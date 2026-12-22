package top.fmutren.dynamic_area.client.music;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 可选的唱片元数据解析器。兼容模组只在自己存在时注册。
 */
public interface MusicMetadataResolver {
    /**
     * @return 能识别该物品时返回元数据，否则返回 null 交给后续解析器
     */
    @Nullable
    MusicDiscMetadata resolve(ItemStack stack, Level level);
}
