package top.fmutren.dynamic_area.client.potion;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 跟踪玩家当前药水效果，为每种效果维护一座独立的外层岛。
 * 通过注册表 Holder 与玩家 activeEffects 工作，因此会自动包含其他模组注册的药水效果。
 */
@OnlyIn(Dist.CLIENT)
public final class PotionEffectTracker {
    private static final Set<ResourceLocation> TRACKED_EFFECTS = new HashSet<>();

    private PotionEffectTracker() {
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null || !Config.values().enabled || !Config.values().potionEffects) {
            removeTracked();
            return;
        }

        Map<ResourceLocation, Holder<MobEffect>> active = new LinkedHashMap<>();
        for (MobEffectInstance instance : minecraft.player.getActiveEffects()) {
            Holder<MobEffect> holder = instance.getEffect();
            ResourceLocation effectId = holder.unwrapKey().map(ResourceKey::location).orElse(null);
            if (effectId != null) {
                active.put(effectId, holder);
            }
        }

        // 效果结束：岛立即进入移除流程（主岛播放收起动画，子岛/隐藏项直接移除），不等待默认时长
        Iterator<ResourceLocation> iterator = TRACKED_EFFECTS.iterator();
        while (iterator.hasNext()) {
            ResourceLocation effectId = iterator.next();
            if (active.containsKey(effectId)) {
                continue;
            }
            ResourceLocation islandId = PotionAreaContent.islandId(effectId);
            if (!DynamicAreaApi.isShowing(islandId) || DynamicAreaApi.remove(islandId)) {
                iterator.remove();
            }
        }

        // 新出现的药水效果：为它创建独立岛；同一效果刷新时由内容自身检测并重置进度环
        for (Map.Entry<ResourceLocation, Holder<MobEffect>> entry : active.entrySet()) {
            ResourceLocation effectId = entry.getKey();
            ResourceLocation islandId = PotionAreaContent.islandId(effectId);
            if (!DynamicAreaApi.isShowing(islandId)) {
                DynamicAreaApi.show(new PotionAreaContent(effectId, entry.getValue()));
            }
            TRACKED_EFFECTS.add(effectId);
        }
    }

    private static void removeTracked() {
        Iterator<ResourceLocation> iterator = TRACKED_EFFECTS.iterator();
        while (iterator.hasNext()) {
            ResourceLocation effectId = iterator.next();
            ResourceLocation islandId = PotionAreaContent.islandId(effectId);
            if (!DynamicAreaApi.isShowing(islandId) || DynamicAreaApi.remove(islandId)) {
                iterator.remove();
            }
        }
    }

    public static void reset() {
        TRACKED_EFFECTS.clear();
    }
}
