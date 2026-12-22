package top.fmutren.dynamic_area.client.jade;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;
import snownee.jade.api.Accessor;
import snownee.jade.gui.BaseOptionsScreen;
import snownee.jade.impl.ObjectDataCenter;
import snownee.jade.impl.ui.BoxElement;
import snownee.jade.overlay.OverlayRenderer;
import snownee.jade.overlay.WailaTickHandler;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.api.DynamicAreaApi;

/**
 * 把 Jade 的 HUD 接入灵动领域的桥接逻辑（方块、生物等目标）。
 * <p>
 * Jade 岛一旦存在，目标变化或同一目标的数据刷新都只更新岛上内容，
 * 不重新上岛，也不重播入场动画；只有此前已经消失、再次看到有效目标时才会重新上岛。
 * 当 Jade 目标消失（或 Jade 不再处于可显示状态）时，使用灵动领域普通的收起/淡出动画。
 */
@OnlyIn(Dist.CLIENT)
public final class JadeIntegration {
    @Nullable
    private static JadeAreaContent current;
    /** 当前收起是否由 Jade 目标暂时不可见触发；目标回来时只取消这种收起。 */
    private static boolean targetHidePending;

    private JadeIntegration() {
    }

    /** 必须在 Jade 的 ClientTickEvent.Post 监听器之后调用（注册在 LOWEST 优先级）。 */
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            current = null;
            targetHidePending = false;
            removeImmediately();
            return;
        }
        if (!Config.values().enabled || !Config.values().jadeIntegration) {
            current = null;
            targetHidePending = false;
            removeImmediately();
            return;
        }
        if (minecraft.screen instanceof BaseOptionsScreen) {
            // Jade 自己的设置界面会展示预览方块，让原版 Jade 预览继续工作。
            hideWithAnimation();
            return;
        }

        BoxElement root = WailaTickHandler.instance().rootElement;
        Accessor<?> accessor = ObjectDataCenter.get();
        if (root == null || accessor == null
                || !OverlayRenderer.shouldShow()
                || !OverlayRenderer.shouldShowImmediately(root)) {
            hideWithAnimation();
            return;
        }

        if (current != null && DynamicAreaApi.isShowing(JadeAreaContent.ISLAND_ID)) {
            // 目标在 Jade 引起的收起途中回来：取消收起并从当前宽度平滑恢复，避免“先收起再重建”。
            if (targetHidePending) {
                DynamicAreaApi.cancelRemove(JadeAreaContent.ISLAND_ID);
                targetHidePending = false;
            }
            // 无论目标是方块、生物还是其他 Jade 对象，Jade 岛已经存在时都只刷新内容，不重新上岛。
            current.refresh(root, accessor);
            return;
        }

        // 当前没有 Jade 岛（首次出现，或旧岛此前已经消失）：创建一次并播放入场动画。
        current = null;
        targetHidePending = false;
        removeImmediately();
        JadeAreaContent content = new JadeAreaContent(root, accessor);
        current = content;
        DynamicAreaApi.show(content);
    }

    /**
     * Jade 自己的 HUD 渲染前调用；返回 true 会阻止原版 Jade 渲染。
     * 开启 Jade 兼容时由灵动领域统一接管目标提示，包括 Jade 目标消失后的残留淡出阶段。
     */
    public static boolean hideOriginalOverlay(@Nullable Accessor<?> accessor) {
        if (!Config.values().enabled || !Config.values().jadeIntegration || accessor == null) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof BaseOptionsScreen) {
            return false;
        }
        if (Config.values().hideInDebug && minecraft.getDebugOverlay().showDebugScreen()) {
            return false;
        }
        return true;
    }

    private static void hideWithAnimation() {
        // 保留 current：如果岛还在淡出/转场时目标又回来了，下一 tick 可以原地刷新内容，
        // 不必先立即移除再重建一个新岛。这里记录是“目标隐藏”起的头，之后才能安全地取消它。
        targetHidePending = true;
        if (DynamicAreaApi.isShowing(JadeAreaContent.ISLAND_ID)) {
            // 转场/收起进行中时会返回 false，下一 tick 继续尝试。
            DynamicAreaApi.remove(JadeAreaContent.ISLAND_ID);
        }
    }

    private static void removeImmediately() {
        targetHidePending = false;
        if (DynamicAreaApi.isShowing(JadeAreaContent.ISLAND_ID)) {
            // 目标消失或退出世界时需要跳过收起/淡出动画。
            DynamicAreaApi.removeImmediately(JadeAreaContent.ISLAND_ID);
        }
    }
}
