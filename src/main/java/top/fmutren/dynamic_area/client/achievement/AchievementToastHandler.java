package top.fmutren.dynamic_area.client.achievement;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 拦截原版成就 Toast（右上角弹窗），改为在灵动领域上显示。
 * <p>
 * 通过 NeoForge 的 {@link ToastAddEvent} 在 Toast 入队前取消它。若关闭了配置
 * {@code interceptAchievementToasts} 或信息读取失败，则保留原版提示。
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = DynamicArea.MODID, value = Dist.CLIENT)
public final class AchievementToastHandler {
    private AchievementToastHandler() {
    }

    @SubscribeEvent
    public static void onToastAdd(ToastAddEvent event) {
        if (!Config.values().enabled || !Config.values().interceptAchievements) {
            return;
        }
        if (!(event.getToast() instanceof AdvancementToast toast)) {
            return;
        }
        AdvancementHolder holder = AdvancementToastAccess.getAdvancement(toast);
        if (holder == null) {
            return;
        }
        DisplayInfo display = holder.value().display().orElse(null);
        if (display == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        event.setCanceled(true);
        Component source = resolveSource(minecraft, holder);
        DynamicAreaApi.show(AchievementAreaContent.from(display, source));
        if (Config.values().achievementSound) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_IN, 1.0F, 1.0F));
            if (display.getType() == AdvancementType.CHALLENGE) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F, 1.0F));
            }
        }
    }

    /**
     * 成就来源：沿父级链找到所属进度树的根节点，使用根节点显示标题；
     * 若当前成就本身就是根节点或父级链不可用，则回退为命名空间美化文本（如 minecraft → Minecraft）。
     */
    private static Component resolveSource(Minecraft minecraft, AdvancementHolder holder) {
        ClientAdvancements advancements = minecraft.getConnection() == null
                ? null
                : minecraft.getConnection().getAdvancements();
        if (advancements != null) {
            AdvancementHolder current = holder;
            Set<ResourceLocation> visited = new HashSet<>();
            while (current.value().parent().isPresent()) {
                ResourceLocation parentId = current.value().parent().get();
                if (!visited.add(parentId)) {
                    break;
                }
                AdvancementHolder parent = advancements.get(parentId);
                if (parent == null) {
                    break;
                }
                current = parent;
            }
            if (!current.id().equals(holder.id())) {
                Component rootTitle = current.value().display().map(DisplayInfo::getTitle).orElse(null);
                if (rootTitle != null) {
                    return rootTitle;
                }
            }
        }
        return Component.literal(prettyNamespace(holder.id().getNamespace()));
    }

    static String prettyNamespace(String namespace) {
        String[] parts = namespace.replace('-', '_').split("_");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(part.substring(0, 1).toUpperCase(Locale.ROOT)).append(part.substring(1));
        }
        return builder.isEmpty() ? namespace : builder.toString();
    }
}
