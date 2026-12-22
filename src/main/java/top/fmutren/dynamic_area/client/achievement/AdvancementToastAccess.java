package top.fmutren.dynamic_area.client.achievement;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * 读取 {@link AdvancementToast} 中私有的成就信息。按字段类型查找，不依赖字段名。
 */
@OnlyIn(Dist.CLIENT)
public final class AdvancementToastAccess {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Field ADVANCEMENT_FIELD = findField();
    private static boolean warned;

    private AdvancementToastAccess() {
    }

    @Nullable
    private static Field findField() {
        try {
            for (Field field : AdvancementToast.class.getDeclaredFields()) {
                if (AdvancementHolder.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    return field;
                }
            }
        } catch (RuntimeException e) {
            LOGGER.error("无法定位 AdvancementToast 的成就字段", e);
        }
        return null;
    }

    @Nullable
    public static AdvancementHolder getAdvancement(AdvancementToast toast) {
        if (ADVANCEMENT_FIELD == null) {
            return null;
        }
        try {
            return (AdvancementHolder) ADVANCEMENT_FIELD.get(toast);
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!warned) {
                warned = true;
                LOGGER.error("读取 AdvancementToast 的成就信息失败，成就将回退为原版提示", e);
            }
            return null;
        }
    }
}
