package top.fmutren.dynamic_area.client.tutorial;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import net.minecraft.client.gui.components.toasts.TutorialToast;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * 读取 {@link TutorialToast} 中私有的图标、标题与说明。
 */
@OnlyIn(Dist.CLIENT)
public final class TutorialToastAccess {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Field ICON_FIELD = find("icon");
    private static final Field TITLE_FIELD = find("title");
    private static final Field MESSAGE_FIELD = find("message");
    private static final Field PROGRESSABLE_FIELD = find("progressable");
    private static final Field PROGRESS_FIELD = find("progress");
    private static boolean warned;

    private TutorialToastAccess() {
    }

    @Nullable
    private static Field find(String name) {
        try {
            Field field = TutorialToast.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOGGER.error("无法定位 TutorialToast 的 {} 字段", name, e);
            return null;
        }
    }

    @Nullable
    public static Data read(TutorialToast toast) {
        if (ICON_FIELD == null || TITLE_FIELD == null || MESSAGE_FIELD == null) {
            return null;
        }
        try {
            TutorialToast.Icons icon = (TutorialToast.Icons) ICON_FIELD.get(toast);
            Component title = (Component) TITLE_FIELD.get(toast);
            Component message = (Component) MESSAGE_FIELD.get(toast);
            boolean progressable = PROGRESSABLE_FIELD != null && PROGRESSABLE_FIELD.getBoolean(toast);
            if (icon == null || title == null) {
                return null;
            }
            return new Data(icon, title, message, progressable);
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!warned) {
                warned = true;
                LOGGER.error("读取 TutorialToast 信息失败，教程提示将回退为原版显示", e);
            }
            return null;
        }
    }

    /** 读取原版教程 Toast 的当前进度（0~1）；无法读取时返回 0。 */
    public static float progress(TutorialToast toast) {
        if (PROGRESS_FIELD == null) {
            return 0.0F;
        }
        try {
            return (float) PROGRESS_FIELD.getFloat(toast);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0.0F;
        }
    }

    public record Data(TutorialToast.Icons icon, Component title, @Nullable Component message,
                       boolean progressable) {
    }
}
