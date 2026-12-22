package top.fmutren.dynamic_area.client;

import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.lwjgl.glfw.GLFW;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.client.music.MusicIntegration;
import top.fmutren.dynamic_area.DynamicArea;
import top.fmutren.dynamic_area.ToggleMode;
import top.fmutren.dynamic_area.client.command.AreaClientCommands;

/**
 * 游戏事件总线上的客户端逻辑：按键切换展开、每 tick 推进动画与自动收起、注册客户端命令。
 */
@EventBusSubscriber(modid = DynamicArea.MODID, value = Dist.CLIENT)
public final class ClientGameEvents {
    /** 在界面上被“选中岛”拦截的鼠标按钮，用于同时吞掉对应的松开事件。 */
    private static int suppressedMouseButton = -1;

    private ClientGameEvents() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            // 不在世界内时无条件清掉残留内容、待上岛内容、转场与空位状态，
            // 不能只依赖 isShowing()（主岛导航到两侧空位时它同样为 false）。
            ClientIntegrationRegistry.resetAll();
            DynamicAreaClient.resetNavigationState();
            AreaManager.INSTANCE.clear();
            return;
        }
        if (minecraft.screen == null) {
            suppressedMouseButton = -1;
            DynamicAreaClient.handleToggleKey();
            DynamicAreaClient.handleNavigationKeys();
        } else {
            DynamicAreaClient.discardPendingNavigation();
            if (Config.values().toggleMode == ToggleMode.HOLD && !Config.values().globalAreaDisplay) {
                // 按住模式：打开界面时视为已松开，避免领域一直停在展开状态；
                // 全局显示开启时保留展开，便于在其他界面上方继续点击 HUD 按钮。
                AreaManager.INSTANCE.setExpanded(false);
            }
        }
        ClientIntegrationRegistry.tickAll(minecraft);
        AreaManager.INSTANCE.tick();
    }

    /**
     * 灵动领域的鼠标交互：无界面时保留音乐岛详细界面的按钮点击；
     * 在其他界面上方时支持点击主岛展开、点击外部收起、点击子岛切换主岛与左右滑动切换。
     */
    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        int button = event.getButton();
        int action = event.getAction();
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            AreaManager manager = AreaManager.INSTANCE;
            if (action == GLFW.GLFW_PRESS) {
                boolean handled = Minecraft.getInstance().screen == null
                        ? manager.handleMouseClick()
                        : manager.handleScreenPointerPress();
                if (handled) {
                    event.setCanceled(true);
                    return;
                }
            } else if (action == GLFW.GLFW_RELEASE && manager.handleScreenPointerRelease()) {
                event.setCanceled(true);
                return;
            }
        }
        if (action == GLFW.GLFW_RELEASE) {
            if (suppressedMouseButton == button) {
                suppressedMouseButton = -1;
                event.setCanceled(true);
            }
            return;
        }
        if (action != GLFW.GLFW_PRESS) {
            return;
        }
        var screen = Minecraft.getInstance().screen;
        if (screen != null && Config.values().globalAreaDisplay && !screen.isPauseScreen()
                && DynamicAreaClient.isSelectionModifierActive()
                && DynamicAreaClient.isNavigationMouseButton(button)) {
            // 选中岛状态下，对应切换按键的鼠标点击只用于岛操作，不再传递给下层界面。
            suppressedMouseButton = button;
            event.setCanceled(true);
        }
    }

    /** 选中岛状态下拦截对应切换按键触发的原版攻击、使用物品或选择方块交互。 */
    @SubscribeEvent
    public static void onInteractionKeyMapping(InputEvent.InteractionKeyMappingTriggered event) {
        if (!DynamicAreaClient.isSelectionModifierActive()) {
            return;
        }
        if (!DynamicAreaClient.isNavigationBoundKey(event.getKeyMapping().getKey())) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
    }

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        AreaClientCommands.register(event.getDispatcher());
    }

    /**
     * 药水效果由灵动领域接手显示时，隐藏原版右上角的药水效果图标层，避免两处同时出现。
     * 关闭灵动领域或关闭“显示药水效果”后，原版药水效果 HUD 会恢复显示。
     */
    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (Config.values().enabled && Config.values().potionEffects && event.getName().equals(VanillaGuiLayers.EFFECTS)) {
            event.setCanceled(true);
        }
    }

    /**
     * 灵动领域显示音乐岛时，临时关闭 Better Experience 自带的左上角播放 HUD。
     * 它在 RenderGuiEvent.Post 中以 HIGHEST 优先级绘制，所以我们在 Pre 关闭、Post 最后恢复。
     */
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        MusicIntegration.hideBetterExperienceHud();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderGuiPost(RenderGuiEvent.Post event) {
        MusicIntegration.restoreBetterExperienceHud();
    }
}
