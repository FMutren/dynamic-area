package top.fmutren.dynamic_area.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.advancements.AdvancementType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import top.fmutren.dynamic_area.Config;
import top.fmutren.dynamic_area.ToggleMode;
import top.fmutren.dynamic_area.api.DynamicAreaApi;
import top.fmutren.dynamic_area.client.config.AreaConfigScreen;

/**
 * 客户端模组引导与共享状态。
 */
@OnlyIn(Dist.CLIENT)
public final class DynamicAreaClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean initialised;
    private static int demoTypeIndex;
    /** ←/→ 同时按下时只切换一次锁定，避免按住时每 tick 重复翻转。 */
    private static boolean navigationChordActive;
    /** 同时按下判定窗口：缓冲单方向按键，等另一方向是否很快按下。 */
    private static final long NAVIGATION_CHORD_WINDOW_MS = 100L;
    private static boolean pendingLeftNavigation;
    private static boolean pendingRightNavigation;
    private static long pendingNavigationStartMs;

    /** 缩略/详细切换按键，默认左 Shift，可在原版“按键绑定”中修改。 */
    public static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.dynamic_area.toggle",
            com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_LEFT_SHIFT,
            "key.categories.dynamic_area");

    /** 选中岛按键，默认左 Alt：绑定后需按住选中岛，方向键才会切换/锁定主岛与切歌；松开即失效，解绑后等同于原有逻辑。 */
    public static final KeyMapping SELECT_KEY = new KeyMapping(
            "key.dynamic_area.select",
            com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_LEFT_ALT,
            "key.categories.dynamic_area");

    /** 主岛向左切换按键，默认鼠标左键：旧主岛左收消失，右侧子岛成为新主岛。 */
    public static final KeyMapping LEFT_KEY = new KeyMapping(
            "key.dynamic_area.left",
            com.mojang.blaze3d.platform.InputConstants.Type.MOUSE,
            GLFW.GLFW_MOUSE_BUTTON_LEFT,
            "key.categories.dynamic_area");

    /** 主岛向右切换按键，默认鼠标右键：主岛右移成子岛，左侧队列项成为新主岛。 */
    public static final KeyMapping RIGHT_KEY = new KeyMapping(
            "key.dynamic_area.right",
            com.mojang.blaze3d.platform.InputConstants.Type.MOUSE,
            GLFW.GLFW_MOUSE_BUTTON_RIGHT,
            "key.categories.dynamic_area");

    private DynamicAreaClient() {
    }

    /** 由模组主类在客户端调用，为模组列表注册配置界面工厂。 */
    public static void registerConfigScreen(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (modContainer, parent) -> new AreaConfigScreen(parent));
    }

    /** 客户端初始化：把管理器接入对外 API。 */
    public static void init() {
        if (initialised) {
            return;
        }
        initialised = true;
        DynamicAreaApi.setBackend(AreaManager.INSTANCE);
        ClientIntegrationRegistry.initAll();
        LOGGER.info("Dynamic Area 客户端已初始化");
    }

    /** 依次循环演示三种成就类型。 */
    public static AdvancementType nextDemoType() {
        AdvancementType[] values = AdvancementType.values();
        AdvancementType type = values[Math.floorMod(demoTypeIndex++, values.length)];
        return type == null ? AdvancementType.TASK : type;
    }

    /** 供客户端命令使用：展示一个演示成就通知。 */
    public static AdvancementType showDemo() {
        AdvancementType type = nextDemoType();
        DynamicAreaApi.show(top.fmutren.dynamic_area.client.achievement.AchievementAreaContent.demo(type));
        return type;
    }

    /** 供客户端命令使用：展示一个带进度环的测试岛（5 秒一圈，3 秒后消失）。 */
    public static void showProgressDemo() {
        DynamicAreaApi.show(top.fmutren.dynamic_area.client.demo.ProgressRingDemoAreaContent.create());
    }

    /** 供客户端命令使用：唤出首次进入世界时的 WASD 教学提示。 */
    public static void showTutorialDemo() {
        DynamicAreaApi.show(top.fmutren.dynamic_area.client.tutorial.TutorialAreaContent.demo());
    }

    /**
     * 处理切换按键。模式由配置 {@code toggleMode} 决定：
     * <ul>
     *     <li>{@link ToggleMode#HOLD}（默认）：按住时展开为详细界面，松开缩回胶囊；</li>
     *     <li>{@link ToggleMode#TOGGLE}：按一下在缩略 / 详细之间切换并保持。</li>
     * </ul>
     */
    public static void handleToggleKey() {
        AreaManager manager = AreaManager.INSTANCE;
        if (Config.values().toggleMode == ToggleMode.HOLD) {
            // 按住模式下不使用点击事件，清空点击计数避免之后切到“切换”模式时补触发
            while (TOGGLE_KEY.consumeClick()) {
                // drain
            }
            manager.setExpanded(TOGGLE_KEY.isDown());
        } else if (TOGGLE_KEY.consumeClick()) {
            manager.toggleExpanded();
        }
    }

    private static boolean selectionSatisfied() {
        return SELECT_KEY.isUnbound() || SELECT_KEY.isDown();
    }

    /** 选中岛按键是否处于按住状态（未绑定或模组关闭时不视为选中）。 */
    public static boolean isSelectionModifierActive() {
        return Config.values().enabled && !SELECT_KEY.isUnbound() && SELECT_KEY.isDown();
    }

    /** 指定的物理按键是否被绑定为当前主岛切换按键。 */
    public static boolean isNavigationBoundKey(InputConstants.Key key) {
        return key != null && (sameInput(LEFT_KEY.getKey(), key) || sameInput(RIGHT_KEY.getKey(), key));
    }

    private static boolean sameInput(InputConstants.Key a, InputConstants.Key b) {
        return a.getType() == b.getType() && a.getValue() == b.getValue();
    }

    /** 指定的鼠标按钮是否被绑定为当前主岛切换按键。 */
    public static boolean isNavigationMouseButton(int button) {
        return isMouseButtonBound(LEFT_KEY, button) || isMouseButtonBound(RIGHT_KEY, button);
    }

    private static boolean isMouseButtonBound(KeyMapping mapping, int button) {
        return mapping.getKey().getType() == InputConstants.Type.MOUSE && mapping.getKey().getValue() == button;
    }

    /**
     * 处理主岛切换、同时按下锁定与音乐详细界面切歌。
     * 选中岛按键绑定时，必须在按键触发时按住选中岛才能切换/锁定/切歌；松开即失效，未绑定时与原有逻辑一致。
     */
    public static void handleNavigationKeys() {
        // 选中岛按键使用按住状态，清空可能残留的点击计数。
        while (SELECT_KEY.consumeClick()) {
            // drain
        }
        AreaManager manager = AreaManager.INSTANCE;
        int leftClicks = consumeClicks(LEFT_KEY);
        int rightClicks = consumeClicks(RIGHT_KEY);
        boolean bothDown = LEFT_KEY.isDown() && RIGHT_KEY.isDown();
        boolean selected = selectionSatisfied();
        if (bothDown || (leftClicks > 0 && rightClicks > 0)) {
            if (selected && !navigationChordActive) {
                manager.toggleMainLock();
            }
            navigationChordActive = true;
            clearPendingNavigation();
            return;
        }
        navigationChordActive = false;
        if (manager.isExpandedInteractive()) {
            // 音乐岛等交互式详细界面中的单方向按键应立即控制当前内容，不做组合键等待。
            // 这些按键用于切歌等内容交互，不受主岛切换方向交换配置影响。
            clearPendingNavigation();
            if (selected || !Config.values().musicSwitchNeedsSelection) {
                executeNavigation(manager, leftClicks, rightClicks, false);
            }
            return;
        }

        long now = System.currentTimeMillis();
        boolean hadPending = pendingLeftNavigation || pendingRightNavigation;
        if (!hadPending && (leftClicks > 0 || rightClicks > 0)) {
            if (!selected) {
                return;
            }
            pendingNavigationStartMs = now;
        }
        // 只在按住选中岛时接受新的方向键点击；已经进入缓冲的点击即使松开选中岛也会正常执行。
        if (selected) {
            if (leftClicks > 0) {
                pendingLeftNavigation = true;
            }
            if (rightClicks > 0) {
                pendingRightNavigation = true;
            }
        }
        if (!pendingLeftNavigation && !pendingRightNavigation) {
            return;
        }
        if (pendingLeftNavigation && pendingRightNavigation) {
            manager.toggleMainLock();
            navigationChordActive = true;
            clearPendingNavigation();
            return;
        }
        if (now - pendingNavigationStartMs < NAVIGATION_CHORD_WINDOW_MS) {
            return;
        }
        boolean left = pendingLeftNavigation;
        boolean right = pendingRightNavigation;
        clearPendingNavigation();
        executeNavigation(manager, left ? 1 : 0, right ? 1 : 0, Config.values().swapNavigationLogic);
    }

    private static int consumeClicks(KeyMapping key) {
        int clicks = 0;
        while (key.consumeClick()) {
            clicks++;
        }
        return clicks;
    }

    /**
     * 执行主岛切换按键。{@code swapDirections} 只作用于主岛队列切换（配置
     * {@code swapNavigationLogic}）；传入 false 时保持按键物理方向，用于音乐岛详细界面的切歌等交互。
     */
    private static void executeNavigation(AreaManager manager, int leftClicks, int rightClicks,
                                          boolean swapDirections) {
        if (swapDirections) {
            runNavigation(manager, false, leftClicks);
            runNavigation(manager, true, rightClicks);
        } else {
            runNavigation(manager, true, leftClicks);
            runNavigation(manager, false, rightClicks);
        }
    }

    private static void runNavigation(AreaManager manager, boolean left, int clicks) {
        for (int i = 0; i < clicks; i++) {
            boolean navigated = left ? manager.navigateLeft() : manager.navigateRight();
            if (!navigated) {
                break;
            }
        }
    }

    private static void clearPendingNavigation() {
        pendingLeftNavigation = false;
        pendingRightNavigation = false;
        pendingNavigationStartMs = 0L;
    }

    /** 打开界面等不再处理岛按键时，丢弃尚未执行的缓冲导航。 */
    public static void discardPendingNavigation() {
        clearPendingNavigation();
    }

    /** 退出世界时清除按键组合状态，避免下一次进入世界时误判。 */
    public static void resetNavigationState() {
        navigationChordActive = false;
        clearPendingNavigation();
    }

    /** 当前切换按键的显示文本。 */
    public static String toggleKeyName() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null ? "Left Shift" : TOGGLE_KEY.getTranslatedKeyMessage().getString();
    }
}
