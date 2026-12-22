package top.fmutren.dynamic_area.client.recipe;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.client.ClientAreaInternals;

/**
 * 拦截原版配方解锁 Toast（右上角弹窗），改为在灵动领域上显示。
 * <p>
 * 每一次原版 {@code RecipeToast.addOrUpdate} 都会尝试创建新的 {@link RecipeToast}，
 * 取消该 Toast 后可把它加入当前正在显示 / 等待显示的配方领域内容中；短时间内解锁的
 * 多个配方会合并为同一个领域上列表，展开后按 1 秒一个循环切换。
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = DynamicArea.MODID, value = Dist.CLIENT)
public final class RecipeToastHandler {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Field RECIPES_FIELD = findRecipesField();
    private static boolean fieldWarned;
    private static boolean extractWarned;
    @Nullable
    private static RecipeAreaContent current;

    private RecipeToastHandler() {
    }

    @SubscribeEvent
    public static void onToastAdd(ToastAddEvent event) {
        if (!Config.values().enabled || !Config.values().interceptRecipeToasts) {
            return;
        }
        if (!(event.getToast() instanceof RecipeToast toast)) {
            return;
        }
        // 无论这条配方是否能提取出产物，都必须取消原版 Toast。原版 RecipeToast 一旦进入
        // ToastComponent，之后短时间内解锁的配方会直接 addItem 到它里面而不再触发
        // ToastAddEvent，导致灵动领域只显示前面的配方、原版却继续弹出。
        event.setCanceled(true);
        Minecraft minecraft = Minecraft.getInstance();
        List<ItemStack> results = extractResults(toast, minecraft);
        if (results.isEmpty()) {
            // 特殊配方/读取失败没有可显示的产物：不再补建原版 Toast，也不上岛空岛；
            // 后续正常配方仍会作为新的 RecipeToast 触发本事件并上岛。
            return;
        }

        if (current != null && ClientAreaInternals.isPending(current)) {
            current.addItems(results);
            return;
        }

        RecipeAreaContent content = new RecipeAreaContent(results);
        current = content;
        DynamicAreaApi.show(content);
        if (Config.values().achievementSound) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_IN, 1.0F, 1.0F));
        }
    }

    private static List<ItemStack> extractResults(RecipeToast toast, Minecraft minecraft) {
        List<ItemStack> results = new ArrayList<>();
        if (minecraft.level == null) {
            return results;
        }
        var registryAccess = minecraft.level.registryAccess();
        for (RecipeHolder<?> holder : getRecipes(toast)) {
            if (holder == null) {
                continue;
            }
            try {
                ItemStack stack = holder.value().getResultItem(registryAccess);
                if (stack == null || stack.isEmpty()) {
                    continue;
                }
                ItemStack copy = stack.copy();
                copy.setCount(1);
                boolean duplicate = false;
                for (ItemStack existing : results) {
                    if (ItemStack.isSameItemSameComponents(existing, copy)) {
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    results.add(copy);
                }
            } catch (RuntimeException e) {
                if (!extractWarned) {
                    extractWarned = true;
                    LOGGER.error("读取配方解锁 Toast 的产物失败，该配方将被跳过", e);
                }
            }
        }
        return results;
    }

    @Nullable
    private static Field findRecipesField() {
        try {
            for (Field field : RecipeToast.class.getDeclaredFields()) {
                if (List.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    return field;
                }
            }
        } catch (RuntimeException e) {
            LOGGER.error("无法定位 RecipeToast 的配方列表字段", e);
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<RecipeHolder<?>> getRecipes(RecipeToast toast) {
        if (RECIPES_FIELD == null) {
            return List.of();
        }
        try {
            Object value = RECIPES_FIELD.get(toast);
            if (value instanceof List<?> list) {
                return (List<RecipeHolder<?>>) list;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!fieldWarned) {
                fieldWarned = true;
                LOGGER.error("读取 RecipeToast 的配方列表失败，配方通知将回退为原版", e);
            }
        }
        return List.of();
    }
}
